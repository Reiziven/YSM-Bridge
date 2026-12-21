package org.reiziven.ysm_bridge;

import org.reiziven.ysm_bridge.spawn.Overrides;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.reiziven.ysm_bridge.client.ClientAssignments;
import org.reiziven.ysm_bridge.client.YsmBridgeClient;
import org.reiziven.ysm_bridge.command.YsmBridgeCommand;
import org.reiziven.ysm_bridge.item.ModItems;
import org.reiziven.ysm_bridge.network.MenuNetwork;
import org.reiziven.ysm_bridge.network.YsmBridgeNetwork;
import org.reiziven.ysm_bridge.spawn.SpawnHandler;
import org.slf4j.Logger;

/**
 * Entry point. Must stay free of direct YSM references: it loads on dedicated servers
 * and on setups without YSM. Every YSM-linking class is only reached after
 * isYsmLoaded() returns true.
 */
@Mod(ysm_bridge.MODID)
public class ysm_bridge {

    public static final String MODID = "ysm_bridge";
    public static final String YSM_MODID = "yes_steve_model";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** Size of the player the YSM models are made for. */
    private static final float PLAYER_WIDTH = 0.6F;
    private static final float PLAYER_HEIGHT = 1.8F;

    // PORT: Setup: network, server config (must reach clients), game events, client-only init. Must load on a dedicated server and without YSM.
    public ysm_bridge() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::commonSetup);
        // Model manager item (opens the menu) and its creative tab entry.
        ModItems.register(modEventBus);
        // Server config: Forge syncs it to clients on join, so both sides compute the same hitbox.
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, YsmBridgeServerConfig.SPEC);
        MinecraftForge.EVENT_BUS.register(this);
        // Gives a model to enabled entities when they spawn (settings come from the model manager menu).
        MinecraftForge.EVENT_BUS.register(new SpawnHandler());
        // Client hook is a plain Forge event listener; it checks isYsmLoaded() itself.
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> YsmBridgeClient::init);
    }

    public static boolean isYsmLoaded() {
        return ModList.get().isLoaded(YSM_MODID);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(YsmBridgeNetwork::register);
        event.enqueueWork(MenuNetwork::register);
        if (isYsmLoaded()) {
            LOGGER.info("YSM Bridge: Yes Steve Model detected.");
        } else {
            LOGGER.warn("YSM Bridge: Yes Steve Model not found, the bridge stays inactive.");
        }
    }

    @SubscribeEvent
    public void onRegisterCommands(final RegisterCommandsEvent event) { org.reiziven.ysm_bridge.command.MenuCommand.register(event.getDispatcher());
        if (isYsmLoaded()) {
            YsmBridgeCommand.register(event.getDispatcher());
        }
    }

    @SubscribeEvent
    public void onLogin(final PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MenuNetwork.sendOverrides(player);
        }
    }

    /** Re-sends a saved assignment to a player who starts tracking the entity (join, chunk load). */
    @SubscribeEvent
    // PORT: A player who starts seeing an entity must receive its saved model, or it looks vanilla to them.
    public void onStartTracking(final PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Entity target = event.getTarget();
        String model = target.getPersistentData().getString(YsmBridgeNetwork.NBT_MODEL);
        if (!model.isEmpty()) {
            YsmBridgeNetwork.sendTo(player, target, model,
                    target.getPersistentData().getString(YsmBridgeNetwork.NBT_TEXTURE));
        }
    }

    /**
     * Hitbox mode: a mob that wears a bridge-assigned YSM model gets a player-shaped hitbox. PLAYER keeps a
     * player's exact size; FOLLOW_HEIGHT keeps a player's proportions at the mob's own height, so the sides
     * never get wider than the model; ENTITY leaves the hitbox untouched. Runs on the server and on the
     * client; both read the same server config.
     */
    @SubscribeEvent
    // PORT: Resizes the hitbox of non-player mobs wearing a model, on BOTH server and client. The natural size is stored BEFORE any change because model scaling depends on it.
    public void onEntitySize(final EntityEvent.Size event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity) || entity instanceof Player) {
            return;
        }
        if (!wearsBridgeModel(entity)) {
            return;
        }
        // remember the size the mob has by itself, before the hitbox mode may change it (the model size reads this)
        NATURAL_SIZE.put(entity, new float[]{event.getNewSize().width, event.getNewSize().height});
        if (!Overrides.flag(entity, Overrides.Option.HITBOX_ENABLED, YsmBridgeServerConfig.hitboxEnabled())) {
            return;
        }
        YsmBridgeServerConfig.HitboxMode mode = Overrides.choice(entity, Overrides.Option.HITBOX_MODE, YsmBridgeServerConfig.hitboxMode());
        if (mode == YsmBridgeServerConfig.HitboxMode.ENTITY) {
            return; // keep the hitbox of the mob as it is
        }
        float scale = (float) Overrides.number(entity, Overrides.Option.HITBOX_SCALE, YsmBridgeServerConfig.hitboxScale());
        float factor = 1.0F;
        if (mode == YsmBridgeServerConfig.HitboxMode.FOLLOW_HEIGHT) {
            // The new size is still the mob's own size at this point: its height decides how tall the model gets.
            factor = Math.max(0.1F, event.getNewSize().height / PLAYER_HEIGHT);
        }
        float total = factor * scale;
        event.setNewSize(EntityDimensions.scalable(PLAYER_WIDTH * total, PLAYER_HEIGHT * total), true);
    }

    /** A mob that loads with a saved model needs its hitbox recalculated on the server. */
    @SubscribeEvent
    // PORT: A saved mob loading back into the world needs its hitbox recalculated.
    public void onEntityJoin(final EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide() || !(entity instanceof LivingEntity) || entity instanceof Player) {
            return;
        }
        if (wearsBridgeModel(entity) && Overrides.flag(entity, Overrides.Option.HITBOX_ENABLED, YsmBridgeServerConfig.hitboxEnabled())) {
            entity.refreshDimensions();
        }
    }

    private static final java.util.Map<Entity, float[]> NATURAL_SIZE =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** Height of the mob by itself, ignoring any hitbox change made by this mod. */
    public static float naturalHeight(Entity entity) {
        float[] size = NATURAL_SIZE.get(entity);
        return size != null ? size[1] : entity.getBbHeight();
    }

    /** Width of the mob by itself, ignoring any hitbox change made by this mod. */
    public static float naturalWidth(Entity entity) {
        float[] size = NATURAL_SIZE.get(entity);
        return size != null ? size[0] : entity.getBbWidth();
    }
    // PORT: The server reads entity saved data; the client reads ClientAssignments. Model and texture must persist across world reloads.
    private static boolean wearsBridgeModel(Entity entity) {
        if (entity.level().isClientSide()) {
            return ClientAssignments.get(entity.getId()) != null;
        }
        return !entity.getPersistentData().getString(YsmBridgeNetwork.NBT_MODEL).isEmpty();
    }
}
