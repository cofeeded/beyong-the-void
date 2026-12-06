package com.beyondthevoid.network;

import com.beyondthevoid.BeyondTheVoid;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

/** Small server-to-client channel for dimension-specific visual settings. */
public final class ModNetwork {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(BeyondTheVoid.MOD_ID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals
    );

    private ModNetwork() {}

    public static void register() {
        CHANNEL.registerMessage(0, SyncRealityFogPacket.class,
                SyncRealityFogPacket::encode,
                SyncRealityFogPacket::decode,
                SyncRealityFogPacket::handle,
                Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void sendFogStyle(ServerPlayer player, int styleId) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncRealityFogPacket(styleId));
    }
}
