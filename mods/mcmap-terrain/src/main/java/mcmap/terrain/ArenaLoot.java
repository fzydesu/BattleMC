package mcmap.terrain;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.registries.ForgeRegistries;

final class ArenaLoot extends SavedData {
    private static final int[] CHEST_CATEGORIES = {10, 20, 15, 20, 5, 30};
    private static final List<List<Item>> CHEST_ARMOR = List.of(
        List.of(Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS),
        List.of(Items.CHAINMAIL_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.CHAINMAIL_BOOTS),
        List.of(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS),
        List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS));
    private static final List<String> MEDICAL = List.of("lrtactical:blood_pack", "ciblr:stimshot_health", "ciblr:stimshot_speed",
        "ciblr:stimshot_steelbody", "ciblr:stimshot_abyssaleye");
    private static final List<String> MELEE = List.of("ciblr:191_bayonet", "ciblr:81_bayonet",
        "ciblr:95_bayonet", "ciblr:batons", "ciblr:katana");
    private static final List<String> THROWABLES = List.of("lrtactical:flash_grenade", "lrtactical:m67", "lrtactical:smoke_grenade");
    static final int MAX_WEIGHT = 1_000_000;
    static final String BUNDLE_ROUNDS_TAG = "McmapBundleRounds";
    static final List<String> ATTACHMENTS = List.of("tacz:sight_srs_02", "tacz:scope_hamr",
        "tacz:scope_acog_ta31", "tacz:scope_lpvo_1_6", "tacz:grip_vertical_military");
    private static final int[] ATTACHMENT_WEIGHTS = {30, 25, 20, 15, 10};

    private double dropPercent = 78;
    private int[] categories = {34, 32, 9, 11, 5, 9};
    private int[] tiers = {7, 21, 37, 35};
    private final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<>();
    private final Map<String, Integer> itemWeights = new LinkedHashMap<>();
    private final Map<String, Integer> itemRanks = new LinkedHashMap<>();
    private Map<String, TaczMagazines.Magazine> ammoPool;
    private List<String> weaponPool;

    static ArenaLoot get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
            ArenaLoot::load, ArenaLoot::new, "mcmap_loot");
    }

    ArenaLoot withProfile(LootProfile profile) {
        var copy = load(save(new CompoundTag()));
        if (profile != null) {
            if (profile.dropPercent() != null && dropPercent != 0) copy.dropPercent = profile.dropPercent();
            if (profile.categories() != null) copy.categories = profile.categories().stream().mapToInt(i -> i).toArray();
            if (profile.tiers() != null) copy.tiers = profile.tiers().stream().mapToInt(i -> i).toArray();
            copy.itemWeights.putAll(profile.itemWeights());
        }
        return copy;
    }

    List<ItemStack> starter(RandomSource random) {
        var contents = new ArrayList<ItemStack>();
        var item = weaponStack(chooseWeapon(random, List.copyOf(ammoPool().keySet()), this::weight));
        if (item.isEmpty()) item = new ItemStack(Items.WOODEN_SWORD);
        addChestStack(contents, item);
        addChestStack(contents, pairedAmmo(item));
        return contents;
    }

    List<ItemStack> deathmatchKit(RandomSource random, String previous) {
        var pool = ammoPool();
        if (pool.isEmpty()) return starter(random);
        String id = chooseWeapon(random, List.copyOf(pool.keySet()),
            key -> pool.size() > 1 && key.equals(previous) ? 0 : weight(key));
        var gun = weaponStack(id);
        var magazine = pool.get(id);
        if (gun.isEmpty() || magazine == null) return starter(random);
        gun.getOrCreateTag().putInt("GunCurrentAmmoCount", magazine.capacity());
        var items = new ArrayList<ItemStack>();
        items.add(gun);
        addChestStack(items, ammo(magazine.ammo(), magazine.supplySize() * 2));
        return items;
    }

    double dropPercent() {
        return dropPercent;
    }

    void setDropPercent(double value) {
        dropPercent = value;
        setDirty();
    }

    int[] weights(boolean category) {
        return category ? categories : tiers;
    }

    void setWeights(boolean category, int[] weights) {
        if (category) {
            categories = weights;
        } else {
            tiers = weights;
        }
        invalidateAmmoPool();
        setDirty();
    }

    boolean knowsItem(String id) {
        return ArenaLootCatalog.WEAPONS.contains(id) || ArenaLootCatalog.AMMOS.contains(id) || ATTACHMENTS.contains(id);
    }

    int weight(String id) {
        int attachment = ATTACHMENTS.indexOf(id);
        var gun = ArenaLootCatalog.GUNS.get(id);
        int baseWeight = attachment >= 0 ? ATTACHMENT_WEIGHTS[attachment] : gun == null ? 1 : gun.defaultWeight();
        return itemWeights.getOrDefault(id, baseWeight);
    }

    void setWeight(String id, int weight) {
        itemWeights.put(id, weight);
        invalidateAmmoPool();
        setDirty();
    }

    int rank(String id) {
        var gun = ArenaLootCatalog.GUNS.get(id);
        return gun == null ? ArenaLootCatalog.MELEE_RANK : itemRanks.getOrDefault(id, gun.rank());
    }

    void setRank(String id, int rank) {
        itemRanks.put(id, rank);
        invalidateAmmoPool();
        setDirty();
    }

    ItemStack roll(RandomSource random) {
        if (random.nextDouble() * 100 >= dropPercent) {
            return ItemStack.EMPTY;
        }
        return rollCategory(random, categories);
    }

    private ItemStack rollCategory(RandomSource random, int[] weights) {
        var supplies = weights[1] > 0 ? ammoPool() : Map.<String, TaczMagazines.Magazine>of();
        return switch (pick(random, weights.length, index -> index == 1 && supplies.isEmpty() ? 0 : weights[index])) {
            case 0 -> weaponStack(nextWeapon(random));
            case 1 -> {
                var gun = chooseWeapon(random, List.copyOf(supplies.keySet()),
                    id -> (long) weight(id) * weight(supplies.get(id).ammo()));
                var magazine = supplies.get(gun);
                yield magazine == null ? ItemStack.EMPTY : ammo(magazine.ammo(), magazine.supplySize());
            }
            case 2 -> taggedItem("tacz:attachment", "AttachmentId", choose(random, ATTACHMENTS), 1);
            case 3 -> taggedItem("lrtactical:consumable", "ConsumableId", choose(random, MEDICAL), 1);
            case 4 -> taggedItem("lrtactical:melee", "MeleeWeaponId", choose(random, MELEE), 1);
            case 5 -> taggedItem("lrtactical:throwable", "ThrowableId", choose(random, THROWABLES), 1);
            default -> ItemStack.EMPTY;
        };
    }

    private String nextWeapon(RandomSource random) {
        String id = chooseWeapon(random, weaponPool(), this::weight);
        if (id == null) return null;
        if (recent.contains(id)) {
            String other = weightedWeapon(random, weaponPool(), rank(id), key -> recent.contains(key) ? 0 : weight(key));
            if (other != null) id = other;
        }
        if (recent.size() == 3) recent.removeFirst();
        recent.addLast(id);
        return id;
    }

    private Map<String, TaczMagazines.Magazine> ammoPool() {
        if (ammoPool != null) {
            return ammoPool;
        }
        var supplies = new LinkedHashMap<String, TaczMagazines.Magazine>();
        for (String gun : weaponPool()) {
            if (!ArenaLootCatalog.GUNS.containsKey(gun) || weight(gun) == 0 || tiers[rank(gun)] == 0) {
                continue;
            }
            var magazine = TaczMagazines.find(gun);
            if (magazine != null && weight(magazine.ammo()) > 0) {
                supplies.put(gun, magazine);
            }
        }
        ammoPool = supplies;
        return ammoPool;
    }

    void invalidateAmmoPool() {
        ammoPool = null;
    }

    void refreshGunPack() {
        weaponPool = null;
        invalidateAmmoPool();
    }

    private List<String> weaponPool() {
        if (weaponPool == null) {
            weaponPool = ArenaLootCatalog.WEAPONS.stream()
                .filter(id -> ArenaLootCatalog.GUNS.containsKey(id) && TaczMagazines.isRegistered(id)).toList();
        }
        return weaponPool;
    }

    private String chooseWeapon(RandomSource random, List<String> pool, ToLongFunction<String> weights) {
        int[] available = new int[tiers.length];
        for (String id : pool) {
            if (weights.applyAsLong(id) > 0) {
                int rank = rank(id);
                available[rank] = tiers[rank];
            }
        }
        int chosenRank = pick(random, available.length, index -> available[index]);
        return weightedWeapon(random, pool, chosenRank, weights);
    }

    private String weightedWeapon(RandomSource random, List<String> pool, int rank, ToLongFunction<String> weights) {
        long total = 0;
        for (String id : pool) {
            if (rank(id) == rank) {
                total += weights.applyAsLong(id);
            }
        }
        if (total == 0) {
            return null;
        }
        long draw = Math.min(total - 1, (long) (random.nextDouble() * total));
        for (String id : pool) {
            if (rank(id) == rank && (draw -= weights.applyAsLong(id)) < 0) {
                return id;
            }
        }
        throw new IllegalStateException("Invalid weapon weights");
    }

    private static ItemStack weaponStack(String id) {
        if (id == null) {
            return ItemStack.EMPTY;
        }
        var gun = ArenaLootCatalog.GUNS.get(id);
        if (gun == null) {
            return new ItemStack(ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(id)));
        }
        ItemStack stack = taggedItem("tacz:modern_kinetic_gun", "GunId", id, 1);
        if (!stack.isEmpty()) {
            stack.getOrCreateTag().putString("GunFireMode", gun.fireMode());
            stack.getOrCreateTag().putInt("GunCurrentAmmoCount", 0);
            stack.getOrCreateTag().putBoolean("HasBulletInBarrel", false);
        }
        return stack;
    }

    static ItemStack pairedAmmo(ItemStack weapon) {
        var tag = weapon.getTag();
        if (tag == null || !tag.contains("GunId", Tag.TAG_STRING)) {
            return ItemStack.EMPTY;
        }
        var magazine = TaczMagazines.find(tag.getString("GunId"));
        if (magazine == null) {
            return ItemStack.EMPTY;
        }
        return ammo(magazine.ammo(), magazine.supplySize());
    }

    List<ItemStack> chest(RandomSource random) {
        var contents = new ArrayList<ItemStack>();
        int rolls = 1 + random.nextInt(3);
        var armor = ArenaItemConfig.chestArmor();
        int armorRoll = armor.chancePercent() > 0 && random.nextDouble() * 100 < armor.chancePercent()
            ? random.nextInt(rolls) : -1;
        for (int i = 0; i < rolls; i++) {
            ItemStack item = i == armorRoll ? chestArmor(random, armor) : rollCategory(random, CHEST_CATEGORIES);
            addChestStack(contents, item);
            addChestStack(contents, pairedAmmo(item));
        }
        return contents;
    }

    private static ItemStack chestArmor(RandomSource random, ArenaItemConfig.ChestArmor armor) {
        var weights = armor.tierWeights();
        var tier = CHEST_ARMOR.get(pick(random, weights.size(), weights::get));
        return new ItemStack(tier.get(random.nextInt(tier.size())));
    }

    private static void addChestStack(List<ItemStack> contents, ItemStack item) {
        if (item.isEmpty()) {
            return;
        }
        var tag = item.getTag();
        int count = tag != null && tag.contains(BUNDLE_ROUNDS_TAG, Tag.TAG_INT)
            ? tag.getInt(BUNDLE_ROUNDS_TAG) : item.getCount();
        item.removeTagKey(BUNDLE_ROUNDS_TAG);
        while (count > 0) {
            int size = Math.min(count, Math.min(64, item.getMaxStackSize()));
            contents.add(item.copyWithCount(size));
            count -= size;
        }
    }

    List<ItemStack> airdrop(RandomSource random) {
        var guns = new ArrayList<>(weaponPool());
        var contents = new ArrayList<ItemStack>();
        var supplies = new ArrayList<TaczMagazines.Magazine>();
        for (int count = 0; count < 2; count++) {
            String chosen = null;
            for (int rank = 0; rank < tiers.length && chosen == null; rank++) {
                chosen = weightedWeapon(random, guns, rank, this::weight);
            }
            if (chosen == null) {
                break;
            }
            guns.remove(chosen);
            contents.add(weaponStack(chosen));
            var magazine = TaczMagazines.find(chosen);
            if (magazine != null) {
                supplies.add(magazine);
            }
        }
        contents.add(new ItemStack(Items.GOLDEN_APPLE, 2));
        contents.add(new ItemStack(Items.COOKED_BEEF, 8));
        contents.add(taggedItem("lrtactical:consumable", "ConsumableId", "ciblr:stimshot_health", 1));
        contents.add(taggedItem("lrtactical:consumable", "ConsumableId", choose(random, MEDICAL), 1));
        for (var supply : supplies) {
            ItemStack ammo = taggedItem("tacz:ammo", "AmmoId", supply.ammo(), supply.supplySize());
            if (!ammo.isEmpty()) {
                int remaining = (int) Math.min(30L * 64, 3L * supply.supplySize());
                while (remaining > 0 && contents.size() < 27) {
                    int count = Math.min(remaining, Math.min(64, ammo.getMaxStackSize()));
                    contents.add(ammo.copyWithCount(count));
                    remaining -= count;
                }
            }
        }
        return contents;
    }

    private static ItemStack ammo(String id, int count) {
        // Item display entity stacks persist a signed-byte Count. Keep a larger full count in NBT.
        ItemStack display = taggedItem("tacz:ammo", "AmmoId", id, Math.min(count, 127));
        if (!display.isEmpty() && count > 127) {
            display.getOrCreateTag().putInt(BUNDLE_ROUNDS_TAG, count);
        }
        return display;
    }

    private static ItemStack taggedItem(String itemId, String key, String value, int count) {
        if (value == null) {
            return ItemStack.EMPTY;
        }
        var item = ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(itemId));
        if (item == null || item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        var stack = new ItemStack(item, count);
        stack.getOrCreateTag().putString(key, value);
        return stack;
    }

    private String choose(RandomSource random, List<String> items) {
        int index = pick(random, items.size(), i -> weight(items.get(i)));
        return index < 0 ? null : items.get(index);
    }

    private static int pick(RandomSource random, int size, ToIntFunction<Integer> weight) {
        int total = 0;
        for (int i = 0; i < size; i++) {
            total += weight.applyAsInt(i);
        }
        if (total == 0) {
            return -1;
        }
        int roll = random.nextInt(total);
        for (int i = 0; i < size; i++) {
            roll -= weight.applyAsInt(i);
            if (roll < 0) {
                return i;
            }
        }
        throw new IllegalStateException("Invalid arena loot weights");
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        root.putBoolean("BetaLoot", true);
        root.putString("Recent", String.join(",", recent));
        root.putDouble("DropPercent", dropPercent);
        root.putIntArray("Categories", categories);
        root.putIntArray("Tiers", tiers);
        CompoundTag weights = new CompoundTag();
        itemWeights.forEach(weights::putInt);
        root.put("ItemWeights", weights);
        CompoundTag ranks = new CompoundTag();
        itemRanks.forEach(ranks::putInt);
        root.put("ItemRanks", ranks);
        return root;
    }

    static ArenaLoot load(CompoundTag root) {
        var loot = new ArenaLoot();
        double drop = root.getDouble("DropPercent");
        if (root.contains("DropPercent", Tag.TAG_ANY_NUMERIC) && drop >= 0 && drop <= 100) {
            loot.dropPercent = drop;
        }
        for (boolean category : new boolean[] {true, false}) {
            int[] weights = root.getIntArray(category ? "Categories" : "Tiers");
            if (weights.length == loot.weights(category).length && Arrays.stream(weights).sum() > 0
                    && Arrays.stream(weights).allMatch(weight -> weight >= 0 && weight <= MAX_WEIGHT)) {
                loot.setWeights(category, weights);
            }
        }
        CompoundTag weights = root.getCompound("ItemWeights");
        for (String id : weights.getAllKeys()) {
            int weight = weights.getInt(id);
            if (loot.knowsItem(id) && weight >= 0 && weight <= MAX_WEIGHT) {
                loot.itemWeights.put(id, weight);
            }
        }
        CompoundTag ranks = root.getCompound("ItemRanks");
        for (String id : ranks.getAllKeys()) {
            int rank = ranks.getInt(id);
            if (ArenaLootCatalog.GUNS.containsKey(id) && rank >= 0 && rank < loot.tiers.length) {
                loot.itemRanks.put(id, rank);
            }
        }
        // Never migrate a customized profile, or apply the migration twice.
        if (!root.getBoolean("BetaLoot") && loot.dropPercent == 70
                && Arrays.equals(loot.categories, new int[]{20,55,7,5,3,10})
                && Arrays.equals(loot.tiers, new int[]{10,20,30,40})
                && loot.itemWeights.isEmpty() && loot.itemRanks.isEmpty()) {
            loot = new ArenaLoot();
            loot.setDirty();
        }
        for (String id : root.getString("Recent").split(",")) {
            if (loot.recent.size() < 3 && ArenaLootCatalog.GUNS.containsKey(id)) loot.recent.add(id);
        }
        return loot;
    }
}
