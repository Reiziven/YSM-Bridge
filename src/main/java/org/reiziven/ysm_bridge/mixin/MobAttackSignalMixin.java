package org.reiziven.ysm_bridge.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.reiziven.ysm_bridge.network.YsmBridgeNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Server side of the attack signal. Whenever a mob with a YSM model assignment runs its melee attack,
 * every client tracking it is told, so the YSM proxy swings at the real moment of the attack (hits,
 * misses and blocked hits alike), whatever animation system the mob's own mod uses.
 *
 * Limit: this hooks Mob.doHurtTarget. A mob whose class overrides doHurtTarget without calling super
 * never reaches it, and ranged or skill-based attacks do not use this method at all.
 */
@Mixin(Mob.class)
public abstract class MobAttackSignalMixin {

    // PORT: Server attack trigger on melee attempts. Verify the target. Also review ysm_bridge.mixins.json (Java level and refmap).
    @Inject(method = "doHurtTarget", at = @At("HEAD"))
    private void ysm_bridge$onDoHurtTarget(Entity target, CallbackInfoReturnable<Boolean> cir) {
        Mob self = (Mob) (Object) this;
        if (self.level().isClientSide) {
            return;
        }
        if (self.getPersistentData().getString(YsmBridgeNetwork.NBT_MODEL).isEmpty()) {
            return;
        }
        YsmBridgeNetwork.sendAttack(self);
    }
}
