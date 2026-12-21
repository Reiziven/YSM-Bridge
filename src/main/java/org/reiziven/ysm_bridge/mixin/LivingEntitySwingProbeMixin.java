package org.reiziven.ysm_bridge.mixin;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.reiziven.ysm_bridge.client.ClientAssignments;
import org.reiziven.ysm_bridge.client.ysm.YsmEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reports attacks on entities with a YSM assignment to the renderer, which then plays the swing on
 * its proxy player. Two client-side triggers are used here: every swing() call, and every melee
 * damage event whose attacker is such an entity. The server attack signal (MobAttackSignalMixin)
 * covers mobs that use neither.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntitySwingProbeMixin {

    // PORT: Client attack trigger 1: any swing call. Verify the target in 1.21.1.
    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Z)V", at = @At("HEAD"))
    private void ysm_bridge$onSwing(InteractionHand hand, boolean updateSelf, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.level().isClientSide || self instanceof Player || ClientAssignments.get(self.getId()) == null) {
            return;
        }
        YsmEntityRenderer.onEntitySwing(self, hand);
    }

    /**
     * Fallback for mobs whose attack animation does not go through swing(): when this entity is hurt by a
     * melee hit from an entity with a YSM assignment, that attacker plays a swing.
     */
    // PORT: Client attack trigger 2: direct melee damage, for mobs that never call swing. Verify the target.
    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void ysm_bridge$onDamageEvent(DamageSource source, CallbackInfo ci) {
        LivingEntity victim = (LivingEntity) (Object) this;
        if (!victim.level().isClientSide) {
            return;
        }
        Entity attacker = source.getEntity();
        if (!(attacker instanceof LivingEntity living) || attacker instanceof Player
                || source.getDirectEntity() != attacker || ClientAssignments.get(attacker.getId()) == null) {
            return;
        }
        YsmEntityRenderer.onEntitySwing(living, InteractionHand.MAIN_HAND);
    }
}
