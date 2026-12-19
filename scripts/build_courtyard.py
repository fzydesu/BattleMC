"""Build the original 160x160 Tide Court example using Java 1.20.1 structure NBT."""
from pathlib import Path
import gzip
import json
import struct
from arena_layout import street_points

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


def build():
    from collections import deque
    design()
    courtyard=blocks.copy()
    blocks.clear()
    fill(0,0,0,159,0,159,"deepslate_tiles")
    fill(0,1,0,159,1,159,"smooth_sandstone")
    for i in range(160):
        for j in (0,159):
            for x,z in [(i,j),(j,i)]:
                fill(x,2,z,x,5,z,"dark_prismarine")
                if i%8==0:
                    blocks[x,5,z]="sea_lantern"
        for j in (5,50,53,106,109,154):
            blocks[i,1,j]=blocks[j,1,i]="warped_planks"
    # Five courts separated by two promenades and four open loading piers.
    for sx,sz in [(56,56),(2,2),(110,2),(2,110),(110,110)]:
        for (x,y,z),block in courtyard.items():
            if 0<x<47 and 0<z<47:
                blocks[sx+x,y,sz+z]=block
    for u in (18,40,119,141):
        for v in (61,79,98):
            for x,z in [(u,v),(v,u)]:
                fill(x-5,1,z-5,x+5,1,z+5,"prismarine_bricks")
                for dx in (-4,4):
                    for dz in (-4,4):
                        fill(x+dx,2,z+dz,x+dx,6,z+dz,"stripped_jungle_log")
                        blocks[x+dx,6,z+dz]="sea_lantern"
                fill(x-5,7,z-5,x+5,7,z+5,"dark_prismarine")
                fill(x-3,7,z-3,x+3,7,z+3,"cyan_stained_glass")
                fill(x-2,2,z-1,x+2,3,z+1,"jungle_planks")
                fill(x-1,4,z-1,x+1,4,z+1,"moss_block")
    starts=[(6,6),(153,6),(153,153),(6,153)]
    goals=[(53,106),(106,53)]
    for (x,z),color in zip(goals,("orange","light_blue")):
        for i in range(-3,4):
            for j in range(-3,4):
                if 7<=i*i+j*j<=12:
                    blocks[x+i,1,z+j]=color+"_concrete"
        blocks[x,1,z]="sea_lantern"
    reach=set()
    q=deque([starts[0]])
    while q:
        x,z=q.popleft()
        if (x,z) in reach or not (0<x<159 and 0<z<159):
            continue
        if any(blocks.get((x,y,z),"air")!="air" for y in (2,3)):
            continue
        reach.add((x,z))
        q.extend([(x-1,z),(x+1,z),(x,z-1),(x,z+1)])
    assert all(p in reach for p in starts+goals)
    (ROOT / "structures").mkdir(parents=True,exist_ok=True)
    for tx in range(10):
        for tz in range(10):
            (ROOT / f"structures/{tx}_0_{tz}.nbt").write_bytes(tile(tx,tz))
    manifest=dict(format=1,id="tide_court",number=7,name="潮汐庭院",author="BattleMC",
                  version="2",origin=point(1408,64,800),size=point(160,16,160),
                  spawns=[point(x,2,z) for x,z in starts],markers=[point(x,2,z) for x,z in street_points(reach,starts+goals)],
                  indoorPercent=0,outdoorPercent=0,enabled=True,sites=[point(x,2,z) for x,z in goals],
                  loot=dict(dropPercent=85,categories=[38,26,8,13,5,10],tiers=[8,22,35,35]))
    (ROOT/"map.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf8")


if __name__=="__main__":
    build()
