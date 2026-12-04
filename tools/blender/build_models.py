"""
Aurora Music – procedural 3D assets.

Run headless:
  blender -b --factory-startup -P tools/blender/build_models.py -- <assets_dir> [preview_dir]

Builds two scenes (DJ turntable + "Beat Bot" dance stage) from primitives and modifiers,
bakes per-vertex ambient occlusion with ray casts, and exports every object into a small
binary mesh format (.amsh) read by com.example.mp3.gl.Mesh. Also prefilters a CC0 studio
HDRI (Poly Haven) into a mip chain for image-based lighting (env.bin) and copies the
CC0 walnut texture.

Mesh format (little endian):
  'AMS2' int32 objectCount
  per object:
    uint16 nameLen, utf8 name
    float32[3] pivot (Y-up, app space)
    int32 material, float32[4] rgba, float32 roughness, float32 metallic, float32 clearcoat
    int32 vertexCount, int32 indexCount
    float32[vertexCount*7]  (position xyz relative to pivot, normal xyz, ambient occlusion)
    uint16 indices
Env format: 'ENV1' int32 levels, per level int32 w, int32 h, float16[w*h*3]
"""
import bpy
import bmesh
import math
import os
import random
import shutil
import struct
import sys

import numpy as np
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree

# material ids understood by the app shader
(STD, VINYL, LABEL, EMISSIVE, METAL, PLASTIC, TINT, FLOOR, TINT2,
 WOOD, BRUSHED, FELT, GLASS, BRUSHED_RADIAL) = range(14)

HERE = os.path.dirname(os.path.abspath(__file__))
CC0 = os.path.join(HERE, "cc0")
HDRI = os.path.join(CC0, "studio_small_09_1k.hdr")
WOODTEX = os.path.join(CC0, "walnut_veneer_diff_1k.jpg")

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
ASSETS = argv[0] if argv else os.path.join(HERE, "out")
OUT = os.path.join(ASSETS, "models")
PREVIEW = argv[1] if len(argv) > 1 else None
os.makedirs(OUT, exist_ok=True)


# ---------------------------------------------------------------------------- helpers

def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def tag(obj, mat, color, rough=0.5, metal=0.0, cc=0.0, smooth=True, sharp_angle=None, aog="main"):
    obj["mat"] = mat
    obj["rgba"] = list(color) + ([1.0] if len(color) == 3 else [])
    obj["rough"] = rough
    obj["metal"] = metal
    obj["cc"] = cc
    obj["aog"] = aog
    me = obj.data
    if smooth:
        me.shade_smooth()
        if sharp_angle is not None:
            me.set_sharp_from_angle(angle=math.radians(sharp_angle))
    else:
        me.shade_flat()
    return obj


def link(obj):
    bpy.context.scene.collection.objects.link(obj)
    return obj


def mesh_obj(name, bm):
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    return link(bpy.data.objects.new(name, me))


def cylinder(name, r, depth, loc=(0, 0, 0), segs=64, rot=None):
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, cap_tris=False, segments=segs,
                          radius1=r, radius2=r, depth=depth)
    o = mesh_obj(name, bm)
    o.location = loc
    if rot:
        o.rotation_euler = rot
    return o


def cone(name, r1, r2, depth, loc=(0, 0, 0), segs=48, rot=None):
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, cap_tris=False, segments=segs,
                          radius1=r1, radius2=r2, depth=depth)
    o = mesh_obj(name, bm)
    o.location = loc
    if rot:
        o.rotation_euler = rot
    return o


def sphere(name, r=1.0, scale=(1, 1, 1), loc=(0, 0, 0), segs=48, rings=24):
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=segs, v_segments=rings, radius=r)
    bmesh.ops.scale(bm, vec=Vector(scale), verts=bm.verts)
    o = mesh_obj(name, bm)
    o.location = loc
    return o


def box(name, size, loc=(0, 0, 0), bevel=0.0, segs=4):
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    o = mesh_obj(name, bm)
    o.location = loc
    if bevel > 0:
        m = o.modifiers.new("bevel", "BEVEL")
        m.width = bevel
        m.segments = segs
        m.limit_method = 'ANGLE'
    return o


