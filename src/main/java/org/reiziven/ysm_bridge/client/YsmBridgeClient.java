package org.reiziven.ysm_bridge.client;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import org.reiziven.ysm_bridge.client.ysm.YsmEntityRenderer;
import org.reiziven.ysm_bridge.ysm_bridge;

/**
 * Client-only entry. Registered through DistExecutor so dedicated servers never load it.
 * YsmEntityRenderer (which links YSM classes) is only referenced inside handlers that
 * first check that YSM is loaded, so the JVM never resolves it without YSM.
 */
public final class YsmBridgeClient {
    private YsmBridgeClient() {
    }

    // PORT: Client-only setup. Never reachable from a dedicated server.
    public static void init() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, YsmBridgeConfig.SPEC);
        MinecraftForge.EVENT_BUS.register(new YsmBridgeClient());
    }

    @SubscribeEvent
    @SuppressWarnings({"rawtypes", "unchecked"})
    // PORT: Second render path; the dispatcher mixin normally cancels rendering first. Players are always skipped.
    public void onRenderLiving(RenderLivingEvent.Pre event) {
        if (ClientAssignments.isEmpty() || !ysm_bridge.isYsmLoaded()) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player) {
            return; // players keep using YSM's own player path
        }
        ClientAssignments.Assignment assignment = ClientAssignments.get(entity.getId());
        if (assignment == null) {
            return;
        }
        float yaw = entity.getViewYRot(event.getPartialTick());
        if (YsmEntityRenderer.render(entity, assignment, yaw, event.getPartialTick(),
                event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            ClientAssignments.remove(event.getEntity().getId());
        }
    }

    @SubscribeEvent
    public void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientAssignments.clear();
        if (ysm_bridge.isYsmLoaded()) {
            YsmEntityRenderer.clear();
        }
    }
}
