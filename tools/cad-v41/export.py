# SPDX-License-Identifier: GPL-3.0-or-later
"""Offline conversion of existing FreeCAD BREP shapes. Never run embedded CAD code."""

import argparse
import gzip
import hashlib
import io
import re
import struct
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

import fast_simplification as simplify
import numpy as np


def components(source):
    if (
        hashlib.sha256(Path(source).read_bytes()).hexdigest()
        != "e127cb30e21f738c714cc876cf199b74fe631f08f17c8fde7b18739fc40124fa"
    ):
        raise ValueError(
            "Expected the v4.1.0 assembly. Recheck group IDs before updating."
        )
    z = zipfile.ZipFile(source)
    objects = ET.fromstring(z.read("Document.xml")).findall("./ObjectData/Object")
    props = {
        x.get("name"): {p.get("name"): p for p in x.findall("./Properties/Property")}
        for x in objects
    }
    parents = {
        l.get("value"): n
        for n, p in props.items()
        if "Group" in p
        for l in p["Group"][0]
    }
    for i, (n, p) in enumerate(props.items()):
        if (
            "Shape" not in p
            or not p["Shape"][0].get("file")
            or p["Visibility"][0].get("value") != "true"
        ):
            continue
        labels = []
        while n in parents:
            n = parents[n]
            labels.append(props[n]["Label"][0].get("value"))
        path = "/".join(reversed(labels))
        title = p["Label"][0].get("value")
        if any(
            k in path.lower()
            for k in [
                "kit",
                "optional",
                "lcs_collection",
                "tube",
                "y-drag-chain",
                "x-drag-chain-asm/x-drag-chain",
            ]
        ):
            continue
        if i in (367, 651, 504, 440, 249, 254) or title.startswith(
            ("LCS_", "Sketch", "a2pLCS")
        ):
            continue
        yield i, title, path, z.read(p["Shape"][0].get("file"))


def tessellate(data):
    from OCP.BRep import BRep_Builder, BRep_Tool
    from OCP.BRepMesh import BRepMesh_IncrementalMesh
    from OCP.BRepTools import BRepTools
    from OCP.TopAbs import TopAbs_FACE, TopAbs_REVERSED
    from OCP.TopExp import TopExp_Explorer
    from OCP.TopLoc import TopLoc_Location
    from OCP.TopoDS import TopoDS, TopoDS_Shape

    s = TopoDS_Shape()
    BRepTools.Read_s(s, io.BytesIO(data), BRep_Builder())
    if s.IsNull():
        raise ValueError("null solid")
    BRepMesh_IncrementalMesh(s, 0.28, False, 0.52, False)
    it = TopExp_Explorer(s, TopAbs_FACE)
    verts = []
    tris = []
    while it.More():
        face = TopoDS.Face_s(it.Current())
        loc = TopLoc_Location()
        mesh = BRep_Tool.Triangulation_s(face, loc)
        if mesh is not None:
            mat = loc.Transformation()
            start = len(verts) - 1
            rev = face.Orientation() == TopAbs_REVERSED
            for k in range(1, mesh.NbNodes() + 1):
                verts.append(mesh.Node(k).Transformed(mat).Coord())
            for k in range(1, mesh.NbTriangles() + 1):
                a, b, c = mesh.Triangle(k).Get()
                if rev:
                    b, c = c, b
                tris.append((a + start, b + start, c + start))
        it.Next()
    if not verts:
        raise ValueError("empty")
    v, idx = np.unique(np.round(verts, 4), axis=0, return_inverse=True)
    t = idx.reshape(-1)[np.array(tris)]
    return v, t[(t[:, 0] != t[:, 1]) & (t[:, 1] != t[:, 2]) & (t[:, 0] != t[:, 2])]


# Coordinates relative to bottom lens, datum targets, upper camera and nozzle axes.
ORIGINS = [
    (300.357, 134.993, 47.27),
    (300.357, 134.993, 47.27),
    (300.40, 180, 52.99),
    (300.47, 89.56, 49.95),
    (300.357, 215.172, 47.27),
    (443.775, 215.172, 47.27),
    (420.075, 152.054, 78.77),
    (467.491, 152.054, 78.77),
]


