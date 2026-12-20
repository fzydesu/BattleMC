"""Convert supplied Litematica regions to BattleMC static columns. Python 3.10+, numpy and nbtlib."""
import argparse
import collections
import gzip
import hashlib
import io
import json
from pathlib import Path
import zipfile
import nbtlib
import numpy as np
from arena_layout import street_points


ROOT = Path(__file__).resolve().parents[1] / 'examples'
SOURCE = {
    'skyfrost': ('skyfrost-tree--53072.zip',10,'霜天巨树',1360,560,72,72,44,40,256),
    'winter_fair': ('winter-fair-christmas-server-spawn-and-snowy-village-53009.zip',11,'冬日集市',1568,800,135,120,13,8,136),
}

def parse(path):
    with zipfile.ZipFile(path) as z:
        name, = [n for n in z.namelist() if n.endswith('.litematic')]
        lite = nbtlib.File.parse(io.BytesIO(gzip.decompress(z.read(name))))
    region, = lite['Regions'].values()
    sx,sy,sz = (int(region['Size'][i]) for i in 'xyz')
    palette = region['BlockStatePalette']
    bits=max(2,(len(palette)-1).bit_length())
    words=np.append(np.asarray(region['BlockStates'],dtype=np.uint64),np.uint64(0))
    array=np.empty((sy,sz,sx),dtype=np.uint16)
    for y in range(sy):
        offset=np.arange(y*sz*sx,(y+1)*sz*sx,dtype=np.uint64)*bits
        idx, shift=offset//64,offset%64
        array[y]=(((words[idx]>>shift)|(words[idx+1]<<(64-shift)))&((1<<bits)-1)).reshape(sz,sx)
    assert int(array.max())<len(palette) and str(palette[0]['Name'])=='minecraft:air'
    return array,palette


def compatible(state):
    block=str(state['Name'])[10:].replace('pale_oak','birch')
    # Use inert scenery for containers, heat sources and unstable or newer blocks.
    replacements={
        'chiseled_tuff':'chiseled_stone_bricks','chiseled_tuff_bricks':'chiseled_stone_bricks',
        'polished_tuff':'polished_andesite','tuff_bricks':'stone_bricks',
        'barrel':'spruce_planks','bell':'gold_block','chest':'stripped_spruce_wood',
        'ender_chest':'obsidian','blast_furnace':'polished_deepslate','chiseled_bookshelf':'bookshelf',
        'flower_pot':'air','lectern':'bookshelf','red_bed':'red_wool','campfire':'shroomlight',
        'soul_campfire':'sea_lantern','water':'packed_ice','ice':'packed_ice',
        'white_concrete_powder':'white_concrete','gravel':'andesite','snow':'air',
    }
    if block.endswith('_wall_banner'):
        block=block.replace('_wall_banner','_wool')
        return {'Name':'minecraft:'+block}
    if block in replacements:
        return {'Name':'minecraft:'+replacements[block]}
    props=dict(state.get('Properties',{}))
    if 'waterlogged' in props:
        props['waterlogged']='false'
    if block.endswith('_leaves'):
        props['persistent']='true'
    out={'Name':'minecraft:'+block}
    if props:
        out['Properties']=props
    return out


def surface(a,pal,y):
    names=[b['Name'][10:] for b in pal]
    bad=np.array([n.endswith(('_slab','_stairs','_wall','_door','_trapdoor','_fence','_pane',
                              '_leaves','_banner','_bed','_carpet','candle','_torch','_rod','campfire'))
                  or n in ('chain','lantern','soul_lantern','water','ladder','rail','flower_pot','air','bell','barrier','cake','lever','grindstone')
                  for n in names])
    base=np.zeros((160,160),int)
    for j in sorted(range(1,y+9),key=lambda i:-abs(i-y)):
        base[(a[j]==0)&(a[j+1]==0)&~bad[a[j-1]]]=j
    return base


def flood(base, start):
    distance={start:0}
    q=collections.deque([start])
    while q:
        x,z=q.popleft()
        for p,w in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
            if 0<p<159 and 0<w<159 and (p,w) not in distance and base[w,p] and abs(base[w,p]-base[z,x])<=1:
                distance[p,w]=distance[x,z]+1
                q.append((p,w))
    return distance


def point(x,y,z):
    return dict(x=int(x),y=int(y),z=int(z))


def save_column(path,a,palette):
    used,ids=np.unique(a,return_inverse=True)
    def entry(index):
        block=palette[index]
        v=nbtlib.Compound(Name=nbtlib.String(block['Name']))
        if 'Properties' in block:
            v['Properties']=nbtlib.Compound({k:nbtlib.String(i) for k,i in block['Properties'].items()})
        return v
    obj=nbtlib.File({'width':nbtlib.Int(16),'depth':nbtlib.Int(16),'height':nbtlib.Int(len(a)),
                      'palette':nbtlib.List[nbtlib.Compound]([entry(i) for i in used]),
                      'indices':nbtlib.IntArray(ids.reshape(-1).astype(np.int32))})
    buf=io.BytesIO()
    obj.write(buf)
    path.write_bytes(gzip.compress(buf.getvalue(),mtime=0))


