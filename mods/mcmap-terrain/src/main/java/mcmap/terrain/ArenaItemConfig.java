package mcmap.terrain;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;

public final class ArenaItemConfig {
    private static final String FILE_NAME = "mcmap-items.json";
    private static final ResourceLocation PROBE = ResourceLocation.tryBuild("mcmap_terrain", "config_probe");
    private static final Set<String> DIRECTORIES = Set.of("index/consumable", "index/throwable", "index/melee",
        "data/guns", "index/guns", "index/ammo", "data/attachments", "index/attachments");
    private static final String CHEST_ARMOR = "chest_armor";
    private static final List<String> ARMOR_TIERS = List.of("leather", "chainmail", "iron", "diamond");
    private static final ChestArmor DEFAULT_ARMOR = new ChestArmor(25, List.of(45, 30, 20, 5));
    private static volatile Settings settings = new Settings(new JsonObject(), DEFAULT_ARMOR);

    record ChestArmor(double chancePercent, List<Integer> tierWeights) {}

    private record Settings(JsonObject overrides, ChestArmor chestArmor) {}

    private ArenaItemConfig() {}

    static ChestArmor chestArmor() {
        return settings.chestArmor();
    }

    static void load() {
        var file = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        try {
            if (Files.notExists(file)) {
                try (var bundled = ArenaItemConfig.class.getResourceAsStream("/" + FILE_NAME)) {
                    if (bundled == null) throw new IOException("Missing bundled " + FILE_NAME);
                    Files.createDirectories(file.getParent());
                    Files.copy(bundled, file);
                }
            }
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                var next = JsonParser.parseReader(reader).getAsJsonObject();
                var chestArmor = readChestArmor(next.getAsJsonObject(CHEST_ARMOR));
                for (var group : next.entrySet()) {
                    if (group.getKey().equals(CHEST_ARMOR)) continue;
                    if (!DIRECTORIES.contains(group.getKey()) || !group.getValue().isJsonObject()) {
                        throw new IllegalArgumentException("Unknown or invalid section: " + group.getKey());
                    }
                    for (var patch : group.getValue().getAsJsonObject().entrySet()) {
                        if (ResourceLocation.tryParse(patch.getKey()) == null || !patch.getValue().isJsonObject()) {
                            throw new IllegalArgumentException("Invalid item: " + patch.getKey());
                        }
                    }
                }
                settings = new Settings(next, chestArmor);
            }
        } catch (IOException | RuntimeException error) {
            TerrainMod.LOGGER.warn("Could not load {}; retaining previous item settings", file, error);
        }
    }

    private static ChestArmor readChestArmor(JsonObject armor) {
        if (armor == null) return DEFAULT_ARMOR;
        var chance = armor.get("chance_percent");
        double rate = chance == null ? DEFAULT_ARMOR.chancePercent() : chance.getAsDouble();
        if (!Double.isFinite(rate) || rate < 0 || rate > 100) {
            throw new IllegalArgumentException("chest_armor.chance_percent must be between 0 and 100");
        }
        var weights = armor.getAsJsonObject("tier_weights");
        if (weights == null) return new ChestArmor(rate, DEFAULT_ARMOR.tierWeights());
        if (!ARMOR_TIERS.containsAll(weights.keySet())) {
            throw new IllegalArgumentException("Unknown chest_armor tier");
        }
        var configured = new ArrayList<>(DEFAULT_ARMOR.tierWeights());
        for (int i = 0; i < ARMOR_TIERS.size(); i++) {
            var value = weights.get(ARMOR_TIERS.get(i));
            if (value == null) continue;
            double weight = value.getAsDouble();
            if (weight != (int) weight || weight < 0 || weight > ArenaLoot.MAX_WEIGHT) {
                throw new IllegalArgumentException("Chest armor weights must be nonnegative integers up to " + ArenaLoot.MAX_WEIGHT);
            }
            configured.set(i, (int) weight);
        }
        if (configured.stream().noneMatch(weight -> weight > 0) && rate > 0) {
            throw new IllegalArgumentException("Chest armor requires at least one positive tier weight when enabled");
        }
        return new ChestArmor(rate, List.copyOf(configured));
    }

    public static void apply(FileToIdConverter converter, Map<ResourceLocation, JsonElement> data) {
        String probePath = converter.idToFile(PROBE).getPath();
        int separator = probePath.lastIndexOf('/');
        if (separator < 0 || !probePath.endsWith(".json")) return;
        var declarations = settings.overrides().getAsJsonObject(probePath.substring(0, separator));
        if (declarations == null) return;
        for (var patch : declarations.entrySet()) {
            var id = ResourceLocation.tryParse(patch.getKey());
            var original = data.get(id);
            if (original != null && original.isJsonObject() && !patch.getValue().getAsJsonObject().entrySet().isEmpty()) {
                var updated = original.getAsJsonObject().deepCopy();
                try {
                    merge(updated, patch.getValue().getAsJsonObject());
                    data.put(id, updated);
                } catch (IllegalArgumentException error) {
                    TerrainMod.LOGGER.warn("Ignoring invalid item override for {}: {}", id, error.getMessage());
                }
            }
        }
    }

    private static void merge(JsonObject target, JsonObject patch) {
        for (var field : patch.entrySet()) {
            var before = target.get(field.getKey());
            var after = field.getValue();
            if (before == null || before.isJsonNull()) {
                target.add(field.getKey(), after.deepCopy());
            } else if (before.isJsonObject() && after.isJsonObject()) {
                merge(before.getAsJsonObject(), after.getAsJsonObject());
            } else if ((before.isJsonArray() && after.isJsonArray()) || samePrimitiveType(before, after)) {
                target.add(field.getKey(), after.deepCopy());
            } else {
                throw new IllegalArgumentException("Wrong JSON type for " + field.getKey());
            }
        }
    }

    private static boolean samePrimitiveType(JsonElement before, JsonElement after) {
        if (!before.isJsonPrimitive() || !after.isJsonPrimitive()) return false;
        var oldValue = before.getAsJsonPrimitive();
        var newValue = after.getAsJsonPrimitive();
        return oldValue.isBoolean() == newValue.isBoolean() && oldValue.isNumber() == newValue.isNumber();
    }
}
