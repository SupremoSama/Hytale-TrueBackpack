package com.supremosan.truebackpack.listener;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.supremosan.custominventory.api.PlayerModel;
import com.supremosan.truebackpack.TrueBackpack;
import com.supremosan.truebackpack.cosmetic.CosmeticPreferenceUtils;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class QuiverListener {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private static final String ATTACHMENT_SLOT_KEY = "truebackpack:quiver";
    private static final String ARROW_ID_FRAGMENT = "Weapon_Arrow";

    /**
     * Fewest arrows carried for each arrow drawn in the quiver: 1 shows one arrow, 2-9 two,
     * 10-19 three, 20-39 four, 40-79 five, 80 or more six. One model per count
     * (tools/motion/build_quiver_motion.py builds them).
     */
    private static final int[] ARROWS_PER_SHOWN = {1, 2, 10, 20, 40, 80};

    private static final ModelAttachment[] QUIVER_ATTACHMENTS =
            quiverModels("Items/Quivers/Back_Quiver", "Items/Back/Quiver_Texture.png");

    private static final ModelAttachment[] QUIVER_BACKPACK_ATTACHMENTS =
            quiverModels("Items/Quivers/Horizontal_Quiver", "Items/Quivers/Horizontal_Quiver_Texture.png");

    /** Arrows drawn in each player's quiver, 0 when they carry none. */
    private static final Map<String, Integer> PLAYER_ARROWS_SHOWN = new ConcurrentHashMap<>();

    private QuiverListener() {}

    private static ModelAttachment[] quiverModels(@Nonnull String model, @Nonnull String texture) {
        ModelAttachment[] models = new ModelAttachment[ARROWS_PER_SHOWN.length];
        for (int i = 0; i < models.length; i++) {
            models[i] = new ModelAttachment(model + "_" + (i + 1) + ".blockymodel", texture, null, null, 1.0);
        }
        return models;
    }

    static int arrowsShown(int arrowCount) {
        int shown = 0;
        while (shown < ARROWS_PER_SHOWN.length && arrowCount >= ARROWS_PER_SHOWN[shown]) shown++;
        return shown;
    }

    public static void register(@Nonnull TrueBackpack plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new InventoryChangeSystem());
        plugin.getEntityStoreRegistry().registerSystem(new PlayerRemoveSystem());
        BackpackArmorListener.addEquipChangeListener(QuiverListener::onBackpackEquipChange);
        LOGGER.atInfo().log("[TrueBackpack] QuiverListener registered");
    }

    public static void syncQuiverAttachment(@Nonnull String playerUuid,
                                            @Nonnull Player player,
                                            @Nonnull Store<EntityStore> store,
                                            @Nonnull Ref<EntityStore> ref) {
        InventoryComponent.Hotbar hotbarComp = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        InventoryComponent.Storage storageComp = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
        InventoryComponent.Backpack backpackComp = store.getComponent(ref, InventoryComponent.Backpack.getComponentType());

        int shown = arrowsShown(countArrows(hotbarComp, storageComp, backpackComp));
        PLAYER_ARROWS_SHOWN.put(playerUuid, shown);

        updateQuiver(playerUuid, store, ref, shown);
    }

    private static void onBackpackEquipChange(@Nonnull String playerUuid,
                                              @Nonnull Player player,
                                              @Nonnull Store<EntityStore> store,
                                              @Nonnull Ref<EntityStore> ref) {
        int shown = PLAYER_ARROWS_SHOWN.getOrDefault(playerUuid, 0);
        updateQuiver(playerUuid, store, ref, shown);
    }

    private static void handleInventoryChange(@Nonnull Ref<EntityStore> ref,
                                              @Nonnull Store<EntityStore> store) {
        UUIDComponent uuidComponent = store.getComponent(ref, UUIDComponent.getComponentType());
        if (uuidComponent == null) return;

        String playerUuid = uuidComponent.getUuid().toString();
        if (PlayerModel.isRebuilding()) return;

        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) return;

        InventoryComponent.Hotbar hotbarComp = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        InventoryComponent.Storage storageComp = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
        InventoryComponent.Backpack backpackComp = store.getComponent(ref, InventoryComponent.Backpack.getComponentType());

        int shownNow = arrowsShown(countArrows(hotbarComp, storageComp, backpackComp));
        int shownBefore = PLAYER_ARROWS_SHOWN.getOrDefault(playerUuid, 0);

        if (shownNow == shownBefore) return;

        PLAYER_ARROWS_SHOWN.put(playerUuid, shownNow);
        updateQuiver(playerUuid, store, ref, shownNow);
    }

    private static void updateQuiver(@Nonnull String playerUuid,
                                     @Nonnull Store<EntityStore> store,
                                     @Nonnull Ref<EntityStore> ref,
                                     int arrowsShown) {
        boolean visible = CosmeticPreferenceUtils.isQuiverVisible(store, ref);
        UUID uuid = UUID.fromString(playerUuid);

        if (arrowsShown <= 0 || !visible) {
            PlayerModel.removeAttachment(uuid, ATTACHMENT_SLOT_KEY);
            return;
        }

        ModelAttachment[] models = BackpackArmorListener.hasEquippedBackpack(playerUuid)
                ? QUIVER_BACKPACK_ATTACHMENTS
                : QUIVER_ATTACHMENTS;
        PlayerModel.putAttachment(uuid, ATTACHMENT_SLOT_KEY, models[Math.min(arrowsShown, models.length) - 1]);
    }

    private static int countArrows(
            @Nullable InventoryComponent.Hotbar hotbarComp,
            @Nullable InventoryComponent.Storage storageComp,
            @Nullable InventoryComponent.Backpack backpackComp) {
        ItemContainer[] containers = {
                hotbarComp != null ? hotbarComp.getInventory() : null,
                storageComp != null ? storageComp.getInventory() : null,
                backpackComp != null ? backpackComp.getInventory() : null
        };

        int total = 0;
        for (ItemContainer container : containers) {
            if (container == null) continue;
            for (short slot = 0; slot < container.getCapacity(); slot++) {
                ItemStack stack = container.getItemStack(slot);
                if (stack == null || stack.isEmpty()) continue;
                if (stack.getItemId().contains(ARROW_ID_FRAGMENT)) total += stack.getQuantity();
            }
        }

        return total;
    }

    public static class InventoryChangeSystem extends EntityEventSystem<EntityStore, InventoryChangeEvent> {

        public InventoryChangeSystem() {
            super(InventoryChangeEvent.class);
        }

        @Override
        public void handle(int index,
                           @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                           @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> commandBuffer,
                           @Nonnull InventoryChangeEvent event) {
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            handleInventoryChange(ref, store);
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }
    }

    public static class PlayerRemoveSystem extends RefSystem<EntityStore> {

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref,
                                  @Nonnull AddReason reason,
                                  @Nonnull Store<EntityStore> store,
                                  @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref,
                                   @Nonnull RemoveReason reason,
                                   @Nonnull Store<EntityStore> store,
                                   @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            UUIDComponent uuidComp = store.getComponent(ref, UUIDComponent.getComponentType());
            if (uuidComp == null) return;

            PLAYER_ARROWS_SHOWN.remove(uuidComp.getUuid().toString());
            PlayerModel.removeAttachment(uuidComp.getUuid(), ATTACHMENT_SLOT_KEY);
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }
    }
}
