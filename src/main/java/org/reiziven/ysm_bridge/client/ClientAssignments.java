package org.reiziven.ysm_bridge.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side record of which YSM model each entity (by network id) should wear, plus the width and
 * height scale that model declares (sent by the server). Plain Java types only: this class must never
 * reference YSM or client-only Minecraft classes, because the network handler touches it on every setup.
 */
// PORT: Entity network id to model. Plain Java only. The scale values are stored but the current renderer does not read them.
public final class ClientAssignments {
    public record Assignment(String modelId, String texture, float widthScale, float heightScale) {
    }

    private static final Map<Integer, Assignment> ASSIGNMENTS = new ConcurrentHashMap<>();

    private ClientAssignments() {
    }

    public static void set(int entityId, String modelId, String texture) {
        set(entityId, modelId, texture, 1.0F, 1.0F);
    }

    public static void set(int entityId, String modelId, String texture, float widthScale, float heightScale) {
        if (modelId == null || modelId.isEmpty()) {
            ASSIGNMENTS.remove(entityId);
        } else {
            ASSIGNMENTS.put(entityId, new Assignment(modelId, texture == null ? "" : texture, widthScale, heightScale));
        }
    }

    public static Assignment get(int entityId) {
        return ASSIGNMENTS.get(entityId);
    }

    public static boolean isEmpty() {
        return ASSIGNMENTS.isEmpty();
    }

    public static void remove(int entityId) {
        ASSIGNMENTS.remove(entityId);
    }

    public static void clear() {
        ASSIGNMENTS.clear();
    }
}
