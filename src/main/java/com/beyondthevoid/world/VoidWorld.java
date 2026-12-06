package com.beyondthevoid.world;

import com.beyondthevoid.BeyondTheVoid;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.Level;

public final class VoidWorld {
    /**
     * Legacy shared dimension. Kept registered so existing shared-dimension
     * terrain from older saves is not orphaned or deleted.
     */
    public static final ResourceKey<Level> VOID_LEVEL =
            ResourceKey.create(Registries.DIMENSION, new ResourceLocation(BeyondTheVoid.MOD_ID, "the_void"));

    private VoidWorld() {}

    public static ResourceKey<Level> worldKey(int id) {
        return ResourceKey.create(Registries.DIMENSION,
                new ResourceLocation(BeyondTheVoid.MOD_ID, "world_" + id));
    }
}
