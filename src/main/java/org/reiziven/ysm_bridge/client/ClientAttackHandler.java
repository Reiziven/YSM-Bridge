package org.reiziven.ysm_bridge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.reiziven.ysm_bridge.client.ysm.YsmEntityRenderer;
import org.reiziven.ysm_bridge.ysm_bridge;

/**
 * Client side of the bridge's network messages. Client-only; reached through DistExecutor from the packets.
 */
public final class ClientAttackHandler {
    private ClientAttackHandler() {
    }

    /** The server says an entity just attacked: its YSM proxy plays a swing. */
    public static void onAttack(int entityId) {
        if (!ysm_bridge.isYsmLoaded() || ClientAssignments.get(entityId) == null) {
            return;
        }
        if (Minecraft.getInstance().level == null) {
            return;
        }
        Entity entity = Minecraft.getInstance().level.getEntity(entityId);
        if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
            YsmEntityRenderer.onEntitySwing(living, InteractionHand.MAIN_HAND);
        }
    }

    /**
     * The server (re)sent the YSM model of an entity, which happens when the entity loads again after being
     * unloaded, or when a model is assigned or cleared. The hitbox is recalculated (the hitbox mode depends on
     * whether the entity wears a model), and its proxy is dropped so the next frame builds a fresh one and
     * applies the model from scratch.
     */
    // PORT: Recalculate the hitbox and drop the old proxy so the model is applied from scratch.
    public static void onModelSync(int entityId) {
        if (Minecraft.getInstance().level != null) {
            Entity entity = Minecraft.getInstance().level.getEntity(entityId);
            if (entity != null) {
                entity.refreshDimensions();
            }
        }
        if (ysm_bridge.isYsmLoaded()) {
            YsmEntityRenderer.reset(entityId);
        }
    }
}
