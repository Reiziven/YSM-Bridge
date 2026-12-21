package org.reiziven.ysm_bridge.spawn;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Per entity type overrides of the config files. A value that is not set here follows the config.
 * The server reads them from SpawnSettings; clients use the copy the server sends them.
 * Common code only: no client classes.
 */
public final class Overrides {
    public enum Option {
        HITBOX_ENABLED("hitbox.enabled"),
        HITBOX_MODE("hitbox.mode", "PLAYER", "FOLLOW_HEIGHT", "ENTITY"),
        HITBOX_SCALE("hitbox.scale", 0.1, 10.0, 0.1),
        SCALE_ENABLED("modelScale.enabled"),
        SCALE_MODE("modelScale.mode", "HEIGHT", "WIDTH", "AVERAGE"),
        SCALE_MIN("modelScale.minScale", 0.05, 1.0, 0.05),
        SCALE_MAX("modelScale.maxScale", 1.0, 20.0, 0.25),
        NAME_TAG_ENABLED("nameTag.enabled"),
        NAME_TAG_DISTANCE("nameTag.maxDistance", 2.0, 64.0, 2.0),
        SWING_ENABLED("aggressiveSwing.enabled"),
        SWING_INTERVAL("aggressiveSwing.intervalTicks", 2.0, 200.0, 1.0),
        SWING_RANGE("aggressiveSwing.range", 0.5, 32.0, 0.5);

        public final String key;
        /** Allowed values for switches and enums; empty for numbers. */
        public final List<String> choices;
        public final double min, max, step;

        Option(String key) {
            this(key, "true", "false");
        }

        Option(String key, String... choices) {
            this.key = key;
            this.choices = List.of(choices);
            this.min = this.max = this.step = 0;
        }

        Option(String key, double min, double max, double step) {
            this.key = key;
            this.choices = List.of();
            this.min = min;
            this.max = max;
            this.step = step;
        }

        public boolean numeric() {
            return choices.isEmpty();
        }

        public boolean valid(String value) {
            if (value == null) {
                return false;
            }
            if (!numeric()) {
                return choices.contains(value);
            }
            try {
                double number = Double.parseDouble(value);
                return number >= min && number <= max;
            } catch (NumberFormatException exception) {
                return false;
            }
        }

        public static Option byKey(String key) {
            for (Option option : values()) {
                if (option.key.equals(key)) {
                    return option;
                }
            }
            return null;
        }
    }

    private static volatile Map<String, Map<String, String>> client = new HashMap<>();

    private Overrides() {
    }

    /** Client side: replaces the copy received from the server. */
    public static void setClient(Map<String, Map<String, String>> overrides) {
        client = clean(overrides);
    }

    /** A sorted copy without unknown keys, invalid values or empty entries. */
    public static Map<String, Map<String, String>> clean(Map<String, Map<String, String>> source) {
        Map<String, Map<String, String>> out = new TreeMap<>();
        if (source == null) {
            return out;
        }
        source.forEach((type, values) -> {
            if (type == null || type.isBlank() || values == null) {
                return;
            }
            Map<String, String> kept = new TreeMap<>();
            values.forEach((key, value) -> {
                Option option = Option.byKey(key);
                if (option != null && option.valid(value)) {
                    kept.put(key, value);
                }
            });
            if (!kept.isEmpty()) {
                out.put(type, kept);
            }
        });
        return out;
    }

    private static String raw(Entity entity, Option option) {
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        if (!entity.level().isClientSide()) {
            return SpawnSettings.override(type, option.key);
        }
        Map<String, String> values = client.get(type);
        return values == null ? null : values.get(option.key);
    }

    public static boolean flag(Entity entity, Option option, boolean config) {
        String value = raw(entity, option);
        return value == null ? config : Boolean.parseBoolean(value);
    }

    public static double number(Entity entity, Option option, double config) {
        String value = raw(entity, option);
        return value == null ? config : Double.parseDouble(value);
    }

    public static <E extends Enum<E>> E choice(Entity entity, Option option, E config) {
        String value = raw(entity, option);
        return value == null ? config : Enum.valueOf(config.getDeclaringClass(), value);
    }
}
