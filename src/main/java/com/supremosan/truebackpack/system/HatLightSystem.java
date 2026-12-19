package com.supremosan.truebackpack.system;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.util.MathUtil;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelParticle;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.LivingEntity;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkLightData;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.supremosan.custominventory.api.ExtraEquipment;
import com.supremosan.custominventory.api.PlayerModel;
import com.supremosan.custominventory.render.PlayerModelRenderer;
import com.supremosan.truebackpack.registries.HatRegistry;
import com.supremosan.truebackpack.registries.HatRegistry.HatEntry;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class HatLightSystem extends EntityTickingSystem<EntityStore> {

    public static final String SOUND_ON = "SFX_Torch_Ignite";
    public static final String SOUND_OFF = "SFX_Torch_Off";
    private static final String IGNITE_ANIMATIONS = "TorchBandanaAnimations";
    private static final String IGNITE_ANIMATION = "Ignite";
    private static final String FLAME_KEY = "truebackpack:hat_flame";

    private static final float LOW_FUEL = 0.25f;
    private static final float LOWEST_BRIGHTNESS = 0.5f;
    private static final int CHECK_TICKS = 5;
    private static final int MAX_LIGHT = 15;
    /** Once lit, the light stays on until ambient light reaches activationLightLevel + this, so it does not flicker at the edge. */
    private static final int LIGHT_HYSTERESIS = 1;
    private static final int UNKNOWN_LIGHT = -1;
    /** Sky brightness at sunrise and sunset; the same floor the game's own sunlight factor uses. */
    private static final double HORIZON_DAYLIGHT = 0.2;
    /** Game seconds for daylight to reach full strength after sunrise (and to leave it before sunset). */
    private static final double TWILIGHT_SECONDS = 3600;
    /** Game seconds for the horizon glow to fade out after sunset (and to build up before sunrise). */
    private static final double DUSK_SECONDS = 1800;

    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

    private static final class State {
        private volatile boolean lit = true;
        private boolean checked;
        private int ticks;
        /** Ignite gesture waiting for the model rebuild that swaps in the lit texture, which would cut it short. */
        private boolean gesturePending;
        private int gestureFallbackTick;
        private ColorLight applied;
        /** Fire currently on the player's model, or null. */
        private ModelParticle flame;
    }

    public static boolean isLit(@Nonnull UUID player) {
        State state = STATES.get(player);
        return state == null || state.lit;
    }

    public static void onPlayerRemove(@Nonnull UUID player) {
        STATES.remove(player);
    }

    public HatLightSystem() {
        PlayerModel.addRebuildListener((ref, store) -> {
            UUIDComponent uuid = store.getComponent(ref, UUIDComponent.getComponentType());
            State state = uuid == null ? null : STATES.get(uuid.getUuid());
            if (state != null && state.gesturePending) playIgniteGesture(ref, state, store);
        });
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(ExtraEquipment.getComponentType(), UUIDComponent.getComponentType(), TransformComponent.getComponentType());
    }

    @Override
    public boolean isParallel(int archetypeChunkSize, int taskCount) {
        return false;
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        UUID uuid = chunk.getComponent(index, UUIDComponent.getComponentType()).getUuid();
        Ref<EntityStore> ref = chunk.getReferenceTo(index);
        ItemStack hat = chunk.getComponent(index, ExtraEquipment.getComponentType()).getInventory().getItemStack(ExtraEquipment.HAT);
        var entry = ItemStack.isEmpty(hat) ? null : HatRegistry.getByItem(hat.getItemId());

        if (entry == null || entry.dynamicLight() == null) {
            State removed = STATES.remove(uuid);
            if (removed != null) {
                clear(ref, removed, commandBuffer);
                showFlame(uuid, removed, null);
            }
            return;
        }

        State state = STATES.computeIfAbsent(uuid, _ -> new State());
        if (state.ticks++ % CHECK_TICKS == 0) {
            boolean lit = !isUnderFluid(ref, commandBuffer) && isDarkEnough(entry, state.lit, ref, store, commandBuffer);
            if (lit != state.lit) {
                state.lit = lit;
                // Equipping the hat settles its state silently; only later changes ignite or snuff it audibly.
                if (state.checked) playSound(ref, lit ? SOUND_ON : SOUND_OFF, commandBuffer);
                // Play after the rebuild below; the fallback covers a rebuild that changes nothing and never reports back.
                state.gesturePending = lit && state.checked;
                state.gestureFallbackTick = state.ticks + CHECK_TICKS;
                PlayerModelRenderer.requestRebuild(ref, store, PlayerModelRenderer.Mode.ATTACHMENTS);
            }
            state.checked = true;
        }
        if (state.gesturePending && state.ticks >= state.gestureFallbackTick) playIgniteGesture(ref, state, commandBuffer);
        showFlame(uuid, state, state.lit ? entry.flame() : null);

        if (!state.lit) {
            clear(ref, state, commandBuffer);
            return;
        }

        ColorLight light = dimmed(entry.dynamicLight(), hat);
        DynamicLight current = commandBuffer.getComponent(ref, DynamicLight.getComponentType());
        if (current == null) commandBuffer.putComponent(ref, DynamicLight.getComponentType(), new DynamicLight(light));
        else if (!same(current.getColorLight(), light)) current.setColorLight(light);
        state.applied = light;
    }

    /** Puts the hat's fire on the player's model, or takes it off (null). Only a change rebuilds the model. */
    private static void showFlame(@Nonnull UUID uuid, @Nonnull State state, @Nullable ModelParticle flame) {
        if (flame == state.flame) return;
        if (flame == null) PlayerModel.removeParticle(uuid, FLAME_KEY);
        else PlayerModel.putParticle(uuid, FLAME_KEY, flame);
        state.flame = flame;
    }

    private static void playIgniteGesture(@Nonnull Ref<EntityStore> ref, @Nonnull State state, @Nonnull ComponentAccessor<EntityStore> accessor) {
        state.gesturePending = false;
        AnimationUtils.playAnimation(ref, AnimationSlot.Action, IGNITE_ANIMATIONS, IGNITE_ANIMATION, true, accessor);
    }

    private static void clear(@Nonnull Ref<EntityStore> ref, @Nonnull State state, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        if (state.applied == null) return;
        DynamicLight current = commandBuffer.getComponent(ref, DynamicLight.getComponentType());
        if (current != null && same(current.getColorLight(), state.applied)) {
            PersistentDynamicLight own = commandBuffer.getComponent(ref, PersistentDynamicLight.getComponentType());
            if (own != null) current.setColorLight(own.getColorLight());
            else commandBuffer.removeComponent(ref, DynamicLight.getComponentType());
        }
        state.applied = null;
    }

    private static boolean isUnderFluid(@Nonnull Ref<EntityStore> ref, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        long packed = LivingEntity.getPackedMaterialAndFluidAtBreathingHeight(ref, commandBuffer);
        return MathUtil.unpackRight(packed) != Fluid.EMPTY_ID;
    }

    private static boolean isDarkEnough(@Nonnull HatEntry entry, boolean wasLit, @Nonnull Ref<EntityStore> ref,
                                        @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        int threshold = entry.activationLightLevel();
        if (threshold > MAX_LIGHT) return true;
        int ambient = ambientLight(ref, store, commandBuffer);
        if (ambient == UNKNOWN_LIGHT) return wasLit;
        return ambient < (wasLit ? threshold + LIGHT_HYSTERESIS : threshold);
    }

    /**
     * World light (0-15) around the wearer, ignoring dynamic entity lights such as the hat's own:
     * the brighter of block light and sky light scaled by the time of day, over the feet and head blocks.
     */
    private static int ambientLight(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                    @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        TransformComponent transform = commandBuffer.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return UNKNOWN_LIGHT;
        WorldTimeResource time = commandBuffer.getResource(WorldTimeResource.getResourceType());
        double sunlight = time == null ? 1 : daylight(time.getDayProgress() * WorldTimeResource.SECONDS_PER_DAY);
        ChunkStore chunks = store.getExternalData().getWorld().getChunkStore();
        Vector3d position = transform.getPosition();
        int x = MathUtil.floor(position.x());
        int y = MathUtil.floor(position.y());
        int z = MathUtil.floor(position.z());
        return Math.max(lightAt(chunks, x, y, z, sunlight), lightAt(chunks, x, y + 1, z, sunlight));
    }

    /**
     * Sky light strength (0-1) at a time of day, following the visible sun. The game's own sunlight factor
     * peaks at 10:48 and reads dawn and late afternoon as dark while the sky is plainly lit, which kept the
     * light burning through daytime.
     */
    static double daylight(double secondOfDay) {
        double sunrise = WorldTimeResource.SUNRISE_SECONDS;
        double sunset = sunrise + WorldTimeResource.DAYTIME_SECONDS;
        if (secondOfDay >= sunrise && secondOfDay <= sunset) {
            double fromHorizon = Math.min(secondOfDay - sunrise, sunset - secondOfDay);
            return HORIZON_DAYLIGHT + (1 - HORIZON_DAYLIGHT) * smoothstep(fromHorizon / TWILIGHT_SECONDS);
        }
        double day = WorldTimeResource.SECONDS_PER_DAY;
        double afterSunset = secondOfDay > sunset ? secondOfDay - sunset : secondOfDay + day - sunset;
        double beforeSunrise = secondOfDay < sunrise ? sunrise - secondOfDay : sunrise + day - secondOfDay;
        return HORIZON_DAYLIGHT * (1 - smoothstep(Math.min(afterSunset, beforeSunrise) / DUSK_SECONDS));
    }

    private static double smoothstep(double x) {
        double t = Math.clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static int lightAt(@Nonnull ChunkStore chunks, int x, int y, int z, double sunlight) {
        Ref<ChunkStore> section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        if (section == null || !section.isValid()) return UNKNOWN_LIGHT;
        BlockSection blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
        if (blocks == null) return UNKNOWN_LIGHT;
        ChunkLightData light = blocks.getGlobalLight();
        if (light == null) return UNKNOWN_LIGHT;
        return Math.max(light.getBlockLightIntensity(x, y, z), (int) (light.getSkyLight(x, y, z) * sunlight));
    }

    @Nonnull
    public static ColorLight dimmed(@Nonnull ColorLight full, @Nonnull ItemStack hat) {
        double max = hat.getMaxDurability();
        double fuel = hat.isUnbreakable() || max <= 0 ? 1 : hat.getDurability() / max;
        if (fuel >= LOW_FUEL) return full;
        double brightness = LOWEST_BRIGHTNESS + (1 - LOWEST_BRIGHTNESS) * Math.max(0, fuel) / LOW_FUEL;
        return new ColorLight(scale(full.radius, brightness), scale(full.red, brightness), scale(full.green, brightness), scale(full.blue, brightness));
    }

    private static byte scale(byte value, double brightness) {
        return (byte) Math.round(value * brightness);
    }

    private static boolean same(@Nullable ColorLight a, @Nullable ColorLight b) {
        if (a == null || b == null) return a == b;
        return a.radius == b.radius && a.red == b.red && a.green == b.green && a.blue == b.blue;
    }

    public static void playSound(@Nonnull Ref<EntityStore> ref, @Nonnull String sound, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        int index = SoundEvent.getAssetMap().getIndex(sound);
        TransformComponent transform = commandBuffer.getComponent(ref, TransformComponent.getComponentType());
        if (index <= SoundEvent.EMPTY_ID || transform == null) return;
        SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, transform.getPosition(), commandBuffer);
    }
}
