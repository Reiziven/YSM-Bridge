package org.reiziven.ysm_bridge.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.reiziven.ysm_bridge.client.ClientAssignments;
import org.reiziven.ysm_bridge.client.ClientAttackHandler;
import org.reiziven.ysm_bridge.ysm_bridge;

import java.util.function.Supplier;

/**
 * Syncs the YSM model chosen for an arbitrary entity to the clients tracking it, and tells those
 * clients when such an entity attacks. Contains no YSM classes, so it loads with or without YSM
 * installed. Both sides accept a missing channel so the bridge never blocks joining a server.
 */
public final class YsmBridgeNetwork {
    private static final String PROTOCOL = "1";
    public static final String NBT_MODEL = "ysm_bridge_model";
    public static final String NBT_TEXTURE = "ysm_bridge_texture";

    private static SimpleChannel channel;

    private YsmBridgeNetwork() {
    }

    // PORT: Two server-to-client messages. A missing channel on the other side must not block joining.
    public static void register() {
        channel = NetworkRegistry.newSimpleChannel(
                new ResourceLocation(ysm_bridge.MODID, "main"),
                () -> PROTOCOL,
                version -> true,
                version -> true);
        channel.registerMessage(0, SyncPacket.class, SyncPacket::encode, SyncPacket::decode, SyncPacket::handle);
        channel.registerMessage(1, AttackPacket.class, AttackPacket::encode, AttackPacket::decode, AttackPacket::handle);
    }

    /** {width, height} scale the model declares; {1, 1} for a cleared assignment. Server side only. */
    // PORT: Server only: reads the scale declared by the model.
    private static float[] scaleOf(String modelId) {
        if (modelId == null || modelId.isEmpty()) {
            return new float[]{1.0F, 1.0F};
        }
        return org.reiziven.ysm_bridge.ysm.YsmAccess.modelScale(modelId);
    }
    /** Empty modelId clears the assignment on clients. */
    public static void sendToTracking(Entity entity, String modelId, String texture) {
        if (channel == null) {
            return;
        }
        channel.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity),
                new SyncPacket(entity.getId(), modelId, texture, scaleOf(modelId)[0], scaleOf(modelId)[1]));
    }

    public static void sendTo(ServerPlayer player, Entity entity, String modelId, String texture) {
        if (channel == null) {
            return;
        }
        channel.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(entity.getId(), modelId, texture, scaleOf(modelId)[0], scaleOf(modelId)[1]));
    }

    /** Server side: tells every client tracking this entity that it just attacked. */
    public static void sendAttack(Entity entity) {
        if (channel == null) {
            return;
        }
        channel.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), new AttackPacket(entity.getId()));
    }

    // PORT: Entity id, model, texture, width and height scale. An empty model clears it. On arrival: store, recalculate hitbox, rebuild the proxy.
    public record SyncPacket(int entityId, String modelId, String texture, float widthScale, float heightScale) {
        public static void encode(SyncPacket packet, FriendlyByteBuf buf) {
            buf.writeVarInt(packet.entityId);
            buf.writeUtf(packet.modelId, 256);
            buf.writeUtf(packet.texture, 256);
            buf.writeFloat(packet.widthScale);
            buf.writeFloat(packet.heightScale);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            return new SyncPacket(buf.readVarInt(), buf.readUtf(256), buf.readUtf(256), buf.readFloat(), buf.readFloat());
        }

        public static void handle(SyncPacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            // ClientAssignments is a plain map: safe to touch without YSM present.
            ctx.enqueueWork(() -> {
                ClientAssignments.set(packet.entityId, packet.modelId, packet.texture, packet.widthScale, packet.heightScale);
                // A fresh sync means the entity just (re)loaded: rebuild its YSM proxy from scratch.
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientAttackHandler.onModelSync(packet.entityId));
            });
            ctx.setPacketHandled(true);
        }
    }

    // PORT: Tells clients that this entity just attacked, so the proxy plays a swing.
    public record AttackPacket(int entityId) {
        public static void encode(AttackPacket packet, FriendlyByteBuf buf) {
            buf.writeVarInt(packet.entityId);
        }

        public static AttackPacket decode(FriendlyByteBuf buf) {
            return new AttackPacket(buf.readVarInt());
        }

        public static void handle(AttackPacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            // The client handler touches client-only classes, so it is only reached on the client.
            ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> ClientAttackHandler.onAttack(packet.entityId)));
            ctx.setPacketHandled(true);
        }
    }
}
