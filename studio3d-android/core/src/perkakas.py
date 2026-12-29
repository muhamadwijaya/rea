"""Perkakas membentuk benda teknik di Blender. Semua ukuran dalam satuan adegan, benda dibuat di atas bidang Z=0 kecuali disebut lain."""
import bpy, bmesh, math, random
from mathutils import Matrix, Vector

ADDONS = ("add_mesh_extra_objects", "add_curve_extra_objects", "add_mesh_BoltFactory", "add_curve_sapling", "add_mesh_geodesic_domes", "add_mesh_discombobulator", "ant_landscape", "io_curve_svg")

def addons():
    """Menyalakan plugin bawaan Blender; yang tidak ada di versi ini dilewati."""
    import addon_utils
    on = []
    for n in ADDONS:
        try:
            if addon_utils.enable(n, default_set=False): on.append(n)
        except Exception: pass
    return on

def mat(name, color, rough=0.45, metal=0.0, glow=0.0, alpha=1.0):
    m = bpy.data.materials.get(name)
    if m: return m
    m = bpy.data.materials.new(name); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]
    c = tuple(int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)) if isinstance(color, str) else color
    c = tuple(x ** 2.2 for x in c) if isinstance(color, str) else c
    b.inputs["Base Color"].default_value = (*c[:3], 1); b.inputs["Roughness"].default_value = rough; b.inputs["Metallic"].default_value = metal
    if glow: b.inputs["Emission Color"].default_value = (*c[:3], 1); b.inputs["Emission Strength"].default_value = glow
    if alpha < 1: b.inputs["Alpha"].default_value = alpha; m.blend_method = "BLEND"
    return m

def METAL(): return mat("logam", "#c8ccd2", 0.28, 1)
def GOLD(): return mat("emas", "#e8b54a", 0.25, 1)
def COPPER(): return mat("tembaga", "#d07a45", 0.3, 1)
def BLACK(): return mat("plastik hitam", "#1c1f24", 0.5)

def _done(bm, name, material, at=(0, 0, 0), smooth=False):
    me = bpy.data.meshes.new(name); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o); o.location = at
    if material: me.materials.append(material)
    if smooth:
        for p in me.polygons: p.use_smooth = True
        me.use_auto_smooth = True; me.auto_smooth_angle = math.radians(35)
    return o

def box(name, size, at, material, bevel=0.0):
    """Kotak; [at] titik tengah alasnya."""
    bm = bmesh.new(); bmesh.ops.create_cube(bm, size=1); bmesh.ops.scale(bm, vec=size, verts=bm.verts)
    if bevel: bmesh.ops.bevel(bm, geom=list(bm.edges), offset=min(bevel, min(size) * 0.45), segments=2, affect="EDGES", profile=0.7)
    return _done(bm, name, material, (at[0], at[1], at[2] + size[2] / 2), bool(bevel))

def rod(name, a, b, r, material, r2=None, sides=24):
    """Silinder atau kerucut dari titik [a] ke [b]."""
    a, b = Vector(a), Vector(b); d = b - a; bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=sides, radius1=r, radius2=r if r2 is None else r2, depth=d.length)
    o = _done(bm, name, material, (a + b) / 2, True); o.rotation_mode = "QUATERNION"; o.rotation_quaternion = Vector((0, 0, 1)).rotation_difference(d.normalized()); return o

