package com.supremosan.truebackpack.config.hat;

import com.hypixel.hytale.protocol.ColorLight;
import com.supremosan.truebackpack.config.ConfigHelper;
import com.supremosan.truebackpack.registries.HatRegistry;

import java.util.ArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class HatConfigService {

    private static final String CONFIG_FILE = "hats.json";

    private HatConfigService() {
    }

    public static void reloadAndRegister(Logger logger) throws Exception {
        HatConfig cfg = loadConfig(logger);
        HatRegistry.clear();
        int registered = registerAll(cfg, logger);
        logger.log(Level.INFO, "[TrueBackpack] Hat reload OK. Registered=" + registered);
    }

    private static HatConfig loadConfig(Logger logger) throws Exception {
        HatConfig cfg = ConfigHelper.loadOrCreate(CONFIG_FILE, HatConfig.class, logger);
        if (cfg.hats == null) {
            cfg.hats = new ArrayList<>();
        }
        if (upgradeTorchBandana(cfg)) ConfigHelper.save(CONFIG_FILE, cfg);
        return cfg;
    }

    static boolean upgradeTorchBandana(HatConfig cfg) {
        boolean changed = false;
        for (HatConfig.Entry e : cfg.hats) {
            if (e == null || !"Utility_Torch_Bandana".equals(e.itemId)) continue;
            if (e.unlitTexture == null && "Items/Hats/Torch_Bandana_Texture.png".equals(e.texture)) {
                e.unlitTexture = "Items/Hats/Torch_Bandana_Unlit_Texture.png";
                changed = true;
            }
            var light = e.dynamicLight;
            if (light != null && light.radius == 8 && light.red == 10 && light.green == 10 && light.blue == 10) {
                light.radius = 10;
                light.red = 13;
                light.green = 11;
                light.blue = 8;
                changed = true;
            }
        }
        return changed;
    }

    private static int registerAll(HatConfig cfg, Logger logger) {
        if (cfg == null || cfg.hats == null) return 0;

        int count = 0;

        for (HatConfig.Entry e : cfg.hats) {
            if (e == null || !e.isValid()) {
                logger.log(Level.WARNING, "[TrueBackpack] Skipping invalid hat entry: " + entryDescription(e));
                continue;
            }

            try {
                ColorLight light = resolveLight(e, logger);
                HatRegistry.register(new HatRegistry.HatEntry(
                        e.itemId,
                        e.maxDurability,
                        e.drainIntervalTicks,
                        e.model,
                        e.texture,
                        e.unlitTexture,
                        light
                ));
                count++;
            } catch (Exception ex) {
                logger.log(Level.WARNING, "[TrueBackpack] Failed to register hat '" + e.itemId + "': " + ex.getMessage());
            }
        }

        return count;
    }

    private static ColorLight resolveLight(HatConfig.Entry e, Logger logger) {
        if (e.dynamicLight == null) return null;

        if (!e.dynamicLight.isValid()) {
            logger.log(Level.WARNING, "[TrueBackpack] Hat '" + e.itemId + "' has an invalid dynamicLight block (radius must be > 0); ignoring.");
            return null;
        }

        return new ColorLight(e.dynamicLight.radius, e.dynamicLight.red, e.dynamicLight.green, e.dynamicLight.blue);
    }

    private static String entryDescription(HatConfig.Entry e) {
        if (e == null) return "<null>";
        return "itemId=" + e.itemId + ", model=" + e.model + ", texture=" + e.texture;
    }
}