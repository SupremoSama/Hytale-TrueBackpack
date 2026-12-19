package com.supremosan.truebackpack.config;

import com.google.gson.Gson;
import com.supremosan.custominventory.api.ModConfig;

import java.nio.file.Path;
import java.util.logging.Logger;

/** TrueBackpack's settings files in {@code mods/TrueBackpack/}. */
public final class ConfigHelper {

    public static final ModConfig CONFIG = ModConfig.of("TrueBackpack", ConfigHelper.class);
    public static final Gson GSON = ModConfig.GSON;
    public static final Gson PRETTY_GSON = ModConfig.PRETTY_GSON;

    private ConfigHelper() {
    }

    public static Path getModDirectory() {
        return CONFIG.directory();
    }

    public static Path getConfigPath(String fileName) {
        return CONFIG.path(fileName);
    }

    public static <T> T loadOrCreate(String fileName, Class<T> clazz, Logger logger) throws Exception {
        return CONFIG.loadOrCreate(fileName, clazz, logger);
    }

    public static <T> void save(String fileName, T config) throws Exception {
        CONFIG.save(fileName, config);
    }
}
