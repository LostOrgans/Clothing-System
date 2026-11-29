"""Measure how often the body pokes through garments at extreme slider poses.

Usage: blender --background --python tools/check_fit.py [-- --max-poke N]

Imports the shipped avatar.glb, poses every body/garment morph pair the way the app does
(including the garment's hide_* morph, which collapses the covered skin), and counts body
vertices that lie close to a garment but on its outside, minus the neutral-pose baseline
(open edges always show skin). Exits non-zero if any pose exceeds --max-poke (default:
report only).
"""
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import bvhtree

GLB = Path(__file__).resolve().parents[1] / "app/src/main/assets/models/avatar.glb"
GARMENTS = {
    "Garment_Casual": "hide_Casual",
    "Garment_Elegant": "hide_Elegant",
    "Garment_Shoes": "hide_Shoes",
}
NEAR = 0.03  # only vertices this close to the garment surface count as "under" it
TOLERANCE = 0.002  # outside by more than this is visible skin through cloth
# Extreme poses use the largest morph weights the app can actually produce, i.e. what
# Measurements.toControlValues() + MorphMapping.weights() give for the slider limits
# (e.g. 210 cm -> height_max 0.4, not 1.0). Keep in sync with MorphMapping.kt.
POSES = {
    "neutral": {},
    "heavy": {"weight_max": 0.87, "waist_max": 0.78, "hips_max": 0.83, "thighs_max": 0.6},
    "slim": {"weight_min": 0.4, "waist_min": 0.3, "hips_min": 0.3, "thighs_min": 0.3},
    "broad": {"chest_max": 0.6, "shoulders_max": 0.6, "neck_max": 0.6, "muscle_max": 0.5},
    "tall": {"height_max": 0.4},
    "short": {"height_min": 0.3},
}


def mesh_objects():
    return {o.name: o for o in bpy.context.scene.objects if o.type == "MESH"}


def evaluated_bmesh(obj):
    graph = bpy.context.evaluated_depsgraph_get()
    mesh = bmesh.new()
    mesh.from_mesh(obj.evaluated_get(graph).to_mesh())
    mesh.transform(obj.matrix_world)
    mesh.faces.ensure_lookup_table()
    return mesh


def set_pose(obj, values):
    if obj.data.shape_keys is None:
        return
    for key in obj.data.shape_keys.key_blocks[1:]:
        key.value = values.get(key.name, 0.0)


def hidden_vertices(body, hide_name):
    """Indices the hide morph collapses or snaps; the app never shows these under a garment."""
    keys = body.data.shape_keys.key_blocks
    basis, hide = keys[0], keys[hide_name]
    return {i for i in range(len(basis.data)) if (hide.data[i].co - basis.data[i].co).length > 1e-6}


def count_poke(body, garment, pose, hide_name, skip_hidden=False):
    skip = hidden_vertices(body, hide_name) if skip_hidden else set()
    values = dict(pose)
    values[hide_name] = 1.0
    set_pose(body, values)
    set_pose(garment, pose)
    bpy.context.view_layer.update()
    body_mesh = evaluated_bmesh(body)
    garment_mesh = evaluated_bmesh(garment)
    tree = bvhtree.BVHTree.FromBMesh(garment_mesh)
    poking = 0
    for vertex in body_mesh.verts:
        if vertex.index in skip:
            continue
        hit = tree.find_nearest(vertex.co)
        if hit[0] is None or hit[3] > NEAR:
            continue
        location, normal = hit[0], hit[1]
        if (vertex.co - location).dot(normal) > TOLERANCE:
            poking += 1
    body_mesh.free()
    garment_mesh.free()
    return poking


def main():
    args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    max_poke = int(args[args.index("--max-poke") + 1]) if "--max-poke" in args else None

    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    bpy.ops.import_scene.gltf(filepath=str(GLB))

    objects = mesh_objects()
    body = next((o for o in objects.values() if o.data.shape_keys and "hide_Casual" in o.data.shape_keys.key_blocks), None)
    if body is None:
        raise RuntimeError("body mesh with morph targets not found in the GLB")

    worst = 0
    for garment_name, hide_name in GARMENTS.items():
        garment = objects.get(garment_name)
        if garment is None:
            print(f"FIT {garment_name}: missing from GLB")
            continue
        # Open edges (neck, wrists, ankles) always show skin, so judge poses by the
        # excess over the neutral pose rather than by the raw count.
        baseline = count_poke(body, garment, POSES["neutral"], hide_name)
        visible_baseline = count_poke(body, garment, POSES["neutral"], hide_name, skip_hidden=True)
        print(f"FIT {garment_name:16s} neutral  baseline={baseline} visible_baseline={visible_baseline}")
        for pose_name, pose in POSES.items():
            if pose_name == "neutral":
                continue
            excess = max(0, count_poke(body, garment, pose, hide_name) - baseline)
            visible = max(0, count_poke(body, garment, pose, hide_name, skip_hidden=True) - visible_baseline)
            worst = max(worst, visible)
            print(f"FIT {garment_name:16s} {pose_name:8s} excess={excess} excess_visible_only={visible}")
        set_pose(body, {})
        set_pose(garment, {})
    print(f"FIT worst={worst}")
    if max_poke is not None and worst > max_poke:
        sys.exit(1)


if __name__ == "__main__":
    main()
