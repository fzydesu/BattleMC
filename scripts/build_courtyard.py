"""Build the original 48x48 Tide Court example using Java 1.20.1 structure NBT."""
from pathlib import Path
import gzip
import json
import struct

ROOT = Path(__file__).resolve().parents[1] / "examples/tide_court"
blocks = {}
spawns, markers = [], []


def fill(x1, y1, z1, x2, y2, z2, name):
    for x in range(x1, x2 + 1):
        for y in range(y1, y2 + 1):
            for z in range(z1, z2 + 1):
                blocks[x, y, z] = name


def point(x, y, z):
    return dict(x=x, y=y, z=z)


def design():
    # A tiled quay over the sea, with four vaulted pavilions around a blue mosaic.
    fill(0, 0, 0, 47, 1, 47, "deepslate_tiles")
    fill(1, 1, 1, 46, 1, 46, "smooth_sandstone")
    for x in range(48):
        for z in range(48):
            distance = ((x - 23.5) ** 2 + (z - 23.5) ** 2) ** .5
            edge = min(x, z, 47 - x, 47 - z)
            if edge == 0:
                blocks[x, 2, z] = "cut_sandstone"
            if edge in (1, 4) or x in (20, 27) or z in (20, 27):
                blocks[x, 1, z] = "warped_planks"
            if 8 < distance <= 10:
                blocks[x, 1, z] = "prismarine_bricks"
            if distance <= 6:
                blocks[x, 1, z] = "dark_prismarine"
                blocks[x, 2, z] = "polished_diorite" if distance > 5 else "blue_stained_glass"
                if (x + z) % 4 == 0:
                    blocks[x, 1, z] = "sea_lantern"
    for r in range(3):
        fill(21+r, 3+r, 21+r, 26-r, 3+r, 26-r, ["prismarine_bricks", "quartz_bricks", "sea_lantern"][r])
    for x, z, color in [(11, 11, "orange"), (36, 11, "cyan"), (36, 36, "red"), (11, 36, "yellow")]:
        fill(x-5, 1, z-5, x+5, 1, z+5, "jungle_planks")
        for dx in (-5, 5):
            for dz in (-5, 5):
                fill(x+dx, 2, z+dz, x+dx, 6, z+dz, "stripped_spruce_log")
                blocks[x+dx, 6, z+dz] = "sea_lantern"
                blocks[x+dx, 3, z+dz] = color + "_terracotta"
            fill(x+dx, 2, z-2, x+dx, 3, z+2, "cut_sandstone")
            fill(x-2, 2, z+dx, x+2, 3, z+dx, "cut_sandstone")
            fill(x+dx, 4, z-1, x+dx, 4, z+1, color + "_concrete")
            fill(x-1, 4, z+dx, x+1, 4, z+dx, color + "_concrete")
        for y, radius, material in [(7, 6, "dark_prismarine"), (8, 5, color+"_terracotta"),
                                    (9, 4, "cut_sandstone"), (10, 3, "dark_prismarine")]:
            fill(x-radius, y, z-radius, x+radius, y, z+radius, material)
            fill(x-radius+1, y, z-radius+1, x+radius-1, y, z+radius-1, "air")
        fill(x-2, 10, z-2, x+2, 10, z+2, "light_blue_stained_glass")
        fill(x-1, 11, z-1, x+1, 11, z+1, "sea_lantern")
        blocks[x, 12, z] = "gold_block"
        for dx, dz in [(0, 0), (-3, 3), (3, -3)]:
            markers.append(point(x+dx, 2, z+dz))
    for x, z in [(3, 3), (44, 3), (44, 44), (3, 44)]:
        spawns.append(point(x, 2, z))
    for x, z in [(11, 23), (36, 24), (23, 36), (24, 11)]:
        fill(x-2, 2, z-2, x+2, 2, z+2, "bricks")
        fill(x-1, 2, z-1, x+1, 2, z+1, "moss_block")
        fill(x, 3, z, x, 7, z, "stripped_oak_log")
        for y, radius in [(6, 2), (7, 3), (8, 2), (9, 1)]:
            fill(x-radius, y, z-radius, x+radius, y, z+radius, "green_wool" if y < 8 else "lime_terracotta")
        for dx, dz in [(3, 0), (0, -3)]:
            markers.append(point(x+dx, 2, z+dz))
    for i in (1, 46):
        for k in (1, 19, 28, 46):
            for x, z in [(i, k), (k, i)]:
                fill(x, 2, z, x, 5, z, "dark_prismarine")
                blocks[x, 5, z] = "sea_lantern"
                blocks[x, 6, z] = "cut_sandstone"


def string(value):
    data = value.encode("ascii")
    return struct.pack(">H", len(data)) + data


def vector(name, xyz):
    return b"\x09" + string(name) + struct.pack(">biiii", 3, 3, *xyz)


def compounds(name, rows):
    return b"\x09" + string(name) + struct.pack(">bi", 10, len(rows)) + b"".join(rows)


def tile(tx, tz):
    palette, rows = {}, []
    for y in range(16):
        for x in range(16):
            for z in range(16):
                name = blocks.get((tx*16+x, y, tz*16+z), "air")
                state = palette.setdefault(name, len(palette))
                rows.append(vector("pos", (x, y, z)) + b"\x03" + string("state") + struct.pack(">i", state) + b"\x00")
    names = [b"\x08" + string("Name") + string("minecraft:" + name) + b"\x00" for name in palette]
    data = (b"\x0a\x00\x00\x03" + string("DataVersion") + struct.pack(">i", 3465)
            + vector("size", (16, 16, 16)) + compounds("palette", names)
            + compounds("blocks", rows) + compounds("entities", []) + b"\x00")
    return gzip.compress(data, mtime=0)


if __name__ == "__main__":
    design()
    assert all(0 <= x < 48 and 0 <= z < 48 and 0 <= y < 16 for x, y, z in blocks)
    (ROOT / "structures").mkdir(parents=True, exist_ok=True)
    for tx in range(3):
        for tz in range(3):
            (ROOT / f"structures/{tx}_0_{tz}.nbt").write_bytes(tile(tx, tz))
    manifest = dict(format=1, id="tide_court", number=7, name="潮汐庭院", author="BattleMC",
                    version="1", origin=point(1408, 64, 800), size=point(48, 16, 48), spawns=spawns,
                    markers=markers, indoorPercent=1.0, outdoorPercent=0.3, enabled=True,
                    sites=[point(11, 2, 36), point(36, 2, 11)],
                    loot=dict(dropPercent=85, categories=[38, 26, 8, 13, 5, 10], tiers=[8, 22, 35, 35]))
    (ROOT / "map.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
