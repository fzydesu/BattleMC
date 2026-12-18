"""Build two original arenas with the Java structure encoder shared by Tide Court."""
from collections import deque
import json
import build_courtyard as model

blocks, fill, point = model.blocks, model.fill, model.point
spawns = [(5, 5), (58, 5), (58, 58), (5, 58)]
sites = [(12, 49), (51, 14)]


def base(floor, rim, line):
    blocks.clear()
    fill(0, 0, 0, 63, 1, 63, floor)
    for x in range(64):
        for z in range(64):
            if min(x, z, 63-x, 63-z) == 0:
                fill(x, 2, z, x, 4, z, rim)
                if (x+z) % 8 == 0:
                    blocks[x, 5, z] = "sea_lantern"
            elif x in (3, 60, 29, 34) or z in (3, 60, 29, 34):
                blocks[x, 1, z] = line
    for (x, z), color in zip(sites, ("orange", "light_blue")):
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                if 7 <= dx*dx+dz*dz <= 12:
                    blocks[x+dx, 1, z+dz] = color + "_concrete"
        blocks[x, 1, z] = "sea_lantern"
    for (x,z), color in zip(spawns, ("red", "yellow", "blue", "green")):
        fill(x-1, 1, z-1, x+1, 1, z+1, color + "_terracotta")


def desert():
    base("smooth_sandstone", "red_sandstone", "cut_sandstone")
    # Four vaulted caravan stops with open corners and split screens.
    for x,z in [(15,15),(48,48),(12,49),(51,14)]:
        for i in (-6,0,6):
            for j in (-6,0,6):
                if i == j == 0:
                    continue
                fill(x+i,2,z+j,x+i,7,z+j,"cut_red_sandstone")
                blocks[x+i,6,z+j] = "shroomlight"
                blocks[x+i,9,z+j] = "chiseled_sandstone"
        for dx in range(-6,7):
            fill(x+dx,8,z-6,x+dx,8,z+6,"red_terracotta" if dx%3 else "yellow_terracotta")
        fill(x-2,8,z-2,x+2,8,z+2,"air")
        for j in (-6,6):
            for i in (-4,2):
                fill(x+i,2,z+j,x+i+2,4,z+j,"sandstone")
    # Raised ziggurat with stairways on all four faces.
    for i in range(6):
        fill(24+i,2+i,24+i,39-i,2+i,39-i,"smooth_red_sandstone" if i%2 else "cut_sandstone")
    for x in (30,33):
        for z in (30,33):
            fill(x,8,z,x,11,z,"chiseled_sandstone")
            blocks[x,12,z] = "shroomlight"
    fill(29,12,29,34,12,34,"orange_terracotta")
    for p in (10, 19, 44, 53):
        for k in (27,36):
            for x,z in [(p,k),(k,p)]:
                fill(x-1,2,z-1,x+1,3,z+1,"packed_mud")
                fill(x,4,z,x,5,z,"mud_bricks")
    for x,z in [(6,33),(57,30),(32,6),(31,57)]:
        fill(x,2,z,x,9,z,"jungle_log")
        for i in range(-3,4):
            for j in range(-3,4):
                if abs(i)+abs(j)<=4:
                    blocks[x+i,10-(abs(i)+abs(j))//3,z+j]="green_terracotta"


def port():
    base("polished_deepslate","deepslate_bricks","yellow_concrete")
    # Alternating open-ended shipping containers and adjacent freight bays.
    for x,z,c in [(14,10,"cyan"),(19,19,"orange"),(8,29,"red"),(22,33,"blue"),
                  (14,42,"yellow"),(24,54,"light_blue")]:
        for a,b in [(x,z),(63-x,63-z)]:
            for i in (-2,2):
                fill(a-5,2,b+i,a+5,5,b+i,c+"_concrete")
                for j in range(-5,6,5):
                    fill(a+j,2,b+i,a+j,5,b+i,"iron_block")
            fill(a-5,6,b-2,a+5,6,b+2,c+"_terracotta")
            blocks[a,5,b]="sea_lantern"
            fill(a-2,2,b+4,a,3,b+5,"spruce_planks")
    # Crosswalk, two staircases and overhead crane.
    fill(29,7,12,34,7,51,"smooth_stone")
    for i in range(6):
        fill(30,2+i,6+i,33,2+i,6+i,"smooth_stone")
        fill(30,2+i,57-i,33,2+i,57-i,"smooth_stone")
    for z in (13,26,37,50):
        for x in (29,34):
            fill(x,2,z,x,8,z,"polished_andesite")
            blocks[x,6,z]="sea_lantern"
    for x in (20,43):
        fill(x,2,30,x+1,13,31,"yellow_concrete")
        for y in range(3,14,3):
            fill(x,y,30,x+1,y,31,"black_concrete")
    fill(16,13,30,47,14,31,"yellow_concrete")
    for x in range(17,48,4):
        blocks[x,12,30]="sea_lantern"
    for a,b in [(8,45),(55,18),(16,54),(47,9)]:
        fill(a-1,2,b-1,a+1,4,b+1,"oxidized_copper")
        blocks[a,5,b]="sea_lantern"


def build(design, identifier, number, name, origin_z, rates):
    design()
    assert all(0 <= x < 64 and 0 <= z < 64 and 0 <= y < 16 for x,y,z in blocks)
    # Check ground-level access even without climbing.
    def free(x,z):
        return 0 < x < 63 and 0 < z < 63 and all(blocks.get((x,y,z),"air")=="air" for y in (2,3))
    reachable=set()
    queue=deque([spawns[0]])
    while queue:
        x,z=queue.popleft()
        if (x,z) in reachable or not free(x,z):
            continue
        reachable.add((x,z))
        queue.extend([(x-1,z),(x+1,z),(x,z-1),(x,z+1)])
    assert all(p in reachable for p in spawns+sites)
    markers=[]
    for x in range(5,60,9):
        for z in range(5,60,9):
            if (x,z) in reachable and all((a-x)**2+(b-z)**2>9 for a,b in spawns+sites):
                markers.append(point(x,2,z))
    assert len(markers)>=22
    folder=model.ROOT.parent/identifier
    (folder/"structures").mkdir(parents=True,exist_ok=True)
    for x in range(4):
        for z in range(4):
            (folder/f"structures/{x}_0_{z}.nbt").write_bytes(model.tile(x,z))
    manifest=dict(format=1,id=identifier,number=number,name=name,author="BattleMC",version="1",
        origin=point(1472,64,origin_z),size=point(64,16,64),enabled=True,
        spawns=[point(x,2,z) for x,z in spawns],sites=[point(x,2,z) for x,z in sites],
        markers=markers,indoorPercent=0.55,outdoorPercent=0.18,
        loot=dict(dropPercent=82,categories=rates,tiers=[8,22,36,34]))
    (folder/"map.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf8")
    print(identifier,len(reachable),len(markers))


if __name__=="__main__":
    build(desert,"sand_post",8,"赤沙驿站",800,[35,30,10,11,5,9])
    build(port,"neon_dock",9,"霓虹货港",896,[40,26,9,12,5,8])
