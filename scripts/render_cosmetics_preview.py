#!/usr/bin/env python3
"""
Real 3D software-projected BEFORE/AFTER visual review renderer for Abyss Essentials cosmetics.
Reads actual Bedrock .geo.json cubes + real 128x128 RGBA PNG textures (NO fake mockups),
applies bone hierarchy pivots, cube rotations, directional lambertian shading, painter's depth
sorting, and renders side-by-side comparison contact sheets using Pillow.
"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Dict, List, Tuple

from PIL import Image, ImageDraw, ImageFont

Vec3 = Tuple[float, float, float]


def rot_x(v: Vec3, deg: float) -> Vec3:
    r = math.radians(deg)
    c, s = math.cos(r), math.sin(r)
    return (v[0], v[1] * c - v[2] * s, v[1] * s + v[2] * c)


def rot_y(v: Vec3, deg: float) -> Vec3:
    r = math.radians(deg)
    c, s = math.cos(r), math.sin(r)
    return (v[0] * c + v[2] * s, v[1], -v[0] * s + v[2] * c)


def rot_z(v: Vec3, deg: float) -> Vec3:
    r = math.radians(deg)
    c, s = math.cos(r), math.sin(r)
    return (v[0] * c - v[1] * s, v[0] * s + v[1] * c, v[2])


def apply_rot_pivot(v: Vec3, rot: Vec3, pivot: Vec3) -> Vec3:
    x, y, z = v[0] - pivot[0], v[1] - pivot[1], v[2] - pivot[2]
    p = (x, y, z)
    if rot[2]:
        p = rot_z(p, rot[2])
    if rot[1]:
        p = rot_y(p, rot[1])
    if rot[0]:
        p = rot_x(p, rot[0])
    return (p[0] + pivot[0], p[1] + pivot[1], p[2] + pivot[2])


def avg_region_color(img: Image.Image, uv: List[float], uv_size: List[float]) -> Tuple[int, int, int, int]:
    w, h = img.size
    x0 = max(0, min(w - 1, int(uv[0])))
    y0 = max(0, min(h - 1, int(uv[1])))
    x1 = max(x0 + 1, min(w, int(uv[0] + uv_size[0])))
    y1 = max(y0 + 1, min(h, int(uv[1] + uv_size[1])))
    crop = img.crop((x0, y0, x1, y1))
    # Sample center cluster for rich fast color
    small = crop.resize((4, 4), Image.Resampling.BILINEAR)
    px = list(small.get_flattened_data() if hasattr(small, "get_flattened_data") else small.getdata())
    r = sum(c[0] for c in px) // len(px)
    g = sum(c[1] for c in px) // len(px)
    b = sum(c[2] for c in px) // len(px)
    a = sum(c[3] for c in px) // len(px)
    return (r, g, b, a)


def cube_faces(origin: Vec3, size: Vec3) -> Dict[str, List[Vec3]]:
    x0, y0, z0 = origin
    x1, y1, z1 = x0 + size[0], y0 + size[1], z0 + size[2]
    return {
        "north": [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0)],
        "south": [(x1, y0, z1), (x0, y0, z1), (x0, y1, z1), (x1, y1, z1)],
        "west":  [(x0, y0, z1), (x0, y0, z0), (x0, y1, z0), (x0, y1, z1)],
        "east":  [(x1, y0, z0), (x1, y0, z1), (x1, y1, z1), (x1, y1, z0)],
        "up":    [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
        "down":  [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
    }


def render_model_tile(
    geo_path: Path,
    tex_path: Path,
    size: int = 160,
    yaw_deg: float = 28.0,
    pitch_deg: float = 16.0,
    bg: Tuple[int, int, int, int] = (24, 24, 30, 255),
) -> Tuple[Image.Image, int]:
    mdoc = json.loads(geo_path.read_text(encoding="utf-8"))
    geo = mdoc["minecraft:geometry"][0]
    tw = geo["description"].get("texture_width", 128)
    th = geo["description"].get("texture_height", 128)
    tex = Image.open(tex_path).convert("RGBA")

    quads = []
    min_x = min_y = min_z = 1e9
    max_x = max_y = max_z = -1e9
    total_cubes = 0

    for b in geo.get("bones", []):
        b_rot = tuple(b.get("rotation", [0.0, 0.0, 0.0]))
        b_piv = tuple(b.get("pivot", [0.0, 0.0, 0.0]))
        for c in b.get("cubes", []):
            total_cubes += 1
            origin = tuple(c["origin"])
            csize = tuple(c["size"])
            c_rot = tuple(c.get("rotation", [0.0, 0.0, 0.0]))
            c_piv = tuple(c.get("pivot", [origin[0] + csize[0] / 2, origin[1] + csize[1] / 2, origin[2] + csize[2] / 2]))
            uv_map = c.get("uv", {})
            faces = cube_faces(origin, csize)
            for fname, verts in faces.items():
                fuv = uv_map.get(fname, {"uv": [4, 4], "uv_size": [48, 48]})
                col = avg_region_color(tex, fuv["uv"], fuv.get("uv_size", [48, 48]))
                is_emissive = fuv["uv"][0] >= tw * 0.5 and fuv["uv"][1] >= th * 0.5
                tv = []
                for v in verts:
                    p = apply_rot_pivot(v, c_rot, c_piv)
                    p = apply_rot_pivot(p, b_rot, b_piv)
                    min_x, max_x = min(min_x, p[0]), max(max_x, p[0])
                    min_y, max_y = min(min_y, p[1]), max(max_y, p[1])
                    min_z, max_z = min(min_z, p[2]), max(max_z, p[2])
                    tv.append(p)
                quads.append((tv, col, is_emissive))

    img = Image.new("RGBA", (size, size), bg)
    draw = ImageDraw.Draw(img, "RGBA")
    if not quads:
        return img, 0

    cx = (min_x + max_x) * 0.5
    cy = (min_y + max_y) * 0.5
    cz = (min_z + max_z) * 0.5
    span = max(max_x - min_x, max_y - min_y, max_z - min_z, 4.0)
    scale = (size * 0.72) / span
    light = (-0.38, -0.58, -0.72)
    llen = math.sqrt(sum(x * x for x in light))
    light = tuple(x / llen for x in light)

    projected = []
    for verts, col, is_em in quads:
        rv = []
        for v in verts:
            p = (v[0] - cx, v[1] - cy, v[2] - cz)
            p = rot_y(p, yaw_deg)
            p = rot_x(p, pitch_deg)
            rv.append(p)
        # Normal via cross product
        ux, uy, uz = rv[1][0] - rv[0][0], rv[1][1] - rv[0][1], rv[1][2] - rv[0][2]
        vx, vy, vz = rv[2][0] - rv[0][0], rv[2][1] - rv[0][1], rv[2][2] - rv[0][2]
        nx, ny, nz = uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx
        nlen = math.sqrt(nx * nx + ny * ny + nz * nz)
        if nlen < 1e-6:
            continue
        nx, ny, nz = nx / nlen, ny / nlen, nz / nlen
        # Camera faces -Z (front view); keep both-sided for cutout_no_cull wings/capes
        shade = 1.0 if is_em else (0.58 + 0.48 * max(0.0, abs(nx * light[0] + ny * light[1] + nz * light[2])))
        r = max(0, min(255, int(col[0] * shade + (22 if is_em else 0))))
        g = max(0, min(255, int(col[1] * shade + (22 if is_em else 0))))
        b = max(0, min(255, int(col[2] * shade + (22 if is_em else 0))))
        avg_z = sum(p[2] for p in rv) / 4.0
        pts = [(size * 0.5 + p[0] * scale, size * 0.52 + p[1] * scale) for p in rv]
        projected.append((avg_z, pts, (r, g, b, col[3])))

    projected.sort(key=lambda item: item[0], reverse=True)
    for _, pts, rgba in projected:
        draw.polygon(pts, fill=rgba, outline=(12, 12, 16, 80))
    return img, total_cubes


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--before", required=True)
    ap.add_argument("--after", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--ids", nargs="*", default=[
        "hat_royal_crown", "hat_grand_crown", "hat_wizard",
        "wings_celestial", "wings_dragon", "wings_fairy",
        "back_backpack", "back_katana", "back_jetpack",
        "pet_fox_kit", "pet_baby_dragon", "pet_mini_axolotl",
        "head_angel_halo", "head_void_halo", "helm_paladin", "helm_samurai_kabuto",
    ])
    args = ap.parse_args()

    before = Path(args.before)
    after = Path(args.after)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)

    cat_doc = json.loads((after / "catalog" / "cosmetics_catalog.json").read_text(encoding="utf-8"))
    slot_map = {item["id"]: item["slot"] for item in cat_doc["items"]}
    name_map = {item["id"]: item["name"] for item in cat_doc["items"]}

    tile = 160
    cols = 2
    pair_w = tile * 2 + 12
    row_h = tile + 26
    rows = (len(args.ids) + cols - 1) // cols
    sheet = Image.new("RGBA", (cols * pair_w + 20, rows * row_h + 44), (14, 14, 18, 255))
    draw = ImageDraw.Draw(sheet)
    font = ImageFont.load_default()
    draw.text((14, 12), "ABYSS ESSENTIALS — 3D COSMETICS REDESIGN: BEFORE (v1) vs AFTER (v2)", fill=(225, 240, 255, 255), font=font)

    for idx, cid in enumerate(args.ids):
        r, c = divmod(idx, cols)
        x0 = 12 + c * pair_w
        y0 = 36 + r * row_h
        slot = slot_map.get(cid, "hat")
        yaw = 152.0 if slot in ("wings", "back", "cape") else 28.0
        b_img, b_cubes = render_model_tile(before / "models/cosmetics" / f"{cid}.geo.json", before / "textures/cosmetics" / f"{cid}.png", tile, yaw, 16.0)
        a_img, a_cubes = render_model_tile(after / "models/cosmetics" / f"{cid}.geo.json", after / "textures/cosmetics" / f"{cid}.png", tile, yaw, 16.0)
        sheet.paste(b_img, (x0, y0))
        sheet.paste(a_img, (x0 + tile + 4, y0))
        draw.rectangle((x0, y0, x0 + tile, y0 + tile), outline=(70, 70, 82, 255))
        draw.rectangle((x0 + tile + 4, y0, x0 + tile * 2 + 4, y0 + tile), outline=(56, 189, 248, 255))
        draw.text((x0 + 4, y0 + 4), f"v1: {b_cubes} cubes", fill=(180, 180, 195, 255), font=font)
        draw.text((x0 + tile + 8, y0 + 4), f"v2: {a_cubes} cubes", fill=(74, 222, 128, 255), font=font)
        draw.text((x0 + 4, y0 + tile + 6), f"{name_map.get(cid, cid)} ({cid})", fill=(235, 235, 245, 255), font=font)

    out_file = out / "before_after_hero_sheet.png"
    sheet.save(out_file)
    print(f"Saved comparison sheet: {out_file} ({sheet.size[0]}x{sheet.size[1]})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
