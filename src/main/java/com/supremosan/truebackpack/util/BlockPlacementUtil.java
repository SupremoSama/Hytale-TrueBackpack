package com.supremosan.truebackpack.util;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.supremosan.truebackpack.registries.BackpackRegistry;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class BlockPlacementUtil {

    private BlockPlacementUtil() {
    }

    @Nonnull
    public static String appearanceBlockId(@Nonnull String baseBlockId, @Nullable String transmogSkin) {
        BackpackRegistry.BackpackEntry look = BackpackRegistry.getAppearance(transmogSkin);
        if (look == null || look.isHelipack() || look.blockId() == null || look.blockId().isBlank()) return baseBlockId;
        return BlockType.getAssetMap().getAsset(look.blockId()) != null ? look.blockId() : baseBlockId;
    }

    @Nullable
    public static BlockType getBlockType(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> sectionRef = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
        if (sectionRef == null || !sectionRef.isValid()) return null;

        BlockSection blockSection = sectionRef.getStore().getComponent(sectionRef, BlockSection.getComponentType());
        if (blockSection == null) return null;

        int blockId = blockSection.get(x, y, z);
        return BlockType.getAssetMap().getAsset(blockId);
    }

    public static int getRotationIndex(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> sectionRef = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
        if (sectionRef == null || !sectionRef.isValid()) return RotationTuple.NONE_INDEX;

        BlockSection blockSection = sectionRef.getStore().getComponent(sectionRef, BlockSection.getComponentType());
        if (blockSection == null) return RotationTuple.NONE_INDEX;

        return blockSection.getRotationIndex(x, y, z);
    }

    public static boolean placeBlock(
            @Nonnull World world,
            int x, int y, int z,
            @Nonnull String blockTypeId,
            @Nonnull Rotation yaw,
            @Nonnull Rotation pitch,
            @Nonnull Rotation roll) {

        BlockType blockType = BlockType.getAssetMap().getAsset(blockTypeId);
        if (blockType == null) return false;

        int index = BlockType.getAssetMap().getIndex(blockTypeId);
        if (index == AssetMapWithIndexes.NOT_FOUND) return false;

        Ref<ChunkStore> sectionRef = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
        if (sectionRef == null || !sectionRef.isValid()) return false;

        return BlockOperations.setBlock(
                world.getChunkStore(), sectionRef, x, y, z,
                index, blockType,
                RotationTuple.index(yaw, pitch, roll),
                FillerBlockUtil.NO_FILLER,
                SetBlockSettings.NONE);
    }
}
