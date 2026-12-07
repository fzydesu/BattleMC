package mcmap.terrain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

final class ArenaChestLoot {
    static final String FILLED = "McmapChestFilled";

    private ArenaChestLoot() {}

    static boolean prepare(ServerLevel level, ArenaTerrain arena, ChestBlockEntity chest) {
        BlockPos pos = chest.getBlockPos();
        if (!arena.contains(pos) || arena.isRestoring()) {
            return false;
        }
        var halves = List.of(chest);
        var state = chest.getBlockState();
        if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
            if (!arena.contains(other) || !(level.getBlockEntity(other) instanceof ChestBlockEntity partner)) {
                return false;
            }
            halves = List.of(chest, partner);
        }
        var block = (ChestBlock) state.getBlock();
        var inventory = ChestBlock.getContainer(block, state, level, pos, false);
        if (inventory == null || halves.stream().anyMatch(half -> half.getPersistentData().getBoolean(FILLED))) {
            return true;
        }

        var random = level.getRandom();
        var contents = ArenaLoot.get(level).chest(random);
        for (var half : halves) {
            arena.capture(level, half.getBlockPos(), half.getBlockState());
            half.setLootTable(null, 0);
            half.clearContent();
            half.getPersistentData().putBoolean(FILLED, true);
            half.setChanged();
        }
        var slots = new ArrayList<Integer>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            slots.add(slot);
        }
        for (var item : contents) {
            if (slots.isEmpty()) {
                break;
            }
            inventory.setItem(slots.remove(random.nextInt(slots.size())).intValue(), item);
        }
        return true;
    }
}
