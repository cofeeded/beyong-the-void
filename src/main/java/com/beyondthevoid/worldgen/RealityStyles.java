package com.beyondthevoid.worldgen;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Random;

/**
 * A saved visual/architectural profile for one generated reality.
 * Every profile owns one coherent palette and a weighted family of shapes.
 * Profiles are selected once from the world's seed and then persisted in SavedData.
 */
public final class RealityStyles {
    private static final Style[] STYLES = new Style[] {
        // First geometry kind is the dominant architectural identity; the remaining
        // kinds are supporting forms from the same visual language.
        style("Фиолетовые тоннели", Blocks.PURPUR_BLOCK, Blocks.PURPLE_CONCRETE, Blocks.AMETHYST_BLOCK,
                0.20f, 1, 3, 520, 1900, 0.10f, 350, 620, 220, 360, 1, 4, 5),
        style("Переплетённые монолиты", Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.OBSIDIAN,
                0.12f, 2, 4, 650, 2200, 0.14f, 450, 800, 230, 380, 6, 15, 21),
        style("Световая решётка", Blocks.PRISMARINE_BRICKS, Blocks.CYAN_CONCRETE, Blocks.SEA_LANTERN,
                0.25f, 1, 3, 480, 1800, 0.10f, 350, 650, 200, 340, 9, 22, 18),
        style("Белая мгла", Blocks.QUARTZ_BRICKS, Blocks.WHITE_CONCRETE, Blocks.CALCITE,
                0.27f, 1, 3, 520, 1750, 0.08f, 300, 650, 210, 350, 14, 8, 23),
        style("Парящие земли", Blocks.MOSSY_STONE_BRICKS, Blocks.MOSS_BLOCK, Blocks.MOSSY_COBBLESTONE,
                0.18f, 2, 4, 520, 1900, 0.12f, 350, 700, 210, 350, 20, 19, 18),
        style("Обсидиановый собор", Blocks.OBSIDIAN, Blocks.POLISHED_BLACKSTONE, Blocks.CRYING_OBSIDIAN,
                0.30f, 1, 3, 700, 2100, 0.10f, 400, 700, 260, 390, 15, 17, 6),
        style("Багровый разлом", Blocks.RED_NETHER_BRICKS, Blocks.RED_CONCRETE, Blocks.MAGMA_BLOCK,
                0.22f, 1, 3, 500, 1800, 0.12f, 360, 700, 220, 350, 17, 22, 18),
        style("Янтарная пустота", Blocks.CUT_COPPER, Blocks.ORANGE_CONCRETE, Blocks.HONEYCOMB_BLOCK,
                0.24f, 1, 3, 450, 1700, 0.10f, 350, 650, 200, 330, 19, 20, 21),
        style("Ледяной архив", Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.SNOW_BLOCK,
                0.26f, 1, 3, 520, 1900, 0.10f, 350, 680, 220, 360, 18, 15, 6),
        style("Заросшие руины", Blocks.MOSSY_COBBLESTONE, Blocks.GREEN_CONCRETE, Blocks.MOSS_BLOCK,
                0.16f, 2, 4, 440, 1650, 0.08f, 320, 620, 190, 330, 21, 15, 6),
        style("Песчаный лабиринт", Blocks.CUT_SANDSTONE, Blocks.YELLOW_TERRACOTTA, Blocks.SMOOTH_SANDSTONE,
                0.28f, 1, 3, 500, 1850, 0.10f, 350, 650, 210, 340, 16, 23, 14),
        style("Серебряная геометрия", Blocks.POLISHED_ANDESITE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.IRON_BLOCK,
                0.29f, 1, 3, 560, 2000, 0.12f, 400, 700, 230, 370, 2, 14, 22),
        style("Пепельная кузница", Blocks.POLISHED_BASALT, Blocks.GRAY_CONCRETE, Blocks.MAGMA_BLOCK,
                0.18f, 2, 4, 560, 2050, 0.14f, 400, 760, 240, 380, 3, 18, 15),
        style("Розовый кварц", Blocks.QUARTZ_BRICKS, Blocks.PINK_CONCRETE, Blocks.AMETHYST_BLOCK,
                0.31f, 1, 2, 470, 1600, 0.08f, 300, 600, 190, 320, 0, 9, 23),
        style("Кобальтовый простор", Blocks.DARK_PRISMARINE, Blocks.BLUE_CONCRETE, Blocks.PRISMARINE_BRICKS,
                0.20f, 1, 3, 540, 1950, 0.12f, 400, 700, 220, 360, 4, 20, 22),
        style("Нефритовые шпили", Blocks.PRISMARINE_BRICKS, Blocks.LIME_CONCRETE, Blocks.EMERALD_BLOCK,
                0.25f, 1, 3, 520, 1850, 0.10f, 350, 680, 220, 370, 22, 18, 15),
        style("Мраморная архитектура", Blocks.CALCITE, Blocks.SMOOTH_QUARTZ, Blocks.QUARTZ_PILLAR,
                0.28f, 1, 3, 580, 2000, 0.10f, 350, 700, 240, 390, 10, 15, 14),
        style("Медный механизм", Blocks.COPPER_BLOCK, Blocks.EXPOSED_CUT_COPPER, Blocks.EXPOSED_COPPER,
                0.17f, 2, 4, 600, 2150, 0.15f, 450, 820, 250, 400, 11, 6, 18),
        style("Ониксовая сеть", Blocks.BLACK_CONCRETE, Blocks.DEEPSLATE_TILES, Blocks.OBSIDIAN,
                0.32f, 1, 2, 700, 2250, 0.12f, 450, 850, 260, 400, 12, 8, 15),
        style("Опаловые сферы", Blocks.AMETHYST_BLOCK, Blocks.LIGHT_BLUE_CONCRETE, Blocks.CALCITE,
                0.23f, 1, 3, 480, 1800, 0.12f, 350, 680, 210, 360, 13, 9, 7),
        style("Солнечные террасы", Blocks.SMOOTH_SANDSTONE, Blocks.GOLD_BLOCK, Blocks.CUT_SANDSTONE,
                0.21f, 2, 4, 520, 1850, 0.10f, 350, 680, 200, 340, 8, 14, 20),
        style("Чёрное стекло", Blocks.OBSIDIAN, Blocks.BLACK_CONCRETE, Blocks.TINTED_GLASS,
                0.30f, 1, 3, 600, 2100, 0.12f, 400, 760, 240, 380, 7, 1, 18),
        style("Мшистый храм", Blocks.MOSSY_STONE_BRICKS, Blocks.MOSS_BLOCK, Blocks.MOSSY_COBBLESTONE,
                0.24f, 1, 3, 500, 1750, 0.09f, 330, 650, 210, 350, 5, 20, 19),
        style("Стальная геометрия", Blocks.IRON_BLOCK, Blocks.GRAY_CONCRETE, Blocks.POLISHED_ANDESITE,
                0.26f, 1, 3, 620, 2200, 0.13f, 430, 800, 240, 390, 23, 14, 15),
        style("Лестничный лабиринт", Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS,
                0.18f, 2, 4, 420, 1450, 0.08f, 260, 440, 190, 310, 14, 15, 8),
        style("Тёмная геометрия", Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_BASALT, Blocks.OBSIDIAN,
                0.20f, 1, 3, 480, 1600, 0.09f, 280, 500, 210, 330, 15, 22, 17),
        style("Кристальный свод", Blocks.AMETHYST_BLOCK, Blocks.PURPLE_GLAZED_TERRACOTTA, Blocks.CALCITE,
                0.24f, 1, 3, 380, 1350, 0.08f, 240, 420, 180, 300, 16, 21, 23),
        style("Медная решётка", Blocks.COPPER_BLOCK, Blocks.CUT_COPPER, Blocks.EXPOSED_COPPER,
                0.19f, 2, 4, 450, 1550, 0.10f, 260, 460, 200, 320, 17, 18, 6),
        style("Песчаные шпили", Blocks.SMOOTH_SANDSTONE, Blocks.CUT_SANDSTONE, Blocks.CHISELED_SANDSTONE,
                0.25f, 1, 3, 400, 1400, 0.07f, 220, 400, 190, 300, 19, 20, 15),
        style("Ледяные ярусы", Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.SNOW_BLOCK,
                0.23f, 1, 3, 420, 1500, 0.08f, 240, 430, 200, 320, 18, 22, 6),
        style("Чёрное стекло лабиринта", Blocks.BLACKSTONE, Blocks.OBSIDIAN, Blocks.TINTED_GLASS,
                0.28f, 1, 3, 500, 1650, 0.09f, 280, 500, 210, 340, 20, 19, 8),
        style("Изумрудные башни", Blocks.PRISMARINE, Blocks.PRISMARINE_BRICKS, Blocks.SEA_LANTERN,
                0.21f, 1, 3, 430, 1500, 0.09f, 260, 450, 200, 330, 22, 6, 21)
    };

