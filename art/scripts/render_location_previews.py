"""Renders a cut-away overview of each case location from the app's own GLB models.

Used for the location pictures on Generate a case (res/drawable-nodpi/location_<id>.webp).
layouts.json holds each room's size and furniture (id, x, z) from engine/scene/CaseCatalog.kt.
    blender -b --factory-startup --python art/scripts/render_location_previews.py --         layouts.json app/src/main/assets/models out_dir [ids,comma,separated]
Then resize to 960x540 and save as WebP.
"""
import bpy, bmesh, json, math, sys
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:]
layouts_path, models, out_dir = argv[0], argv[1], argv[2]
only = set(argv[3].split(",")) if len(argv) > 3 and argv[3] else None
layouts = json.load(open(layouts_path))

def pick(enum_owner, prop, wanted):
    ids = [i.identifier for i in enum_owner.bl_rna.properties[prop].enum_items]
    for w in wanted:
        if w in ids: return w
    return ids[0]

for lid, L in layouts.items():
    if only and lid not in only: continue
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    W, D, H = L["W"], L["D"], L["H"]
    bpy.ops.import_scene.gltf(filepath=f"{models}/environments/{lid}.glb")
    rooms = [o for o in sc.objects if o.type == 'MESH']
    for room in rooms:
        bm = bmesh.new(); bm.from_mesh(room.data)
        mw = room.matrix_world
        bm.transform(mw); room.matrix_world = __import__('mathutils').Matrix.Identity(4); mw = room.matrix_world
        # Slice off the near (east, south) walls and the ceiling cleanly.
        for co, no in (((W - 0.02, 0, 0), (1, 0, 0)), ((0, -(D - 0.02), 0), (0, -1, 0)), ((0, 0, H - 0.04), (0, 0, 1))):
            geom = bm.verts[:] + bm.edges[:] + bm.faces[:]
            bmesh.ops.bisect_plane(bm, geom=geom, plane_co=co, plane_no=no, clear_outer=True)
        kill = []
        for f in bm.faces:
            c = mw @ f.calc_center_median(); n = (mw.to_3x3() @ f.normal).normalized()
            if (c.z > H - 0.05 and n.z < -0.5) \
               or (c.z > H - 0.75 and c.x > 0.35 and c.y < -0.35) \
               or (c.z > 0.03 and (c.x > W - 0.3 or c.y < -(D - 0.3))) \
               or c.y < -D - 0.05 or c.x > W + 0.05 \
               or (c.z > 2.3 and c.x > 0.6 and c.y < -0.6) \
               or c.x < -0.25 or c.y > 0.25 \
               or c.z > H + 0.01:
                kill.append(f)
        bmesh.ops.delete(bm, geom=kill, context='FACES')
        bm.to_mesh(room.data); bm.free()
    for f in L["furniture"]:
        before = set(sc.objects)
        bpy.ops.import_scene.gltf(filepath=f"{models}/furniture/{f['id']}.glb")
        for o in set(sc.objects) - before:
            if o.parent is None:
                o.location = (o.location.x + f["x"], o.location.y - f["z"], o.location.z)

    # Light: soft sun plus a cool ambient fill.
    world = bpy.data.worlds.new("w"); sc.world = world; world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    bg.inputs[0].default_value = (0.62, 0.66, 0.72, 1); bg.inputs[1].default_value = 0.9
    sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", 'SUN')); sc.collection.objects.link(sun)
    sun.data.energy = 3.2; sun.data.angle = math.radians(12)
    sun.rotation_euler = (math.radians(38), math.radians(-18), math.radians(30))

    # Orthographic camera from the south-east (door side), looking down at ~35 degrees.
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); sc.collection.objects.link(cam); sc.camera = cam
    cam.data.type = 'ORTHO'
    target = Vector((W / 2, -D / 2, 0.6))
    direction = Vector((1.0, -1.0, 1.05)).normalized()
    cam.location = target + direction * 40
    cam.rotation_euler = (-direction).to_track_quat('-Z', 'Y').to_euler()
    bpy.context.view_layer.update()
    inv = cam.matrix_world.inverted()
    corners = [inv @ Vector((x, y, z)) for x in (0, W) for y in (0, -D) for z in (0, min(H, 2.4))]
    xs = [c.x for c in corners]; ys = [c.y for c in corners]
    aspect = 16 / 9
    cam.data.ortho_scale = max(max(xs) - min(xs), (max(ys) - min(ys)) * aspect) * 1.06
    cam.data.shift_x = (max(xs) + min(xs)) / 2 / cam.data.ortho_scale
    cam.data.shift_y = (max(ys) + min(ys)) / 2 / cam.data.ortho_scale
    cam.data.clip_end = 200

    r = sc.render
    try:
        r.engine = pick(bpy.types.RenderSettings, "engine", ["BLENDER_EEVEE", "BLENDER_EEVEE_NEXT"])
    except TypeError as e:
        print("engine", e)
    r.resolution_x, r.resolution_y, r.resolution_percentage = 1280, 720, 100
    r.film_transparent = True
    r.image_settings.file_format = 'PNG'; r.image_settings.color_mode = 'RGBA'
    try: sc.view_settings.view_transform = "Standard"
    except Exception as e: print("view", e)
    try:
        sc.eevee.taa_render_samples = 32
        sc.eevee.use_shadows = True
    except Exception: pass
    r.filepath = f"{out_dir}/{lid}.png"
    bpy.ops.render.render(write_still=True)
    print("RENDERED", lid)
