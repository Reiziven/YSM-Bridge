package org.reiziven.ysm_bridge.spawn;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.reiziven.ysm_bridge.network.YsmBridgeNetwork;
import org.reiziven.ysm_bridge.ysm.YsmAccess;
import org.reiziven.ysm_bridge.ysm_bridge;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gives a YSM model to living entities that are enabled in the model manager the first time they join a
 * world. A tag on the entity marks it as handled, so reloading the world never changes its model again
 * and a model you set by command is never overwritten.
 */
public final class SpawnHandler {
    private static final String NBT_HANDLED = "ysm_bridge_spawn_handled";

    @SubscribeEvent
    public void onEntityJoin(final EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide() || !(entity instanceof LivingEntity) || entity instanceof Player) {
            return;
        }
        if (!ysm_bridge.isYsmLoaded()) {
            return;
        }
        CompoundTag data = entity.getPersistentData();
        if (data.getBoolean(NBT_HANDLED) || data.contains(YsmBridgeNetwork.NBT_MODEL)) {
            return;
        }
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (key == null || !SpawnSettings.isEnabled(key.toString())) {
            return;
        }
        String model = pickModel(key.toString());
        if (model == null) {
            return;
        }
        data.putBoolean(NBT_HANDLED, true);
        YsmAccess.assignModelDetailed(entity, model);
    }

    /** The model for a new entity, or null when none is configured or it no longer exists. */
    private static String pickModel(String entityTypeId) {
        List<String> ownPool = SpawnSettings.entityPool(entityTypeId).stream().filter(YsmAccess::modelExists).toList();
        if (!ownPool.isEmpty()) {
            return ownPool.get(ThreadLocalRandom.current().nextInt(ownPool.size()));
        }
        String own = SpawnSettings.entityModel(entityTypeId);
        if (own != null) {
            return YsmAccess.modelExists(own) ? own : null;
        }
        return null;
    }
}