    /**
     * Fog tint for each style, in the same order as STYLES. Values are linear RGB
     * fractions. The palette is intentionally independent from the block geometry.
     */
    private static final FogProfile[] FOG_PROFILES = new FogProfile[] {
        new FogProfile(0.28f, 0.10f, 0.50f, 0.72f), // violet tunnels
        new FogProfile(0.20f, 0.22f, 0.27f, 0.58f), // interwoven monoliths
        new FogProfile(0.16f, 0.48f, 0.58f, 0.64f), // luminous grid
        new FogProfile(0.72f, 0.76f, 0.80f, 0.56f), // white mist
        new FogProfile(0.35f, 0.46f, 0.38f, 0.78f), // floating lands
        new FogProfile(0.18f, 0.13f, 0.24f, 0.70f), // obsidian cathedral
        new FogProfile(0.46f, 0.12f, 0.17f, 0.65f), // crimson rift
        new FogProfile(0.55f, 0.34f, 0.13f, 0.60f), // amber void
        new FogProfile(0.28f, 0.48f, 0.68f, 0.62f), // icy archive
        new FogProfile(0.20f, 0.40f, 0.25f, 0.74f), // overgrown ruins
        new FogProfile(0.59f, 0.49f, 0.31f, 0.62f), // sand labyrinth
        new FogProfile(0.48f, 0.52f, 0.57f, 0.52f), // silver geometry
        new FogProfile(0.32f, 0.32f, 0.34f, 0.67f), // ash forge
        new FogProfile(0.56f, 0.31f, 0.49f, 0.58f), // rose quartz
        new FogProfile(0.14f, 0.28f, 0.52f, 0.67f), // cobalt expanse
        new FogProfile(0.19f, 0.48f, 0.34f, 0.61f), // jade spires
        new FogProfile(0.72f, 0.73f, 0.74f, 0.55f), // marble arches
        new FogProfile(0.50f, 0.32f, 0.20f, 0.72f), // copper mechanism
        new FogProfile(0.11f, 0.10f, 0.14f, 0.78f), // onyx web
        new FogProfile(0.42f, 0.58f, 0.68f, 0.60f), // opal spheres
        new FogProfile(0.66f, 0.49f, 0.20f, 0.56f), // solar terraces
        new FogProfile(0.18f, 0.17f, 0.23f, 0.72f), // black glass
        new FogProfile(0.27f, 0.40f, 0.25f, 0.66f), // moss temple
        new FogProfile(0.32f, 0.39f, 0.46f, 0.56f), // steel geometry
        new FogProfile(0.36f, 0.40f, 0.34f, 0.66f), // stair maze
        new FogProfile(0.17f, 0.18f, 0.22f, 0.72f), // dark geometry
        new FogProfile(0.48f, 0.28f, 0.62f, 0.60f), // crystal vault
        new FogProfile(0.55f, 0.38f, 0.22f, 0.64f), // copper lattice
        new FogProfile(0.68f, 0.56f, 0.34f, 0.58f), // sandstone spires
        new FogProfile(0.34f, 0.52f, 0.72f, 0.68f), // frozen tiers
        new FogProfile(0.13f, 0.14f, 0.17f, 0.76f), // black glass maze
        new FogProfile(0.18f, 0.42f, 0.39f, 0.63f)  // emerald towers
    };

