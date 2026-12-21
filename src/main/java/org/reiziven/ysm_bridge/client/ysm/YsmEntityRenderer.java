package org.reiziven.ysm_bridge.client.ysm;

import org.reiziven.ysm_bridge.spawn.Overrides;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import org.reiziven.ysm_bridge.client.ClientAssignments;
import org.reiziven.ysm_bridge.client.YsmBridgeConfig;
import org.reiziven.ysm_bridge.ysm_bridge;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Renders any living entity as a YSM 2.6.5 model. A hidden RemotePlayer proxy mirrors the
 * real entity every frame and YSM's own player renderer draws it. The proxy is never added
 * to the level and never ticks, so everything a real player would update during its tick
 * (walk distance, bobbing, walk animation) is advanced here once per game tick.
 *
 * Attacks are not read from the mob's swing fields (some mobs freeze them). Instead several
 * triggers report an attack through {@link #onEntitySwing} and the proxy plays its own swing:
 * the client-side swing() call, the client-side damage event, and the server attack signal.
 * Optionally (client config, off by default) an aggressive mob near the local player also swings
 * on a timer; that is a guess, used for mobs that report nothing.
 *
 * Nothing here is compiled against YSM: every class and method of the obfuscated 2.6.5 jar
 * is bound by name through reflection. If any name is missing the bridge disables itself
 * and vanilla models are kept.
 */
public final class YsmEntityRenderer {
    private static final String P = "com.elfmcys.yesstevemodel.";
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private static final Map<LivingEntity, Display> DISPLAYS = new WeakHashMap<>();
    private static Bindings bindings;
    private static boolean failed;
    private static boolean preview;

    private YsmEntityRenderer() {
    }

    /** Drops the proxy of an entity so the next frame builds a fresh one and re-applies its YSM model. */
    public static void reset(int entityId) {
        DISPLAYS.keySet().removeIf(e -> e.getId() == entityId);
    }

    /** Preview mode (menu cards): default state only, no layer weapons and no timer swings. */
    public static void setPreview(boolean on) {
        preview = on;
    }

    public static void clear() {
        DISPLAYS.clear();
        LayerWeapons.clear();
    }

    /** Reports an attack by an entity. Applied on the next game tick. */
    // PORT: Attacks are queued and applied on the next game tick.
    public static void onEntitySwing(LivingEntity entity, InteractionHand hand) {
        Display display = DISPLAYS.get(entity);
        if (display != null) {
            display.pendingSwing = true;
            display.pendingHand = hand;
        }
    }

    /** @return true when the YSM model was drawn and the vanilla render must be cancelled. */
    // PORT: Core flow: get or create the hidden proxy player, mirror the mob, apply model, tick YSM once per game tick (not per frame), draw. Return false to keep vanilla while loading or on failure.
    public static boolean render(LivingEntity entity, ClientAssignments.Assignment assignment, float yaw,
                                 float partialTick, PoseStack poseStack, MultiBufferSource buffers, int light) {
        if (failed || !(entity.level() instanceof ClientLevel level)) {
            return false;
        }
        try {
            if (bindings == null) {
                bindings = Bindings.resolve();
            }
            Object renderer = bindings.rendererGetter.invoke(null);
            if (renderer == null) {
                return false;
            }
            Display display = DISPLAYS.get(entity);
            if (display == null || display.player.level() != level) {
                display = new Display(level, entity);
                DISPLAYS.put(entity, display);
            }
            display.copyFrom(entity, partialTick);
            display.applyModel(assignment);

            Object animatable = display.animatable;
            // YSM's tick advances its controllers, so it must run once per game tick, not per frame.
            if (display.newTick || preview && !(Boolean) bindings.ready.invoke(animatable)) { // menu models stay still once loaded
                bindings.tick.invoke(animatable);
            }
            if (!(Boolean) bindings.ready.invoke(animatable)) {
                // Still loading: keep the vanilla model rather than drawing nothing.
                return false;
            }
            // menu models: run some ticks after loading so the idle pose settles, then stay frozen
            if (preview && display.warmup < 40) {
                display.warmup++;
                entity.tickCount++;
            }
            ResourceLocation texture = (ResourceLocation) bindings.textureGetter.invoke(animatable);
            float scale = modelScaleFor(entity);
            poseStack.pushPose();
            try {
                if (scale != 1.0F) {
                    poseStack.scale(scale, scale, scale);
                }
                bindings.draw.invoke(renderer, animatable, texture, yaw, partialTick, poseStack, buffers, light);
            } finally {
                poseStack.popPose();
            }
            return true;
        } catch (InvocationTargetException error) {
            disable(error.getCause() != null ? error.getCause() : error);
            return false;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            disable(error);
            return false;
        }
    }

    /** Model size: follows the hitbox (the mob's height compared with a player's 1.8) while the server hitbox mode is on; 1 when it is off. */
    // PORT: Hitbox mode FOLLOW_HEIGHT or PLAYER decides the size; otherwise the client model scale setting does.
    private static float modelScaleFor(LivingEntity entity) {
        if (preview) {
            return 1.0F; // menu cards fit the model to the card themselves
        }
        org.reiziven.ysm_bridge.YsmBridgeServerConfig.HitboxMode mode = Overrides.flag(entity, Overrides.Option.HITBOX_ENABLED,
                org.reiziven.ysm_bridge.YsmBridgeServerConfig.hitboxEnabled())
                ? Overrides.choice(entity, Overrides.Option.HITBOX_MODE, org.reiziven.ysm_bridge.YsmBridgeServerConfig.hitboxMode())
                : org.reiziven.ysm_bridge.YsmBridgeServerConfig.HitboxMode.ENTITY;
        float extra = (float) Overrides.number(entity, Overrides.Option.HITBOX_SCALE, org.reiziven.ysm_bridge.YsmBridgeServerConfig.hitboxScale());
        switch (mode) {
            case FOLLOW_HEIGHT:
                return Math.max(0.1F, Math.min(20.0F, ysm_bridge.naturalHeight(entity) / 1.8F)) * extra;
            case PLAYER:
                return extra;
            default:
                break;
        }
        // ENTITY: the hitbox is untouched, so the model size is the client modelScale setting.
        if (!Overrides.flag(entity, Overrides.Option.SCALE_ENABLED, YsmBridgeConfig.modelScaleEnabled())) {
            return 1.0F;
        }
        float byHeight = ysm_bridge.naturalHeight(entity) / 1.8F;
        float byWidth = ysm_bridge.naturalWidth(entity) / 0.6F;
        float raw = switch (Overrides.choice(entity, Overrides.Option.SCALE_MODE, YsmBridgeConfig.modelScaleMode())) {
            case HEIGHT -> byHeight;
            case WIDTH -> byWidth;
            case AVERAGE -> (byHeight + byWidth) / 2.0F;
        };
        double min = Overrides.number(entity, Overrides.Option.SCALE_MIN, YsmBridgeConfig.modelScaleMin());
        double max = Overrides.number(entity, Overrides.Option.SCALE_MAX, YsmBridgeConfig.modelScaleMax());
        return (float) Math.max(min, Math.min(max, raw));
    }

    private static void disable(Throwable error) {
        failed = true;
        DISPLAYS.clear();
        ysm_bridge.LOGGER.warn("YSM Bridge disabled entity rendering after a YSM 2.6.5 API failure; using vanilla models.", error);
    }

    /** Every obfuscated 2.6.5 name this bridge depends on, resolved once. */
    private static final class Bindings {
        final Method rendererGetter;
        final Method draw;
        final Constructor<?> animatableCtor;
        final Method tick;
        final Method ready;
        final Method textureGetter;
        final Method initWithTexture;
        final Method setModel;

        private Bindings(Method rendererGetter, Method draw, Constructor<?> animatableCtor, Method tick,
                         Method ready, Method textureGetter, Method initWithTexture, Method setModel) {
            this.rendererGetter = rendererGetter;
            this.draw = draw;
            this.animatableCtor = animatableCtor;
            this.tick = tick;
            this.ready = ready;
            this.textureGetter = textureGetter;
            this.initWithTexture = initWithTexture;
            this.setModel = setModel;
        }

        private static Class<?> load(String simpleName) throws ClassNotFoundException {
            return Class.forName(P + simpleName, false, YsmEntityRenderer.class.getClassLoader());
        }

        // PORT: HIGHEST RISK. Obfuscated names valid only for YSM 2.6.5 on 1.20.1. Re-derive all of them and their parameters from the 1.21.1 YSM jar. Never invent names.
        static Bindings resolve() throws ReflectiveOperationException {
            Class<?> holder = load("OOoO00ooO00OOO00O0o0000O");
            Class<?> animatable = load("o0OOO0o0o0OOo000oO00o00O");
            Class<?> animatableBase = load("o0O0oOooOo0OoOo0oOo00O00");

            Method rendererGetter = holder.getMethod("Oo0Oo0o00O00Oo0OOoOOoooo");
            Class<?> rendererClass = rendererGetter.getReturnType();
            Method draw = rendererClass.getMethod("Oo0Oo0o00O00Oo0OOoOOoooo", animatableBase,
                    ResourceLocation.class, float.class, float.class, PoseStack.class,
                    MultiBufferSource.class, int.class);
            Constructor<?> ctor = animatable.getConstructor(net.minecraft.world.entity.player.Player.class);
            Method tick = animatable.getMethod("oOo0o0000OOOO0OooooO00oo");
            Method ready = animatable.getMethod("oOOo0Ooo0oOoo0O0OOOOo0oo");
            Method texture = animatable.getMethod("b_");
            Method init = animatable.getMethod("Oo0Oo0o00O00Oo0OOoOOoooo", String.class, String.class);
            Method setModel = animatable.getMethod("Ooooo0oooO0oooOOOoO0000O", String.class);
            ysm_bridge.LOGGER.info("YSM Bridge bound to the YSM 2.6.5 obfuscated client API.");
            return new Bindings(rendererGetter, draw, ctor, tick, ready, texture, init, setModel);
        }
    }

    private static final class Display {
        private final DisplayPlayer player;
        private final Object animatable;
        private String model = "";
        private String texture = "";
        private int lastTick = Integer.MIN_VALUE;
        /** True on the first frame of each game tick. */
        private boolean newTick;
        /** Ticks a menu preview has run since its model finished loading. */
        private int warmup;
        /** Set when an attack is reported; consumed on the next game tick. */
        private boolean pendingSwing;
        private InteractionHand pendingHand = InteractionHand.MAIN_HAND;
        /** Ticks since the last timer swing; used only by the optional aggressive-swing fallback. */
        private int aggressiveTicks = Integer.MAX_VALUE / 2;

        private Display(ClientLevel level, LivingEntity entity) {
            this.player = new DisplayPlayer(level, new GameProfile(entity.getUUID(), ""));
            try {
                this.animatable = bindings.animatableCtor.newInstance(this.player);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not create the YSM animatable", error);
            }
        }

        // PORT: Reapply only when model or texture changes.
        private void applyModel(ClientAssignments.Assignment assignment) throws ReflectiveOperationException {
            if (this.model.equals(assignment.modelId()) && this.texture.equals(assignment.texture())) {
                return;
            }
            this.model = assignment.modelId();
            this.texture = assignment.texture();
            if (this.texture.isEmpty()) {
                bindings.setModel.invoke(this.animatable, this.model);
            } else {
                bindings.initWithTexture.invoke(this.animatable, this.model, this.texture);
            }
        }

        /**
         * Optional fallback (config aggressiveSwing.enabled): while a Mob is flagged aggressive and is within
         * range of the local player, request a swing every intervalTicks. Pure guess; off by default.
         */
        private void tickAggressiveSwing(LivingEntity e) {
            if (!Overrides.flag(e, Overrides.Option.SWING_ENABLED, YsmBridgeConfig.aggressiveSwingEnabled()) || !(e instanceof Mob mob) || !mob.isAggressive()) {
                this.aggressiveTicks = Integer.MAX_VALUE / 2;
                return;
            }
            net.minecraft.client.player.LocalPlayer local = Minecraft.getInstance().player;
            double range = Overrides.number(e, Overrides.Option.SWING_RANGE, YsmBridgeConfig.aggressiveSwingRange());
            if (local == null || e.distanceToSqr(local) > range * range) {
                this.aggressiveTicks = Integer.MAX_VALUE / 2;
                return;
            }
            if (this.aggressiveTicks < Integer.MAX_VALUE / 2) {
                this.aggressiveTicks++;
            }
            if (this.aggressiveTicks >= (int) Overrides.number(e, Overrides.Option.SWING_INTERVAL, YsmBridgeConfig.aggressiveSwingInterval())) {
                this.aggressiveTicks = 0;
                this.pendingSwing = true;
                this.pendingHand = InteractionHand.MAIN_HAND;
            }
        }

        // PORT: The proxy never ticks, so movement, animation, swing, health, equipment and item use are copied by hand. Replace equipment only when it really changes, or YSM animations restart.
        private void copyFrom(LivingEntity e, float partialTick) {
            DisplayPlayer p = this.player;
            this.newTick = e.tickCount != this.lastTick;
            this.lastTick = e.tickCount;

            p.setPos(e.getX(), e.getY(), e.getZ());
            p.xo = e.xo;
            p.yo = e.yo;
            p.zo = e.zo;
            p.xOld = e.xOld;
            p.yOld = e.yOld;
            p.zOld = e.zOld;
            p.setYRot(e.getYRot());
            p.setXRot(e.getXRot());
            p.yRotO = e.yRotO;
            p.xRotO = e.xRotO;
            p.yBodyRot = e.yBodyRot;
            p.yBodyRotO = e.yBodyRotO;
            p.yHeadRot = e.yHeadRot;
            p.yHeadRotO = e.yHeadRotO;
            p.tickCount = e.tickCount;
            p.hurtTime = e.hurtTime;
            p.hurtDuration = e.hurtDuration;
            p.deathTime = e.deathTime;
            p.xxa = e.xxa;
            p.yya = e.yya;
            p.zza = e.zza;
            p.walkDist = e.walkDist;
            p.walkDistO = e.walkDistO;
            p.setDeltaMovement(e.getDeltaMovement());
            p.setOnGround(preview || e.onGround()); // menu dummies never touch the ground: keep them out of the fall state
            p.setPose(e.getPose());
            p.setShiftKeyDown(e.isShiftKeyDown());
            p.setSprinting(e.isSprinting());
            p.setSwimming(e.isSwimming());
            p.setInvisible(e.isInvisible());
            p.inWater = e.isInWater();
            p.inLava = e.isInLava();
            p.climbing = e.onClimbable();
            p.swimAmount = e.getSwimAmount(partialTick);
            p.fallDistance = e.fallDistance;
            p.setRemainingFireTicks(e.getRemainingFireTicks());

            // What a real player updates inside its own tick(): the proxy never ticks, so do it once per game tick.
            if (this.newTick) {
                p.walkAnimation.update(e.walkAnimation.speed(), 1.0F);
                p.oBob = p.bob;
                float bobTarget = e.onGround() && !e.isDeadOrDying() && !e.isSwimming()
                        ? Math.min(0.1F, (float) e.getDeltaMovement().horizontalDistance()) : 0.0F;
                p.bob += (bobTarget - p.bob) * 0.4F;

                // Optional timer swing for aggressive mobs (config, off by default).
                if (!preview) { this.tickAggressiveSwing(e); }

                // The proxy owns its swing state. A reported attack starts a swing on the proxy; the proxy's
                // own swing() applies vanilla's restart rule, so a repeated report mid-swing does not
                // restart it before the halfway point.
                if (this.pendingSwing) {
                    this.pendingSwing = false;
                    p.swing(this.pendingHand);
                }
                p.advanceSwing();
            }

            // Only touch health and attributes when they changed: YSM reads them every tick.
            if (p.getMaxHealth() != e.getMaxHealth()) {
                p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(e.getMaxHealth());
            }
            float health = Math.max(e.getHealth(), 0.0F);
            if (p.getHealth() != health) {
                p.setHealth(health);
            }

            // Swap equipment only when it really changed. A fresh copy every frame looks like a new
            // item to YSM and restarts its sword and attack controllers.
            for (EquipmentSlot slot : SLOTS) {
                ItemStack target = e.getItemBySlot(slot);
                if (slot == EquipmentSlot.MAINHAND && target.isEmpty()) {
                    target = preview ? ItemStack.EMPTY : LayerWeapons.displayWeapon(e);
                }
                if (!ItemStack.matches(p.getItemBySlot(slot), target)) {
                    p.setItemSlot(slot, target.copy());
                }
            }

            // Bows, crossbows, shields, food: mirror the "using item" state, hand and draw progress.
            p.syncUsingItem(e);
        }
    }

    // PORT: Never added to the world. Hides its name and reports the water, lava, climbing and swim state of the mob.
    private static final class DisplayPlayer extends RemotePlayer {
        private boolean inWater;
        private boolean inLava;
        private boolean climbing;
        private float swimAmount;

        /** Shared by every proxy: always full, never drains, never reports a need to eat. */
        private static final FoodData FULL_FOOD = new FullFoodData();

        // Item-use state. Vanilla keeps "is using item" and the used hand in synced entity data that only
        // the server writes (startUsingItem skips it on the client), and the proxy is never in a level, so
        // isUsingItem() would stay false forever and YSM would never play the bow/crossbow/shield poses.
        // The state is therefore held here and copied from the real entity.
        private boolean using;
        private InteractionHand usedHand = InteractionHand.MAIN_HAND;
        private int usedTicks;
        private boolean blocking;

        private DisplayPlayer(ClientLevel level, GameProfile profile) {
            super(level, profile);
            // Also fill the player's own food data, in case something reads it without going through getFoodData().
            FoodData own = super.getFoodData();
            own.setFoodLevel(20);
            own.setSaturation(20.0F);
        }

        /** Copies the item-use state of the real entity (bow draw, crossbow charge, shield, eating...). */
        private void syncUsingItem(LivingEntity e) {
            if (e.isUsingItem()) {
                InteractionHand hand = e.getUsedItemHand();
                ItemStack held = this.getItemInHand(hand);
                // (Re)start when use begins, the hand changes, or the held stack was replaced (the proxy
                // only swaps stacks when they really changed, so this does not happen every frame).
                if (!this.using || this.usedHand != hand || this.getUseItem() != held) {
                    this.using = false; // startUsingItem refuses to start while isUsingItem() is true
                    this.stopUsingItem();
                    this.startUsingItem(hand);
                    this.usedHand = hand;
                    this.using = !this.getUseItem().isEmpty();
                }
                this.usedTicks = e.getTicksUsingItem();
                this.blocking = e.isBlocking();
            } else if (this.using) {
                this.using = false;
                this.usedTicks = 0;
                this.blocking = false;
                this.stopUsingItem();
            }
        }

        @Override
        public boolean isUsingItem() {
            return this.using;
        }

        @Override
        public InteractionHand getUsedItemHand() {
            return this.usedHand;
        }

        @Override
        public int getTicksUsingItem() {
            return this.using ? this.usedTicks : 0;
        }

        @Override
        public int getUseItemRemainingTicks() {
            return this.using ? Math.max(0, this.getUseItem().getUseDuration() - this.usedTicks) : 0;
        }

        @Override
        public boolean isBlocking() {
            return this.using && this.blocking;
        }

        /** The proxy always has a full hunger bar, whatever the mob it mirrors is doing. */
        @Override
        public FoodData getFoodData() {
            return FULL_FOOD;
        }

        /** Advances swingTime and attackAnim by one tick; the proxy never ticks on its own. */
        private void advanceSwing() {
            this.updateSwingTime();
        }

        /** The proxy must never show a name: the bridge draws the real entity name itself. */
        @Override
        public boolean shouldShowName() {
            return false;
        }

        @Override
        public boolean isCustomNameVisible() {
            return false;
        }

        @Override
        public net.minecraft.network.chat.Component getName() {
            return net.minecraft.network.chat.Component.empty();
        }

        @Override
        public net.minecraft.network.chat.Component getDisplayName() {
            return net.minecraft.network.chat.Component.empty();
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isInWater() {
            return this.inWater;
        }

        @Override
        public boolean isInLava() {
            return this.inLava;
        }

        @Override
        public boolean onClimbable() {
            return this.climbing;
        }

        @Override
        public float getSwimAmount(float partialTick) {
            return this.swimAmount;
        }
    }

    /** Food data that is always full (20 food, 20 saturation) and ignores eating, exhaustion and ticking. */
    private static final class FullFoodData extends FoodData {
        @Override
        public void tick(net.minecraft.world.entity.player.Player player) {
        }

        @Override
        public void eat(int nutrition, float saturation) {
        }

        @Override
        public void addExhaustion(float exhaustion) {
        }

        @Override
        public int getFoodLevel() {
            return 20;
        }

        @Override
        public int getLastFoodLevel() {
            return 20;
        }

        @Override
        public boolean needsFood() {
            return false;
        }

        @Override
        public float getSaturationLevel() {
            return 20.0F;
        }

        @Override
        public float getExhaustionLevel() {
            return 0.0F;
        }
    }
}
