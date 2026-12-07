package mcmap.terrain;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class ArenaLootCatalog {
    static final int MELEE_RANK = 3;

    record Gun(String id, String ammo, String fireMode, int rank, boolean pistol, int defaultWeight) {
        Gun(String id, String ammo, String fireMode, int rank, boolean pistol) {
            this(id, ammo, fireMode, rank, pistol, 1);
        }
    }

    // TaCZ 1.2.0-hotfix default pack. The default ranks are arena balance choices.
    private static final List<Gun> DEFAULT_GUNS = List.of(
        new Gun("tacz:b93r", "tacz:9mm", "BURST", 3, true),
        new Gun("tacz:cz75", "tacz:9mm", "AUTO", 3, true),
        new Gun("tacz:deagle", "tacz:50ae", "SEMI", 3, true),
        new Gun("tacz:deagle_golden", "tacz:357mag", "SEMI", 3, true),
        new Gun("tacz:glock_17", "tacz:9mm", "SEMI", 3, true),
        new Gun("tacz:hk_mk23", "tacz:45acp", "SEMI", 3, true),
        new Gun("tacz:lonetrail", "tacz:30_06", "SEMI", 3, true),
        new Gun("tacz:m1911", "tacz:45acp", "SEMI", 3, true),
        new Gun("tacz:m9a4", "tacz:9mm", "SEMI", 3, true),
        new Gun("tacz:p320", "tacz:45acp", "SEMI", 3, true),
        new Gun("tacz:rhino357", "tacz:357mag", "SEMI", 3, true),
        new Gun("tacz:taurus500", "tacz:500mag", "SEMI", 3, true),
        new Gun("tacz:taurus943", "tacz:22wmr", "SEMI", 3, true),
        new Gun("tacz:tec_9", "tacz:9mm", "AUTO", 3, true),
        new Gun("tacz:timeless50", "tacz:50ae", "SEMI", 3, true),
        new Gun("tacz:hk_mp5a5", "tacz:9mm", "AUTO", 2, false),
        new Gun("tacz:hk_mp7a1", "tacz:46x30", "AUTO", 1, false),
        new Gun("tacz:p90", "tacz:57x28", "AUTO", 1, false),
        new Gun("tacz:ump45", "tacz:45acp", "AUTO", 2, false),
        new Gun("tacz:uzi", "tacz:9mm", "AUTO", 2, false),
        new Gun("tacz:vector45", "tacz:45acp", "AUTO", 1, false),
        new Gun("tacz:ak12", "tacz:545x39", "AUTO", 1, false),
        new Gun("tacz:ak47", "tacz:762x39", "AUTO", 1, false),
        new Gun("tacz:ak74m", "tacz:545x39", "AUTO", 1, false),
        new Gun("tacz:aug", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:fn_fal", "tacz:308", "SEMI", 1, false),
        new Gun("tacz:g36k", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:hcar", "tacz:30_06", "AUTO", 0, false),
        new Gun("tacz:hk_g3", "tacz:308", "SEMI", 1, false),
        new Gun("tacz:hk416d", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:m16a1", "tacz:556x45", "AUTO", 2, false),
        new Gun("tacz:m16a4", "tacz:556x45", "BURST", 1, false),
        new Gun("tacz:m4a1", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:mcx_spear_lt", "tacz:300blk", "AUTO", 1, false),
        new Gun("tacz:mk18", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:qbz_191", "tacz:58x42", "AUTO", 1, false),
        new Gun("tacz:qbz_95", "tacz:58x42", "AUTO", 1, false),
        new Gun("tacz:qr_24", "tacz:545x39", "AUTO", 1, false),
        new Gun("tacz:scar_h", "tacz:308", "SEMI", 1, false),
        new Gun("tacz:scar_l", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:type_81", "tacz:762x39", "AUTO", 2, false),
        new Gun("tacz:urgi", "tacz:556x45", "AUTO", 1, false),
        new Gun("tacz:aa12", "tacz:12g", "SEMI", 0, false),
        new Gun("tacz:db_long", "tacz:12g", "SEMI", 2, false),
        new Gun("tacz:db_short", "tacz:12g", "BURST", 2, false),
        new Gun("tacz:m1014", "tacz:12g", "SEMI", 1, false),
        new Gun("tacz:m1897", "tacz:12g", "AUTO", 2, false),
        new Gun("tacz:m870", "tacz:12g", "SEMI", 2, false),
        new Gun("tacz:spas_12", "tacz:12g", "SEMI", 1, false),
        new Gun("tacz:m1866", "tacz:45acp", "AUTO", 2, false),
        new Gun("tacz:mk14", "tacz:308", "SEMI", 0, false),
        new Gun("tacz:scar_mk20", "tacz:308", "SEMI", 0, false),
        new Gun("tacz:sks_tactical", "tacz:762x39", "SEMI", 2, false),
        new Gun("tacz:spr15hb", "tacz:556x45", "SEMI", 0, false),
        new Gun("tacz:ai_awp", "tacz:338", "SEMI", 0, false),
        new Gun("tacz:hm50b", "tacz:50bmg", "SEMI", 0, false),
        new Gun("tacz:kar98", "tacz:792x57", "SEMI", 0, false),
        new Gun("tacz:m107", "tacz:50bmg", "SEMI", 0, false),
        new Gun("tacz:m700", "tacz:30_06", "SEMI", 0, false),
        new Gun("tacz:m95", "tacz:50bmg", "SEMI", 0, false),
        new Gun("tacz:mrad", "tacz:338", "SEMI", 0, false),
        new Gun("tacz:springfield1873", "tacz:45_70", "SEMI", 0, false),
        new Gun("tacz:svd", "tacz:762x54", "SEMI", 0, false),
        new Gun("tacz:fn_evolys", "tacz:308", "AUTO", 0, false),
        new Gun("tacz:m249", "tacz:556x45", "AUTO", 0, false),
        new Gun("tacz:minigun", "tacz:308", "AUTO", 0, false),
        new Gun("tacz:pkm", "tacz:762x54", "AUTO", 0, false),
        new Gun("tacz:rpk", "tacz:762x39", "AUTO", 0, false),
        new Gun("tacz:m320", "tacz:40mm", "SEMI", 0, false),
        new Gun("tacz:rpg7", "tacz:rpg_rocket", "SEMI", 0, false)
    );

    private static final List<String> MELEE = List.of("minecraft:wooden_sword", "minecraft:stone_sword",
        "minecraft:iron_sword", "minecraft:golden_sword");

    private static final List<Gun> ALL_GUNS = Stream.concat(DEFAULT_GUNS.stream(), chargeIntoBattle().stream()).toList();
    static final Map<String, Gun> GUNS = ALL_GUNS.stream()
        .collect(Collectors.toUnmodifiableMap(Gun::id, Function.identity()));
    static final List<String> WEAPONS = Stream.concat(ALL_GUNS.stream().map(Gun::id), MELEE.stream()).toList();
    static final List<String> AMMOS = ALL_GUNS.stream().map(Gun::ammo).distinct().toList();

    private static List<Gun> chargeIntoBattle() {
        try (var input = ArenaLootCatalog.class.getResourceAsStream("/mcmap-cibr-catalog.json");
                var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            var guns = new ArrayList<Gun>();
            for (var element : JsonParser.parseReader(reader).getAsJsonArray()) {
                var row = element.getAsJsonObject();
                guns.add(new Gun(row.get("id").getAsString(), row.get("ammoId").getAsString(),
                    row.get("fireMode").getAsString(), "SABC".indexOf(row.get("rank").getAsString()),
                    row.get("pistol").getAsBoolean(), row.get("weight").getAsInt()));
            }
            return guns;
        } catch (IOException error) {
            throw new IllegalStateException("Could not read the CIB:R gun catalog", error);
        }
    }

    private ArenaLootCatalog() {}
}
