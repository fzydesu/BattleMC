package mcmap.terrain;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraftforge.network.PacketDistributor;

/** Per-world controls. All admission and authority checks are made on the server. */
final class LobbyPanel {
    enum Action { OPEN, REFRESH, NEXT, PREVIOUS, MODE, LOAD, START, STOP, RED, YELLOW, BLUE, GREEN,
                  INVITE, REMOVE, PUBLISH, LOCK, PORTS, DROP, DISTRICT }
    record Request(Action action, String name) {}
    record State(boolean open, boolean picker, boolean manager, boolean host, boolean active, boolean pending,
                 boolean solo, boolean busy, String mode, String map, String phase, String team, String notice) {}
    private static final List<String> MODES = List.of("battle_royale","deathmatch","demolition");
    private static final List<String> TEAMS = List.of("mcb_red","mcb_yellow","mcb_blue","mcb_green");
    private UUID waiting;
    private boolean practice;
    private int requested;
    private String requestedMode;
    private String lastWall = "";

    // The installer marks only fresh Broville copies. Never auto-build in arbitrary player worlds.
    static void setupCopy(ServerPlayer player) {
        var server = player.getServer();
        var level = server.overworld();
        var flag = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("battlemc/setup-broville");
        if (!java.nio.file.Files.isRegularFile(flag) || MatchManager.get(level).isActive()
                || level.getScoreboard().getObjective("mcb_lobby")==null) return;
        try {
            if (!List.of("BattleMC-1.0.2-alpha2","BattleMC-1.0.2-alpha1","BattleMC-1.0.2-alpha1-Xmas").contains(java.nio.file.Files.readString(flag))) return;
            level.getChunk(1214>>4,804>>4);
            level.getChunk(1218>>4,808>>4);
            if (!lobby(level)) {
                var functions=server.getFunctions();
                var setup=functions.get(net.minecraft.resources.ResourceLocation.tryBuild("mcmap_lobby","setup_broville"));
                if (setup.isEmpty()) return;
                functions.execute(setup.get(),functions.getGameLoopSender().withLevel(level).withSuppressedOutput());
            }
            if (!lobby(level)) {
                notify(player,"大厅未能加载，请重新进入存档");
                return;
            }
            var map = ArenaTerrain.get(level).maps.registry(level).get(10);
            if (map!=null && map.enabled()) ArenaMaps.score(level,"#selected",10);
            else if (ArenaTerrain.get(level).maps.registry(level).get(7)!=null) ArenaMaps.score(level,"#selected",7);
            player.teleportTo(level,1215.5,69,808.5,-90,8);
            player.setGameMode(net.minecraft.world.level.GameType.ADVENTURE);
            java.nio.file.Files.deleteIfExists(flag);
        } catch (IOException error) {
            TerrainMod.LOGGER.warn("Cannot initialize the installed Broville copy",error);
        }
    }

    static boolean manager(ServerPlayer p) {
        return PlayerRooms.host(p) || (p.getServer().isDedicatedServer() && p.hasPermissions(2));
    }

    static String mode(String id) {
        return switch (id) {
            case "deathmatch" -> "死亡竞赛";
            case "demolition" -> "爆破";
            default -> "大逃杀";
        };
    }

    static int cycle(MapRegistry registry, int number, int delta) {
        var choices = new ArrayList<>(List.of(1,2,3,4,5,6));
        registry.enabled().forEach(map -> choices.add(map.number()));
        District.ALL.forEach(d -> choices.add(d.number()));
        return choices.get(Math.floorMod(choices.indexOf(number)+delta,choices.size()));
    }

    private static String label(ServerLevel level, int selected) throws IOException {
        var district = District.get(selected);
        if (district != null) return district.label();
        if (selected >= 1 && selected <= 6) return "城市 " + (char)('A'+selected-1) + " 区";
        var map = ArenaTerrain.get(level).maps.registry(level).get(selected);
        return map == null ? "请选地图" : map.name();
    }

    private static String status(ArenaLobby.Phase phase) {
        return switch (phase) {
            case LOBBY -> "待开局";
            case READY -> "已就绪";
            case PREPARING -> "准备中";
            case RESETTING -> "恢复中";
            case PAUSED -> "请重试";
            case COUNTDOWN -> "倒计时";
            case LIVE -> "进行中";
            case FINISHING -> "结算中";
        };
    }

