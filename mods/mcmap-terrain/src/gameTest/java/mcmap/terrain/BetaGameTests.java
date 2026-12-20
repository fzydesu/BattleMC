package mcmap.terrain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("mcmap_terrain")
@PrefixGameTestTemplate(false)
public final class BetaGameTests {
    @GameTest(template="empty")
    public static void casualOnly(GameTestHelper h) {
        var server=h.getLevel().getServer();
        var mcmap=server.getCommands().getDispatcher().getRoot().getChild("mcmap");
        h.assertTrue(mcmap.getChild("rating")==null, "ranking command still exposed");
        var previous=CoreConfig.DEFAULTS.encode().replaceFirst("\\{","{\"ranked\":true,");
        h.assertTrue(!CoreConfig.decode(previous).encode().contains("ranked"),"old config re-enabled rankings");
        var root=new CompoundTag();
        root.putString("LastRatedMatch","old");
        var saved=MatchManager.load(root).save(new CompoundTag());
        h.assertTrue(!saved.contains("Ratings") && !saved.contains("LastRatedMatch"), "ranking data persisted");
        h.assertTrue(LobbyPanel.mode("deathmatch").equals("死亡竞赛"), "missing mode");
        h.succeed();
    }

    @GameTest(template="empty")
    public static void privateRooms(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var room = new PlayerRooms();
        h.assertTrue(PlayerRooms.validName("Guest_2") && !PlayerRooms.validName("Name @a"),"name");
        h.assertTrue(server.isDedicatedServer() || !server.isSingleplayer(),"test environment");
        h.assertTrue(server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "mcmap room open")==0,
            "non-owner published room");
        h.assertTrue(room.allowed("Guest_2"),"unmanaged lobby blocked");
        h.succeed();
    }

    @GameTest(template="empty")
    public static void betaStructures(GameTestHelper h) throws IOException {
        var level = h.getLevel();
        var files = new MapRegistry(level);
        var src = Path.of(System.getProperty("mcmap.example")).getParent();
        for (var id : List.of("sand_post","neon_dock","skyfrost","winter_fair")) {
            var dir = src.resolve(id);
            var map = MapDefinition.JSON.fromJson(Files.readString(dir.resolve("map.json")),MapDefinition.class);
            map.checkWorld(level);
            h.assertTrue(map.tileCount()==100 && map.markers().size()==144 && map.sites().size()==2 && map.spawns().size()==4, "manifest");
            var folder = files.folder(id).resolve("structures");
            Files.createDirectories(folder);
            for (int i=0;i<map.tileCount();i++) {
                var tile = map.tile(i);
                Files.copy(dir.resolve("structures").resolve(tile.file()),folder.resolve(tile.file()),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                var checked = files.read(level,map,tile,null);
                h.assertTrue(checked.nbtBytes()>0,"empty structure");
            }
        }
        h.succeed();
    }

    @GameTest(template="empty")
    public static void lootUpgrade(GameTestHelper h) {
        var old = new CompoundTag();
        old.putDouble("DropPercent",70);
        old.putIntArray("Tiers",new int[]{10,20,30,40});
        old.putIntArray("Categories",new int[]{20,55,7,5,3,10});
        h.assertTrue(ArenaLoot.load(old).dropPercent()==78,"default not migrated");
        old.putDouble("DropPercent",66);
        h.assertTrue(ArenaLoot.load(old).dropPercent()==66,"custom rate lost");
        h.succeed();
    }
}
