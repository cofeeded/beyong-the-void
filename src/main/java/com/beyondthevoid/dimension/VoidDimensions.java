package com.beyondthevoid.dimension;

import commoble.infiniverse.api.InfiniverseAPI;
import com.beyondthevoid.world.VoidWorld;
import com.beyondthevoid.worldgen.VoidShapeChunkGenerator;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;

import java.util.Objects;

/**
 * Creates a runtime dimension on demand for a saved /void world ID.
 */
public final class VoidDimensions {
    private VoidDimensions() {}

    public static ServerLevel getOrCreate(MinecraftServer server, int id) {
        ResourceKey<Level> levelKey = VoidWorld.worldKey(id);
        Registry<LevelStem> stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        LevelStem template = Objects.requireNonNull(stems.get(VoidWorld.VOID_LEVEL.location()),
                "Missing BeyondTheVoid template LevelStem: " + VoidWorld.VOID_LEVEL.location());
        VoidWorldData.Entry entry = VoidWorldData.get(server.overworld()).getWorld(id);
        if (entry == null) {
            throw new IllegalArgumentException("No saved BeyondTheVoid world profile for ID " + id);
        }
        if (!(template.generator() instanceof FlatLevelSource flatTemplate)) {
            throw new IllegalStateException("BeyondTheVoid template must use minecraft:flat so its biome settings can be reused");
        }

        // Each runtime dimension receives its own generator instance and saved seed.
        // The template dimension type and biome settings remain unchanged.
        LevelStem worldStem = new LevelStem(template.type(),
                new VoidShapeChunkGenerator(flatTemplate.settings(), entry.seed, entry.styleId,
                        entry.compositionId, entry.landmarkTypeId));
        return InfiniverseAPI.get().getOrCreateLevel(server, levelKey, () -> worldStem);
    }

}
