package com.supremosan.truebackpack.system;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.util.MathUtil;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.LivingEntity;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.supremosan.custominventory.api.ExtraEquipment;
import com.supremosan.custominventory.render.PlayerModelRenderer;
import com.supremosan.truebackpack.registries.HatRegistry;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class HatLightSystem extends EntityTickingSystem<EntityStore> {

    public static final String SOUND_ON = "SFX_Torch_Ignite";
    public static final String SOUND_OFF = "SFX_Torch_Off";

    private static final float LOW_FUEL = 0.25f;
    private static final float LOWEST_BRIGHTNESS = 0.5f;
    private static final int WATER_CHECK_TICKS = 5;

    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

    private static final class State {
        private volatile boolean lit = true;
        private int ticks;
        private ColorLight applied;
    }

    public static boolean isLit(@Nonnull UUID player) {
        State state = STATES.get(player);
        return state == null || state.lit;
    }

    public static void onPlayerRemove(@Nonnull UUID player) {
        STATES.remove(player);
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
            if (removed != null) clear(ref, removed, commandBuffer);
            return;
        }

        State state = STATES.computeIfAbsent(uuid, _ -> new State());
        if (state.ticks++ % WATER_CHECK_TICKS == 0) {
            boolean lit = !isUnderFluid(ref, commandBuffer);
            if (lit != state.lit) {
                state.lit = lit;
                playSound(ref, lit ? SOUND_ON : SOUND_OFF, commandBuffer);
                PlayerModelRenderer.requestRebuild(ref, store, PlayerModelRenderer.Mode.ATTACHMENTS);
            }
        }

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
