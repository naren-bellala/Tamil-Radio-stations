"""Turns a Blender file from blend.py into 3MF and OBJ for CAD programs: one named, coloured object per control, in mm.

  python cad.py radio.blend out-name
"""
import os, sys, zipfile
from xml.sax.saxutils import quoteattr
import bpy, bmesh
import numpy as np

src, out = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])
bpy.ops.wm.open_mainfile(filepath=src); sc = bpy.context.scene; MM = sc.unit_settings.scale_length * 1000
# Paints made from several colours, as the one they read as.
MIXED = dict(sage=(.22, .34, .26), cream=(.80, .68, .46), leather=(.13, .042, .016), walnut=(.17, .058, .02), steel=(.62, .58, .51),
             plate=(.78, .53, .22), meterface=(.95, .66, .30), dialface=(.95, .66, .30))


def colour(m):
    b = next(n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED").inputs["Base Color"]
    c = MIXED.get(m.name.split(".")[0]) or tuple(b.default_value)[:3]
    return "#" + "".join("%02X" % round(255 * min(1, 12.92 * v if v <= .0031308 else 1.055 * v ** (1 / 2.4) - .055)) for v in c)


def solid(me, matrix):
    """The piece in mm, with its seams welded and any holes closed, so CAD programs can treat it as a solid."""
    bm = bmesh.new(); bm.from_mesh(me); bm.transform(matrix); bmesh.ops.scale(bm, vec=(MM,) * 3, verts=bm.verts)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=.004)
    if len(bm.faces) < 3:                       # a flat picture face: give it a thickness
        g = bmesh.ops.extrude_face_region(bm, geom=bm.faces[:]); bmesh.ops.translate(bm, vec=(0, .3, 0), verts=[q for q in g["geom"] if isinstance(q, bmesh.types.BMVert)])
        bmesh.ops.holes_fill(bm, edges=[e for e in bm.edges if e.is_boundary], sides=0)
    scraps, drop = [], []
    for _ in range(3):
        bmesh.ops.triangulate(bm, faces=bm.faces)
        bmesh.ops.dissolve_degenerate(bm, dist=.003, edges=bm.edges)
        extra = [f for f in bm.faces if any(len(e.link_faces) > 2 for e in f.edges) and any(e.is_boundary for e in f.edges)]
        if extra: bmesh.ops.delete(bm, geom=extra, context="FACES")
        bmesh.ops.holes_fill(bm, edges=[e for e in bm.edges if e.is_boundary], sides=0)
    # Leave out loose scraps with open edges: flat discs and hidden bits behind the CAD parts' solid bodies.
    seen = set()
    for f0 in list(bm.faces):
        if f0 in seen: continue
        piece, todo = {f0}, [f0]
        while todo:
            for e in todo.pop().edges:
                for g in e.link_faces:
                    if g not in piece: piece.add(g); todo.append(g)
        seen |= piece
        if len(piece) < 60 and any(e.is_boundary for q in piece for e in q.edges): scraps.append(len(piece)); drop.extend(piece)
    if drop: bmesh.ops.delete(bm, geom=drop, context="FACES")
    bmesh.ops.triangulate(bm, faces=bm.faces); bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.verts.index_update(); v = np.array([q.co[:] for q in bm.verts]); f = np.array([[q.index for q in t.verts] for t in bm.faces]); k = [t.material_index for t in bm.faces]
    bm.free()
    # Where layers lie flat on each other their order round an edge is a toss-up, so try a few.
    best = None
    for seed in range(1 if clean(f) else 200):
        new = apart(v, f, k, seed); best = new if best is None or new[2] < best[2] else best
        if not best[2]: break
    return best


def clean(f):
    e = np.sort(np.concatenate([f[:, [0, 1]], f[:, [1, 2]], f[:, [2, 0]]]), axis=1); return (np.unique(e, axis=0, return_counts=True)[1] == 2).all()


