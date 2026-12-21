package org.reiziven.ysm_bridge.spawn;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.minecraftforge.fml.loading.FMLPaths;
import org.reiziven.ysm_bridge.ysm_bridge;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server-side settings edited from the model manager menu (config/ysm_bridge-spawn.json).
 * - enabledEntities: entity type ids that get a YSM model when they spawn.
 * - entityModels: optional model per entity type id. An entity listed here always gets that model;
 * Plain Java only, so the client menu can use the Data class as well.
 */
public final class SpawnSettings {
    public static final class Data {
        public List<String> enabledEntities = new ArrayList<>();
        public Map<String, String> entityModels = new LinkedHashMap<>();
        public Map<String, List<String>> entityPools = new LinkedHashMap<>();
        /** Entity type id to config key to value; see Overrides. */
        public Map<String, Map<String, String>> overrides = new LinkedHashMap<>();

        public Data copy() {
            Data copy = new Data();
            copy.enabledEntities = new ArrayList<>(enabledEntities);
            copy.entityModels = entityModels == null ? new LinkedHashMap<>() : new LinkedHashMap<>(entityModels);
            copy.entityPools = new LinkedHashMap<>();
            if (entityPools != null) {
                for (Map.Entry<String, List<String>> e : entityPools.entrySet()) {
                    copy.entityPools.put(e.getKey(), e.getValue() == null ? new ArrayList<>() : new ArrayList<>(e.getValue()));
                }
            }
            copy.overrides = Overrides.clean(overrides);
            return copy;
        }

        public void normalize() {
            enabledEntities = enabledEntities == null ? new ArrayList<>() : new ArrayList<>(new LinkedHashSet<>(enabledEntities));
            enabledEntities.removeIf(s -> s == null || s.isBlank());
            Map<String, String> clean = new LinkedHashMap<>();
            if (entityModels != null) {
                for (Map.Entry<String, String> entry : entityModels.entrySet()) {
                    if (entry.getKey() != null && !entry.getKey().isBlank()
                            && entry.getValue() != null && !entry.getValue().isBlank()) {
                        clean.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            entityModels = clean;
            Map<String, List<String>> pools = new LinkedHashMap<>();
            if (entityPools != null) {
                for (Map.Entry<String, List<String>> entry : entityPools.entrySet()) {
                    if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
                        continue;
                    }
                    List<String> list = new ArrayList<>(new LinkedHashSet<>(entry.getValue()));
                    list.removeIf(s -> s == null || s.isBlank());
                    if (!list.isEmpty()) {
                        pools.put(entry.getKey(), list);
                    }
                }
            }
            entityPools = pools;
            overrides = Overrides.clean(overrides);
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Data data;
    private static Set<String> enabledCache = new HashSet<>();

    private SpawnSettings() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("ysm_bridge-spawn.json");
    }

    private static void ensureLoaded() {
        if (data != null) {
            return;
        }
        Data loaded = null;
        Path path = file();
        if (Files.exists(path)) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                loaded = GSON.fromJson(reader, Data.class);
            } catch (IOException | JsonParseException exception) {
                ysm_bridge.LOGGER.error("Could not read {}", path, exception);
            }
        }
        data = loaded == null ? new Data() : loaded;
        data.normalize();
        rebuildCache();
    }

    private static void rebuildCache() {
        enabledCache = new HashSet<>(data.enabledEntities);
    }

    private static void save() {
        try {
            Files.writeString(file(), GSON.toJson(data), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            ysm_bridge.LOGGER.error("Could not write {}", file(), exception);
        }
    }

    public static synchronized String override(String entityTypeId, String key) {
        ensureLoaded();
        Map<String, String> values = data.overrides.get(entityTypeId);
        return values == null ? null : values.get(key);
    }

    /** A copy of the current settings; safe to modify or send over the network. */
    public static synchronized Data snapshot() {
        ensureLoaded();
        return data.copy();
    }

    public static synchronized void replace(Data newData) {
        Data copy = newData.copy();
        copy.normalize();
        data = copy;
        rebuildCache();
        save();
    }

    public static synchronized boolean isEnabled(String entityTypeId) {
        ensureLoaded();
        return enabledCache.contains(entityTypeId);
    }

    /** The models set for this entity type alone (it picks one of them at spawn), empty when none. */
    public static synchronized List<String> entityPool(String entityTypeId) {
        ensureLoaded();
        List<String> pool = data.entityPools.get(entityTypeId);
        return pool == null ? new ArrayList<>() : new ArrayList<>(pool);
    }

    /** The model set for this entity type alone, or null when there is none. */
    public static synchronized String entityModel(String entityTypeId) {
        ensureLoaded();
        String model = data.entityModels.get(entityTypeId);
        return model == null || model.isBlank() ? null : model;
    }
}
