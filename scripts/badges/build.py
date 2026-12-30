"""Models the 15 badges and writes them for the apps. Run it in Blender:

blender -b -t 2 -P build.py -- <outlines.json> <folder for .badge files> [<folder for the .blend and .glb files>]

A .badge file is: "RBDG", vertex count, index count (little-endian int32), then 12 bytes for each
vertex (x, y, z as int16 where 24000 is one unit; material; 3 normal bytes; padding), then uint16 indices.
"""
import json, struct, sys
from pathlib import Path
import bpy, mathutils

source, assets, *extras = map(Path, sys.argv[sys.argv.index("--") + 1:])
extra = extras[0] if extras else None
data = json.loads(source.read_text())
assets.mkdir(parents=True, exist_ok=True)
if extra:
    extra.mkdir(parents=True, exist_ok=True)

HALF = 0.15          # half of the badge's thickness
RIM, STEP, PANEL, SYMBOL, SIDE = range(5)
# rim, step, panel, symbol, side: from the Figma art
COLORS = [
    ["#FF97D5", "#FDBDE4", "#FCD0EC", "#F58FCB", "#E73BA5"],
    ["#95DCFF", "#C4F0FF", "#D3F5FF", "#2BB5FF", "#0085FF"],
    ["#FFE76B", "#FFC800", "#FFD233", "#FF9A08", "#F07800"],
]
TITLES = ["First Listen", "Getting Started", "Finding Rhythm", "Curious Mind", "Wanderer", "Pathfinder", "Regular", "Devoted",
          "Avid Listener", "Seasoned", "Connoisseur", "Virtuoso", "Luminary", "Mastermind", "Immortal"]