    private static boolean locked(ServerLevel level) {
        var arena = ArenaTerrain.get(level);
        return arena.maps.busy() || arena.nativeRestoring() || ArenaLobby.score(level.getScoreboard(),"#loading") != 0;
    }

    private static boolean lobby(ServerLevel level) {
        return level.getScoreboard().getObjective("mcb_lobby") != null && level.hasChunkAt(ArenaLobby.START_SIGN)
            && level.getBlockEntity(ArenaLobby.START_SIGN) instanceof SignBlockEntity;
    }

    void tick(ServerLevel level, MatchManager match) {
        if (waiting != null) {
            var p = level.getPlayerByUUID(waiting);
            var phase = match.phase(level);
            if (!(p instanceof ServerPlayer owner) || !manager(owner) || match.isActive()) waiting = null;
            else if (phase == ArenaLobby.Phase.READY) {
                waiting = null;
                String error = requested != selected(level) || !requestedMode.equals(match.modeId())
                    || practice != solo(level) ? "房间或地图已变化，请重新开始" : match.start(level, owner, practice);
                if (error != null) notify(owner,error);
                else notify(owner,"对局即将开始，按 J 打开对局菜单");
            } else if (phase == ArenaLobby.Phase.PAUSED || !locked(level)) {
                waiting = null;
                notify(owner,"地图未就绪，请重新加载");
            }
        }
        if (level.getGameTime()%10 == 0 && lobby(level)) {
            refresh(level,match);
            var progress = ArenaTerrain.get(level).maps.progress();
            if (!progress.isEmpty()) for (var player : level.players()) {
                if (player.distanceToSqr(1218.5,70,808.5)<32*32)
                    player.displayClientMessage(Component.literal("准备地图 · " + progress),true);
            }
        }
    }

    private static int selected(ServerLevel level) { return ArenaLobby.score(level.getScoreboard(),"#selected"); }
    private static boolean solo(ServerLevel level) { return level.getServer().getPlayerCount() == 1; }

    private void refresh(ServerLevel level, MatchManager match) {
        String name;
        try { name = label(level,selected(level)); }
        catch (IOException e) { name = "请选地图"; }
        String current = mode(match.modeId());
        String state = status(match.phase(level));
        String start = waiting != null ? "即将开始" : solo(level) ? "单人练习" : "多人开局";
        String key = name + current + state + start;
        if (key.equals(lastWall) && level.getGameTime()%100 != 0) return;
        lastWall = key;
        sign(level,70,806,"选择地图",name,"右键选图",ChatFormatting.AQUA);
        sign(level,70,807,"加载地图",state,"可提前加载",ChatFormatting.GOLD);
        sign(level,70,808,"开始游戏",start,"自动加载",ChatFormatting.GREEN);
        sign(level,69,806,"切换模式",current,"右键切换",ChatFormatting.YELLOW);
        sign(level,69,807,"玩法说明","按 J 打开","对局菜单",ChatFormatting.WHITE);
        sign(level,69,808,"好友联机","邀请开房","右键菜单",ChatFormatting.LIGHT_PURPLE);
        sign(level,70,809,"加入红队","右键选队","",ChatFormatting.RED);
        sign(level,70,810,"加入黄队","右键选队","",ChatFormatting.YELLOW);
        sign(level,69,809,"加入蓝队","右键选队","",ChatFormatting.BLUE);
        sign(level,69,810,"加入绿队","右键选队","",ChatFormatting.GREEN);
        sign(level,71,808,"BattleMC","对局菜单","右键或按 J",ChatFormatting.AQUA);
    }

