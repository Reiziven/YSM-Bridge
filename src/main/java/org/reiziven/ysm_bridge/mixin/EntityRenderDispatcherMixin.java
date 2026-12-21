package org.reiziven.ysm_bridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.reiziven.ysm_bridge.client.ClientAssignments;
import org.reiziven.ysm_bridge.client.NameTagRenderer;
import org.reiziven.ysm_bridge.client.ysm.YsmEntityRenderer;
import org.reiziven.ysm_bridge.ysm_bridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws bridge-assigned YSM models for every entity, whatever its renderer extends.
 * RenderLivingEvent only fires for vanilla LivingEntityRenderer subclasses, so entities
 * with GeckoLib (GeoEntityRenderer) or other custom renderers never reached the bridge.
 * Every entity goes through EntityRenderDispatcher.render, so we hook here instead.
 * The vanilla render is cancelled, which also removes the mob's name tag, so the bridge draws it itself.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    // PORT: Main render hook, covering custom renderers such as GeckoLib. Verify the target signature in 1.21.1. Cancel vanilla only when YSM really drew.
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void ysm_bridge$render(E entity, double x, double y, double z, float yaw,
                                                       float partialTick, PoseStack poseStack,
                                                       MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (ClientAssignments.isEmpty() || !(entity instanceof LivingEntity living) || entity instanceof Player
                || !ysm_bridge.isYsmLoaded()) {
            return;
        }
        ClientAssignments.Assignment assignment = ClientAssignments.get(entity.getId());
        if (assignment == null) {
            return;
        }
        // The dispatcher passes coordinates relative to the camera; renderers draw at the origin.
        poseStack.pushPose();
        try {
            poseStack.translate(x, y, z);
            float viewYaw = living.getViewYRot(partialTick);
            if (YsmEntityRenderer.render(living, assignment, viewYaw, partialTick, poseStack, buffers, light)) {
                NameTagRenderer.draw(living, poseStack, buffers, light);
                ci.cancel();
            }
        } finally {
            poseStack.popPose();
        }
    }
}
