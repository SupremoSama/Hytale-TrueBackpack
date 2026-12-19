package com.supremosan.truebackpack.system;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetModule;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.supremosan.custominventory.api.PlayerModel;
import org.bson.BsonDocument;
import org.bson.BsonString;

import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * Adds the mod's motion tracks (backpack_motion.json: backpacks, quiver, torch tails and the belt's hanging tools) to
 * the player's movement animations, which then move those nodes on whatever the player wears. They keep playing with
 * an item in hand.
 */
public final class BackpackMotion {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String MOTIONS = "backpack_motion.json";
    private static final String OUTPUT = "Characters/Animations/TrueBackpack/";

    private BackpackMotion() {
    }

    public static int register() {
        var player = ModelAsset.getAssetMap().getAsset("Player");
        if (player == null) {
            LOGGER.atWarning().log("[TrueBackpack] Player model not found, worn backpacks will not move");
            return 0;
        }
        JsonObject motions;
        try {
            motions = readMotions();
        } catch (IOException | RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("[TrueBackpack] Could not read backpack motions");
            return 0;
        }
        int registered = 0;
        for (var entry : motions.entrySet()) {
            var motion = entry.getValue().getAsJsonObject();
            for (JsonElement id : motion.getAsJsonArray("sets")) {
                var original = player.getAnimationSetMap().get(id.getAsString());
                if (original == null) continue;
                try {
                    PlayerModel.registerAnimationSet(id.getAsString(), withMotion(original, entry.getKey(), motion));
                    registered++;
                } catch (RuntimeException failure) {
                    LOGGER.atWarning().withCause(failure).log("[TrueBackpack] Could not add backpack motion to %s", id.getAsString());
                }
            }
        }
        return registered;
    }

    private static JsonObject readMotions() throws IOException {
        try (var in = BackpackMotion.class.getClassLoader().getResourceAsStream(MOTIONS)) {
            if (in == null) throw new IOException("Missing " + MOTIONS);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static ModelAsset.AnimationSet withMotion(ModelAsset.AnimationSet original, String name, JsonObject motion) {
        BsonDocument encoded = ModelAsset.AnimationSet.CODEC.encode(original).asDocument();
        for (var value : encoded.getArray("Animations")) {
            var animation = value.asDocument();
            String source = animation.getString("Animation").getValue();
            animation.put("Animation", new BsonString(merge(source, name, motion)));
        }
        return ModelAsset.AnimationSet.CODEC.decode(encoded);
    }

    private static String merge(String source, String name, JsonObject motion) {
        String target = OUTPUT + name + "_" + source.substring(source.lastIndexOf('/') + 1);
        if (CommonAssetRegistry.hasCommonAsset(target)) return target;
        var asset = CommonAssetRegistry.getByName(source);
        if (asset == null) throw new IllegalStateException("Missing animation: " + source);
        var merged = JsonParser.parseString(new String(asset.getBlob().join(), StandardCharsets.UTF_8)).getAsJsonObject();
        double scale = merged.get("duration").getAsDouble() / motion.get("duration").getAsDouble();
        var nodes = merged.getAsJsonObject("nodeAnimations");
        for (var track : motion.getAsJsonObject("nodeAnimations").entrySet()) {
            var copy = track.getValue().deepCopy().getAsJsonObject();
            if (scale != 1) for (var channel : copy.entrySet()) stretch(channel.getValue().getAsJsonArray(), scale);
            nodes.add(track.getKey(), copy);
        }
        byte[] bytes = merged.toString().getBytes(StandardCharsets.UTF_8);
        CommonAssetModule.get().addCommonAsset("TrueBackpack", new MergedAnimation(target, bytes), false);
        return target;
    }

    private static void stretch(JsonArray keys, double scale) {
        for (var key : keys) {
            var frame = key.getAsJsonObject();
            frame.addProperty("time", Math.round(frame.get("time").getAsDouble() * scale));
        }
    }

    private static final class MergedAnimation extends CommonAsset {
        private final byte[] bytes;

        private MergedAnimation(String name, byte[] bytes) {
            super(name, bytes);
            this.bytes = bytes;
        }

        @Override
        protected CompletableFuture<byte[]> getBlob0() {
            return CompletableFuture.completedFuture(bytes);
        }

        @Override
        protected MemorySegment readBlobPrefix(int length) {
            var segment = MemorySegment.ofArray(bytes);
            return segment.byteSize() > length ? segment.asSlice(0, length) : segment;
        }
    }
}
