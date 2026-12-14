"""Blender 4.5. Run PrismSeaAssets with a terrain seed before rendering."""
import bpy
import numpy as np
from mathutils import Vector
from pathlib import Path
import os
import json
from struct import unpack, iter_unpack

root = Path(__file__).resolve().parents[1]
work = root/'build/prism_sea'
draft = os.environ.get('SEA_DRAFT') == '1'
landmarks = os.environ.get('SEA_COURT') == '1'
impact = os.environ.get('SEA_IMPACT') == '1'
out = work if draft else root/'art/prism_sea'
out.mkdir(exist_ok=True, parents=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 3 if draft else 14
scene.cycles.max_bounces = 2
scene.cycles.use_denoising = True
scene.render.resolution_x, scene.render.resolution_y = (960,540) if draft else (1920,1080)
scene.render.resolution_percentage = 100
scene.view_settings.view_transform = 'AgX'
scene.view_settings.look = 'AgX - Medium High Contrast'
scene.render.image_settings.file_format = 'PNG'
scene.world = bpy.data.worlds.new('Prism Sea')
scene.world.use_nodes = True
tree = scene.world.node_tree
sky = tree.nodes.new('ShaderNodeTexCoord')
sep = tree.nodes.new('ShaderNodeSeparateXYZ')
tree.links.new(sky.outputs['Normal'],sep.inputs[0])
mapping = tree.nodes.new('ShaderNodeMapRange')
mapping.inputs[1].default_value = -.6
mapping.inputs[2].default_value = .75
tree.links.new(sep.outputs[2],mapping.inputs[0])
ramp = tree.nodes.new('ShaderNodeValToRGB')
tree.links.new(mapping.outputs[0],ramp.inputs[0])
ramp.color_ramp.elements[0].color = (.071,.065,.31,1)
ramp.color_ramp.elements[1].color = (.13,.12,.44,1)
ramp.color_ramp.elements.new(.44).color = (.66,.43,1,1)
ramp.color_ramp.elements.new(.61).color = (.85,.39,.77,1)
tree.links.new(ramp.outputs[0],tree.nodes['Background'].inputs[0])

with (work/('impact.bin' if impact else 'scene.bin')).open('rb') as f:
    n,height,count = unpack('>iii',f.read(12))
    materials = []
    features = {}
    for i in range(count):
        name = f.read(int.from_bytes(f.read(2),'big')).decode()
        brightness = int.from_bytes(f.read(4),'big')
        if i == 0:
            continue
        if name in ('prism_cache','prism_rift'):
            features[name] = i
            continue
        m = bpy.data.materials.new(name)
        m.use_nodes = True
        t = m.node_tree
        p = t.nodes['Principled BSDF']
        if name.startswith('meadow'):
            color = [(.102,.245,.098),(.12,.268,.11),(.145,.292,.12),(.21,.125,.075)][int(name[-1])]
            p.inputs['Base Color'].default_value = (*color,1)
            materials.append(m)
            continue
        tex = t.nodes.new('ShaderNodeTexImage')
        tex.image = bpy.data.images.load(str(root/'src/main/resources/assets/ae2_lunyi/textures/block'/(name+'.png')))
        tex.interpolation = 'Closest'
        t.links.new(tex.outputs[0],p.inputs['Base Color'])
        t.links.new(tex.outputs[0],p.inputs['Emission Color'])
        p.inputs['Emission Strength'].default_value = .055 + 2.1*(brightness/15)**3
        p.inputs['Roughness'].default_value = .74
        materials.append(m)
    field = np.frombuffer(f.read(),dtype=np.uint8).reshape((2*n,2*n,height,16,16))
    field = field.transpose((0,4,1,3,2)).reshape((n*32,n*32,height))[:,::-1,:]
    field = np.pad(field,1)

def chest(center):
    path = root/'src/main/resources/assets/ae2_lunyi/models/block/prism_cache.json'
    model = json.loads(path.read_text())
    for piece in model['elements']:
        lo,hi = Vector(piece['from']),Vector(piece['to'])
        mid = (lo+hi)/32-Vector((.5,.5,.5))
        bpy.ops.mesh.primitive_cube_add(size=1,location=center+Vector((mid.x,-mid.z,mid.y)))
        obj = bpy.context.object
        size = (hi-lo)/16
        obj.scale = size.x,size.z,size.y
        key = piece['faces']['up']['texture'][1:]
        obj.data.materials.append(bpy.data.materials[model['textures'][key].split('/')[-1]])

def rift(center):
    with (work/'rift.bin').open('rb') as f:
        while raw := f.read(2):
            name = f.read(int.from_bytes(raw,'big')).decode()
            _,count = unpack('>ii',f.read(8))
            verts,colors,faces = [],[],[]
            for x,y,z,argb in iter_unpack('>fffI',f.read(16*count)):
                verts.append((x*.14,y*.14,(z-117)*.14-.5))
                colors.extend([((argb >> s & 255)/255)**2.2 for s in (16,8,0)]+[(argb >> 24)/255])
            for i in range(0,count,4):
                face = list({verts[j]: j for j in range(i,i+4)}.values())
                if len(face) >= 3:
                    faces.append(face)
            mesh = bpy.data.meshes.new(name)
            mesh.from_pydata(verts,[],faces)
            mesh.update()
            col = mesh.color_attributes.new(name='Tint',type='FLOAT_COLOR',domain='POINT')
            col.data.foreach_set('color',colors)
            mat = bpy.data.materials.new(name)
            mat.use_nodes = True
            nodes = mat.node_tree
            tint = nodes.nodes.new('ShaderNodeVertexColor')
            tint.layer_name = 'Tint'
            shader = nodes.nodes['Principled BSDF']
            nodes.links.new(tint.outputs[0],shader.inputs['Emission Color'])
            nodes.links.new(tint.outputs[1],shader.inputs['Alpha'])
            shader.inputs['Base Color'].default_value = (.002,.003,.01,1)
            shader.inputs['Emission Strength'].default_value = 1.5
            mesh.materials.append(mat)
            obj = bpy.data.objects.new(name,mesh)
            scene.collection.objects.link(obj)
            obj.location = center

for name,index in features.items():
    mask = field == index
    for p in np.argwhere(mask):
        center = Vector(p)-Vector((16*n+.5,16*n+.5,1))
        if name == 'prism_cache':
            chest(center)
        elif (work/'rift.bin').exists():
            rift(center)
    field[mask] = 0

# Only generate exposed quads. Preserve one UV square per Minecraft face.
directions = [(0,1,2),(1,2,0),(2,0,1)]
for axis,u,v in directions:
    for side in [-1,1]:
        neighbors = np.roll(field,-side,axis=axis)
        coord = np.transpose(np.nonzero((field!=0)&(neighbors==0)))
        index = field[tuple(coord.T)].astype(np.int32)-1
        centers = coord.astype(np.float32)-np.array([16*n+.5,16*n+.5,1],np.float32)
        centers[:,axis] += side*.5
        basis = np.eye(3,dtype=np.float32)
        a,b = basis[u]*side*.5,basis[v]*.5
        points = (centers[:,None,:]+np.stack((-a-b,a-b,a+b,-a+b))).reshape(-1,3)
        mesh = bpy.data.meshes.new('Strata')
        mesh.vertices.add(len(points))
        mesh.vertices.foreach_set('co',points.ravel())
        mesh.loops.add(len(points))
        mesh.loops.foreach_set('vertex_index',np.arange(len(points),dtype=np.int32))
        mesh.polygons.add(len(index))
        mesh.polygons.foreach_set('loop_start',np.arange(0,len(points),4,dtype=np.int32))
        for m in materials:
            mesh.materials.append(m)
        mesh.polygons.foreach_set('material_index',index)
        mesh.update()
        uv = mesh.uv_layers.new()
        uv.data.foreach_set('uv',np.tile(np.array([0,0,1,0,1,1,0,1],np.float32),len(index)))
        obj = bpy.data.objects.new('Prism Sea',mesh)
        scene.collection.objects.link(obj)

sun = bpy.data.lights.new('Dusk','SUN')
sun.energy = 2.3
sun.color = (1,.82,.72)
sun.angle = .19
lamp = bpy.data.objects.new('Dusk',sun)
scene.collection.objects.link(lamp)
lamp.rotation_euler = (.67,-.44,-.52)
cam = bpy.data.objects.new('Camera',bpy.data.cameras.new('Orbit'))
scene.collection.objects.link(cam)
scene.camera = cam
cam.data.clip_end = 700
scene.use_nodes = True
tree = scene.node_tree
tree.nodes.clear()
layers = tree.nodes.new('CompositorNodeRLayers')
glow = tree.nodes.new('CompositorNodeGlare')
glow.glare_type = 'FOG_GLOW'
glow.inputs['Threshold'].default_value = 1.55
glow.inputs['Size'].default_value = .23
tree.links.new(layers.outputs['Image'],glow.inputs['Image'])
tree.links.new(glow.outputs['Image'],tree.nodes.new('CompositorNodeComposite').inputs[0])
views = [
    ('islands',(-71,85,178),(6,-27,138),25),
    ('bridge',(-54,34,144),(6,-22,151),21),
    ('garden',(-4,8,117),(8,-23,118),20)]
if landmarks:
    views = [
        ('courtyard',(3,-3,131),(16,16,115),24),
        ('chest',(17,10.2,116),(16.5,15.5,114.25),25),
        ('rift',(-9,-25,117),(-11,-12.5,116),24)]
if impact:
    views = [('impact',(55,-65,76),(0,0,21),37),
             ('orbit',(-28,-51,41),(0,0,23),33)]
for name,origin,target,lens in views:
    cam.location = origin
    cam.rotation_euler = (Vector(target)-cam.location).to_track_quat('-Z','Y').to_euler()
    cam.data.lens = lens
    scene.render.filepath = str(out/(name+'.png'))
    bpy.ops.render.render(write_still=True)
