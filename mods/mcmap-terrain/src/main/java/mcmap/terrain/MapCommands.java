package mcmap.terrain;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.SignBlockEntity;

final class MapCommands {
    private static final List<String> LEGACY = List.of("a", "b", "c", "d", "e", "f");

    static LiteralArgumentBuilder<CommandSourceStack> commands() {
        var root = Commands.literal("map").requires(src -> src.hasPermission(2));
        for (String key : List.of("status", "list", "reload", "next", "show", "prepare", "reset", "retry", "create")) {
            root.then(Commands.literal(key).executes(c -> execute(c, key, null, null)));
        }
        for (String key : List.of("pos1", "pos2", "spawn", "marker")) {
            root.then(Commands.literal(key).executes(c -> execute(c, key, null, BlockPos.containing(c.getSource().getPosition())))
                .then(Commands.argument("xyz", BlockPosArgument.blockPos())
                    .executes(c -> execute(c, key, null, BlockPosArgument.getBlockPos(c, "xyz")))));
        }
        for (String key : List.of("load", "validate", "reset")) {
            root.then(Commands.literal(key).then(Commands.argument("id", StringArgumentType.word())
                .executes(c -> execute(c, key, StringArgumentType.getString(c, "id"), null))));
        }
        root.then(Commands.literal("export").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("number", IntegerArgumentType.integer(7, 999999))
                .executes(c -> execute(c, "export", StringArgumentType.getString(c, "id"), null)))));
        return root;
    }

    private static int execute(CommandContext<CommandSourceStack> ctx, String command, String id, BlockPos point) {
        var src = ctx.getSource();
        var level = src.getLevel();
        var arena = ArenaTerrain.get(level);
        var maps = arena.maps;
        try {
            if (level != src.getServer().overworld()) throw new IllegalStateException("请在主世界执行");
            if (command.equals("status")) return reply(src, maps.status() + " | " + arena.status());
            if (command.equals("show")) {
                show(level, maps.registry(level));
                return 1;
            }
            if (command.equals("list")) {
                var entries = new ArrayList<>(LEGACY);
                for (var map : maps.registry(level).enabled()) entries.add(map.id() + " [" + map.number() + "] " + map.name());
                District.ALL.forEach(d -> entries.add(d.label()));
                return reply(src, String.join(" · ", entries));
            }
            if (MatchManager.get(level).isActive()) throw new IllegalStateException("对局进行中");
            if (command.equals("retry")) {
                maps.retry(level);
                return reply(src, maps.status());
            }
            if (maps.busy() || arena.nativeRestoring()) throw new IllegalStateException(arena.status());
            int loading = ArenaLobby.score(level.getScoreboard(), "#loading");
            if (loading != 0 && !command.equals("prepare")) throw new IllegalStateException("地图加载中");
            if (command.equals("reset") && id == null) {
                if (!arena.isOpen()) throw new IllegalStateException("没有已加载战区。完整重建请指定地图 ID");
                ArenaLobby.reset(level);
                ArenaMaps.score(level, "#prepared", 0);
                return reply(src, arena.status());
            }
            var registry = maps.registry(level);
            switch (command) {
                case "reload" -> {
                    registry.reload(level);
                    return reply(src, "已载入 " + registry.enabled().size() + " 张结构地图");
                }
                case "next" -> {
                    int selected = ArenaLobby.score(level.getScoreboard(), "#selected");
                    int next = LobbyPanel.cycle(registry,selected,1);
                    ArenaMaps.score(level, "#selected", next);
                    show(level, registry);
                    return 1;
                }
                case "prepare" -> {
                    int selected = ArenaLobby.score(level.getScoreboard(), "#selected");
                    var district = District.get(selected);
                    if (loading == 1 && district != null) { district.prepare(level); return 1; }
                    var target = registry.get(selected);
                    if (loading != 1 || target == null) throw new IllegalStateException("未找到选中的结构地图");
                    maps.start(level, ArenaMaps.Action.LOAD, target);
                }
                case "load" -> {
                    var district = District.find(id);
                    int number = district != null ? district.number() : LEGACY.contains(id) ? LEGACY.indexOf(id) + 1 : registry.find(id).number();
                    if (district == null && number > 6 && !registry.get(number).enabled()) throw new IllegalArgumentException("地图未启用");
                    if (district == null && number > 6 && !arena.isOpen()) {
                        maps.start(level, ArenaMaps.Action.LOAD, registry.get(number));
                    } else {
                        var functions = level.getServer().getFunctions();
                        var load = functions.get(net.minecraft.resources.ResourceLocation.tryBuild("mcmap_lobby", "map/load"))
                            .orElseThrow(() -> new IllegalStateException("缺少大厅数据包"));
                        ArenaMaps.score(level, "#selected", number);
                        functions.execute(load, src);
                    }
                    show(level, registry);
                    return reply(src, "已请求加载 " + id);
                }
                case "validate" -> maps.start(level, ArenaMaps.Action.VALIDATE, registry.find(id));
                case "reset" -> maps.start(level, ArenaMaps.Action.RESET, registry.find(id));
                default -> {
                    UUID owner = src.getEntity() == null ? new UUID(0, 0) : src.getEntity().getUUID();
                    if (command.equals("create")) maps.drafts.remove(owner);
                    var draft = maps.drafts.computeIfAbsent(owner, ignored -> new ArenaMaps.Draft());
                    switch (command) {
                        case "create" -> { return reply(src, "已新建空选区"); }
                        case "pos1" -> draft.first = point;
                        case "pos2" -> draft.second = point;
                        case "spawn" -> add(draft.spawns, point, 64);
                        case "marker" -> add(draft.markers, point, 4096);
                        case "export" -> {
                            if (draft.first == null || draft.second == null) throw new IllegalArgumentException("请先设置 pos1 和 pos2");
                            var box = net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(draft.first, draft.second);
                            var min = new BlockPos(box.minX(), box.minY(), box.minZ());
                            var size = new BlockPos(box.getXSpan(), box.getYSpan(), box.getZSpan());
                            var map = new MapDefinition(1, id, IntegerArgumentType.getInteger(ctx, "number"),
                                id, src.getTextName(), "1", MapDefinition.Point.from(min), MapDefinition.Point.from(size),
                                relative(draft.spawns, min), relative(draft.markers, min), null, null, true);
                            maps.start(level, ArenaMaps.Action.EXPORT, map);
                        }
                        default -> throw new IllegalArgumentException(command);
                    }
                    if (point != null) return reply(src, command + " " + point.toShortString());
                }
            }
            return reply(src, maps.status());
        } catch (Exception e) {
            if (command.equals("prepare") && ArenaLobby.score(level.getScoreboard(), "#loading") == 1) {
                ArenaMaps.score(level, "#loading", 0);
            }
            src.sendFailure(Component.literal("[BattleMC] " + e.getMessage()));
            return 0;
        }
    }

    private static void add(List<BlockPos> points, BlockPos point, int max) {
        if (points.contains(point) || points.size() >= max) throw new IllegalArgumentException("点位已存在或超过上限");
        points.add(point);
    }

    private static List<MapDefinition.Point> relative(List<BlockPos> points, BlockPos origin) {
        return points.stream().map(p -> MapDefinition.Point.from(p.subtract(origin))).toList();
    }

    private static void show(ServerLevel level, MapRegistry registry) {
        int selected = ArenaLobby.score(level.getScoreboard(), "#selected");
        var map = registry.get(selected);
        var district = District.get(selected);
        String label = district != null ? district.label() : map != null ? map.name() : selected >= 1 && selected <= 6
            ? ArenaMessages.text("sign_current_arena", LEGACY.get(selected - 1).toUpperCase(Locale.ROOT)) : "?";
        BlockPos signPos = ArenaLobby.START_SIGN.north(2);
        if (level.hasChunkAt(signPos) && level.getBlockEntity(signPos) instanceof SignBlockEntity sign) {
            sign.setText(sign.getFrontText().setMessage(1, Component.literal(label).withStyle(ChatFormatting.AQUA)), true);
        }
    }

    private static int reply(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal("[BattleMC] " + message), false);
        return 1;
    }
}
