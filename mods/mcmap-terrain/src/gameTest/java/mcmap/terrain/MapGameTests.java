package mcmap.terrain;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("mcmap_terrain")
@PrefixGameTestTemplate(false)
public class MapGameTests {
    private static int command(ServerLevel level, String command) {
        var server = level.getServer();
        return server.getCommands().performPrefixedCommand(server.createCommandSourceStack()
            .withLevel(level).withSuppressedOutput(), command);
    }

    @GameTest(template = "empty", batch = "map_grid")
    public static void lobbyBacking(GameTestHelper h) {
        var level = h.getLevel();
        var wall = new BlockPos(1219, 70, 808);
        level.getChunkAt(wall);
        level.setBlockAndUpdate(wall.above(), Blocks.EMERALD_BLOCK.defaultBlockState());
        for (var pos : BlockPos.betweenClosed(wall.offset(0, -1, -2), wall.offset(0, 0, 2))) {
            level.setBlockAndUpdate(pos, Blocks.BLUE_STAINED_GLASS.defaultBlockState());
            level.setBlockAndUpdate(pos.west(), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(wall.south(3), Blocks.BLUE_STAINED_GLASS.defaultBlockState());
        command(level, "mcmap messages sync");
        for (int pass = 0; pass < 2; pass++) {
            command(level, "function mcmap_lobby:install_signs");
            for (var pos : BlockPos.betweenClosed(wall.offset(0, -1, -2), wall.offset(0, 0, 2))) {
                h.assertTrue(level.getBlockState(pos).is(Blocks.BLUE_CONCRETE), "missing backing " + pos);
                if (pos.getY() == 70 || pos.getZ() >= 809) {
                    h.assertTrue(level.getBlockEntity(pos.west()) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign
                        && sign.getFrontText().getMessage(0, false).getStyle().getClickEvent() != null, "missing action " + pos);
                }
            }
            h.assertTrue(level.getBlockState(wall.south(3)).is(Blocks.BLUE_STAINED_GLASS), "neighbor touched");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "map_grid")
    public static void grid(GameTestHelper h) {
        var start = new BlockPos(-1001, -20, -2002);
        var map = new MapDefinition(1, "ice", 7, "Ice", "Test", "1",
            MapDefinition.Point.from(start), new MapDefinition.Point(33, 18, 17),
            List.of(), List.of(), null, null, true);
        h.assertTrue(map.tileCount() == 12, "wrong tile count");
        for (int i = 0; i < 12; i++) {
            var tile = map.tile(i);
            h.assertTrue(map.index(tile.start()) == i, "tile start");
            h.assertTrue(map.index(tile.start().offset(tile.size()).offset(-1, -1, -1)) == i, "tile end");
        }
        h.assertTrue(map.index(map.end().above()) == -1 && map.index(start.west()) == -1, "bounds");
        for (var bad : List.of("../escape", "a", "con", "one/two", "map.json")) {
            try {
                MapDefinition.checkId(bad);
                h.fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {}
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "map_cycle", timeoutTicks = 500)
    public static void mapCycle(GameTestHelper h) {
        var level = h.getLevel();
        var board = level.getScoreboard();
        if (board.getObjective("mcb_lobby") == null) board.addObjective("mcb_lobby", ObjectiveCriteria.DUMMY,
            Component.literal("lobby"), ObjectiveCriteria.RenderType.INTEGER);
        if (board.getObjective("mcb_test") == null) board.addObjective("mcb_test", ObjectiveCriteria.DUMMY,
            Component.literal("test"), ObjectiveCriteria.RenderType.INTEGER);
        var area = ArenaTerrain.get(level);
        var maps = area.maps;
        var manager = MatchManager.get(level);
        var player = CoreGameTests.join(level, "Mapper");
        var p = level.getSharedSpawnPos().offset(96, 10, 0);
        var chest = p.east(16);
        var air = p.above();
        var id = "sample_" + UUID.randomUUID().toString().substring(0, 6);
        area.setAutoPointRates(0, 0);
        level.setBlockAndUpdate(p, Blocks.DIAMOND_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.APPLE, 4));
        level.setBlockAndUpdate(air, Blocks.AIR.defaultBlockState());
        int number = 1000 + level.random.nextInt(900000);
        for (String op : List.of("create", "pos1 " + p.offset(16, 5, 8).toShortString().replace(",", ""),
                "pos2 " + p.toShortString().replace(",", ""), "spawn " + air.toShortString().replace(",", ""),
                "export " + id + " " + number)) {
            h.assertTrue(command(level, "mcmap map " + op) == 1, "command " + op);
        }
        int[] stage = {0};
        h.onEachTick(() -> {
            if (stage[0] < 0) return;
            if (maps.paused()) h.fail(maps.status());
            if (maps.busy() || area.nativeRestoring()) return;
            try {
                switch (stage[0]++) {
                    case 0 -> {
                        h.assertTrue(command(level, "mcmap map reload") == 1, "reload");
                        var map = maps.registry(level).find(id);
                        h.assertTrue(map.tileCount() == 2 && map.spawns().size() == 1, "manifest");
                        h.assertTrue(command(level, "mcmap map validate " + id) == 1, "validate");
                    }
                    case 1 -> {
                        h.assertTrue(maps.status().contains("VALIDATE") && !maps.status().contains("失败"), maps.status());
                        level.setBlockAndUpdate(p, Blocks.GOLD_BLOCK.defaultBlockState());
                        level.setBlockAndUpdate(air, Blocks.GLASS.defaultBlockState());
                        level.setBlockAndUpdate(chest, Blocks.AIR.defaultBlockState());
                        var file = maps.registry(level).folder(id).resolve("structures/1_0_0.nbt");
                        Files.move(file, file.resolveSibling("missing.nbt"));
                        h.assertTrue(command(level, "mcmap map load " + id) == 1, "load missing tile");
                    }
                    case 2 -> {
                        h.assertTrue(level.getBlockState(p).is(Blocks.GOLD_BLOCK) && !area.isOpen(), "preflight wrote blocks");
                        h.assertTrue(ArenaLobby.score(board, "#loading") == 0, "stuck loading");
                        var file = maps.registry(level).folder(id).resolve("structures/1_0_0.nbt");
                        Files.move(file.resolveSibling("missing.nbt"), file);
                        var registry = maps.registry(level);
                        var def = registry.find(id);
                        var tile = def.tile(1);
                        var original = Files.readAllBytes(file);
                        var decoded = registry.read(level, def, tile, null);
                        h.assertTrue(registry.read(level, def, tile, decoded) == decoded, "cache not reused");
                        try {
                            Files.write(file, new byte[]{1});
                            registry.read(level, def, tile, decoded);
                            h.fail("used a stale template");
                        } catch (IOException invalid) {
                            h.assertTrue(invalid.getMessage().contains("校验后"), "unexpected read failure");
                        } finally {
                            Files.write(file, original);
                        }
                        command(level, "function mcmap_lobby:map/load");
                        h.assertTrue(maps.busy(), "datapack failed to start " + maps.status());
                        h.assertTrue(manager.start(level, player, true) != null, "early start");
                        var copy = new ArenaMaps(area);
                        var tag = new CompoundTag();
                        maps.save(tag);
                        copy.load(tag);
                        h.assertTrue(copy.busy() && copy.status().equals(maps.status()), "job restart");
                    }
                    case 3 -> {
                        h.assertTrue(manager.phase(level) == ArenaLobby.Phase.READY, maps.status());
                        h.assertTrue(level.getBlockState(p).is(Blocks.DIAMOND_BLOCK) && level.isEmptyBlock(air), "block/air");
                        h.assertTrue(((ChestBlockEntity) level.getBlockEntity(chest)).getItem(0).getCount() == 4, "chest");
                        h.assertTrue(manager.start(level, player, true) == null, "template round");
                        var state = manager.save(new CompoundTag());
                        h.assertTrue(state.getInt("MapId") == number && state.getDouble("DropX") == p.getX() + .5, "map/drop");
                        h.assertTrue(command(level, "mcmap map reset") == 0, "reset during match");
                        area.capture(level, p, level.getBlockState(p));
                        level.setBlockAndUpdate(p, Blocks.GLASS.defaultBlockState());
                        manager.finish(level, "test");
                        h.assertTrue(maps.restoring(), "dirty tile not queued");
                    }
                    case 4 -> {
                        h.assertTrue(level.getBlockState(p).is(Blocks.DIAMOND_BLOCK), "restored tile");
                        h.assertTrue(maps.status().contains("结构数 1") && maps.status().contains("模板写入 0/864"), maps.status());
                        h.assertTrue(command(level, "mcmap map load " + id) == 1, "reload template");
                    }
                    case 5 -> {
                        h.assertTrue(manager.phase(level) == ArenaLobby.Phase.READY, maps.status());
                        h.assertTrue(command(level, "mcmap map reset") == 1, "reset prepared");
                    }
                    case 6 -> {
                        h.assertTrue(!area.isOpen(), "idle");
                        command(level, "mcmap map next");
                        h.assertTrue(ArenaLobby.score(board, "#selected") == District.find("A01").number(), "first district");
                        ArenaMaps.score(level, "#selected", District.find("K08").number());
                        command(level, "mcmap map next");
                        h.assertTrue(ArenaLobby.score(board, "#selected") == 1, "wrap to a");
                        level.setBlockAndUpdate(p, Blocks.COPPER_BLOCK.defaultBlockState());
                        h.assertTrue(command(level, "mcmap map reset " + id) == 1, "manual rebuild");
                        var journal = new CompoundTag();
                        maps.save(journal);
                        var resumed = new ArenaMaps(area);
                        resumed.load(journal);
                        h.assertTrue(resumed.restoring() && resumed.status().equals(maps.status()), "reset journal");
                    }
                    case 7 -> {
                        h.assertTrue(level.getBlockState(p).is(Blocks.DIAMOND_BLOCK), "rebuild skipped");
                        h.assertTrue(!area.isOpen() && maps.status().contains("RESET"), "rebuild left arena open");
                        level.getServer().getPlayerList().remove(player);
                        stage[0] = -1;
                        h.succeed();
                    }
                }
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        });
    }

    @GameTest(template = "empty", batch = "map_example", timeoutTicks = 2400)
    public static void tideCourt(GameTestHelper h) throws IOException {
        var level = h.getLevel();
        var arena = ArenaTerrain.get(level);
        var board = level.getScoreboard();
        for (var name : List.of("mcb_lobby", "mcb_test")) {
            if (board.getObjective(name) == null) board.addObjective(name, ObjectiveCriteria.DUMMY,
                Component.literal(name), ObjectiveCriteria.RenderType.INTEGER);
        }
        var registry = arena.maps.registry(level);
        var folder = registry.folder("tide_court");
        Files.createDirectories(folder.resolve("structures"));
        Path src = Path.of(System.getProperty("mcmap.example"));
        try (var files = Files.walk(src)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Files.copy(file, folder.resolve(src.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        registry.reload(level);
        ArenaMaps.score(level, "#selected", 6);
        command(level, "function mcmap_lobby:map/next");
        h.assertTrue(ArenaLobby.score(board, "#selected") == 7, "example not in rotation");
        var player = CoreGameTests.join(level, "Tide");
        var manager = MatchManager.get(level);
        // Third-party item packs are absent on the isolated Forge test server.
        command(level, "mcmap loot drop 0");
        command(level, "function mcmap_lobby:map/load");
        h.assertTrue(arena.maps.busy(), "load courtyard");
        int[] elapsed = {0};
        h.onEachTick(() -> {
            if (++elapsed[0] % 100 == 0) TerrainMod.LOGGER.info("Tide Court {} {} {}", elapsed[0], arena.maps.status(), arena.status());
            if (arena.maps.paused()) h.fail(arena.maps.status());
            if (arena.maps.busy()) return;
            h.assertTrue(manager.phase(level) == ArenaLobby.Phase.READY, arena.maps.status());
            h.assertTrue(level.getBlockState(new BlockPos(1475, 76, 867)).is(Blocks.GOLD_BLOCK), "roof");
            int auto = ArenaLobby.score(board, "#auto");
            h.assertTrue(board.getOrCreatePlayerScore("$rolled", board.getObjective("mcb_test")).getScore()
                == auto + 144, "marker count");
            h.assertTrue(arena.loot(level).dropPercent() == 0 && arena.loot(level).weights(true)[0] == 38, "profile overrides");
            h.assertTrue(command(level, "mcmap mode demolition") == 1, "select demolition");
            h.assertTrue(manager.start(level, player, true) == null, "example start");
            var journal = manager.save(new CompoundTag());
            h.assertTrue(journal.getLongArray("Sites").length == 2, "demo sites");
            h.assertTrue(command(level, "mcmap mode deathmatch") == 0, "mode lock");
            manager.finish(level, "example");
            h.assertTrue(command(level, "mcmap mode battle_royale") == 1, "reset mode");
            level.getServer().getPlayerList().remove(player);
            command(level, "mcmap loot drop 78");
            h.succeed();
        });
    }
}
