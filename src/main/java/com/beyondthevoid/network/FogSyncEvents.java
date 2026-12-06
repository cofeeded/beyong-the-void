package com.beyondthevoid.network;

import com.beyondthevoid.BeyondTheVoid;
import com.beyondthevoid.dimension.VoidWorldData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Sends the saved style profile whenever a player enters or reconnects to a reality. */
@Mod.EventBusSubscriber(modid = BeyondTheVoid.MOD_ID)
public final class FogSyncEvents {
    private FogSyncEvents() {}

    @SubscribeEvent
    public static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player, event.getTo());
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player, player.level().dimension());
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player, player.level().dimension());
        }
    }

    private static void sync(ServerPlayer player, ResourceKey<Level> dimension) {
        int styleId = -1;
        if (player.getServer() == null) return;
        String path = dimension.location().getPath();
        if (path.startsWith("world_")) {
            try {
                int id = Integer.parseInt(path.substring("world_".length()));
                VoidWorldData.Entry entry = VoidWorldData.get(player.getServer().overworld()).getWorld(id);
                if (entry != null) styleId = entry.styleId;
            } catch (NumberFormatException ignored) {
                // Not one of the managed BeyondTheVoid world IDs.
            }
        }
        ModNetwork.sendFogStyle(player, styleId);
    }
}
