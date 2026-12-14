"""星渊仪 — coordinates are east, north, height. Export the same voxels to Blender and Minecraft."""
from collections import Counter
from math import atan2, sin, hypot
from pathlib import Path
import json
import nbtlib as nbt

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/'art/astral_globe'
OUT.mkdir(parents=True,exist_ok=True)
WORK=ROOT/'build/globe'
WORK.mkdir(parents=True,exist_ok=True)
blocks={}
layer='01 · 星轨基座'
def put(x,y,z,b):
    blocks[(x,y,z)]=(b,layer)
dark='polished_blackstone'
mid='deepslate_tiles'
rim='polished_deepslate'
gold='gold_block'
brass='orange_concrete'
light='sea_lantern'
violet='amethyst_block'
core='ae2_lunyi:holographic_core'
eye='ae2_lunyi:orbital_core'
grille='ae2_lunyi:orbital_vent'
panel='ae2_lunyi:orbital_casing'
armor='ae2_lunyi:reinforced_casing'
steel='ae2_lunyi:industrial_casing'
silver='ae2_lunyi:brushed_steel_panel'
motor='ae2_lunyi:precision_assembly'

# Tiered octagon with eight compass points, stepped entries and radial inlays.
for x in range(-17,18):
    for y in range(-17,18):
        a,b=sorted((abs(x),abs(y)))
        r=hypot(x,y)
        o=max(b,(a+b)/1.42)
        angle=atan2(y,x)
        spoke=min(a,(b-a)*.707)
        if o<=15.6:
            put(x,y,0,mid if o<14.6 else dark)
            if o<=14.7:
                put(x,y,1,dark if o<13.9 else (brass if spoke>1 else gold))
            if o<=14:
                m=mid
                if o>13: m=rim
                if 12.1<o<=13: m=dark
                if 11.6<r<12.3: m=brass
                if 9.4<r<10.2: m=gold
                if 7.4<r<8.5: m=rim
                if 7.1<r<11.55 and abs(sin(angle*12))<.18: m=light if r>10 else brass
                if spoke<.5 and r>7: m=gold if o>=12 else light
                if 9.7<r<12 and spoke<1.55 and spoke>.5: m=dark
                put(x,y,2,m)
        if a<=2 and 13<=b<=17:
            for z in range(18-b):
                if z<=2: put(x,y,z,brass if a==2 and z==17-b else rim if z==17-b else mid)
        if a==3 and 12<=b<=16:
            for z in range(min(5,18-b)):
                put(x,y,z,(light if b in (13,16) else gold) if z==min(4,17-b) else dark)
        # Central projector drum.
        for z,rad in ((3,8.8),(4,7.9),(5,7.1),(6,6.6),(7,6.9),(8,5.4),(9,4.4)):
            if r>rad:continue
            m=mid
            if r>=rad-1.1:
                m={3:rim,4:brass,5:grille,6:dark,7:gold,8:steel,9:dark}[z]
                if z==5 and spoke<=.6:m=eye
                if z==6 and abs(sin(angle*8))<.27:m=light
            put(x,y,z,m)
        if a<=1 and b in (7,8):
            for z,m in enumerate([dark,armor,core if not a else brass,armor,dark],3):
                put(x,y,z,m)
        if a==2 and b in (7,8):
            for z in range(3,7):put(x,y,z,brass if z in (3,6) else mid)

# Four sanctuary pylons with floating violet keystones.
layer='02 · 星灯阵列'
for sx in (-1,1):
    for sy in (-1,1):
        X,Y=10*sx,10*sy
        for x in range(-2,3):
            for y in range(-2,3):
                k=abs(x)+abs(y)
                if k>3:continue
                for z in range(0,11):
                    if z<=2: m=[dark,brass,rim][z]
                    elif z in (3,8):
                        if k>2:continue
                        m=gold if k==2 else dark
                    elif z==9:
                        if k>1:continue
                        m=light if k==0 else brass
                    elif z==10:
                        if k!=0:continue
                        m=light
                    else:
                        if max(abs(x),abs(y))>1: continue
                        m=dark if k==2 else (grille if z in (4,7) else eye if z==6 else light)
                    put(X+x,Y+y,z,m)
        for z in range(12,15):
            put(X,Y,z,light if z==13 else violet)
            if z==13:
                for i,j in [(1,0),(0,1),(-1,0),(0,-1)]: put(X+i,Y+j,z,'purple_stained_glass')

