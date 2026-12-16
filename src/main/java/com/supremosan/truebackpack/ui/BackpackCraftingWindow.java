package com.supremosan.truebackpack.ui;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.window.SimpleCraftingWindow;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.bench.BenchUpgradeRequirement;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

public final class BackpackCraftingWindow extends SimpleCraftingWindow {
    private static final String OPEN_STATE = "BackpackBenchOpen";

    private static final String ANIMATION_SET = "BackpackWorkbenchAnimations";

    private Runnable changed;
    private Ref<EntityStore> worker;
    private String workerAnimation;

    public BackpackCraftingWindow(ChunkGrid chunkGrid, int x, int y, int z, int rotation, BlockType type, BenchBlock block) {
        super(chunkGrid, x, y, z, rotation, type, block);
    }

    public void onChanged(Runnable changed) { this.changed = changed; }
    public void playOpenAnimation(World world) { super.setBlockInteractionState(OPEN_STATE, world); }
    public void startWorker(Ref<EntityStore> worker) {
        this.worker = worker;
        animateWorker("Open", false);
    }
    public String benchId() { return bench.getId(); }
    public int tier() { return getBenchTierLevel(); }
    public boolean isMaster() { return benchId().equals("Backpack_Workbench_Master") || tier() >= 2; }
    public BenchUpgradeRequirement upgradeRequirement() {
        var tier = bench.getTierLevel(tier());
        return tier == null ? null : tier.getUpgradeRequirement();
    }

    @Override
    public void setBlockInteractionState(String state, World world) {
        super.setBlockInteractionState(state, world);
        var motion = isMaster() ? "Hammer" : "Sew";
        switch (state) {
            case "CraftCompleted" -> animateWorker(motion, true);
            case "CraftCompletedInstant" -> animateWorker(motion + "Once", false);
            case "BenchUpgrading" -> animateWorker("Upgrade", true);
            default -> stopWorker();
        }
    }

    @Override
    public void updateBenchTierLevel(int tier) {
        super.updateBenchTierLevel(tier);
        stopWorker();
    }

    @Override
    public void onClose0(Ref<EntityStore> ref, ComponentAccessor<EntityStore> accessor) {
        super.onClose0(ref, accessor);
        stopWorker();
        worker = null;
    }

    private void animateWorker(String animation, boolean looping) {
        if (!canAnimateWorker() || looping && animation.equals(workerAnimation)) return;
        workerAnimation = animation;
        AnimationUtils.playAnimation(worker, AnimationSlot.Action, ANIMATION_SET, animation, true, worker.getStore());
    }

    private void stopWorker() {
        if (workerAnimation == null) return;
        workerAnimation = null;
        if (canAnimateWorker()) AnimationUtils.stopAnimation(worker, AnimationSlot.Action, true, worker.getStore());
    }

    private boolean canAnimateWorker() {
        return worker != null && worker.isValid()
                && worker.getStore().getComponent(worker, NetworkId.getComponentType()) != null;
    }

    @Override
    protected void invalidate() {
        super.invalidate();
        if (changed != null) changed.run();
    }
}
