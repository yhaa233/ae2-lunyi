"""Blender 4.5, after astral_globe.py: blender -b -t 24 --factory-startup -P tools/render_astral_globe.py"""
import bpy, json, os, math
from mathutils import Vector
from collections import defaultdict
from pathlib import Path
root=Path(__file__).resolve().parents[1]
dest=root/'art/astral_globe'
temp=root/'build/globe'
draft=os.environ.get('GLOBE_DRAFT')=='1'
bpy.ops.wm.read_factory_settings(use_empty=True)
scene=bpy.context.scene
scene.name='星渊仪 · Astral Globe'
scene.render.engine='CYCLES'
scene.cycles.samples=4 if draft else 24
scene.cycles.use_denoising=True
scene.cycles.max_bounces=4
scene.cycles.diffuse_bounces=2
scene.cycles.glossy_bounces=2
scene.cycles.sample_clamp_indirect=4
scene.render.resolution_percentage=100
scene.render.resolution_x=720 if draft else 1440
scene.render.resolution_y=840 if draft else 1680
scene.render.image_settings.file_format='PNG'
scene.render.image_settings.color_mode='RGB'
scene.view_settings.view_transform='AgX'
scene.view_settings.look='AgX - Medium High Contrast'
scene.view_settings.exposure=-.83
scene.world=bpy.data.worlds.new('深空')
scene.world.use_nodes=True
world=scene.world.node_tree.nodes.get('Background')
world.inputs[0].default_value=(.042,.076,.18,1)
world.inputs[1].default_value=.55
colors={
'deepslate_tiles':('272742',.28,.48),'polished_blackstone':('151329',.4,.34),'polished_deepslate':('465277',.35,.35),
'gold_block':('ffbf45',.72,.28),'orange_concrete':('ed6913',.03,.76),'sea_lantern':('86faff',.07,.21,1.9),
'amethyst_block':('b57bff',.2,.23,.95),'purple_stained_glass':('9c30ff',.18,.2,2.0),
'ground':('0a1121',.37,.42),
}
def rgba(h):
    return tuple((int(h[i:i+2],16)/255)**2.2 for i in (0,2,4))+(1,)
mats={}
def material(key):
    if key in mats:return mats[key]
    m=bpy.data.materials.new(key)
    m.use_nodes=True
    nodes=m.node_tree.nodes
    link=m.node_tree.links.new
    p=nodes.get('Principled BSDF')
    if key in colors:
        color,metal,rough,*em=colors[key]
        p.inputs['Base Color'].default_value=rgba(color)
        m.diffuse_color=rgba(color)
        p.inputs['Metallic'].default_value=metal
        p.inputs['Roughness'].default_value=rough
        if em:
            p.inputs['Emission Color'].default_value=rgba(color)
            p.inputs['Emission Strength'].default_value=em[0]
        if key=='gold_block':
            p.inputs['Emission Color'].default_value=rgba('ff981c')
            p.inputs['Emission Strength'].default_value=.125
    else:
        name=key.split(':')[-1]
        if name=='astral_projector':name='orbital_core'
        fn=root/'src/main/resources/assets/ae2_lunyi/textures/block'/(name+'.png')
        tex=nodes.new('ShaderNodeTexImage')
        tex.location=(-580,200)
        tex.image=bpy.data.images.load(str(fn))
        if name=='holographic_core':
            from array import array
            # Preview shell frame 0 with its separate, recessed central crystal.
            atlas=tex.image
            w,h=atlas.size
            data=array('f',[0])*(w*h*4)
            atlas.pixels.foreach_get(data)
            pixels=array('f')
            for j in range(h-320,h):pixels.extend(data[j*w*4:(j*w+320)*4])
            tex.image=bpy.data.images.new('全息核心 · 窗口',320,320,alpha=True)
            tex.image.pixels.foreach_set(pixels)
            tex.image.pack()
            bpy.data.images.remove(atlas)
            link(tex.outputs[1],p.inputs['Alpha'])
        link(tex.outputs[0],p.inputs['Base Color'])
        link(tex.outputs[0],p.inputs['Emission Color'])
        p.inputs['Emission Strength'].default_value=.88 if 'core' in name else .12
        p.inputs['Metallic'].default_value=.35
        p.inputs['Roughness'].default_value=.43
    mats[key]=m
    return m

def collection(name):
    coll=bpy.data.collections.get(name)
    if not coll:
        coll=bpy.data.collections.new(name)
        scene.collection.children.link(coll)
    return coll
def move(obj,name):
    for c in list(obj.users_collection):c.objects.unlink(obj)
    collection(name).objects.link(obj)
corners=[(-1,-1,-1),(1,-1,-1),(1,1,-1),(-1,1,-1),(-1,-1,1),(1,-1,1),(1,1,1),(-1,1,1)]
sides=[(0,3,2,1),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)]
cells=defaultdict(list)
for x,y,z,b,g in json.loads((temp/'layout.json').read_text(encoding='utf8')):
    cells[g,b].append((x,y,z))
