"""Run ExportPrismMesh from the project root, then Blender 4.5 -b -P tools/render_prism_rotors.py."""
import os
from pathlib import Path
import struct

import bpy
from mathutils import Vector

root = Path(__file__).resolve().parents[1]
out = root/'art/prism_ascent'
work = root/'build/prism_ascent'
movie = os.environ.get('PRISM_MOVIE') == '1'
draft = os.environ.get('PRISM_DRAFT') == '1'
jump = os.environ.get('PRISM_JUMP') == '1'
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 2 if movie or draft else 12
scene.cycles.max_bounces = 1
scene.cycles.transparent_max_bounces = 24
scene.cycles.use_denoising = not movie
scene.render.resolution_x, scene.render.resolution_y = (640,800) if draft or movie else (1440,1800)
scene.render.resolution_percentage = 100
scene.render.fps = 20
scene.frame_start, scene.frame_end = 1, 240
scene.view_settings.view_transform = 'Standard'
scene.world = bpy.data.worlds.new('Night')
scene.world.use_nodes = True
scene.world.node_tree.nodes['Background'].inputs[0].default_value = (.0025,.004,.022,1)

with (work/('jump.bin' if jump else 'rotors.bin')).open('rb') as f:
    while raw := f.read(2):
        name = f.read(int.from_bytes(raw,'big')).decode()
        period, count = struct.unpack('>ii',f.read(8))
        verts, colors, faces = [], [], []
        for x,y,z,argb in struct.iter_unpack('>fffI',f.read(16*count)):
            verts.append((x,y,z))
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
        tree = mat.node_tree
        tint = tree.nodes.new('ShaderNodeVertexColor')
        tint.layer_name = 'Tint'
        shader = tree.nodes['Principled BSDF']
        tree.links.new(tint.outputs[0],shader.inputs['Base Color'])
        tree.links.new(tint.outputs[0],shader.inputs['Emission Color'])
        tree.links.new(tint.outputs[1],shader.inputs['Alpha'])
        shader.inputs['Emission Strength'].default_value = 1.6 if name in ('STARS','DUST') else .86
        shader.inputs['Roughness'].default_value = .48
        mesh.materials.append(mat)
        obj = bpy.data.objects.new(name,mesh)
        scene.collection.objects.link(obj)
        if period:
            obj.driver_add('rotation_euler',2).driver.expression = f'(frame-1)*10*2*pi/({period})'

cam = bpy.data.objects.new('Camera',bpy.data.cameras.new('Ortho'))
scene.collection.objects.link(cam)
scene.camera = cam
cam.data.type = 'ORTHO'
cam.data.clip_end = 650
cam.data.ortho_scale = 166
cam.location = (100,-205,161)
if jump:
    scene.render.resolution_x, scene.render.resolution_y = (960,720) if draft else (1920,1440)
    cam.data.ortho_scale = 247
    cam.location = (54,-251,141)
cam.rotation_euler = (Vector((0,0,80 if jump else 62))-cam.location).to_track_quat('-Z','Y').to_euler()
scene.use_nodes = True
tree = scene.node_tree
tree.nodes.clear()
image = tree.nodes.new('CompositorNodeRLayers')
glow = tree.nodes.new('CompositorNodeGlare')
glow.glare_type = 'FOG_GLOW'
glow.inputs['Threshold'].default_value = .79
glow.inputs['Size'].default_value = .25
tree.links.new(image.outputs['Image'],glow.inputs['Image'])
tree.links.new(glow.outputs['Image'],tree.nodes.new('CompositorNodeComposite').inputs[0])
if os.environ.get('PRISM_ICON') == '1':
    scene.render.resolution_x = scene.render.resolution_y = 64
    scene.cycles.samples = 64
    scene.cycles.use_denoising = False
    scene.render.film_transparent = True
    scene.render.image_settings.color_mode = 'RGBA'
    scene.use_nodes = False
    cam.data.ortho_scale = 154
    scene.render.filepath = str(root/'src/main/resources/assets/ae2_lunyi/textures/item/prism_builder.png')
    bpy.ops.render.render(write_still=True)
elif movie:
    scene.render.use_persistent_data = True
    scene.render.image_settings.file_format = 'FFMPEG'
    scene.render.ffmpeg.format = 'MPEG4'
    scene.render.ffmpeg.codec = 'H264'
    scene.render.ffmpeg.constant_rate_factor = 'HIGH'
    scene.render.filepath = str(out/'prism_loop_10x.mp4')
    bpy.ops.render.render(animation=True)
else:
    scene.render.filepath = str((work if draft else out)/('jump.png' if jump else 'formed.png'))
    bpy.ops.render.render(write_still=True)