def torus(name, major, minor, loc=(0, 0, 0), rot=None, keep=None, segs=64, rings=24):
    bm = bmesh.new()
    for i in range(segs):
        a = 2 * math.pi * i / segs
        for j in range(rings):
            b = 2 * math.pi * j / rings
            x = (major + minor * math.cos(b)) * math.cos(a)
            y = (major + minor * math.cos(b)) * math.sin(a)
            z = minor * math.sin(b)
            bm.verts.new((x, y, z))
    bm.verts.ensure_lookup_table()
    for i in range(segs):
        for j in range(rings):
            a = i * rings + j
            b = ((i + 1) % segs) * rings + j
            c = ((i + 1) % segs) * rings + (j + 1) % rings
            d = i * rings + (j + 1) % rings
            bm.faces.new((bm.verts[a], bm.verts[b], bm.verts[c], bm.verts[d]))
    if keep:
        kill = [v for v in bm.verts if not keep(v.co)]
        bmesh.ops.delete(bm, geom=kill, context='VERTS')
    o = mesh_obj(name, bm)
    o.location = loc
    if rot:
        o.rotation_euler = rot
    return o


def tube(name, points, radius, segs=20):
    """Swept circle along a polyline (smooth bends)."""
    bm = bmesh.new()
    rings = []
    pts = [Vector(p) for p in points]
    for i, p in enumerate(pts):
        if i == 0:
            t = (pts[1] - pts[0]).normalized()
        elif i == len(pts) - 1:
            t = (pts[-1] - pts[-2]).normalized()
        else:
            t = ((pts[i + 1] - pts[i]).normalized() + (pts[i] - pts[i - 1]).normalized()).normalized()
        up = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0))
        n = t.cross(up).normalized()
        b = t.cross(n).normalized()
        ring = []
        for k in range(segs):
            a = 2 * math.pi * k / segs
            ring.append(bm.verts.new(p + (n * math.cos(a) + b * math.sin(a)) * radius))
        rings.append(ring)
    for i in range(len(rings) - 1):
        for k in range(segs):
            bm.faces.new((rings[i][k], rings[i][(k + 1) % segs], rings[i + 1][(k + 1) % segs], rings[i + 1][k]))
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    return mesh_obj(name, bm)


def bezier(p0, p1, p2, p3, n=24):
    out = []
    for i in range(n + 1):
        t = i / n
        a = (1 - t) ** 3
        b = 3 * (1 - t) ** 2 * t
        c = 3 * (1 - t) * t * t
        d = t ** 3
        out.append(tuple(a * p0[k] + b * p1[k] + c * p2[k] + d * p3[k] for k in range(3)))
    return out


def subsurf(o, levels=2):
    m = o.modifiers.new("sub", "SUBSURF")
    m.levels = levels
    m.render_levels = levels
    return o


def set_origin(o, world_point):
    """Moves the object origin (pivot) to a world-space point without moving geometry."""
    bpy.context.view_layer.update()
    mw = o.matrix_world.copy()
    local = mw.inverted() @ Vector(world_point)
    o.data.transform(Matrix.Translation(-local))
    o.matrix_world = mw @ Matrix.Translation(local)


def join(name, objs):
    """Applies modifiers and merges several objects into one mesh."""
    deps = bpy.context.evaluated_depsgraph_get()
    bm = bmesh.new()
    for o in objs:
        eo = o.evaluated_get(deps)
        me = eo.to_mesh()
        me.transform(o.matrix_world)
        m2 = me.copy()
        eo.to_mesh_clear()
        bm.from_mesh(m2)
        bpy.data.meshes.remove(m2)
    for o in objs:
        bpy.data.objects.remove(o, do_unlink=True)
    return mesh_obj(name, bm)


def densify(o, maxlen):
    """Applies modifiers and splits long edges so per-vertex AO has enough resolution."""
    deps = bpy.context.evaluated_depsgraph_get()
    eo = o.evaluated_get(deps)
    me = eo.to_mesh()
    bm = bmesh.new()
    bm.from_mesh(me)
    eo.to_mesh_clear()
    o.modifiers.clear()
    bmesh.ops.triangulate(bm, faces=bm.faces[:])
    for _ in range(8):
        long = [e for e in bm.edges if e.calc_length() > maxlen]
        if not long:
            break
        bmesh.ops.subdivide_edges(bm, edges=long, cuts=1)
        bmesh.ops.triangulate(bm, faces=bm.faces[:])
    bm.to_mesh(o.data)
    bm.free()
    return o


# ---------------------------------------------------------------------------- ambient occlusion

def _hemisphere(n):
    rnd = random.Random(7)
    dirs = []
    for i in range(n):  # cosine-weighted, stratified
        u = (i + rnd.random()) / n
        v = rnd.random()
        r = math.sqrt(u)
        a = 2 * math.pi * v
        dirs.append(Vector((r * math.cos(a), r * math.sin(a), math.sqrt(max(0.0, 1 - u)))))
    return dirs