def build(key,source):
    archive,number,name,ox,oz,x0,z0,street,bottom,top=SOURCE[key]
    src=source/archive
    raw,original=parse(src)
    assert raw.shape==((256,304,304) if number==10 else (140,400,400))
    pal=[compatible(row) for row in original]
    a=raw[bottom:top,z0:z0+160,x0:x0+160].copy()
    a[np.isin(a,[i for i,b in enumerate(pal) if b['Name']=='minecraft:air'])]=0
    def material(block):
        entry={'Name':'minecraft:'+block}
        if entry not in pal:
            pal.append(entry)
        return pal.index(entry)
    # Bake snow into grass surfaces so dropped gear stays on solid ground and the snow cannot melt.
    grassy=[i for i,state in enumerate(pal) if state['Name']=='minecraft:grass_block']
    snow=[i for i,state in enumerate(original) if state['Name']=='minecraft:snow']
    snowy=np.isin(raw[bottom+1:top,z0:z0+160,x0:x0+160],snow)
    a[:-1][snowy & np.isin(a[:-1],grassy)]=material('snow_block')
    ground=street-bottom
    # Frosted rim with a light at each eighth post. The invisible upper rim keeps rooftop routes in bounds.
    for edge in (0,159):
        for strip in (a[:,:,edge],a[:,edge,:]):
            strip[:ground+2]=material('packed_ice')
            strip[ground+1,::8]=material('sea_lantern')
            strip[ground+2:ground+3]=material('snow_block')
            strip[ground+3:ground+16]=material('barrier')
    base=surface(a,pal,ground)
    reach=flood(base,(80,40))
    def choose(x,z,r):
        for _,i,j in sorted(((i-x)**2+(j-z)**2,i,j) for i,j in reach if min(i,j,159-i,159-j)>6):
            h=base[j,i]
            if (base[j-r:j+r+1,i-r:i+r+1]==h).all() and not a[h:,j-1:j+2,i-1:i+2].any():
                assert abs(i-x)+abs(j-z)<18
                return i,j
        raise ValueError('No flat landing')
    spawns=[choose(x,z,2) for x,z in [(15,20),(144,20),(144,139),(15,139)]]
    sites=[choose(x,z,3) for x,z in [(45,114),(114,45)]]
    for (x,z),color in zip(spawns,['red','yellow','blue','green']):
        h=base[z,x]
        a[h-1,z-1:z+2,x-1:x+2]=material(color+'_terracotta')
        # Staggered snow barricades interrupt diagonal spawn sightlines.
        dx=1 if x<80 else -1
        dz=1 if z<80 else -1
        for i in range(5):
            u,v=x+dx*(4+i),z+dz*6
            if base[v,u]==h and not a[h:h+3,v,u].any():
                a[h:h+2,v,u]=material('snow_block')
                a[h+2,v,u]=material('packed_ice' if i!=2 else 'sea_lantern')
    for (x,z),color in zip(sites,['orange','light_blue']):
        h=base[z,x]
        for i in range(-3,4):
            for j in range(-3,4):
                if 7<=i*i+j*j<=12:
                    a[h-1,z+j,x+i]=material(color+'_concrete')
        a[h-1,z,x]=material('sea_lantern')
    base=surface(a,pal,ground)
    # Restrict routing to the street layer. Raised ledges and isolated roofs are excluded.
    base[(base<ground-2)|(base>ground+2)]=0
    reach=flood(base,spawns[0])
    distances=[[flood(base,s)[target] for target in sites] for s in spawns]
    assert len(reach)>16000 and all(p in reach for p in spawns+sites)
    assert all(abs(l-r)<=22 for l,r in zip(distances[0],distances[2])), distances
    # One street-level pickup for each grid cell, moved to the closest reachable surface.
    chosen=street_points(reach,spawns+sites)
    def points(rows):
        return [point(x,base[z,x],z) for x,z in rows]
    manifest=dict(format=2,id=key,number=number,name=name,author=archive,version='1',
                  origin=point(ox,64,oz),size=point(160,len(a),160),enabled=True,
                  spawns=points(spawns),sites=points(sites),markers=points(chosen),
                  indoorPercent=0,outdoorPercent=0,
                  loot=dict(dropPercent=85,categories=[38,30,9,10,5,8],tiers=[8,22,36,34]))
    folder=ROOT/key
    (folder/'structures').mkdir(parents=True,exist_ok=True)
    for x in range(10):
        for z in range(10):
            save_column(folder/f'structures/{x}_0_{z}.nbt',a[:,16*z:16*z+16,16*x:16*x+16],pal)
    (folder/'map.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    print(key,hashlib.sha256(src.read_bytes()).hexdigest(),len(reach),spawns,sites,distances,len(chosen))


if __name__=='__main__':
    cli=argparse.ArgumentParser()
    cli.add_argument('source',type=Path,help='Folder containing the original two ZIPs')
    args=cli.parse_args()
    for key in SOURCE:
        build(key,args.source)
