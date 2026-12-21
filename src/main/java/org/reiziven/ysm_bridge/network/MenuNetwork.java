package org.reiziven.ysm_bridge.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.reiziven.ysm_bridge.spawn.SpawnSettings;
import org.reiziven.ysm_bridge.ysm.YsmAccess;
import org.reiziven.ysm_bridge.network.YsmBridgeNetwork;
import org.reiziven.ysm_bridge.ysm_bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Channel of the model manager menu. Server to client: open the menu with the available models and the
 * current settings. Client to server: save the edited settings (operators only, checked on the server).
 * Separate from the main channel so a missing channel on either side never blocks joining.
 */
public final class MenuNetwork {
    private static final String PROTOCOL = "1";
    private static final int MAX_ENTRIES = 8192;

    private static SimpleChannel channel;

    private MenuNetwork() {
    }

    public static void register() {
        channel = NetworkRegistry.newSimpleChannel(
                new ResourceLocation(ysm_bridge.MODID, "menu"),
                () -> PROTOCOL,
                version -> true,
                version -> true);
        channel.registerMessage(0, OpenMenuPacket.class, OpenMenuPacket::encode, OpenMenuPacket::decode, OpenMenuPacket::handle);
        channel.registerMessage(1, SavePacket.class, SavePacket::encode, SavePacket::decode, SavePacket::handle);
        channel.registerMessage(2, OverridesPacket.class, OverridesPacket::encode, OverridesPacket::decode, OverridesPacket::handle);
    }

    /** Server side: opens the manager on the player's screen. */
    public static void openFor(ServerPlayer player) {
        if (channel == null) {
            return;
        }
        List<String> models = ysm_bridge.isYsmLoaded() ? YsmAccess.listAllModels() : new ArrayList<>();
        java.util.Collections.sort(models);
        channel.send(PacketDistributor.PLAYER.with(() -> player), new OpenMenuPacket(models, SpawnSettings.snapshot()));
    }

    /** Client side: sends the edited settings to the server. */
    public static void sendSave(SpawnSettings.Data data) {
        if (channel != null) {
            channel.sendToServer(new SavePacket(data));
        }
    }

    /** Server side: gives a client the per entity overrides; it needs them for hitboxes, scale and name tags. */
    public static void sendOverrides(ServerPlayer player) {
        if (channel != null) {
            channel.send(PacketDistributor.PLAYER.with(() -> player), new OverridesPacket(SpawnSettings.snapshot().overrides));
        }
    }

    private static void writeOverrides(java.util.Map<String, java.util.Map<String, String>> overrides, FriendlyByteBuf buf) {
        buf.writeMap(overrides, (b, type) -> b.writeUtf(type, 256),
                (b, values) -> b.writeMap(values, (c, key) -> c.writeUtf(key, 64), (c, value) -> c.writeUtf(value, 32)));
    }

    private static java.util.Map<String, java.util.Map<String, String>> readOverrides(FriendlyByteBuf buf) {
        return buf.readMap(b -> b.readUtf(256), b -> b.readMap(c -> c.readUtf(64), c -> c.readUtf(32)));
    }

    public record OverridesPacket(java.util.Map<String, java.util.Map<String, String>> overrides) {
        public static void encode(OverridesPacket packet, FriendlyByteBuf buf) {
            writeOverrides(packet.overrides, buf);
        }

        public static OverridesPacket decode(FriendlyByteBuf buf) {
            return new OverridesPacket(readOverrides(buf));
        }

        public static void handle(OverridesPacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    org.reiziven.ysm_bridge.client.ClientOverrides.apply(packet.overrides)));
            ctx.setPacketHandled(true);
        }
    }

    private static void writeData(SpawnSettings.Data data, FriendlyByteBuf buf) {
        buf.writeCollection(data.enabledEntities, (b, s) -> b.writeUtf(s, 256));
        buf.writeVarInt(data.entityModels.size());
        for (java.util.Map.Entry<String, String> entry : data.entityModels.entrySet()) {
            buf.writeUtf(entry.getKey(), 256);
            buf.writeUtf(entry.getValue(), 256);
        }
        buf.writeVarInt(data.entityPools.size());
        for (java.util.Map.Entry<String, List<String>> pool : data.entityPools.entrySet()) {
            buf.writeUtf(pool.getKey(), 256);
            buf.writeCollection(pool.getValue(), (b, s) -> b.writeUtf(s, 256));
        }
        writeOverrides(data.overrides, buf);
    }

    private static SpawnSettings.Data readData(FriendlyByteBuf buf) {
        SpawnSettings.Data data = new SpawnSettings.Data();
        data.enabledEntities = buf.readCollection(ArrayList::new, b -> b.readUtf(256));
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Too many entity models: " + count);
        }
        data.entityModels = new java.util.LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            String key = buf.readUtf(256);
            data.entityModels.put(key, buf.readUtf(256));
        }
        int poolCount = buf.readVarInt();
        if (poolCount < 0 || poolCount > MAX_ENTRIES) {
            throw new IllegalArgumentException("Too many entity pools: " + poolCount);
        }
        data.entityPools = new java.util.LinkedHashMap<>();
        for (int i = 0; i < poolCount; i++) {
            String poolKey = buf.readUtf(256);
            data.entityPools.put(poolKey, buf.readCollection(ArrayList::new, b -> b.readUtf(256)));
        }
        data.overrides = readOverrides(buf);
        return data;
    }

    public record OpenMenuPacket(List<String> availableModels, SpawnSettings.Data settings) {
        public static void encode(OpenMenuPacket packet, FriendlyByteBuf buf) {
            buf.writeCollection(packet.availableModels, (b, s) -> b.writeUtf(s, 256));
            writeData(packet.settings, buf);
        }

        public static OpenMenuPacket decode(FriendlyByteBuf buf) {
            List<String> models = buf.readCollection(ArrayList::new, b -> b.readUtf(256));
            return new OpenMenuPacket(models, readData(buf));
        }

        public static void handle(OpenMenuPacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    org.reiziven.ysm_bridge.client.gui.ModelManagerScreen.open(packet.availableModels, packet.settings)));
            ctx.setPacketHandled(true);
        }
    }

    public record SavePacket(SpawnSettings.Data settings) {
        public static void encode(SavePacket packet, FriendlyByteBuf buf) {
            writeData(packet.settings, buf);
        }

        public static SavePacket decode(FriendlyByteBuf buf) {
            return new SavePacket(readData(buf));
        }

        public static void handle(SavePacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender();
                if (sender == null || !sender.hasPermissions(2)) {
                    return;
                }
                if (packet.settings.enabledEntities.size() > MAX_ENTRIES
                        || packet.settings.entityModels.size() > MAX_ENTRIES || packet.settings.entityPools.size() > MAX_ENTRIES) {
                    return;
                }
                SpawnSettings.replace(packet.settings);
                // apply the new overrides to clients and to mobs that are already loaded
                sender.server.getPlayerList().getPlayers().forEach(MenuNetwork::sendOverrides);
                for (net.minecraft.server.level.ServerLevel level : sender.server.getAllLevels()) {
                    for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                        if (entity instanceof net.minecraft.world.entity.LivingEntity
                                && !(entity instanceof net.minecraft.world.entity.player.Player)
                                && !entity.getPersistentData().getString(YsmBridgeNetwork.NBT_MODEL).isEmpty()) {
                            entity.refreshDimensions();
                        }
                    }
                }
            });
            ctx.setPacketHandled(true);
        }
    }
}