for (g,b),points in sorted(cells.items()):
    verts=[]
    polys=[]
    for x,y,z in points:
        offset=len(verts)
        verts.extend((x+i*.5,y+j*.5,z+k*.5) for i,j,k in corners)
        polys.extend(tuple(i+offset for i in f) for f in sides)
    mesh=bpy.data.meshes.new(b)
    mesh.from_pydata(verts,[],polys)
    mesh.update()
    obj=bpy.data.objects.new(b+' · '+str(len(points)),mesh)
    collection(g).objects.link(obj)
    obj['block_id']=b if ':' in b else 'minecraft:'+b
    obj['count']=len(points)
    obj.data.materials.append(material(b))
    if ':' in b:
        uv=mesh.uv_layers.new(name='Faces')
        uv.data.foreach_set('uv',[0.,0.,1.,0.,1.,1.,0.,1.]*(len(polys)))
    if 'holographic_core' in b:
        for loc in points:
            bpy.ops.mesh.primitive_cube_add(size=.39,location=loc,rotation=(.55,.29,.5))
            crystal=bpy.context.object
            crystal.name='全息晶体 · 内芯'
            crystal.data.materials.append(material('sea_lantern'))
            move(crystal,g)
    bevel=obj.modifiers.new('预览倒角','BEVEL')
    bevel.width=.035
    bevel.segments=1
    bevel.harden_normals=True
    bevel.show_viewport=False
# Mesh export uses the exact quad topology, UVs, profile and inlay colors of the renderer.
import struct, subprocess
java=Path(os.environ['JAVA_HOME'])/'bin'
subprocess.run([str(java/'javac.exe'),'-encoding','UTF-8','-d',str(temp),
    str(root/'src/main/java/com/dianzhong/lunyi/client/AstralGlobeMesh.java'),
    str(root/'src/main/java/com/dianzhong/lunyi/client/AstralPedestal.java'),
    str(root/'tools/ExportGlobeMesh.java')],cwd=root,check=True)
subprocess.run([str(java/'java.exe'),'-cp',str(temp),'com.dianzhong.lunyi.client.ExportGlobeMesh'],cwd=root,check=True)
orbit='03 · 地球与双环'
colors.update({'rail':('a78459',.72,.33,.08),'lip':('e0c698',.64,.27,.1),
               'bronze':('766148',.5,.34,.1),'inlay':('343c46',.44,.4),'tick':('8fd7e1',.1,.23,1.25)})
tones={0xffa78459:'rail',0xffe0c698:'lip',0xff766148:'bronze',0xff343c46:'inlay',
       0xff8fd7e1:'tick',0xffd2f3ff:'tick'}
scene.render.fps=20
scene.frame_start=1
scene.frame_end=4800
def spin(obj,turns):
    obj.rotation_euler[2]=0
    obj.keyframe_insert(data_path='rotation_euler',index=2,frame=1)
    obj.rotation_euler[2]=math.tau*turns
    obj.keyframe_insert(data_path='rotation_euler',index=2,frame=4801)
    for curve in obj.animation_data.action.fcurves:
        for k in curve.keyframe_points:k.interpolation='LINEAR'
