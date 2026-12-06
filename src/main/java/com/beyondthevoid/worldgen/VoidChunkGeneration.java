package com.beyondthevoid.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Pure, deterministic geometry sampler used by VoidShapeChunkGenerator.
 * It never loads chunks or touches a live ServerLevel: the same world seed and
 * absolute coordinates always produce exactly the same block state.
 */
public final class VoidChunkGeneration {
    private static final int CELL_SIZE = 4096;
    // Keeps every shape inside the existing 3x3 cell lookup, avoiding chunk seams.
    private static final double MAX_SHAPE_SCALE = 1900.0;
    // Leave a small safety margin inside the actual build range (-128..639).
    private static final int MIN_Y = -120;
    private static final int MAX_Y = 631;
    private static final int SAFE_RADIUS = 15;
    // Landmark worlds intentionally keep the first stretch of space sparse.
    // The main landmark is generated separately and is exempt from this filter.
    private static final double LANDMARK_SPARSE_RADIUS = 1450.0;
    private static final double WALKWAY_HALF_WIDTH = 4.5;
    private static final double APPROACH_HALF_WIDTH = 3.5;
    private static final int WALKWAY_HEADROOM = 4;

    // Chunks in the same 4096x4096 cell repeatedly use the same few structures.
    // Keep a small bounded LRU cache: this avoids rebuilding Random/Shape objects for
    // every adjacent chunk without retaining the whole explored world in memory.
    private static final int MAX_CACHED_SHAPE_SETS = 256;
    private static final Map<ShapeCacheKey, List<Shape>> SHAPE_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<ShapeCacheKey, List<Shape>>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<ShapeCacheKey, List<Shape>> eldest) {
                    return size() > MAX_CACHED_SHAPE_SETS;
                }
            });

    private VoidChunkGeneration() {}

    /** Fills a chunk during the normal world-generation pipeline on its worker executor. */
    public static void generateChunk(ChunkAccess chunk, long worldSeed) {
        generateChunk(chunk, worldSeed, RealityStyles.chooseForSeed(worldSeed),
                RealityComposition.DISTRIBUTED, RealityComposition.chooseLandmarkType(worldSeed));
    }

    public static void generateChunk(ChunkAccess chunk, long worldSeed, int styleId) {
        generateChunk(chunk, worldSeed, styleId, RealityComposition.DISTRIBUTED,
                RealityComposition.chooseLandmarkType(worldSeed));
    }

    public static void generateChunk(ChunkAccess chunk, long worldSeed, int styleId,
                                     int compositionId, int landmarkTypeId) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int minBuildY = chunk.getMinBuildHeight();
        int maxBuildY = minBuildY + chunk.getHeight();
        int fromY = Math.max(MIN_Y, minBuildY);
        int toY = Math.min(MAX_Y, maxBuildY - 1);
        if (fromY > toY) return;

        List<Shape> shapes = collectShapes(worldSeed, styleId, compositionId, landmarkTypeId, minX, minZ);
        if (shapes.isEmpty()) return;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Reuse one column buffer and one candidate list for the whole chunk. The old
        // implementation allocated a full BlockState[height] and ArrayList for each
        // of the 256 columns, which became expensive at larger build heights.
        BlockState[] column = new BlockState[chunk.getHeight()];
        List<Shape> columnShapes = new ArrayList<>(shapes.size());
        List<Shape> walkwayShapes = new ArrayList<>(4);
        int[] columnYRange = new int[2];
        int[] shapeYRange = new int[2];

        for (int localX = 0; localX < 16; localX++) {
            int x = minX + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = minZ + localZ;
                if (isArrivalSafeArea(x, z)) continue;

                if (!sampleColumn(x, z, minBuildY, column, shapes, columnShapes,
                        walkwayShapes, columnYRange, shapeYRange)) {
                    continue;
                }

                int columnFromY = Math.max(fromY, columnYRange[0]);
                int columnToY = Math.min(toY, columnYRange[1]);
                for (int y = columnFromY; y <= columnToY; y++) {
                    BlockState state = column[y - minBuildY];
                    if (!state.isAir()) {
                        pos.set(x, y, z);
                        chunk.setBlockState(pos, state, false);
                    }
                }
            }
        }
    }

    /** Supplies the exact same deterministic column to heightmap and spawn queries. */
    public static BlockState[] generateColumn(long worldSeed, int x, int z, int minY, int height) {
        return generateColumn(worldSeed, x, z, minY, height, RealityStyles.chooseForSeed(worldSeed),
                RealityComposition.DISTRIBUTED, RealityComposition.chooseLandmarkType(worldSeed));
    }

    public static BlockState[] generateColumn(long worldSeed, int x, int z, int minY, int height, int styleId) {
        return generateColumn(worldSeed, x, z, minY, height, styleId, RealityComposition.DISTRIBUTED,
                RealityComposition.chooseLandmarkType(worldSeed));
    }

    public static BlockState[] generateColumn(long worldSeed, int x, int z, int minY, int height,
                                              int styleId, int compositionId, int landmarkTypeId) {
        BlockState[] states = new BlockState[Math.max(0, height)];
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        if (height <= 0 || isArrivalSafeArea(x, z)) return states;

        int chunkMinX = Math.floorDiv(x, 16) * 16;
        int chunkMinZ = Math.floorDiv(z, 16) * 16;
        List<Shape> shapes = collectShapes(worldSeed, styleId, compositionId, landmarkTypeId, chunkMinX, chunkMinZ);
        sampleColumn(x, z, minY, states, shapes, new ArrayList<>(shapes.size()),
                new ArrayList<>(4), new int[2], new int[2]);
        return states;
    }

    private static boolean isArrivalSafeArea(int x, int z) {
        return (long) x * x + (long) z * z <= SAFE_RADIUS * SAFE_RADIUS;
    }

    private static boolean sampleColumn(int x, int z, int minY, BlockState[] states,
                                        List<Shape> shapes, List<Shape> columnShapes,
                                        List<Shape> walkwayShapes, int[] yRange, int[] shapeYRange) {
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        columnShapes.clear();
        walkwayShapes.clear();
        if (shapes.isEmpty()) return false;

        int absX = Math.abs(x);
        int absZ = Math.abs(z);
        boolean onArrivalPlatform = Math.max(absX, absZ) + Math.min(absX, absZ) / 2.0 <= 10.0;
        boolean hasSolidCandidate = false;
        int shapeFromY = Integer.MAX_VALUE;
        int shapeToY = Integer.MIN_VALUE;
        for (Shape shape : shapes) {
            if (shape.spawnAnchor) walkwayShapes.add(shape);
            if (shape.columnVerticalRange(x + 0.5, z + 0.5, shapeYRange)) {
                hasSolidCandidate = true;
                columnShapes.add(shape);
                shapeFromY = Math.min(shapeFromY, shapeYRange[0]);
                shapeToY = Math.max(shapeToY, shapeYRange[1]);
            }
        }
        if (onArrivalPlatform) return false;
        WalkwayCandidate walkway = findWalkway(walkwayShapes, x + 0.5, z + 0.5);
        if (!hasSolidCandidate) {
            if (walkway == null) return false;
            applyWalkway(states, minY, x, z, walkway);
            int floorY = Math.max(MIN_Y + 2, Math.min(MAX_Y - WALKWAY_HEADROOM - 1, walkway.floorY));
            yRange[0] = Math.max(minY, floorY - 1);
            yRange[1] = Math.min(minY + states.length - 1, floorY + WALKWAY_HEADROOM);
            return yRange[0] <= yRange[1];
        }
        if (columnShapes.isEmpty()) return false;

        // Only sample the vertical union of solid structures that can affect this column.
        // Each shape also has a conservative vertical bound, so expensive trigonometric
        // distance functions are not evaluated hundreds of blocks away from the shape.
        int fromY = Math.max(Math.max(MIN_Y, minY), shapeFromY);
        int toY = Math.min(Math.min(MAX_Y, minY + states.length - 1), shapeToY);
        if (fromY <= toY) {
            for (int y = fromY; y <= toY; y++) {
                double bestRatio = Double.POSITIVE_INFINITY;
                double bestDistance = Double.POSITIVE_INFINITY;
                Shape owner = null;
                for (Shape shape : columnShapes) {
                    if (y < shape.verticalMinY || y > shape.verticalMaxY) continue;
                    double dx = x + 0.5 - shape.cx;
                    double dz = z + 0.5 - shape.cz;
                    if (dx * dx + dz * dz > shape.horizontalRadius * shape.horizontalRadius) continue;
                    double distance = shape.distance(x + 0.5, y + 0.5, z + 0.5);
                    double ratio = distance / shape.thickness;
                    if (ratio < bestRatio) {
                        bestRatio = ratio;
                        bestDistance = distance;
                        owner = shape;
                    }
                }
                if (owner != null && bestRatio <= 1.0) {
                    states[y - minY] = owner.blockAt(x, y, z, bestDistance);
                }
            }
        }

        // Apply the same deterministic paths in every chunk after the solid geometry.
        // The landmark approach can cross chunks far from the landmark's solid body.
        if (walkway != null) {
            applyWalkway(states, minY, x, z, walkway);
            fromY = Math.min(fromY, walkway.floorY - 1);
            toY = Math.max(toY, walkway.floorY + WALKWAY_HEADROOM);
        }

        yRange[0] = Math.max(minY, fromY);
        yRange[1] = Math.min(minY + states.length - 1, toY);
        return yRange[0] <= yRange[1];
    }

    private static List<Shape> collectShapes(long worldSeed, int styleId, int compositionId,
                                             int landmarkTypeId, int minX, int minZ) {
        List<Shape> result = new ArrayList<>(40);
        for (Shape shape : getSpawnShapes(worldSeed, styleId, compositionId, landmarkTypeId)) {
            if (intersectsChunk(shape, minX, minZ)) result.add(shape);
        }

        // The per-kind bounds below are tighter than a single generic 1.55*scale
        // sphere. The 3x3 cell scan remains sufficient because the largest horizontal
        // bound is below CELL_SIZE, including structure thickness and walkways.
        int cellX = Math.floorDiv(minX + 8, CELL_SIZE);
        int cellZ = Math.floorDiv(minZ + 8, CELL_SIZE);
        for (int gx = cellX - 1; gx <= cellX + 1; gx++) {
            for (int gz = cellZ - 1; gz <= cellZ + 1; gz++) {
                for (Shape shape : getCellShapes(worldSeed, styleId, compositionId, gx, gz)) {
                    if (intersectsChunk(shape, minX, minZ)) result.add(shape);
                }
            }
        }
        return result;
    }

    private static List<Shape> getSpawnShapes(long worldSeed, int styleId,
                                              int compositionId, int landmarkTypeId) {
        ShapeCacheKey key = new ShapeCacheKey(worldSeed, styleId, compositionId, landmarkTypeId,
                Integer.MIN_VALUE, Integer.MIN_VALUE, true);
        synchronized (SHAPE_CACHE) {
            List<Shape> cached = SHAPE_CACHE.get(key);
            if (cached != null) return cached;
            List<Shape> created = List.copyOf(createSpawnShapes(worldSeed, RealityStyles.get(styleId),
                    compositionId, landmarkTypeId));
            SHAPE_CACHE.put(key, created);
            return created;
        }
    }

    private static List<Shape> getCellShapes(long worldSeed, int styleId, int compositionId, int gx, int gz) {
        ShapeCacheKey key = new ShapeCacheKey(worldSeed, styleId, compositionId, 0, gx, gz, false);
        synchronized (SHAPE_CACHE) {
            List<Shape> cached = SHAPE_CACHE.get(key);
            if (cached != null) return cached;

            RealityStyles.Style style = RealityStyles.get(styleId);
            long anchorSeed = mix(worldSeed ^ (gx * 341873128712L) ^ (gz * 132897987541L));
            Random random = new Random(anchorSeed);
            List<Shape> created = new ArrayList<>(style.maxShapesPerCell);
            if (random.nextFloat() >= style.skippedCellChance) {
                int countRange = style.maxShapesPerCell - style.minShapesPerCell + 1;
                int count = style.minShapesPerCell + random.nextInt(Math.max(1, countRange));
                for (int n = 0; n < count; n++) {
                    int cx = gx * CELL_SIZE + random.nextInt(CELL_SIZE);
                    int cz = gz * CELL_SIZE + random.nextInt(CELL_SIZE);
                    int cy = -128 + random.nextInt(768);
                    int kind = style.chooseGeometryKind(random);

                    double scale = style.minScale + random.nextDouble() * (style.maxScale - style.minScale);
                    if (random.nextFloat() < style.colossalChance) {
                        scale += style.colossalBonusMin
                                + random.nextDouble() * (style.colossalBonusMax - style.colossalBonusMin);
                    }
                    scale = Math.min(scale, MAX_SHAPE_SCALE);
                    double thickness = structureThickness(scale, random);
                    double vertical = verticalScale(scale, random, style);
                    double rotation = random.nextDouble() * Math.PI * 2.0;

                    Shape shape = new Shape(mix(anchorSeed + n * 0x9E3779B97F4A7C15L),
                            cx, cy, cz, kind, scale, thickness, rotation,
                            random.nextDouble() * Math.PI * 2.0, vertical, style, false);
                    // Landmark-layout worlds keep the spawn region intentionally open.
                    // Other procedural structures begin only beyond the sparse radius.
                    if (compositionId != RealityComposition.DISTANT_LANDMARK
                            || Math.sqrt((double) cx * cx + (double) cz * cz)
                            - shape.horizontalRadius >= LANDMARK_SPARSE_RADIUS) {
                        created.add(shape);
                    }
                }
            }
            List<Shape> immutable = List.copyOf(created);
            SHAPE_CACHE.put(key, immutable);
            return immutable;
        }
    }

    private static final class ShapeCacheKey {
        final long seed;
        final int styleId;
        final int compositionId;
        final int landmarkTypeId;
        final int cellX;
        final int cellZ;
        final boolean spawn;

        ShapeCacheKey(long seed, int styleId, int compositionId, int landmarkTypeId,
                      int cellX, int cellZ, boolean spawn) {
            this.seed = seed;
            this.styleId = styleId;
            this.compositionId = compositionId;
            this.landmarkTypeId = landmarkTypeId;
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.spawn = spawn;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof ShapeCacheKey)) return false;
            ShapeCacheKey key = (ShapeCacheKey) other;
            return seed == key.seed && styleId == key.styleId
                    && compositionId == key.compositionId && landmarkTypeId == key.landmarkTypeId
                    && cellX == key.cellX && cellZ == key.cellZ && spawn == key.spawn;
        }

        @Override
        public int hashCode() {
            int result = Long.hashCode(seed);
            result = 31 * result + styleId;
            result = 31 * result + compositionId;
            result = 31 * result + landmarkTypeId;
            result = 31 * result + cellX;
            result = 31 * result + cellZ;
            result = 31 * result + (spawn ? 1 : 0);
            return result;
        }
    }

    /** Three or four distinct colossal forms guarantee visible geometry near spawn. */
    private static List<Shape> createSpawnShapes(long worldSeed, RealityStyles.Style style,
                                                  int compositionId, int landmarkTypeId) {
        if (compositionId == RealityComposition.DISTANT_LANDMARK) {
            return createDistantLandmark(worldSeed, style, landmarkTypeId);
        }
        Random random = new Random(mix(worldSeed ^ 0x6A09E667F3BCC909L));
        int count = 3 + random.nextInt(2);
        List<Shape> shapes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int cx = random.nextInt(361) - 180;
            int cz = random.nextInt(361) - 180;
            // Keep the first monumental forms near the spawn routes, but let them
            // rise far above and below the arrival platform in the taller dimension.
            int cy = 128 + random.nextInt(385);
            int kind = style.chooseGeometryKind(random);
            double scale = style.minScale + random.nextDouble() * (style.maxScale - style.minScale);
            if (random.nextFloat() < style.colossalChance) {
                scale += style.colossalBonusMin
                        + random.nextDouble() * (style.colossalBonusMax - style.colossalBonusMin);
            }
            scale = Math.min(scale, MAX_SHAPE_SCALE);
            double thickness = structureThickness(scale, random);
            double rotation = random.nextDouble() * Math.PI * 2.0;
            shapes.add(new Shape(mix(worldSeed + i * 0xD1B54A32D192ED03L),
                    cx, cy, cz, kind, scale, thickness, rotation,
                    random.nextDouble() * Math.PI * 2.0,
                    verticalScale(scale, random, style), style, true));
        }
        return shapes;
    }

    /**
     * A rare macro-composition: an almost empty approach region and one enormous
     * explorable landmark on the horizon. The same generated shape also owns a
     * continuous, deterministic approach terrace that crosses chunk boundaries.
     */
    private static List<Shape> createDistantLandmark(long worldSeed, RealityStyles.Style style, int landmarkTypeId) {
        Random random = new Random(mix(worldSeed ^ 0x3C79AC492BA7B653L));
        double angle = random.nextDouble() * Math.PI * 2.0;
        int type = Math.floorMod(landmarkTypeId, 4);
        double scale = type == RealityComposition.CASTLE
                ? 500.0 + random.nextDouble() * 150.0
                : 520.0 + random.nextDouble() * 160.0;
        double radiusFactor;
        double vertical;
        double centerY;
        switch (type) {
            case RealityComposition.CASTLE:
                // The castle should be visible from spawn with ordinary render distance,
                // while still feeling like a distant destination.
                radiusFactor = 0.22;
                vertical = 0.66 + random.nextDouble() * 0.06;
                // Leave headroom for the keep's high tower and roofs within Y=-128..639.
                centerY = 225.0;
                break;
            case RealityComposition.FORTRESS:
                radiusFactor = 1.28;
                vertical = 0.58 + random.nextDouble() * 0.05;
                centerY = 250.0;
                break;
            case RealityComposition.PALACE:
                radiusFactor = 1.08;
                vertical = 0.50 + random.nextDouble() * 0.045;
                centerY = 260.0;
                break;
            default:
                radiusFactor = 1.30;
                vertical = 0.48 + random.nextDouble() * 0.02;
                centerY = 270.0;
                break;
        }
        // Keep the near face around the ordinary fog/horizon distance so the silhouette
        // can be noticed from spawn, while the central entrance is still a few minutes away.
        double distance = scale * (radiusFactor + 0.52) + 50.0 + random.nextDouble() * 70.0;
        double cx = Math.cos(angle) * distance;
        double cz = Math.sin(angle) * distance;
        double thickness = type == RealityComposition.CASTLE
                ? 18.0 + random.nextDouble() * 7.0
                : 24.0 + random.nextDouble() * 13.0;
        // Local +Z is the entrance side; orient it toward the player's origin.
        double rotation = -angle - Math.PI / 2.0;
        double phase = random.nextDouble() * Math.PI * 2.0;
        int kind = 10 + type;
        Shape landmark = new Shape(mix(worldSeed ^ 0xDB4F0B9175AE2165L),
                cx, centerY, cz, kind, scale, thickness, rotation, phase,
                vertical, style, true);
        return List.of(landmark);
    }

    /** Surface thickness grows with the object, preventing giant forms becoming threads. */
    private static double structureThickness(double scale, Random random) {
        return Math.max(20.0, Math.min(108.0,
                scale * (0.045 + random.nextDouble() * 0.035)));
    }

    /**
     * Gives structures enough vertical volume to use the expanded 768-block range,
     * while keeping their horizontal dimensions colossal and their surfaces thick.
     */
    private static double verticalScale(double scale, Random random, RealityStyles.Style style) {
        double desiredHalfHeight = style.minVerticalHalfHeight
                + random.nextDouble() * (style.maxVerticalHalfHeight - style.minVerticalHalfHeight);
        return Math.max(0.055, Math.min(0.72, desiredHalfHeight / scale));
    }

    private static boolean intersectsChunk(Shape shape, int minX, int minZ) {
        double dx = Math.max(Math.max(minX - shape.cx, 0), shape.cx - (minX + 15));
        double dz = Math.max(Math.max(minZ - shape.cz, 0), shape.cz - (minZ + 15));
        double radius = shape.horizontalRadius;
        if (dx * dx + dz * dz <= radius * radius) return true;
        // The landmark's approach is a narrow segment from the origin to its outer ring.
        // Use a segment/rectangle test rather than a giant bounding circle so distant
        // path chunks can find the walkway without making all surrounding chunks scan it.
        return shape.spawnAnchor && segmentIntersectsExpandedChunk(0.0, 0.0,
                shape.approachEndX, shape.approachEndZ, minX, minZ,
                minX + 15.0, minZ + 15.0, shape.approachHalfWidth + 1.5);
    }

    private static boolean segmentIntersectsExpandedChunk(double x0, double z0, double x1, double z1,
                                                            double minX, double minZ, double maxX, double maxZ,
                                                            double expand) {
        double left = minX - expand;
        double right = maxX + expand;
        double top = minZ - expand;
        double bottom = maxZ + expand;
        double dx = x1 - x0;
        double dz = z1 - z0;
        double txMin;
        double txMax;
        if (Math.abs(dx) < 1.0E-9) {
            if (x0 < left || x0 > right) return false;
            txMin = Double.NEGATIVE_INFINITY;
            txMax = Double.POSITIVE_INFINITY;
        } else {
            double tx1 = (left - x0) / dx;
            double tx2 = (right - x0) / dx;
            txMin = Math.min(tx1, tx2);
            txMax = Math.max(tx1, tx2);
        }
        double tzMin;
        double tzMax;
        if (Math.abs(dz) < 1.0E-9) {
            if (z0 < top || z0 > bottom) return false;
            tzMin = Double.NEGATIVE_INFINITY;
            tzMax = Double.POSITIVE_INFINITY;
        } else {
            double tz1 = (top - z0) / dz;
            double tz2 = (bottom - z0) / dz;
            tzMin = Math.min(tz1, tz2);
            tzMax = Math.max(tz1, tz2);
        }
        double enter = Math.max(0.0, Math.max(txMin, tzMin));
        double exit = Math.min(1.0, Math.min(txMax, tzMax));
        return enter <= exit;
    }

    private static WalkwayCandidate findWalkway(List<Shape> shapes, double wx, double wz) {
        WalkwayCandidate best = null;
        for (Shape shape : shapes) {
            WalkwayCandidate candidate = shape.walkwayAt(wx, wz);
            if (candidate != null && (best == null || candidate.centerlineDistance < best.centerlineDistance)) {
                best = candidate;
            }
        }
        return best;
    }

    private static void applyWalkway(BlockState[] column, int minY, int x, int z,
                                     WalkwayCandidate walkway) {
        int floorY = Math.max(MIN_Y + 2, Math.min(MAX_Y - WALKWAY_HEADROOM - 1, walkway.floorY));
        Block floorBlock = walkway.edge ? walkway.edgeBlock : walkway.floorBlock;
        for (int depth = 0; depth < 2; depth++) {
            int y = floorY - depth;
            int index = y - minY;
            if (index < 0 || index >= column.length) continue;
            Block block = depth == 1 ? walkway.underBlock : floorBlock;
            if (walkway.marker && depth == 0 && !walkway.edge) block = walkway.markerBlock;
            column[index] = block.defaultBlockState();
        }
        for (int dy = 1; dy <= WALKWAY_HEADROOM; dy++) {
            int index = floorY + dy - minY;
            if (index >= 0 && index < column.length) column[index] = Blocks.AIR.defaultBlockState();
        }
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }

    /** Data returned by Shape.walkwayAt and consumed by the column sampler. */
    private static final class WalkwayCandidate {
        final int floorY;
        final double centerlineDistance;
        final boolean edge;
        final boolean marker;
        final Block floorBlock;
        final Block edgeBlock;
        final Block underBlock;
        final Block markerBlock;

        WalkwayCandidate(int floorY, double centerlineDistance, boolean edge, boolean marker,
                         Block floorBlock, Block edgeBlock, Block underBlock, Block markerBlock) {
            this.floorY = floorY;
            this.centerlineDistance = centerlineDistance;
            this.edge = edge;
            this.marker = marker;
            this.floorBlock = floorBlock;
            this.edgeBlock = edgeBlock;
            this.underBlock = underBlock;
            this.markerBlock = markerBlock;
        }
    }

    private static final class Shape {
        final long seed;
        final double cx, cy, cz, scale, thickness, rotation, phase, vertical;
        final int verticalMinY, verticalMaxY;
        final double horizontalRadius;
        final double approachHalfWidth;
        final double approachEndX;
        final double approachEndZ;
        final int kind;
        final RealityStyles.Style style;
        final boolean spawnAnchor;
        final double cos, sin;

        Shape(long seed, double cx, double cy, double cz, int kind, double scale,
              double thickness, double rotation, double phase, double vertical,
              RealityStyles.Style style, boolean spawnAnchor) {
            this.seed = seed;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.kind = kind;
            this.scale = scale;
            this.thickness = thickness;
            this.rotation = rotation;
            this.phase = phase;
            this.vertical = vertical;
            this.style = style;
            this.spawnAnchor = spawnAnchor;
            // Landmark castles get a broad processional causeway; ordinary approaches stay narrow.
            this.approachHalfWidth = kind == 10 ? Math.max(12.0, scale * 0.042) : APPROACH_HALF_WIDTH;
            // Tight, conservative bounds are crucial here: the previous generic
            // radius/height bounds made many columns test shapes that could never
            // touch them. Bounds include thickness, walkways and spawn approaches.
            double shapeRadius;
            double walkwayRadius;
            switch (kind) {
                case 0: shapeRadius = scale * 1.04; walkwayRadius = scale * 0.745; break;
                case 1: shapeRadius = scale * 0.74; walkwayRadius = scale * 0.645; break;
                case 2: shapeRadius = scale * 0.90; walkwayRadius = scale * 0.805; break;
                case 3: shapeRadius = scale * 0.55; walkwayRadius = scale * 0.565; break;
                case 4: shapeRadius = scale * 1.33; walkwayRadius = scale * 0.745; break;
                case 6: shapeRadius = scale * 1.22; walkwayRadius = scale * 0.685; break;
                case 7: shapeRadius = scale * 0.80; walkwayRadius = scale * 0.725; break;
                case 8: shapeRadius = scale * 0.81; walkwayRadius = scale * 0.805; break;
                case 9: shapeRadius = scale * 1.28; walkwayRadius = scale * 0.755; break;
                case 10: shapeRadius = scale * 1.00; walkwayRadius = scale * 0.68; break;
                case 11: shapeRadius = scale * 1.28; walkwayRadius = scale * 0.86; break;
                case 12: shapeRadius = scale * 1.08; walkwayRadius = scale * 0.82; break;
                case 13: shapeRadius = scale * 1.30; walkwayRadius = scale * 0.88; break;
                case 14: shapeRadius = scale * 0.98; walkwayRadius = scale * 0.72; break;
                case 15: shapeRadius = scale * 0.92; walkwayRadius = scale * 0.72; break;
                case 16: shapeRadius = scale * 1.02; walkwayRadius = scale * 0.76; break;
                case 17: shapeRadius = scale * 1.06; walkwayRadius = scale * 0.78; break;
                case 18: shapeRadius = scale * 1.12; walkwayRadius = scale * 0.82; break;
                case 19: shapeRadius = scale * 0.94; walkwayRadius = scale * 0.72; break;
                case 20: shapeRadius = scale * 1.18; walkwayRadius = scale * 0.82; break;
                case 21: shapeRadius = scale * 1.08; walkwayRadius = scale * 0.78; break;
                case 22: shapeRadius = scale * 1.00; walkwayRadius = scale * 0.76; break;
                case 23: shapeRadius = scale * 1.06; walkwayRadius = scale * 0.78; break;
                default: shapeRadius = scale * 0.82; walkwayRadius = scale * 0.685; break;
            }
            double thicknessMargin = (kind == 4 || kind == 9) ? thickness * 1.5 : thickness;
            this.horizontalRadius = Math.max(shapeRadius + thicknessMargin + 2.0,
                    walkwayRadius + Math.max(WALKWAY_HALF_WIDTH, approachHalfWidth) + 1.0);

            // Each geometry family has a much smaller true vertical envelope than the
            // old scale*1.15 bound. The extra margin preserves the complete surface
            // thickness and the gently undulating walkways around each shape.
            double localVerticalExtent;
            switch (kind) {
                case 0: localVerticalExtent = (scale * 0.72 + thickness + 3.0) / 1.15; break;
                case 1: localVerticalExtent = scale * 0.38 + thickness * 1.36; break;
                case 2: localVerticalExtent = scale * 0.18 + thickness * 1.50; break;
                case 3: localVerticalExtent = scale * 0.122 + thickness * 1.50; break;
                case 4: localVerticalExtent = (scale * 0.92 + thickness) / 1.08; break;
                case 6: localVerticalExtent = scale * 0.86 + thickness; break;
                case 7: localVerticalExtent = scale * 0.795 + thickness; break;
                case 8: localVerticalExtent = scale * 0.372 + thickness; break;
                case 9: localVerticalExtent = (scale * 0.895 + thickness) / 1.08; break;
                case 10: localVerticalExtent = scale * 0.84 + thickness * 1.5; break;
                case 11: localVerticalExtent = scale * 0.72 + thickness * 1.5; break;
                case 12: localVerticalExtent = scale * 0.52 + thickness * 1.5; break;
                case 13: localVerticalExtent = scale * 0.74 + thickness * 1.5; break;
                case 14: localVerticalExtent = scale * 0.46 + thickness * 1.4; break;
                case 15: localVerticalExtent = scale * 0.48 + thickness * 1.4; break;
                case 16: localVerticalExtent = scale * 0.34 + thickness * 1.4; break;
                case 17: localVerticalExtent = scale * 0.58 + thickness * 1.4; break;
                case 18: localVerticalExtent = scale * 0.56 + thickness * 1.4; break;
                case 19: localVerticalExtent = scale * 0.68 + thickness * 1.4; break;
                case 20: localVerticalExtent = scale * 0.42 + thickness * 1.4; break;
                case 21: localVerticalExtent = scale * 0.60 + thickness * 1.4; break;
                case 22: localVerticalExtent = scale * 0.38 + thickness * 1.4; break;
                case 23: localVerticalExtent = scale * 0.66 + thickness * 1.4; break;
                default: localVerticalExtent = scale * 0.215 + thickness; break;
            }
            double verticalExtent = Math.max(18.0, localVerticalExtent * vertical + 2.0);
            int lowerBound = (int)Math.floor(cy - verticalExtent);
            int upperBound = (int)Math.ceil(cy + verticalExtent);
            // Spawn-anchor approach walkways descend all the way from the main
            // arrival platform (Y=88) to the structure. Include that path explicitly
            // so the tighter geometry bounds never clip a valid connecting walkway.
            if (spawnAnchor) {
                lowerBound = Math.min(lowerBound, 82);
                upperBound = Math.max(upperBound, (int)Math.ceil(cy + 14.0));
            }
            this.verticalMinY = lowerBound;
            this.verticalMaxY = upperBound;
            this.cos = Math.cos(rotation);
            this.sin = Math.sin(rotation);
            double directionX = cx;
            double directionZ = cz;
            double directionLength = Math.sqrt(directionX * directionX + directionZ * directionZ);
            if (directionLength > 1.0) {
                directionX /= directionLength;
                directionZ /= directionLength;
            } else {
                directionX = Math.cos(phase);
                directionZ = Math.sin(phase);
            }
            double entranceAngle = Math.atan2(-directionZ, -directionX);
            double endpointRadius = walkwayRadius(entranceAngle);
            this.approachEndX = cx - directionX * endpointRadius;
            this.approachEndZ = cz - directionZ * endpointRadius;
        }

        /**
         * Returns a tight vertical range for the structures that can touch one X/Z column.
         * The castle uses separate feature bounds so empty courtyard columns do not scan
         * hundreds of irrelevant Y levels during chunk generation.
         */
        boolean columnVerticalRange(double wx, double wz, int[] out) {
            double dx = wx - cx;
            double dz = wz - cz;
            if (kind != 10) {
                if (dx * dx + dz * dz > horizontalRadius * horizontalRadius) return false;
                out[0] = verticalMinY;
                out[1] = verticalMaxY;
                return true;
            }

            double localX = dx * cos - dz * sin;
            double localZ = dx * sin + dz * cos;
            double s = scale;
            double minLocalY = Double.POSITIVE_INFINITY;
            double maxLocalY = Double.NEGATIVE_INFINITY;

            boolean nearWall = (Math.abs(Math.abs(localX) - s * 0.64) < s * 0.085
                    && Math.abs(localZ) < s * 0.665)
                    || (Math.abs(Math.abs(localZ) - s * 0.58) < s * 0.085
                    && Math.abs(localX) < s * 0.725);
            if (nearWall) {
                minLocalY = Math.min(minLocalY, -s * 0.25);
                maxLocalY = Math.max(maxLocalY, s * 0.11);
            }

            double halfX = s * 0.64;
            double halfZ = s * 0.58;
            double reachSq = s * 0.17 * s * 0.17;
            double ax = localX - halfX, bx = localX + halfX;
            double az = localZ - halfZ, bz = localZ + halfZ;
            boolean nearCornerTower = ax * ax + az * az < reachSq || ax * ax + bz * bz < reachSq
                    || bx * bx + az * az < reachSq || bx * bx + bz * bz < reachSq;
            if (nearCornerTower) {
                minLocalY = Math.min(minLocalY, -s * 0.24);
                maxLocalY = Math.max(maxLocalY, s * 0.57);
            }

            double gateHalf = s * 0.135;
            boolean nearGate = Math.abs(localX) < s * 0.34 && Math.abs(localZ - halfZ) < s * 0.19;
            if (nearGate) {
                minLocalY = Math.min(minLocalY, -s * 0.24);
                maxLocalY = Math.max(maxLocalY, s * 0.45);
            }

            boolean nearKeep = Math.abs(localX) < s * 0.40 && Math.abs(localZ + s * 0.165) < s * 0.34;
            if (nearKeep) {
                minLocalY = Math.min(minLocalY, -s * 0.24);
                maxLocalY = Math.max(maxLocalY, s * 0.80);
            }

            boolean nearWing = Math.abs(Math.abs(localX) - s * 0.405) < s * 0.17
                    && Math.abs(localZ + s * 0.135) < s * 0.25;
            if (nearWing) {
                minLocalY = Math.min(minLocalY, -s * 0.19);
                maxLocalY = Math.max(maxLocalY, s * 0.24);
            }

            boolean nearChapel = Math.abs(localX) < s * 0.19 && Math.abs(localZ - s * 0.285) < s * 0.21;
            if (nearChapel) {
                minLocalY = Math.min(minLocalY, -s * 0.20);
                maxLocalY = Math.max(maxLocalY, s * 0.49);
            }

            boolean nearCourtyardFloor = Math.abs(localX) < s * 0.60
                    && Math.abs(localZ) < s * 0.535;
            if (nearCourtyardFloor) {
                minLocalY = Math.min(minLocalY, -s * 0.225);
                maxLocalY = Math.max(maxLocalY, -s * 0.145);
            }

            boolean nearProcessionalPath = Math.abs(localX) < s * 0.13
                    && localZ > -s * 0.48 && localZ < s * 0.64;
            if (nearProcessionalPath) {
                minLocalY = Math.min(minLocalY, -s * 0.23);
                maxLocalY = Math.max(maxLocalY, -s * 0.11);
            }

            boolean nearFountain = (localX + s * 0.30) * (localX + s * 0.30)
                    + (localZ - s * 0.12) * (localZ - s * 0.12) < s * 0.13 * s * 0.13;
            if (nearFountain) {
                minLocalY = Math.min(minLocalY, -s * 0.20);
                maxLocalY = Math.max(maxLocalY, s * 0.10);
            }

            if (!Double.isFinite(minLocalY)) return false;
            int margin = (int)Math.ceil(thickness + 4.0);
            out[0] = Math.max(MIN_Y, (int)Math.floor(cy + minLocalY * vertical) - margin);
            out[1] = Math.min(MAX_Y, (int)Math.ceil(cy + maxLocalY * vertical) + margin);
            return out[0] <= out[1];
        }

        WalkwayCandidate walkwayAt(double wx, double wz) {
            // No universal circular promenade: it made every architectural family
            // look like a set of giant arches. Only spawn-anchor structures get a
            // direct deterministic approach from the arrival platform.
            if (!spawnAnchor) return null;

            double endX = approachEndX;
            double endZ = approachEndZ;
            double lenSq = endX * endX + endZ * endZ;
            if (lenSq <= 1.0) return null;

            double t = (wx * endX + wz * endZ) / lenSq;
            if (t < 0.0 || t > 1.0) return null;

            double closestX = t * endX;
            double closestZ = t * endZ;
            double lateral = Math.sqrt((wx - closestX) * (wx - closestX)
                    + (wz - closestZ) * (wz - closestZ));
            if (lateral > approachHalfWidth) return null;

            int endY = walkwayHeight(Math.atan2(-cz, -cx));
            int floorY = (int)Math.round(88.0 + (endY - 88.0) * t);
            return new WalkwayCandidate(floorY, lateral,
                    lateral >= approachHalfWidth - 1.0,
                    Math.floorMod((int)Math.floor(t * Math.sqrt(lenSq) / 12.0), 8) == 0,
                    style.primaryBlock, style.accentBlock, style.primaryBlock, style.rareBlock);
        }

        private double walkwayRadius(double angle) {
            double base;
            switch (kind) {
                case 0: base = 0.72; break;
                case 1: base = 0.62; break;
                case 2: base = 0.78; break;
                case 3: base = 0.54; break;
                case 4: base = 0.72; break;
                case 6: base = 0.66; break;
                case 7: base = 0.70; break;
                case 8: base = 0.78; break;
                case 9: base = 0.73; break;
                case 10: base = 0.60; break;
                case 11: base = 0.86; break;
                case 12: base = 0.82; break;
                case 13: base = 0.88; break;
                case 14: base = 0.72; break;
                case 15: base = 0.72; break;
                case 16: base = 0.76; break;
                case 17: base = 0.78; break;
                case 18: base = 0.82; break;
                case 19: base = 0.72; break;
                case 20: base = 0.82; break;
                case 21: base = 0.78; break;
                case 22: base = 0.76; break;
                case 23: base = 0.78; break;
                default: base = 0.66; break;
            }
            return scale * (base + 0.025 * Math.sin(angle * 3.0 + phase));
        }

        private int walkwayHeight(double angle) {
            if (kind == 10) {
                // The approach meets the front gate at courtyard level.
                return (int)Math.round(cy - scale * vertical * 0.19);
            }
            double height = cy + Math.sin(angle * 2.0 + phase) * 9.0
                    + Math.sin(angle * 5.0 + phase * 0.7) * 2.0;
            return (int)Math.round(Math.max(MIN_Y + 16.0,
                    Math.min(MAX_Y - WALKWAY_HEADROOM - 16.0, height)));
        }

        double distance(double wx, double wy, double wz) {
            double dx = wx - cx;
            double dz = wz - cz;
            double x = dx * cos - dz * sin;
            double z = dx * sin + dz * cos;
            double y = (wy - cy) / vertical;
            double main;
            switch (kind) {
                case 0: main = cubeShell(x, y, z); break;
                case 1: main = spiral(x, y, z); break;
                case 2: main = triangle(x, y, z); break;
                case 3: main = stair(x, y, z); break;
                case 4: main = gyroid(x, y, z); break;
                case 6: main = crossedBeams(x, y, z); break;
                case 7: main = verticalRing(x, y, z); break;
                case 8: main = layeredPlatforms(x, y, z); break;
                case 9: main = nestedFrames(x, y, z); break;
                case 10: main = castleKeep(x, y, z); break;
                case 11: main = fortress(x, y, z); break;
                case 12: main = palace(x, y, z); break;
                case 13: main = impossibleCitadel(x, y, z); break;
                case 14: main = ziggurat(x, y, z); break;
                case 15: main = colonnade(x, y, z); break;
                case 16: main = labyrinth(x, y, z); break;
                case 17: main = radialFan(x, y, z); break;
                case 18: main = bridgeLattice(x, y, z); break;
                case 19: main = hangingSpire(x, y, z); break;
                case 20: main = floatingIslands(x, y, z); break;
                case 21: main = branchingStructure(x, y, z); break;
                case 22: main = radialSpokes(x, y, z); break;
                case 23: main = interlockedSlabs(x, y, z); break;
                default: main = rounded(x, y, z); break;
            }
            return main;
        }


        private double cubeShell(double x, double y, double z) {
            double half = scale * 0.72;
            double qx = Math.abs(x) - half;
            double qy = Math.abs(y) * 1.15 - half;
            double qz = Math.abs(z) - half;
            double ox = Math.max(qx, 0.0);
            double oy = Math.max(qy, 0.0);
            double oz = Math.max(qz, 0.0);
            double outside = Math.sqrt(ox * ox + oy * oy + oz * oz);
            double inside = Math.min(Math.max(qx, Math.max(qy, qz)), 0.0);
            double cut = Math.sin(x * 0.018 + phase) * Math.cos(z * 0.021 - phase) * 12.0;
            return Math.abs(outside + inside + cut * 0.18);
        }

        /** A thick, continuous helical ribbon rather than a one-block wire. */
        private double spiral(double x, double y, double z) {
            double radius = Math.sqrt(x * x + z * z);
            double angle = Math.atan2(z, x);
            double turns = angle + radius / (scale * 0.42) * 2.0 * Math.PI;
            double wave = Math.sin(turns * 2.0 + phase) * scale * 0.12;
            double targetRadius = scale * 0.62 + wave;
            double targetHeight = Math.sin(turns + phase) * scale * 0.38;
            double radial = Math.abs(radius - targetRadius);
            double height = Math.abs(y - targetHeight);
            return Math.sqrt(radial * radial + height * height * 0.55);
        }

        private double triangle(double x, double y, double z) {
            double radius = scale * 0.9;
            double a = distanceSegment(x, z, 0, -radius, radius * 0.866, radius * 0.5);
            double b = distanceSegment(x, z, radius * 0.866, radius * 0.5, -radius * 0.866, radius * 0.5);
            double c = distanceSegment(x, z, -radius * 0.866, radius * 0.5, 0, -radius);
            double edge = Math.min(a, Math.min(b, c));
            double verticalWave = Math.abs(y - Math.sin(x * 0.012 + phase) * scale * 0.18);
            return Math.sqrt(edge * edge + verticalWave * verticalWave * 0.45);
        }

        /** Broad treads overlap slightly, preventing visible gaps between stair segments. */
        private double stair(double x, double y, double z) {
            double radius = Math.sqrt(x * x + z * z);
            double angle = Math.atan2(z, x);
            double progress = (angle + Math.PI) / (Math.PI * 2.0);
            // Many shallow treads keep the physical rise below a block or so per step,
            // even after the vertical compression used by colossal structures.
            double stepCount = 128.0;
            double step = Math.floor(progress * stepCount);
            double targetY = ((step / (stepCount - 1.0)) - 0.5) * scale * 0.18
                    + Math.sin(phase) * scale * 0.02;
            double targetRadius = scale * (0.50 + 0.025 * Math.sin(step * 0.28 + phase));
            double treadDepth = scale * 0.018;
            double radial = Math.max(0.0, Math.abs(radius - targetRadius) - treadDepth);
            double treadHeight = Math.max(2.0, scale * 0.012);
            double verticalDistance = Math.max(0.0, Math.abs(y - targetY) - treadHeight);
            return Math.sqrt(radial * radial + verticalDistance * verticalDistance * 0.45);
        }

        private double gyroid(double x, double y, double z) {
            double frequency = 2.0 * Math.PI / (scale * 0.72);
            double value = Math.sin(x * frequency + phase) * Math.cos(y * frequency)
                    + Math.sin(y * frequency) * Math.cos(z * frequency + phase * 0.7)
                    + Math.sin(z * frequency) * Math.cos(x * frequency - phase * 0.4);
            double warp = Math.sin(x * 0.008 + phase) * Math.cos(z * 0.009 - phase) * 0.22;
            double surface = Math.abs(value + warp) * scale * 0.12;
            double envelope = Math.max(Math.abs(x), Math.max(Math.abs(z), Math.abs(y) * 1.08))
                    - scale * 0.92;
            return Math.max(surface, envelope);
        }

        /** Solid rounded tube: its interior is filled instead of being a paper-thin shell. */
        private double rounded(double x, double y, double z) {
            double radius = Math.sqrt(x * x + z * z);
            double angle = Math.atan2(z, x);
            double major = scale * (0.48 + 0.12 * Math.sin(angle * 3.0 + phase));
            double tube = scale * (0.18 + 0.035 * Math.sin(y * 0.018 + phase));
            double torus = Math.sqrt((radius - major) * (radius - major) + y * y) - tube;
            double ripple = Math.sin(angle * 7.0 + phase) * Math.min(18.0, scale * 0.012);
            return Math.max(0.0, torus + ripple);
        }


        /** Several enormous solid beams cross in different directions. */
        private double crossedBeams(double x, double y, double z) {
            double length = scale * 1.22;
            double width = scale * 0.085;
            double best = Math.abs(boxSdf(x, y, z, length, width, width));
            best = Math.min(best, Math.abs(boxSdf(z, y, x, length, width, width)));
            double u = (x + z) * 0.70710678118;
            double v = (x - z) * 0.70710678118;
            best = Math.min(best, Math.abs(boxSdf(u, y, v, length, width, width)));
            best = Math.min(best, Math.abs(boxSdf(y, x, z, length * 0.86, width, width)));
            return best;
        }

        /** A colossal ring standing vertically, like a freestanding impossible arch. */
        private double verticalRing(double x, double y, double z) {
            double major = scale * 0.70;
            double tube = scale * 0.095;
            double radial = Math.sqrt(x * x + y * y);
            double ring = Math.sqrt((radial - major) * (radial - major) + z * z) - tube;
            double ripple = Math.sin(Math.atan2(y, x) * 9.0 + phase) * Math.min(20.0, scale * 0.012);
            return Math.abs(ring + ripple);
        }

        /** Five separated, gently warped slabs create a floating-terrace skyline. */
        private double layeredPlatforms(double x, double y, double z) {
            double best = Double.POSITIVE_INFINITY;
            for (int layer = 0; layer < 5; layer++) {
                double t = layer - 2.0;
                double level = t * scale * 0.17 + Math.sin(layer * 1.7 + phase) * scale * 0.025;
                double radius = scale * (0.78 - layer * 0.075)
                        + Math.sin(layer * 2.1 + phase) * scale * 0.025;
                double halfHeight = scale * 0.032;
                double radial = Math.sqrt(x * x + z * z) - radius;
                double verticalDistance = Math.abs(y - level) - halfHeight;
                double ox = Math.max(radial, 0.0);
                double oy = Math.max(verticalDistance, 0.0);
                double outside = Math.sqrt(ox * ox + oy * oy);
                double inside = Math.min(Math.max(radial, verticalDistance), 0.0);
                best = Math.min(best, Math.abs(outside + inside));
            }
            return best;
        }

        /** Four nested hollow cube frames form a large geometric lattice. */
        private double nestedFrames(double x, double y, double z) {
            double best = Double.POSITIVE_INFINITY;
            for (int frame = 0; frame < 4; frame++) {
                double half = scale * (0.28 + frame * 0.205);
                double distance = boxSdf(x, y * 1.08, z, half, half, half);
                best = Math.min(best, Math.abs(distance));
            }
            return best;
        }

        /**
         * A recognizable, explorable castle rather than a square ring or circular platform:
         * crenellated curtain walls, projecting bastions, a front gatehouse and open arch,
         * corner towers with conical roofs, a multi-storey keep with gables and turrets,
         * side wings, a chapel, a continuous courtyard floor and a broad processional way.
         * Local +Z is the entrance side, facing the deterministic approach from spawn.
         */
        private double castleKeep(double x, double y, double z) {
            final double s = scale;
            if (Math.abs(x) > s * 0.74 || Math.abs(z) > s * 0.70
                    || y < -s * 0.30 || y > s * 0.82) {
                return Double.POSITIVE_INFINITY;
            }

            final double halfX = s * 0.64;
            final double halfZ = s * 0.58;
            final double frontZ = halfZ;
            final double backZ = -halfZ;
            final double wallBottom = -s * 0.21;
            final double wallTop = s * 0.035;
            final double wallCenterY = (wallBottom + wallTop) * 0.5;
            final double wallHalfY = (wallTop - wallBottom) * 0.5;
            final double wallDepth = s * 0.020;
            final double gateHalf = s * 0.135;
            final double segmentHalf = (halfX - gateHalf) * 0.5;
            final double segmentCenter = gateHalf + segmentHalf;

            boolean nearCurtain = (Math.abs(Math.abs(x) - halfX) < s * 0.085
                    && Math.abs(z) < halfZ + s * 0.085)
                    || (Math.abs(Math.abs(z) - halfZ) < s * 0.085
                    && Math.abs(x) < halfX + s * 0.085);
            double towerReachSq = s * 0.17 * s * 0.17;
            double ax = x - halfX, bx = x + halfX;
            double az = z - halfZ, bz = z + halfZ;
            boolean nearOuterTower = ax * ax + az * az < towerReachSq || ax * ax + bz * bz < towerReachSq
                    || bx * bx + az * az < towerReachSq || bx * bx + bz * bz < towerReachSq;
            boolean nearGate = Math.abs(x) < s * 0.34 && Math.abs(z - frontZ) < s * 0.19;
            boolean nearKeep = Math.abs(x) < s * 0.40 && Math.abs(z + s * 0.165) < s * 0.34;
            boolean nearWing = Math.abs(Math.abs(x) - s * 0.405) < s * 0.17
                    && Math.abs(z + s * 0.135) < s * 0.25;
            boolean nearChapel = Math.abs(x) < s * 0.19 && Math.abs(z - s * 0.285) < s * 0.21;
            boolean nearCourtyardFloor = Math.abs(x) < s * 0.60 && Math.abs(z) < s * 0.535;
            boolean nearProcessionalPath = Math.abs(x) < s * 0.13
                    && z > -s * 0.48 && z < s * 0.64;
            boolean nearFountain = (x + s * 0.30) * (x + s * 0.30)
                    + (z - s * 0.12) * (z - s * 0.12) < s * 0.13 * s * 0.13;
            if (!(nearCurtain || nearOuterTower || nearGate || nearKeep
                    || nearWing || nearChapel || nearCourtyardFloor || nearProcessionalPath || nearFountain)) {
                return Double.POSITIVE_INFINITY;
            }

            double best = Double.POSITIVE_INFINITY;

            if (nearCurtain) {
                // Curtain walls: the front is split around the gate, so the entrance is open.
                best = Math.min(best, Math.abs(boxSdf(x, y - wallCenterY, z - backZ,
                        halfX, wallHalfY, wallDepth)));
                best = Math.min(best, Math.abs(boxSdf(x - halfX, y - wallCenterY, z,
                        wallDepth, wallHalfY, halfZ)));
                best = Math.min(best, Math.abs(boxSdf(x + halfX, y - wallCenterY, z,
                        wallDepth, wallHalfY, halfZ)));
                best = Math.min(best, Math.abs(boxSdf(x - segmentCenter, y - wallCenterY, z - frontZ,
                        segmentHalf, wallHalfY, wallDepth)));
                best = Math.min(best, Math.abs(boxSdf(x + segmentCenter, y - wallCenterY, z - frontZ,
                        segmentHalf, wallHalfY, wallDepth)));

                // Wall-walks, crenellations and regularly spaced exterior buttresses.
                best = Math.min(best, Math.abs(boxSdf(x, y - wallTop, z - backZ,
                        halfX, s * 0.018, wallDepth * 1.7)));
                best = Math.min(best, Math.abs(boxSdf(x - halfX, y - wallTop, z,
                        wallDepth * 1.7, s * 0.018, halfZ)));
                best = Math.min(best, Math.abs(boxSdf(x + halfX, y - wallTop, z,
                        wallDepth * 1.7, s * 0.018, halfZ)));
                best = Math.min(best, castleMerlonsX(x, y, z, backZ, halfX, wallTop, s * 0.105, s * 0.030));
                best = Math.min(best, castleMerlonsX(x, y, z, frontZ, halfX, wallTop, s * 0.105, s * 0.030));
                best = Math.min(best, castleMerlonsZ(x, y, z, -halfX, halfZ, wallTop, s * 0.105, s * 0.030));
                best = Math.min(best, castleMerlonsZ(x, y, z, halfX, halfZ, wallTop, s * 0.105, s * 0.030));
                best = Math.min(best, castleButtressesX(x, y, z, -halfX, wallBottom, wallTop, halfZ, s * 0.16));
                best = Math.min(best, castleButtressesX(x, y, z, halfX, wallBottom, wallTop, halfZ, s * 0.16));
                best = Math.min(best, castleButtressesZ(x, y, z, backZ, wallBottom, wallTop, halfX, s * 0.16));
            }

            if (nearOuterTower) {
                double towerX = x >= 0.0 ? halfX : -halfX;
                double towerZ = z >= 0.0 ? halfZ : -halfZ;
                best = Math.min(best, castleTower(x, y, z, towerX, wallBottom, towerZ,
                        s * 0.078, s * 0.265, s * 0.155));
            }

            // A broad rear bastion and two projecting side bastions break the simple box outline.
            // x and z are the local coordinates already calculated by distance().
            boolean nearBastion = (Math.abs(x) < s * 0.15 && Math.abs(z + halfZ) < s * 0.18)
                    || (Math.abs(Math.abs(x) - halfX) < s * 0.17 && Math.abs(z + s * 0.02) < s * 0.15);
            if (nearBastion) {
                if (Math.abs(x) < s * 0.15) {
                    best = Math.min(best, castleTower(x, y, z, 0.0, wallBottom, backZ - s * 0.025,
                            s * 0.092, s * 0.285, s * 0.175));
                } else {
                    double sideX = x >= 0.0 ? halfX : -halfX;
                    best = Math.min(best, castleTower(x, y, z, sideX, wallBottom, -s * 0.02,
                            s * 0.070, s * 0.225, s * 0.145));
                }
            }

            if (nearGate) {
                // Gatehouse twin towers, a true arched portal and the fortified gallery above it.
                best = Math.min(best, castleTower(x, y, z, -gateHalf * 1.24, wallBottom, frontZ + s * 0.012,
                        s * 0.060, s * 0.225, s * 0.135));
                best = Math.min(best, castleTower(x, y, z, gateHalf * 1.24, wallBottom, frontZ + s * 0.012,
                        s * 0.060, s * 0.225, s * 0.135));
                best = Math.min(best, castleArchFrame(x, y, z, frontZ + s * 0.028,
                        wallBottom + s * 0.130, gateHalf * 0.88, s * 0.035));
                best = Math.min(best, Math.abs(boxSdf(x, y - s * 0.285, z - (frontZ + s * 0.015),
                        gateHalf * 1.72, s * 0.045, s * 0.095)));
                best = Math.min(best, Math.abs(boxSdf(x, y - s * 0.205, z - (frontZ + s * 0.015),
                        gateHalf * 1.45, s * 0.025, s * 0.080)));
            }

            if (nearKeep) {
                // Main keep: a tall, offset multi-storey building with a pitched roof.
                final double keepZ = -s * 0.165;
                final double keepFrontZ = keepZ + s * 0.215;
                // Leave a real opening in the front shell for the main keep entrance.
                boolean inKeepDoorOpening = Math.abs(z - keepFrontZ) < s * 0.045
                        && Math.abs(x) < s * 0.066 && y > -s * 0.195 && y < -s * 0.035;
                if (!inKeepDoorOpening) {
                    best = Math.min(best, Math.abs(boxSdf(x, y - s * 0.005, z - keepZ,
                            s * 0.265, s * 0.205, s * 0.215)));
                }
                if (!inKeepDoorOpening) {
                    best = Math.min(best, Math.abs(boxSdf(x, y - s * 0.135, z - keepZ,
                            s * 0.292, s * 0.035, s * 0.238)));
                }
                best = Math.min(best, gableRoofSurface(x, y, z, 0.0, s * 0.200, keepZ,
                        s * 0.315, s * 0.245, s * 0.155));
                best = Math.min(best, gableEndSurface(x, y, z, 0.0, s * 0.200, keepZ,
                        s * 0.315, s * 0.245, s * 0.155));
                // A clearly readable arched entrance aligns with the courtyard causeway.
                best = Math.min(best, castleArchFrame(x, y, z, keepFrontZ + s * 0.018,
                        -s * 0.115, s * 0.070, s * 0.035));
                // Two interior storey floors turn the keep shell into a multi-level place to explore.
                best = Math.min(best, Math.abs(boxSdf(x, y - s * 0.075, z - keepZ,
                        s * 0.235, s * 0.012, s * 0.185)));
                if (!(Math.abs(z - keepFrontZ) < s * 0.045 && Math.abs(x) < s * 0.066)) {
                    best = Math.min(best, Math.abs(boxSdf(x, y + s * 0.065, z - keepZ,
                            s * 0.225, s * 0.010, s * 0.180)));
                }
                // Two broad internal ramps link the hall to both upper keep floors.
                double lowerRamp = distanceSegment2D(z, y,
                        s * 0.165, -s * 0.165, -s * 0.145, -s * 0.055);
                double lowerRampSide = Math.max(0.0, Math.abs(x + s * 0.145) - s * 0.042);
                best = Math.min(best, Math.hypot(lowerRamp, lowerRampSide));
                double upperRamp = distanceSegment2D(z, y,
                        -s * 0.145, -s * 0.055, s * 0.165, s * 0.055);
                double upperRampSide = Math.max(0.0, Math.abs(x - s * 0.145) - s * 0.040);
                best = Math.min(best, Math.hypot(upperRamp, upperRampSide));

                // Tall central keep tower and four corner turrets create a castle skyline.
                best = Math.min(best, castleTower(x, y, z, 0.0, s * 0.205, keepZ,
                        s * 0.092, s * 0.205, s * 0.155));
                best = Math.min(best, castleTower(x, y, z, -s * 0.235, s * 0.055, keepZ - s * 0.185,
                        s * 0.040, s * 0.105, s * 0.080));
                best = Math.min(best, castleTower(x, y, z, s * 0.235, s * 0.055, keepZ - s * 0.185,
                        s * 0.040, s * 0.105, s * 0.080));
                best = Math.min(best, castleTower(x, y, z, -s * 0.235, s * 0.055, keepZ + s * 0.185,
                        s * 0.040, s * 0.105, s * 0.080));
                best = Math.min(best, castleTower(x, y, z, s * 0.235, s * 0.055, keepZ + s * 0.185,
                        s * 0.040, s * 0.105, s * 0.080));
            }

            if (nearWing) {
                // Only evaluate the wing on this side of the keep.
                double wingX = x >= 0.0 ? s * 0.405 : -s * 0.405;
                best = Math.min(best, castleWing(x, y, z, wingX, -s * 0.135,
                        s * 0.105, s * 0.125, s * 0.190, s));
            }

            if (nearChapel) {
                // A compact chapel and a narrow spire form a second, smaller skyline feature.
                best = Math.min(best, Math.abs(boxSdf(x, y + s * 0.075, z - s * 0.285,
                        s * 0.105, s * 0.115, s * 0.115)));
                best = Math.min(best, gableRoofSurface(x, y, z, 0.0, s * 0.040, s * 0.285,
                        s * 0.125, s * 0.135, s * 0.095));
                best = Math.min(best, castleTower(x, y, z, 0.0, s * 0.115, s * 0.285,
                        s * 0.035, s * 0.115, s * 0.095));
            }

            if (nearCourtyardFloor) {
                // A castle must be explorable: give the inner bailey a continuous solid floor.
                best = Math.min(best, Math.abs(boxSdf(x, y + s * 0.185, z,
                        s * 0.585, s * 0.018, s * 0.520)));
            }

            if (nearProcessionalPath) {
                // Broad ceremonial walk from the gatehouse through the bailey to the keep.
                best = Math.min(best, Math.abs(boxSdf(x, y + s * 0.185, z - s * 0.075,
                        s * 0.070, s * 0.020, s * 0.505)));
                // Raised side kerbs keep the approach visibly framed without closing it in.
                best = Math.min(best, Math.abs(boxSdf(x - s * 0.082, y + s * 0.155, z - s * 0.075,
                        s * 0.012, s * 0.045, s * 0.495)));
                best = Math.min(best, Math.abs(boxSdf(x + s * 0.082, y + s * 0.155, z - s * 0.075,
                        s * 0.012, s * 0.045, s * 0.495)));
            }

            if (nearFountain) {
                // A dry stone courtyard fountain/obelisk: no water, matching the void world's rules.
                double fx = x + s * 0.30;
                double fz = z - s * 0.12;
                best = Math.min(best, Math.abs(cylinderSdf(fx, y + s * 0.176, fz,
                        s * 0.092, s * 0.018)));
                best = Math.min(best, Math.abs(cylinderSdf(fx, y + s * 0.125, fz,
                        s * 0.052, s * 0.045)));
                best = Math.min(best, Math.abs(cylinderSdf(fx, y + s * 0.070, fz,
                        s * 0.025, s * 0.075)));
                best = Math.min(best, coneRoofSurface(fx, y, fz, -s * 0.005,
                        s * 0.032, s * 0.075));
            }

            return best;
        }

        private double castleTower(double x, double y, double z, double cx, double baseY, double cz,
                                   double radius, double shaftHalfHeight, double roofHeight) {
            double centerY = baseY + shaftHalfHeight;
            double topY = baseY + shaftHalfHeight * 2.0;
            double dx = x - cx;
            double dz = z - cz;
            double best = Math.abs(cylinderSdf(dx, y - centerY, dz, radius, shaftHalfHeight));
            best = Math.min(best, Math.abs(boxSdf(dx, y - (baseY + radius * 0.52), dz,
                    radius * 1.42, radius * 0.52, radius * 1.42)));
            best = Math.min(best, Math.abs(cylinderSdf(dx, y - (topY - radius * 0.12), dz,
                    radius * 1.22, radius * 0.12)));
            best = Math.min(best, coneRoofSurface(dx, y, dz, topY, radius * 1.22, roofHeight));
            return best;
        }

        private double castleWing(double x, double y, double z, double cx, double cz,
                                  double halfX, double halfY, double halfZ, double s) {
            double dx = x - cx;
            double dz = z - cz;
            double baseY = -s * 0.010;
            double best = Math.abs(boxSdf(dx, y - baseY, dz, halfX, halfY, halfZ));
            best = Math.min(best, gableRoofSurface(dx, y, dz, 0.0, baseY + halfY,
                    0.0, halfX * 1.18, halfZ * 1.12, s * 0.105));
            best = Math.min(best, gableEndSurface(dx, y, dz, 0.0, baseY + halfY,
                    0.0, halfX * 1.18, halfZ * 1.12, s * 0.105));
            // Low foundation and a narrow entrance porch.
            best = Math.min(best, Math.abs(boxSdf(dx, y - (baseY - halfY * 0.78), dz,
                    halfX * 1.15, s * 0.024, halfZ * 1.10)));
            return best;
        }

        private double castleMerlonsX(double x, double y, double z, double wallZ,
                                      double halfLength, double wallTop, double spacing, double depth) {
            if (Math.abs(x) > halfLength || Math.abs(z - wallZ) > depth * 2.2) return Double.POSITIVE_INFINITY;
            // Leave the central front gate open; the gatehouse supplies its own parapet.
            if (wallZ > 0.0 && Math.abs(x) < scale * 0.155) return Double.POSITIVE_INFINITY;
            double nearest = x - Math.rint(x / spacing) * spacing;
            return Math.abs(boxSdf(nearest, y - (wallTop + scale * 0.052), z - wallZ,
                    spacing * 0.18, scale * 0.045, depth * 1.15));
        }

        private double castleMerlonsZ(double x, double y, double z, double wallX,
                                      double halfLength, double wallTop, double spacing, double depth) {
            if (Math.abs(z) > halfLength || Math.abs(x - wallX) > depth * 2.2) return Double.POSITIVE_INFINITY;
            double nearest = z - Math.rint(z / spacing) * spacing;
            return Math.abs(boxSdf(x - wallX, y - (wallTop + scale * 0.052), nearest,
                    depth * 1.15, scale * 0.045, spacing * 0.18));
        }

        private double castleButtressesX(double x, double y, double z, double wallX,
                                         double bottom, double top, double halfLength, double spacing) {
            if (Math.abs(z) > halfLength || y < bottom || y > top + scale * 0.045
                    || Math.abs(x - wallX) > scale * 0.075) return Double.POSITIVE_INFINITY;
            double nearest = z - Math.rint(z / spacing) * spacing;
            return Math.abs(boxSdf(x - wallX, y - (bottom + top) * 0.5, nearest,
                    scale * 0.040, (top - bottom) * 0.57, scale * 0.025));
        }

        private double castleButtressesZ(double x, double y, double z, double wallZ,
                                         double bottom, double top, double halfLength, double spacing) {
            if (Math.abs(x) > halfLength || y < bottom || y > top + scale * 0.045
                    || Math.abs(z - wallZ) > scale * 0.075) return Double.POSITIVE_INFINITY;
            double nearest = x - Math.rint(x / spacing) * spacing;
            return Math.abs(boxSdf(nearest, y - (bottom + top) * 0.5, z - wallZ,
                    scale * 0.025, (top - bottom) * 0.57, scale * 0.040));
        }

        private static double coneRoofSurface(double x, double y, double z,
                                              double baseY, double radius, double height) {
            double radial = Math.sqrt(x * x + z * z);
            return distanceSegment2D(radial, y, radius, baseY, 0.0, baseY + height);
        }

        private static double gableRoofSurface(double x, double y, double z,
                                               double centerX, double baseY, double centerZ,
                                               double halfWidth, double halfDepth, double rise) {
            double dx = x - centerX;
            double dz = z - centerZ;
            if (Math.abs(dx) > halfWidth || Math.abs(dz) > halfDepth) {
                return Double.POSITIVE_INFINITY;
            }
            double targetY = baseY + rise * (1.0 - Math.abs(dx) / halfWidth);
            double slope = rise / halfWidth;
            return Math.abs(y - targetY) / Math.sqrt(1.0 + slope * slope);
        }

        private static double gableEndSurface(double x, double y, double z,
                                              double centerX, double baseY, double centerZ,
                                              double halfWidth, double halfDepth, double rise) {
            double dz = Math.abs(Math.abs(z - centerZ) - halfDepth);
            double dx = x - centerX;
            if (Math.abs(dx) > halfWidth || dz > halfDepth * 0.5) {
                return Double.POSITIVE_INFINITY;
            }
            double left = distanceSegment2D(dx, y - baseY, -halfWidth, 0.0, 0.0, rise);
            double right = distanceSegment2D(dx, y - baseY, 0.0, rise, halfWidth, 0.0);
            return Math.sqrt(Math.min(left, right) * Math.min(left, right) + dz * dz);
        }

        private static double castleArchFrame(double x, double y, double z,
                                              double planeZ, double springY,
                                              double radius, double depth) {
            double absX = Math.abs(x);
            double curveDistance;
            if (y >= springY) {
                curveDistance = Math.abs(Math.sqrt(x * x + (y - springY) * (y - springY)) - radius);
            } else {
                curveDistance = Math.abs(absX - radius);
                if (y < springY - radius) {
                    curveDistance = Math.hypot(curveDistance, springY - radius - y);
                }
            }
            double planeDistance = Math.max(0.0, Math.abs(z - planeZ) - depth);
            return Math.hypot(curveDistance, planeDistance);
        }

        private static double distanceSegment2D(double px, double py,
                                                double ax, double ay, double bx, double by) {
            double vx = bx - ax;
            double vy = by - ay;
            double denominator = vx * vx + vy * vy;
            double t = denominator <= 1.0E-12 ? 0.0
                    : ((px - ax) * vx + (py - ay) * vy) / denominator;
            t = Math.max(0.0, Math.min(1.0, t));
            return Math.hypot(px - (ax + t * vx), py - (ay + t * vy));
        }

        /** An angular fortress made from intersecting gates, cross-beams and towers. */
        private double fortress(double x, double y, double z) {
            double best = crossedBeams(x, y * 1.6, z);
            best = Math.min(best, nestedFrames(x, y * 1.4 - scale * 0.05, z));
            double radius = scale * 0.095;
            for (int i = 0; i < 6; i++) {
                double angle = i * Math.PI / 3.0;
                double px = Math.cos(angle) * scale * 0.83;
                double pz = Math.sin(angle) * scale * 0.83;
                best = Math.min(best, Math.abs(cylinderSdf(x - px, y, z - pz,
                        radius, scale * 0.60)));
            }
            return best;
        }

        /** A tiered palace with broad terraces and a central monumental hall. */
        private double palace(double x, double y, double z) {
            double best = layeredPlatforms(x, y, z);
            best = Math.min(best, Math.abs(boxSdf(x, y - scale * 0.02, z,
                    scale * 0.34, scale * 0.30, scale * 0.34)));
            best = Math.min(best, Math.abs(boxSdf(x, y - scale * 0.27, z,
                    scale * 0.20, scale * 0.48, scale * 0.20)));
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    best = Math.min(best, Math.abs(cylinderSdf(x - sx * scale * 0.62,
                            y - scale * 0.08, z - sz * scale * 0.62,
                            scale * 0.085, scale * 0.36)));
                }
            }
            return best;
        }

        /** A deliberately non-Euclidean citadel: nested frames crossed by a vertical ring. */
        private double impossibleCitadel(double x, double y, double z) {
            double best = nestedFrames(x, y * 1.35, z);
            best = Math.min(best, Math.abs(verticalRing(x, y * 1.25, z)));
            best = Math.min(best, crossedBeams(x * 0.86, y * 1.7, z * 0.86));
            best = Math.min(best, Math.abs(boxSdf(x, y, z,
                    scale * 0.16, scale * 0.56, scale * 0.16)));
            return best;
        }

        /** A broad stepped ziggurat with a square footprint and tapering terraces. */
        private double ziggurat(double x, double y, double z) {
            double halfHeight = scale * 0.43;
            double normalized = Math.max(0.0, Math.min(1.0, (y + halfHeight) / (2.0 * halfHeight)));
            double level = Math.floor(normalized * 7.0);
            level = Math.min(6.0, level);
            double half = scale * (0.66 - level * 0.078);
            double stepY = -halfHeight + level * (halfHeight * 2.0 / 6.0);
            return Math.abs(boxSdf(x, y - stepY, z, half, Math.max(3.0, scale * 0.018), half));
        }

        /** Repeating colonnade: a regular field of pillars supporting square lintels. */
        private double colonnade(double x, double y, double z) {
            double spacing = scale * 0.30;
            double px = x - Math.rint(x / spacing) * spacing;
            double pz = z - Math.rint(z / spacing) * spacing;
            double pillars = Math.abs(cylinderSdf(px, y, pz, scale * 0.035, scale * 0.43));
            double lintel = Math.abs(boxSdf(x, y - scale * 0.43, z,
                    scale * 0.67, scale * 0.026, scale * 0.67));
            return Math.min(pillars, lintel);
        }

        /** Orthogonal maze walls with deterministic alternating door gaps. */
        private double labyrinth(double x, double y, double z) {
            double spacing = scale * 0.28;
            double cellX = Math.floor(x / spacing);
            double cellZ = Math.floor(z / spacing);
            double localX = x - cellX * spacing;
            double localZ = z - cellZ * spacing;
            double wallX = Math.abs(localX - spacing * 0.5);
            double wallZ = Math.abs(localZ - spacing * 0.5);
            if (Math.floorMod((int)cellZ + (int)Math.floor(phase), 2) == 0
                    && localX > spacing * 0.34 && localX < spacing * 0.66) wallX = scale;
            if (Math.floorMod((int)cellX + (int)Math.floor(phase * 2.0), 2) != 0
                    && localZ > spacing * 0.34 && localZ < spacing * 0.66) wallZ = scale;
            double wall = Math.min(wallX, wallZ) - scale * 0.018;
            double vertical = Math.max(0.0, Math.abs(y) - scale * 0.36);
            return Math.sqrt(Math.max(0.0, wall) * Math.max(0.0, wall) + vertical * vertical);
        }

        /** Six tall blade-like walls radiate from a compact central hub (trig-free sampler). */
        private double radialFan(double x, double y, double z) {
            double bladeA = Math.abs(boxSdf(x, y, z,
                    scale * 0.66, scale * 0.42, scale * 0.026));
            double u = x * 0.5 + z * 0.86602540378;
            double v = -x * 0.86602540378 + z * 0.5;
            double bladeB = Math.abs(boxSdf(u, y, v,
                    scale * 0.66, scale * 0.42, scale * 0.026));
            double u2 = -x * 0.5 + z * 0.86602540378;
            double v2 = -x * 0.86602540378 - z * 0.5;
            double bladeC = Math.abs(boxSdf(u2, y, v2,
                    scale * 0.66, scale * 0.42, scale * 0.026));
            double hub = Math.abs(cylinderSdf(x, y, z, scale * 0.12, scale * 0.20));
            return Math.min(hub, Math.min(bladeA, Math.min(bladeB, bladeC)));
        }

        /** Three offset bridge decks connect a compact grid of support pylons. */
        private double bridgeLattice(double x, double y, double z) {
            double level = Math.rint(y / (scale * 0.27)) * (scale * 0.27);
            double deckX = Math.abs(boxSdf(x, y - level, z,
                    scale * 0.68, scale * 0.026, scale * 0.085));
            double deckZ = Math.abs(boxSdf(x, y - level, z,
                    scale * 0.085, scale * 0.026, scale * 0.68));
            double spacing = scale * 0.52;
            double px = x - Math.rint(x / spacing) * spacing;
            double pz = z - Math.rint(z / spacing) * spacing;
            double pylon = Math.abs(cylinderSdf(px, y, pz, scale * 0.035, scale * 0.48));
            return Math.min(pylon, Math.min(deckX, deckZ));
        }

        /** A hanging tapered spire, wide at its attachment and pointed downward. */
        private double hangingSpire(double x, double y, double z) {
            double half = scale * 0.70;
            double t = Math.max(0.0, Math.min(1.0, (half - y) / (2.0 * half)));
            double radius = scale * (0.035 + 0.36 * (1.0 - t));
            double radial = Math.abs(Math.sqrt(x * x + z * z) - radius);
            double cap = Math.max(0.0, Math.abs(y) - half);
            return Math.sqrt(radial * radial + cap * cap);
        }

        /** Four separated ellipsoid slabs create a floating-island cluster. */
        private double floatingIslands(double x, double y, double z) {
            double best = ellipsoidSurface(x + scale * 0.34, y - scale * 0.12, z,
                    scale * 0.34, scale * 0.13, scale * 0.28);
            best = Math.min(best, ellipsoidSurface(x - scale * 0.32, y + scale * 0.08, z - scale * 0.22,
                    scale * 0.27, scale * 0.12, scale * 0.23));
            best = Math.min(best, ellipsoidSurface(x + scale * 0.08, y + scale * 0.27, z + scale * 0.34,
                    scale * 0.24, scale * 0.11, scale * 0.20));
            best = Math.min(best, ellipsoidSurface(x - scale * 0.18, y - scale * 0.29, z + scale * 0.30,
                    scale * 0.22, scale * 0.10, scale * 0.19));
            return best;
        }

        /** A central trunk and three angled branches form an asymmetric branching tower. */
        private double branchingStructure(double x, double y, double z) {
            double trunk = Math.abs(cylinderSdf(x, y, z, scale * 0.055, scale * 0.62));
            double branchA = Math.abs(boxSdf(x - y * 0.42, y - scale * 0.10, z,
                    scale * 0.38, scale * 0.035, scale * 0.035));
            double branchB = Math.abs(boxSdf(x + y * 0.30, y + scale * 0.12, z - y * 0.22,
                    scale * 0.035, scale * 0.34, scale * 0.035));
            double branchC = Math.abs(boxSdf(x, y - scale * 0.34, z + y * 0.34,
                    scale * 0.035, scale * 0.035, scale * 0.32));
            return Math.min(trunk, Math.min(branchA, Math.min(branchB, branchC)));
        }

        /** Eight-direction radial beam lattice using fixed transforms rather than per-block trigonometry. */
        private double radialSpokes(double x, double y, double z) {
            double axisA = Math.abs(boxSdf(x, y, z,
                    scale * 0.66, scale * 0.045, scale * 0.045));
            double axisB = Math.abs(boxSdf(z, y, x,
                    scale * 0.66, scale * 0.045, scale * 0.045));
            double u = (x + z) * 0.70710678118;
            double v = (x - z) * 0.70710678118;
            double axisC = Math.abs(boxSdf(u, y, v,
                    scale * 0.66, scale * 0.045, scale * 0.045));
            double u2 = (z - x) * 0.70710678118;
            double v2 = (x + z) * 0.70710678118;
            double axisD = Math.abs(boxSdf(u2, y, v2,
                    scale * 0.66, scale * 0.045, scale * 0.045));
            double hub = Math.abs(boxSdf(x, y, z, scale * 0.12, scale * 0.12, scale * 0.12));
            return Math.min(hub, Math.min(Math.min(axisA, axisB), Math.min(axisC, axisD)));
        }

        /** Three perpendicular architectural slabs interlock through one central joint. */
        private double interlockedSlabs(double x, double y, double z) {
            double horizontal = Math.abs(boxSdf(x, y, z,
                    scale * 0.66, scale * 0.035, scale * 0.48));
            double verticalX = Math.abs(boxSdf(x, y, z,
                    scale * 0.035, scale * 0.64, scale * 0.48));
            double verticalZ = Math.abs(boxSdf(x, y, z,
                    scale * 0.48, scale * 0.64, scale * 0.035));
            return Math.min(horizontal, Math.min(verticalX, verticalZ));
        }

        private static double ellipsoidSurface(double x, double y, double z,
                                               double rx, double ry, double rz) {
            double nx = x / rx;
            double ny = y / ry;
            double nz = z / rz;
            double normalized = Math.sqrt(nx * nx + ny * ny + nz * nz);
            return Math.abs(normalized - 1.0) * Math.min(rx, Math.min(ry, rz));
        }

        /** Signed distance to a capped vertical cylinder. */
        private static double cylinderSdf(double x, double y, double z,
                                          double radius, double halfHeight) {
            double dx = Math.sqrt(x * x + z * z) - radius;
            double dy = Math.abs(y) - halfHeight;
            double ox = Math.max(dx, 0.0);
            double oy = Math.max(dy, 0.0);
            return Math.sqrt(ox * ox + oy * oy) + Math.min(Math.max(dx, dy), 0.0);
        }

        private static double boxSdf(double x, double y, double z,
                                     double halfX, double halfY, double halfZ) {
            double qx = Math.abs(x) - halfX;
            double qy = Math.abs(y) - halfY;
            double qz = Math.abs(z) - halfZ;
            double ox = Math.max(qx, 0.0);
            double oy = Math.max(qy, 0.0);
            double oz = Math.max(qz, 0.0);
            double outside = Math.sqrt(ox * ox + oy * oy + oz * oz);
            double inside = Math.min(Math.max(qx, Math.max(qy, qz)), 0.0);
            return outside + inside;
        }

        BlockState blockAt(int x, int y, int z, double distance) {
            // Subtle deterministic masonry courses follow the structure's own axes.
            double dx = x + 0.5 - cx;
            double dz = z + 0.5 - cz;
            double localX = dx * cos - dz * sin;
            double localZ = dx * sin + dz * cos;
            int localY = y - (int)Math.floor(cy);
            if (kind == 10) {
                // Narrow dark window slots and masonry bands make the keep/wings read as buildings.
                double s = scale;
                boolean onOuterFacade = Math.abs(Math.abs(localX) - s * 0.64) < thickness * 1.8
                        || Math.abs(Math.abs(localZ) - s * 0.58) < thickness * 1.8;
                boolean onKeepFacade = Math.abs(Math.abs(localX) - s * 0.265) < thickness * 1.8
                        || Math.abs(Math.abs(localZ + s * 0.165) - s * 0.215) < thickness * 1.8;
                int windowColumn = Math.floorMod(Math.floorDiv((int)Math.floor(localX), 42), 4);
                int windowLevel = Math.floorMod(Math.floorDiv(localY + (int)(s * 0.22), 48), 4);
                int windowBand = Math.floorMod(localY + (int)(s * 0.22), 48);
                if ((onOuterFacade || onKeepFacade) && windowColumn == 1
                        && windowLevel == 1 && windowBand >= 15 && windowBand <= 34
                        && distance < thickness * 0.82) {
                    return Blocks.TINTED_GLASS.defaultBlockState();
                }
                int castleCourse = Math.floorMod(Math.floorDiv(localY, 10), 6);
                if (distance < thickness * 0.62 && castleCourse == 0) {
                    return style.accentBlock.defaultBlockState();
                }
                if (distance < thickness * 0.38 && Math.floorMod(x * 13 + z * 7 + y * 3 + (int)seed, 97) == 0) {
                    return style.rareBlock.defaultBlockState();
                }
            }
            int course = Math.floorMod(Math.floorDiv(localY, 12), 6);
            int facadeCell = Math.floorMod(Math.floorDiv((int)Math.floor(localX), 18)
                    + Math.floorDiv((int)Math.floor(localZ), 18), 7);
            if (distance < thickness * 0.52 && (course == 0 || facadeCell == 0)) {
                return style.accentBlock.defaultBlockState();
            }
            int detail = Math.floorMod(x * 31 + y * 17 + z * 13 + (int)seed, 509);
            if (distance < thickness * 0.38 && detail == 0) {
                return style.rareBlock.defaultBlockState();
            }
            if (distance < thickness * 0.34 && detail == 1) {
                return Blocks.SEA_LANTERN.defaultBlockState();
            }
            return style.primaryBlock.defaultBlockState();
        }

        private static double distanceSegment(double px, double pz,
                                              double ax, double az, double bx, double bz) {
            double vx = bx - ax;
            double vz = bz - az;
            double t = ((px - ax) * vx + (pz - az) * vz) / (vx * vx + vz * vz);
            t = Math.max(0.0, Math.min(1.0, t));
            double dx = px - (ax + t * vx);
            double dz = pz - (az + t * vz);
            return Math.sqrt(dx * dx + dz * dz);
        }
    }
}
