package com.beyondthevoid.registry;

import com.beyondthevoid.BeyondTheVoid;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, BeyondTheVoid.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, BeyondTheVoid.MOD_ID);

    public static final RegistryObject<Item> ABYSS_CORE = ITEMS.register("abyss_core",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    public static final RegistryObject<Item> RIFT_PICKAXE = ITEMS.register("rift_pickaxe",
            () -> new PickaxeItem(ModTiers.RIFT, 1, -2.8F,
                    new Item.Properties().rarity(Rarity.EPIC)));

    public static final RegistryObject<CreativeModeTab> BEYOND_THE_VOID_TAB = CREATIVE_TABS.register(
            "beyondthevoid",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.beyondthevoid"))
                    .icon(() -> new ItemStack(ABYSS_CORE.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ABYSS_CORE.get());
                        output.accept(RIFT_PICKAXE.get());
                    })
                    .build()
    );

    private ModItems() {}
}
