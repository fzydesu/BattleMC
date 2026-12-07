package mcmap.terrain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.saveddata.SavedData;

final class ArenaRoundDrops extends SavedData {
    private static final String DROP_EPOCH = "McmapDropEpoch";

    private final Map<ArenaTerrain.Bounds, Long> cleanups = new HashMap<>();
    private final Set<ItemEntity> liveItems = Collections.newSetFromMap(new WeakHashMap<>());
    private long epoch;

    static ArenaRoundDrops get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(ArenaRoundDrops::load, ArenaRoundDrops::new, "mcmap_round_drops");
    }

    void clear(ServerLevel level, ArenaTerrain.Bounds arena, BlockPos lobby, int radius) {
        var lobbyBounds = new ArenaTerrain.Bounds(lobby.getX() - radius, lobby.getZ() - radius,
            lobby.getX() + radius, lobby.getZ() + radius);
        long cutoff = ++epoch;
        cleanups.put(arena, cutoff);
        cleanups.put(lobbyBounds, cutoff);
        setDirty();
        // Join events include chunks not yet visible in the level's lookup. Discard can fire entity callbacks.
        for (ItemEntity item : new ArrayList<>(liveItems)) {
            if (item.isRemoved() || item.level() != level) {
                liveItems.remove(item);
            } else if (arena.contains(item.blockPosition()) || lobbyBounds.contains(item.blockPosition())) {
                liveItems.remove(item);
                item.discard();
            }
        }
    }

    boolean allowJoin(ItemEntity item, boolean loadedFromDisk) {
        var data = item.getPersistentData();
        if (loadedFromDisk) {
            long itemEpoch = data.getLong(DROP_EPOCH);
            // Old or untagged drops in unloaded chunks are removed when the chunk loads.
            for (var cleanup : cleanups.entrySet()) {
                if (itemEpoch < cleanup.getValue() && cleanup.getKey().contains(item.blockPosition())) {
                    return false;
                }
            }
        }
        if (!loadedFromDisk || !data.contains(DROP_EPOCH, Tag.TAG_LONG)) {
            data.putLong(DROP_EPOCH, epoch);
        }
        liveItems.add(item);
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        root.putLong("Epoch", epoch);
        var areas = new ListTag();
        cleanups.forEach((bounds, cutoff) -> {
            var row = new CompoundTag();
            row.putIntArray("Bounds", new int[]{bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ()});
            row.putLong("Cutoff", cutoff);
            areas.add(row);
        });
        root.put("Areas", areas);
        return root;
    }

    private static ArenaRoundDrops load(CompoundTag root) {
        var drops = new ArenaRoundDrops();
        drops.epoch = root.getLong("Epoch");
        for (Tag tag : root.getList("Areas", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            int[] bounds = row.getIntArray("Bounds");
            if (bounds.length == 4) {
                drops.cleanups.put(new ArenaTerrain.Bounds(bounds[0], bounds[1], bounds[2], bounds[3]), row.getLong("Cutoff"));
            }
        }
        return drops;
    }
}