def group(i, path):
    if i in (106, 127, 128, 129, 556, 565):
        return 1
    if i in range(84, 93) or i == 102:
        return 2
    if 702 <= i <= 707:
        return 3
    if "Left-Z-Gantry" in path:
        return 6
    if "Right-Z-Gantry" in path:
        return 7
    if "Toolhead" in path or i == 246 or i >= 710:
        return 5
    if (
        "X-Gantry-Linear-Axis" in path or "Y-Gantry-Slider" in path or i == 371
    ) and i not in (315, 316):
        return 4
    return 0


def color(i, title):
    if i in (78, 116):
        return 0x58808A
    if i in (102, 707):
        return 0xE8F1F5
    if i in (106, 226):
        return 0x16BBA5
    if i in (221, 222, 33, 47, 223, 224, 565, 650):
        return 0x283C4A
    if i in (213, 214, 215, 216, 3, 16, 34, 42):
        return 0xF6B260
    if i in (245, 372, 208, 293, 84, 702, 369, 370):
        return 0x435465
    if i in (231, 211):
        return 0xE6604E
    if i in (230, 275):
        return 0x3F95CD
    if i in (388, 389, 555, 315, 316, 550):
        return 0x172937
    if i in (144, 256, 246, 552, 554, 71):
        return 0x13998C
    if "extrusion-20" in title:
        return 0xB3C6D3
    if "leg" in title:
        return 0x394E62
    if "rail" in title:
        return 0xA4B6C4
    if "blade" in title.lower():
        return 0x273E4D
    if re.search("screw|nut|nozzle|adapter|washer|Array", title, re.IGNORECASE):
        return 0xB2C3CC
    return 0x394C60


def build(source, out):
    groups = [[] for _ in ORIGINS]
    for i, title, path, data in components(source):
        if 560 <= i <= 563:
            continue  # unsupported floating cable-chain fasteners
        g = group(i, path)
        v, t = tessellate(data)
        t = t.astype(np.int32)
        n = len(t)
        # Per-part budgets retain small features without reducing whole assemblies to hulls.
        limit = 100 if g >= 4 else 125
        if np.ptp(v, axis=0).max() > 25:
            limit = 900 if g >= 4 else 1300
        if i in [208, 293, 230, 231, 225, 245, 372, 551, 553]:
            limit = 1800
        if i in (78, 116):
            limit = n
        if i in (541, 542, 543, 546):
            limit = 2800
        if i in (369, 370, 556):
            limit = 3400
        if i in (55, 56, 57, 58, 539, 540):
            limit = 1400
        if n > limit:
            v, t = simplify.simplify(v, t, target_count=limit, agg=6)
        if len(t) == 0:
            raise ValueError(i)
        xyz = np.rint((v - np.array(ORIGINS[g])) * 40)
        if np.max(np.abs(xyz)) >= 32767:
            raise ValueError(i)
        xyz = xyz.astype(np.int32)
        a, b, c = xyz[t].transpose(1, 0, 2)
        normal = np.cross((b - a).astype(float), c - a)
        length = np.linalg.norm(normal, axis=1)
        t = t[length > 0]
        normal = normal[length > 0] / length[length > 0, None]
        # Bake view-independent material/lighting. All animated groups translate without rotating.
        rgb = color(i, title)
        light = np.clip(0.69 + normal @ [-0.22, -0.24, 0.34], 0.35, 1.13)
        cols = np.clip(
            light[:, None] * [(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255], 0, 255
        ).astype("u1")
        groups[g].append((xyz[t], cols))
    b = io.BytesIO()
    b.write(b"V41A")
    for j, parts in enumerate(groups):
        xyz = np.concatenate([p[0] for p in parts])
        cols = np.concatenate([p[1] for p in parts])
        vertices, faces = np.unique(xyz.reshape(-1, 3), axis=0, return_inverse=True)
        print(j, len(parts), len(vertices), len(xyz))
        b.write(struct.pack(">iii", len(parts), len(vertices), len(xyz)))
        b.write(vertices.astype(">i2").tobytes())
        b.write(faces.astype(">i4").tobytes())
        b.write(cols.tobytes())
    out.write_bytes(gzip.compress(b.getvalue(), compresslevel=7, mtime=0))


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("assembly", type=Path)
    cli.add_argument("output", type=Path)
    args = cli.parse_args()
    build(args.assembly, args.output)
