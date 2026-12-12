package com.supremosan.truebackpack.listener;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefChangeSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Cosmetic;
import com.hypixel.hytale.protocol.ItemArmor;
import com.hypixel.hytale.protocol.PlayerSkin;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.cosmetics.CosmeticRegistry;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.server.core.cosmetics.PlayerSkinPart;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSettings;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.supremosan.truebackpack.TrueBackpack;
import com.supremosan.truebackpack.cosmetic.CosmeticUtils;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class CosmeticListener {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final ThreadLocal<Boolean> PROCESSING = ThreadLocal.withInitial(() -> false);
    private static final Query<EntityStore> QUERY = Query.any();

    private static final Map<String, Map<String, ModelAttachment>> PLAYER_ATTACHMENTS =
            new ConcurrentHashMap<>();

    private static final Map<String, List<ModelAttachment>> PREVIOUS_INJECTED =
            new ConcurrentHashMap<>();

    private static final Map<String, String> PLAYER_BASE_MODEL_ASSETS =
            new ConcurrentHashMap<>();

    private static final Set<String> REBUILT_THIS_TICK = ConcurrentHashMap.newKeySet();

    private static final Map<String, ModelAsset.AnimationSet> EXTRA_ANIMATION_ENTRIES =
            new ConcurrentHashMap<>();

    private static volatile Set<String> CACHED_SKIN_MODELS = null;

    private CosmeticListener() {
    }

    public static void register(@Nonnull TrueBackpack plugin) {
        plugin.getEventRegistry()
                .registerGlobal(PlayerReadyEvent.class, CosmeticListener::onPlayerReady);

        plugin.getEntityStoreRegistry().registerSystem(new OnPlayerSettingsChange());
        plugin.getEntityStoreRegistry().registerSystem(new OnPlayerSkinChange());
        plugin.getEntityStoreRegistry().registerSystem(new OnModelChange());
        plugin.getEntityStoreRegistry().registerSystem(new OnArmorChange());

        LOGGER.atInfo().log("[TrueBackpack] CosmeticListener registered");
    }

    public static void putAttachment(@Nonnull String playerUuid,
                                     @Nonnull String slotKey,
                                     @Nonnull ModelAttachment attachment) {
        PLAYER_ATTACHMENTS.compute(playerUuid, (uuid, slots) -> {
            Map<String, ModelAttachment> updated = slots;
            if (updated == null) {
                updated = Collections.synchronizedMap(new LinkedHashMap<>());
            }
            synchronized (updated) {
                updated.put(slotKey, attachment);
            }
            return updated;
        });
    }

    public static boolean hasAttachment(@Nonnull String playerUuid,
                                        @Nonnull String slotKey) {
        Map<String, ModelAttachment> slots = PLAYER_ATTACHMENTS.get(playerUuid);
        return slots != null && slots.containsKey(slotKey);
    }

    @Nullable
    public static ModelAttachment getAttachment(@Nonnull String playerUuid,
                                                @Nonnull String slotKey) {
        Map<String, ModelAttachment> slots = PLAYER_ATTACHMENTS.get(playerUuid);
        return slots == null ? null : slots.get(slotKey);
    }

    public static void removeAttachment(@Nonnull String playerUuid,
                                        @Nonnull String slotKey) {
        if (!PLAYER_ATTACHMENTS.containsKey(playerUuid)) {
            return;
        }

        PLAYER_ATTACHMENTS.computeIfPresent(playerUuid, (uuid, slots) -> {
            synchronized (slots) {
                slots.remove(slotKey);
                return slots.isEmpty() ? null : slots;
            }
        });

        scheduleRebuildForUuid(playerUuid);
    }

    public static void onPlayerLeave(@Nonnull String playerUuid) {
        PLAYER_ATTACHMENTS.remove(playerUuid);
        PREVIOUS_INJECTED.remove(playerUuid);
        PLAYER_BASE_MODEL_ASSETS.remove(playerUuid);
        REBUILT_THIS_TICK.remove(playerUuid);
    }

    public static void registerExtraAnimations(@Nonnull String animationId,
                                               @Nonnull ModelAsset.AnimationSet animationSet) {
        EXTRA_ANIMATION_ENTRIES.put(animationId, animationSet);
    }

    public static boolean isProcessing() {
        return Boolean.TRUE.equals(PROCESSING.get());
    }

    public static boolean wasRebuiltSinceLastTick(@Nonnull String playerUuid) {
        return REBUILT_THIS_TICK.remove(playerUuid);
    }

    public static void scheduleRebuild(@Nonnull Player player,
                                       @Nonnull Store<EntityStore> store,
                                       @Nonnull Ref<EntityStore> ref,
                                       @Nonnull String playerUuid) {
        scheduleRebuild(player, store, ref, playerUuid, RebuildMode.PLAYER_COSMETICS);
    }

    public static void scheduleAttachmentRebuild(@Nonnull Player player,
                                                 @Nonnull Store<EntityStore> store,
                                                 @Nonnull Ref<EntityStore> ref,
                                                 @Nonnull String playerUuid) {
        scheduleRebuild(player, store, ref, playerUuid, RebuildMode.ATTACHMENTS_ONLY);
    }

    private static void scheduleRebuild(@Nonnull Player player,
                                        @Nonnull Store<EntityStore> store,
                                        @Nonnull Ref<EntityStore> ref,
                                        @Nonnull String playerUuid,
                                        @Nonnull RebuildMode mode) {
        World world = player.getWorld();
        Runnable task = () -> runProtectedRebuild(store, ref, playerUuid, mode);

        if (world == null) {
            task.run();
            return;
        }

        world.execute(task);
    }

    public static void scheduleRebuildForUuid(@Nonnull String playerUuid) {
        UUID uuid = parseUuid(playerUuid);
        if (uuid == null) {
            return;
        }

        PlayerRef playerRef = Universe.get().getPlayer(uuid);
        if (playerRef == null) {
            return;
        }

        UUID worldUuid = playerRef.getWorldUuid();
        if (worldUuid == null) {
            return;
        }

        World world = Universe.get().getWorld(worldUuid);
        if (world == null) {
            return;
        }

        Ref<EntityStore> ref = playerRef.getReference();
        if (isInvalid(ref)) {
            return;
        }

        Store<EntityStore> store = ref.getStore();

        world.execute(() -> {
            if (!ref.isValid()) {
                return;
            }

            Player player = store.getComponent(ref, Player.getComponentType());
            if (player != null) {
                scheduleRebuild(player, store, ref, playerUuid, RebuildMode.ATTACHMENTS_ONLY);
            }
        });
    }

    private static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        if (isProcessing()) {
            return;
        }

        Player player = event.getPlayer();
        Ref<EntityStore> ref = player.getReference();
        if (isInvalid(ref)) {
            return;
        }

        Store<EntityStore> store = ref.getStore();
        String playerUuid = resolveUuid(store, ref);
        if (playerUuid != null) {
            rememberBaseModelAsset(store, ref, playerUuid);
            scheduleRebuild(player, store, ref, playerUuid);
        }
    }

    public static final class OnPlayerSettingsChange extends RebuildOnChangeSystem<PlayerSettings> {

        @Nonnull
        @Override
        public ComponentType<EntityStore, PlayerSettings> componentType() {
            return PlayerSettings.getComponentType();
        }
    }

    public static final class OnPlayerSkinChange extends RebuildOnChangeSystem<PlayerSkinComponent> {

        @Nonnull
        @Override
        public ComponentType<EntityStore, PlayerSkinComponent> componentType() {
            return PlayerSkinComponent.getComponentType();
        }
    }

    public static final class OnModelChange extends RebuildOnChangeSystem<ModelComponent> {

        @Nonnull
        @Override
        public ComponentType<EntityStore, ModelComponent> componentType() {
            return ModelComponent.getComponentType();
        }

        @Override
        public void onComponentSet(@Nonnull Ref<EntityStore> ref,
                                   @Nullable ModelComponent oldComponent,
                                   @Nonnull ModelComponent newComponent,
                                   @Nonnull Store<EntityStore> store,
                                   @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            rememberPreviousModelAsset(store, ref, oldComponent);
            handleChange(ref, store, commandBuffer, rebuildMode());
        }

        @Override
        protected RebuildMode rebuildMode() {
            return RebuildMode.ATTACHMENTS_ONLY;
        }
    }

    public static final class OnArmorChange extends EntityEventSystem<EntityStore, InventoryChangeEvent> {

        public OnArmorChange() {
            super(InventoryChangeEvent.class);
        }

        @Override
        public void handle(
                int index,
                @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer,
                @Nonnull InventoryChangeEvent event) {
            if (isProcessing()) {
                return;
            }

            if (event.getComponentType() != InventoryComponent.Armor.getComponentType()) {
                return;
            }

            Player player = archetypeChunk.getComponent(index, Player.getComponentType());
            if (player == null) {
                return;
            }

            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            String playerUuid = resolveUuid(store, ref);
            if (playerUuid != null) {
                scheduleRebuild(player, store, ref, playerUuid);
            }
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return InventoryComponent.Armor.getComponentType();
        }
    }

    private abstract static class RebuildOnChangeSystem<T extends Component<EntityStore>>
            extends RefChangeSystem<EntityStore, T> {

        @Override
        public @Nonnull Query<EntityStore> getQuery() {
            return QUERY;
        }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref,
                                     @Nonnull T component,
                                     @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            handleChange(ref, store, commandBuffer, rebuildMode());
        }

        @Override
        public void onComponentSet(@Nonnull Ref<EntityStore> ref,
                                   @Nullable T oldComponent,
                                   @Nonnull T newComponent,
                                   @Nonnull Store<EntityStore> store,
                                   @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            handleChange(ref, store, commandBuffer, rebuildMode());
        }

        @Override
        public void onComponentRemoved(@Nonnull Ref<EntityStore> ref,
                                       @Nonnull T component,
                                       @Nonnull Store<EntityStore> store,
                                       @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        }

        protected RebuildMode rebuildMode() {
            return RebuildMode.PLAYER_COSMETICS;
        }

        protected static void handleChange(@Nonnull Ref<EntityStore> ref,
                                           @Nonnull Store<EntityStore> store,
                                           @Nonnull CommandBuffer<EntityStore> commandBuffer,
                                           @Nonnull RebuildMode mode) {
            if (isProcessing()) {
                return;
            }

            Player player = commandBuffer.getComponent(ref, Player.getComponentType());
            if (player == null) {
                return;
            }

            String playerUuid = resolveUuid(store, ref);
            if (playerUuid != null) {
                scheduleRebuild(player, store, ref, playerUuid, mode);
            }
        }
    }

    private static void runProtectedRebuild(@Nonnull Store<EntityStore> store,
                                            @Nonnull Ref<EntityStore> ref,
                                            @Nonnull String playerUuid,
                                            @Nonnull RebuildMode mode) {
        if (!ref.isValid()) {
            return;
        }

        PROCESSING.set(true);

        try {
            rebuildModel(store, ref, playerUuid, mode);
            REBUILT_THIS_TICK.add(playerUuid);
        } finally {
            PROCESSING.set(false);
        }
    }

    private static void rebuildModel(@Nonnull Store<EntityStore> store,
                                     @Nonnull Ref<EntityStore> ref,
                                     @Nonnull String playerUuid,
                                     @Nonnull RebuildMode mode) {
        ModelComponent modelComponent = store.getComponent(ref, ModelComponent.getComponentType());
        if (modelComponent == null) {
            return;
        }

        PlayerSkinComponent skinComponent = store.getComponent(ref, PlayerSkinComponent.getComponentType());
        Model current = modelComponent.getModel();
        PlayerSkin skin = skinComponent == null ? null : skinComponent.getPlayerSkin();
        List<ModelAttachment> attachments = current.getAttachments().length == 0
                ? new ArrayList<>()
                : new ArrayList<>(Arrays.asList(current.getAttachments()));

        List<ModelAttachment> previous = PREVIOUS_INJECTED.remove(playerUuid);
        if (previous != null) {
            removePreviousAttachments(attachments, previous);
        }

        boolean isExternalModel = hasExternalModel(playerUuid, current);
        boolean rebuildPlayerCosmetics = mode == RebuildMode.PLAYER_COSMETICS
                && skin != null
                && !isExternalModel;
        BodySkinData body = rebuildPlayerCosmetics
                ? resolveBodySkinData(skin, current)
                : new BodySkinData("", current.getGradientSet(), current.getTexture());
        List<ModelAttachment> injected;
        if (rebuildPlayerCosmetics) {
            injected = buildInjectedAttachments(store, ref, playerUuid, skin, body.gradientId(), attachments);
        } else {
            injected = snapshotPlayerAttachments(playerUuid);
        }

        attachments.addAll(injected);

        if (!injected.isEmpty()) {
            PREVIOUS_INJECTED.put(playerUuid, injected);
        }

        if (hasSameRebuildState(current, attachments, body)) {
            return;
        }

        ModelAttachment[] attachmentArray = attachments.toArray(new ModelAttachment[0]);
        Model rebuilt = needsFullCopy(current, body)
                ? copyModelWithAttachments(current, attachmentArray, body)
                : current.withAttachments(attachmentArray, current.getConditionalAttachmentIds());
        store.replaceComponent(ref, ModelComponent.getComponentType(), new ModelComponent(rebuilt));
    }

    private static boolean needsFullCopy(@Nonnull Model current,
                                         @Nonnull BodySkinData body) {
        if (body.gradientSet() != null && !Objects.equals(current.getGradientSet(), body.gradientSet())) {
            return true;
        }
        if (!body.gradientId().isEmpty() && !Objects.equals(current.getGradientId(), body.gradientId())) {
            return true;
        }
        if (body.texture() != null && !Objects.equals(current.getTexture(), body.texture())) {
            return true;
        }

        Map<String, ModelAsset.AnimationSet> animations = current.getAnimationSetMap();
        for (Map.Entry<String, ModelAsset.AnimationSet> extra : EXTRA_ANIMATION_ENTRIES.entrySet()) {
            if (animations.get(extra.getKey()) != extra.getValue()) {
                return true;
            }
        }
        return false;
    }

    private static void rememberPreviousModelAsset(@Nonnull Store<EntityStore> store,
                                                   @Nonnull Ref<EntityStore> ref,
                                                   @Nullable ModelComponent previous) {
        if (previous == null) {
            return;
        }

        String playerUuid = resolveUuid(store, ref);
        String previousAsset = previous.getModel().getModelAssetId();
        if (playerUuid != null && previousAsset != null) {
            PLAYER_BASE_MODEL_ASSETS.putIfAbsent(playerUuid, previousAsset);
        }
    }

    private static void rememberBaseModelAsset(@Nonnull Store<EntityStore> store,
                                               @Nonnull Ref<EntityStore> ref,
                                               @Nonnull String playerUuid) {
        ModelComponent modelComponent = store.getComponent(ref, ModelComponent.getComponentType());
        if (modelComponent == null) {
            return;
        }

        String modelAsset = modelComponent.getModel().getModelAssetId();
        if (modelAsset != null) {
            PLAYER_BASE_MODEL_ASSETS.putIfAbsent(playerUuid, modelAsset);
        }
    }

    private static boolean hasExternalModel(@Nonnull String playerUuid,
                                            @Nonnull Model current) {
        String baseAsset = PLAYER_BASE_MODEL_ASSETS.get(playerUuid);
        return baseAsset == null || !Objects.equals(baseAsset, current.getModelAssetId());
    }

    private static void removePreviousAttachments(@Nonnull List<ModelAttachment> current,
                                                  @Nonnull List<ModelAttachment> previous) {
        for (ModelAttachment injected : previous) {
            for (int index = 0; index < current.size(); index++) {
                if (sameAttachment(current.get(index), injected)) {
                    current.remove(index);
                    break;
                }
            }
        }
    }

    private static boolean sameAttachment(@Nullable ModelAttachment left,
                                          @Nullable ModelAttachment right) {
        if (left == right) {
            return true;
        }
        return left != null && right != null
                && Objects.equals(left.getModel(), right.getModel())
                && Objects.equals(left.getTexture(), right.getTexture())
                && Objects.equals(left.getGradientSet(), right.getGradientSet())
                && Objects.equals(left.getGradientId(), right.getGradientId())
                && Double.compare(left.getWeight(), right.getWeight()) == 0;
    }

    @Nonnull
    private static List<ModelAttachment> snapshotPlayerAttachments(@Nonnull String playerUuid) {
        Map<String, ModelAttachment> extras = PLAYER_ATTACHMENTS.get(playerUuid);
        if (extras == null || extras.isEmpty()) {
            return new ArrayList<>();
        }
        synchronized (extras) {
            return new ArrayList<>(extras.values());
        }
    }

    private static boolean hasSameRebuildState(@Nonnull Model current,
                                               @Nonnull List<ModelAttachment> attachments,
                                               @Nonnull BodySkinData body) {
        return Arrays.equals(current.getAttachments(), attachments.toArray(new ModelAttachment[0]))
                && Objects.equals(current.getGradientSet(), body.gradientSet() != null
                        ? body.gradientSet() : current.getGradientSet())
                && Objects.equals(current.getGradientId(), !body.gradientId().isEmpty()
                        ? body.gradientId() : current.getGradientId())
                && Objects.equals(current.getTexture(), body.texture() != null
                        ? body.texture() : current.getTexture());
    }

    @Nonnull
    private static List<ModelAttachment> buildInjectedAttachments(@Nonnull Store<EntityStore> store,
                                                                  @Nonnull Ref<EntityStore> ref,
                                                                  @Nonnull String playerUuid,
                                                                  @Nonnull PlayerSkin skin,
                                                                  @Nonnull String bodyGradientId,
                                                                  @Nonnull List<ModelAttachment> currentAttachments) {
        PlayerSettings settings = store.getComponent(ref, PlayerSettings.getComponentType());
        CosmeticRegistry registry = CosmeticsModule.get().getRegistry();
        Set<Cosmetic> hiddenCosmetics = resolveHiddenCosmetics(store, ref, settings);
        List<ModelAttachment> restored = new ArrayList<>();
        List<ModelAttachment> injected = new ArrayList<>();

        removeRegisteredSkinAttachments(currentAttachments, registry);
        restoreSkinAttachments(restored, skin, hiddenCosmetics, bodyGradientId);

        for (ModelAttachment attachment : restored) {
            upsertAttachmentByModel(currentAttachments, attachment);
        }

        injected.addAll(snapshotPlayerAttachments(playerUuid));

        return injected;
    }

    private static Set<String> getRegisteredSkinModels(@Nonnull CosmeticRegistry registry) {
        if (CACHED_SKIN_MODELS == null) {
            Set<String> models = new HashSet<>(128);
            collectModels(models, registry.getSkinFeatures());
            collectModels(models, registry.getFaces());
            collectModels(models, registry.getMouths());
            collectModels(models, registry.getEars());
            collectModels(models, registry.getEyebrows());
            collectModels(models, registry.getEyes());
            collectModels(models, registry.getUnderwear());
            collectModels(models, registry.getHaircuts());
            collectModels(models, registry.getFacialHairs());
            collectModels(models, registry.getCapes());
            collectModels(models, registry.getFaceAccessories());
            collectModels(models, registry.getGloves());
            collectModels(models, registry.getHeadAccessories());
            collectModels(models, registry.getOverpants());
            collectModels(models, registry.getOvertops());
            collectModels(models, registry.getPants());
            collectModels(models, registry.getShoes());
            collectModels(models, registry.getUndertops());
            collectModels(models, registry.getEarAccessories());
            CACHED_SKIN_MODELS = Collections.unmodifiableSet(models);
        }
        return CACHED_SKIN_MODELS;
    }

    private static void removeRegisteredSkinAttachments(@Nonnull List<ModelAttachment> attachments,
                                                        @Nonnull CosmeticRegistry registry) {
        Set<String> models = getRegisteredSkinModels(registry);

        attachments.removeIf(attachment -> {
            String model = attachment.getModel();
            return model != null
                    && (models.contains(model) || model.startsWith("Items/Hats/InnerHair_"));
        });
    }

    private static void collectModels(@Nonnull Set<String> models,
                                      @Nonnull Map<String, PlayerSkinPart> registry) {
        for (PlayerSkinPart part : registry.values()) {
            if (part.getModel() != null) {
                models.add(part.getModel());
            }

            if (part.getVariants() == null) {
                continue;
            }

            for (PlayerSkinPart.Variant variant : part.getVariants().values()) {
                if (variant.getModel() != null) {
                    models.add(variant.getModel());
                }
            }
        }
    }

    @Nonnull
    private static Model copyModelWithAttachments(@Nonnull Model current,
                                                  @Nonnull ModelAttachment[] attachments,
                                                  @Nonnull BodySkinData body) {
        String gradientSet = body.gradientSet() != null ? body.gradientSet() : current.getGradientSet();
        String gradientId = !body.gradientId().isEmpty() ? body.gradientId() : current.getGradientId();
        String texture = body.texture() != null ? body.texture() : current.getTexture();

        Map<String, ModelAsset.AnimationSet> animationSetMap = current.getAnimationSetMap();
        if (!EXTRA_ANIMATION_ENTRIES.isEmpty()) {
            animationSetMap = new LinkedHashMap<>(animationSetMap);
            animationSetMap.putAll(EXTRA_ANIMATION_ENTRIES);
        }

        return new Model(
                current.getModelAssetId(),
                current.getScale(),
                current.getRandomAttachmentIds(),
                current.getConditionalAttachmentIds(),
                attachments,
                current.getBoundingBox(),
                current.getModel(),
                texture,
                gradientSet,
                gradientId,
                current.getEyeHeight(),
                current.getCrouchOffset(),
                current.getSittingOffset(),
                current.getSleepingOffset(),
                animationSetMap,
                current.getCamera(),
                current.getLight(),
                current.getParticles(),
                current.getTrails(),
                current.getBlockCollisionEffects(),
                current.getPhysicsValues(),
                current.getDetailBoxes(),
                current.getPhobia(),
                current.getPhobiaModelAssetId()
        );
    }

    @Nonnull
    private static BodySkinData resolveBodySkinData(@Nonnull PlayerSkin skin,
                                                    @Nonnull Model current) {
        if (skin.bodyCharacteristic == null) {
            return new BodySkinData("", null, null);
        }

        String[] parts = CosmeticUtils.splitId(skin.bodyCharacteristic);
        String assetId = CosmeticUtils.part(parts, 0);
        String gradientId = CosmeticUtils.fallback(CosmeticUtils.part(parts, 1), "");

        if (assetId == null) {
            return new BodySkinData(gradientId, null, null);
        }

        PlayerSkinPart bodyPart = CosmeticsModule.get().getRegistry().getBodyCharacteristics().get(assetId);
        if (bodyPart == null) {
            return new BodySkinData(gradientId, current.getGradientSet(), current.getTexture());
        }

        return new BodySkinData(
                gradientId,
                bodyPart.getGradientSet(),
                bodyPart.getGreyscaleTexture()
        );
    }

    @Nonnull
    private static Set<Cosmetic> resolveHiddenCosmetics(@Nonnull Store<EntityStore> store,
                                                        @Nonnull Ref<EntityStore> ref,
                                                        @Nullable PlayerSettings settings) {
        Set<Cosmetic> hidden = EnumSet.noneOf(Cosmetic.class);
        InventoryComponent.Armor armorComponent = store.getComponent(ref, InventoryComponent.Armor.getComponentType());

        if (armorComponent == null) {
            return hidden;
        }

        ItemContainer armor = armorComponent.getInventory();

        for (short slot = 0; slot < armor.getCapacity(); slot++) {
            ItemStack stack = armor.getItemStack(slot);
            if (stack == null || stack.isEmpty() || stack.getItem().getArmor() == null) {
                continue;
            }

            ItemArmor itemArmor = stack.getItem().getArmor().toPacket();
            if (isArmorHidden(itemArmor, settings)) {
                continue;
            }

            if (itemArmor.cosmeticsToHide != null) {
                for (Cosmetic cosmetic : itemArmor.cosmeticsToHide) {
                    if (cosmetic != Cosmetic.Ear) {
                        hidden.add(cosmetic);
                    }
                }
            }
        }

        return hidden;
    }

    private static boolean isArmorHidden(@Nonnull ItemArmor itemArmor,
                                         @Nullable PlayerSettings settings) {
        if (settings == null) {
            return false;
        }

        return switch (itemArmor.armorSlot) {
            case Head -> settings.hideHelmet();
            case Chest -> settings.hideCuirass();
            case Hands -> settings.hideGauntlets();
            case Legs -> settings.hidePants();
        };
    }

    private static void restoreSkinAttachments(@Nonnull List<ModelAttachment> attachments,
                                               @Nonnull PlayerSkin skin,
                                               @Nonnull Set<Cosmetic> hiddenCosmetics,
                                               @Nonnull String bodyGradientId) {
        if (skin.bodyCharacteristic == null) {
            return;
        }

        CosmeticRegistry registry = CosmeticsModule.get().getRegistry();

        addSkinPart(attachments, skin.skinFeature, registry.getSkinFeatures(), bodyGradientId);
        addFacePart(attachments, skin.face, registry.getFaces(), bodyGradientId);
        addFacePart(attachments, skin.mouth, registry.getMouths(), bodyGradientId);

        addFacePart(attachments, skin.ears, registry.getEars(), bodyGradientId);
        addSkinPart(attachments, skin.eyebrows, registry.getEyebrows(), bodyGradientId);
        addSkinPart(attachments, skin.eyes, registry.getEyes(), bodyGradientId);
        addSkinPart(attachments, skin.underwear, registry.getUnderwear(), bodyGradientId);

        addHaircutPart(attachments, skin, registry, hiddenCosmetics, bodyGradientId);

        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.FacialHair, skin.facialHair, registry.getFacialHairs(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Cape, skin.cape, registry.getCapes(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.FaceAccessory, skin.faceAccessory, registry.getFaceAccessories(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Gloves, skin.gloves, registry.getGloves(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.HeadAccessory, skin.headAccessory, registry.getHeadAccessories(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Overpants, skin.overpants, registry.getOverpants(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Overtop, skin.overtop, registry.getOvertops(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Pants, skin.pants, registry.getPants(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Shoes, skin.shoes, registry.getShoes(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.Undertop, skin.undertop, registry.getUndertops(), bodyGradientId);
        addHiddenAwarePart(attachments, hiddenCosmetics, Cosmetic.EarAccessory, skin.earAccessory, registry.getEarAccessories(), bodyGradientId);
    }

    private static void addHiddenAwarePart(@Nonnull List<ModelAttachment> attachments,
                                           @Nonnull Set<Cosmetic> hiddenCosmetics,
                                           @Nonnull Cosmetic cosmetic,
                                           @Nullable String rawId,
                                           @Nonnull Map<String, PlayerSkinPart> registry,
                                           @Nonnull String bodyGradientId) {
        if (!hiddenCosmetics.contains(cosmetic)) {
            addSkinPart(attachments, rawId, registry, bodyGradientId);
        }
    }

    private static void addHaircutPart(@Nonnull List<ModelAttachment> attachments,
                                       @Nonnull PlayerSkin skin,
                                       @Nonnull CosmeticRegistry registry,
                                       @Nonnull Set<Cosmetic> hiddenCosmetics,
                                       @Nonnull String bodyGradientId) {
        if (skin.haircut == null) {
            return;
        }

        String[] parts = CosmeticUtils.splitId(skin.haircut);
        String assetId = CosmeticUtils.part(parts, 0);
        String textureId = CosmeticUtils.part(parts, 1);
        String variantId = CosmeticUtils.part(parts, 2);

        if (assetId == null) {
            return;
        }

        PlayerSkinPart part = registry.getHaircuts().get(assetId);
        if (part == null) {
            return;
        }

        if (variantId != null && textureId != null
                && part.getVariants() != null
                && !part.getVariants().containsKey(variantId)
                && part.getVariants().containsKey(textureId)) {
            String resolvedVariant = textureId;
            textureId = variantId;
            variantId = resolvedVariant;
        }

        PlayerSkinPart.HeadAccessoryType headAccessoryType = resolveHeadAccessoryType(skin, registry);
        boolean armorHidesHaircut = hiddenCosmetics.contains(Cosmetic.Haircut);

        if (headAccessoryType == PlayerSkinPart.HeadAccessoryType.FullyCovering
                && !hiddenCosmetics.contains(Cosmetic.HeadAccessory)) {
            return;
        }

        if (armorHidesHaircut && part.getHairType() != null) {
            String hairType = part.getHairType().name();
            String gradientId = textureId != null ? textureId : "Black";
            attachments.add(new ModelAttachment(
                    "Items/Hats/InnerHair_" + hairType + ".blockymodel",
                    "Items/Hats/InnerHair_" + hairType + "_Greyscale.png",
                    "Hair",
                    gradientId,
                    1.0
            ));
            return;
        }

        ModelAttachment attachment = CosmeticUtils.resolveAttachment(
                part,
                textureId,
                variantId,
                bodyGradientId
        );

        attachments.add(attachment);
    }

    @Nonnull
    private static PlayerSkinPart.HeadAccessoryType resolveHeadAccessoryType(@Nonnull PlayerSkin skin,
                                                                             @Nonnull CosmeticRegistry registry) {
        if (skin.headAccessory == null) {
            return PlayerSkinPart.HeadAccessoryType.Simple;
        }

        String assetId = CosmeticUtils.assetId(skin.headAccessory);
        if (assetId == null) {
            return PlayerSkinPart.HeadAccessoryType.Simple;
        }

        PlayerSkinPart headAccessory = registry.getHeadAccessories().get(assetId);
        return headAccessory == null ? PlayerSkinPart.HeadAccessoryType.Simple : headAccessory.getHeadAccessoryType();
    }

    private static void addSkinPart(@Nonnull List<ModelAttachment> attachments,
                                    @Nullable String rawId,
                                    @Nonnull Map<String, PlayerSkinPart> registry,
                                    @Nonnull String bodyGradientId) {
        addPart(attachments, rawId, registry, bodyGradientId, false);
    }

    private static void addFacePart(@Nonnull List<ModelAttachment> attachments,
                                    @Nullable String rawId,
                                    @Nonnull Map<String, PlayerSkinPart> registry,
                                    @Nonnull String bodyGradientId) {
        addPart(attachments, rawId, registry, bodyGradientId, true);
    }

    private static void addPart(@Nonnull List<ModelAttachment> attachments,
                                @Nullable String rawId,
                                @Nonnull Map<String, PlayerSkinPart> registry,
                                @Nonnull String bodyGradientId,
                                boolean useBodyGradientWhenMissingTexture) {
        ModelAttachment attachment = resolveSkinPartAttachment(
                rawId, registry, bodyGradientId, useBodyGradientWhenMissingTexture);
        if (attachment != null) {
            attachments.add(attachment);
        }
    }

    @Nullable
    private static ModelAttachment resolveSkinPartAttachment(
            @Nullable String rawId,
            @Nonnull Map<String, PlayerSkinPart> registry,
            @Nonnull String bodyGradientId,
            boolean useBodyGradientWhenMissingTexture) {
        if (rawId == null) {
            return null;
        }

        String[] parts = CosmeticUtils.splitId(rawId);
        String assetId = CosmeticUtils.part(parts, 0);
        if (assetId == null) {
            return null;
        }

        PlayerSkinPart part = registry.get(assetId);
        if (part == null) {
            return null;
        }

        String textureId = CosmeticUtils.part(parts, 1);
        if (textureId == null && useBodyGradientWhenMissingTexture) {
            textureId = bodyGradientId;
        }

        String variantId = CosmeticUtils.part(parts, 2);
        if (variantId != null && textureId != null
                && part.getVariants() != null
                && !part.getVariants().containsKey(variantId)
                && part.getVariants().containsKey(textureId)) {
            String resolvedVariant = textureId;
            textureId = variantId;
            variantId = resolvedVariant;
        }

        return CosmeticUtils.resolveAttachment(part, textureId, variantId, bodyGradientId);
    }

    private static void upsertAttachmentByModel(@Nonnull List<ModelAttachment> attachments,
                                                @Nonnull ModelAttachment updated) {
        String updatedModel = updated.getModel();
        if (updatedModel == null) {
            return;
        }

        for (int i = 0; i < attachments.size(); i++) {
            ModelAttachment existing = attachments.get(i);
            if (updatedModel.equals(existing.getModel())) {
                attachments.set(i, updated);
                return;
            }
        }

        attachments.add(updated);
    }

    @Nullable
    private static String resolveUuid(@Nonnull Store<EntityStore> store,
                                      @Nonnull Ref<EntityStore> ref) {
        UUIDComponent component = store.getComponent(ref, UUIDComponent.getComponentType());
        return component == null ? null : component.getUuid().toString();
    }

    @Nullable
    private static UUID parseUuid(@Nonnull String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static boolean isInvalid(@Nullable Ref<EntityStore> ref) {
        return ref == null || !ref.isValid();
    }

    private record BodySkinData(@Nonnull String gradientId,
                                @Nullable String gradientSet,
                                @Nullable String texture) {
    }

    private enum RebuildMode {
        PLAYER_COSMETICS,
        ATTACHMENTS_ONLY
    }
}
