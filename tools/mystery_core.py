"""Build the Mystery Core's voxel model. Blender -b -P tools/mystery_core.py also renders a preview."""
from pathlib import Path
import json, math, struct, zlib

root = Path(__file__).resolve().parents[1]
assets = root / "src/main/resources/assets/ae2_lunyi"
palette = dict(ink="241842", plum="553779", violet="8554c7", lilac="b394ff",
               gold="ffb849", butter="ffed96", white="fffaff", pearl="ffe5f5",
               rose="ff8bab", berry="d94380", peach="ffbdc3", pink="ff83e5",
               blue="518bff", ice="73efff", mint="6ffac2", copper="b16935")
# A 4 by 4 grid of flat material swatches, with room for mipmaps.
def chunk(name, data):
    return struct.pack(">I", len(data)) + name + data + struct.pack(">I",zlib.crc32(name+data))

pixels = [bytes.fromhex(rgb) for rgb in palette.values()]
rows = [b"\0"+b"".join(pixels[(y//16)*4+x//16] for x in range(64)) for y in range(64)]
(assets/"textures/item/mystery_core.png").write_bytes(
    b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",64,64,8,2,0,0,0))
    +chunk(b"IDAT",zlib.compress(b"".join(rows),9))+chunk(b"IEND",b""))

parts = []
def box(color, x,y,z, w,h,d, angle=0):
    parts.append((color,x,y,z,w,h,d,angle))

# A brass-edged, octagonal amethyst reliquary. Positive Z is the face.
for color,z,r,depth in [("ink",-.45,5.4,5.6),("gold",.1,5.23,5.25),("violet",.5,4.86,5.04),
                        ("lilac",1.05,4.55,4.35),("pearl",1.62,4.23,3.7)]:
    for k in (-1,0,1):
        box(color,0,-.45+k*(r-.87),z,2*(r-1.52 if k else r),1.74 if k else 2*r-3.48,depth)
# Rear power cell and little golden prongs.
box("plum",0,-.45,-3.35,6.5,6.5,.35,45)
box("violet",0,-.45,-3.59,5.4,5.4,.36,45)
box("ice",0,-.45,-3.82,3.2,3.2,.3,45)
box("white",0,-.45,-4,1.6,1.6,.25,45)
for s in (-1,1):
    # Stepped ears with hot pink insets
    for j in range(3):
        x=s*(3.23+j*.39)
        box("ink",x,3.92+1.0*j,.3,3.4-j*.91,1.4,4.2)
        box("lilac",x,3.94+1.0*j,1.28,3.0-j*.91,1.22,2.64)
        box("rose",x,3.90+1.0*j,2.62,2.5-j*.96,1.18,.32)
    box("butter",s*4.03,6.68,.3,1.0,.54,3.55)
    box("rose",s*3.32,-1.42,3.53,1.42,.63,.24)
    box("white",s*3.54,-1.28,3.68,.46,.17,.12)
    # Dark glass eyes with a luminous lower facet
    box("ink",s*2.23,.39,3.62,1.14,1.94,.44)
    box("ink",s*2.96,.9,3.59,.52,.43,.32)
    box("blue",s*2.23,-.23,3.87,.91,.49,.13)
    box("ice",s*2.23,-.32,3.95,.62,.2,.09)
    box("white",s*2.23-.15,.90,3.91,.49,.53,.18)
    for j in (-1,1):
        box("plum",s*4.32,-1.45+j*.59,3.58,1.38,.2,.24,s*j*22.5)
    box("gold",s*5.28,-.44,-.35,.52,2.08,4.65)
    box("ice",s*5.59,-.44,.25,.22,1.27,1.35)
# Snout, forehead jewel and pendant
box("berry",0,-1.58,3.76,3.28,1.82,.78)
box("rose",0,-1.39,4.15,3.26,1.55,.47)
box("peach",0,-.79,4.43,2.82,.32,.18)
for s in (-1,1):
    box("plum",s*.79,-1.48,4.46,.53,.73,.22)
box("gold",0,2.97,3.55,1.86,1.86,.48,45)
box("pink",0,2.97,3.86,1.36,1.36,.31,45)
box("white",-.15,3.20,4.05,.52,.52,.19,45)
box("gold",0,-5.29,2.59,2.56,2.56,1.32,45)
box("ice",0,-5.29,3.4,1.83,1.83,.71,45)
box("white",0,-5.29,3.85,.85,.85,.28,45)
# Broken spectrum orbit. Each tablet is set into a separate gilt mounting.
for i,color in enumerate("pink rose gold butter mint ice blue lilac pink rose gold butter mint ice blue lilac".split()):
    if i in (2,6,12): continue
    a=i*math.pi/8
    x,y=7.12*math.cos(a),7.12*math.sin(a)-.25
    angle=(i*22.5+45)%90-45
    swap = round((i*22.5-angle)/90)%2
    for c,w,h,z,d in [("plum",1.27,2.53,-1.48,1.25),("butter",1.11,2.27,-.81,.36),(color,.92,1.97,-.5,.43)]:
        box(c,x,y,z+.74*math.cos(a),h if swap else w,w if swap else h,d,angle)
for x,y,r in [(-6.42,4.54,.96),(6.53,-4.32,1.03),(-5.7,-5.75,.68)]:
    box("butter",x,y,2.92,.44,r*2.43,.45)
    box("butter",x,y,2.93,r*1.82,.42,.47)
    box("white",x,y,3.15,.68,.68,.36,45)

elements=[]
for name,x,y,z,w,h,d,a in parts:
    i=list(palette).index(name)
    u,v=i%4*4,i//4*4
    face={"uv":[u+1,v+1,u+3,v+3],"texture":"#all"}
    coords=lambda sign:[round(8+q+sign*t/2,4) for q,t in zip((x,y,z),(w,h,d))]
    element={"from":coords(-1),"to":coords(1),"faces":dict.fromkeys("up down north south east west".split(),face)}
    if a: element["rotation"]={"origin":coords(0),"axis":"z","angle":a}
    elements.append(element)

def display(pitch,yaw,scale):
    return {"rotation":[pitch,yaw,0],"scale":[scale]*3}
model={"parent":"minecraft:block/block","gui_light":"front","textures":{"all":"ae2_lunyi:item/mystery_core","particle":"#all"},
       "display":{"gui":display(9,-14,.95),"fixed":display(0,180,.95),"ground":display(0,0,.48),
                  "firstperson_righthand":display(0,-18,.55),"firstperson_lefthand":display(0,-18,.55),
                  "thirdperson_righthand":display(0,0,.48),"thirdperson_lefthand":display(0,0,.48)}}
dump=lambda x:json.dumps(x,separators=(',',':'))
(assets/"models/item/mystery_core.json").write_text(dump(model)[:-1]+',"elements":[\n'+',\n'.join(map(dump,elements))+'\n]}\n')
print("Mystery Core",len(parts),"parts")

if __name__=="__main__":
    try:
        import bpy
    except ImportError:
        raise SystemExit
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene=bpy.context.scene
    scene.render.engine="CYCLES"
    scene.cycles.samples=12
    scene.render.resolution_x=640
    scene.render.resolution_y=640
    scene.render.resolution_percentage=100
    scene.view_settings.view_transform='Standard'
    scene.world=bpy.data.worlds.new("Sky")
    scene.world.use_nodes=True
    scene.world.node_tree.nodes.get("Background").inputs["Color"].default_value=(.013,.007,.043,1)
    mats={}
    for name,rgb in palette.items():
        m=bpy.data.materials.new(name)
        m.use_nodes=True
        shader=m.node_tree.nodes.get("Principled BSDF")
        rgba=[(n/255)**2.2 for n in bytes.fromhex(rgb)]+[1]
        shader.inputs['Base Color'].default_value=rgba
        shader.inputs['Roughness'].default_value=.38
        shader.inputs['Emission Color'].default_value=rgba
        shader.inputs['Emission Strength'].default_value=.60 if name in ('white','ice','butter','mint') else .23
        mats[name]=m
    for name,x,y,z,w,h,d,a in parts:
        bpy.ops.mesh.primitive_cube_add(size=1,location=(x,-z,y))
        obj=bpy.context.object
        obj.scale=(w,d,h)
        bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
        obj.rotation_euler[1]=-math.radians(a)
        obj.data.materials.append(mats[name])
        mod=obj.modifiers.new("Edge","BEVEL")
        mod.width=.027
        mod.segments=2
    def aim(obj): obj.rotation_euler=(-obj.location).to_track_quat('-Z','Y').to_euler()
    bpy.ops.object.camera_add(location=(8,-31,5))
    scene.camera=bpy.context.object
    aim(scene.camera)
    scene.camera.data.type='ORTHO'
    scene.camera.data.ortho_scale=18.6
    for loc,power,size,color in [((-6,-15,13),2300,10,(1,.89,.85)),((9,-9,2),930,9,(.65,.82,1)),((2,5,10),2400,8,(.85,.60,1))]:
        bpy.ops.object.light_add(type='AREA',location=loc)
        light=bpy.context.object
        light.data.energy=power
        light.data.size=size
        light.data.color=color
        aim(light)
    scene.render.filepath=str(root/'art/prism_sea/mystery_core.png')
    bpy.ops.render.render(write_still=True)
