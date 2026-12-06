package com.beyondthevoid.worldgen;

/**
 * High-level layout of a reality. This is intentionally independent from RealityStyles:
 * a world can have any palette/shape family and separately be a rare landmark world.
 */
public final class RealityComposition {
    public static final int DISTRIBUTED = 0;
    public static final int DISTANT_LANDMARK = 1;

    public static final int CASTLE = 0;
    public static final int FORTRESS = 1;
    public static final int PALACE = 2;
    public static final int IMPOSSIBLE_CITADEL = 3;

    private RealityComposition() {}

    /** Roughly one in eight newly-created realities receives a distant landmark layout. */
    public static int chooseForSeed(long seed) {
        long mixed = RealityStyles.mix(seed ^ 0xA0761D6478BD642FL);
        return Long.remainderUnsigned(mixed, 8L) == 0L ? DISTANT_LANDMARK : DISTRIBUTED;
    }

    public static int chooseLandmarkType(long seed) {
        long mixed = RealityStyles.mix(seed ^ 0xE7037ED1A0B428DBL);
        return (int) Long.remainderUnsigned(mixed, 4L);
    }

    public static String name(int compositionId) {
        return compositionId == DISTANT_LANDMARK ? "Мир с дальней достопримечательностью" : "Распределённая реальность";
    }

    public static String landmarkName(int landmarkType) {
        switch (Math.floorMod(landmarkType, 4)) {
            case CASTLE: return "Заброшенный замок";
            case FORTRESS: return "Крепость-лабиринт";
            case PALACE: return "Колоссальный дворец";
            default: return "Невозможная цитадель";
        }
    }
}
