"""Server MCP kecil (stdio) yang memberi Claude Code satu alat: menjalankan skrip Blender dan melihat hasilnya."""
import base64, json, os, subprocess, sys

HERE = sys.argv[1]
WRAP = r'''
import bpy, json, math, os, sys, traceback
import mathutils
from mathutils import Vector
here, name = sys.argv[-2:]
base = os.path.join(here, name)
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.fps = 30
try:
    tools = {"bpy": bpy, "math": math, "Vector": Vector, "mathutils": mathutils, "__name__": "__main__"}
    exec(compile(open(os.path.join(here, "perkakas.py")).read(), "perkakas.py", "exec"), tools)
    exec(compile(open(base + ".py").read(), name + ".py", "exec"), tools)
except Exception:
    print("@@" + json.dumps({"error": traceback.format_exc(limit=-3)})); sys.exit(0)
meshes = [o for o in scene.objects if o.type in {"MESH", "CURVE", "SURFACE", "FONT", "META"}]
if not meshes:
    print("@@" + json.dumps({"error": "Skrip tidak membuat benda apa pun"})); sys.exit(0)
bpy.context.view_layer.update()
deps = bpy.context.evaluated_depsgraph_get()
points, faces = [], 0
for o in meshes:
    e = o.evaluated_get(deps)
    points += [e.matrix_world @ Vector(c) for c in e.bound_box]
    m = e.to_mesh()
    if m: faces += len(m.loop_triangles) or len(m.polygons); e.to_mesh_clear()
lo = Vector([min(p[i] for p in points) for i in range(3)]); hi = Vector([max(p[i] for p in points) for i in range(3)])
frames = [int(f) for a in bpy.data.actions for f in a.frame_range]
bpy.ops.wm.save_as_mainfile(filepath=base + ".blend")
bpy.ops.export_scene.gltf(filepath=base + ".glb", export_format="GLB", export_yup=True, export_apply=True, export_animations=True, export_cameras=False, export_lights=False)
# Pratinjau: kamera dan lampu sementara, tidak ikut tersimpan maupun diekspor.
mid = (lo + hi) / 2; size = max((hi - lo).length, 1e-3)
cam = bpy.data.objects.new("pratinjau", bpy.data.cameras.new("pratinjau")); scene.collection.objects.link(cam)
cam.location = mid + Vector((0.55, -1.25, 0.6)) * size * 1.25
cam.rotation_euler = (mid - cam.location).to_track_quat("-Z", "Y").to_euler(); cam.data.clip_end = size * 20; cam.data.clip_start = size / 100
sun = bpy.data.objects.new("matahari", bpy.data.lights.new("matahari", "SUN")); scene.collection.objects.link(sun)
sun.data.energy = 3; sun.rotation_euler = (0.7, 0.2, 0.5)
world = bpy.data.worlds.new("langit"); world.use_nodes = True; world.node_tree.nodes["Background"].inputs[0].default_value = (0.75, 0.85, 1, 1); scene.world = world
scene.camera = cam; r = scene.render
r.engine = "CYCLES"; scene.cycles.device = "CPU"; scene.cycles.samples = 12; scene.cycles.use_denoising = False; scene.cycles.max_bounces = 2
scene.view_settings.view_transform = "Standard"
r.resolution_x = r.resolution_y = 384; r.resolution_percentage = 100; r.image_settings.file_format = "PNG"; r.filepath = base + ".png"
if frames: scene.frame_set((min(frames) + max(frames)) // 3)
bpy.ops.render.render(write_still=True)
print("@@" + json.dumps({"size": [round(v, 3) for v in hi - lo], "bottom": round(lo.z, 3), "faces": faces, "animation_frames": max(frames) if frames else 0}))
'''

TOOL = {
    "name": "build_model",
    "description": "Runs a Blender 4.0 Python script from an empty scene, then exports <name>.glb and returns a preview image. "
                   "bpy, math and Vector are already imported, and the ready-made parts listed in the guide (pcb, chip, gear, bolt, pipe, ...) are already defined. Keyframed object, armature or shape-key animation is exported. Calling again with the same name replaces the model.",
    "inputSchema": {"type": "object", "properties": {
        "name": {"type": "string", "pattern": "^model[0-9]+$"}, "script": {"type": "string", "description": "Python source"}}, "required": ["name", "script"]},
}

def build(a):
    name = a.get("name", "")
    if not (name.startswith("model") and name[5:].isdigit()): return [{"type": "text", "text": "name harus berbentuk model1"}], True
    base = os.path.join(HERE, name)
    for ext in ("glb", "png"):
        if os.path.exists(f"{base}.{ext}"): os.remove(f"{base}.{ext}")
    with open(base + ".py", "w") as f: f.write(a.get("script", ""))
    with open(os.path.join(HERE, "bungkus.py"), "w") as f: f.write(WRAP)
    try:
        p = subprocess.run(["blender", "-b", "--factory-startup", "-noaudio", "-P", os.path.join(HERE, "bungkus.py"), "--", HERE, name], capture_output=True, text=True, timeout=240)
    except subprocess.TimeoutExpired:
        return [{"type": "text", "text": "Skrip berjalan lebih dari 4 menit; sederhanakan modelnya"}], True
    report = next((l[2:] for l in reversed(p.stdout.splitlines()) if l.startswith("@@")), None)
    if not report: return [{"type": "text", "text": "Blender berhenti: " + (p.stderr + p.stdout)[-1500:]}], True
    out = [{"type": "text", "text": report}]
    if os.path.exists(base + ".png"):
        with open(base + ".png", "rb") as f: out.append({"type": "image", "data": base64.b64encode(f.read()).decode(), "mimeType": "image/png"})
    return out, "error" in json.loads(report)

for line in sys.stdin:
    try: m = json.loads(line)
    except ValueError: continue
    if "id" not in m: continue
    method, reply = m.get("method"), {"jsonrpc": "2.0", "id": m["id"]}
    if method == "initialize":
        reply["result"] = {"protocolVersion": m["params"].get("protocolVersion", "2025-06-18"), "capabilities": {"tools": {}}, "serverInfo": {"name": "blender", "version": "1"}}
    elif method == "tools/list": reply["result"] = {"tools": [TOOL]}
    elif method == "tools/call" and m["params"].get("name") == "build_model":
        content, bad = build(m["params"].get("arguments") or {})
        reply["result"] = {"content": content, "isError": bad}
    elif method == "ping": reply["result"] = {}
    else: reply["error"] = {"code": -32601, "message": "tidak dikenal"}
    print(json.dumps(reply), flush=True)
