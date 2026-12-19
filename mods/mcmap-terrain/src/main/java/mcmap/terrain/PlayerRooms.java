package mcmap.terrain;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/** Session-only guest list for an integrated server explicitly opened by its local player. */
public final class PlayerRooms {
    public static boolean invited(MinecraftServer server, String name) {
        return server.isDedicatedServer() || !server.isPublished()
            || MatchManager.get(server.overworld()).room.allowed(name);
    }

    private final Set<String> guests = new TreeSet<>();
    private boolean managed;
    private final java.nio.file.Path info = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get().resolve("battlemc-room.json");
    private final String session = java.util.UUID.randomUUID().toString();

    void close() {
        if (!managed) return;
        try {
            if (java.nio.file.Files.isRegularFile(info) && java.nio.file.Files.readString(info).contains(session))
                java.nio.file.Files.deleteIfExists(info);
        } catch (java.io.IOException e) {
            TerrainMod.LOGGER.warn("Cannot clear room status", e);
        }
    }

    static boolean host(ServerPlayer player) {
        var server = player.getServer();
        return server != null && !server.isDedicatedServer() && player.connection != null
            && player.connection.connection.isMemoryConnection()
            && server.isSingleplayerOwner(player.getGameProfile());
    }

    static LiteralArgumentBuilder<CommandSourceStack> commands() {
        var root = Commands.literal("room").requires(src -> src.getEntity() instanceof ServerPlayer p && host(p))
            .executes(c -> action(c.getSource(), "status", "", 0))
            .then(Commands.literal("status").executes(c -> action(c.getSource(), "status", "", 0)))
            .then(Commands.literal("open").executes(c -> action(c.getSource(), "open", "", 25566))
                .then(Commands.argument("port", IntegerArgumentType.integer(1024, 65535))
                    .executes(c -> action(c.getSource(), "open", "", IntegerArgumentType.getInteger(c, "port")))))
            .then(Commands.literal("lock").executes(c -> action(c.getSource(), "lock", "", 0)));
        for (var op : new String[]{"invite", "remove"}) {
            root.then(Commands.literal(op).then(Commands.argument("name", StringArgumentType.word())
                .executes(c -> action(c.getSource(), op, StringArgumentType.getString(c, "name"), 0))));
        }
        return root;
    }

    static boolean validName(String name) { return name.matches("[a-zA-Z0-9_]{1,16}"); }
    boolean allowed(String name) { return !managed || guests.contains(name.toLowerCase(Locale.ROOT)); }

    void check(ServerPlayer player) {
        if (!host(player) && !allowed(player.getGameProfile().getName())) {
            player.connection.disconnect(Component.literal("此房间仅限受邀玩家，请让房主在联机菜单中添加你的游戏名"));
        }
    }

    private static int action(CommandSourceStack src, String op, String name, int port) {
        if (!(src.getEntity() instanceof ServerPlayer p) || !host(p)) return 0;
        var server = src.getServer();
        var room = MatchManager.get(server.overworld()).room;
        String result = room.apply(server, op, name, port);
        src.sendSuccess(() -> Component.literal(result), false);
        return result.startsWith("失败") ? 0 : 1;
    }

    String apply(MinecraftServer server, String op, String name, int port) {
        if (server.isDedicatedServer()) return "失败 · 仅限单人世界房主";
        if (server.isPublished() && !managed && !op.equals("status")) {
            return "失败 · 当前为原版局域网，请退出存档重进后使用好友联机菜单";
        }
        if (op.equals("open") && !server.isPublished()) {
            if (!server.usesAuthentication()) return "失败 · 房间需开启身份验证";
            managed = true;
            if (!server.publishServer(GameType.ADVENTURE, false, port)) {
                managed = false;
                return "失败 · 无法开放端口，请检查 25566 端口是否可用";
            }
        } else if (op.equals("invite") || op.equals("remove")) {
            if (!validName(name)) return "失败 · 玩家名无效";
            if (op.equals("invite")) guests.add(name.toLowerCase(Locale.ROOT));
            else guests.remove(name.toLowerCase(Locale.ROOT));
        } else if (op.equals("lock")) {
            guests.clear();
        }
        if (managed && (op.equals("remove") || op.equals("lock"))) {
            for (var player : java.util.List.copyOf(server.getPlayerList().getPlayers())) check(player);
        }
        int udp = voicePort();
        if (managed && server.isPublished()) {
            var data = new com.google.gson.JsonObject();
            data.addProperty("room", session);
            data.addProperty("tcp", server.getPort());
            data.addProperty("udp", udp);
            try {
                var tmp = java.nio.file.Files.createTempFile(info.getParent(), ".room-", ".tmp");
                java.nio.file.Files.writeString(tmp, data.toString());
                java.nio.file.Files.move(tmp, info, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.io.IOException e) {
                TerrainMod.LOGGER.warn("Cannot write room status", e);
            }
        }
        String status = server.isPublished()
            ? (managed ? "邀请房" : "原版局域网（未启用邀请限制）") + " · 游戏 TCP 127.0.0.1:" + server.getPort()
                + " · 语音 " + (udp > 0 ? "UDP 127.0.0.1:" + udp : "暂不可用") + " · 退出存档关闭端口"
            : "未开放 · 点击开放房间，穿透需另行配置";
        return status + " · 邀请名单 " + (guests.isEmpty() ? "空"
            : String.join(", ", guests.stream().limit(12).toList()) + (guests.size()>12 ? " 等 "+guests.size()+" 人" : ""));
    }

    // Integrated voice chat selects a dynamic socket. Its configured dedicated port is unrelated.
    private int voicePort() {
        try {
            var events = Class.forName("de.maxhenkel.voicechat.Voicechat").getField("SERVER").get(null);
            if (events != null) {
                var voice = events.getClass().getMethod("getServer").invoke(events);
                if (voice != null && voice.getClass().getMethod("getPort").invoke(voice) instanceof Integer port
                        && port > 0) return port;
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {}
        return 0;
    }
}
