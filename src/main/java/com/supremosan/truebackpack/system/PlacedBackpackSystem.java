package com.supremosan.truebackpack.system;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.Phobia;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenContainerInteraction;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.supremosan.truebackpack.data.BackpackContainerState;
import com.supremosan.truebackpack.util.BackpackPaintService;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PlacedBackpackSystem extends EntityTickingSystem<ChunkStore> {

    public static final String PLAIN_PREFIX = "TrueBackpack_Chest_";
    public static final String PAINTED_PREFIX = "TrueBackpack_Painted_";
    public static final String OPEN = "Open";
    public static final String CLOSE = "Close";

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SWAP_SETTINGS = SetBlockSettings.NO_UPDATE_STATE | SetBlockSettings.NO_SEND_PARTICLES
            | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS | SetBlockSettings.FORCE_CHANGED;

    @Nonnull
    @Override
    public Query<ChunkStore> getQuery() {
        return Query.and(BackpackContainerState.getComponentType(), BlockModule.BlockStateInfo.getComponentType(), ItemContainerBlock.getComponentType());
    }

    @Override
    public boolean isParallel(int archetypeChunkSize, int taskCount) {
        return false;
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<ChunkStore> chunk, @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
        var state = chunk.getComponent(index, BackpackContainerState.getComponentType());
        if (state == null || state.getPaintColor() == null || state.displayFailed || state.displayQueued) return;

        World world = store.getExternalData().getWorld();
        if (state.display != null && state.display.isValid()) {
            var container = chunk.getComponent(index, ItemContainerBlock.getComponentType());
            boolean open = container != null && !container.getWindows().isEmpty();
            if (open == state.displayOpen) return;
            state.displayOpen = open;
            world.execute(() -> animate(world, state));
            return;
        }

        if (!BackpackPaintService.canPaintPlaced(state.getCachedBlockId(), state.getTransmogSkin())) return;
        var info = chunk.getComponent(index, BlockModule.BlockStateInfo.getComponentType());
        if (info == null || !info.getSectionRef().isValid()
                || store.getArchetype(info.getSectionRef()).contains(ChunkStore.REGISTRY.getNonTickingComponentType())) return;

        var ref = chunk.getReferenceTo(index);
        state.displayQueued = true;
        world.execute(() -> {
            state.displayQueued = false;
            if (ref.isValid()) show(world, ref, state);
        });
    }

    public static void hide(@Nonnull World world, @Nullable BackpackContainerState state) {
        if (state == null || state.display == null) return;
        Ref<EntityStore> display = state.display;
        state.display = null;
        try {
            world.execute(() -> {
                if (display.isValid()) world.getEntityStore().getStore().removeEntity(display, RemoveReason.REMOVE);
            });
        } catch (RuntimeException ignored) {
        }
    }

    private static void animate(@Nonnull World world, @Nonnull BackpackContainerState state) {
        if (state.display == null || !state.display.isValid()) return;
        var store = world.getEntityStore().getStore();
        String animation = state.displayOpen ? OPEN : CLOSE;
        var active = store.getComponent(state.display, ActiveAnimationComponent.getComponentType());
        if (active != null) active.setPlayingAnimation(AnimationSlot.Status, animation);
        AnimationUtils.playAnimation(state.display, AnimationSlot.Status, animation, true, store);
    }

    private static void show(@Nonnull World world, @Nonnull Ref<ChunkStore> ref, @Nonnull BackpackContainerState state) {
        var chunkStore = ref.getStore();
        var info = chunkStore.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (info == null || !info.getSectionRef().isValid()) return;
        var section = chunkStore.getComponent(info.getSectionRef(), BlockSection.getComponentType());
        var pos = new Vector3i();
        if (section == null || !info.fillWorldPos(chunkStore, pos)) return;

        var current = BlockType.getAssetMap().getAsset(section.get(pos.x, pos.y, pos.z));
        if (current == null) return;
        String root = current.getDefaultStateKey() != null ? current.getDefaultStateKey() : current.getId();
        boolean painted = root.startsWith(PAINTED_PREFIX);
        if (!painted && !root.startsWith(PLAIN_PREFIX)) {
            state.displayFailed = true;
            return;
        }
        String look = root.substring(painted ? PAINTED_PREFIX.length() : PLAIN_PREFIX.length());
        BlockType plainBlock = BlockType.getAssetMap().getAsset(PLAIN_PREFIX + look);
        BlockType paintedBlock = BlockType.getAssetMap().getAsset(PAINTED_PREFIX + look);
        int rotation = section.getRotationIndex(pos.x, pos.y, pos.z);

        try {
            if (plainBlock == null || paintedBlock == null) throw new IllegalStateException("Missing block for " + look);
            Model model = model(plainBlock, state.getPaintColor());
            if (!painted) swap(chunkStore, info.getSectionRef(), pos, paintedBlock, rotation);
            state.display = spawn(world, pos, rotation, model);
            state.displayOpen = false;
            if (state.display == null) throw new IllegalStateException("Display was not added");
        } catch (RuntimeException e) {
            state.displayFailed = true;
            LOGGER.atWarning().withCause(e).log("[TrueBackpack] Could not show the dye of the backpack at %s", pos);
            if (plainBlock != null) swap(chunkStore, info.getSectionRef(), pos, plainBlock, rotation);
        }
    }

    private static void swap(@Nonnull Store<ChunkStore> store, @Nonnull Ref<ChunkStore> sectionRef, @Nonnull Vector3i pos, @Nonnull BlockType block, int rotation) {
        BlockOperations.setBlock(store.getExternalData(), sectionRef, pos.x, pos.y, pos.z,
                BlockType.getAssetMap().getIndex(block.getId()), block, rotation, FillerBlockUtil.NO_FILLER, SWAP_SETTINGS);
    }

    @Nonnull
    private static Model model(@Nonnull BlockType block, @Nonnull String color) {
        String texture = BackpackPaintService.texture(block.getCustomModelTexture()[0].getTexture(), color);
        Map<String, ModelAsset.AnimationSet> animations = new HashMap<>();
        addAnimation(animations, block, OPEN, OpenContainerInteraction.OPEN_WINDOW);
        addAnimation(animations, block, CLOSE, OpenContainerInteraction.CLOSE_WINDOW);
        return new Model(PAINTED_PREFIX + "Display", 1f, null, null, new Box(-0.05, 0.05, -0.05, 0.05, 0.15, 0.05),
                block.getCustomModel(), texture, null, null, 0f, 0f, 0f, 0f, animations,
                null, null, null, null, null, null, null, Phobia.None, null);
    }

    private static void addAnimation(@Nonnull Map<String, ModelAsset.AnimationSet> animations, @Nonnull BlockType block, @Nonnull String id, @Nonnull String blockState) {
        BlockType posed = block.getBlockForState(blockState);
        if (posed == null || posed.getCustomModelAnimation() == null) return;
        animations.put(id, new ModelAsset.AnimationSet(new ModelAsset.Animation[]{
                new ModelAsset.Animation(id, posed.getCustomModelAnimation(), 1f, 0f, false, 1f, new int[0], null)
        }, ModelAsset.AnimationSet.DEFAULT_NEXT_ANIMATION_DELAY));
    }

    @Nullable
    private static Ref<EntityStore> spawn(@Nonnull World world, @Nonnull Vector3i pos, int rotationIndex, @Nonnull Model model) {
        var store = world.getEntityStore().getStore();
        float yaw = (float) (RotationTuple.get(rotationIndex).yaw().getRadians() + Math.PI);
        var holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(PlacedBackpackDisplay.getComponentType(), PlacedBackpackDisplay.INSTANCE);
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(
                new Vector3d(pos.x + 0.5, pos.y, pos.z + 0.5), new Rotation3f(0f, yaw, 0f)));
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(new Rotation3f(0f, yaw, 0f)));
        holder.addComponent(UUIDComponent.getComponentType(), new UUIDComponent(UUID.randomUUID()));
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        holder.addComponent(ActiveAnimationComponent.getComponentType(), new ActiveAnimationComponent());
        holder.ensureComponent(Intangible.getComponentType());
        holder.ensureComponent(EntityModule.get().getVisibleComponentType());
        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        return store.addEntity(holder, AddReason.SPAWN);
    }

    public static final class RemoveReloadedDisplays extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlacedBackpackDisplay.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            if (reason == AddReason.LOAD) commandBuffer.removeEntity(ref, RemoveReason.REMOVE);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        }
    }
}
