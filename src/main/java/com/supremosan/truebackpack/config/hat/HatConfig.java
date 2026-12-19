package com.supremosan.truebackpack.config.hat;

import java.util.ArrayList;
import java.util.List;

public final class HatConfig {

    public List<Entry> hats = new ArrayList<>();

    public static final class Entry {
        public String itemId;
        public short maxDurability = 100;
        public int drainIntervalTicks = 20;
        public String model;
        public String texture;
        public String unlitTexture;
        public DynamicLightEntry dynamicLight;
        /**
         * Light hats only burn while the ambient light (0-15) is below this level.
         * Missing or 16+ keeps the light always on.
         */
        public Integer activationLightLevel;
        /** Fire drawn on the hat while its light burns. */
        public FlameEntry flame;

        public boolean isValid() {
            return itemId != null && !itemId.isBlank()
                    && model != null && !model.isBlank()
                    && texture != null && !texture.isBlank()
                    && maxDurability > 0
                    && drainIntervalTicks > 0;
        }
    }

    public static final class FlameEntry {
        /** Particle system id, e.g. "Torch_Bandana_Fire" (the game's torch fire without smoke or sparks). */
        public String particleSystem;
        /** Model node the fire sits on. */
        public String node;
        public float scale = 1f;

        public boolean isValid() {
            return particleSystem != null && !particleSystem.isBlank()
                    && node != null && !node.isBlank()
                    && scale > 0;
        }
    }

    public static final class DynamicLightEntry {
        public byte radius;
        public byte red;
        public byte green;
        public byte blue;

        public boolean isValid() {
            return radius > 0;
        }
    }
}