package com.supremosan.truebackpack;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.supremosan.truebackpack.registries.BackpackRegistry;
import com.supremosan.truebackpack.commands.ReloadBackpackCommand;
import com.supremosan.truebackpack.commands.SetBackpackModelCommand;
import com.supremosan.truebackpack.commands.SetHelipackFuelCommand;
import com.supremosan.truebackpack.commands.ToggleCosmeticCommand;
import com.supremosan.truebackpack.commands.BackpackWorkbenchCommand;
import com.supremosan.truebackpack.config.backpack.BackpackConfigService;
import com.supremosan.truebackpack.config.hat.HatConfigService;
import com.supremosan.truebackpack.cosmetic.CosmeticPreference;
import com.supremosan.truebackpack.data.BackpackContainerState;
import com.supremosan.truebackpack.events.BackpackDeathEvent;
import com.supremosan.truebackpack.events.BackpackDeathKeeper;
import com.supremosan.truebackpack.config.settings.TrueBackpackSettings;
import com.supremosan.truebackpack.commands.KeepBackpackOnDeathCommand;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.supremosan.truebackpack.interactions.BackpackInteraction;
import com.supremosan.truebackpack.listener.BackpackArmorListener;
import com.supremosan.truebackpack.listener.BackpackNestingListener;
import com.supremosan.truebackpack.listener.BackpackTooltipListener;
import com.supremosan.truebackpack.listener.HatArmorListener;
import com.supremosan.truebackpack.listener.QuiverListener;
import com.supremosan.truebackpack.listener.SortPinListener;
import com.supremosan.truebackpack.interactions.OpenPlacedBackpackInteraction;
import com.supremosan.truebackpack.system.BackpackContainerSystem;
import com.supremosan.truebackpack.system.PlacedBackpackDisplay;
import com.supremosan.truebackpack.system.PlacedBackpackSystem;
import com.supremosan.truebackpack.system.HatDurabilitySystem;
import com.supremosan.truebackpack.system.HatLightSystem;
import com.supremosan.truebackpack.system.HelipackFlySystem;

import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class TrueBackpack extends JavaPlugin {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Logger JUL = Logger.getLogger("TrueBackpack");

    public TrueBackpack(JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        com.supremosan.custominventory.CustomInventoryPlugin.get();
        try {
            BackpackConfigService.reloadAndRegister(JUL);
            HatConfigService.reloadAndRegister(JUL);
            TrueBackpackSettings.reload();
        } catch (Exception e) {
            JUL.log(Level.SEVERE, "[TrueBackpack] Failed to load configs", e);
        }

        this.getCodecRegistry(Interaction.CODEC).register(
                "TrueBackpack_BackpackInteraction",
                BackpackInteraction.class,
                BackpackInteraction.CODEC);

        this.getCodecRegistry(Interaction.CODEC).register(
                "TrueBackpack_OpenPlaced",
                OpenPlacedBackpackInteraction.class,
                OpenPlacedBackpackInteraction.CODEC);

        ComponentType<ChunkStore, BackpackContainerState> type =
                this.getChunkStoreRegistry().registerComponent(
                        BackpackContainerState.class,
                        "BackpackContainerState",
                        BackpackContainerState.CODEC
                );

        BackpackContainerState.setComponentType(type);

        PlacedBackpackDisplay.setComponentType(this.getEntityStoreRegistry().registerComponent(
                PlacedBackpackDisplay.class, () -> PlacedBackpackDisplay.INSTANCE));

        CosmeticPreference.register(this);

        BackpackTooltipListener.register();

        this.getCommandRegistry().registerCommand(new ToggleCosmeticCommand());
        this.getCommandRegistry().registerCommand(new ReloadBackpackCommand());
        this.getCommandRegistry().registerCommand(new SetHelipackFuelCommand());
        this.getCommandRegistry().registerCommand(new SetBackpackModelCommand());
        this.getCommandRegistry().registerCommand(new BackpackWorkbenchCommand());
        this.getCommandRegistry().registerCommand(new KeepBackpackOnDeathCommand());
        this.getCommandRegistry().registerCommand(new com.supremosan.truebackpack.belt.ToolBeltCommand());

        this.getEventRegistry().registerGlobal(PlayerReadyEvent.class, event -> {
            var ref = event.getPlayerRef();
            var world = event.getPlayer().getWorld();
            if (world == null) return;
            world.execute(() -> {
                if (!ref.isValid()) return;
                var store = ref.getStore();
                if (store.getComponent(ref, DeathComponent.getComponentType()) != null) return;
                BackpackDeathKeeper.restore(ref, store);
            });
        });

        this.getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, event -> {
            PlayerRef playerRef = event.getPlayerRef();
            UUID uuid = playerRef.getUuid();
            String uuidStr = uuid.toString();

            BackpackArmorListener.onPlayerRemove(uuidStr);
            HatArmorListener.onPlayerRemove(uuidStr);
            HatDurabilitySystem.onPlayerRemove(uuidStr);
            HatLightSystem.onPlayerRemove(uuid);
        });

        this.getCodecRegistry(Interaction.CODEC).register(
                "TrueBackpackWorkbench", com.supremosan.truebackpack.interactions.BackpackWorkbenchInteraction.class,
                com.supremosan.truebackpack.interactions.BackpackWorkbenchInteraction.CODEC);

        LOGGER.atInfo().log("[TrueBackpack] Setup complete");
    }

    @Override
    protected void shutdown() {
        try { com.supremosan.truebackpack.ui.BackpackWorkbenchPage.closeAll(); }
        finally {
            BackpackTooltipListener.unregister();
            com.supremosan.truebackpack.system.ExtraEquipmentIntegration.unregister();
        }
    }

    @Override
    protected void start() {
        com.supremosan.truebackpack.system.ExtraEquipmentIntegration.register(this);
        this.getEntityStoreRegistry().registerSystem(new HelipackFlySystem(
                Player.getComponentType(),
                MovementStatesComponent.getComponentType()
        ));

        this.getEntityStoreRegistry().registerSystem(new HatDurabilitySystem());
        this.getEntityStoreRegistry().registerSystem(new HatLightSystem());
        this.getEntityStoreRegistry().registerSystem(new BackpackDeathEvent());
        this.getChunkStoreRegistry().registerSystem(new BackpackContainerSystem());
        getChunkStoreRegistry().registerSystem(new BackpackContainerSystem.AfterNativeContainerSetup());
        this.getChunkStoreRegistry().registerSystem(new PlacedBackpackSystem());
        this.getEntityStoreRegistry().registerSystem(new PlacedBackpackSystem.RemoveReloadedDisplays());

        BackpackArmorListener.register(this);
        QuiverListener.register(this);
        BackpackNestingListener.register(this);
        SortPinListener.register(this);

        int moving = com.supremosan.truebackpack.system.BackpackMotion.register();
        LOGGER.atInfo().log("[TrueBackpack] Backpack motion added to %s player animations", moving);
        int held = com.supremosan.truebackpack.system.BackpackMotion.registerHeldItems(this);
        LOGGER.atInfo().log("[TrueBackpack] Belt tool swing added to %s held item animations", held);

        LOGGER.atInfo().log("[TrueBackpack] Ready");
    }
}
