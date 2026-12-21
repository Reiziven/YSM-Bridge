package org.reiziven.ysm_bridge;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Server config (serverconfig/ysm_bridge-server.toml inside the world folder). Forge sends it to clients
 * when they join, so the server and every client compute the same hitbox.
 * - hitbox: give mobs that wear a YSM model the hitbox of that model.
 */
// PORT: Synced server config. Client and server must agree or hitboxes differ.
public final class YsmBridgeServerConfig {
    public enum HitboxMode {
        /** Always a player's size (0.6 x 1.8). */
        PLAYER,
        /** A player's proportions at the mob's own height: the sides stay as thin as the model. */
        FOLLOW_HEIGHT,
        /** The mob keeps its own hitbox. */
        ENTITY
    }

    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue HITBOX_ENABLED;
    private static final ForgeConfigSpec.EnumValue<HitboxMode> HITBOX_MODE;
    private static final ForgeConfigSpec.DoubleValue HITBOX_SCALE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.comment("Make the hitbox of a mob match the YSM model it wears.",
                "YSM models are made for a player (0.6 wide, 1.8 tall). When enabled (the default), a mob wearing a",
                "YSM model gets a hitbox shaped like that model instead of its own, so what you hit is what you see.",
                "Mobs without a YSM model keep their normal hitbox. Restart the world after changing this.")
                .push("hitbox");
        HITBOX_ENABLED = builder
                .comment("Resize the hitbox of mobs that wear a YSM model. When off, hitboxes are never changed.")
                .define("enabled", true);
        HITBOX_MODE = builder
                .comment("PLAYER: always a player's size (0.6 x 1.8).",
                        "ENTITY: keep the own hitbox of the mob (never changed).",
                        "FOLLOW_HEIGHT: a player's proportions at the mob's own height, so a tall mob gets a taller",
                        "hitbox but the sides stay as thin as the model (the model size is a separate client setting).")
                .defineEnum("mode", HitboxMode.FOLLOW_HEIGHT);
        HITBOX_SCALE = builder
                .comment("Extra size multiplier on top of the mode (1.0 = no change).",
                        "Use the same value as the model size if you resize models.")
                .defineInRange("scale", 1.0D, 0.1D, 10.0D);
        builder.pop();
        SPEC = builder.build();
    }

    private YsmBridgeServerConfig() {
    }

    public static boolean hitboxEnabled() {
        return SPEC.isLoaded() && HITBOX_ENABLED.get();
    }

    public static HitboxMode hitboxMode() {
        return SPEC.isLoaded() ? HITBOX_MODE.get() : HitboxMode.FOLLOW_HEIGHT;
    }

    public static double hitboxScale() {
        return SPEC.isLoaded() ? HITBOX_SCALE.get() : 1.0D;
    }
}