layer='07 · 承托机构'
for x in range(-9,10):
    for y in range(-3,4):
        for z in range(6,11):
            if abs(x+6)<=1 and abs(y)<=1 and z<=9:
                put(x,y,z,armor if z==7 else brass if z==8 else mid)
            if abs(y)==2 and z in (7,8) and abs(x)<=6:
                put(x,y,z,armor if abs(x) in (4,5) else gold if z==7 else dark)
            if abs(y)==3 and z==8 and abs(x) in (4,5):put(x,y,z,motor)
            if abs(y)==2 and z==9 and abs(x)<=3:put(x,y,z,light if x==0 else dark)

# Centered orbital projector and concentric light well in the top of the drum.
for x in range(-4,5):
    for y in range(-4,5):
        r=hypot(x,y)
        if r<=3.5:
            put(x,y,9,silver if r<1.8 else light if r<2.5 else dark)
put(0,0,9,'ae2_lunyi:astral_projector')

# Sparse structure: never write air into the surrounding terrain.
def mc(t):return t if ':' in t else 'minecraft:'+t
positions={(x,z,-y):mc(b) for (x,y,z),(b,g) in blocks.items()}
origin=tuple(map(min,zip(*positions)))
size=tuple(max(a)-v+1 for a,v in zip(zip(*positions),origin))
assert max(size)<=48
palette=sorted(set(positions.values()))
ids={name:i for i,name in enumerate(palette)}
def ints(v):return nbt.List[nbt.Int](v)
def state(s):
    item=nbt.Compound(Name=nbt.String(s))
    if s.endswith(':astral_projector'): item['Properties']=nbt.Compound(facing=nbt.String('north'),powered=nbt.String('false'))
    return item
tag=nbt.File({
    'DataVersion':nbt.Int(3955),
    'size':ints(size),
    'palette':nbt.List[nbt.Compound](state(s) for s in palette),
    'blocks':nbt.List[nbt.Compound](nbt.Compound(pos=ints(a-b for a,b in zip(pos,origin)),state=nbt.Int(ids[s])) for pos,s in sorted(positions.items(),key=lambda item:(item[0][1],item[0][0],item[0][2]))),
    'entities':nbt.List[nbt.Compound]()
})
import gzip
import io
raw=io.BytesIO()
tag.write(raw)
encoded=gzip.compress(raw.getvalue(),mtime=0)
(OUT/'astral_globe.nbt').write_bytes(encoded)
(ROOT/'src/main/resources/data/ae2_lunyi/structure/astral_globe.nbt').write_bytes(encoded)
(WORK/'layout.json').write_text(json.dumps([[*k,*v] for k,v in blocks.items()]),encoding='utf8')
print('dimensions',size,'offset',origin,'count',len(blocks),'types',len(ids))
print(Counter(positions.values()))

# Optional, independent datapack for /place template and the scepter structure registry.
# Deliberately omit a structure_set: this model should not spawn in new chunks.
from zipfile import ZipFile, ZIP_DEFLATED
with ZipFile(OUT/'astral_globe-1.21.1.zip','w',compression=ZIP_DEFLATED) as pack:
    def write(path,obj):
        pack.writestr(path,json.dumps(obj,ensure_ascii=False,indent=2)+'\n')
    write('pack.mcmeta',{'pack':{'pack_format':48,'description':'星渊仪 · Astral Globe | AE2 轮椅 1.21.1'}})
    pack.write(OUT/'astral_globe.nbt','data/ae2_lunyi/structure/astral_globe.nbt')
    write('data/ae2_lunyi/worldgen/template_pool/astral_globe.json',{
        'fallback':'minecraft:empty',
        'elements':[{'weight':1,'element':{
            'element_type':'minecraft:single_pool_element','location':'ae2_lunyi:astral_globe',
            'projection':'rigid','processors':{'processors':[]}}}]})
    write('data/ae2_lunyi/worldgen/structure/astral_globe.json',{
        'type':'minecraft:jigsaw','biomes':'#minecraft:is_overworld','step':'surface_structures',
        'spawn_overrides':{},'start_pool':'ae2_lunyi:astral_globe','size':1,
        'start_height':{'absolute':0},'max_distance_from_center':64,'use_expansion_hack':False})