    public static FogProfile fogProfile(int styleId) {
        return FOG_PROFILES[Math.floorMod(styleId, FOG_PROFILES.length)];
    }

    public static final class FogProfile {
        public final float red;
        public final float green;
        public final float blue;
        /** How strongly the lower-abyss effect increases while looking downward. */
        public final float downwardStrength;

        private FogProfile(float red, float green, float blue, float downwardStrength) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.downwardStrength = downwardStrength;
        }
    }

    private RealityStyles() {}

    private static Style style(String name, Block primary, Block accent, Block rare,
                               float skipChance, int minShapes, int maxShapes,
                               double minScale, double maxScale,
                               float colossalChance, double colossalMin, double colossalMax,
                               double minVerticalHalf, double maxVerticalHalf,
                               int... geometryKinds) {
        return new Style(name, primary, accent, rare, skipChance, minShapes, maxShapes,
                minScale * 0.58, maxScale * 0.58, colossalChance * 0.55f,
                colossalMin * 0.45, colossalMax * 0.45,
                minVerticalHalf * 0.90, maxVerticalHalf * 0.90, geometryKinds);
    }

    public static int size() {
        return STYLES.length;
    }

    public static int chooseForSeed(long seed) {
        long mixed = mix(seed ^ 0xD6E8FEB86659FD93L);
        return (int) Long.remainderUnsigned(mixed, STYLES.length);
    }

    public static Style get(int id) {
        return STYLES[Math.floorMod(id, STYLES.length)];
    }

    public static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    public static final class Style {
        public final String name;
        public final Block primaryBlock;
        public final Block accentBlock;
        public final Block rareBlock;
        public final float skippedCellChance;
        public final int minShapesPerCell;
        public final int maxShapesPerCell;
        public final double minScale;
        public final double maxScale;
        public final float colossalChance;
        public final double colossalBonusMin;
        public final double colossalBonusMax;
        public final double minVerticalHalfHeight;
        public final double maxVerticalHalfHeight;
        private final int[] geometryKinds;

        private Style(String name, Block primaryBlock, Block accentBlock, Block rareBlock,
                      float skippedCellChance, int minShapesPerCell, int maxShapesPerCell,
                      double minScale, double maxScale, float colossalChance,
                      double colossalBonusMin, double colossalBonusMax,
                      double minVerticalHalfHeight, double maxVerticalHalfHeight,
                      int[] geometryKinds) {
            this.name = name;
            this.primaryBlock = primaryBlock;
            this.accentBlock = accentBlock;
            this.rareBlock = rareBlock;
            this.skippedCellChance = skippedCellChance;
            this.minShapesPerCell = minShapesPerCell;
            this.maxShapesPerCell = maxShapesPerCell;
            this.minScale = minScale;
            this.maxScale = maxScale;
            this.colossalChance = colossalChance;
            this.colossalBonusMin = colossalBonusMin;
            this.colossalBonusMax = colossalBonusMax;
            this.minVerticalHalfHeight = minVerticalHalfHeight;
            this.maxVerticalHalfHeight = maxVerticalHalfHeight;
            this.geometryKinds = geometryKinds.clone();
        }

        public int chooseGeometryKind(Random random) {
            if (geometryKinds.length == 1 || random.nextFloat() < 0.88f) {
                return geometryKinds[0];
            }
            return geometryKinds[1 + random.nextInt(geometryKinds.length - 1)];
        }

        public String describe() {
            return name;
        }
    }
}
