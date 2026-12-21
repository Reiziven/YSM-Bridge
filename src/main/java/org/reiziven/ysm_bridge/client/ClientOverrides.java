package org.reiziven.ysm_bridge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.reiziven.ysm_bridge.spawn.Overrides;

import java.util.Map;

/** Stores the overrides sent by the server and resizes the mobs they affect. */
public final class ClientOverrides {
    private ClientOverrides() {
    }

    public static void apply(Map<String, Map<String, String>> overrides) {
        Overrides.setClient(overrides);
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof LivingEntity && ClientAssignments.get(entity.getId()) != null) {
                entity.refreshDimensions();
            }
        }
    }
}