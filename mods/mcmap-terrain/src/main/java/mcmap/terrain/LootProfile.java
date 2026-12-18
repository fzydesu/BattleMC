package mcmap.terrain;

import java.util.List;
import java.util.Map;

/** Optional per-map overrides. Missing fields inherit the world settings when loading the map. */
record LootProfile(Double dropPercent, List<Integer> categories, List<Integer> tiers,
                   Map<String, Integer> itemWeights) {
    LootProfile {
        if (dropPercent != null && (!Double.isFinite(dropPercent) || dropPercent < 0 || dropPercent > 100)) {
            throw new IllegalArgumentException("地图出货率需在 0–100 之间");
        }
        categories = validate(categories, 6);
        tiers = validate(tiers, 4);
        itemWeights = itemWeights == null ? Map.of() : Map.copyOf(itemWeights);
        var catalog = new ArenaLoot();
        itemWeights.forEach((key, value) -> {
            if (!catalog.knowsItem(key) || value < 0 || value > ArenaLoot.MAX_WEIGHT) {
                throw new IllegalArgumentException("地图物资权重无效 " + key);
            }
        });
    }

    private static List<Integer> validate(List<Integer> weights, int count) {
        if (weights == null) return null;
        if (weights.size() != count || weights.stream().anyMatch(v -> v < 0 || v > ArenaLoot.MAX_WEIGHT)
                || weights.stream().noneMatch(v -> v > 0)) throw new IllegalArgumentException("地图物资分类或档位无效");
        return List.copyOf(weights);
    }
}
