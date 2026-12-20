package mcmap.terrain;

import java.io.IOException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Packed YZX indices for static scenery. No entity payloads or commands are imported. */
record ColumnTile(BlockState[] states, int[] indices) {
    static ColumnTile decode(ServerLevel level, MapDefinition.Tile tile, CompoundTag tag) throws IOException {
        var palette = tag.getList("palette", Tag.TAG_COMPOUND);
        var size = tile.size();
        var indices = tag.getIntArray("indices");
        if (tag.getInt("width")!=size.getX() || tag.getInt("depth")!=size.getZ()
                || tag.getInt("height")!=size.getY() || indices.length!=size.getX()*size.getY()*size.getZ()
                || palette.isEmpty() || palette.size()>4096)
            throw new IOException("地图列尺寸或调色板无效 " + tile.file());
        var registry = level.registryAccess().lookupOrThrow(Registries.BLOCK);
        var states = new BlockState[palette.size()];
        for (int i=0;i<states.length;i++) {
            var entry = palette.getCompound(i);
            var key = ResourceLocation.tryParse(entry.getString("Name"));
            if (key==null || !level.registryAccess().registryOrThrow(Registries.BLOCK).containsKey(key))
                throw new IOException("未知方块 " + key);
            var state = NbtUtils.readBlockState(registry,entry);
            if (state.hasBlockEntity()) throw new IOException("静态地图不支持方块实体 " + key);
            states[i] = state;
        }
        for (int index : indices) if (index<0 || index>=states.length)
            throw new IOException("无效地图方块索引 " + tile.file());
        return new ColumnTile(states,indices);
    }

    int place(ServerLevel level, MapDefinition.Tile tile, int flags) throws IOException {
        var start = tile.start();
        var size = tile.size();
        var pos = new BlockPos.MutableBlockPos();
        int offset=0, writes=0;
        for (int y=0;y<size.getY();y++) for (int z=0;z<size.getZ();z++) for (int x=0;x<size.getX();x++) {
            pos.setWithOffset(start,x,y,z);
            var desired = states[indices[offset++]];
            var existing = level.getBlockState(pos);
            if (existing==desired) continue;
            if (existing.hasBlockEntity() && level.getBlockEntity(pos) instanceof net.minecraft.world.Container c)
                c.clearContent();
            if (!level.setBlock(pos.immutable(),desired,flags) && level.getBlockState(pos)!=desired)
                throw new IOException("无法放置 " + pos.toShortString());
            writes++;
        }
        return writes;
    }
}