    private static void sign(ServerLevel level, int y, int z, String a, String b, String c, ChatFormatting color) {
        var pos = new BlockPos(1218,y,z);
        if (level.isEmptyBlock(pos) && level.getBlockState(pos.east()).isFaceSturdy(level,pos.east(),Direction.WEST)) {
            level.setBlockAndUpdate(pos,Blocks.DARK_OAK_WALL_SIGN.defaultBlockState()
                .setValue(WallSignBlock.FACING,Direction.WEST));
        }
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity s)) return;
        var text = s.getFrontText();
        var lines = List.of(a,b,"",c);
        if (text.hasGlowingText() && java.util.stream.IntStream.range(0,4)
                .allMatch(i -> s.getFrontText().getMessage(i,false).getString().equals(lines.get(i)))) return;
        for (int i=0;i<4;i++) text = text.setMessage(i,Component.literal(lines.get(i))
            .withStyle(i==0 ? color : i==1 ? ChatFormatting.WHITE : ChatFormatting.GRAY));
        s.setText(text.setHasGlowingText(true),true);
        s.setWaxed(true);
    }

    static boolean click(ServerPlayer p, BlockPos pos) {
        var level = p.serverLevel();
        if (level != p.getServer().overworld() || pos.getX()!=1218 || !lobby(level)
                || !(level.getBlockEntity(pos) instanceof SignBlockEntity)) return false;
        int col = pos.getZ()-806;
        if (col<0 || col>4) return false;
        Action action = switch(pos.getY()) {
            case 71 -> col==2 ? Action.OPEN : null;
            case 70 -> List.of(Action.OPEN,Action.LOAD,Action.START,Action.RED,Action.YELLOW).get(col);
            case 69 -> List.of(Action.MODE,Action.OPEN,Action.OPEN,Action.BLUE,Action.GREEN).get(col);
            default -> null;
        };
        if (action == null) return false;
        handle(p,new Request(action,col==0 && pos.getY()==70 ? "maps" : ""),true);
        return true;
    }

    private static void notify(ServerPlayer p,String text) {
        p.sendSystemMessage(Component.literal("§bBattleMC §7· §f"+text));
    }

    static void handle(ServerPlayer p, Request request, boolean sign) {
        var level = p.getServer().overworld();
        var match = MatchManager.get(level);
        var panel = match.panel;
        String message = "", map = "";
        try {
            if (p.serverLevel()!=level || level.getScoreboard().getObjective("mcb_lobby")==null)
                message = "请进入 BattleMC 大厅存档";
            else message = panel.act(level,p,match,request);
            map = label(level,selected(level));
        } catch (Exception error) {
            TerrainMod.LOGGER.warn("Lobby action failed",error);
            message = "操作未完成，请检查地图后重试";
        }
        if (sign && request.action()!=Action.OPEN) {
            if (!message.isEmpty()) notify(p,message);
            if (lobby(level)) panel.refresh(level,match);
            return;
        }
        var phase = match.phase(level);
        var team = p.getTeam();
        var progress = ArenaTerrain.get(level).maps.progress();
        if (phase==ArenaLobby.Phase.PREPARING && !progress.isEmpty() && message.isEmpty()) {
            message="准备地图 · "+progress+(panel.waiting==null ? "" : " · 就绪后自动开局");
        }
        var state = new State(request.action()==Action.OPEN,sign && request.name().equals("maps"),manager(p),PlayerRooms.host(p),match.isActive(),
            panel.waiting!=null,solo(level),locked(level) && phase!=ArenaLobby.Phase.PAUSED,
            mode(match.modeId()),map,status(phase),ModeRegistry.DEATHMATCH.equals(match.modeId()) ? "个人赛" : team==null ? "未选队" : TeamManager.name(team.getName()),message);
        ArenaNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->p),state);
    }

    private String act(ServerLevel level, ServerPlayer p, MatchManager match, Request request) throws IOException {
        var action = request.action();
        var server = level.getServer();
        if (action==Action.OPEN || action==Action.REFRESH) return "";
        if (action==Action.DROP) {
            String error = match.redeploy(level,p,null);
            return ArenaMessages.text(error==null ? "round_redeploy_done" : error);
        }
        if (action==Action.INVITE || action==Action.REMOVE || action==Action.PUBLISH
                || action==Action.LOCK || action==Action.PORTS) {
            if (!PlayerRooms.host(p)) return "仅单人存档房主可以管理邀请";
            String op = switch(action) {
                case INVITE -> "invite";
                case REMOVE -> "remove";
                case PUBLISH -> "open";
                case LOCK -> "lock";
                default -> "status";
            };
            return match.room.apply(server,op,request.name(),25566);
        }
        if (action==Action.STOP) {
            if (!manager(p)) return "仅房主或管理员可以结束对局";
            if (waiting!=null) { waiting=null; return "已取消自动开局，地图将继续加载"; }
            if (!match.isActive()) return "当前没有对局";
            match.finish(level,ArenaMessages.text(match.isTesting() ? "round_finish_test" : "round_cancelled"));
            return "已结束对局，正在恢复战区";
        }
        if (match.isActive()) return "对局进行中";
        if (p.distanceToSqr(1218.5,70,808.5)>32*32 || !lobby(level)) return "请先回到大厅操作墙旁";
        int index = action.ordinal()-Action.RED.ordinal();
        if (index>=0 && index<TEAMS.size()) {
            if (ModeRegistry.DEATHMATCH.equals(match.modeId())) return "个人死亡竞赛无需选队";
            String id = TEAMS.get(index);
            var board = level.getScoreboard();
            var team = board.getPlayerTeam(id);
            if (team==null || !match.settings().teams().contains(id)) return "该队伍未开放";
            if (p.getTeam()!=team) board.addPlayerToTeam(p.getScoreboardName(),team);
            return "已加入"+TeamManager.name(id);
        }
        if (!manager(p)) return "请由房主或管理员操作";
        var maps = ArenaTerrain.get(level).maps;
        if (action==Action.LOAD && maps.paused()) { maps.retry(level); return "正在重试"; }
        if (action==Action.LOAD && match.phase(level)==ArenaLobby.Phase.PAUSED) {
            ArenaTerrain.get(level).requestReset();
            return "正在恢复地图";
        }
        if (locked(level) || waiting!=null) return "正在准备地图，请稍候";
        if (action==Action.MODE) {
            match.chooseMode(MODES.get((MODES.indexOf(match.modeId())+1)%MODES.size()));
            return "当前模式 · "+mode(match.modeId());
        }
        var registry = maps.registry(level);
        int number = selected(level);
        if (action==Action.NEXT || action==Action.PREVIOUS || action==Action.DISTRICT) {
            if (action==Action.DISTRICT) {
                var choice=District.find(request.name());
                if (choice!=null) number=choice.number();
                else if (request.name().matches("[1-9]|10|11")) {
                    number=Integer.parseInt(request.name());
                    if (number>6 && (registry.get(number)==null || !registry.get(number).enabled())) return "地图未安装";
                } else return "请选择有效地图";
            } else number = cycle(registry,number,action==Action.NEXT?1:-1);
            ArenaMaps.score(level,"#selected",number);
            return "当前地图 · "+label(level,number);
        }
        if (action!=Action.LOAD && action!=Action.START) return "";
        boolean single = solo(level);
        if (action==Action.START && !single && !ModeRegistry.DEATHMATCH.equals(match.modeId())) {
            var roster = TeamManager.roster(server,match.settings());
            long sides = roster.stream().map(ServerPlayer::getTeam).distinct().count();
            if (roster.size()!=server.getPlayerCount()) return "请所有玩家先选队，再开始对局";
            if (sides<match.settings().minimumTeams()) return "请分成至少 "+match.settings().minimumTeams()+" 队";
            if (match.modeId().equals("demolition") && sides!=2) return "爆破需要恰好两队";
        }
        if (match.phase(level)==ArenaLobby.Phase.READY && action==Action.START) {
            String error=match.start(level,p,single);
            return error==null ? "对局即将开始" : error;
        }
        var target=registry.get(number);
        var district = District.get(number);
        if (district==null && target==null && (number<1 || number>6)) return "请选择有效地图";
        String id=district!=null ? district.code() : target==null ? String.valueOf((char)('a'+number-1)) : target.id();
        var source=p.createCommandSourceStack().withPermission(2).withSuppressedOutput();
        if (server.getCommands().performPrefixedCommand(source,"mcmap map load "+id)==0 || !locked(level)
                && match.phase(level)!=ArenaLobby.Phase.READY) return "无法加载，请重新选图";
        if (action==Action.START) {
            waiting = p.getUUID();
            practice = single;
            requested = number;
            requestedMode = match.modeId();
            return "地图就绪后自动开局，可按 J 取消";
        }
        return "正在加载 · "+label(level,number);
    }
}