def linear(code):
    channels = [int(code[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    return [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in channels] + [1]


def material(family, kind):
    name = f"{('Pink', 'Blue', 'Gold')[family]} {('rim', 'step', 'panel', 'symbol', 'side')[kind]}"
    found = bpy.data.materials.get(name)
    if found:
        return found
    made = bpy.data.materials.new(name)
    made.use_nodes = True
    shader = made.node_tree.nodes["Principled BSDF"]
    shader.inputs["Base Color"].default_value = linear(COLORS[family][kind])
    shader.inputs["Roughness"].default_value = 0.2
    shader.inputs["Coat Weight"].default_value = 1
    return made


def slab(lines, low, high, bevel, rings=3):
    """A flat shape between two heights with rounded edges. Lines inside other lines are holes."""
    curve = bpy.data.curves.new("slab", "CURVE")
    curve.dimensions, curve.fill_mode = "2D", "BOTH"
    curve.extrude = (high - low) / 2 - bevel
    curve.bevel_depth, curve.bevel_resolution, curve.offset = bevel, rings, -bevel
    for line in lines:
        spline = curve.splines.new("POLY")
        spline.points.add(len(line) - 1)
        for point, (x, y) in zip(spline.points, line):
            point.co = (x, y, 0, 1)
        spline.use_cyclic_u = True
    thing = bpy.data.objects.new("slab", curve)
    bpy.context.collection.objects.link(thing)
    mesh = bpy.data.meshes.new_from_object(thing.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    bpy.data.objects.remove(thing)
    mesh.transform(mathutils.Matrix.Translation((0, 0, (low + high) / 2)))
    return mesh


def gather(mesh, kind_of, back, out):
    """Adds the faces that can be seen to `out`, turned to the other side when `back`."""
    mesh.set_sharp_from_angle(angle=0.6)
    mesh.calc_loop_triangles()
    normals = mesh.corner_normals
    for triangle in mesh.loop_triangles:
        kind = kind_of(triangle.normal)
        if kind is None:
            continue
        corners = []
        for vertex, loop in zip(triangle.vertices, triangle.loops):
            p, n = mesh.vertices[vertex].co, normals[loop].vector
            corners.append(((-p.x, p.y, -p.z), (-n.x, n.y, -n.z), kind) if back else (tuple(p), tuple(n), kind))
        out.append(corners)


def badge(index):
    shape, label = data["shapes"][index // 3], data["labels"][index]
    out = []
    # The rim goes through the whole badge, so its outside is the side of the badge.
    gather(slab([shape["outline"], shape["rim"]], -HALF, HALF, 0.032, 4), lambda n: RIM if abs(n.z) > 0.3 else SIDE, False, out)
    for back, engraving, panel in ((False, shape["symbol"], shape["panel"]), (True, label, shape["back"])):
        ink = SIDE if back else SYMBOL  # the darker color keeps the number easy to read
        up = lambda kind: (lambda n: None if n.z < -0.2 else kind)
        wide = [[x * 1.02, y * 1.02] for x, y in shape["rim"]]
        gather(slab([wide, panel], 0.02, HALF - 0.032, 0.013), up(STEP), back, out)
        broad = [[x * 1.02, y * 1.02] for x, y in panel]
        gather(slab([broad, *engraving], 0.02, HALF - 0.055, 0.006 if back else 0.013), lambda n: None if n.z < -0.2 else PANEL if n.z > 0.35 else ink, back, out)
        gather(slab([broad], 0.0, HALF - 0.095, 0.004), up(ink), back, out)
    return out


def write(index, triangles):
    points, indices, seen = [], [], {}
    for corners in triangles:
        for p, n, kind in corners:
            key = (*[round(v * 24000) for v in p], kind, *[max(-127, min(127, round(v * 127))) for v in n])
            if key not in seen:
                seen[key] = len(points)
                points.append(key)
            indices.append(seen[key])
    assert len(points) < 65536
    body = b"RBDG" + struct.pack("<ii", len(points), len(indices))
    body += b"".join(struct.pack("<hhhBbbbxx", *p) for p in points) + struct.pack(f"<{len(indices)}H", *indices)
    (assets / f"badge_{index}.badge").write_bytes(body)
    print(f"badge {index}: {len(points)} vertices, {len(indices) // 3} triangles, {len(body)} bytes")


def show(index, triangles):
    mesh = bpy.data.meshes.new(TITLES[index])
    corners = [c for t in triangles for c in t]
    mesh.from_pydata([c[0] for c in corners], [], [(i, i + 1, i + 2) for i in range(0, len(corners), 3)])
    for kind in range(5):
        mesh.materials.append(material(index % 3, kind))
    for face, t in zip(mesh.polygons, triangles):
        face.material_index, face.use_smooth = t[0][2], True
    mesh.normals_split_custom_set([mathutils.Vector(c[1]) for c in corners])
    thing = bpy.data.objects.new(TITLES[index], mesh)
    bpy.context.collection.objects.link(thing)
    # Blender's up is z, so the badge stands up and faces the camera.
    thing.rotation_euler = (1.5708, 0, 0)
    return thing


bpy.ops.wm.read_factory_settings(use_empty=True)
things = []
for index in range(15):
    triangles = badge(index)
    write(index, triangles)
    if not extra:
        continue
    thing = show(index, triangles)
    things.append(thing)
    bpy.ops.object.select_all(action="DESELECT")
    thing.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(extra / f"badge_{index}.glb"), use_selection=True)
if not extra:
    sys.exit()
for index, thing in enumerate(things):
    thing.location = ((index % 5) * 2.2, 0, -(index // 5) * 2.4)
    twin = thing.copy()
    twin.location.x += 11.6
    twin.rotation_euler = (1.5708, 0, 3.14159 - 0.45)
    thing.rotation_euler = (1.5708, 0, 0.45)
    bpy.context.collection.objects.link(twin)

scene = bpy.context.scene
world = bpy.data.worlds.new("Studio")
scene.world = world
world.use_nodes = True
world.node_tree.nodes["Background"].inputs[0].default_value = (0.9, 0.93, 1, 1)
world.node_tree.nodes["Background"].inputs[1].default_value = 0.7
for place, power, size in (((4, -9, 6), 900, 5), ((18, -8, 3), 900, 4)):
    light = bpy.data.objects.new("Softbox", bpy.data.lights.new("Softbox", "AREA"))
    light.data.energy, light.data.size, light.location = power, size, place
    light.rotation_euler = (mathutils.Vector((10, 0, -2)) - light.location).to_track_quat("-Z", "Y").to_euler()
    scene.collection.objects.link(light)
camera = bpy.data.objects.new("Camera", bpy.data.cameras.new("Camera"))
camera.data.type, camera.data.ortho_scale = "ORTHO", 23
camera.location, camera.rotation_euler = (10.2, -20, -2.4), (1.5708, 0, 0)
scene.collection.objects.link(camera)
scene.camera = camera
scene.render.engine = "CYCLES"
scene.cycles.samples = 48
scene.render.film_transparent = False
scene.view_settings.view_transform = "Standard"
scene.render.resolution_x, scene.render.resolution_y = 2300, 760
bpy.ops.wm.save_as_mainfile(filepath=str(extra / "raven-badges.blend"))
