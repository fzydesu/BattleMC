package mcmap.terrain;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;

/** All file names are derived from validated IDs and integer offsets. One registry per world. */
final class MapRegistry {
    private final Path root;
    private final Map<Integer, MapDefinition> byNumber = new TreeMap<>();

    MapRegistry(ServerLevel level) {
        root = level.getServer().getWorldPath(LevelResource.ROOT).resolve("battlemc/maps").normalize();
    }

    Path folder(String id) {
        MapDefinition.checkId(id);
        return root.resolve(id);
    }

    MapDefinition get(int number) { return byNumber.get(number); }

    MapDefinition find(String id) {
        return byNumber.values().stream().filter(map -> map.id().equals(id)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("未注册的地图 " + id));
    }

    List<MapDefinition> enabled() {
        return byNumber.values().stream().filter(MapDefinition::enabled).toList();
    }

    void reload(ServerLevel level) throws IOException {
        Files.createDirectories(root);
        var discovered = new TreeMap<Integer, MapDefinition>();
        try (var dirs = Files.list(root)) {
            for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
                Path manifest = dir.resolve("map.json");
                if (!Files.exists(manifest) || dir.getFileName().toString().startsWith(".")) continue;
                if (Files.isSymbolicLink(dir) || Files.isSymbolicLink(manifest)
                        || Files.size(manifest) > 1048576) throw new IOException("无效的地图目录 " + dir.getFileName());
                var map = MapDefinition.JSON.fromJson(Files.readString(manifest), MapDefinition.class);
                if (map == null || !dir.equals(folder(map.id())) || discovered.putIfAbsent(map.number(), map) != null) {
                    throw new IOException("目录与 ID 不一致或编号重复 " + dir.getFileName());
                }
                if (map.enabled()) map.checkWorld(level);
            }
        }
        byNumber.clear();
        byNumber.putAll(discovered);
    }

    Path staging(MapDefinition map) throws IOException {
        if (Files.exists(folder(map.id())) || get(map.number()) != null) throw new IOException("ID 或编号已存在");
        Path temp = Files.createTempDirectory(root, ".export-");
        Files.createDirectory(temp.resolve("structures"));
        return temp;
    }

    void publish(Path temp, MapDefinition map) throws IOException {
        Files.writeString(temp.resolve("map.json"), MapDefinition.JSON.toJson(map));
        Files.move(temp, folder(map.id()));
        byNumber.put(map.number(), map);
    }

    static void capture(ServerLevel level, Path temp, MapDefinition.Tile tile) throws IOException {
        var template = new StructureTemplate();
        template.fillFromWorld(level, tile.start(), tile.size(), false, null);
        NbtIo.writeCompressed(template.save(new CompoundTag()), temp.resolve("structures").resolve(tile.file()).toFile());
    }

    record CheckedTile(StructureTemplate template, String hash, long nbtBytes, ColumnTile column) {}

    CheckedTile read(ServerLevel level, MapDefinition map, MapDefinition.Tile tile, CheckedTile cached) throws IOException {
        Path dir = folder(map.id()).resolve("structures");
        Path file = dir.resolve(tile.file());
        if (Files.isSymbolicLink(dir.getParent()) || Files.isSymbolicLink(dir) || Files.isSymbolicLink(file)
                || !Files.isRegularFile(file) || Files.size(file) > 8388608) throw new IOException("缺少或无效 " + file);
        byte[] bytes = Files.readAllBytes(file);
        String hash;
        try {
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        if (cached != null) {
            if (!cached.hash().equals(hash)) throw new IOException("校验后结构有变化 " + tile.file());
            return cached;
        }
        CompoundTag tag;
        var budget = new NbtAccounter(32L * 1024 * 1024);
        try (var input = new DataInputStream(new GZIPInputStream(new java.io.ByteArrayInputStream(bytes)))) {
            tag = NbtIo.read(input, budget);
        }
        var blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
        var palette = tag.getList("palette", Tag.TAG_COMPOUND);
        var size = tile.size();
        int volume = size.getX() * size.getY() * size.getZ();
        if (map.format()==2) {
            var column = ColumnTile.decode(level, tile, tag);
            return new CheckedTile(null, hash, budget.getUsage(), column);
        }
        if (tag.contains("palettes") || palette.isEmpty() || blocks.size() != volume) {
            throw new IOException("结构需为单调色板且必须包含空气 " + tile.file());
        }
        var lookup = level.registryAccess().registryOrThrow(Registries.BLOCK);
        for (int i = 0; i < palette.size(); i++) {
            var key = ResourceLocation.tryParse(palette.getCompound(i).getString("Name"));
            if (key == null || !lookup.containsKey(key)) throw new IOException("未知方块 " + key);
        }
        var seen = new BitSet(volume);
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.getCompound(i);
            var pos = block.getList("pos", Tag.TAG_INT);
            int x = pos.getInt(0), y = pos.getInt(1), z = pos.getInt(2), state = block.getInt("state");
            int offset = (y * size.getZ() + z) * size.getX() + x;
            if (pos.size() != 3 || x < 0 || x >= size.getX() || y < 0 || y >= size.getY()
                    || z < 0 || z >= size.getZ() || !block.contains("state", Tag.TAG_INT)
                    || state < 0 || state >= palette.size() || seen.get(offset)) {
                throw new IOException("结构坐标或方块索引无效 " + tile.file());
            }
            seen.set(offset);
        }
        tag.remove("entities");
        var template = new StructureTemplate();
        template.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), tag);
        if (!template.getSize().equals(size)) throw new IOException("结构尺寸不符 " + tile.file());
        return new CheckedTile(template, hash, budget.getUsage(), null);
    }

    // Runtime-only processor. Containers and other block entities must replay their NBT,
    // even when their block state is already identical.
    private static final class Difference extends StructureProcessor {
        int writes;

        @Override
        public StructureBlockInfo process(LevelReader world, BlockPos origin, BlockPos pivot,
                StructureBlockInfo original, StructureBlockInfo block, StructurePlaceSettings settings,
                StructureTemplate template) {
            var current = world.getBlockState(block.pos());
            if (current == block.state() && !current.hasBlockEntity() && block.nbt() == null) return null;
            if (current.hasBlockEntity() && world.getBlockEntity(block.pos()) instanceof net.minecraft.world.Container c) {
                c.clearContent();
            }
            writes++;
            return block;
        }

        @Override
        protected StructureProcessorType<?> getType() {
            throw new UnsupportedOperationException("Runtime-only map comparison");
        }
    }

    static int place(ServerLevel level, MapDefinition.Tile tile, CheckedTile checked) throws IOException {
        var difference = new Difference();
        var options = new StructurePlaceSettings().setIgnoreEntities(true).setKeepLiquids(false)
            .setKnownShape(true).addProcessor(difference);
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
        if (checked.column()!=null) return checked.column().place(level, tile, flags);
        if (!checked.template().placeInWorld(level, tile.start(), tile.start(), options, level.getRandom(), flags)) {
            throw new IOException("结构放置失败 " + tile.file());
        }
        return difference.writes;
    }
}
