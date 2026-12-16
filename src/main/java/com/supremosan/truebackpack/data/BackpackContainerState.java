package com.supremosan.truebackpack.data;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public class BackpackContainerState implements Component<ChunkStore> {

    private static ComponentType<ChunkStore, BackpackContainerState> componentType;
    public transient SimpleItemContainer pendingContainer;
    @Nullable
    public transient Ref<EntityStore> display;
    public transient boolean displayOpen;
    public transient boolean displayQueued;
    public transient boolean displayFailed;

    public static final BuilderCodec<BackpackContainerState> CODEC = BuilderCodec
            .builder(BackpackContainerState.class, BackpackContainerState::new)
            .append(new KeyedCodec<>("Custom", Codec.BOOLEAN),
                    (state, o) -> state.custom = o,
                    state -> state.custom)
            .add()
            .append(new KeyedCodec<>("AllowViewing", Codec.BOOLEAN),
                    (state, o) -> state.allowViewing = o,
                    state -> state.allowViewing)
            .add()
            .append(new KeyedCodec<>("Droplist", Codec.STRING),
                    (state, o) -> state.droplist = o,
                    state -> state.droplist)
            .add()
            .append(new KeyedCodec<>("ItemContainer", SimpleItemContainer.CODEC),
                    (state, o) -> state.itemContainer = o,
                    state -> state.itemContainer)
            .add()
            .append(new KeyedCodec<>("Capacity", Codec.SHORT),
                    (state, o) -> state.capacity = o,
                    state -> state.capacity)
            .add()
            .append(new KeyedCodec<>("BackpackBlockId", Codec.STRING),
                    (state, o) -> state.cachedBlockId = o,
                    state -> state.cachedBlockId)
            .add()
            .append(new KeyedCodec<>("TransmogSkin", Codec.STRING),
                    (state, o) -> state.transmogSkin = o,
                    state -> state.transmogSkin)
            .add()
            .append(new KeyedCodec<>("UpgradeLevel", Codec.INTEGER),
                    (state, o) -> state.upgradeLevel = (o != null ? o : 0),
                    state -> state.upgradeLevel)
            .add()
            .append(new KeyedCodec<>("CustomName", Codec.STRING), (s, v) -> s.customName = v, s -> s.customName).add()
            .append(new KeyedCodec<>("PaintColor", Codec.STRING), (s, v) -> s.paintColor = v, s -> s.paintColor).add()
            .build();

    @Nullable
    private String cachedBlockId;
    @Nullable
    private String transmogSkin;
    private String customName;
    private String paintColor;
    private int upgradeLevel;
    private boolean custom;
    private boolean allowViewing;
    @Nullable
    private String droplist;
    @Nullable
    private SimpleItemContainer itemContainer;
    private short capacity = 20;

    public BackpackContainerState() {
    }

    public BackpackContainerState(BackpackContainerState other) {
        this.cachedBlockId = other.cachedBlockId;
        this.transmogSkin = other.transmogSkin;
        this.upgradeLevel = other.upgradeLevel;
        this.customName = other.customName;
        this.paintColor = other.paintColor;
        this.custom = other.custom;
        this.allowViewing = other.allowViewing;
        this.droplist = other.droplist;
        this.capacity = other.capacity;
        this.itemContainer = other.itemContainer != null ? other.itemContainer.clone() : null;
    }

    public static void setComponentType(ComponentType<ChunkStore, BackpackContainerState> type) {
        componentType = type;
    }

    public static ComponentType<ChunkStore, BackpackContainerState> getComponentType() {
        return componentType;
    }

    @Nullable
    public String getCachedBlockId() {
        return cachedBlockId;
    }

    public void setCachedBlockId(@Nullable String cachedBlockId) {
        this.cachedBlockId = cachedBlockId;
    }

    @Nullable
    public String getTransmogSkin() {
        return transmogSkin;
    }

    public void setTransmogSkin(@Nullable String transmogSkin) {
        this.transmogSkin = transmogSkin;
    }

    public String getCustomName() { return customName; }
    public void setCustomName(String name) { customName = com.supremosan.truebackpack.factory.BackpackItemFactory.normalizeName(name); }
    public String getPaintColor() { return paintColor; }
    public void setPaintColor(String color) { paintColor = com.supremosan.truebackpack.factory.BackpackItemFactory.normalizeColor(color); }

    public int getUpgradeLevel() {
        return upgradeLevel;
    }

    public void setUpgradeLevel(int upgradeLevel) {
        this.upgradeLevel = upgradeLevel;
    }

    @Nonnull
    @Override
    public Component<ChunkStore> clone() {
        return new BackpackContainerState(this);
    }
}