package mcmap.terrain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("mcmap_terrain")
@PrefixGameTestTemplate(false)
public final class BetaGameTests {
    @GameTest(template="empty")
    public static void monthlyRating(GameTestHelper h) {
        var book = new RatingBook();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var month = YearMonth.of(2026,12);
        var key = RatingBook.key(month, ModeRegistry.DEATHMATCH);
        for (int i=0;i<6;i++) {
            var game = new GameSession("round"+i, 8, CoreConfig.DEFAULTS.withMode(ModeRegistry.DEATHMATCH), i==0, false, ()->{});
            game.ratingTable = key;
            game.participants.put(a, new Participant("mcb_red", "Red"));
            game.participants.put(b, new Participant("mcb_blue", "Blue"));
            h.assertTrue(book.settle(game, null).isEmpty(), "cancellation rated");
            var tag = new CompoundTag();
            game.save(tag);
            game = GameSession.load(tag,game.id,()->{});
            var changes = book.settle(game,"mcb_red");
            if (i == 0) {
                h.assertTrue(changes.isEmpty(), "practice rated");
                continue;
            }
            if (i == 1) h.assertTrue(changes.get(a)==24 && changes.get(b)==-24,"bad Elo");
            var root = new CompoundTag();
            book.save(root);
            book = new RatingBook();
            book.load(root);
            h.assertTrue(book.settle(game,"mcb_red").isEmpty(), "duplicate settlement after reload");
            h.assertTrue(book.score(key,a).games()==i && book.top(key).contains("Red") == (i==5),"placement");
        }
        h.assertTrue(book.score(RatingBook.key(month.plusMonths(1),ModeRegistry.DEATHMATCH),a).games()==0, "new year");
        h.assertTrue(book.score(RatingBook.key(month,ModeRegistry.DEMOLITION),a).games()==0, "mode leak");
        h.assertTrue(book.score(key,a).wins()==5 && book.score(key,b).wins()==0,"history lost");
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
        for (var id : List.of("sand_post","neon_dock")) {
            var dir = src.resolve(id);
            var map = MapDefinition.JSON.fromJson(Files.readString(dir.resolve("map.json")),MapDefinition.class);
            map.checkWorld(level);
            h.assertTrue(map.tileCount()==16 && map.sites().size()==2 && map.spawns().size()==4, "manifest");
            var folder = files.folder(id).resolve("structures");
            Files.createDirectories(folder);
            for (int i=0;i<map.tileCount();i++) {
                var tile = map.tile(i);
                Files.copy(dir.resolve("structures").resolve(tile.file()),folder.resolve(tile.file()));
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
