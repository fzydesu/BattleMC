package mcmap.terrain;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;

/** The tile grid is derived from size, so manifests cannot reference arbitrary files. */
record MapDefinition(int format, String id, int number, String name, String author, String version,
                     Point origin, Point size, List<Point> spawns, List<Point> markers,
                     Double indoorPercent, Double outdoorPercent, boolean enabled, LootProfile loot, List<Point> sites) {
    MapDefinition(int format, String id, int number, String name, String author, String version,
                  Point origin, Point size, List<Point> spawns, List<Point> markers,
                  Double indoorPercent, Double outdoorPercent, boolean enabled) {
        this(format, id, number, name, author, version, origin, size, spawns, markers,
            indoorPercent, outdoorPercent, enabled, null, List.of());
    }

    static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    static final int EDGE = 16;
    static final int MAX_TILES = 16384;

    record Point(int x, int y, int z) {
        static Point from(BlockPos p) { return new Point(p.getX(), p.getY(), p.getZ()); }
        BlockPos pos() { return new BlockPos(x, y, z); }
    }

    record Tile(int index, BlockPos start, Vec3i size, String file) {}

    static void checkId(String id) {
        if (id == null || !id.matches("[a-z][a-z0-9_-]{0,39}") || id.matches("[a-f]|con|prn|aux|nul|com[0-9]|lpt[0-9]")) {
            throw new IllegalArgumentException("地图 ID 使用小写字母开头的英文、数字、_ 或 -，a–f 为保留名");
        }
    }

    MapDefinition {
        checkId(id);
        if ((format != 1 && format != 2) || number < 7 || number > 999999 || name == null || name.isBlank()
                || name.length() > 48 || origin == null || size == null) {
            throw new IllegalArgumentException("请检查 format、number、name、origin 和 size");
        }
        if (size.x < 1 || size.y < 1 || size.z < 1 || size.x > 2048 || size.z > 2048 || size.y > 384
                || count(size.x) * count(size.y) * count(size.z) > MAX_TILES
                || Math.abs((long) origin.x) > 29999984 || Math.abs((long) origin.z) > 29999984
                || Math.abs((long) origin.y) > 2048) throw new IllegalArgumentException("地图尺寸或位置超出范围");
        spawns = checkedPoints(spawns, size, 64);
        markers = checkedPoints(markers, size, 4096);
        sites = checkedPoints(sites, size, 2);
        checkRate(indoorPercent);
        checkRate(outdoorPercent);
    }

    private static List<Point> checkedPoints(List<Point> points, Point size, int max) {
        if (points == null) return List.of();
        Set<Point> distinct = new HashSet<>();
        for (Point p : points) {
            if (p.x < 0 || p.y < 0 || p.z < 0 || p.x >= size.x || p.y >= size.y || p.z >= size.z
                    || !distinct.add(p) || distinct.size() > max) {
                throw new IllegalArgumentException("点位越界、重复或过多");
            }
        }
        return List.copyOf(points);
    }

    private static void checkRate(Double rate) {
        if (rate != null && (!Double.isFinite(rate) || rate < 0 || rate > 100)) {
            throw new IllegalArgumentException("布点百分比必须在 0–100 之间");
        }
    }

    BlockPos end() { return origin.pos().offset(size.x - 1, size.y - 1, size.z - 1); }
    BlockPos absolute(Point p) { return origin.pos().offset(p.pos()); }

    void checkWorld(ServerLevel level) {
        BlockPos min = origin.pos(), max = end();
        if (!level.isInWorldBounds(min) || !level.isInWorldBounds(max)
                || !level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)) {
            throw new IllegalArgumentException("模板超出世界边界或建筑高度");
        }
        for (var p : List.of(ArenaLobby.START_SIGN, level.getSharedSpawnPos())) {
            if (min.getX() <= p.getX() + 32 && max.getX() >= p.getX() - 32
                    && min.getZ() <= p.getZ() + 32 && max.getZ() >= p.getZ() - 32) {
                throw new IllegalArgumentException("模板与大厅或世界出生点保护范围重叠");
            }
        }
    }

    private static int count(int n) { return (n + EDGE - 1) / EDGE; }
    // Format 2 stores an entire vertical column in each tile, including air.
    int tileCount() { return count(size.x) * (format==2 ? 1 : count(size.y)) * count(size.z); }

    int index(BlockPos absolute) {
        var p = absolute.subtract(origin.pos());
        int x = p.getX(), y = p.getY(), z = p.getZ();
        if (x < 0 || y < 0 || z < 0 || x >= size.x || y >= size.y || z >= size.z) return -1;
        return x / EDGE + count(size.x) * (z / EDGE + count(size.z) * (format==2 ? 0 : y / EDGE));
    }

    Tile tile(int index) {
        if (index < 0 || index >= tileCount()) throw new IllegalArgumentException("无效的结构编号 " + index);
        int x = index % count(size.x), z = index / count(size.x) % count(size.z);
        int y = index / count(size.x) / count(size.z);
        Vec3i extent = new Vec3i(Math.min(EDGE, size.x - x * EDGE),
            format==2 ? size.y : Math.min(EDGE, size.y - y * EDGE), Math.min(EDGE, size.z - z * EDGE));
        return new Tile(index, origin.pos().offset(x * EDGE, y * EDGE, z * EDGE), extent,
            x + "_" + y + "_" + z + ".nbt");
    }
}
