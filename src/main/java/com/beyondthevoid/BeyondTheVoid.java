package com.beyondthevoid;

import com.beyondthevoid.command.VoidCommands;
import com.beyondthevoid.registry.ModItems;
import com.beyondthevoid.network.ModNetwork;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.eventbus.api.IEventBus;

@Mod(BeyondTheVoid.MOD_ID)
public class BeyondTheVoid {
    public static final String MOD_ID = "beyondthevoid";

    public BeyondTheVoid() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModItems.ITEMS.register(modBus);
        ModItems.CREATIVE_TABS.register(modBus);
        ModNetwork.register();
    }

    @Mod.EventBusSubscriber(modid = MOD_ID)
    public static class ForgeEvents {
        @SubscribeEvent
        public static void registerCommands(RegisterCommandsEvent event) {
            VoidCommands.register(event.getDispatcher());
        }

    }
}