HEMI = _hemisphere(40)


def build_bvh(objs, group):
    deps = bpy.context.evaluated_depsgraph_get()
    verts, tris = [], []
    for o in objs:
        if group not in str(o.get("aog", "main")).split(","):
            continue
        eo = o.evaluated_get(deps)
        me = eo.to_mesh()
        me.calc_loop_triangles()
        base = len(verts)
        mw = o.matrix_world
        verts.extend(mw @ v.co for v in me.vertices)
        tris.extend(tuple(base + i for i in t.vertices) for t in me.loop_triangles)
        eo.to_mesh_clear()
    return BVHTree.FromPolygons(verts, tris) if tris else None


def occlusion(bvh, p, n, dist):
    if bvh is None:
        return 1.0
    q = Vector((0, 0, 1)).rotation_difference(n)
    origin = p + n * 0.002
    hit = 0.0
    for d in HEMI:
        loc, _, _, t = bvh.ray_cast(origin, q @ d, dist)
        if loc is not None:
            hit += 1.0 - (t / dist) ** 2
    return max(0.0, 1.0 - hit / len(HEMI))


# ---------------------------------------------------------------------------- export

def to_app(v):  # Blender Z-up -> app Y-up
    return (v[0], v[2], -v[1])


def export(path, objs, ao_dist):
    deps = bpy.context.evaluated_depsgraph_get()
    bvhs = {}
    with open(path, "wb") as f:
        f.write(b"AMS2")
        f.write(struct.pack("<i", len(objs)))
        total = 0
        for o in objs:
            group = str(o.get("aog", "main")).split(",")[0]
            if group not in bvhs:
                bvhs[group] = build_bvh(objs, group)
            bvh = bvhs[group] if not o.get("no_ao") else None
            eo = o.evaluated_get(deps)
            me = eo.to_mesh()
            me.calc_loop_triangles()
            mw = o.matrix_world
            pivot = mw.translation.copy()
            nm = mw.to_3x3().inverted().transposed()
            normals = me.corner_normals
            verts, index, lookup = [], [], {}
            for tri in me.loop_triangles:
                for li in tri.loops:
                    wco = mw @ me.vertices[me.loops[li].vertex_index].co
                    co = wco - pivot
                    n = (nm @ normals[li].vector).normalized()
                    key = (round(co.x, 5), round(co.y, 5), round(co.z, 5),
                           round(n.x, 3), round(n.y, 3), round(n.z, 3))
                    idx = lookup.get(key)
                    if idx is None:
                        idx = len(verts)
                        lookup[key] = idx
                        ao = occlusion(bvh, wco, n, ao_dist)
                        verts.append(to_app(co) + to_app(n) + (ao,))
                    index.append(idx)
            eo.to_mesh_clear()
            assert len(verts) <= 65535, o.name
            name = o.name.encode("utf-8")
            f.write(struct.pack("<H", len(name)))
            f.write(name)
            f.write(struct.pack("<3f", *to_app(pivot)))
            rgba = list(o.get("rgba", [0.8, 0.8, 0.8, 1.0]))
            f.write(struct.pack("<i4f3f", int(o.get("mat", STD)), *rgba,
                                float(o.get("rough", 0.5)), float(o.get("metal", 0.0)), float(o.get("cc", 0.0))))
            f.write(struct.pack("<ii", len(verts), len(index)))
            for v in verts:
                f.write(struct.pack("<7f", *v))
            f.write(struct.pack("<%dH" % len(index), *index))
            total += len(index) // 3
        print("exported %s: %d objects, %d triangles" % (os.path.basename(path), len(objs), total))


# ---------------------------------------------------------------------------- environment (IBL)

def _blur_latlong(img, sigma_deg):
    """Gaussian blur on an equirect image; horizontal sigma widened toward the poles."""
    if sigma_deg <= 0:
        return img
    h, w, _ = img.shape
    out = np.empty_like(img)
    freqs = np.fft.rfftfreq(w)
    lat = (0.5 - (np.arange(h) + 0.5) / h) * math.pi
    for y in range(h):
        sx = sigma_deg / max(math.cos(lat[y]), 0.08) * w / 360.0
        sx = min(sx, w)
        tf = np.exp(-2 * (math.pi ** 2) * (sx ** 2) * freqs ** 2)
        out[y] = np.fft.irfft(np.fft.rfft(img[y], axis=0) * tf[:, None], n=w, axis=0)
    sy = sigma_deg * h / 180.0
    pad = int(min(h, 3 * sy + 1))
    padded = np.concatenate([out[pad - 1::-1] if pad else out[:0], out, out[:-pad - 1:-1] if pad else out[:0]], axis=0)
    k = np.arange(-pad, pad + 1)
    ker = np.exp(-0.5 * (k / max(sy, 1e-3)) ** 2)
    ker /= ker.sum()
    res = np.zeros_like(out)
    for i, kv in enumerate(ker):
        res += kv * padded[i:i + h]
    return res