def pipe(name, points, r, material, bend=0.0, sides=12, taper=None):
    """Pipa, kabel, atau selang melewati [points]. [bend] membulatkan belokan; [taper] jari-jari relatif tiap titik."""
    pts = [Vector(p) for p in points]; path = [(pts[0], 0.0)]
    for i in range(1, len(pts) - 1):
        a, p, b = pts[i - 1], pts[i], pts[i + 1]; k = min(bend, (p - a).length * 0.48, (b - p).length * 0.48)
        if k <= 0: path.append((p, float(i))); continue
        s, e = p + (a - p).normalized() * k, p + (b - p).normalized() * k
        path += [(s.lerp(p, t / 6).lerp(p.lerp(e, t / 6), t / 6), float(i)) for t in range(7)]
    path.append((pts[-1], float(len(pts) - 1)))
    c = bpy.data.curves.new(name, "CURVE"); c.dimensions = "3D"; c.bevel_depth = r; c.bevel_resolution = max(1, sides // 4 - 1); c.use_fill_caps = True
    s = c.splines.new("POLY"); s.points.add(len(path) - 1)
    for q, (v, i) in zip(s.points, path):
        q.co = (*v, 1)
        if taper: q.radius = taper[int(i)]
    o = bpy.data.objects.new(name, c); bpy.context.scene.collection.objects.link(o); c.materials.append(material); return mesh(o)

def mesh(o):
    """Mengubah kurva atau tulisan menjadi mesh dengan titik asal di tengah bagiannya."""
    deps = bpy.context.evaluated_depsgraph_get(); me = bpy.data.meshes.new_from_object(o.evaluated_get(deps)); m = o.matrix_world.copy(); name = o.name; old = o.data
    bpy.data.objects.remove(o); n = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(n); me.transform(m)
    if me.vertices:
        mid = sum((v.co for v in me.vertices), Vector()) / len(me.vertices); me.transform(Matrix.Translation(-mid)); n.location = mid
    for p in me.polygons: p.use_smooth = True
    return n

def ring(name, outline, height, material, at=(0, 0, 0), hole=0.0, bevel=0.0):
    """Pelat dari garis luar 2D [outline], berlubang bundar [hole] di tengahnya bila diisi."""
    n = len(outline); bm = bmesh.new(); rows = []
    for z in (0, height): rows.append([bm.verts.new((x, y, z)) for x, y in outline])
    if hole:
        inner = [[bm.verts.new((hole * x / math.hypot(x, y), hole * y / math.hypot(x, y), z)) for x, y in outline] for z in (0, height)]
    for i in range(n):
        j = (i + 1) % n; bm.faces.new((rows[0][i], rows[0][j], rows[1][j], rows[1][i]))
        if hole:
            bm.faces.new((inner[0][j], inner[0][i], inner[1][i], inner[1][j])); bm.faces.new((rows[1][i], rows[1][j], inner[1][j], inner[1][i])); bm.faces.new((rows[0][j], rows[0][i], inner[0][i], inner[0][j]))
    if not hole: bm.faces.new(rows[1]); bm.faces.new(rows[0][::-1])
    if bevel: bmesh.ops.bevel(bm, geom=[e for e in bm.edges if abs(e.verts[0].co.z - e.verts[1].co.z) < 1e-6 and e.calc_face_angle(0) > 1], offset=bevel, segments=2, affect="EDGES")
    return _done(bm, name, material, at, True)

def gear(name="roda gigi", teeth=16, r=0.5, thick=0.15, at=(0, 0, 0), material=None, hole=0.12):
    """Roda gigi. Dua roda saling mengait bila jarak pusatnya r1+r2 dan r/teeth-nya sama; putar yang kedua ke arah lawan sebanding jumlah giginya."""
    m = r / teeth * 2; top, root = r + m * 0.9, r - m * 1.1; out = []
    for i in range(teeth):
        a = 2 * math.pi * i / teeth; w = 2 * math.pi / teeth
        for f, q in ((-0.30, root), (-0.23, r), (-0.11, top), (0.11, top), (0.23, r), (0.30, root)): out.append((q * math.cos(a + f * w), q * math.sin(a + f * w)))
    return ring(name, out, thick, material or METAL(), at, hole, thick * 0.05)

def spin(o, turns=1, frames=90, axis=2):
    """Memutar benda berulang mulus; [turns] negatif untuk arah sebaliknya."""
    o.rotation_mode = "XYZ"
    for f, v in ((1, 0), (frames + 1, turns * 2 * math.pi)): r = list(o.rotation_euler); r[axis] = v; o.rotation_euler = r; o.keyframe_insert("rotation_euler", index=axis, frame=f)
    for c in o.animation_data.action.fcurves:
        for k in c.keyframe_points: k.interpolation = "LINEAR"
    return o

def slide(o, move, frames=60):
    """Menggeser benda bolak-balik sejauh [move]."""
    a = o.location.copy()
    for f, v in ((1, a), (frames // 2 + 1, a + Vector(move)), (frames + 1, a)): o.location = v; o.keyframe_insert("location", frame=f)
    return o

def bolt(name="baut", r=0.1, length=0.6, at=(0, 0, 0), material=None, pitch=0.35):
    """Baut kepala segi enam berulir, kepala di atas, ujung ulir di [at]."""
    material = material or METAL(); bm = bmesh.new(); p = r * pitch; turns = max(2, int(length * 0.75 / p)); n = 20; prev = None
    for i in range(turns * n + 1):
        a = 2 * math.pi * i / n; z = p * i / n; c, s = math.cos(a), math.sin(a)
        row = [bm.verts.new((q * c, q * s, z + dz)) for q, dz in ((r * 0.84, -p * 0.02), (r, p * 0.42), (r, p * 0.55), (r * 0.84, p * 0.98))]
        if prev:
            for k in range(3): bm.faces.new((prev[k], row[k], row[k + 1], prev[k + 1]))
        prev = row
    shaft = bmesh.new(); bmesh.ops.create_cone(shaft, cap_ends=True, segments=24, radius1=r * 0.86, radius2=r * 0.86, depth=length); bmesh.ops.translate(shaft, vec=(0, 0, length / 2), verts=shaft.verts)
    neck = bmesh.new(); bmesh.ops.create_cone(neck, cap_ends=True, segments=24, radius1=r, radius2=r, depth=length * 0.22); bmesh.ops.translate(neck, vec=(0, 0, length * 0.89), verts=neck.verts)
    head = bmesh.new(); bmesh.ops.create_cone(head, cap_ends=True, segments=6, radius1=r * 1.9, radius2=r * 1.9, depth=r * 1.3); bmesh.ops.translate(head, vec=(0, 0, length + r * 0.65), verts=head.verts)
    bmesh.ops.bevel(head, geom=list(head.edges), offset=r * 0.12, segments=2, affect="EDGES")
    for x in (shaft, neck, head): t = bpy.data.meshes.new("t"); x.to_mesh(t); x.free(); bm.from_mesh(t); bpy.data.meshes.remove(t)
    return _done(bm, name, material, at, True)

def nut(name="mur", r=0.1, at=(0, 0, 0), material=None):
    return ring(name, _hex(r * 1.9), r * 1.6, material or METAL(), at, r, r * 0.1)

def _hex(r, per=6):
    p = [(r * math.cos(math.pi * i / 3), r * math.sin(math.pi * i / 3)) for i in range(6)]
    return [(p[i][0] + (p[(i + 1) % 6][0] - p[i][0]) * k / per, p[i][1] + (p[(i + 1) % 6][1] - p[i][1]) * k / per) for i in range(6) for k in range(per)]

def spring(name="pegas", r=0.2, wire=0.03, height=0.8, coils=8, at=(0, 0, 0), material=None):
    n = coils * 20; pts = [(r * math.cos(2 * math.pi * i / 20), r * math.sin(2 * math.pi * i / 20), wire + (height - 2 * wire) * i / n) for i in range(n + 1)]
    o = pipe(name, pts, wire, material or METAL(), sides=12); o.location += Vector(at); return o

def bearing(name="bantalan", r=0.5, thick=0.18, balls=9, at=(0, 0, 0)):
    """Bantalan bola: cincin luar, cincin dalam, dan bolanya sebagai objek terpisah. Mengembalikan daftar objek."""
    c = [(math.cos(2 * math.pi * i / 48), math.sin(2 * math.pi * i / 48)) for i in range(48)]; x, y, z = at
    out = [ring(f"{name} luar", [(r * a, r * b) for a, b in c], thick, METAL(), at, r * 0.8, thick * 0.08), ring(f"{name} dalam", [(r * 0.56 * a, r * 0.56 * b) for a, b in c], thick, METAL(), at, r * 0.36, thick * 0.08)]
    for i in range(balls):
        a = 2 * math.pi * i / balls; bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=20, v_segments=12, radius=r * 0.135)
        out.append(_done(bm, f"{name} bola {i + 1}", mat("bola", "#e9edf2", 0.1, 1), (x + r * 0.68 * math.cos(a), y + r * 0.68 * math.sin(a), z + thick / 2), True))
    return out

def text(name, words, size, at, material, depth=0.01, flat=True):
    """Tulisan timbul; [flat] rebah menghadap atas, selain itu berdiri menghadap depan."""
    c = bpy.data.curves.new(name, "FONT"); c.body = words; c.size = size; c.extrude = depth; c.align_x = "CENTER"; c.align_y = "CENTER"; c.resolution_u = 3
    o = bpy.data.objects.new(name, c); bpy.context.scene.collection.objects.link(o); o.location = at
    if not flat: o.rotation_euler = (math.pi / 2, 0, 0)
    c.materials.append(material); bpy.context.view_layer.update(); return mesh(o)

# ---------------------------------------------------------------- Elektronik

def pcb(w=1.6, d=1.0, thick=0.05, at=(0, 0, 0), color="#0f6b3a", traces=26, seed=1, avoid=()):
    """Papan sirkuit: papan, jalur tembaga bersudut 45 derajat, lubang via, dan lubang baut. [avoid]: kotak (x, y, lebar, dalam) yang tidak dilewati via.
    Mengembalikan daftar objek; permukaan atasnya di at.z + thick."""
    rng = random.Random(seed); x0, y0, z0 = at; r = 0.06; edge = []
    for cx, cy, s in ((w / 2 - r, d / 2 - r, 0), (-w / 2 + r, d / 2 - r, 1), (-w / 2 + r, -d / 2 + r, 2), (w / 2 - r, -d / 2 + r, 3)): edge += [(cx + r * math.cos(math.pi / 2 * (s + k / 5)), cy + r * math.sin(math.pi / 2 * (s + k / 5))) for k in range(6)]
    board = ring("papan sirkuit", edge, thick, mat("papan " + color, color, 0.35), at); top = z0 + thick; step = 0.04
    lines, vias = bmesh.new(), bmesh.new(); used = set(); lane = lambda v: round(v / step)
    def strip(a, b, wide):
        t = b - a; n = Vector((-t.y, t.x)).normalized() * wide / 2; e = t.normalized() * wide / 2; q = [a - e + n, a - e - n, b + e - n, b + e + n]
        lo = [lines.verts.new((p.x, p.y, 0)) for p in q]; hi = [lines.verts.new((p.x, p.y, 0.004)) for p in q]; lines.faces.new(hi)
        for i in range(4): lines.faces.new((lo[i], lo[(i + 1) % 4], hi[(i + 1) % 4], hi[i]))
    def via(p):
        if any(abs(p.x + x0 - q[0]) < q[2] / 2 and abs(p.y + y0 - q[1]) < q[3] / 2 for q in avoid): return
        for q, z in ((0.017, 0.005), (0.008, 0.007)):
            m = Matrix.Translation((p.x, p.y, z / 2)); bmesh.ops.create_cone(vias, cap_ends=True, segments=12, radius1=q, radius2=q, depth=z, matrix=m)
    for _ in range(traces * 6):
        if traces <= 0: break
        a = Vector((rng.uniform(-w * 0.44, w * 0.44), rng.uniform(-d * 0.42, d * 0.42))); a = Vector((lane(a.x) * step, lane(a.y) * step)); s, t = rng.choice((-1, 1)), rng.choice((-1, 1)); far, up = rng.uniform(0.15, 0.45) * w, rng.randint(1, 6) * step
        b = a + Vector((s * far * 0.5, 0)); c = b + Vector((s * up, t * up)); e = c + Vector((s * far * 0.5, 0))
        if abs(e.x) > w * 0.46 or abs(e.y) > d * 0.45: continue
        cells = {(round(p.x / step), round(p.y / step)) for u, v in ((a, b), (b, c), (c, e)) for p in (u.lerp(v, k / 24) for k in range(25))}
        if cells & used: continue
        used |= cells; traces -= 1; wide = rng.choice((0.010, 0.010, 0.016))
        for u, v in ((a, b), (b, c), (c, e)): strip(u, v, wide)
        via(a); via(e)
    out = [board, _done(lines, "jalur", mat("jalur " + color, "#3fae6b" if color == "#0f6b3a" else "#8fa7c9", 0.3, 0.3), (x0, y0, top)), _done(vias, "via", GOLD(), (x0, y0, top))]
    holes = bmesh.new()
    for sx in (-1, 1):
        for sy in (-1, 1):
            for q, z in ((0.04, 0.005), (0.024, 0.008)):
                m = Matrix.Translation((sx * (w / 2 - 0.075), sy * (d / 2 - 0.075), z / 2)); n = len(holes.faces); bmesh.ops.create_cone(holes, cap_ends=True, segments=24, radius1=q, radius2=q, depth=z, matrix=m); holes.faces.ensure_lookup_table()
                for f in holes.faces[n:]: f.material_index = 0 if q == 0.04 else 1
    h = _done(holes, "lubang baut", GOLD(), (x0, y0, top)); h.data.materials.append(BLACK()); return out + [h]

def chip(name, at, w=0.3, d=0.3, h=0.05, pins=8, label="", sides=4, material=None):
    """IC dengan kaki logam di dua atau empat sisi. Mengembalikan [badan, kaki, tulisan]."""
    x, y, z = at; body = box(name, (w, d, h), (x, y, z + 0.012), material or BLACK(), 0.008); bm = bmesh.new(); M = Matrix
    for s in range(4) if sides == 4 else (0, 2):
        along, out = (d, w) if s % 2 == 0 else (w, d); pitch = along * 0.84 / pins
        for i in range(pins):
            turn = M.Rotation(math.pi / 2 * s, 4, "Z")
            for size, p in (((0.03, pitch * 0.5, 0.008), (out / 2 + 0.012, 0, h * 0.5 + 0.012)), ((0.008, pitch * 0.5, h * 0.5 + 0.012), (out / 2 + 0.024, 0, h * 0.25 + 0.006)), ((0.03, pitch * 0.5, 0.008), (out / 2 + 0.036, 0, 0.004))):
                bmesh.ops.create_cube(bm, size=1, matrix=turn @ M.Translation((p[0], (i - (pins - 1) / 2) * pitch, p[2])) @ M.Diagonal((*size, 1)))
    out = [body, _done(bm, f"{name} kaki", METAL(), at)]; top = z + h + 0.012
    bm = bmesh.new(); bmesh.ops.create_cone(bm, cap_ends=True, segments=16, radius1=min(w, d) * 0.045, radius2=min(w, d) * 0.045, depth=0.002); out.append(_done(bm, f"{name} titik", mat("cetak", "#d9dde3", 0.6), (x - w * 0.38, y + d * 0.38, top + 0.001)))
    if label: out.append(text(f"{name} tulisan", label, min(w * 1.3 / max(len(label), 1), d * 0.35), (x, y, top), mat("cetak", "#d9dde3", 0.6), 0.001))
    return out

BANDS = ("#17181a", "#7a4a24", "#c8202b", "#ee7a1e", "#f2cf1d", "#2f9e44", "#2456c7", "#7d3cc0", "#8b9096", "#f4f5f7")
def resistor(name, at, ohm=(4, 7, 2), length=0.22, stand=0.0):
    """Resistor berkaki rebah sepanjang X; [ohm] dua angka dan jumlah nol menentukan warna gelangnya."""
    x, y, z = at; r = length * 0.17; z += r + stand; out = [rod(f"{name} badan", (x - length * 0.28, y, z), (x + length * 0.28, y, z), r * 0.82, mat("keramik", "#e3cfa4", 0.5))]
    for s in (-1, 1): out.append(rod(f"{name} ujung {s}", (x + s * length * 0.24, y, z), (x + s * length * 0.36, y, z), r, mat("keramik", "#e3cfa4", 0.5)))
    for i, c in enumerate([BANDS[v] for v in ohm] + ["#d4a531"]): p = x + length * (-0.17, -0.06, 0.05, 0.18)[i]; out.append(rod(f"{name} gelang {i + 1}", (p - length * 0.02, y, z), (p + length * 0.02, y, z), r * 0.86, mat("gelang " + c, c, 0.4)))
    out.append(pipe(f"{name} kaki", [(x - length * 0.75, y, at[2]), (x - length * 0.75, y, z), (x + length * 0.75, y, z), (x + length * 0.75, y, at[2])], length * 0.025, METAL(), length * 0.1)); return out

def capacitor(name, at, r=0.07, h=0.18, color="#22356b"):
    """Kapasitor elektrolit tegak dengan garis kutub negatif."""
    x, y, z = at; out = [rod(f"{name} badan", (x, y, z + 0.01), (x, y, z + h), r, mat("selongsong " + color, color, 0.35), sides=32), rod(f"{name} tutup", (x, y, z + h - 0.002), (x, y, z + h + 0.004), r * 0.86, METAL(), sides=32), rod(f"{name} alas", (x, y, z), (x, y, z + 0.018), r * 1.04, BLACK(), sides=32)]
    arc = [(math.cos(a) * r * q, math.sin(a) * r * q) for q, s in ((1.012, 1), (0.99, -1)) for a in [-math.pi / 2 + s * k * 0.07 for k in range(-4, 5)]]; out.append(ring(f"{name} garis", arc, h * 0.8, mat("cetak", "#d9dde3", 0.6), (x, y, z + h * 0.1))); return out

def led(name, at, r=0.045, color="#ff3b30", on=True):
    x, y, z = at; m = mat("led " + color, color, 0.15, 0, 3 if on else 0); body = rod(f"{name} badan", (x, y, z), (x, y, z + r * 1.8), r, m); bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=24, v_segments=12, radius=r)
    return [body, _done(bm, f"{name} kubah", m, (x, y, z + r * 1.8), True), rod(f"{name} bibir", (x, y, z), (x, y, z + r * 0.3), r * 1.15, m)]

def header(name, at, pins=8, rows=1, pitch=0.05):
    """Deret pin konektor sepanjang X."""
    x, y, z = at; bm = bmesh.new(); M = Matrix
    for i in range(pins):
        for j in range(rows): bmesh.ops.create_cube(bm, size=1, matrix=M.Translation(((i - (pins - 1) / 2) * pitch, (j - (rows - 1) / 2) * pitch, 0.075)) @ M.Diagonal((pitch * 0.26, pitch * 0.26, 0.15, 1)))
    return [box(f"{name} badan", (pins * pitch, rows * pitch, 0.05), at, BLACK(), 0.004), _done(bm, f"{name} pin", GOLD(), at)]

def usb(name, at, w=0.18, d=0.15, h=0.07, face=-1):
    """Soket logam menghadap depan (face -1) atau belakang (1)."""
    x, y, z = at; return [box(f"{name} rumah", (w, d, h), at, METAL(), 0.012), box(f"{name} mulut", (w * 0.86, 0.01, h * 0.7), (x, y + face * d / 2, z + h * 0.15), BLACK(), 0.004), box(f"{name} lidah", (w * 0.6, 0.014, h * 0.16), (x, y + face * d / 2, z + h * 0.42), mat("lidah", "#e9edf2", 0.5))]
