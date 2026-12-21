package org.reiziven.ysm_bridge.client;

import org.reiziven.ysm_bridge.spawn.Overrides;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;

/**
 * Draws the name above a mob that wears a YSM model. The YSM model replaces the mob's whole vanilla render,
 * and the vanilla name tag is part of that render, so the bridge draws it itself. The name is the entity's
 * custom name when it has one, otherwise the name of its type. Uses vanilla client classes only.
 */
public final class NameTagRenderer {
    private NameTagRenderer() {
    }

    /** Call with the pose stack already translated to the entity's position. */
    // PORT: Cancelling vanilla rendering also removes the name tag, so it is redrawn here. Keep distance, invisibility and sneaking rules.
    public static void draw(LivingEntity entity, PoseStack poseStack, MultiBufferSource buffers, int light) {
        if (!Overrides.flag(entity, Overrides.Option.NAME_TAG_ENABLED, YsmBridgeConfig.nameTagEnabled()) || entity.isInvisible() || entity.isDeadOrDying()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double maxDistance = Overrides.number(entity, Overrides.Option.NAME_TAG_DISTANCE, YsmBridgeConfig.nameTagDistance());
        if (mc.getEntityRenderDispatcher().distanceToSqr(entity) > maxDistance * maxDistance) {
            return;
        }
        Component name = entity.getDisplayName();
        boolean seeThrough = !entity.isDiscrete();
        Font font = mc.font;

        poseStack.pushPose();
        try {
            poseStack.translate(0.0F, entity.getBbHeight() + 0.5F, 0.0F);
            poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            poseStack.scale(-0.025F, -0.025F, 0.025F);
            Matrix4f matrix = poseStack.last().pose();
            int background = (int) (mc.options.getBackgroundOpacity(0.25F) * 255.0F) << 24;
            float x = (float) (-font.width(name) / 2);
            font.drawInBatch(name, x, 0.0F, 0x20FFFFFF, false, matrix, buffers,
                    seeThrough ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL, background, light);
            if (seeThrough) {
                font.drawInBatch(name, x, 0.0F, -1, false, matrix, buffers, Font.DisplayMode.NORMAL, 0, light);
            }
        } finally {
            poseStack.popPose();
        }
    }
}
