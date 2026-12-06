package com.beyondthevoid.network;

import com.beyondthevoid.client.ClientFogState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** styleId=-1 disables BeyondTheVoid fog outside private realities. */
public final class SyncRealityFogPacket {
    private final int styleId;

    public SyncRealityFogPacket(int styleId) {
        this.styleId = styleId;
    }

    public static void encode(SyncRealityFogPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.styleId);
    }

    public static SyncRealityFogPacket decode(FriendlyByteBuf buffer) {
        return new SyncRealityFogPacket(buffer.readVarInt());
    }

    public static void handle(SyncRealityFogPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientFogState.setStyleId(packet.styleId));
        context.setPacketHandled(true);
    }
}