with (temp/'orbits.bin').open('rb') as f:
    height=struct.unpack('>f',f.read(4))[0]
    for idx,title in enumerate(('蓝色星球','内环','外环','成型机座')):
        size=struct.unpack('>I',f.read(4))[0]
        vertices={}; faces=[]; coords=[]; shades=[]
        for j in range(size//4):
            face=[]
            for x,y,z,u,v,col in struct.iter_unpack('>5fI',f.read(96)):
                pos=tuple(round(a,6) for a in (x,y,z))
                k=vertices.setdefault(pos,len(vertices))
                if k not in face:
                    face.append(k)
                    coords.extend((u,v))
            faces.append(face)
            shades.append(col)
        mesh=bpy.data.meshes.new(title)
        mesh.from_pydata(list(vertices),[],faces)
        mesh.update()
        obj=bpy.data.objects.new(title,mesh)
        collection(orbit if idx<3 else '04 · 成型机座').objects.link(obj)
        if idx==3:
            obj.location.z=-.5
            palette=list(dict.fromkeys(shades))
            for col in palette:
                key=f'合金-{col:08x}'
                rgb=f'{col & 0xffffff:06x}'
                colors[key]=(rgb,.52,.36,1.4 if rgb in ('8fd7e1','d2f3ff') else .14)
                mesh.materials.append(material(key))
            for poly,col in zip(mesh.polygons,shades):
                poly.material_index=palette.index(col)
            continue
        if idx==0:
            mesh.uv_layers.new(name='Earth').data.foreach_set('uv',coords)
            for poly in mesh.polygons:poly.use_smooth=True
            mat=bpy.data.materials.new('Blue Marble')
            mat.use_nodes=True
            p=mat.node_tree.nodes.get('Principled BSDF')
            t=mat.node_tree.nodes.new('ShaderNodeTexImage')
            t.image=bpy.data.images.load(str(root/'src/main/resources/assets/ae2_lunyi/textures/entity/astral_earth.png'))
            t.location=(-480,80)
            mat.node_tree.links.new(t.outputs[0],p.inputs['Base Color'])
            mat.node_tree.links.new(t.outputs[0],p.inputs['Emission Color'])
            p.inputs['Emission Strength'].default_value=1.05
            p.inputs['Roughness'].default_value=.72
            p.inputs['Specular IOR Level'].default_value=.11
            obj.data.materials.append(mat)
        else:
            for shade in tones.values():mesh.materials.append(material(shade))
            for poly,col in zip(mesh.polygons,shades):
                poly.material_index=list(tones).index(col)
        pivot=bpy.data.objects.new(title+' · 轴',None)
        collection(orbit).objects.link(pivot)
        pivot.location=(0,0,9+height)
        pivot.rotation_euler=(math.radians(84),0,0) if idx==2 else (0,math.radians(24),0)
        obj.parent=pivot
        if idx:spin(pivot,(-6 if idx==1 else 3))
        spin(obj,(4,12,-9)[idx])
scene.frame_set(1)


studio='08 · 摄影棚（不导入游戏）'
def aim(obj,target):
    obj.rotation_euler=(Vector(target)-obj.location).to_track_quat('-Z','Y').to_euler()
def area(name,pos,target,power,color,size):
    data=bpy.data.lights.new(name,type='AREA')
    data.color=color
    data.energy=power
    data.shape='DISK'
    data.size=size
    lamp=bpy.data.objects.new(name,data)
    collection(studio).objects.link(lamp)
    lamp.location=pos
    aim(lamp,target)
area('琥珀 · 主光',(-28,-38,65),(0,0,24),47500,(1,.8,.57),27)
area('冰蓝 · 侧光',(36,-18,37),(0,0,25),29400,(.37,.68,1),24)
area('月白 · 顶光',(-8,14,60),(0,0,24),42400,(.63,.87,1),17)
area('紫雾 · 轮廓',(-30,18,24),(0,0,17),24100,(.49,.2,1),18)
area('底座 · 补光',(0,-30,19),(0,0,3),4700,(.65,.76,1),19)
bpy.ops.mesh.primitive_plane_add(size=500,location=(0,0,-.51))
plane=bpy.context.object
plane.name='预览地面'
plane.data.materials.append(material('ground'))
move(plane,studio)
def camera(name,position,target,scale):
    lens=bpy.data.cameras.new(name)
    lens.type='ORTHO'
    lens.ortho_scale=scale
    lens.clip_end=600
    cam=bpy.data.objects.new(name,lens)
    collection(studio).objects.link(cam)
    cam.location=position
    aim(cam,target)
    return cam
main=camera('正面 · 大陆与赤道环',(18,-105,51),(0,0,21.4),58)
side=camera('侧面 · 极轴与机座',(80,-78,64),(0,0,21.4),58)
rear=camera('背面 · 大洋与美洲',(-64,90,46),(0,0,21.5),58)
scene.camera=main
scene.use_nodes=True
tree=scene.node_tree
tree.nodes.clear()
layers=tree.nodes.new('CompositorNodeRLayers')
glare=tree.nodes.new('CompositorNodeGlare')
glare.glare_type='FOG_GLOW'
glare.quality='HIGH'
glare.location=(230,0)
if glare.inputs.get('Threshold'):glare.inputs['Threshold'].default_value=1.45
if glare.inputs.get('Size'):glare.inputs['Size'].default_value=.25
out=tree.nodes.new('CompositorNodeComposite')
out.location=(500,0)
tree.links.new(layers.outputs['Image'],glare.inputs['Image'])
tree.links.new(glare.outputs['Image'],out.inputs['Image'])
for screen in bpy.data.screens:
    for area in screen.areas:
        if area.type=='VIEW_3D':
            area.spaces.active.region_3d.view_perspective='CAMERA'
            area.spaces.active.overlay.show_overlays=False
            area.spaces.active.shading.color_type='MATERIAL'
if not draft:
    bpy.ops.file.pack_all()
    for obj in scene.objects: obj.select_set(False)
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.wm.save_as_mainfile(filepath=str(dest/'astral_globe.blend'),compress=True)
for cam,filename in [(main,'front'),(side,'angle'),(rear,'rear')]:
    scene.camera=cam
    scene.render.filepath=str((temp if draft else dest)/(filename+'.png'))
    bpy.ops.render.render(write_still=True)
    if draft: break

# Render a short real-time excerpt. The saved scene retains the full 240-second loop.
if os.environ.get('GLOBE_MOVIE') == '1':
    scene.camera=main
    scene.frame_end=120
    scene.cycles.samples=3
    scene.render.resolution_x=600
    scene.render.resolution_y=700
    scene.render.use_persistent_data=True
    scene.render.image_settings.file_format='FFMPEG'
    scene.render.ffmpeg.format='MPEG4'
    scene.render.ffmpeg.codec='H264'
    scene.render.ffmpeg.constant_rate_factor='HIGH'
    scene.render.filepath=str(dest/'astral_globe.mp4')
    bpy.ops.render.render(animation=True)
