package com.supremosan.truebackpack.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateTranslations;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenContainerInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.supremosan.truebackpack.data.BackpackContainerState;
import com.supremosan.truebackpack.util.BlockPlacementUtil;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;

public final class OpenPlacedBackpackInteraction extends OpenContainerInteraction {

    public static final BuilderCodec<OpenPlacedBackpackInteraction> CODEC = BuilderCodec
            .builder(OpenPlacedBackpackInteraction.class, OpenPlacedBackpackInteraction::new, OpenContainerInteraction.CODEC)
            .build();

    @Override
    protected void interactWithBlock(
            @Nonnull World world,
            @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull InteractionType type,
            @Nonnull InteractionContext context,
            @Nullable ItemStack itemInHand,
            @Nonnull ChunkGrid chunkGrid,
            @Nonnull Vector3i pos,
            @Nonnull CooldownHandler cooldownHandler) {

        PlayerRef player = commandBuffer.getComponent(context.getEntity(), PlayerRef.getComponentType());
        var section = chunkGrid.getChunkSectionReferenceAtBlock(pos.x, pos.y, pos.z);
        var block = section == null || !section.isValid() ? null
                : BlockModule.getBlockEntity(chunkGrid.getStore(), section, pos.x, pos.y, pos.z);
        var state = block == null ? null : chunkGrid.getStore().getComponent(block, BackpackContainerState.getComponentType());
        var container = block == null ? null : chunkGrid.getStore().getComponent(block, ItemContainerBlock.getComponentType());
        String key = state == null || state.getCustomName() == null ? null : titleKey(world, pos);

        boolean renamed = player != null && container != null && key != null && !container.getWindows().containsKey(player.getUuid());
        if (renamed) sendTitle(player, key, state.getCustomName());

        super.interactWithBlock(world, commandBuffer, type, context, itemInHand, chunkGrid, pos, cooldownHandler);

        if (!renamed) return;
        var window = container.getWindows().get(player.getUuid());
        String original = I18nModule.get().getMessage(player.getLanguage(), key);
        if (window == null) sendTitle(player, key, original);
        else window.registerCloseEvent(_ -> sendTitle(player, key, original));
    }

    @Nullable
    public static String titleKey(@Nonnull World world, @Nonnull Vector3i pos) {
        var blockType = BlockPlacementUtil.getBlockType(world, pos.x, pos.y, pos.z);
        var item = blockType == null ? null : blockType.getItem();
        return item == null ? null : "server.items." + item.getId() + ".name";
    }

    private static void sendTitle(@Nonnull PlayerRef player, @Nonnull String key, @Nullable String title) {
        if (title != null) player.getPacketHandler().writeNoCache(new UpdateTranslations(UpdateType.AddOrUpdate, Map.of(key, title)));
    }
}