def apart(v, f, k, seed=0):
    """Gives solids that touch along an edge their own corners there: faces meeting at such an edge are paired by angle.
    Solids come out facing outwards, and layers with no thickness are left out."""
    edges = {}; toss = np.random.default_rng(seed).random(len(f))
    for i, t in enumerate(f.tolist()):
        for j in range(3): edges.setdefault(tuple(sorted((t[j], t[(j + 1) % 3]))), []).append((i, j))
    corner, body = list(range(3 * len(f))), list(range(len(f)))

    def root(q, of=corner):
        while of[q] != q: of[q] = of[of[q]]; q = of[q]
        return q
    for (a, b), use in edges.items():
        d = v[b] - v[a]; d = d / np.linalg.norm(d); fan = []
        for i, j in use:
            r = v[f[i][(j + 2) % 3]] - v[a]; r = r - d * r.dot(d); fan.append((r, i, int(f[i][j]) == a))
        x = fan[0][0] / np.linalg.norm(fan[0][0]); y = np.cross(d, x)
        fan = [(round(float(np.arctan2(r.dot(y), r.dot(x))), 3) % 6.283, toss[i], i, way) for r, i, way in fan]; fan.sort()
        if len(fan) > 2 and not fan[0][3]: fan = fan[1:] + fan[:1]
        for (_, _, i, _), (_, _, g, _) in zip(fan[::2], fan[1::2]):
            body[root(i, body)] = root(g, body)
            for q in (a, b): corner[root(3 * i + f[i].tolist().index(q))] = root(3 * g + f[g].tolist().index(q))
    of = np.array([root(i, body) for i in range(len(f))]); f = f.copy(); keep = np.zeros(len(f), bool)
    corners = np.array([root(q) for q in range(3 * len(f))]).reshape(-1, 3)
    for b in np.unique(of):
        q = of == b; t = v[f[q]] - v[f[q]].reshape(-1, 3).mean(0); size = np.einsum("ij,ij->i", t[:, 0], np.cross(t[:, 1], t[:, 2])).sum() / 6
        keep[q] = abs(size) > 1e-4
        if size < 0: f[q] = f[q][:, ::-1]; corners[q] = corners[q][:, ::-1]
    f, corners, of, k = f[keep], corners[keep], of[keep], [m for m, y in zip(k, keep) if y]
    ids = {}; nf = np.array([[ids.setdefault((b, c), len(ids)) for c in t] for b, t in zip(of.tolist(), corners.tolist())])
    nv = np.zeros((len(ids), 3)); nv[nf.reshape(-1)] = v[f.reshape(-1)]
    count = {}
    for t in nf.tolist():
        for j in range(3): e = tuple(sorted((t[j], t[(j + 1) % 3]))); count[e] = count.get(e, 0) + 1
    return nv, nf, sum(n != 2 for n in count.values()), k


deps = bpy.context.evaluated_depsgraph_get(); parts = []; paints = {}
for c in sorted(sc.collection.children, key=lambda c: c.name):
    V, F, K, n = [], [], [], 0
    for o in c.objects:
        if o.type != "MESH" or c.name == "Room": continue
        me = o.evaluated_get(deps).to_mesh(); v, f, bad, k = solid(me, o.matrix_world)
        if bad: print("still open:", o.name, bad)
        names = [paints.setdefault(m.name, (len(paints), colour(m)))[0] for m in me.materials]
        V.append(v); F.append(f + n); K += [names[min(q, len(names) - 1)] for q in k]; n += len(v)
    if V: parts.append((c.name, np.concatenate(V), np.concatenate(F), K))
order = sorted(paints.items(), key=lambda q: q[1][0])

x = ['<?xml version="1.0" encoding="UTF-8"?>\n<model unit="millimeter" xml:lang="en-US" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources><basematerials id="1">']
x += [f'<base name={quoteattr(n)} displaycolor="{c}"/>' for n, (_, c) in order] + ["</basematerials>"]
for i, (name, V, F, K) in enumerate(parts, 2):
    x.append(f'<object id="{i}" type="model" name={quoteattr(name)} pid="1" pindex="{K[0]}"><mesh><vertices>')
    x += ['<vertex x="%.3f" y="%.3f" z="%.3f"/>' % tuple(v) for v in V] + ["</vertices><triangles>"]
    x += ['<triangle v1="%d" v2="%d" v3="%d" pid="1" p1="%d"/>' % (*f, k) for f, k in zip(F.tolist(), K)] + ["</triangles></mesh></object>"]
x += ["</resources><build>"] + [f'<item objectid="{i}"/>' for i in range(2, len(parts) + 2)] + ["</build></model>"]
with zipfile.ZipFile(out + ".3mf", "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("[Content_Types].xml", '<?xml version="1.0" encoding="UTF-8"?>\n<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/></Types>')
    z.writestr("_rels/.rels", '<?xml version="1.0" encoding="UTF-8"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/></Relationships>')
    z.writestr("3D/3dmodel.model", "".join(x))

tag = lambda n: n.replace(" ", "_")
with open(out + ".mtl", "w") as f:
    for n, (_, c) in order: f.write(f"newmtl {tag(n)}\nKd %.3f %.3f %.3f\n" % tuple(int(c[i:i + 2], 16) / 255 for i in (1, 3, 5)))
with open(out + ".obj", "w") as f:
    f.write(f"# millimetres, Z up\nmtllib {os.path.basename(out)}.mtl\n"); base = 1
    for name, V, F, K in parts:
        f.write(f"o {tag(name)}\n" + "".join("v %.3f %.3f %.3f\n" % tuple(v) for v in V)); last = None
        for t, k in sorted(zip(F.tolist(), K), key=lambda q: q[1]):
            if k != last: f.write(f"usemtl {tag(order[k][0])}\n"); last = k
            f.write("f %d %d %d\n" % tuple(q + base for q in t))
        base += len(V)
print("triangles", {n: len(F) for n, _, F, _ in parts}, "total", sum(len(p[2]) for p in parts)); print("colours", {n: c for n, (_, c) in order})
