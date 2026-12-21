package org.reiziven.ysm_bridge.client;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Client config (config/ysm_bridge-client.toml).
 * - aggressiveSwing: optional fallback that plays a swing on a timer for aggressive mobs. A guess, off by default.
 * - nameTag: the name drawn above the head of a mob wearing a YSM model.
 */
// PORT: Client config: timer swing (off by default), name tag, model scale.
public final class YsmBridgeConfig {
    public enum ScaleMode {
        HEIGHT,
        WIDTH,
        AVERAGE
    }

    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue AGGRESSIVE_SWING_ENABLED;
    private static final ForgeConfigSpec.IntValue AGGRESSIVE_SWING_INTERVAL;
    private static final ForgeConfigSpec.DoubleValue AGGRESSIVE_SWING_RANGE;
    private static final ForgeConfigSpec.BooleanValue NAME_TAG_ENABLED;
    private static final ForgeConfigSpec.DoubleValue NAME_TAG_DISTANCE;
    private static final ForgeConfigSpec.BooleanValue MODEL_SCALE_ENABLED;
    private static final ForgeConfigSpec.EnumValue<ScaleMode> MODEL_SCALE_MODE;
    private static final ForgeConfigSpec.DoubleValue MODEL_SCALE_MIN;
    private static final ForgeConfigSpec.DoubleValue MODEL_SCALE_MAX;
    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.comment("Fallback for mobs whose attacks the bridge cannot detect.",
                "While a mob is flagged aggressive and is near your player, the YSM model swings on a timer.",
                "The timing is a guess and will not match the mob's real attacks.")
                .push("aggressiveSwing");
        AGGRESSIVE_SWING_ENABLED = builder
                .comment("Turn the aggressive-flag swing fallback on or off.")
                .define("enabled", false);
        AGGRESSIVE_SWING_INTERVAL = builder
                .comment("Game ticks between swings (20 ticks = 1 second).")
                .defineInRange("intervalTicks", 20, 2, 200);
        AGGRESSIVE_SWING_RANGE = builder
                .comment("Only swing when the mob is within this many blocks of your player.")
                .defineInRange("range", 4.0D, 0.5D, 32.0D);
        builder.pop();

        builder.comment("The name drawn above the head of a mob that wears a YSM model.",
                "The YSM model replaces the mob's own render, which also removes its name tag,",
                "so the bridge draws the name itself. It shows the entity's custom name if it has one,",
                "otherwise the name of the entity type, so players can tell what the mob is.")
                .push("nameTag");
        NAME_TAG_ENABLED = builder
                .comment("Draw the name above mobs that wear a YSM model.")
                .define("enabled", true);
        NAME_TAG_DISTANCE = builder
                .comment("Only draw the name when the mob is within this many blocks of the camera.")
                .defineInRange("maxDistance", 32.0D, 2.0D, 64.0D);
        builder.pop();
        builder.comment("Resize the YSM model to the size of the entity wearing it.",
                "This only changes the model. The hitbox is set separately in the server config.",
                "The size is the natural size of the mob compared with a player (0.6 wide, 1.8 tall).")
                .push("modelScale");
        MODEL_SCALE_ENABLED = builder
                .comment("Scale the model to the mob size. When off, every model keeps its normal size.")
                .define("enabled", false);
        MODEL_SCALE_MODE = builder
                .comment("What to compare with a player: AVERAGE of height and width, HEIGHT (height / 1.8) or WIDTH (width / 0.6).")
                .defineEnum("mode", ScaleMode.AVERAGE);
        MODEL_SCALE_MIN = builder
                .comment("The model is never scaled below this.")
                .defineInRange("minScale", 0.25D, 0.05D, 1.0D);
        MODEL_SCALE_MAX = builder
                .comment("The model is never scaled above this.")
                .defineInRange("maxScale", 4.0D, 1.0D, 20.0D);
        builder.pop();        SPEC = builder.build();
    }

    private YsmBridgeConfig() {
    }

    public static boolean aggressiveSwingEnabled() {
        return SPEC.isLoaded() && AGGRESSIVE_SWING_ENABLED.get();
    }

    public static int aggressiveSwingInterval() {
        return SPEC.isLoaded() ? AGGRESSIVE_SWING_INTERVAL.get() : 20;
    }

    public static double aggressiveSwingRange() {
        return SPEC.isLoaded() ? AGGRESSIVE_SWING_RANGE.get() : 4.0D;
    }

    public static boolean nameTagEnabled() {
        return !SPEC.isLoaded() || NAME_TAG_ENABLED.get();
    }

    public static double nameTagDistance() {
        return SPEC.isLoaded() ? NAME_TAG_DISTANCE.get() : 32.0D;
    }

    public static boolean modelScaleEnabled() {
        return SPEC.isLoaded() && MODEL_SCALE_ENABLED.get();
    }

    public static ScaleMode modelScaleMode() {
        return SPEC.isLoaded() ? MODEL_SCALE_MODE.get() : ScaleMode.AVERAGE;
    }

    public static double modelScaleMin() {
        return SPEC.isLoaded() ? MODEL_SCALE_MIN.get() : 0.25D;
    }

    public static double modelScaleMax() {
        return SPEC.isLoaded() ? MODEL_SCALE_MAX.get() : 4.0D;
    }
}