def _downsample(img, w, h):
    H, W, _ = img.shape
    fy, fx = H // h, W // w
    return img[:h * fy, :w * fx].reshape(h, fy, w, fx, 3).mean(axis=(1, 3))


def bake_env():
    img = bpy.data.images.load(HDRI)
    W, H = img.size
    px = np.array(img.pixels[:], dtype=np.float32).reshape(H, W, 4)[::-1, :, :3]  # top row first
    px = np.minimum(px, 60.0)
    sigmas = [0, 2.5, 6, 12, 22, 34, 48, 62, 75, 85]
    levels = []
    w, h = 512, 256
    for i, s in enumerate(sigmas):
        lw, lh = max(1, w >> i), max(1, h >> i)
        work_w = max(64, lw * 2) if s > 0 else lw
        src = _downsample(px, work_w, work_w // 2)
        b = _blur_latlong(src, s)
        levels.append(_downsample(b, lw, lh) if (lw, lh) != (work_w, work_w // 2) else b)
    path = os.path.join(ASSETS, "env.bin")
    with open(path, "wb") as f:
        f.write(b"ENV1")
        f.write(struct.pack("<i", len(levels)))
        for lv in levels:
            lh, lw, _ = lv.shape
            f.write(struct.pack("<ii", lw, lh))
            f.write(np.ascontiguousarray(lv, dtype="<f2").tobytes())
    print("env: %d levels, %d bytes" % (len(levels), os.path.getsize(path)))


def copy_textures():
    os.makedirs(os.path.join(ASSETS, "tex"), exist_ok=True)
    img = bpy.data.images.load(WOODTEX)
    img.scale(512, 512)
    img.filepath_raw = os.path.join(ASSETS, "tex", "walnut.jpg")
    img.file_format = 'JPEG'
    bpy.context.scene.render.image_settings.quality = 88
    img.save()


# ---------------------------------------------------------------------------- turntable

def build_turntable():
    reset()
    R = 1.0                     # record radius
    C = Vector((-0.28, 0, 0))   # platter centre (x, y)
    top = 0.26                  # top plate height

    plinth = box("plinth", (2.95, 2.45, 0.24), (0, 0, 0.12), bevel=0.035, segs=4)
    densify(plinth, 0.18)
    tag(plinth, WOOD, (0.55, 0.36, 0.22), rough=0.42, cc=0.7, sharp_angle=40)

    plate = box("plate", (2.83, 2.33, 0.03), (0, 0, top - 0.015), bevel=0.008, segs=2)
    densify(plate, 0.07)
    tag(plate, BRUSHED, (0.035, 0.035, 0.04), rough=0.3, metal=1.0, sharp_angle=40)

    feet = []
    for sx in (-1, 1):
        for sy in (-1, 1):
            feet.append(cylinder("foot", 0.17, 0.08, (sx * 1.2, sy * 0.96, -0.035), segs=40))
    foot = join("feet", feet)
    m = foot.modifiers.new("bevel", "BEVEL")
    m.width = 0.015
    m.segments = 3
    tag(foot, METAL, (0.9, 0.9, 0.92), rough=0.12, metal=1.0, sharp_angle=50)

    platter = cylinder("platter", 1.08, 0.075, (C.x, C.y, top + 0.0375), segs=128)
    m = platter.modifiers.new("bevel", "BEVEL")
    m.width = 0.012
    m.segments = 3
    m.limit_method = 'ANGLE'
    tag(platter, METAL, (0.92, 0.92, 0.94), rough=0.14, metal=1.0, sharp_angle=50)
    dots = []
    for i in range(90):
        a = 2 * math.pi * i / 90
        d = box("dot", (0.022, 0.016, 0.018),
                (C.x + math.cos(a) * 1.082, C.y + math.sin(a) * 1.082, top + 0.0375 + (0.02 if i % 2 else -0.02)))
        d.rotation_euler = (0, 0, a)
        dots.append(d)
    strobe = join("strobe", dots)
    set_origin(strobe, (C.x, C.y, top))
    tag(strobe, METAL, (0.25, 0.25, 0.27), rough=0.3, metal=1.0, smooth=False)

    mat_h = 0.012
    mat = cylinder("mat", 1.03, mat_h, (C.x, C.y, top + 0.075 + mat_h / 2), segs=128)
    tag(mat, FELT, (0.03, 0.03, 0.032), rough=0.95)

    rz = top + 0.075 + mat_h
    record = cylinder("record", R, 0.014, (C.x, C.y, rz + 0.007), segs=160)
    m = record.modifiers.new("bevel", "BEVEL")
    m.width = 0.005
    m.segments = 2
    tag(record, VINYL, (0.01, 0.01, 0.012), rough=0.2, cc=0.3, sharp_angle=60)

    label = cylinder("label", 0.34, 0.003, (C.x, C.y, rz + 0.0155), segs=96)
    tag(label, LABEL, (1, 1, 1), rough=0.55, sharp_angle=60)

    spindle = cylinder("spindle", 0.022, 0.07, (C.x, C.y, rz + 0.035), segs=24)
    tag(spindle, METAL, (0.95, 0.95, 0.97), rough=0.06, metal=1.0)

    for o in (record, label, spindle, mat, platter):
        set_origin(o, (C.x, C.y, rz))
    record["no_ao"] = 1  # spins: AO would rotate with it
    label["no_ao"] = 1

    # ----- tonearm (pivot at the bearing, rotates around vertical axis)
    P = Vector((C.x + 1.34, C.y + 0.86, top))
    base = join("arm_base", [cylinder("b1", 0.21, 0.04, (P.x, P.y, top + 0.02), segs=64),
                             cylinder("b2", 0.16, 0.03, (P.x, P.y, top + 0.055), segs=64)])
    m = base.modifiers.new("bevel", "BEVEL")
    m.width = 0.006
    m.segments = 2
    tag(base, BRUSHED_RADIAL, (0.75, 0.75, 0.78), rough=0.28, metal=1.0, sharp_angle=40)
    set_origin(base, P)

    arm_h = rz + 0.11
    parts = [cylinder("post", 0.05, arm_h - top, (P.x, P.y, (arm_h + top) / 2), segs=32),
             cylinder("gimbal", 0.075, 0.09, (P.x, P.y, arm_h), segs=40)]
    p0 = (P.x, P.y, arm_h)
    end = (P.x - 0.22, P.y - 1.72, arm_h)
    pts = bezier(p0, (P.x + 0.05, P.y - 0.7, arm_h), (P.x - 0.35, P.y - 1.15, arm_h), end, 32)
    parts.append(tube("tube", pts, 0.021, segs=24))
    cw = cylinder("cw", 0.088, 0.24, (P.x + 0.01, P.y + 0.32, arm_h), segs=48, rot=(math.radians(90), 0, 0))
    bv = cw.modifiers.new("bevel", "BEVEL")
    bv.width = 0.015
    bv.segments = 3
    parts.append(cw)
    parts.append(tube("stub", [(P.x, P.y, arm_h), (P.x + 0.01, P.y + 0.22, arm_h)], 0.018))
    hs = box("headshell", (0.12, 0.22, 0.03), (end[0] - 0.03, end[1] - 0.09, arm_h - 0.01), bevel=0.01, segs=2)
    hs.rotation_euler = (0, 0, math.radians(18))
    parts.append(hs)
    cart = box("cartridge", (0.07, 0.1, 0.05), (end[0] - 0.035, end[1] - 0.12, arm_h - 0.045), bevel=0.006, segs=2)
    cart.rotation_euler = (0, 0, math.radians(18))
    parts.append(cart)
    parts.append(tube("finger", [(end[0] + 0.02, end[1] - 0.15, arm_h - 0.01),
                                 (end[0] + 0.1, end[1] - 0.2, arm_h + 0.02)], 0.01))
    arm = join("tonearm", parts)
    set_origin(arm, P)
    tag(arm, METAL, (0.96, 0.96, 0.98), rough=0.05, metal=1.0, sharp_angle=45)
    arm["no_ao"] = 1

    tip = box("needle", (0.01, 0.01, 0.01), (end[0] - 0.04, end[1] - 0.16, rz + 0.016))
    tag(tip, STD, (1, 1, 1))

    rest = join("rest", [cylinder("rp", 0.035, 0.12, (P.x - 0.12, P.y - 1.5, top + 0.06), segs=24),
                         box("rc", (0.1, 0.06, 0.03), (P.x - 0.12, P.y - 1.5, top + 0.12), bevel=0.01)])
    tag(rest, METAL, (0.9, 0.9, 0.92), rough=0.1, metal=1.0, sharp_angle=40)

    ctr = [box("start", (0.38, 0.22, 0.035), (-1.18, -1.0, top + 0.012), bevel=0.014, segs=3),
           box("b33", (0.16, 0.12, 0.03), (-0.76, -1.0, top + 0.01), bevel=0.012, segs=3),
           box("b45", (0.16, 0.12, 0.03), (-0.54, -1.0, top + 0.01), bevel=0.012, segs=3),
           box("fader", (0.13, 0.085, 0.055), (1.25, -0.5, top + 0.02), bevel=0.014, segs=3)]
    knobs = join("controls", ctr)
    tag(knobs, BRUSHED, (0.85, 0.85, 0.87), rough=0.25, metal=1.0, sharp_angle=40)
    slot = box("slot", (0.05, 0.64, 0.006), (1.25, -0.55, top + 0.002), bevel=0.003, segs=2)
    tag(slot, PLASTIC, (0.005, 0.005, 0.006), rough=0.6, sharp_angle=40)

    hinges = join("hinges", [box("h1", (0.3, 0.08, 0.1), (-0.85, 1.25, 0.16), bevel=0.012, segs=3),
                             box("h2", (0.3, 0.08, 0.1), (0.85, 1.25, 0.16), bevel=0.012, segs=3)])
    tag(hinges, METAL, (0.9, 0.9, 0.92), rough=0.12, metal=1.0, sharp_angle=40)

    led = sphere("led", 0.035, (1, 1, 0.5), (-1.18, -0.82, top + 0.005), segs=16, rings=8)
    tag(led, EMISSIVE, (1.0, 0.25, 0.3))
    led2 = cylinder("pitch_led", 0.025, 0.01, (1.13, -0.86, top + 0.005), segs=16)
    tag(led2, EMISSIVE, (0.3, 1.0, 0.5))

    # an invisible ground slab so the deck's underside gets contact occlusion
    ground = box("ground_ao", (8, 8, 0.02), (0, 0, -0.085))
    objs = [plinth, plate, foot, platter, strobe, mat, record, label, spindle, base, arm, tip, rest,
            knobs, slot, hinges, led, led2]
    export(os.path.join(OUT, "turntable.amsh"), objs + [ground], 0.5)
    return objs


# ---------------------------------------------------------------------------- Beat Bot

def build_bot():
    reset()
    objs = []
    BOT = "main"
    body = subsurf(sphere("body", 0.78, (1.0, 0.92, 1.0), (0, 0, 1.12), segs=48, rings=24), 1)
    tag(body, TINT, (1, 1, 1), rough=0.38, cc=1.0, aog=BOT)
    set_origin(body, (0, 0, 0.45))
    objs.append(body)

    face = sphere("face", 0.6, (0.82, 0.3, 0.62), (0, -0.53, 1.2), segs=48, rings=24)
    tag(face, GLASS, (0.01, 0.01, 0.015), rough=0.04, cc=1.0, aog=BOT)
    set_origin(face, (0, 0, 0.45))
    objs.append(face)

    for side, nm in ((-1, "eyeL"), (1, "eyeR")):
        e = sphere(nm, 0.1, (0.85, 0.5, 1.35), (side * 0.2, -0.72, 1.3), segs=24, rings=12)
        tag(e, EMISSIVE, (0.75, 0.97, 1.0), aog=BOT)
        e["no_ao"] = 1
        set_origin(e, (side * 0.2, -0.72, 1.3))
        objs.append(e)

    mouth = torus("mouth", 0.1, 0.022, (0, -0.74, 1.08), rot=(math.radians(90), 0, 0),
                  keep=lambda co: co.y < 0.01, segs=32, rings=10)
    tag(mouth, EMISSIVE, (0.75, 0.97, 1.0), aog=BOT)
    mouth["no_ao"] = 1
    set_origin(mouth, (0, -0.74, 1.08))
    objs.append(mouth)

    for side, nm in ((-1, "cheekL"), (1, "cheekR")):
        ch = sphere(nm, 0.07, (1.2, 0.4, 0.7), (side * 0.42, -0.62, 1.12), segs=20, rings=10)
        tag(ch, EMISSIVE, (1.0, 0.45, 0.6), aog=BOT)
        ch["no_ao"] = 1
        set_origin(ch, (0, 0, 0.45))
        objs.append(ch)

    band = torus("band", 0.82, 0.055, (0, 0.02, 1.2), rot=(math.radians(90), 0, 0),
                 keep=lambda co: co.y > -0.05, segs=72, rings=16)
    tag(band, TINT2, (1, 1, 1), rough=0.3, cc=0.8, aog=BOT)
    set_origin(band, (0, 0, 0.45))
    objs.append(band)

    for side, nm in ((-1, "cupL"), (1, "cupR")):
        cup = cylinder(nm, 0.24, 0.17, (side * 0.86, 0.02, 1.15), segs=48, rot=(0, math.radians(90), 0))
        m = cup.modifiers.new("bevel", "BEVEL")
        m.width = 0.05
        m.segments = 4
        tag(cup, METAL, (0.9, 0.9, 0.93), rough=0.16, metal=1.0, sharp_angle=50, aog=BOT)
        set_origin(cup, (0, 0, 0.45))
        objs.append(cup)
        pad = torus(nm + "_pad", 0.19, 0.06, (side * 0.75, 0.02, 1.15), rot=(0, math.radians(90), 0), segs=40, rings=14)
        tag(pad, PLASTIC, (0.02, 0.02, 0.025), rough=0.62, aog=BOT)
        set_origin(pad, (0, 0, 0.45))
        objs.append(pad)
        led = cylinder(nm + "_led", 0.13, 0.03, (side * 0.96, 0.02, 1.15), segs=40, rot=(0, math.radians(90), 0))
        tag(led, EMISSIVE, (1, 1, 1), aog=BOT)
        led["no_ao"] = 1
        set_origin(led, (0, 0, 0.45))
        objs.append(led)

    stalk = cylinder("antenna", 0.025, 0.36, (0, 0.05, 1.98), segs=16)
    tag(stalk, METAL, (0.95, 0.95, 0.97), rough=0.08, metal=1.0, aog=BOT)
    set_origin(stalk, (0, 0.05, 1.8))
    objs.append(stalk)
    ball = sphere("antennaBall", 0.085, (1, 1, 1), (0, 0.05, 2.2), segs=24, rings=12)
    tag(ball, EMISSIVE, (1, 0.85, 0.3), aog=BOT)
    ball["no_ao"] = 1
    set_origin(ball, (0, 0.05, 2.2))
    objs.append(ball)

    for side, nm in ((-1, "armL"), (1, "armR")):
        a = subsurf(sphere(nm, 0.13, (0.85, 0.85, 2.3), (side * 0.86, -0.02, 0.78), segs=24, rings=12), 1)
        tag(a, TINT, (1, 1, 1), rough=0.38, cc=1.0, aog=BOT)
        a["no_ao"] = 1
        set_origin(a, (side * 0.74, -0.02, 1.02))
        objs.append(a)
        hand = sphere(nm + "_hand", 0.13, (1, 1, 1), (side * 0.9, -0.02, 0.5), segs=24, rings=12)
        tag(hand, PLASTIC, (0.92, 0.92, 0.94), rough=0.5, aog=BOT)
        hand["no_ao"] = 1
        set_origin(hand, (side * 0.74, -0.02, 1.02))
        objs.append(hand)

    for side, nm in ((-1, "footL"), (1, "footR")):
        ft = subsurf(sphere(nm, 0.22, (1.0, 1.35, 0.55), (side * 0.32, -0.08, 0.13), segs=24, rings=12), 1)
        tag(ft, PLASTIC, (0.92, 0.92, 0.94), rough=0.5, aog=BOT)
        set_origin(ft, (side * 0.32, -0.08, 0.13))
        objs.append(ft)

    floor = cylinder("floor", 3.4, 0.02, (0, 0, -0.01), segs=96)
    tag(floor, FLOOR, (0.05, 0.05, 0.08), aog="main,spk")
    objs.append(floor)

    bar = box("bar", (0.12, 0.12, 1.0), (0, 0, 0.5), bevel=0.03, segs=3)
    tag(bar, EMISSIVE, (1, 1, 1), sharp_angle=40, aog="bar")
    set_origin(bar, (0, 0, 0))
    objs.append(bar)

    spk = box("speaker", (0.62, 0.55, 0.95), (0, 0, 0.475), bevel=0.04, segs=4)
    densify(spk, 0.12)
    tag(spk, WOOD, (0.5, 0.33, 0.2), rough=0.4, cc=0.6, sharp_angle=40, aog="spk")
    set_origin(spk, (0, 0, 0))
    objs.append(spk)
    baffle = box("baffle", (0.54, 0.02, 0.87), (0, -0.276, 0.475), bevel=0.008, segs=2)
    densify(baffle, 0.08)
    tag(baffle, FELT, (0.012, 0.012, 0.014), rough=0.9, sharp_angle=40, aog="spk")
    set_origin(baffle, (0, 0, 0))
    objs.append(baffle)
    for nm, z, r in (("woofer", 0.34, 0.22), ("tweeter", 0.75, 0.1)):
        c = join(nm, [cone(nm + "c", r, r * 0.25, 0.08, (0, -0.25, z), rot=(math.radians(90), 0, 0)),
                      torus(nm + "t", r, 0.025, (0, -0.29, z), rot=(math.radians(90), 0, 0), segs=48, rings=12),
                      sphere(nm + "d", r * 0.28, (1, 0.45, 1), (0, -0.25 - 0.045, z), segs=24, rings=12)])
        tag(c, METAL, (0.55, 0.55, 0.6), rough=0.3, metal=0.9, aog="spk")
        set_origin(c, (0, -0.28, z))
        objs.append(c)

    export(os.path.join(OUT, "beatbot.amsh"), objs, 0.6)
    return objs


# ---------------------------------------------------------------------------- preview renders

def preview(objs, name, cam_loc, target, tint=(0.55, 0.36, 0.96)):
    if not PREVIEW:
        return
    os.makedirs(PREVIEW, exist_ok=True)
    wood = bpy.data.images.load(WOODTEX)
    for o in objs:
        if o.name == "ground_ao":
            continue
        mid = int(o.get("mat", STD))
        m = bpy.data.materials.new(o.name + "_m")
        nt = m.node_tree
        bsdf = nt.nodes.get("Principled BSDF")
        col = {TINT: tint, TINT2: (0.93, 0.29, 0.6), LABEL: (0.9, 0.5, 0.2)}.get(mid, tuple(o["rgba"][:3]))
        bsdf.inputs["Base Color"].default_value = (*col, 1)
        bsdf.inputs["Roughness"].default_value = float(o.get("rough", 0.5))
        bsdf.inputs["Metallic"].default_value = float(o.get("metal", 0.0))
        bsdf.inputs["Coat Weight"].default_value = float(o.get("cc", 0.0))
        if mid == WOOD:
            tex = nt.nodes.new("ShaderNodeTexImage")
            tex.image = wood
            tex.projection = 'BOX'
            tex.projection_blend = 0.3
            tc = nt.nodes.new("ShaderNodeTexCoord")
            mp = nt.nodes.new("ShaderNodeMapping")
            mp.inputs["Scale"].default_value = (0.4, 0.4, 0.4)
            nt.links.new(tc.outputs["Object"], mp.inputs["Vector"])
            nt.links.new(mp.outputs["Vector"], tex.inputs["Vector"])
            nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
        if mid in (BRUSHED, BRUSHED_RADIAL):
            bsdf.inputs["Anisotropic"].default_value = 0.8
        if mid == EMISSIVE:
            bsdf.inputs["Emission Color"].default_value = (*col, 1)
            bsdf.inputs["Emission Strength"].default_value = 4.0
        o.data.materials.append(m)
    scn = bpy.context.scene
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    scn.collection.objects.link(cam)
    cam.location = cam_loc
    d = Vector(target) - Vector(cam_loc)
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()
    scn.camera = cam
    world = bpy.data.worlds.new("w")
    env = world.node_tree.nodes.new("ShaderNodeTexEnvironment")
    env.image = bpy.data.images.load(HDRI)
    world.node_tree.links.new(env.outputs["Color"], world.node_tree.nodes["Background"].inputs[0])
    scn.world = world
    scn.render.film_transparent = True
    scn.render.engine = 'CYCLES'
    scn.cycles.samples = 48
    scn.cycles.device = 'CPU'
    scn.render.resolution_x = 900
    scn.render.resolution_y = 700
    scn.render.filepath = os.path.join(PREVIEW, name + ".png")
    bpy.ops.render.render(write_still=True)


if __name__ == "__main__":
    bake_env()
    copy_textures()
    tt = build_turntable()
    preview(tt, "turntable", (2.2, -4.4, 3.6), (0, 0, 0.2))
    bot = build_bot()
    preview([o for o in bot if o.name not in ("bar",)], "beatbot", (1.6, -5.2, 2.4), (0, 0, 1.0))
    print("done")
