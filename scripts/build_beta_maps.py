"""Build the two large arenas. Their central districts share the original courtyard geometry."""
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


def expand(size, dock):
    # Preserve the landmark in the centre. Replace the old outer wall with open routes.
    offset = (size - 64) // 2
    centre = {(x+offset,y,z+offset):b for (x,y,z),b in blocks.items()
              if 0 < x < 63 and 0 < z < 63 and y > 1}
    blocks.clear()
    floor, wall, post, roof, trim, accent = (
        ("polished_deepslate","deepslate_bricks","polished_basalt","cyan_concrete","iron_block","yellow_concrete")
        if dock else ("smooth_sandstone","sandstone","cut_red_sandstone","red_terracotta","cut_sandstone","orange_terracotta"))
    end = size-1
    mid = size//2
    fill(0,0,0,end,1,end,floor)
    for i in range(size):
        for k in [0,end]:
            for x,z in [(i,k),(k,i)]:
                fill(x,2,z,x,5,z,wall)
                if i%8==0:
                    fill(x,2,z,x,6,z,post)
                    blocks[x,5,z]="sea_lantern"
        for k in [5,end-5,mid-5,mid+4,offset-4,end-offset+4]:
            for x,z in [(i,k),(k,i)]:
                blocks[x,1,z]=accent if i%6<4 else trim
    blocks.update(centre)
    # Covered perimeter routes, open-sided depots with walkable roofs.
    for a in range(16, size, 32):
        for b in range(16, size, 32):
            if offset<=a<size-offset and offset<=b<size-offset:
                continue
            for x in [a-7,a+7]:
                for z in [b-6,b+6]:
                    fill(x,2,z,x,7,z,post)
                    blocks[x,6,z]="sea_lantern"
            fill(a-8,8,b-7,a+8,8,b+7,roof)
            fill(a-2,8,b-2,a+2,8,b+2,"air")
            for j in [-1,1]:
                x=a+j*7
                z=b+j*6
                fill(x,2,b-4,x,4,b-2,wall)
                fill(x,2,b+2,x,4,b+4,wall)
                fill(a-5,2,z,a-3,5,z,trim)
                fill(a+3,2,z,a+5,5,z,trim)
                fill(a-5,6,z,a+5,6,z,accent)
                for step in range(7):
                    zstep=b+j*(14-step)
                    fill(a-1,2,zstep,a+1,2+step,zstep,trim)
                    if step in (2,5):
                        blocks[a-1,3,zstep]=blocks[a+1,3,zstep]="sea_lantern"
                fill(a-6,9,z,a-3,9,z,post)
                fill(a+3,9,z,a+6,9,z,post)
            if dock:
                fill(a-4,2,b-3,a-2,4,b-1,"waxed_oxidized_copper")
                fill(a+2,2,b+1,a+4,4,b+3,"spruce_planks")
            else:
                for x,z in [(a-4,b-2),(a+4,b+2)]:
                    fill(x,2,z,x,11,z,"chiseled_sandstone")
                    blocks[x,12,z]="shroomlight"
            for x,z in [(a-10,b-4),(a+10,b+4),(a-5,b+10),(a+5,b-10)]:
                fill(x-1,2,z-1,x+1,3,z+1,"spruce_planks" if dock else "mud_bricks")
                blocks[x,4,z]=post
    # Break long lines of sight across the central approaches.
    for i in range(12,size-10,16):
        for k in [offset-2,size-offset+1]:
            for x,z in [(i,k),(k,i)]:
                fill(x-1,2,z-1,x+1,4,z+1,wall)
                blocks[x,5,z]="sea_lantern"
    starts=[(7,7),(end-7,7),(end-7,end-7),(7,end-7)]
    goals=[(offset+12,offset+49),(offset+51,offset+14)]
    for (x,z),color in zip(starts,["red","yellow","blue","green"]):
        fill(x-2,1,z-2,x+2,1,z+2,color+"_terracotta")
        fill(x-1,2,z-1,x+1,4,z+1,"air")
    for (x,z),color in zip(goals,["orange","light_blue"]):
        for i in range(-3,4):
            for j in range(-3,4):
                if 7<=i*i+j*j<=12:
                    blocks[x+i,1,z+j]=color+"_concrete"
        blocks[x,1,z]="sea_lantern"
    return starts,goals


def build(design, identifier, number, name, size, origin_x, origin_z, rates):
    design()
    spawns,sites=expand(size,design is port)
    assert all(0 <= x < size and 0 <= z < size and 0 <= y < 16 for x,y,z in blocks)
    # Check ground-level access even without climbing.
    def free(x,z):
        return 0 < x < size-1 and 0 < z < size-1 and all(blocks.get((x,y,z),"air")=="air" for y in (2,3))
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
    for x in range(7,size-5,11):
        for z in range(7,size-5,11):
            if (x,z) in reachable and all((a-x)**2+(b-z)**2>9 for a,b in spawns+sites):
                markers.append(point(x,2,z))
    assert len(markers)>=90
    folder=model.ROOT.parent/identifier
    (folder/"structures").mkdir(parents=True,exist_ok=True)
    for x in range(size//16):
        for z in range(size//16):
            (folder/f"structures/{x}_0_{z}.nbt").write_bytes(model.tile(x,z))
    manifest=dict(format=1,id=identifier,number=number,name=name,author="BattleMC",version="2",
        origin=point(origin_x,64,origin_z),size=point(size,16,size),enabled=True,
        spawns=[point(x,2,z) for x,z in spawns],sites=[point(x,2,z) for x,z in sites],
        markers=markers,indoorPercent=0.55,outdoorPercent=0.18,
        loot=dict(dropPercent=82,categories=rates,tiers=[8,22,36,34]))
    (folder/"map.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf8")
    print(identifier,len(reachable),len(markers))


if __name__=="__main__":
    build(desert,"sand_post",8,"赤沙驿站",128,1536,640,[35,30,10,11,5,9])
    build(port,"neon_dock",9,"霓虹货港",160,1472,960,[40,26,9,12,5,8])
