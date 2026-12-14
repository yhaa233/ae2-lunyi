"""Blender 4.5: blender -b --factory-startup -P tools/render_prism_ascent.py"""
from collections import defaultdict
import json
import os
from pathlib import Path
from zipfile import ZipFile

import bpy
from mathutils import Vector

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / 'build/prism_ascent'
DRAFT = os.environ.get('PRISM_DRAFT') == '1'
OUT = WORK if DRAFT else ROOT / 'art/prism_ascent'
blocks = {(x, y, z): b for x, y, z, b in json.loads((WORK/'layout.json').read_text())}
textures = ZipFile(next((ROOT/'build/moddev/artifacts').glob('*client-extra*.jar')))
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 3 if DRAFT else 16
scene.cycles.use_denoising = True
scene.cycles.max_bounces = 2
scene.cycles.transparent_max_bounces = 26
scene.cycles.sample_clamp_indirect = 3
scene.render.resolution_percentage = 45 if DRAFT else 100
scene.render.image_settings.file_format = 'PNG'
scene.render.image_settings.color_mode = 'RGB'
scene.view_settings.view_transform = 'AgX'
scene.view_settings.look = 'AgX - Medium High Contrast'
scene.view_settings.exposure = -1.05
scene.world = bpy.data.worlds.new('Indigo')
scene.world.use_nodes = True
scene.world.node_tree.nodes['Background'].inputs[0].default_value = (.012, .017, .065, 1)


def material(name):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    tree = m.node_tree
    bsdf = tree.nodes['Principled BSDF']
    path = WORK/(name+'.png')
    path.write_bytes(textures.read('assets/minecraft/textures/block/'+path.name))
    tex = tree.nodes.new('ShaderNodeTexImage')
    tex.image = bpy.data.images.load(str(path))
    tex.interpolation = 'Closest'
    tex.location = (-550, 100)
    frames = tex.image.size[1] // tex.image.size[0]
    if frames > 1:
        scale = tree.nodes.new('ShaderNodeVectorMath')
        scale.operation = 'MULTIPLY'
        scale.inputs[1].default_value = (1, 1/frames, 1)
        tree.links.new(tree.nodes.new('ShaderNodeTexCoord').outputs['UV'], scale.inputs[0])
        tree.links.new(scale.outputs[0], tex.inputs[0])
    tree.links.new(tex.outputs[0], bsdf.inputs['Base Color'])
    tree.links.new(tex.outputs[0], bsdf.inputs['Emission Color'])
    bsdf.inputs['Roughness'].default_value = .56
    strength = .10
    if name == 'gold_block':
        bsdf.inputs['Metallic'].default_value = .55
        strength = .46
    if 'froglight' in name or name == 'sea_lantern':
        strength = 2.25
    if 'stained_glass' in name:
        strength = .65
        tree.links.new(tex.outputs[1], bsdf.inputs['Alpha'])
    bsdf.inputs['Emission Strength'].default_value = strength
    return m


# Strip concealed faces, keeping the borders between different types of stained glass.
corners = [(-1,-1,-1),(1,-1,-1),(1,1,-1),(-1,1,-1),(-1,-1,1),(1,-1,1),(1,1,1),(-1,1,1)]
sides = [(0,3,2,1),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)]
dirs = [(0,0,-1),(0,0,1),(0,-1,0),(1,0,0),(0,1,0),(-1,0,0)]
groups = defaultdict(list)
for (x,y,z), block in blocks.items():
    for i, (dx,dy,dz) in enumerate(dirs):
        other = blocks.get((x+dx,y+dy,z+dz))
        if other and (other == block or 'glass' not in other):
            continue
        name = block
        if block.endswith('froglight') or block == 'quartz_block':
            name += '_top' if i < 2 else '_side'
        layer = 'emitter' if z <= 18 else 'crown' if z >= 111 else 'cloud'
        groups[layer, name].append((x,y,z,i))

materials = {}
for (layer, name), faces in groups.items():
    verts = []
    for x,y,z,i in faces:
        for index in sides[i]:
            a,b,c = corners[index]
            verts.append((x+a*.5,y+b*.5,z+c*.5))
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], [(i,i+1,i+2,i+3) for i in range(0, len(verts), 4)])
    uv = mesh.uv_layers.new()
    uv.data.foreach_set('uv', [0.,0.,1.,0.,1.,1.,0.,1.]*len(faces))
    mesh.update()
    obj = bpy.data.objects.new(layer+' '+name, mesh)
    scene.collection.objects.link(obj)
    if name not in materials:
        materials[name] = material(name)
    mesh.materials.append(materials[name])


def aim(obj, target):
    obj.rotation_euler = (Vector(target)-obj.location).to_track_quat('-Z', 'Y').to_euler()


for pos, color, power in [((-60,-86,167), (1,.82,.76), 270000),
                          ((80,50,84), (.37,.60,1), 230000),
                          ((-12,-48,42), (.70,.83,1), 110000)]:
    lamp = bpy.data.lights.new('Softbox', 'AREA')
    lamp.color, lamp.energy, lamp.size = color, power, 80
    obj = bpy.data.objects.new('Softbox', lamp)
    scene.collection.objects.link(obj)
    obj.location = pos
    aim(obj, (0,0,60))

scene.use_nodes = True
tree = scene.node_tree
tree.nodes.clear()
image = tree.nodes.new('CompositorNodeRLayers')
glow = tree.nodes.new('CompositorNodeGlare')
glow.glare_type = 'FOG_GLOW'
glow.quality = 'HIGH'
glow.inputs['Threshold'].default_value = 1.25
glow.inputs['Size'].default_value = .3
tree.links.new(image.outputs['Image'], glow.inputs['Image'])
tree.links.new(glow.outputs['Image'], tree.nodes.new('CompositorNodeComposite').inputs[0])
cam = bpy.data.objects.new('View', bpy.data.cameras.new('Lens'))
scene.collection.objects.link(cam)
scene.camera = cam
cam.data.clip_end = 700
cam.data.type = 'ORTHO'
for name, pos, center, scale, size in [
    ('overview', (101,-205,155), 61, 167, (1440,1800)),
    ('crown', (0,-.01,244), 116, 128, (1500,1500)),
    ('emitter', (0,-.01,175), 8, 121, (1500,1500)),
    ('below', (0,70,60), 116, 140, (1500,1500)),
]:
    cam.location = pos
    aim(cam, (0,24 if name == 'below' else 0,center))
    cam.data.ortho_scale = scale
    scene.render.resolution_x, scene.render.resolution_y = size
    for obj in scene.objects:
        if obj.type == 'MESH':
            obj.hide_render = (name == 'emitter' and not obj.name.startswith('emitter')
                               or name == 'below' and obj.name.startswith('emitter'))
    if name == 'below':
        cam.data.type = 'PERSP'
        cam.data.lens = 20
    scene.render.filepath = str(OUT/(name+'.png'))
    bpy.ops.render.render(write_still=True)
