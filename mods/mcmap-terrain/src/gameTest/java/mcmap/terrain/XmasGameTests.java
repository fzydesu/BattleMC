package mcmap.terrain;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("mcmap_terrain")
@PrefixGameTestTemplate(false)
public final class XmasGameTests {
    @GameTest(template="empty",batch="district",timeoutTicks=1800)
    public static void districtLoad(GameTestHelper h) throws Exception {
        var level=h.getLevel();
        var arena=ArenaTerrain.get(level);
        var board=level.getScoreboard();
        for (String key:List.of("mcb_lobby","mcb_test")) if (board.getObjective(key)==null)
            board.addObjective(key,ObjectiveCriteria.DUMMY,Component.literal(key),ObjectiveCriteria.RenderType.INTEGER);
        h.assertTrue(District.ALL.size()==128,"district count");
        for (var d:District.ALL) {
            h.assertTrue(District.get(d.number())==d && District.find(d.code())==d,"district identity");
            for (int i=0;i<12;i+=2) {
                int x=d.anchors()[i], z=d.anchors()[i+1];
                h.assertTrue(x>=d.x() && x<=d.east() && z>=d.z() && z<=d.south(),"anchor "+d.code());
            }
        }
        var target=District.find("C05");
        var server=level.getServer();
        var source=server.createCommandSourceStack().withLevel(level);
        h.assertTrue(server.getCommands().performPrefixedCommand(source,"mcmap map load C05")>0,"request");
        h.onEachTick(()->{
            if (ArenaLobby.phase(level)!=ArenaLobby.Phase.READY) return;
            var b=arena.bounds();
            h.assertTrue(b.minX()==target.x() && b.maxZ()==target.south(),"bounds");
            h.assertTrue(ArenaLobby.score(board,"#prepared")==target.number(),"prepared");
            ArenaLobby.reset(level);
            h.succeed();
        });
    }

    @GameTest(template="empty",batch="xmas",timeoutTicks=9000)
    public static void bothArenas(GameTestHelper h) throws Exception {
        var level=h.getLevel();
        var arena=ArenaTerrain.get(level);
        var files=arena.maps.registry(level);
        var board=level.getScoreboard();
        for (String key:List.of("mcb_lobby","mcb_test")) if (board.getObjective(key)==null)
            board.addObjective(key,ObjectiveCriteria.DUMMY,Component.literal(key),ObjectiveCriteria.RenderType.INTEGER);
        for (String id:List.of("skyfrost","winter_fair")) {
            var source=Path.of(System.getProperty("mcmap.example")).getParent().resolve(id);
            var target=files.folder(id);
            Files.createDirectories(target.resolve("structures"));
            try (var walk=Files.walk(source)) {
                for (Path f:walk.filter(Files::isRegularFile).toList())
                    Files.copy(f,target.resolve(source.relativize(f)),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        files.reload(level);
        var loot=ArenaLoot.get(level);
        double chance=loot.dropPercent();
        loot.setDropPercent(0);
        int[] number={10};
        boolean[] loading={false};
        BlockPos[] changed={null};
        h.onEachTick(()->{
            if (arena.maps.paused()) h.fail(arena.maps.status());
            if (arena.maps.busy() || arena.nativeRestoring()) return;
            if (!loading[0]) {
                if (changed[0]!=null) h.assertTrue(level.getBlockState(changed[0]).is(Blocks.SEA_LANTERN),"reset");
                if (number[0]>11) { loot.setDropPercent(chance);h.succeed();return; }
                try { arena.maps.start(level,ArenaMaps.Action.LOAD,files.get(number[0])); }
                catch (Exception ex) { throw new RuntimeException(ex); }
                loading[0]=true;
                return;
            }
            var map=arena.maps.active();
            h.assertTrue(map!=null && map.number()==number[0],"load");
            var a=CoreGameTests.join(level,"XmasRed");
            var b=CoreGameTests.join(level,"XmasBlue");
            for (var position:java.util.stream.Stream.concat(map.spawns().stream(),map.sites().stream()).toList()) {
                var p=map.absolute(position);
                level.getChunkAt(p);
                h.assertTrue(p.equals(TeamRound.floor(level,p,a.getDimensions(Pose.STANDING))),"unsafe "+p);
            }
            for (String mode:List.of("deathmatch","demolition","battle_royale")) {
                var game=new GameSession("x"+map.id()+mode,map.number(),CoreConfig.DEFAULTS.withMode(mode),false,false,()->{});
                game.participants.put(a.getUUID(),new Participant("mcb_red","XmasRed"));
                game.participants.put(b.getUUID(),new Participant("mcb_blue","XmasBlue"));
                String error=game.mode.prepare(level,List.of(a,b));
                h.assertTrue(error==null,mode+" "+error);
                game.ticks=0;
                game.mode.tick(level);
                h.assertTrue(arena.contains(a.blockPosition()) && arena.contains(b.blockPosition())
                        && a.distanceTo(b)>32 && game.mode.result()==null,"two teams "+mode);
                if (game.mode instanceof BattleRoyaleMode) {
                    for (var player:List.of(a,b)) {
                        var view=player.getLookAngle();
                        var center=arena.bounds();
                        h.assertTrue(view.y<0 && view.x*(center.centerX()-player.getX())
                                +view.z*(center.centerZ()-player.getZ())>0,"facing away from arena");
                    }
                }
                if (game.mode instanceof DemolitionMode demo) {
                    var pos=demo.sites.get(0);
                    a.teleportTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
                    a.setShiftKeyDown(true);
                    for(int i=0;i<60;i++) { game.ticks++;demo.tick(level); }
                    h.assertTrue(demo.active==0,"plant");
                    a.setShiftKeyDown(false);
                    b.teleportTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
                    b.setShiftKeyDown(true);
                    for(int i=0;i<100;i++) { game.ticks++;demo.tick(level); }
                    h.assertTrue("mcb_blue".equals(demo.result().winner()),"defuse");
                    b.setShiftKeyDown(false);
                }
                game.mode.close();
            }
            for (int trial=0;trial<32;trial++) {
                var centers=BattleRoyaleZone.groundFinal(
                    BattleRoyaleZone.randomCircleCenters(arena.bounds(),160,level.getRandom()),map,160);
                var finish=centers.get(centers.size()-1);
                h.assertTrue(map.markers().stream().map(map::absolute).anyMatch(p->
                    Math.abs(p.getX()+.5-finish.x)<.001 && Math.abs(p.getZ()+.5-finish.z)<.001),"inaccessible finish");
                double last=160;
                for(int i=1;i<centers.size();i++) {
                    var delta=centers.get(i).subtract(centers.get(i-1));
                    double width=BattleRoyaleZone.targetWidth(160,BattleRoyaleZone.SHRINKS[i-1]);
                    h.assertTrue(Math.max(Math.abs(delta.x),Math.abs(delta.z))<=(last-width)/2+.001,"zone outside");
                    last=width;
                }
            }
            level.getServer().getPlayerList().remove(a);
            level.getServer().getPlayerList().remove(b);
            changed[0]=map.absolute(map.sites().get(0)).below();
            level.setBlockAndUpdate(changed[0],Blocks.GOLD_BLOCK.defaultBlockState());
            TerrainMod.LOGGER.info("Completed two-player modes for {}",map.id());
            ArenaLobby.reset(level);
            number[0]++;
            loading[0]=false;
        });
    }
}
