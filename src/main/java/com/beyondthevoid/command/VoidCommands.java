package com.beyondthevoid.command;

import com.beyondthevoid.dimension.VoidWorldData;
import com.beyondthevoid.dimension.VoidDimensions;
import com.beyondthevoid.world.VoidWorld;
import com.beyondthevoid.worldgen.RealityStyles;
import com.beyondthevoid.worldgen.RealityComposition;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;


public final class VoidCommands {
    private VoidCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("void")
            .then(Commands.literal("help").executes(ctx -> {
                ctx.getSource().sendSuccess(() -> Component.literal(
                    "/void create [name] | /void create landmark [name] | /void create castle [name] | /void tp <id> | /void list | /void info <id> | /void rename <id> <name> | /void return"), false);
                return 1;
            }))
            .then(Commands.literal("create")
                .executes(ctx -> create(ctx.getSource(), "World"))
                .then(Commands.literal("landmark")
                    .executes(ctx -> createLandmark(ctx.getSource(), "Landmark"))
                    .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> createLandmark(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                .then(Commands.literal("castle")
                    .executes(ctx -> createCastle(ctx.getSource(), "Castle"))
                    .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> createCastle(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                .then(Commands.argument("name", StringArgumentType.greedyString())
                    .executes(ctx -> create(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
            .then(Commands.literal("tp")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> teleport(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id")))))
            .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Commands.literal("info")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> info(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id")))))
            .then(Commands.literal("rename")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> rename(ctx.getSource(),
                            IntegerArgumentType.getInteger(ctx, "id"),
                            StringArgumentType.getString(ctx, "name"))))))
            .then(Commands.literal("return").executes(ctx -> leave(ctx.getSource())))
        );
    }

    private static VoidWorldData data(CommandSourceStack source) {
        return VoidWorldData.get(source.getServer().overworld());
    }

    private static int create(CommandSourceStack source, String name) {
        VoidWorldData.Entry entry = data(source).create(name, new java.security.SecureRandom().nextLong());
        String styleName = RealityStyles.get(entry.styleId).name;
        String compositionName = RealityComposition.name(entry.compositionId);
        String landmarkName = entry.compositionId == RealityComposition.DISTANT_LANDMARK
                ? " — " + RealityComposition.landmarkName(entry.landmarkTypeId) : "";
        source.sendSuccess(() -> Component.literal("Создан мир '" + entry.name + "' с ID " + entry.id
                + ". Стиль: " + styleName + ". Композиция: " + compositionName + landmarkName
                + ". Войти: /void tp " + entry.id), false);
        return 1;
    }

    private static int createLandmark(CommandSourceStack source, String name) {
        VoidWorldData.Entry entry = data(source).createLandmark(name, new java.security.SecureRandom().nextLong());
        String styleName = RealityStyles.get(entry.styleId).name;
        String landmarkName = RealityComposition.landmarkName(entry.landmarkTypeId);
        source.sendSuccess(() -> Component.literal("Создан landmark-мир '" + entry.name + "' с ID "
                + entry.id + ". Архитектура: " + landmarkName + ". Стиль: " + styleName
                + ". Войти: /void tp " + entry.id), false);
        return 1;
    }

    private static int createCastle(CommandSourceStack source, String name) {
        VoidWorldData.Entry entry = data(source).createLandmark(name,
                new java.security.SecureRandom().nextLong(), RealityComposition.CASTLE);
        String styleName = RealityStyles.get(entry.styleId).name;
        source.sendSuccess(() -> Component.literal("Создан тестовый мир с замком '" + entry.name
                + "' (ID " + entry.id + "). Стиль: " + styleName
                + ". Войти: /void tp " + entry.id), false);
        return 1;
    }

    private static int teleport(CommandSourceStack source, int id) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("Эту команду может выполнить только игрок."));
            return 0;
        }
        VoidWorldData store = data(source);
        VoidWorldData.Entry entry = store.getWorld(id);
        if (entry == null) {
            source.sendFailure(Component.literal("Мир с ID " + id + " не найден. Используй /void list."));
            return 0;
        }
        final ServerLevel target;
        try {
            // Each ID gets a separate ChunkGenerator instance using its persisted seed.
            target = VoidDimensions.getOrCreate(source.getServer(), id);
        } catch (Exception exception) {
            source.sendFailure(Component.literal("Не удалось создать отдельное измерение для мира " + id
                    + ". Подробности смотри в latest.log."));
            exception.printStackTrace();
            return 0;
        }

        BlockPos center = new BlockPos(0, 90, 0);
        // Load the arrival chunk before placing the bounded starter structures.
        target.getChunkAt(center);
        // Older alpha test instances may have been marked as initialized while their
        // platform was never actually placed. Repair only an empty center block.
        boolean platformMissing = target.getBlockState(new BlockPos(0, 88, 0)).isAir();
        if (!entry.dimensionCreated || platformMissing) {
            buildInstance(target, 0, 0, entry.seed, entry.styleId);
            store.markDimensionCreated(id);
        }
        player.teleportTo(target, 0.5, 90.0, 0.5,
                player.getYRot(), player.getXRot());
        source.sendSuccess(() -> Component.literal("Ты вошёл в '" + entry.name + "' (ID " + id + ")."), false);
        return 1;
    }

    private static void buildInstance(ServerLevel level, int cx, int cz, long seed, int styleId) {
        // Abstract terrain is generated by VoidShapeChunkGenerator in fillFromNoise.
        // Only the safe arrival landmark is placed here, using this world's palette.
        buildArrivalPlatform(level, cx, cz, styleId);
    }


    /**
     * Builds the permanent safe arrival landmark at the center of each new dimension.
     * The broad, flat interior gives players room to arrive safely; the raised rim
     * makes the edge readable without enclosing the platform like a conventional room.
     */
    private static void buildArrivalPlatform(ServerLevel level, int cx, int cz, int styleId) {
        final int y = 88;
        RealityStyles.Style style = RealityStyles.get(styleId);
        final int radius = 10;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int ax = Math.abs(dx);
                int az = Math.abs(dz);
                // An octagon rather than a plain square, with clipped corners.
                if (Math.max(ax, az) + Math.min(ax, az) / 2.0 > radius) continue;

                boolean edge = Math.max(ax, az) >= radius - 1;
                boolean innerRing = Math.max(ax, az) == 7;
                Block floor = edge ? style.accentBlock
                        : innerRing ? style.rareBlock
                        : style.primaryBlock;
                level.setBlock(new BlockPos(cx + dx, y, cz + dz), floor.defaultBlockState(), 3);

                // A one-block-high broken rim makes the boundary visible and safer.
                if (edge && (Math.floorMod(dx + dz, 3) != 0)) {
                    level.setBlock(new BlockPos(cx + dx, y + 1, cz + dz),
                            style.primaryBlock.defaultBlockState(), 3);
                }
            }
        }

        // Clear the landing area explicitly, including any remnants from older terrain passes.
        fill(level, cx - 5, y + 1, cz - 5, cx + 5, y + 4, cz + 5, Blocks.AIR);

        // Four style-colored markers identify the center without adding a new item.
        for (int[] corner : new int[][]{{-5, -5}, {-5, 5}, {5, -5}, {5, 5}}) {
            int px = cx + corner[0];
            int pz = cz + corner[1];
            level.setBlock(new BlockPos(px, y + 1, pz), style.accentBlock.defaultBlockState(), 3);
            level.setBlock(new BlockPos(px, y + 2, pz), Blocks.END_ROD.defaultBlockState(), 3);
        }

        // Central arrival mark: a small inset using this reality’s own palette.
        fill(level, cx - 1, y, cz - 1, cx + 1, y, cz + 1, style.rareBlock);
        level.setBlock(new BlockPos(cx, y, cz), style.accentBlock.defaultBlockState(), 3);
    }

    private static void fill(ServerLevel level, int x1, int y1, int z1,
                             int x2, int y2, int z2, Block block) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                }
            }
        }
    }

    private static int list(CommandSourceStack source) {
        var worlds = data(source).all();
        if (worlds.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Пока нет миров. Создай первый: /void create <название>"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.literal("Миры Бездны:"), false);
        for (VoidWorldData.Entry entry : worlds) {
            String styleName = RealityStyles.get(entry.styleId).name;
            String compositionName = RealityComposition.name(entry.compositionId);
            source.sendSuccess(() -> Component.literal("ID " + entry.id + " — " + entry.name
                    + " | стиль: " + styleName + " | композиция: " + compositionName
                    + " | вход: /void tp " + entry.id), false);
        }
        return worlds.size();
    }

    private static int info(CommandSourceStack source, int id) {
        VoidWorldData.Entry entry = data(source).getWorld(id);
        if (entry == null) {
            source.sendFailure(Component.literal("Мир с ID " + id + " не найден."));
            return 0;
        }
        String styleName = RealityStyles.get(entry.styleId).name;
        String compositionName = RealityComposition.name(entry.compositionId);
        String landmarkName = entry.compositionId == RealityComposition.DISTANT_LANDMARK
                ? " | Достопримечательность: " + RealityComposition.landmarkName(entry.landmarkTypeId) : "";
        source.sendSuccess(() -> Component.literal("ID: " + entry.id + " | Название: " + entry.name
                + " | Seed: " + entry.seed + " | Стиль: " + styleName
                + " | Композиция: " + compositionName + landmarkName
                + " | Отдельное измерение: " + entry.dimensionCreated), false);
        return 1;
    }

    private static int rename(CommandSourceStack source, int id, String name) {
        if (!data(source).rename(id, name)) {
            source.sendFailure(Component.literal("Не удалось переименовать мир. Проверь ID и название."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Мир " + id + " переименован в '" + name + "'."), false);
        return 1;
    }

    private static int leave(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 0;
        ServerLevel overworld = source.getServer().getLevel(Level.OVERWORLD);
        if (overworld == null) return 0;
        BlockPos spawn = overworld.getSharedSpawnPos();
        player.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY() + 1.0, spawn.getZ() + 0.5,
                player.getYRot(), player.getXRot());
        source.sendSuccess(() -> Component.literal("Ты вернулся в обычный мир."), false);
        return 1;
    }
}
