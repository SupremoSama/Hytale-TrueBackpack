package com.supremosan.truebackpack.system;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;

public final class PlacedBackpackDisplay implements Component<EntityStore> {

    public static final PlacedBackpackDisplay INSTANCE = new PlacedBackpackDisplay();

    private static ComponentType<EntityStore, PlacedBackpackDisplay> componentType;

    private PlacedBackpackDisplay() {
    }

    public static void setComponentType(@Nonnull ComponentType<EntityStore, PlacedBackpackDisplay> type) {
        componentType = type;
    }

    @Nonnull
    public static ComponentType<EntityStore, PlacedBackpackDisplay> getComponentType() {
        return componentType;
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        return INSTANCE;
    }
}
