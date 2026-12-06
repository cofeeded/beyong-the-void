package com.beyondthevoid.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.server.level.WorldGenRegion;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Per-dimension chunk generator for BeyondTheVoid.
 * The persisted world seed is part of this generator instance, so chunk generation
 * is deterministic across restarts and independent between Infiniverse dimensions.
 */
public final class VoidShapeChunkGenerator extends FlatLevelSource {
    private final long worldSeed;
    private final int styleId;
    private final int compositionId;
    private final int landmarkTypeId;

    public VoidShapeChunkGenerator(FlatLevelGeneratorSettings settings, long worldSeed) {
        this(settings, worldSeed, RealityStyles.chooseForSeed(worldSeed),
                RealityComposition.DISTRIBUTED, RealityComposition.chooseLandmarkType(worldSeed));
    }

    public VoidShapeChunkGenerator(FlatLevelGeneratorSettings settings, long worldSeed, int styleId) {
        this(settings, worldSeed, styleId, RealityComposition.DISTRIBUTED,
                RealityComposition.chooseLandmarkType(worldSeed));
    }

    public VoidShapeChunkGenerator(FlatLevelGeneratorSettings settings, long worldSeed, int styleId,
                                   int compositionId, int landmarkTypeId) {
        super(settings);
        this.worldSeed = worldSeed;
        this.styleId = Math.floorMod(styleId, RealityStyles.size());
        this.compositionId = compositionId == RealityComposition.DISTANT_LANDMARK
                ? RealityComposition.DISTANT_LANDMARK : RealityComposition.DISTRIBUTED;
        this.landmarkTypeId = Math.floorMod(landmarkTypeId, 4);
    }

    public long worldSeed() {
        return worldSeed;
    }

    /**
     * Minecraft calls this during the normal chunk-generation pipeline. Work runs on
     * the supplied world-generation executor, never on the main server tick thread.
     */
    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender,
                                                        RandomState randomState,
                                                        StructureManager structureManager,
                                                        ChunkAccess chunk) {
        return CompletableFuture.supplyAsync(() -> {
            VoidChunkGeneration.generateChunk(chunk, worldSeed, styleId, compositionId, landmarkTypeId);
            return chunk;
        }, executor);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        int minY = heightAccessor.getMinBuildHeight();
        int height = heightAccessor.getHeight();
        BlockState[] states = VoidChunkGeneration.generateColumn(worldSeed, x, z, minY, height, styleId, compositionId, landmarkTypeId);
        return new NoiseColumn(minY, states);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types heightmapType,
                             LevelHeightAccessor heightAccessor, RandomState randomState) {
        int minY = heightAccessor.getMinBuildHeight();
        BlockState[] states = VoidChunkGeneration.generateColumn(
                worldSeed, x, z, minY, heightAccessor.getHeight(), styleId, compositionId, landmarkTypeId);
        for (int i = states.length - 1; i >= 0; i--) {
            if (heightmapType.isOpaque().test(states[i])) return minY + i + 1;
        }
        return minY;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        // Keep the arrival point comfortably above the permanent platform at Y=88.
        return 90;
    }

    @Override
    public int getGenDepth() {
        // Must match void_type.json: min_y=-128, height=768.
        return 768;
    }

    @Override
    public int getMinY() {
        // 768 buildable blocks: Y=-128 through Y=639.
        return -128;
    }

    @Override
    public int getSeaLevel() {
        return 63;
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState randomState,
                             BiomeManager biomeManager, StructureManager structureManager,
                             ChunkAccess chunk, GenerationStep.Carving step) {
        // Void geometry is generated directly in fillFromNoise; there are no vanilla carvers.
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structureManager,
                             RandomState randomState, ChunkAccess chunk) {
        // The geometry already includes its final block palette and surface.
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        // BeyondTheVoid is intentionally empty of vanilla world-spawned mobs for now.
    }

    @Override
    public void addDebugScreenInfo(List<String> lines, RandomState randomState, BlockPos pos) {
        lines.add("BeyondTheVoid seed: " + worldSeed);
        lines.add("Generator: deterministic abstract chunk generator");
        lines.add("Reality style: " + RealityStyles.get(styleId).name);
        lines.add("Reality layout: " + RealityComposition.name(compositionId));
        if (compositionId == RealityComposition.DISTANT_LANDMARK) {
            lines.add("Landmark: " + RealityComposition.landmarkName(landmarkTypeId));
        }
    }
}
