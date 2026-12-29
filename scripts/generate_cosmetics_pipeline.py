#!/usr/bin/env python3
"""
Abyss Essentials — Repeatable 3D Cosmetics Asset Pipeline Generator.

Generates 105 genuinely unique, Blockbench-compatible (.geo.json 1.12.0) 3D cosmetics
with multi-part bone hierarchies, unique procedural 64x64 RGBA PNG textures (pure stdlib
zlib/struct, zero external dependencies), Bedrock keyframe .animation.json files,
.material.json definitions, and catalog/cosmetics_catalog.json.

Every cosmetic has a unique ID, unique 3D silhouette & geometry topology hash (verified
against reskins/duplicates by scripts/validate_cosmetics.py), original Abyss design,
and is 100% free.
"""

from __future__ import annotations

import hashlib
import json
import math
import os
import struct
import zlib
from pathlib import Path
from typing import Any, Dict, List, Tuple

from cosmetics_v2_part1 import (
    build_back_v2,
    build_face_v2,
    build_hat_v2,
    build_pet_v2,
    build_wings_v2,
)
from cosmetics_v2_part2 import (
    build_aura_v2,
    build_cape_v2,
    build_companion_v2,
    build_helmet_v2,
    build_special_v2,
)

ROOT = Path(__file__).resolve().parent.parent
ASSET_BASE = ROOT / "mods" / "abyss-essentials" / "src" / "main" / "resources" / "assets" / "abyss"
MODELS_DIR = ASSET_BASE / "models" / "cosmetics"
TEX_DIR = ASSET_BASE / "textures" / "cosmetics"
ANIM_DIR = ASSET_BASE / "animations" / "cosmetics"
MAT_DIR = ASSET_BASE / "materials" / "cosmetics"
CATALOG_DIR = ASSET_BASE / "catalog"

ATLAS_W = 128
ATLAS_H = 128
QUAD = ATLAS_W // 2  # 64px per semantic quadrant


# ---------------------------------------------------------------------------
# Pure-stdlib PNG writer
# ---------------------------------------------------------------------------

def _png_chunk(tag: bytes, data: bytes) -> bytes:
    crc = zlib.crc32(tag + data) & 0xFFFFFFFF
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)


def write_png(path: Path, width: int, height: int, pixels: bytearray) -> bytes:
    """Write RGBA pixel buffer (len == width*height*4) to a valid PNG file."""
    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)  # filter type 0 (None)
        raw.extend(pixels[y * stride:(y + 1) * stride])
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=6)
    data = b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr) + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    return data


def hex_to_rgba(color: int, alpha: int = 255) -> Tuple[int, int, int, int]:
    return ((color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF, alpha)


def clamp_byte(v: float) -> int:
    return max(0, min(255, int(round(v))))


def shade_rgb(rgb: Tuple[int, int, int, int], factor: float) -> Tuple[int, int, int, int]:
    return (clamp_byte(rgb[0] * factor), clamp_byte(rgb[1] * factor), clamp_byte(rgb[2] * factor), rgb[3])


def lerp_rgb(a: Tuple[int, int, int, int], b: Tuple[int, int, int, int], t: float) -> Tuple[int, int, int, int]:
    t = max(0.0, min(1.0, t))
    return (
        clamp_byte(a[0] + (b[0] - a[0]) * t),
        clamp_byte(a[1] + (b[1] - a[1]) * t),
        clamp_byte(a[2] + (b[2] - a[2]) * t),
        clamp_byte(a[3] + (b[3] - a[3]) * t),
    )


def paint_cosmetic_texture(
    path: Path,
    cosmetic_id: str,
    primary: int,
    accent: int,
    secondary: int,
    pattern: str,
    translucent: bool = False,
) -> Tuple[str, int]:
    """Generate a crisp 128x128 painterly RGBA UV atlas split into 4 semantic 64x64 quadrants:
    - [0..63, 0..63]     Primary surface (high-detail material + AO + bevels + specular)
    - [64..127, 0..63]   Accent / filigree / feather-tip / blade trim surface
    - [0..63, 64..127]   Secondary / dark armor / stitched leather / strap surface
    - [64..127, 64..127] Emissive core / eyes / gems / rune sigil glow
    """
    buf = bytearray(ATLAS_W * ATLAS_H * 4)
    seed = int(hashlib.sha256(cosmetic_id.encode()).hexdigest()[:8], 16)
    p = hex_to_rgba(primary, 222 if translucent else 255)
    a = hex_to_rgba(accent, 236 if translucent else 255)
    s = hex_to_rgba(secondary, 255)
    em = lerp_rgb(a, (255, 255, 255, 255), 0.42)
    qmax = float(QUAD - 1)

    def put(x: int, y: int, c: Tuple[int, int, int, int]) -> None:
        idx = (y * ATLAS_W + x) * 4
        buf[idx] = c[0]
        buf[idx + 1] = c[1]
        buf[idx + 2] = c[2]
        buf[idx + 3] = c[3]

    def noise(x: int, y: int, k: int = 1) -> float:
        h = ((x * 374761393 + y * 668265263 + seed * k) ^ (seed >> 5)) & 0xFFFFFFFF
        h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
        return ((h ^ (h >> 16)) & 0xFF) / 255.0

    def edge_ao(lx: int, ly: int) -> float:
        d = min(lx, QUAD - 1 - lx, ly, QUAD - 1 - ly)
        if d <= 1:
            return 0.60
        if d <= 3:
            return 0.78
        if d <= 5:
            return 0.90
        return 1.0

    for y in range(ATLAS_H):
        for x in range(ATLAS_W):
            n = (noise(x, y, 3) - 0.5) * 0.13
            n2 = (noise(x // 2, y // 2, 11) - 0.5) * 0.09
            n4 = (noise(x // 4, y // 4, 19) - 0.5) * 0.08
            if x < QUAD and y < QUAD:
                # Primary quadrant: rich high-detail painterly material + edge AO + rim specular
                ao = edge_ao(x, y)
                grad = 0.78 + 0.36 * (1.0 - y / qmax)
                spec = max(0.0, 1.0 - math.hypot(x - 18.0, y - 16.0) / 28.0) ** 2.4
                rim_tl = 0.12 if (x in (2, 3) or y in (2, 3)) else 0.0
                if pattern == "feather":
                    # Crisp central rachis quill + layered angled V-barbules + luminous tip fade
                    cx_off = abs(x - 31.5)
                    quill = cx_off <= 1.6
                    barb = math.sin((y - cx_off * 0.92) * 0.95) * 0.16
                    notch = -0.14 if (abs((y - cx_off * 0.92) % 10.0) < 0.8 and cx_off > 3) else 0.0
                    tip = max(0.0, (y - 36.0) / 27.0)
                    c = lerp_rgb(shade_rgb(p, (grad + barb + notch + n * 0.38) * ao + rim_tl), shade_rgb(a, 1.20), tip * 0.62)
                    if quill:
                        c = lerp_rgb(c, shade_rgb(s, 1.05), 0.52)
                    c = lerp_rgb(c, (255, 255, 255, c[3]), spec * 0.28)
                elif pattern == "scale":
                    # Staggered scalloped dragon scales with deep crevices & specular crests
                    row = y // 10
                    sx = (x + (row % 2) * 5) % 10
                    sy = y % 10
                    d = math.hypot(sx - 4.5, sy - 3.5)
                    ridge = 1.20 if (2.6 < d < 4.4 and sy < 6) else (0.64 if sy >= 8 else 1.02 - d * 0.06)
                    row_tint = 0.96 + (row % 2) * 0.08
                    c = shade_rgb(p, grad * ridge * row_tint * ao + n * 0.42 + rim_tl)
                    if d < 1.8 and sy < 4:
                        c = lerp_rgb(c, a, 0.24)
                    c = lerp_rgb(c, (255, 255, 255, c[3]), spec * 0.32)
                elif pattern == "fabric":
                    # Crisp twill weave + draped fold lighting + stitched accent border
                    weave = 0.06 if ((x + y) % 4 == 0) else (-0.05 if ((x - y) % 4 == 0) else 0.0)
                    fold = math.sin(x * 0.22 + n4 * 2.5) * 0.10 + math.sin(y * 0.14) * 0.05
                    c = shade_rgb(p, (grad + weave + fold + n * 0.32) * ao + rim_tl)
                    border_band = (x in (6, 57) or y in (6, 57))
                    stitch = (x in (9, 54) and y % 5 < 3) or (y in (9, 54) and x % 5 < 3)
                    if border_band:
                        c = lerp_rgb(c, s, 0.36)
                    if stitch:
                        c = lerp_rgb(c, a, 0.65)
                elif pattern == "metal":
                    # Anodized brushed steel + crisp diagonal reflection band + chamfer rivets
                    streak = math.sin((x * 0.45 + y * 0.08) + n2 * 1.6) * 0.09
                    sheen = max(0.0, 1.0 - abs((x * 0.72 + y * 0.68) - 42.0) / 14.0) ** 2.0
                    bevel = 0.24 if (x in (2, 3, 4) or y in (2, 3, 4)) else (-0.18 if (x in (59, 60, 61) or y in (59, 60, 61)) else 0.0)
                    rivet_d = min(
                        math.hypot(x - 10, y - 10),
                        math.hypot(x - 53, y - 10),
                        math.hypot(x - 10, y - 53),
                        math.hypot(x - 53, y - 53),
                    )
                    c = shade_rgb(p, (0.82 + 0.22 * math.sin((x + y) * 0.12) + streak + bevel + n * 0.20) * ao)
                    c = lerp_rgb(c, (255, 255, 255, c[3]), sheen * 0.30 + spec * 0.34)
                    if rivet_d < 2.2:
                        c = lerp_rgb(a, (255, 255, 255, c[3]), 0.55 if rivet_d < 1.1 else 0.15)
                    elif rivet_d < 3.2:
                        c = shade_rgb(c, 0.55)
                elif pattern == "crystal":
                    # Sharp faceted diamond planes + internal prism refraction + caustic glint
                    facet = ((x * 5 - y * 3) % 21) / 21.0
                    facet2 = ((x * 2 + y * 7) % 17) / 17.0
                    prism = max(0.0, 1.0 - abs((x - y) - 6) / 6.0)
                    c = lerp_rgb(shade_rgb(p, 0.70 * ao), shade_rgb(a, 1.24), facet * 0.50 + facet2 * 0.28)
                    if abs(x + y - 46) <= 2 or abs(x * 0.8 - y - 4) <= 1.2:
                        c = lerp_rgb(c, (255, 255, 255, c[3]), 0.74)
                    else:
                        c = lerp_rgb(c, (220, 245, 255, c[3]), prism * 0.32 + spec * 0.28)
                elif pattern == "wood":
                    # Layered organic wood rings + plank bevel seams
                    grain = math.sin(y * 0.42 + noise(x // 6, y // 6, 7) * 3.4) * 0.13
                    seam = 0.62 if (y % 16 in (0, 1)) else (1.10 if y % 16 == 2 else 1.0)
                    c = shade_rgb(p, (grad + grain + n * 0.40) * seam * ao + rim_tl)
                else:
                    c = shade_rgb(p, (grad + n + n4) * ao + rim_tl)
                put(x, y, c)
            elif x >= QUAD and y < QUAD:
                # Accent / ornate trim quadrant: embossed chevron filigree + specular gleam
                lx, ly = x - QUAD, y
                ao = edge_ao(lx, ly)
                chev = 0.18 * math.sin((abs(lx - 31.5) + ly) * 0.34)
                filigree = (lx in (5, 58) or ly in (5, 58))
                spec = max(0.0, 1.0 - math.hypot(lx - 20.0, ly - 18.0) / 26.0) ** 2.2
                c = shade_rgb(a, (0.94 + chev + n * 0.28) * ao)
                if filigree:
                    c = lerp_rgb(c, (255, 255, 255, c[3]), 0.34)
                c = lerp_rgb(c, (255, 255, 255, c[3]), spec * 0.38)
                put(x, y, c)
            elif x < QUAD and y >= QUAD:
                # Secondary / armored leather quadrant with stitched seams & metal studs
                lx, ly = x, y - QUAD
                ao = edge_ao(lx, ly)
                stitch = ((ly in (7, 56) and lx % 6 < 3) or (lx in (7, 56) and ly % 6 < 3))
                panel_seam = (lx == 31 or ly == 31)
                c = shade_rgb(s, (0.92 + n2 + n4 + n * 0.38) * ao)
                if panel_seam:
                    c = shade_rgb(c, 0.72)
                if stitch:
                    c = lerp_rgb(c, a, 0.56)
                put(x, y, c)
            else:
                # Emissive core quadrant: white-hot radiant jewel facet + arcane rune ring + ticks
                lx, ly = x - QUAD, y - QUAD
                dx = (lx - 31.5) / 31.5
                dy = (ly - 31.5) / 31.5
                dist = math.sqrt(dx * dx + dy * dy)
                ang = math.atan2(dy, dx)
                glow = max(0.0, 1.0 - dist * 0.78) ** 1.25
                facet_glint = 0.22 if ((abs(dx) + abs(dy)) < 0.62 and (lx - ly) % 14 < 3) else 0.0
                ring = max(0.0, 1.0 - abs(dist - 0.68) * 14.0)
                ticks = (0.54 < dist < 0.82) and (abs(math.sin(ang * (3.0 + (seed % 4)))) < 0.14)
                c = lerp_rgb(a, em, glow)
                c = lerp_rgb(c, (255, 255, 255, 255), (glow ** 2.0) * 0.80 + ring * 0.50 + facet_glint + (0.42 if ticks else 0.0))
                put(x, y, (c[0], c[1], c[2], 255))

    # Per-cosmetic micro-engraved diamond highlight motif inside primary & accent quadrants
    motif_step = 12 + (seed % 5) * 2
    for ly in range(8, QUAD - 8, motif_step):
        for lx in range(8, QUAD - 8, motif_step):
            if (lx + ly + seed) % 3 == 0:
                idx = (ly * ATLAS_W + (QUAD + lx)) * 4
                buf[idx] = clamp_byte(buf[idx] * 1.12 + 16)
                buf[idx + 1] = clamp_byte(buf[idx + 1] * 1.12 + 16)
                buf[idx + 2] = clamp_byte(buf[idx + 2] * 1.12 + 16)

    png_bytes = write_png(path, ATLAS_W, ATLAS_H, buf)
    return hashlib.sha256(png_bytes).hexdigest(), len(png_bytes)


# ---------------------------------------------------------------------------
# Cube / Bone helper matching Bedrock .geo.json 1.12.0 conventions
# ---------------------------------------------------------------------------

def _uv_box(region: str, jitter: int = 0) -> Dict[str, Any]:
    """Return distinct per-face UV crops inside each 64x64 atlas quadrant so adjacent faces never look flat or copy-pasted."""
    rx, ry = {
        "primary": (0, 0),
        "accent": (QUAD, 0),
        "secondary": (0, QUAD),
        "emissive": (QUAD, QUAD),
    }[region]
    ox = (jitter % 5) * 2
    oy = ((jitter // 5) % 4) * 2
    return {
        "north": {"uv": [rx + 3 + ox, ry + 3 + oy], "uv_size": [48, 48]},
        "south": {"uv": [rx + 5 + oy, ry + 5 + ox], "uv_size": [46, 46]},
        "east":  {"uv": [rx + 2 + ox, ry + 4 + oy], "uv_size": [34, 48]},
        "west":  {"uv": [rx + 20 + oy, ry + 4 + ox], "uv_size": [34, 48]},
        "up":    {"uv": [rx + 4 + ox, ry + 2 + oy], "uv_size": [48, 32]},
        "down":  {"uv": [rx + 4 + oy, ry + 22 + ox], "uv_size": [48, 32]},
    }


def cube(
    x: float,
    y: float,
    z: float,
    w: float,
    h: float,
    d: float,
    region: str = "primary",
    rotation: List[float] | None = None,
    pivot: List[float] | None = None,
    inflate: float = 0.0,
) -> Dict[str, Any]:
    """Create a Bedrock cube in model pixel units (1/16 block) with per-cube UV diversity."""
    jitter = abs(int(round(x * 7 + y * 13 + z * 19 + w * 3))) % 20
    obj: Dict[str, Any] = {
        "origin": [round(x, 3), round(y, 3), round(z, 3)],
        "size": [round(max(0.15, w), 3), round(max(0.15, h), 3), round(max(0.15, d), 3)],
        "uv": _uv_box(region, jitter),
    }
    if inflate != 0.0:
        obj["inflate"] = round(inflate, 3)
    if rotation:
        obj["rotation"] = [round(v, 2) for v in rotation]
        obj["pivot"] = [round(v, 3) for v in (pivot if pivot else [x + w / 2, y + h / 2, z + d / 2])]
    return obj


def bone(
    name: str,
    cubes: List[Dict[str, Any]],
    pivot: List[float] | None = None,
    parent: str | None = None,
    rotation: List[float] | None = None,
) -> Dict[str, Any]:
    b: Dict[str, Any] = {"name": name}
    if parent:
        b["parent"] = parent
    b["pivot"] = [round(v, 3) for v in (pivot if pivot else [0.0, 0.0, 0.0])]
    if rotation:
        b["rotation"] = [round(v, 2) for v in rotation]
    b["cubes"] = cubes
    return b


# ---------------------------------------------------------------------------
# Animation JSON generator
# ---------------------------------------------------------------------------

def build_animation(cosmetic_id: str, anim_type: str) -> Dict[str, Any]:
    short = cosmetic_id.replace("-", "_")
    if anim_type == "wings_flap":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 2.4,
                    "bones": {
                        "wing_left": {"rotation": {"0.0": [0, 14, -4], "1.2": [0, 38, 6], "2.4": [0, 14, -4]}},
                        "wing_right": {"rotation": {"0.0": [0, -14, 4], "1.2": [0, -38, -6], "2.4": [0, -14, 4]}},
                    },
                },
                f"animation.abyss.{short}.walk": {
                    "loop": True,
                    "animation_length": 0.9,
                    "bones": {
                        "wing_left": {"rotation": {"0.0": [-4, 16, -6], "0.45": [6, 48, 12], "0.9": [-4, 16, -6]}},
                        "wing_right": {"rotation": {"0.0": [-4, -16, 6], "0.45": [6, -48, -12], "0.9": [-4, -16, 6]}},
                    },
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 0.7,
                    "bones": {
                        "wing_left": {"rotation": {"0.0": [6, 8, -8], "0.35": [-10, 56, 14], "0.7": [6, 8, -8]}},
                        "wing_right": {"rotation": {"0.0": [6, -8, 8], "0.35": [-10, -56, -14], "0.7": [6, -8, 8]}},
                    },
                },
            },
        }
    if anim_type == "spin_top":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 0.6,
                    "bones": {"spinner": {"rotation": {"0.0": [0, 0, 0], "0.3": [0, 180, 0], "0.6": [0, 360, 0]}}},
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 0.25,
                    "bones": {"spinner": {"rotation": {"0.0": [0, 0, 0], "0.25": [0, 360, 0]}}},
                },
            },
        }
    if anim_type == "float_bob":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 2.4,
                    "bones": {
                        "root": {
                            "position": {"0.0": [0, 0, 0], "1.2": [0, 1.5, 0], "2.4": [0, 0, 0]},
                            "rotation": {"0.0": [0, -6, 0], "1.2": [0, 10, 4], "2.4": [0, -6, 0]},
                        },
                        "wing_left": {"rotation": {"0.0": [0, 0, -10], "0.6": [0, 0, 26], "1.2": [0, 0, -10], "1.8": [0, 0, 26], "2.4": [0, 0, -10]}},
                        "wing_right": {"rotation": {"0.0": [0, 0, 10], "0.6": [0, 0, -26], "1.2": [0, 0, 10], "1.8": [0, 0, -26], "2.4": [0, 0, 10]}},
                    },
                },
                f"animation.abyss.{short}.walk": {
                    "loop": True,
                    "animation_length": 0.8,
                    "bones": {
                        "root": {
                            "position": {"0.0": [0, 0, 0], "0.4": [0, 1.8, 0], "0.8": [0, 0, 0]},
                            "rotation": {"0.0": [10, -8, 0], "0.4": [14, 8, 0], "0.8": [10, -8, 0]},
                        },
                        "wing_left": {"rotation": {"0.0": [0, 0, -24], "0.2": [0, 0, 38], "0.4": [0, 0, -24], "0.6": [0, 0, 38], "0.8": [0, 0, -24]}},
                        "wing_right": {"rotation": {"0.0": [0, 0, 24], "0.2": [0, 0, -38], "0.4": [0, 0, 24], "0.6": [0, 0, -38], "0.8": [0, 0, 24]}},
                    },
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 1.2,
                    "bones": {
                        "root": {"rotation": {"0.0": [0, 0, 0], "0.6": [0, 180, 6], "1.2": [0, 360, 0]}},
                        "wing_left": {"rotation": {"0.0": [0, 0, -30], "0.3": [0, 0, 42], "0.6": [0, 0, -30], "0.9": [0, 0, 42], "1.2": [0, 0, -30]}},
                        "wing_right": {"rotation": {"0.0": [0, 0, 30], "0.3": [0, 0, -42], "0.6": [0, 0, 30], "0.9": [0, 0, -42], "1.2": [0, 0, 30]}},
                    },
                },
            },
        }
    if anim_type == "orbit_spin":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 4.0,
                    "bones": {
                        "ring": {"rotation": {"0.0": [0, 0, 0], "2.0": [0, 180, 0], "4.0": [0, 360, 0]}},
                        "root": {"position": {"0.0": [0, 0, 0], "2.0": [0, 1.0, 0], "4.0": [0, 0, 0]}},
                    },
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 1.8,
                    "bones": {"ring": {"rotation": {"0.0": [18, 0, 0], "0.9": [-18, 180, 12], "1.8": [18, 360, 0]}}},
                },
            },
        }
    if anim_type == "cape_billow":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 2.8,
                    "bones": {"cape_lower": {"rotation": {"0.0": [6, 0, 0], "1.4": [14, 0, 0], "2.8": [6, 0, 0]}}},
                },
                f"animation.abyss.{short}.walk": {
                    "loop": True,
                    "animation_length": 0.9,
                    "bones": {"cape_lower": {"rotation": {"0.0": [18, 0, -3], "0.45": [30, 0, 3], "0.9": [18, 0, -3]}}},
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 1.2,
                    "bones": {"cape_lower": {"rotation": {"0.0": [12, 0, 0], "0.6": [28, 0, 0], "1.2": [12, 0, 0]}}},
                },
            },
        }
    if anim_type == "sway":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 2.4,
                    "bones": {"root": {"rotation": {"0.0": [0, 0, -5], "1.2": [0, 0, 5], "2.4": [0, 0, -5]}}},
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 1.0,
                    "bones": {"root": {"rotation": {"0.0": [0, 0, -12], "0.5": [0, 0, 12], "1.0": [0, 0, -12]}}},
                },
            },
        }
    if anim_type == "pet_idle":
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.abyss.{short}.idle": {
                    "loop": True,
                    "animation_length": 1.8,
                    "bones": {
                        "root": {"position": {"0.0": [0, 0, 0], "0.9": [0, 1.3, 0], "1.8": [0, 0, 0]},
                                 "rotation": {"0.0": [0, -5, 0], "0.9": [0, 5, 0], "1.8": [0, -5, 0]}},
                        "tail": {"rotation": {"0.0": [0, -16, 0], "0.9": [0, 16, 0], "1.8": [0, -16, 0]}},
                        "wing_left": {"rotation": {"0.0": [0, 0, -18], "0.45": [0, 0, 32], "0.9": [0, 0, -18], "1.35": [0, 0, 32], "1.8": [0, 0, -18]}},
                        "wing_right": {"rotation": {"0.0": [0, 0, 18], "0.45": [0, 0, -32], "0.9": [0, 0, 18], "1.35": [0, 0, -32], "1.8": [0, 0, 18]}},
                        "leg_left": {"rotation": {"0.0": [-6, 0, 0], "0.9": [6, 0, 0], "1.8": [-6, 0, 0]}},
                        "leg_right": {"rotation": {"0.0": [6, 0, 0], "0.9": [-6, 0, 0], "1.8": [6, 0, 0]}},
                        "leg_fl": {"rotation": {"0.0": [-8, 0, 0], "0.9": [8, 0, 0], "1.8": [-8, 0, 0]}},
                        "leg_fr": {"rotation": {"0.0": [8, 0, 0], "0.9": [-8, 0, 0], "1.8": [8, 0, 0]}},
                        "leg_bl": {"rotation": {"0.0": [8, 0, 0], "0.9": [-8, 0, 0], "1.8": [8, 0, 0]}},
                        "leg_br": {"rotation": {"0.0": [-8, 0, 0], "0.9": [8, 0, 0], "1.8": [-8, 0, 0]}},
                    },
                },
                f"animation.abyss.{short}.walk": {
                    "loop": True,
                    "animation_length": 0.6,
                    "bones": {
                        "root": {"position": {"0.0": [0, 0, 0], "0.15": [0, 1.5, 0], "0.3": [0, 0.2, 0], "0.45": [0, 1.5, 0], "0.6": [0, 0, 0]},
                                 "rotation": {"0.0": [8, 0, -4], "0.3": [10, 0, 4], "0.6": [8, 0, -4]}},
                        "tail": {"rotation": {"0.0": [8, -32, 0], "0.3": [14, 32, 0], "0.6": [8, -32, 0]}},
                        "wing_left": {"rotation": {"0.0": [0, 0, -34], "0.15": [0, 0, 46], "0.3": [0, 0, -34], "0.45": [0, 0, 46], "0.6": [0, 0, -34]}},
                        "wing_right": {"rotation": {"0.0": [0, 0, 34], "0.15": [0, 0, -46], "0.3": [0, 0, 34], "0.45": [0, 0, -46], "0.6": [0, 0, 34]}},
                        "leg_left": {"rotation": {"0.0": [-32, 0, 0], "0.3": [32, 0, 0], "0.6": [-32, 0, 0]}},
                        "leg_right": {"rotation": {"0.0": [32, 0, 0], "0.3": [-32, 0, 0], "0.6": [32, 0, 0]}},
                        "leg_fl": {"rotation": {"0.0": [-36, 0, 0], "0.3": [36, 0, 0], "0.6": [-36, 0, 0]}},
                        "leg_fr": {"rotation": {"0.0": [36, 0, 0], "0.3": [-36, 0, 0], "0.6": [36, 0, 0]}},
                        "leg_bl": {"rotation": {"0.0": [36, 0, 0], "0.3": [-36, 0, 0], "0.6": [36, 0, 0]}},
                        "leg_br": {"rotation": {"0.0": [-36, 0, 0], "0.3": [36, 0, 0], "0.6": [-36, 0, 0]}},
                    },
                },
                f"animation.abyss.{short}.special": {
                    "loop": True,
                    "animation_length": 0.9,
                    "bones": {
                        "root": {"position": {"0.0": [0, 0, 0], "0.45": [0, 2.4, 0], "0.9": [0, 0, 0]},
                                 "rotation": {"0.0": [0, 0, 0], "0.45": [0, 180, 0], "0.9": [0, 360, 0]}},
                        "tail": {"rotation": {"0.0": [0, -34, 0], "0.45": [0, 34, 0], "0.9": [0, -34, 0]}},
                        "wing_left": {"rotation": {"0.0": [0, 0, -40], "0.22": [0, 0, 52], "0.45": [0, 0, -40], "0.67": [0, 0, 52], "0.9": [0, 0, -40]}},
                        "wing_right": {"rotation": {"0.0": [0, 0, 40], "0.22": [0, 0, -52], "0.45": [0, 0, 40], "0.67": [0, 0, -52], "0.9": [0, 0, 40]}},
                        "leg_left": {"rotation": {"0.0": [-24, 0, 0], "0.45": [24, 0, 0], "0.9": [-24, 0, 0]}},
                        "leg_right": {"rotation": {"0.0": [24, 0, 0], "0.45": [-24, 0, 0], "0.9": [24, 0, 0]}},
                    },
                },
            },
        }
    # Subtle static / breathing idle
    return {
        "format_version": "1.8.0",
        "animations": {
            f"animation.abyss.{short}.idle": {
                "loop": True,
                "animation_length": 3.2,
                "bones": {"root": {"position": {"0.0": [0, 0, 0], "1.6": [0, 0.25, 0], "3.2": [0, 0, 0]}}},
            }
        },
    }


# ---------------------------------------------------------------------------
# 105 UNIQUE 3D GEOMETRY BUILDERS
# Model coordinates: PlayerEntityModel space (1/16 block)
# Head: x[-4..4], y[-8..0], z[-4..4], front = -Z
# Body: x[-4..4], y[0..12], z[-2..2], back = +Z
# ---------------------------------------------------------------------------

def _wings_pair(left_cubes: List[Dict[str, Any]], right_cubes: List[Dict[str, Any]], pivot_y: float = 2.5, pivot_z: float = 2.5) -> List[Dict[str, Any]]:
    return [
        bone("wing_left", left_cubes, pivot=[-2.0, pivot_y, pivot_z]),
        bone("wing_right", right_cubes, pivot=[2.0, pivot_y, pivot_z]),
    ]


def _mirror_x(cubes: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    out = []
    for c in cubes:
        ox, oy, oz = c["origin"]
        w, h, d = c["size"]
        nc = dict(c)
        nc["origin"] = [round(-(ox + w), 3), oy, oz]
        if "rotation" in c:
            rx, ry, rz = c["rotation"]
            px, py, pz = c["pivot"]
            nc["rotation"] = [rx, -ry, -rz]
            nc["pivot"] = [round(-px, 3), py, pz]
        out.append(nc)
    return out


def _spec_hat(cid: str) -> List[Dict[str, Any]]:
    if cid == "hat_abyss_cap":
        return [bone("root", [
            cube(-4.4, -8.8, -4.4, 8.8, 3.0, 8.8, "primary"),
            cube(-4.0, -9.4, -4.0, 8.0, 0.8, 8.0, "primary"),
            cube(-4.3, -6.2, -8.2, 8.6, 0.7, 4.1, "secondary"),
            cube(-3.4, -6.0, -8.8, 6.8, 0.5, 1.0, "secondary"),
            cube(-1.5, -8.2, -4.6, 3.0, 1.6, 0.4, "emissive"),
            cube(-0.6, -9.7, -0.6, 1.2, 0.6, 1.2, "accent"),
            cube(-4.5, -6.4, -4.4, 9.0, 0.4, 8.8, "accent"),
        ])]
    if cid == "hat_propeller":
        return [
            bone("root", [
                cube(-4.3, -8.7, -4.3, 8.6, 2.8, 8.6, "primary"),
                cube(-4.2, -6.3, -7.2, 8.4, 0.6, 3.0, "accent"),
                cube(-2.2, -8.9, -2.2, 4.4, 0.5, 4.4, "accent"),
                cube(-0.6, -10.9, -0.6, 1.2, 2.2, 1.2, "secondary"),
                cube(-4.4, -6.5, 4.0, 8.8, 0.6, 0.5, "secondary"),
            ]),
            bone("spinner", [
                cube(-5.8, -11.1, -1.0, 11.6, 0.5, 2.0, "emissive"),
                cube(-1.0, -11.1, -5.8, 2.0, 0.5, 11.6, "accent"),
                cube(-1.1, -11.5, -1.1, 2.2, 0.7, 2.2, "secondary"),
            ], pivot=[0, -10.8, 0]),
        ]
    if cid == "hat_royal_crown":
        c = [
            cube(-4.5, -9.5, -4.5, 9.0, 2.0, 9.0, "primary"),
            cube(-4.6, -7.9, -4.6, 9.2, 0.5, 9.2, "secondary"),
            cube(-4.5, -11.6, -4.5, 2.0, 2.2, 1.4, "primary"),
            cube(2.5, -11.6, -4.5, 2.0, 2.2, 1.4, "primary"),
            cube(-1.2, -12.3, -4.6, 2.4, 2.9, 1.4, "primary"),
            cube(-4.5, -11.2, 3.1, 2.0, 1.8, 1.4, "primary"),
            cube(2.5, -11.2, 3.1, 2.0, 1.8, 1.4, "primary"),
            cube(-1.0, -11.8, 3.2, 2.0, 2.4, 1.4, "primary"),
            cube(-0.9, -9.1, -4.9, 1.8, 1.3, 0.5, "emissive"),
            cube(-3.8, -9.0, -4.8, 1.0, 0.9, 0.4, "accent"),
            cube(2.8, -9.0, -4.8, 1.0, 0.9, 0.4, "accent"),
        ]
        return [bone("root", c)]
    if cid == "hat_grand_crown":
        return [bone("root", [
            cube(-3.9, -11.6, -3.9, 7.8, 3.8, 7.8, "secondary"),
            cube(-4.6, -9.6, -4.6, 9.2, 2.1, 9.2, "primary"),
            cube(-4.7, -7.8, -4.7, 9.4, 0.6, 9.4, "accent"),
            cube(-4.6, -12.8, -4.6, 2.0, 3.2, 1.8, "primary"),
            cube(2.6, -12.8, -4.6, 2.0, 3.2, 1.8, "primary"),
            cube(-1.3, -13.6, -4.7, 2.6, 4.0, 1.8, "primary"),
            cube(-4.6, -12.5, 2.8, 2.0, 2.9, 1.8, "primary"),
            cube(2.6, -12.5, 2.8, 2.0, 2.9, 1.8, "primary"),
            cube(-1.2, -13.9, -1.2, 2.4, 2.6, 2.4, "primary"),
            cube(-0.6, -15.3, -0.6, 1.2, 1.5, 1.2, "emissive"),
            cube(-1.8, -14.7, -0.4, 3.6, 0.7, 0.8, "emissive"),
            cube(-1.1, -9.2, -5.0, 2.2, 1.4, 0.5, "emissive"),
        ])]
    if cid == "hat_plant_sprout":
        return [bone("root", [
            cube(-0.5, -11.8, -0.5, 1.0, 4.0, 1.0, "secondary"),
            cube(-0.9, -8.5, -0.9, 1.8, 0.9, 1.8, "primary"),
            cube(-4.8, -12.8, -1.4, 4.2, 0.9, 2.8, "primary", rotation=[0, 0, -18], pivot=[-0.5, -11.8, 0]),
            cube(-5.8, -13.1, -1.0, 1.4, 0.7, 2.0, "accent", rotation=[0, 0, -24], pivot=[-0.5, -11.8, 0]),
            cube(0.6, -12.8, -1.4, 4.2, 0.9, 2.8, "primary", rotation=[0, 0, 18], pivot=[0.5, -11.8, 0]),
            cube(4.4, -13.1, -1.0, 1.4, 0.7, 2.0, "accent", rotation=[0, 0, 24], pivot=[0.5, -11.8, 0]),
            cube(-0.5, -13.3, -0.5, 1.0, 1.0, 1.0, "emissive"),
        ], pivot=[0, -8, 0])]
    if cid == "hat_frog_hood":
        return [bone("root", [
            cube(-4.6, -8.9, -4.6, 9.2, 3.4, 9.2, "primary"),
            cube(-4.6, -6.0, 1.0, 9.2, 5.2, 3.6, "primary"),
            cube(-4.4, -11.4, -3.4, 2.8, 2.8, 2.8, "primary"),
            cube(1.6, -11.4, -3.4, 2.8, 2.8, 2.8, "primary"),
            cube(-3.8, -10.7, -3.7, 1.6, 1.6, 0.5, "emissive"),
            cube(2.2, -10.7, -3.7, 1.6, 1.6, 0.5, "emissive"),
            cube(-3.3, -10.2, -3.9, 0.8, 0.8, 0.3, "secondary"),
            cube(2.7, -10.2, -3.9, 0.8, 0.8, 0.3, "secondary"),
            cube(-4.9, -7.2, -4.7, 1.8, 1.0, 0.5, "accent"),
            cube(3.1, -7.2, -4.7, 1.8, 1.0, 0.5, "accent"),
        ])]
    if cid == "hat_wizard":
        return [bone("root", [
            cube(-6.8, -8.5, -6.8, 13.6, 0.9, 13.6, "primary"),
            cube(-4.5, -11.6, -4.5, 9.0, 3.2, 9.0, "primary"),
            cube(-4.7, -9.6, -4.7, 9.4, 1.1, 9.4, "accent"),
            cube(-1.2, -9.8, -5.0, 2.4, 1.5, 0.5, "emissive"),
            cube(-3.2, -14.8, -3.2, 6.4, 3.3, 6.4, "primary", rotation=[-6, 0, 0], pivot=[0, -11.6, 0]),
            cube(-1.9, -17.6, -1.6, 3.8, 3.0, 3.8, "primary", rotation=[-18, 0, 0], pivot=[0, -14.8, 0]),
            cube(-0.9, -19.8, 0.6, 1.8, 2.4, 1.8, "accent", rotation=[-32, 0, 0], pivot=[0, -17.4, 1.0]),
        ])]
    if cid == "hat_top_hat":
        return [bone("root", [
            cube(-6.0, -8.4, -6.0, 12.0, 0.8, 12.0, "secondary"),
            cube(-4.0, -15.4, -4.0, 8.0, 7.0, 8.0, "primary"),
            cube(-4.2, -9.8, -4.2, 8.4, 1.4, 8.4, "accent"),
            cube(-4.3, -15.8, -4.3, 8.6, 0.6, 8.6, "secondary"),
            cube(-1.0, -9.9, -4.5, 2.0, 1.6, 0.5, "emissive"),
        ])]
    if cid == "hat_pirate_tricorn":
        return [bone("root", [
            cube(-4.4, -9.8, -4.4, 8.8, 2.4, 8.8, "primary"),
            cube(-6.2, -9.2, -5.6, 12.4, 1.4, 1.8, "secondary", rotation=[14, 0, 0]),
            cube(-6.0, -10.8, -4.2, 1.8, 3.0, 9.2, "secondary", rotation=[0, 0, 22]),
            cube(4.2, -10.8, -4.2, 1.8, 3.0, 9.2, "secondary", rotation=[0, 0, -22]),
            cube(-5.8, -9.6, 3.8, 11.6, 2.0, 1.6, "secondary", rotation=[-12, 0, 0]),
            cube(-1.6, -10.6, -6.0, 3.2, 2.0, 0.8, "accent"),
            cube(-3.6, -12.6, 2.0, 1.4, 4.4, 4.2, "emissive", rotation=[-18, 20, -16]),
        ])]
    if cid == "hat_painter_beret":
        return [bone("root", [
            cube(-4.5, -8.8, -4.5, 9.0, 1.1, 9.0, "secondary"),
            cube(-5.4, -10.6, -5.2, 10.8, 2.0, 10.4, "primary", rotation=[0, 0, 8], pivot=[0, -9, 0]),
            cube(-3.8, -11.4, -3.6, 7.6, 1.0, 7.2, "accent", rotation=[0, 0, 8], pivot=[0, -9, 0]),
            cube(-0.7, -12.4, -0.7, 1.4, 1.2, 1.4, "secondary", rotation=[0, 0, 8]),
            cube(-2.8, -10.0, -5.5, 1.8, 1.2, 0.5, "emissive", rotation=[0, 0, 8]),
            cube(-4.8, -9.0, -4.8, 9.6, 0.5, 9.6, "accent"),
        ])]
    if cid == "hat_mushroom_cap":
        return [bone("root", [
            cube(-4.6, -8.8, -4.6, 9.2, 1.4, 9.2, "secondary"),
            cube(-6.6, -10.8, -6.6, 13.2, 2.2, 13.2, "primary"),
            cube(-5.2, -12.8, -5.2, 10.4, 2.2, 10.4, "primary"),
            cube(-2.8, -13.9, -2.8, 5.6, 1.3, 5.6, "primary"),
            cube(-4.2, -12.6, -5.6, 2.0, 1.6, 0.6, "accent"),
            cube(2.2, -11.4, -6.8, 2.2, 1.8, 0.6, "accent"),
            cube(-5.6, -11.2, 4.2, 2.0, 1.6, 2.6, "accent"),
            cube(3.2, -13.1, 2.6, 1.8, 0.6, 1.8, "emissive"),
        ])]
    if cid == "hat_knit_beanie":
        return [bone("root", [
            cube(-4.6, -8.4, -4.6, 9.2, 2.2, 9.2, "accent"),
            cube(-4.3, -10.6, -4.3, 8.6, 2.4, 8.6, "primary"),
            cube(-3.5, -11.8, -3.5, 7.0, 1.4, 7.0, "primary"),
            cube(-1.6, -14.0, -1.6, 3.2, 2.4, 3.2, "accent"),
            cube(-1.4, -8.1, -4.9, 2.8, 1.5, 0.4, "secondary"),
        ])]
    if cid == "hat_explorer_pith":
        return [bone("root", [
            cube(-6.2, -8.4, -6.6, 12.4, 0.9, 13.2, "primary"),
            cube(-4.5, -11.2, -4.5, 9.0, 3.0, 9.0, "primary"),
            cube(-4.6, -9.2, -4.6, 9.2, 1.0, 9.2, "secondary"),
            cube(-3.0, -12.2, -3.0, 6.0, 1.1, 6.0, "primary"),
            cube(-1.0, -12.8, -1.0, 2.0, 0.8, 2.0, "accent"),
            cube(-4.8, -9.0, -1.6, 0.6, 1.0, 3.2, "accent"),
        ])]
    if cid == "hat_straw_sunhat":
        return [bone("root", [
            cube(-7.8, -8.2, -7.8, 15.6, 0.7, 15.6, "primary"),
            cube(-8.4, -8.0, -4.2, 16.8, 0.5, 8.4, "primary"),
            cube(-4.2, -11.0, -4.2, 8.4, 2.9, 8.4, "primary"),
            cube(-4.4, -9.3, -4.4, 8.8, 1.2, 8.8, "accent"),
            cube(4.2, -9.4, 1.4, 1.8, 1.4, 4.6, "accent", rotation=[-12, 18, 0]),
            cube(3.6, -8.9, 4.6, 1.6, 2.2, 0.6, "emissive"),
        ])]
    # hat_festive_cone
    return [bone("root", [
        cube(-4.0, -8.8, -4.0, 8.0, 1.4, 8.0, "primary"),
        cube(-3.2, -10.8, -3.2, 6.4, 2.1, 6.4, "accent"),
        cube(-2.4, -12.8, -2.4, 4.8, 2.1, 4.8, "primary"),
        cube(-1.6, -14.8, -1.6, 3.2, 2.1, 3.2, "accent"),
        cube(-0.9, -16.6, -0.9, 1.8, 1.9, 1.8, "primary"),
        cube(-1.4, -18.4, -1.4, 2.8, 2.0, 2.8, "emissive"),
        cube(-4.5, -8.2, -4.5, 9.0, 0.6, 9.0, "secondary"),
    ])]


def _spec_wings(cid: str) -> List[Dict[str, Any]]:
    if cid == "wings_celestial":
        left = [
            cube(-14.5, -1.2, 0.0, 14.5, 2.6, 1.1, "primary"),
            cube(-18.0, 1.2, 0.2, 15.8, 2.4, 0.9, "accent"),
            cube(-15.5, 3.4, 0.3, 13.0, 2.6, 0.8, "primary"),
            cube(-12.2, 5.8, 0.3, 10.2, 2.5, 0.8, "accent"),
            cube(-9.0, 8.0, 0.3, 7.6, 2.4, 0.7, "emissive"),
            cube(-6.0, -2.8, -0.2, 6.2, 1.8, 1.4, "accent"),
            cube(-19.5, -0.6, 0.1, 5.2, 1.5, 0.7, "emissive", rotation=[0, 0, -10]),
        ]
    elif cid == "wings_cyber":
        left = [
            cube(-5.0, -1.5, -0.4, 5.2, 6.5, 2.2, "secondary"),
            cube(-15.2, -0.4, 0.0, 10.4, 2.4, 1.4, "primary", rotation=[0, 0, -8]),
            cube(-17.8, 2.2, 0.2, 12.6, 1.5, 1.1, "emissive", rotation=[0, 0, -14]),
            cube(-14.0, 4.4, 0.2, 9.5, 1.3, 1.0, "accent", rotation=[0, 0, -18]),
            cube(-10.5, 6.4, 0.2, 6.8, 1.1, 0.9, "emissive", rotation=[0, 0, -22]),
            cube(-8.2, -3.2, 0.4, 3.0, 2.2, 1.2, "emissive"),
        ]
    elif cid == "wings_dragon":
        left = [
            cube(-18.5, -2.6, 0.0, 18.5, 2.0, 1.4, "secondary", rotation=[0, 0, -8]),
            cube(-19.8, -4.4, 0.1, 2.4, 2.4, 1.2, "emissive"),
            cube(-16.8, -0.8, 0.4, 15.2, 6.8, 0.6, "primary"),
            cube(-13.8, 5.8, 0.4, 11.4, 4.2, 0.5, "accent"),
            cube(-16.2, -0.6, 0.0, 1.2, 9.5, 1.2, "secondary", rotation=[0, 0, 12]),
            cube(-9.6, -0.6, 0.0, 1.1, 10.6, 1.1, "secondary", rotation=[0, 0, 4]),
            cube(-4.2, -0.6, 0.0, 1.1, 8.8, 1.1, "secondary"),
        ]
    elif cid == "wings_fairy":
        left = [
            cube(-13.4, -2.6, 0.2, 13.4, 5.8, 0.4, "primary", rotation=[0, 0, -6]),
            cube(-11.2, 3.0, 0.2, 9.8, 5.4, 0.4, "accent", rotation=[0, 0, 8]),
            cube(-9.6, -0.8, 0.0, 4.4, 2.6, 0.6, "emissive"),
            cube(-7.0, 4.2, 0.0, 3.2, 2.6, 0.6, "emissive"),
            cube(-14.6, -2.4, 0.0, 1.2, 4.6, 0.5, "secondary"),
        ]
    elif cid == "wings_phoenix_plume":
        left = [
            cube(-15.8, -3.2, 0.1, 15.8, 2.4, 1.0, "emissive", rotation=[0, 0, -14]),
            cube(-19.2, -1.0, 0.2, 17.5, 2.4, 0.9, "primary", rotation=[0, 0, -6]),
            cube(-16.8, 1.6, 0.3, 14.4, 2.6, 0.8, "accent", rotation=[0, 0, 4]),
            cube(-13.6, 4.2, 0.3, 11.2, 2.6, 0.8, "emissive", rotation=[0, 0, 12]),
            cube(-10.2, 6.8, 0.3, 8.0, 3.2, 0.7, "primary", rotation=[0, 0, 20]),
            cube(-21.2, -2.0, 0.2, 4.2, 1.4, 0.6, "emissive", rotation=[0, 0, -18]),
            cube(-4.4, -4.0, -0.2, 4.6, 2.0, 1.4, "accent"),
        ]
    elif cid == "wings_crystal_seraph":
        left = [
            cube(-4.0, -2.0, -0.2, 4.0, 4.0, 1.8, "secondary"),
            cube(-13.0, -3.8, 0.2, 9.2, 1.6, 0.8, "emissive", rotation=[0, 0, -22]),
            cube(-17.0, -1.2, 0.3, 12.2, 1.8, 0.9, "accent", rotation=[0, 0, -10]),
            cube(-19.0, 1.8, 0.4, 12.8, 1.8, 0.9, "primary", rotation=[0, 0, 2]),
            cube(-15.8, 4.8, 0.4, 10.2, 1.6, 0.8, "emissive", rotation=[0, 0, 14]),
            cube(-12.0, 7.6, 0.4, 7.4, 1.4, 0.7, "accent", rotation=[0, 0, 24]),
        ]
    elif cid == "wings_steampunk_brass":
        left = [
            cube(-4.8, -1.6, -0.3, 5.0, 5.2, 2.0, "secondary"),
            cube(-14.6, -2.2, 0.2, 10.2, 1.8, 1.1, "primary", rotation=[0, 0, -12]),
            cube(-16.2, -0.2, 0.3, 11.4, 1.6, 0.9, "accent", rotation=[0, 0, -4]),
            cube(-15.0, 1.8, 0.3, 10.4, 1.6, 0.8, "secondary", rotation=[0, 0, 6]),
            cube(-12.8, 3.8, 0.3, 8.6, 1.6, 0.7, "primary", rotation=[0, 0, 14]),
            cube(-8.0, 0.2, -0.4, 3.8, 3.8, 0.8, "emissive"),
            cube(-12.4, -3.6, 0.0, 2.6, 2.6, 0.9, "accent"),
        ]
    elif cid == "wings_void_moth":
        left = [
            cube(-16.2, -3.8, 0.2, 16.2, 7.6, 0.5, "primary", rotation=[0, 0, -8]),
            cube(-12.4, 3.6, 0.2, 10.6, 7.2, 0.5, "secondary", rotation=[0, 0, 8]),
            cube(-11.4, -1.6, -0.1, 4.4, 4.0, 0.7, "emissive"),
            cube(-10.2, -0.4, -0.2, 2.0, 1.8, 0.4, "accent"),
            cube(-7.8, 6.4, 0.0, 3.0, 2.4, 0.6, "emissive"),
            cube(-17.4, -4.6, 0.1, 2.4, 3.8, 0.5, "accent"),
        ]
    elif cid == "wings_ice_glass":
        left = [
            cube(-16.8, -1.8, 0.2, 16.8, 3.2, 0.5, "primary", rotation=[0, 0, -10]),
            cube(-18.6, 1.4, 0.3, 14.0, 2.2, 0.4, "accent", rotation=[0, 0, -4]),
            cube(-14.6, 4.0, 0.3, 11.4, 2.4, 0.4, "emissive", rotation=[0, 0, 8]),
            cube(-10.6, 6.8, 0.3, 7.4, 3.8, 0.4, "primary", rotation=[0, 0, 18]),
            cube(-15.0, -3.8, 0.1, 3.2, 2.4, 0.5, "emissive"),
        ]
    elif cid == "wings_mech_blade":
        left = [
            cube(-3.8, -1.2, -0.3, 4.0, 4.4, 2.2, "secondary"),
            cube(-18.4, -3.0, 0.2, 14.8, 1.4, 0.7, "accent", rotation=[0, 0, -16]),
            cube(-20.2, -0.2, 0.2, 16.2, 1.6, 0.7, "primary", rotation=[0, 0, -6]),
            cube(-17.2, 2.6, 0.2, 13.0, 1.5, 0.7, "emissive", rotation=[0, 0, 4]),
            cube(-13.8, 5.4, 0.2, 9.8, 1.4, 0.7, "accent", rotation=[0, 0, 16]),
            cube(-9.6, -2.6, -0.1, 3.8, 9.2, 1.1, "secondary"),
        ]
    elif cid == "wings_sakura_petal":
        left = [
            cube(-13.8, -2.4, 0.2, 13.8, 3.6, 0.5, "primary", rotation=[0, 0, -12]),
            cube(-16.2, 0.8, 0.3, 13.2, 3.2, 0.5, "accent", rotation=[0, 0, 2]),
            cube(-12.8, 3.8, 0.3, 10.6, 3.0, 0.5, "primary", rotation=[0, 0, 14]),
            cube(-8.8, 6.6, 0.3, 6.8, 3.2, 0.5, "emissive", rotation=[0, 0, 24]),
            cube(-5.8, -3.4, 0.1, 5.8, 2.2, 0.7, "secondary"),
        ]
    else:  # wings_shadow_bat
        left = [
            cube(-16.6, -2.2, 0.0, 16.6, 1.4, 1.2, "secondary", rotation=[0, 0, -12]),
            cube(-18.2, -1.0, 0.2, 16.4, 5.6, 0.5, "primary"),
            cube(-14.2, 4.4, 0.2, 10.6, 3.0, 0.5, "primary"),
            cube(-10.4, 4.4, 0.2, 3.4, 5.4, 0.5, "accent"),
            cube(-6.0, 4.4, 0.2, 2.6, 3.6, 0.5, "accent"),
            cube(-17.8, -3.6, 0.0, 2.0, 1.8, 1.0, "emissive"),
        ]
    return _wings_pair(left, _mirror_x(left))


def _spec_back(cid: str) -> List[Dict[str, Any]]:
    if cid == "back_backpack":
        return [bone("root", [
            cube(-3.6, 1.4, 2.0, 7.2, 8.6, 3.6, "primary"),
            cube(-3.8, 1.0, 1.8, 7.6, 2.2, 4.0, "secondary"),
            cube(-2.7, 5.0, 5.2, 5.4, 3.6, 1.3, "accent"),
            cube(-1.0, 6.0, 6.3, 2.0, 1.3, 0.5, "emissive"),
            cube(-4.8, 3.8, 2.5, 1.3, 4.4, 2.6, "secondary"),
            cube(3.5, 3.8, 2.5, 1.3, 4.4, 2.6, "secondary"),
            cube(-3.4, 0.0, 2.4, 6.8, 1.4, 2.8, "accent"),
            cube(-3.2, 1.6, -2.1, 1.0, 7.4, 0.4, "secondary"),
            cube(2.2, 1.6, -2.1, 1.0, 7.4, 0.4, "secondary"),
        ])]
    if cid == "back_katana":
        c = []
        for s in (-1, 1):
            c += [
                cube(-0.8, -3.0, 2.4, 1.6, 17.5, 0.9, "secondary", rotation=[0, 0, s * 40], pivot=[0, 5.5, 2.8]),
                cube(-1.6, -3.8, 2.2, 3.2, 0.9, 1.3, "accent", rotation=[0, 0, s * 40], pivot=[0, 5.5, 2.8]),
                cube(-0.6, -7.8, 2.5, 1.2, 4.1, 0.7, "primary", rotation=[0, 0, s * 40], pivot=[0, 5.5, 2.8]),
                cube(-0.8, -8.4, 2.4, 1.6, 0.8, 0.9, "emissive", rotation=[0, 0, s * 40], pivot=[0, 5.5, 2.8]),
            ]
        c.append(cube(-1.8, 4.0, 2.1, 3.6, 2.8, 0.8, "accent"))
        return [bone("root", c)]
    if cid == "back_jetpack":
        return [bone("root", [
            cube(-4.0, 1.8, 2.0, 3.4, 8.2, 3.4, "primary"),
            cube(0.6, 1.8, 2.0, 3.4, 8.2, 3.4, "primary"),
            cube(-1.0, 3.0, 2.4, 2.0, 5.6, 2.2, "secondary"),
            cube(-3.5, 0.6, 2.5, 2.4, 1.4, 2.4, "accent"),
            cube(1.1, 0.6, 2.5, 2.4, 1.4, 2.4, "accent"),
            cube(-3.4, 9.8, 2.4, 2.2, 1.8, 2.4, "emissive"),
            cube(1.2, 9.8, 2.4, 2.2, 1.8, 2.4, "emissive"),
            cube(-5.4, 2.8, 3.0, 1.6, 5.2, 1.2, "accent"),
            cube(3.8, 2.8, 3.0, 1.6, 5.2, 1.2, "accent"),
        ])]
    if cid == "back_kite_shield":
        return [bone("root", [
            cube(-5.0, 0.8, 2.2, 10.0, 7.6, 1.2, "primary"),
            cube(-4.0, 8.2, 2.2, 8.0, 3.2, 1.2, "primary"),
            cube(-2.4, 11.2, 2.2, 4.8, 2.2, 1.2, "primary"),
            cube(-5.4, 0.4, 2.0, 10.8, 1.0, 1.6, "secondary"),
            cube(-1.2, 2.0, 3.2, 2.4, 9.0, 0.6, "accent"),
            cube(-4.4, 3.8, 3.2, 8.8, 1.8, 0.6, "accent"),
            cube(-1.5, 3.5, 3.5, 3.0, 2.4, 0.6, "emissive"),
        ])]
    if cid == "back_warhammer":
        return [bone("root", [
            cube(-0.8, -5.0, 2.4, 1.6, 20.5, 1.4, "secondary", rotation=[0, 0, -34], pivot=[0, 5.5, 3.1]),
            cube(-4.2, -7.8, 1.5, 8.4, 4.2, 3.4, "primary", rotation=[0, 0, -34], pivot=[0, 5.5, 3.1]),
            cube(-4.8, -7.4, 1.9, 1.2, 3.4, 2.6, "accent", rotation=[0, 0, -34], pivot=[0, 5.5, 3.1]),
            cube(3.6, -7.4, 1.9, 1.2, 3.4, 2.6, "accent", rotation=[0, 0, -34], pivot=[0, 5.5, 3.1]),
            cube(-1.4, -6.9, 4.7, 2.8, 2.4, 0.5, "emissive", rotation=[0, 0, -34], pivot=[0, 5.5, 3.1]),
        ])]
    if cid == "back_arcane_staff":
        return [bone("root", [
            cube(-0.7, -6.5, 2.6, 1.4, 22.0, 1.4, "secondary", rotation=[0, 0, 28], pivot=[0, 5.5, 3.2]),
            cube(-2.4, -9.8, 2.2, 4.8, 4.2, 2.2, "accent", rotation=[0, 0, 28], pivot=[0, 5.5, 3.2]),
            cube(-1.3, -8.8, 2.4, 2.6, 2.6, 1.8, "emissive", rotation=[0, 0, 28], pivot=[0, 5.5, 3.2]),
            cube(-3.4, -10.8, 2.6, 1.2, 3.0, 1.4, "primary", rotation=[0, 0, 28], pivot=[0, 5.5, 3.2]),
            cube(2.2, -10.8, 2.6, 1.2, 3.0, 1.4, "primary", rotation=[0, 0, 28], pivot=[0, 5.5, 3.2]),
        ])]
    if cid == "back_quiver_bow":
        return [bone("root", [
            cube(-2.2, 1.6, 2.2, 4.2, 9.6, 3.0, "primary", rotation=[0, 0, -24], pivot=[0, 6.0, 3.4]),
            cube(-2.5, 1.2, 2.0, 4.8, 1.2, 3.4, "secondary", rotation=[0, 0, -24], pivot=[0, 6.0, 3.4]),
            cube(-1.6, -1.6, 2.9, 0.6, 3.6, 0.6, "accent", rotation=[0, 0, -24], pivot=[0, 6.0, 3.4]),
            cube(0.0, -2.0, 3.5, 0.6, 4.0, 0.6, "emissive", rotation=[0, 0, -24], pivot=[0, 6.0, 3.4]),
            cube(1.2, -1.2, 2.8, 0.6, 3.4, 0.6, "accent", rotation=[0, 0, -24], pivot=[0, 6.0, 3.4]),
            cube(2.6, 0.0, 3.0, 1.2, 12.6, 1.2, "secondary", rotation=[0, 0, 32], pivot=[0, 6.0, 3.4]),
        ])]
    if cid == "back_clockwork_pack":
        return [bone("root", [
            cube(-4.0, 1.8, 2.0, 8.0, 8.0, 3.2, "secondary"),
            cube(-3.2, 2.6, 5.0, 6.4, 6.4, 0.9, "primary"),
            cube(-5.8, 0.2, 3.0, 3.6, 3.6, 0.9, "accent"),
            cube(2.4, 7.6, 3.2, 3.4, 3.4, 0.9, "accent"),
            cube(-1.2, 4.6, 5.7, 2.4, 2.4, 0.8, "emissive"),
            cube(-0.8, -1.4, 2.8, 1.6, 3.6, 1.6, "primary"),
            cube(-2.0, -2.2, 3.0, 4.0, 1.2, 1.2, "accent"),
        ])]
    if cid == "back_lantern_rack":
        return [bone("root", [
            cube(-3.8, 1.8, 2.0, 7.6, 1.2, 1.6, "secondary"),
            cube(-3.8, 1.8, 2.0, 1.2, 8.2, 1.6, "secondary"),
            cube(2.6, 1.8, 2.0, 1.2, 8.2, 1.6, "secondary"),
            cube(-3.2, -2.4, 2.4, 1.0, 4.6, 1.0, "secondary"),
            cube(-5.2, -3.2, 1.4, 4.6, 1.0, 3.2, "secondary"),
            cube(-4.4, -2.2, 1.8, 3.2, 4.0, 2.4, "emissive"),
            cube(-4.6, 1.6, 1.6, 3.6, 0.8, 2.8, "accent"),
            cube(1.6, 3.6, 3.4, 3.4, 4.2, 2.8, "primary"),
        ])]
    if cid == "back_frost_greatsword":
        return [bone("root", [
            cube(-1.6, -2.4, 2.5, 3.2, 19.6, 1.0, "primary", rotation=[0, 0, -40], pivot=[0, 6.0, 3.0]),
            cube(-0.6, -1.4, 3.1, 1.2, 16.4, 0.5, "emissive", rotation=[0, 0, -40], pivot=[0, 6.0, 3.0]),
            cube(-4.4, -3.6, 2.1, 8.8, 1.6, 1.8, "accent", rotation=[0, 0, -40], pivot=[0, 6.0, 3.0]),
            cube(-0.9, -8.8, 2.3, 1.8, 5.4, 1.4, "secondary", rotation=[0, 0, -40], pivot=[0, 6.0, 3.0]),
            cube(-1.4, -10.2, 2.1, 2.8, 1.6, 1.8, "emissive", rotation=[0, 0, -40], pivot=[0, 6.0, 3.0]),
        ])]
    if cid == "back_turtle_shell":
        return [bone("root", [
            cube(-5.4, 1.2, 1.8, 10.8, 10.2, 3.2, "primary"),
            cube(-4.4, 2.2, 4.6, 8.8, 8.2, 1.8, "primary"),
            cube(-3.0, 3.4, 6.0, 6.0, 5.8, 1.2, "accent"),
            cube(-5.8, 0.6, 1.6, 11.6, 1.0, 3.8, "secondary"),
            cube(-5.8, 11.0, 1.6, 11.6, 1.0, 3.8, "secondary"),
            cube(-1.2, 5.0, 6.9, 2.4, 2.4, 0.6, "emissive"),
        ])]
    # back_crystal_reactor
    return [bone("root", [
        cube(-3.8, 1.6, 2.0, 7.6, 8.4, 2.4, "secondary"),
        cube(-2.2, 3.0, 4.2, 4.4, 5.6, 2.2, "emissive"),
        cube(-3.2, 2.2, 4.0, 1.2, 7.2, 1.8, "accent"),
        cube(2.0, 2.2, 4.0, 1.2, 7.2, 1.8, "accent"),
        cube(-5.4, 4.2, 2.6, 2.0, 3.2, 1.8, "primary"),
        cube(3.4, 4.2, 2.6, 2.0, 3.2, 1.8, "primary"),
        cube(-1.6, 0.0, 3.0, 3.2, 2.0, 1.6, "emissive"),
    ])]


def _spec_pet(cid: str) -> List[Dict[str, Any]]:
    # Centered around local pet anchor (ox, oy, oz); PetMotionController orbits & walks it around the player!
    ox, oy, oz = 10.5, -5.5, -0.5
    if cid == "pet_star_drone":
        return [
            bone("root", [
                cube(ox - 2.4, oy - 2.4, oz - 2.4, 4.8, 4.8, 4.8, "primary"),
                cube(ox - 2.6, oy - 0.6, oz - 2.6, 5.2, 1.2, 5.2, "secondary"),
                cube(ox - 1.5, oy - 1.3, oz - 2.8, 3.0, 2.2, 0.5, "emissive"),
                cube(ox - 0.9, oy - 0.7, oz - 3.0, 0.7, 0.7, 0.3, "accent"),
                cube(ox - 0.5, oy - 4.4, oz - 0.5, 1.0, 2.1, 1.0, "secondary"),
                cube(ox - 1.0, oy - 5.3, oz - 1.0, 2.0, 1.1, 2.0, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 5.6, oy - 0.7, oz - 0.9, 3.2, 1.4, 1.8, "accent"),
                cube(ox - 7.0, oy - 0.4, oz - 0.5, 1.6, 0.8, 1.0, "emissive"),
            ], pivot=[ox - 2.4, oy, oz]),
            bone("wing_right", [
                cube(ox + 2.4, oy - 0.7, oz - 0.9, 3.2, 1.4, 1.8, "accent"),
                cube(ox + 5.4, oy - 0.4, oz - 0.5, 1.6, 0.8, 1.0, "emissive"),
            ], pivot=[ox + 2.4, oy, oz]),
            bone("tail", [
                cube(ox - 1.5, oy + 2.2, oz - 1.5, 3.0, 1.0, 3.0, "secondary"),
                cube(ox - 1.0, oy + 3.0, oz - 1.0, 2.0, 0.9, 2.0, "emissive"),
            ], pivot=[ox, oy + 2.2, oz]),
        ]
    if cid == "pet_mini_chick":
        return [
            bone("root", [
                cube(ox - 2.3, oy - 2.0, oz - 2.3, 4.6, 4.4, 4.6, "primary"),
                cube(ox - 2.0, oy - 2.4, oz - 2.0, 4.0, 0.6, 4.0, "primary"),
                cube(ox - 1.0, oy + 0.0, oz - 3.6, 2.0, 1.2, 1.4, "accent"),
                cube(ox - 1.6, oy - 1.0, oz - 2.6, 0.9, 0.9, 0.4, "secondary"),
                cube(ox + 0.7, oy - 1.0, oz - 2.6, 0.9, 0.9, 0.4, "secondary"),
                cube(ox - 1.5, oy - 1.0, oz - 2.8, 0.35, 0.35, 0.2, "emissive"),
                cube(ox + 0.8, oy - 1.0, oz - 2.8, 0.35, 0.35, 0.2, "emissive"),
                cube(ox - 0.5, oy - 3.4, oz - 0.7, 1.0, 1.4, 1.8, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 3.4, oy - 0.5, oz - 1.2, 1.1, 2.4, 2.6, "primary"),
                cube(ox - 4.0, oy + 0.2, oz - 0.8, 0.7, 1.6, 1.8, "accent"),
            ], pivot=[ox - 2.3, oy - 0.4, oz]),
            bone("wing_right", [
                cube(ox + 2.3, oy - 0.5, oz - 1.2, 1.1, 2.4, 2.6, "primary"),
                cube(ox + 3.3, oy + 0.2, oz - 0.8, 0.7, 1.6, 1.8, "accent"),
            ], pivot=[ox + 2.3, oy - 0.4, oz]),
            bone("leg_left", [cube(ox - 1.6, oy + 2.2, oz - 0.7, 1.0, 1.3, 1.6, "accent")], pivot=[ox - 1.1, oy + 2.2, oz]),
            bone("leg_right", [cube(ox + 0.6, oy + 2.2, oz - 0.7, 1.0, 1.3, 1.6, "accent")], pivot=[ox + 1.1, oy + 2.2, oz]),
        ]
    if cid == "pet_void_slime":
        return [
            bone("root", [
                cube(ox - 3.0, oy - 2.2, oz - 3.0, 6.0, 5.0, 6.0, "primary"),
                cube(ox - 1.8, oy - 1.1, oz - 1.8, 3.6, 3.2, 3.6, "emissive"),
                cube(ox - 2.1, oy - 0.9, oz - 3.3, 1.2, 1.2, 0.4, "accent"),
                cube(ox + 0.9, oy - 0.9, oz - 3.3, 1.2, 1.2, 0.4, "accent"),
                cube(ox - 1.9, oy - 0.8, oz - 3.5, 0.45, 0.45, 0.2, "emissive"),
                cube(ox + 1.1, oy - 0.8, oz - 3.5, 0.45, 0.45, 0.2, "emissive"),
                cube(ox - 1.0, oy + 0.8, oz - 3.2, 2.0, 0.8, 0.4, "secondary"),
                cube(ox + 1.7, oy - 3.2, oz - 0.6, 1.4, 1.3, 1.4, "emissive"),
                cube(ox - 2.6, oy - 2.9, oz + 0.8, 1.0, 1.0, 1.0, "accent"),
            ], pivot=[ox, oy, oz]),
        ]
    if cid == "pet_fox_kit":
        return [
            bone("root", [
                cube(ox - 2.0, oy - 2.6, oz - 2.4, 4.0, 3.4, 3.6, "primary"),
                cube(ox - 1.1, oy - 0.9, oz - 3.9, 2.2, 1.5, 1.7, "accent"),
                cube(ox - 0.5, oy - 0.8, oz - 4.1, 1.0, 0.7, 0.4, "secondary"),
                cube(ox - 2.2, oy - 4.5, oz - 1.0, 1.5, 2.1, 1.0, "primary"),
                cube(ox + 0.7, oy - 4.5, oz - 1.0, 1.5, 2.1, 1.0, "primary"),
                cube(ox - 1.9, oy - 4.1, oz - 1.2, 0.9, 1.3, 0.3, "accent"),
                cube(ox + 1.0, oy - 4.1, oz - 1.2, 0.9, 1.3, 0.3, "accent"),
                cube(ox - 1.6, oy - 1.6, oz - 2.6, 0.8, 0.8, 0.3, "secondary"),
                cube(ox + 0.8, oy - 1.6, oz - 2.6, 0.8, 0.8, 0.3, "secondary"),
                cube(ox - 1.8, oy + 0.8, oz - 1.0, 3.6, 2.6, 4.6, "primary"),
                cube(ox - 1.9, oy + 0.7, oz - 1.1, 3.8, 0.9, 1.0, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 1.7, oy + 3.2, oz - 0.6, 1.0, 1.8, 1.0, "secondary")], pivot=[ox - 1.2, oy + 3.2, oz - 0.1]),
            bone("leg_fr", [cube(ox + 0.7, oy + 3.2, oz - 0.6, 1.0, 1.8, 1.0, "secondary")], pivot=[ox + 1.2, oy + 3.2, oz - 0.1]),
            bone("leg_bl", [cube(ox - 1.7, oy + 3.2, oz + 2.2, 1.0, 1.8, 1.0, "secondary")], pivot=[ox - 1.2, oy + 3.2, oz + 2.7]),
            bone("leg_br", [cube(ox + 0.7, oy + 3.2, oz + 2.2, 1.0, 1.8, 1.0, "secondary")], pivot=[ox + 1.2, oy + 3.2, oz + 2.7]),
            bone("tail", [
                cube(ox - 1.2, oy + 0.6, oz + 3.4, 2.4, 2.4, 4.2, "primary"),
                cube(ox - 1.0, oy + 0.8, oz + 6.8, 2.0, 2.0, 1.8, "accent"),
            ], pivot=[ox, oy + 1.6, oz + 3.4]),
        ]
    if cid == "pet_baby_dragon":
        return [
            bone("root", [
                cube(ox - 2.0, oy - 2.8, oz - 2.6, 4.0, 3.4, 4.0, "primary"),
                cube(ox - 1.3, oy - 1.5, oz - 4.2, 2.6, 1.9, 1.8, "primary"),
                cube(ox - 0.8, oy - 1.2, oz - 4.4, 0.5, 0.5, 0.3, "secondary"),
                cube(ox + 0.3, oy - 1.2, oz - 4.4, 0.5, 0.5, 0.3, "secondary"),
                cube(ox - 1.8, oy - 4.7, oz - 0.8, 1.0, 2.3, 1.0, "accent"),
                cube(ox + 0.8, oy - 4.7, oz - 0.8, 1.0, 2.3, 1.0, "accent"),
                cube(ox - 1.6, oy - 1.8, oz - 2.8, 0.9, 0.9, 0.3, "emissive"),
                cube(ox + 0.7, oy - 1.8, oz - 2.8, 0.9, 0.9, 0.3, "emissive"),
                cube(ox - 1.8, oy + 0.6, oz - 1.4, 3.6, 3.2, 4.4, "secondary"),
                cube(ox - 0.5, oy - 0.2, oz - 0.6, 1.0, 1.0, 3.4, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 5.4, oy - 1.0, oz - 0.2, 3.6, 0.9, 0.9, "secondary", rotation=[0, 0, -16], pivot=[ox - 1.8, oy - 0.4, oz]),
                cube(ox - 5.2, oy - 0.2, oz + 0.2, 3.4, 2.6, 0.45, "accent", rotation=[0, 0, -16], pivot=[ox - 1.8, oy - 0.4, oz]),
                cube(ox - 6.2, oy - 1.2, oz + 0.1, 1.4, 2.8, 0.45, "emissive", rotation=[0, 0, -24], pivot=[ox - 1.8, oy - 0.4, oz]),
            ], pivot=[ox - 1.8, oy - 0.2, oz + 0.2]),
            bone("wing_right", [
                cube(ox + 1.8, oy - 1.0, oz - 0.2, 3.6, 0.9, 0.9, "secondary", rotation=[0, 0, 16], pivot=[ox + 1.8, oy - 0.4, oz]),
                cube(ox + 1.8, oy - 0.2, oz + 0.2, 3.4, 2.6, 0.45, "accent", rotation=[0, 0, 16], pivot=[ox + 1.8, oy - 0.4, oz]),
                cube(ox + 4.8, oy - 1.2, oz + 0.1, 1.4, 2.8, 0.45, "emissive", rotation=[0, 0, 24], pivot=[ox + 1.8, oy - 0.4, oz]),
            ], pivot=[ox + 1.8, oy - 0.2, oz + 0.2]),
            bone("leg_fl", [cube(ox - 1.6, oy + 3.6, oz - 1.0, 1.0, 1.6, 1.0, "primary")], pivot=[ox - 1.1, oy + 3.6, oz - 0.5]),
            bone("leg_fr", [cube(ox + 0.6, oy + 3.6, oz - 1.0, 1.0, 1.6, 1.0, "primary")], pivot=[ox + 1.1, oy + 3.6, oz - 0.5]),
            bone("leg_bl", [cube(ox - 1.6, oy + 3.6, oz + 1.8, 1.0, 1.6, 1.0, "primary")], pivot=[ox - 1.1, oy + 3.6, oz + 2.3]),
            bone("leg_br", [cube(ox + 0.6, oy + 3.6, oz + 1.8, 1.0, 1.6, 1.0, "primary")], pivot=[ox + 1.1, oy + 3.6, oz + 2.3]),
            bone("tail", [
                cube(ox - 0.8, oy + 1.6, oz + 2.8, 1.6, 1.6, 3.8, "primary"),
                cube(ox - 1.1, oy + 1.3, oz + 6.4, 2.2, 2.2, 1.6, "emissive"),
            ], pivot=[ox, oy + 2.0, oz + 2.8]),
        ]
    if cid == "pet_snowy_owl":
        return [
            bone("root", [
                cube(ox - 2.2, oy - 3.2, oz - 2.0, 4.4, 3.6, 4.0, "primary"),
                cube(ox - 2.6, oy + 0.2, oz - 2.2, 5.2, 4.2, 4.4, "accent"),
                cube(ox - 0.6, oy - 1.4, oz - 3.0, 1.2, 1.1, 1.1, "secondary"),
                cube(ox - 1.8, oy - 2.3, oz - 2.2, 1.2, 1.2, 0.4, "emissive"),
                cube(ox + 0.6, oy - 2.3, oz - 2.2, 1.2, 1.2, 0.4, "emissive"),
                cube(ox - 2.6, oy - 4.2, oz - 1.4, 1.3, 1.2, 1.5, "secondary"),
                cube(ox + 1.3, oy - 4.2, oz - 1.4, 1.3, 1.2, 1.5, "secondary"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 3.8, oy + 0.2, oz - 1.1, 1.3, 3.6, 3.2, "secondary"),
                cube(ox - 4.3, oy + 1.0, oz - 0.7, 0.6, 2.4, 2.2, "primary"),
            ], pivot=[ox - 2.6, oy + 0.6, oz]),
            bone("wing_right", [
                cube(ox + 2.5, oy + 0.2, oz - 1.1, 1.3, 3.6, 3.2, "secondary"),
                cube(ox + 3.7, oy + 1.0, oz - 0.7, 0.6, 2.4, 2.2, "primary"),
            ], pivot=[ox + 2.6, oy + 0.6, oz]),
            bone("leg_left", [cube(ox - 1.6, oy + 4.2, oz - 0.6, 1.0, 1.2, 1.4, "secondary")], pivot=[ox - 1.1, oy + 4.2, oz]),
            bone("leg_right", [cube(ox + 0.6, oy + 4.2, oz - 0.6, 1.0, 1.2, 1.4, "secondary")], pivot=[ox + 1.1, oy + 4.2, oz]),
        ]
    if cid == "pet_mini_axolotl":
        return [
            bone("root", [
                cube(ox - 2.4, oy - 1.8, oz - 2.0, 4.8, 3.4, 3.8, "primary"),
                cube(ox - 4.2, oy - 1.7, oz - 0.6, 2.0, 0.85, 0.6, "accent"),
                cube(ox - 4.4, oy - 0.4, oz - 0.6, 2.0, 0.85, 0.6, "emissive"),
                cube(ox + 2.2, oy - 1.7, oz - 0.6, 2.0, 0.85, 0.6, "accent"),
                cube(ox + 2.4, oy - 0.4, oz - 0.6, 2.0, 0.85, 0.6, "emissive"),
                cube(ox - 1.6, oy - 0.8, oz - 2.2, 0.8, 0.8, 0.3, "secondary"),
                cube(ox + 0.8, oy - 0.8, oz - 2.2, 0.8, 0.8, 0.3, "secondary"),
                cube(ox - 1.6, oy + 1.4, oz - 1.2, 3.2, 2.0, 4.2, "primary"),
                cube(ox - 0.8, oy + 0.6, oz - 0.6, 1.6, 0.9, 3.2, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 2.4, oy + 2.8, oz - 0.6, 1.0, 1.2, 1.0, "accent")], pivot=[ox - 1.9, oy + 2.8, oz - 0.1]),
            bone("leg_fr", [cube(ox + 1.4, oy + 2.8, oz - 0.6, 1.0, 1.2, 1.0, "accent")], pivot=[ox + 1.9, oy + 2.8, oz - 0.1]),
            bone("leg_bl", [cube(ox - 2.4, oy + 2.8, oz + 1.8, 1.0, 1.2, 1.0, "accent")], pivot=[ox - 1.9, oy + 2.8, oz + 2.3]),
            bone("leg_br", [cube(ox + 1.4, oy + 2.8, oz + 1.8, 1.0, 1.2, 1.0, "accent")], pivot=[ox + 1.9, oy + 2.8, oz + 2.3]),
            bone("tail", [cube(ox - 0.5, oy + 0.8, oz + 2.8, 1.0, 2.6, 4.4, "accent"),
                          cube(ox - 0.35, oy + 1.2, oz + 6.4, 0.7, 1.8, 1.6, "emissive")], pivot=[ox, oy + 1.8, oz + 2.8]),
        ]
    if cid == "pet_red_panda":
        return [
            bone("root", [
                cube(ox - 2.4, oy - 2.4, oz - 2.2, 4.8, 3.6, 3.8, "primary"),
                cube(ox - 1.3, oy - 0.5, oz - 3.1, 2.6, 1.5, 1.1, "accent"),
                cube(ox - 0.5, oy - 0.4, oz - 3.3, 1.0, 0.6, 0.35, "secondary"),
                cube(ox - 1.6, oy - 1.4, oz - 2.4, 0.8, 0.8, 0.3, "secondary"),
                cube(ox + 0.8, oy - 1.4, oz - 2.4, 0.8, 0.8, 0.3, "secondary"),
                cube(ox - 2.8, oy - 3.8, oz - 0.8, 1.6, 1.6, 1.2, "accent"),
                cube(ox + 1.2, oy - 3.8, oz - 0.8, 1.6, 1.6, 1.2, "accent"),
                cube(ox - 2.0, oy + 1.2, oz - 1.2, 4.0, 2.6, 4.2, "secondary"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 1.9, oy + 3.4, oz - 0.8, 1.1, 1.6, 1.1, "secondary")], pivot=[ox - 1.35, oy + 3.4, oz - 0.25]),
            bone("leg_fr", [cube(ox + 0.8, oy + 3.4, oz - 0.8, 1.1, 1.6, 1.1, "secondary")], pivot=[ox + 1.35, oy + 3.4, oz - 0.25]),
            bone("leg_bl", [cube(ox - 1.9, oy + 3.4, oz + 1.6, 1.1, 1.6, 1.1, "secondary")], pivot=[ox - 1.35, oy + 3.4, oz + 2.15]),
            bone("leg_br", [cube(ox + 0.8, oy + 3.4, oz + 1.6, 1.1, 1.6, 1.1, "secondary")], pivot=[ox + 1.35, oy + 3.4, oz + 2.15]),
            bone("tail", [
                cube(ox - 1.1, oy + 1.0, oz + 2.8, 2.2, 2.2, 2.0, "primary"),
                cube(ox - 1.1, oy + 1.0, oz + 4.8, 2.2, 2.2, 1.6, "secondary"),
                cube(ox - 1.1, oy + 1.0, oz + 6.4, 2.2, 2.2, 1.4, "accent"),
            ], pivot=[ox, oy + 1.8, oz + 2.8]),
        ]
    if cid == "pet_robo_crab":
        return [
            bone("root", [
                cube(ox - 2.8, oy - 1.4, oz - 2.0, 5.6, 2.8, 4.0, "primary"),
                cube(ox - 1.8, oy - 2.7, oz - 2.2, 1.0, 1.5, 1.0, "emissive"),
                cube(ox + 0.8, oy - 2.7, oz - 2.2, 1.0, 1.5, 1.0, "emissive"),
                cube(ox - 4.6, oy - 0.9, oz - 3.8, 2.2, 1.9, 2.6, "accent"),
                cube(ox + 2.4, oy - 0.9, oz - 3.8, 2.2, 1.9, 2.6, "accent"),
                cube(ox - 1.0, oy - 0.8, oz - 2.3, 2.0, 1.0, 0.5, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 4.2, oy + 0.8, oz - 0.9, 1.6, 1.4, 0.9, "secondary")], pivot=[ox - 2.8, oy + 1.0, oz - 0.5]),
            bone("leg_fr", [cube(ox + 2.6, oy + 0.8, oz - 0.9, 1.6, 1.4, 0.9, "secondary")], pivot=[ox + 2.8, oy + 1.0, oz - 0.5]),
            bone("leg_bl", [cube(ox - 4.2, oy + 0.8, oz + 0.8, 1.6, 1.4, 0.9, "secondary")], pivot=[ox - 2.8, oy + 1.0, oz + 1.2]),
            bone("leg_br", [cube(ox + 2.6, oy + 0.8, oz + 0.8, 1.6, 1.4, 0.9, "secondary")], pivot=[ox + 2.8, oy + 1.0, oz + 1.2]),
        ]
    # pet_ember_gecko
    return [
        bone("root", [
            cube(ox - 1.8, oy - 1.6, oz - 2.8, 3.6, 2.2, 3.4, "primary"),
            cube(ox - 1.5, oy - 1.0, oz - 3.0, 0.8, 0.8, 0.3, "emissive"),
            cube(ox + 0.7, oy - 1.0, oz - 3.0, 0.8, 0.8, 0.3, "emissive"),
            cube(ox - 1.5, oy + 0.4, oz - 0.2, 3.0, 1.8, 4.6, "primary"),
            cube(ox - 0.5, oy - 0.3, oz + 0.2, 1.0, 0.9, 3.8, "emissive"),
        ], pivot=[ox, oy, oz]),
        bone("leg_fl", [cube(ox - 2.8, oy + 1.2, oz + 0.1, 1.4, 1.0, 1.0, "accent")], pivot=[ox - 1.5, oy + 1.2, oz + 0.6]),
        bone("leg_fr", [cube(ox + 1.4, oy + 1.2, oz + 0.1, 1.4, 1.0, 1.0, "accent")], pivot=[ox + 1.5, oy + 1.2, oz + 0.6]),
        bone("leg_bl", [cube(ox - 2.8, oy + 1.2, oz + 2.8, 1.4, 1.0, 1.0, "accent")], pivot=[ox - 1.5, oy + 1.2, oz + 3.3]),
        bone("leg_br", [cube(ox + 1.4, oy + 1.2, oz + 2.8, 1.4, 1.0, 1.0, "accent")], pivot=[ox + 1.5, oy + 1.2, oz + 3.3]),
        bone("tail", [
            cube(ox - 1.0, oy + 0.6, oz + 4.2, 2.0, 1.2, 4.2, "emissive", rotation=[0, 16, 0]),
            cube(ox - 0.8, oy + 0.8, oz + 7.6, 1.6, 1.0, 1.8, "accent", rotation=[0, 26, 0]),
        ], pivot=[ox, oy + 1.0, oz + 4.2]),
    ]


def _spec_face(cid: str) -> List[Dict[str, Any]]:
    if cid == "face_visor":
        return [bone("root", [
            cube(-4.3, -5.2, -4.9, 8.6, 2.2, 1.0, "primary"),
            cube(-3.8, -4.8, -5.1, 7.6, 1.4, 0.4, "emissive"),
            cube(-4.6, -4.8, -4.2, 0.6, 1.4, 5.4, "secondary"),
            cube(4.0, -4.8, -4.2, 0.6, 1.4, 5.4, "secondary"),
            cube(-4.9, -5.1, -2.0, 0.7, 2.0, 2.0, "accent"),
            cube(4.2, -5.1, -2.0, 0.7, 2.0, 2.0, "accent"),
        ])]
    if cid == "face_shades":
        return [bone("root", [
            cube(-4.2, -4.8, -4.8, 3.5, 1.8, 0.7, "secondary"),
            cube(0.7, -4.8, -4.8, 3.5, 1.8, 0.7, "secondary"),
            cube(-0.8, -4.5, -4.7, 1.6, 0.7, 0.5, "accent"),
            cube(-4.4, -4.5, -4.2, 0.4, 0.6, 4.8, "secondary"),
            cube(4.0, -4.5, -4.2, 0.4, 0.6, 4.8, "secondary"),
            cube(-3.8, -4.5, -4.95, 1.2, 0.5, 0.25, "emissive"),
            cube(1.1, -4.5, -4.95, 1.2, 0.5, 0.25, "emissive"),
        ])]
    if cid == "face_kitsune_mask":
        return [bone("root", [
            cube(-4.3, -7.2, -4.9, 8.6, 6.2, 0.8, "primary"),
            cube(-2.4, -1.6, -5.2, 4.8, 1.8, 1.2, "primary"),
            cube(-3.3, -4.6, -5.1, 2.0, 1.0, 0.4, "emissive"),
            cube(1.3, -4.6, -5.1, 2.0, 1.0, 0.4, "emissive"),
            cube(-3.9, -9.2, -4.8, 2.0, 2.2, 0.7, "accent"),
            cube(1.9, -9.2, -4.8, 2.0, 2.2, 0.7, "accent"),
            cube(-0.9, -6.8, -5.1, 1.8, 1.4, 0.4, "accent"),
        ])]
    if cid == "face_plague_beak":
        return [bone("root", [
            cube(-4.4, -6.4, -4.8, 8.8, 5.4, 1.0, "secondary"),
            cube(-1.8, -4.6, -7.8, 3.6, 2.8, 3.2, "primary"),
            cube(-1.2, -3.8, -10.4, 2.4, 2.0, 2.8, "primary", rotation=[12, 0, 0]),
            cube(-0.7, -3.0, -12.4, 1.4, 1.4, 2.2, "accent", rotation=[24, 0, 0]),
            cube(-3.4, -5.0, -5.1, 1.8, 1.8, 0.6, "emissive"),
            cube(1.6, -5.0, -5.1, 1.8, 1.8, 0.6, "emissive"),
        ])]
    if cid == "face_oni_half_mask":
        return [bone("root", [
            cube(-4.5, -3.8, -5.0, 9.0, 3.8, 1.2, "primary"),
            cube(-3.8, -4.4, -5.4, 1.2, 2.4, 0.7, "emissive"),
            cube(2.6, -4.4, -5.4, 1.2, 2.4, 0.7, "emissive"),
            cube(-1.6, -2.6, -5.4, 3.2, 1.2, 0.6, "accent"),
            cube(-4.8, -3.2, -4.2, 0.6, 1.4, 5.0, "secondary"),
            cube(4.2, -3.2, -4.2, 0.6, 1.4, 5.0, "secondary"),
        ])]
    if cid == "face_cyber_respirator":
        return [bone("root", [
            cube(-3.4, -3.4, -5.4, 6.8, 3.2, 1.8, "secondary"),
            cube(-4.4, -2.8, -5.0, 1.6, 2.0, 1.8, "primary"),
            cube(2.8, -2.8, -5.0, 1.6, 2.0, 1.8, "primary"),
            cube(-2.2, -2.4, -5.8, 4.4, 1.2, 0.5, "emissive"),
            cube(-4.6, -2.6, -3.8, 0.5, 1.0, 4.6, "accent"),
            cube(4.1, -2.6, -3.8, 0.5, 1.0, 4.6, "accent"),
        ])]
    if cid == "face_brass_goggles":
        return [bone("root", [
            cube(-4.6, -5.0, -4.6, 9.2, 1.4, 9.2, "secondary"),
            cube(-3.9, -5.6, -5.4, 3.0, 3.0, 1.4, "primary"),
            cube(0.9, -5.6, -5.4, 3.0, 3.0, 1.4, "primary"),
            cube(-3.3, -5.0, -5.7, 1.8, 1.8, 0.5, "emissive"),
            cube(1.5, -5.0, -5.7, 1.8, 1.8, 0.5, "emissive"),
            cube(-0.9, -4.6, -5.2, 1.8, 0.8, 0.8, "accent"),
        ])]
    if cid == "face_monocle_chain":
        return [bone("root", [
            cube(0.8, -5.2, -4.9, 2.8, 2.8, 0.7, "primary"),
            cube(1.3, -4.7, -5.1, 1.8, 1.8, 0.4, "emissive"),
            cube(3.5, -3.2, -4.7, 0.5, 3.2, 0.5, "accent"),
            cube(3.4, -0.4, -4.6, 0.6, 0.6, 4.0, "accent"),
            cube(-4.0, -5.4, -4.7, 2.8, 0.6, 0.4, "secondary"),
        ])]
    if cid == "face_masquerade_domino":
        return [bone("root", [
            cube(-4.6, -5.8, -4.9, 9.2, 2.8, 0.7, "primary"),
            cube(-5.8, -7.2, -4.8, 2.0, 2.0, 0.5, "accent", rotation=[0, 0, -24]),
            cube(3.8, -7.2, -4.8, 2.0, 2.0, 0.5, "accent", rotation=[0, 0, 24]),
            cube(-3.2, -4.8, -5.1, 1.8, 1.0, 0.3, "emissive"),
            cube(1.4, -4.8, -5.1, 1.8, 1.0, 0.3, "emissive"),
            cube(-0.6, -7.0, -5.1, 1.2, 1.6, 0.4, "emissive"),
        ])]
    if cid == "face_crystal_visor":
        return [bone("root", [
            cube(-4.6, -5.4, -5.0, 9.2, 2.6, 0.9, "primary"),
            cube(-5.4, -6.4, -4.8, 1.6, 1.8, 0.8, "emissive", rotation=[0, 0, -16]),
            cube(3.8, -6.4, -4.8, 1.6, 1.8, 0.8, "emissive", rotation=[0, 0, 16]),
            cube(-1.6, -3.2, -5.2, 3.2, 1.0, 0.6, "accent"),
            cube(-4.8, -4.8, -4.2, 0.6, 1.2, 3.2, "accent"),
            cube(4.2, -4.8, -4.2, 0.6, 1.2, 3.2, "accent"),
        ])]
    if cid == "face_phantom_scarf":
        return [bone("root", [
            cube(-4.5, -3.2, -4.7, 9.0, 3.4, 9.4, "primary"),
            cube(-4.6, -0.4, -4.8, 9.2, 1.4, 9.6, "accent"),
            cube(-2.8, 0.6, 4.4, 2.4, 5.2, 0.9, "primary", rotation=[14, 0, -6]),
            cube(0.8, 0.6, 4.4, 2.2, 4.2, 0.9, "accent", rotation=[18, 0, 10]),
            cube(-1.6, -2.6, -5.0, 3.2, 0.8, 0.4, "emissive"),
        ])]
    # face_owl_masquerade
    return [bone("root", [
        cube(-4.5, -6.2, -4.9, 9.0, 3.6, 0.8, "primary"),
        cube(-0.8, -4.0, -5.5, 1.6, 2.0, 0.9, "accent"),
        cube(-3.6, -5.4, -5.2, 2.2, 2.2, 0.5, "emissive"),
        cube(1.4, -5.4, -5.2, 2.2, 2.2, 0.5, "emissive"),
        cube(-4.9, -7.8, -4.7, 2.4, 1.8, 0.7, "secondary", rotation=[0, 0, -18]),
        cube(2.5, -7.8, -4.7, 2.4, 1.8, 0.7, "secondary", rotation=[0, 0, 18]),
    ])]


def _spec_cape(cid: str) -> List[Dict[str, Any]]:
    if cid == "cape_abyss_wave":
        return [
            bone("root", [
                cube(-4.6, 0.0, 2.0, 9.2, 1.6, 1.2, "secondary"),
                cube(-3.0, 0.0, -2.1, 6.0, 0.8, 0.4, "accent"),
                cube(-4.8, 1.4, 2.2, 9.6, 6.6, 0.8, "primary"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.0, 7.8, 2.2, 10.0, 6.8, 0.8, "primary"),
                cube(-5.2, 14.2, 2.1, 10.4, 2.2, 1.0, "emissive"),
                cube(-1.8, 5.8, 2.9, 3.6, 5.6, 0.5, "accent"),
            ], pivot=[0, 7.8, 2.3]),
        ]
    if cid == "cape_magma":
        return [
            bone("root", [
                cube(-5.0, 0.0, 1.9, 10.0, 2.0, 1.4, "secondary"),
                cube(-4.6, 1.8, 2.2, 9.2, 6.2, 0.9, "primary"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-4.8, 7.8, 2.2, 9.6, 6.2, 0.9, "primary"),
                cube(-4.8, 13.8, 2.1, 2.2, 2.8, 1.0, "emissive"),
                cube(-1.2, 13.8, 2.1, 2.4, 3.6, 1.0, "emissive"),
                cube(2.6, 13.8, 2.1, 2.2, 2.8, 1.0, "emissive"),
                cube(-1.4, 4.4, 3.0, 2.8, 7.8, 0.5, "emissive"),
            ], pivot=[0, 7.8, 2.3]),
        ]
    if cid == "cape_sakura":
        return [
            bone("root", [
                cube(-4.4, 0.2, 2.0, 8.8, 1.4, 1.2, "accent"),
                cube(-4.6, 1.4, 2.2, 9.2, 6.6, 0.7, "primary"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.4, 7.8, 2.2, 10.8, 5.8, 0.7, "primary"),
                cube(-4.4, 13.4, 2.1, 8.8, 2.4, 0.8, "accent"),
                cube(-2.2, 10.0, 2.8, 1.8, 1.8, 0.4, "emissive"),
                cube(1.2, 7.2, 2.8, 1.8, 1.8, 0.4, "emissive"),
            ], pivot=[0, 7.8, 2.3]),
        ]
    if cid == "cape_royal_ermine":
        return [
            bone("root", [
                cube(-6.0, -0.4, -2.4, 12.0, 2.4, 5.8, "accent"),
                cube(-5.4, 1.8, 2.2, 10.8, 6.8, 1.0, "primary"),
                cube(-2.0, 0.2, -2.5, 4.0, 1.2, 0.5, "emissive"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.8, 8.4, 2.2, 11.6, 7.6, 1.0, "primary"),
                cube(-6.0, 15.6, 2.0, 12.0, 2.2, 1.3, "accent"),
                cube(-0.8, 11.0, 3.0, 1.6, 1.8, 0.4, "secondary"),
            ], pivot=[0, 8.4, 2.3]),
        ]
    if cid == "cape_starlight_cloak":
        return [
            bone("root", [
                cube(-5.2, -0.2, 1.8, 10.4, 2.0, 1.6, "primary"),
                cube(-4.8, 1.6, 2.2, 9.6, 6.8, 0.7, "secondary"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.6, 8.2, 2.2, 11.2, 8.2, 0.7, "secondary"),
                cube(-2.0, 6.2, 2.8, 1.4, 1.4, 0.4, "emissive"),
                cube(2.2, 10.8, 2.8, 1.6, 1.6, 0.4, "emissive"),
                cube(-3.6, 13.4, 2.8, 1.4, 1.4, 0.4, "accent"),
                cube(0.4, 14.8, 2.8, 1.4, 1.4, 0.4, "emissive"),
            ], pivot=[0, 8.2, 2.3]),
        ]
    if cid == "cape_ranger_cloak":
        return [
            bone("root", [
                cube(-5.0, -0.4, -2.2, 10.0, 2.8, 5.2, "primary"),
                cube(-4.4, 2.2, 2.2, 8.8, 5.8, 0.8, "primary"),
                cube(-1.2, 0.6, -2.4, 2.4, 1.6, 0.5, "accent"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-4.8, 7.8, 2.2, 9.6, 6.4, 0.8, "secondary"),
                cube(-4.8, 14.0, 2.2, 3.6, 2.4, 0.8, "primary"),
                cube(1.2, 14.0, 2.2, 3.6, 2.4, 0.8, "primary"),
            ], pivot=[0, 7.8, 2.3]),
        ]
    if cid == "cape_phantom_tattered":
        return [
            bone("root", [
                cube(-4.8, 0.0, 2.0, 9.6, 1.8, 1.1, "secondary"),
                cube(-4.4, 1.6, 2.3, 8.8, 6.4, 0.6, "primary"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-4.4, 7.8, 2.3, 2.2, 8.6, 0.6, "primary"),
                cube(-1.4, 7.8, 2.3, 2.8, 10.2, 0.6, "secondary"),
                cube(2.2, 7.8, 2.3, 2.2, 7.4, 0.6, "primary"),
                cube(-0.8, 12.0, 2.8, 1.6, 3.2, 0.4, "emissive"),
            ], pivot=[0, 7.8, 2.3]),
        ]
    # cape_gilded_banner
    return [
        bone("root", [
            cube(-5.8, -0.2, 2.0, 11.6, 1.2, 1.4, "accent"),
            cube(-4.8, 1.0, 2.3, 9.6, 7.0, 0.8, "primary"),
            cube(-6.2, -0.6, 2.2, 1.2, 2.0, 1.8, "emissive"),
            cube(5.0, -0.6, 2.2, 1.2, 2.0, 1.8, "emissive"),
        ], pivot=[0, 0.5, 2.3]),
        bone("cape_lower", [
            cube(-4.8, 7.8, 2.3, 9.6, 6.0, 0.8, "primary"),
            cube(-3.2, 13.6, 2.3, 6.4, 2.8, 0.8, "accent"),
            cube(-1.6, 16.2, 2.3, 3.2, 2.2, 0.8, "emissive"),
            cube(-1.2, 4.8, 3.0, 2.4, 6.4, 0.5, "accent"),
        ], pivot=[0, 7.8, 2.3]),
    ]


def _spec_aura(cid: str) -> List[Dict[str, Any]]:
    # 3D floating geometry rings/shards/sigils (NEVER flat PNGs!)
    if cid == "fx_frost_orbit":
        cubes = [
            cube(-9.5, 2.0, -0.6, 1.6, 3.2, 1.6, "emissive", rotation=[0, 0, 18]),
            cube(7.9, 4.0, -0.6, 1.6, 3.2, 1.6, "accent", rotation=[0, 0, -18]),
            cube(-0.8, 0.0, -9.5, 1.6, 2.8, 1.6, "primary"),
            cube(-0.8, 6.0, 7.9, 1.6, 2.8, 1.6, "emissive"),
            cube(-6.8, 8.0, -6.8, 1.4, 1.4, 1.4, "accent"),
            cube(5.6, 1.5, 5.6, 1.4, 1.4, 1.4, "emissive"),
        ]
    elif cid == "fx_sakura_drift":
        cubes = [
            cube(-10.0, 1.0, -2.0, 2.6, 0.6, 1.6, "primary", rotation=[24, 12, 18]),
            cube(7.4, 3.6, 2.0, 2.4, 0.6, 1.8, "accent", rotation=[-18, 24, -12]),
            cube(-3.0, 7.2, -9.2, 2.2, 0.6, 1.4, "emissive", rotation=[14, -20, 22]),
            cube(3.2, 9.0, 8.4, 2.4, 0.6, 1.6, "primary", rotation=[-22, 10, -18]),
            cube(-7.0, 11.4, 5.2, 2.0, 0.6, 1.4, "accent", rotation=[32, 0, 14]),
        ]
    elif cid == "fx_ember_ring":
        cubes = [
            cube(-9.0, 12.2, -9.0, 18.0, 0.8, 1.0, "primary"),
            cube(-9.0, 12.2, 8.0, 18.0, 0.8, 1.0, "primary"),
            cube(-9.0, 12.2, -8.0, 1.0, 0.8, 16.0, "accent"),
            cube(8.0, 12.2, -8.0, 1.0, 0.8, 16.0, "accent"),
            cube(-9.5, 9.2, -1.0, 1.6, 2.6, 1.6, "emissive"),
            cube(8.0, 7.4, -1.0, 1.6, 2.6, 1.6, "emissive"),
        ]
    elif cid == "fx_arcane_sigil":
        cubes = [
            cube(-10.0, 14.0, -1.0, 20.0, 0.6, 2.0, "emissive"),
            cube(-1.0, 14.0, -10.0, 2.0, 0.6, 20.0, "emissive"),
            cube(-7.5, 14.0, -7.5, 15.0, 0.6, 1.2, "accent", rotation=[0, 45, 0], pivot=[0, 14.3, 0]),
            cube(-7.5, 14.0, 6.3, 15.0, 0.6, 1.2, "accent", rotation=[0, 45, 0], pivot=[0, 14.3, 0]),
            cube(-10.5, 11.4, -10.5, 1.6, 2.6, 1.6, "primary"),
            cube(8.9, 11.4, 8.9, 1.6, 2.6, 1.6, "primary"),
        ]
    elif cid == "fx_aurora_ribbon":
        cubes = [
            cube(-10.5, 5.0, -1.4, 2.2, 0.9, 2.8, "primary"),
            cube(-8.2, 3.6, -6.2, 2.2, 0.9, 2.8, "accent"),
            cube(-2.4, 2.2, -9.8, 4.8, 0.9, 2.2, "emissive"),
            cube(5.4, 3.8, -6.6, 2.2, 0.9, 2.8, "accent"),
            cube(8.4, 5.4, -1.0, 2.2, 0.9, 2.8, "primary"),
            cube(4.2, 7.2, 7.0, 3.6, 0.9, 2.2, "emissive"),
            cube(-6.6, 6.8, 6.8, 3.6, 0.9, 2.2, "accent"),
        ]
    elif cid == "fx_thunder_orbit":
        cubes = [
            cube(-9.6, 2.0, -0.8, 1.2, 4.6, 1.2, "emissive", rotation=[0, 0, -24]),
            cube(-8.4, 5.6, -0.8, 1.2, 4.2, 1.2, "accent", rotation=[0, 0, 24]),
            cube(8.4, 3.2, -0.8, 1.2, 4.6, 1.2, "emissive", rotation=[0, 0, 24]),
            cube(7.2, 6.8, -0.8, 1.2, 4.2, 1.2, "accent", rotation=[0, 0, -24]),
            cube(-1.2, 1.0, 9.0, 2.4, 2.4, 1.2, "primary"),
        ]
    elif cid == "fx_void_rift_shards":
        cubes = [
            cube(-10.8, 1.2, -4.0, 2.0, 5.8, 0.9, "secondary", rotation=[0, 22, -12]),
            cube(-10.2, 2.4, -4.2, 1.2, 3.4, 1.2, "emissive", rotation=[0, 22, -12]),
            cube(8.8, 0.6, 3.2, 2.0, 6.4, 0.9, "secondary", rotation=[0, -22, 12]),
            cube(9.2, 1.8, 3.0, 1.2, 3.8, 1.2, "emissive", rotation=[0, -22, 12]),
            cube(-2.2, 8.8, 9.2, 4.4, 1.4, 1.2, "accent"),
        ]
    elif cid == "fx_solar_corona":
        cubes = []
        for i in range(8):
            ang = i * 45.0
            rad = math.radians(ang)
            rx = math.cos(rad) * 9.5
            rz = math.sin(rad) * 9.5
            cubes.append(cube(rx - 0.9, -4.0, rz - 0.9, 1.8, 1.8, 1.8, "emissive" if i % 2 == 0 else "primary", rotation=[0, ang, 45]))
    elif cid == "fx_toxic_swirl":
        cubes = [
            cube(-9.0, 11.0, -3.0, 2.2, 2.2, 2.2, "primary"),
            cube(-5.4, 8.4, -7.8, 1.8, 1.8, 1.8, "emissive"),
            cube(2.2, 6.0, -8.4, 2.4, 2.4, 2.4, "accent"),
            cube(7.6, 3.6, -2.0, 1.8, 1.8, 1.8, "primary"),
            cube(4.4, 1.8, 7.0, 2.2, 2.2, 2.2, "emissive"),
            cube(-4.8, 12.6, 6.8, 2.0, 2.0, 2.0, "accent"),
        ]
    else:  # fx_crystal_prism
        cubes = [
            cube(-9.2, 3.0, -1.2, 2.4, 4.8, 2.4, "primary", rotation=[15, 0, 15]),
            cube(6.8, 3.0, -1.2, 2.4, 4.8, 2.4, "accent", rotation=[-15, 0, -15]),
            cube(-1.2, 3.0, -9.2, 2.4, 4.8, 2.4, "emissive", rotation=[15, 45, 0]),
            cube(-1.2, 3.0, 6.8, 2.4, 4.8, 2.4, "primary", rotation=[-15, 45, 0]),
            cube(-0.8, 1.0, -8.8, 1.6, 1.6, 1.6, "emissive"),
        ]
    return [bone("ring", cubes, pivot=[0, 6.0, 0])]


def _spec_helmet(cid: str) -> List[Dict[str, Any]]:
    if cid == "helm_paladin":
        return [bone("root", [
            cube(-4.6, -8.8, -4.6, 9.2, 8.8, 9.2, "primary"),
            cube(-4.8, -6.2, -5.0, 9.6, 2.6, 1.2, "accent"),
            cube(-3.8, -5.4, -5.2, 7.6, 0.9, 0.4, "emissive"),
            cube(-1.2, -11.4, -3.2, 2.4, 2.8, 7.6, "accent"),
            cube(-1.0, -12.6, 1.2, 2.0, 1.6, 4.4, "emissive"),
            cube(-5.0, -7.8, -1.6, 0.6, 4.8, 3.2, "secondary"),
            cube(4.4, -7.8, -1.6, 0.6, 4.8, 3.2, "secondary"),
        ])]
    if cid == "helm_valkyrie":
        return [bone("root", [
            cube(-4.5, -8.8, -4.5, 9.0, 5.4, 9.0, "primary"),
            cube(-4.6, -5.0, -4.8, 9.2, 1.4, 1.0, "accent"),
            cube(-1.0, -7.0, -5.0, 2.0, 3.6, 0.6, "accent"),
            cube(-7.4, -12.6, -0.8, 3.0, 5.8, 1.0, "emissive", rotation=[0, 16, -24]),
            cube(-9.0, -14.2, 0.4, 2.4, 3.4, 0.8, "accent", rotation=[0, 16, -32]),
            cube(4.4, -12.6, -0.8, 3.0, 5.8, 1.0, "emissive", rotation=[0, -16, 24]),
            cube(6.6, -14.2, 0.4, 2.4, 3.4, 0.8, "accent", rotation=[0, -16, 32]),
        ])]
    if cid == "helm_dragonbone":
        return [bone("root", [
            cube(-4.6, -8.8, -4.6, 9.2, 6.2, 9.2, "primary"),
            cube(-4.4, -5.6, -5.6, 8.8, 2.2, 1.4, "secondary"),
            cube(-3.4, -4.4, -5.8, 1.6, 1.0, 0.4, "emissive"),
            cube(1.8, -4.4, -5.8, 1.6, 1.0, 0.4, "emissive"),
            cube(-6.6, -12.4, -2.0, 2.2, 4.8, 2.2, "accent", rotation=[-18, 0, -24]),
            cube(4.4, -12.4, -2.0, 2.2, 4.8, 2.2, "accent", rotation=[-18, 0, 24]),
            cube(-0.8, -10.8, 2.2, 1.6, 2.8, 4.4, "secondary"),
        ])]
    if cid == "helm_lich_diadem":
        return [bone("root", [
            cube(-4.6, -8.8, -4.6, 9.2, 2.2, 9.2, "secondary"),
            cube(-4.6, -12.8, -4.6, 1.8, 4.2, 1.4, "primary"),
            cube(2.8, -12.8, -4.6, 1.8, 4.2, 1.4, "primary"),
            cube(-1.1, -14.6, -4.8, 2.2, 6.0, 1.4, "emissive"),
            cube(-4.9, -11.4, -0.6, 1.2, 3.8, 4.6, "secondary"),
            cube(3.7, -11.4, -0.6, 1.2, 3.8, 4.6, "secondary"),
            cube(-0.9, -9.8, -5.0, 1.8, 2.4, 0.5, "emissive"),
        ])]
    if cid == "helm_astral_astrolabe":
        return [
            bone("root", [
                cube(-4.4, -8.8, -4.4, 8.8, 4.6, 8.8, "secondary"),
                cube(-4.5, -5.6, -4.8, 9.0, 1.8, 1.0, "emissive"),
            ]),
            bone("ring", [
                cube(-6.8, -11.6, -0.6, 13.6, 0.8, 1.2, "accent"),
                cube(-6.8, -6.2, -0.6, 13.6, 0.8, 1.2, "accent"),
                cube(-6.8, -11.6, -0.6, 1.0, 6.2, 1.2, "primary"),
                cube(5.8, -11.6, -0.6, 1.0, 6.2, 1.2, "primary"),
                cube(-1.0, -13.2, -1.0, 2.0, 2.0, 2.0, "emissive"),
            ], pivot=[0, -8.8, 0]),
        ]
    if cid == "helm_samurai_kabuto":
        return [bone("root", [
            cube(-4.6, -8.8, -4.6, 9.2, 3.8, 9.2, "primary"),
            cube(-6.2, -5.4, -4.8, 12.4, 1.2, 10.6, "secondary"),
            cube(-6.6, -4.4, 2.8, 13.2, 4.2, 3.0, "secondary"),
            cube(-4.6, -12.6, -4.9, 1.4, 4.4, 0.6, "accent", rotation=[0, 0, -28]),
            cube(3.2, -12.6, -4.9, 1.4, 4.4, 0.6, "accent", rotation=[0, 0, 28]),
            cube(-1.4, -10.8, -5.1, 2.8, 2.8, 0.6, "emissive"),
        ])]
    if cid == "helm_runic_iron":
        return [bone("root", [
            cube(-4.6, -8.8, -4.6, 9.2, 8.6, 9.2, "secondary"),
            cube(-1.0, -8.8, -4.9, 2.0, 7.6, 0.7, "primary"),
            cube(-4.8, -5.6, -4.9, 9.6, 1.2, 0.7, "primary"),
            cube(-3.4, -4.4, -4.8, 1.8, 0.8, 0.3, "emissive"),
            cube(1.6, -4.4, -4.8, 1.8, 0.8, 0.3, "emissive"),
            cube(-5.8, -11.0, -1.6, 1.4, 3.6, 1.8, "accent", rotation=[0, 0, -16]),
            cube(4.4, -11.0, -1.6, 1.4, 3.6, 1.8, "accent", rotation=[0, 0, 16]),
        ])]
    # helm_solar_sentinel
    return [bone("root", [
        cube(-4.6, -8.8, -4.6, 9.2, 6.2, 9.2, "primary"),
        cube(-4.7, -5.8, -4.9, 9.4, 1.6, 0.8, "emissive"),
        cube(-0.8, -13.6, -1.2, 1.6, 5.0, 2.4, "accent"),
        cube(-4.8, -12.6, -1.2, 1.6, 4.4, 2.4, "accent", rotation=[0, 0, -28]),
        cube(3.2, -12.6, -1.2, 1.6, 4.4, 2.4, "accent", rotation=[0, 0, 28]),
        cube(-6.6, -9.8, -1.0, 2.4, 1.8, 2.0, "emissive", rotation=[0, 0, -52]),
        cube(4.2, -9.8, -1.0, 2.4, 1.8, 2.0, "emissive", rotation=[0, 0, 52]),
    ])]


def _spec_companion(cid: str) -> List[Dict[str, Any]]:
    ox, oy, oz = -11.0, -6.5, -0.5
    if cid == "comp_paper_lantern":
        return [bone("root", [
            cube(ox - 2.0, oy - 3.6, oz - 2.0, 4.0, 1.0, 4.0, "secondary"),
            cube(ox - 2.6, oy - 2.6, oz - 2.6, 5.2, 5.2, 5.2, "primary"),
            cube(ox - 1.8, oy - 1.8, oz - 1.8, 3.6, 3.6, 3.6, "emissive"),
            cube(ox - 2.8, oy - 0.5, oz - 2.8, 5.6, 0.8, 5.6, "accent"),
            cube(ox - 2.0, oy + 2.6, oz - 2.0, 4.0, 1.0, 4.0, "secondary"),
            cube(ox - 0.5, oy + 3.6, oz - 0.5, 1.0, 2.8, 1.0, "accent"),
        ], pivot=[ox, oy, oz])]
    if cid == "comp_arcane_grimoire":
        return [bone("root", [
            cube(ox - 2.8, oy - 1.8, oz - 0.8, 2.6, 3.8, 1.2, "primary", rotation=[0, -26, 0], pivot=[ox, oy, oz]),
            cube(ox + 0.2, oy - 1.8, oz - 0.8, 2.6, 3.8, 1.2, "primary", rotation=[0, 26, 0], pivot=[ox, oy, oz]),
            cube(ox - 2.4, oy - 1.6, oz - 0.3, 4.8, 3.4, 0.7, "accent"),
            cube(ox - 0.7, oy - 1.9, oz - 0.9, 1.4, 4.0, 1.4, "secondary"),
            cube(ox - 1.0, oy - 4.0, oz - 0.4, 2.0, 1.2, 0.8, "emissive"),
        ], pivot=[ox, oy, oz])]
    if cid == "comp_crystal_wisp":
        return [
            bone("root", [
                cube(ox - 1.8, oy - 2.8, oz - 1.8, 3.6, 5.6, 3.6, "emissive", rotation=[0, 45, 0], pivot=[ox, oy, oz]),
                cube(ox - 2.6, oy - 0.6, oz - 2.6, 5.2, 1.2, 5.2, "primary", rotation=[18, 0, 18], pivot=[ox, oy, oz]),
                cube(ox - 0.6, oy - 5.2, oz - 0.6, 1.2, 1.4, 1.2, "accent"),
                cube(ox - 0.6, oy + 3.8, oz - 0.6, 1.2, 1.4, 1.2, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 4.2, oy - 2.0, oz - 0.5, 1.6, 2.6, 0.9, "primary", rotation=[0, 0, -24]),
                cube(ox - 5.0, oy - 1.2, oz - 0.4, 1.0, 1.4, 0.7, "emissive", rotation=[0, 0, -32]),
            ], pivot=[ox - 2.0, oy - 0.5, oz]),
            bone("wing_right", [
                cube(ox + 2.6, oy - 2.0, oz - 0.5, 1.6, 2.6, 0.9, "primary", rotation=[0, 0, 24]),
                cube(ox + 4.0, oy - 1.2, oz - 0.4, 1.0, 1.4, 0.7, "emissive", rotation=[0, 0, 32]),
            ], pivot=[ox + 2.0, oy - 0.5, oz]),
        ]
    if cid == "comp_mini_golem":
        return [bone("root", [
            cube(ox - 2.8, oy - 2.4, oz - 2.0, 5.6, 4.8, 4.0, "primary"),
            cube(ox - 1.6, oy - 4.6, oz - 1.6, 3.2, 2.6, 3.2, "secondary"),
            cube(ox - 1.2, oy - 3.6, oz - 1.9, 0.8, 0.8, 0.4, "emissive"),
            cube(ox + 0.4, oy - 3.6, oz - 1.9, 0.8, 0.8, 0.4, "emissive"),
            cube(ox - 4.2, oy - 1.8, oz - 1.0, 1.6, 4.8, 2.0, "accent"),
            cube(ox + 2.6, oy - 1.8, oz - 1.0, 1.6, 4.8, 2.0, "accent"),
            cube(ox - 1.4, oy + 2.4, oz - 1.0, 2.8, 1.8, 2.0, "emissive"),
        ], pivot=[ox, oy, oz])]
    if cid == "comp_astral_compass":
        return [bone("root", [
            cube(ox - 3.0, oy - 3.0, oz - 0.6, 6.0, 6.0, 1.2, "accent"),
            cube(ox - 2.2, oy - 2.2, oz - 0.8, 4.4, 4.4, 1.6, "secondary"),
            cube(ox - 0.5, oy - 4.2, oz - 0.5, 1.0, 8.4, 1.0, "emissive"),
            cube(ox - 4.2, oy - 0.5, oz - 0.5, 8.4, 1.0, 1.0, "primary"),
            cube(ox - 1.0, oy - 1.0, oz - 1.2, 2.0, 2.0, 2.4, "emissive"),
        ], pivot=[ox, oy, oz])]
    if cid == "comp_spirit_jelly":
        return [bone("root", [
            cube(ox - 2.8, oy - 2.6, oz - 2.8, 5.6, 3.0, 5.6, "primary"),
            cube(ox - 2.0, oy - 3.6, oz - 2.0, 4.0, 1.2, 4.0, "accent"),
            cube(ox - 1.2, oy - 1.6, oz - 1.2, 2.4, 1.8, 2.4, "emissive"),
            cube(ox - 2.2, oy + 0.4, oz - 0.4, 0.7, 4.2, 0.7, "emissive"),
            cube(ox - 0.4, oy + 0.4, oz + 1.4, 0.7, 5.2, 0.7, "accent"),
            cube(ox + 1.4, oy + 0.4, oz - 0.4, 0.7, 3.8, 0.7, "emissive"),
        ], pivot=[ox, oy, oz])]
    if cid == "comp_clockwork_owlbot":
        return [
            bone("root", [
                cube(ox - 2.4, oy - 2.2, oz - 2.2, 4.8, 4.8, 4.4, "primary"),
                cube(ox - 1.8, oy - 1.4, oz - 2.6, 1.4, 1.4, 0.6, "emissive"),
                cube(ox + 0.4, oy - 1.4, oz - 2.6, 1.4, 1.4, 0.6, "emissive"),
                cube(ox - 0.5, oy - 0.2, oz - 2.9, 1.0, 1.0, 0.8, "secondary"),
                cube(ox - 2.6, oy - 3.2, oz - 0.8, 1.2, 1.2, 1.2, "accent"),
                cube(ox + 1.4, oy - 3.2, oz - 0.8, 1.2, 1.2, 1.2, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 4.0, oy - 0.9, oz - 0.8, 1.6, 3.6, 1.8, "accent"),
                cube(ox - 4.7, oy - 0.1, oz - 0.5, 0.8, 2.2, 1.2, "emissive"),
            ], pivot=[ox - 2.4, oy - 0.4, oz]),
            bone("wing_right", [
                cube(ox + 2.4, oy - 0.9, oz - 0.8, 1.6, 3.6, 1.8, "accent"),
                cube(ox + 3.9, oy - 0.1, oz - 0.5, 0.8, 2.2, 1.2, "emissive"),
            ], pivot=[ox + 2.4, oy - 0.4, oz]),
        ]
    # comp_lotus_drone
    return [bone("root", [
        cube(ox - 1.4, oy - 1.4, oz - 1.4, 2.8, 2.8, 2.8, "emissive"),
        cube(ox - 4.2, oy - 0.4, oz - 1.2, 2.8, 1.4, 2.4, "primary", rotation=[0, 0, -24]),
        cube(ox + 1.4, oy - 0.4, oz - 1.2, 2.8, 1.4, 2.4, "primary", rotation=[0, 0, 24]),
        cube(ox - 1.2, oy - 0.4, oz - 4.2, 2.4, 1.4, 2.8, "accent", rotation=[24, 0, 0]),
        cube(ox - 1.2, oy - 0.4, oz + 1.4, 2.4, 1.4, 2.8, "accent", rotation=[-24, 0, 0]),
        cube(ox - 2.4, oy + 1.4, oz - 2.4, 4.8, 0.8, 4.8, "secondary"),
    ], pivot=[ox, oy, oz])]


def _spec_special(cid: str) -> List[Dict[str, Any]]:
    if cid == "head_angel_halo":
        return [bone("root", [
            cube(-3.8, -12.8, -3.8, 7.6, 0.9, 1.1, "emissive"),
            cube(-3.8, -12.8, 2.7, 7.6, 0.9, 1.1, "emissive"),
            cube(-3.8, -12.8, -2.7, 1.1, 0.9, 5.4, "primary"),
            cube(2.7, -12.8, -2.7, 1.1, 0.9, 5.4, "primary"),
            cube(-4.4, -13.2, -1.0, 0.8, 1.6, 2.0, "accent"),
            cube(3.6, -13.2, -1.0, 0.8, 1.6, 2.0, "accent"),
        ], pivot=[0, -12.4, 0])]
    if cid == "head_void_halo":
        return [bone("ring", [
            cube(-4.8, -12.8, -4.8, 2.8, 1.1, 1.1, "emissive"),
            cube(2.0, -12.8, 3.7, 2.8, 1.1, 1.1, "emissive"),
            cube(-4.8, -12.8, 2.0, 1.1, 1.1, 2.8, "primary"),
            cube(3.7, -12.8, -4.8, 1.1, 1.1, 2.8, "primary"),
            cube(-1.2, -14.2, -1.2, 2.4, 0.8, 2.4, "accent"),
        ], pivot=[0, -12.4, 0])]
    if cid == "head_cat_ears":
        return [bone("root", [
            cube(-4.3, -11.0, -1.2, 2.6, 3.2, 2.0, "primary"),
            cube(1.7, -11.0, -1.2, 2.6, 3.2, 2.0, "primary"),
            cube(-3.8, -12.2, -0.8, 1.6, 1.4, 1.2, "primary"),
            cube(2.2, -12.2, -0.8, 1.6, 1.4, 1.2, "primary"),
            cube(-3.7, -10.4, -1.4, 1.4, 2.0, 0.5, "emissive"),
            cube(2.3, -10.4, -1.4, 1.4, 2.0, 0.5, "emissive"),
        ])]
    if cid == "head_demon_horns":
        return [bone("root", [
            cube(-5.4, -10.2, -1.8, 2.0, 2.6, 2.2, "secondary"),
            cube(-6.6, -12.2, -2.4, 1.8, 2.6, 2.0, "primary", rotation=[-12, 0, -20]),
            cube(-7.4, -14.2, -2.8, 1.4, 2.4, 1.6, "emissive", rotation=[-18, 0, -30]),
            cube(3.4, -10.2, -1.8, 2.0, 2.6, 2.2, "secondary"),
            cube(4.8, -12.2, -2.4, 1.8, 2.6, 2.0, "primary", rotation=[-12, 0, 20]),
            cube(6.0, -14.2, -2.8, 1.4, 2.4, 1.6, "emissive", rotation=[-18, 0, 30]),
        ])]
    if cid == "spec_celestial_laurel":
        return [bone("root", [
            cube(-4.8, -7.8, -4.4, 1.0, 1.4, 8.8, "primary"),
            cube(3.8, -7.8, -4.4, 1.0, 1.4, 8.8, "primary"),
            cube(-5.4, -9.2, -2.4, 1.2, 2.0, 2.4, "accent", rotation=[0, 0, -24]),
            cube(4.2, -9.2, -2.4, 1.2, 2.0, 2.4, "accent", rotation=[0, 0, 24]),
            cube(-5.4, -9.8, 1.4, 1.2, 2.0, 2.4, "emissive", rotation=[0, 0, -28]),
            cube(4.2, -9.8, 1.4, 1.2, 2.0, 2.4, "emissive", rotation=[0, 0, 28]),
            cube(-3.6, -7.6, -4.9, 7.2, 0.8, 0.7, "accent"),
        ])]
    if cid == "spec_rune_crown":
        return [bone("ring", [
            cube(-5.2, -11.4, -0.8, 1.6, 2.4, 1.6, "emissive"),
            cube(3.6, -11.4, -0.8, 1.6, 2.4, 1.6, "emissive"),
            cube(-0.8, -11.4, -5.2, 1.6, 2.4, 1.6, "accent"),
            cube(-0.8, -11.4, 3.6, 1.6, 2.4, 1.6, "accent"),
            cube(-3.8, -10.8, -3.8, 1.2, 1.6, 1.2, "primary"),
            cube(2.6, -10.8, 2.6, 1.2, 1.6, 1.2, "primary"),
        ], pivot=[0, -10.2, 0])]
    if cid == "spec_hachimaki":
        return [bone("root", [
            cube(-4.4, -7.4, -4.4, 8.8, 1.4, 8.8, "primary"),
            cube(-1.8, -7.7, -4.7, 3.6, 2.0, 0.5, "accent"),
            cube(-2.2, -7.4, 4.2, 4.4, 2.0, 1.0, "primary"),
            cube(-2.8, -6.2, 4.6, 2.0, 5.2, 0.7, "accent", rotation=[18, 0, -16]),
            cube(0.8, -6.2, 4.6, 2.0, 5.2, 0.7, "primary", rotation=[22, 0, 18]),
        ])]
    if cid == "spec_crystal_antlers":
        return [bone("root", [
            cube(-4.8, -10.4, -1.0, 1.4, 2.8, 1.4, "secondary"),
            cube(-7.2, -13.0, -1.0, 1.4, 3.4, 1.4, "primary", rotation=[0, 0, -32]),
            cube(-9.0, -15.6, -1.0, 1.2, 3.2, 1.2, "emissive", rotation=[0, 0, -18]),
            cube(-6.6, -15.0, -1.2, 1.0, 2.6, 1.0, "accent", rotation=[0, 0, 20]),
            cube(3.4, -10.4, -1.0, 1.4, 2.8, 1.4, "secondary"),
            cube(5.8, -13.0, -1.0, 1.4, 3.4, 1.4, "primary", rotation=[0, 0, 32]),
            cube(7.8, -15.6, -1.0, 1.2, 3.2, 1.2, "emissive", rotation=[0, 0, 18]),
            cube(5.6, -15.0, -1.2, 1.0, 2.6, 1.0, "accent", rotation=[0, 0, -20]),
        ])]
    if cid == "spec_phoenix_crest":
        return [bone("root", [
            cube(-1.0, -10.8, -4.6, 2.0, 2.8, 3.2, "primary"),
            cube(-0.8, -13.4, -3.2, 1.6, 3.6, 3.6, "accent", rotation=[-18, 0, 0]),
            cube(-0.6, -15.4, -1.0, 1.2, 3.2, 4.2, "emissive", rotation=[-28, 0, 0]),
            cube(-2.2, -12.0, -2.0, 1.0, 2.4, 3.6, "primary", rotation=[-12, -18, 0]),
            cube(1.2, -12.0, -2.0, 1.0, 2.4, 3.6, "primary", rotation=[-12, 18, 0]),
        ])]
    # spec_cyber_antenna
    return [bone("root", [
        cube(-4.8, -8.2, -1.2, 1.0, 3.4, 2.4, "secondary"),
        cube(3.8, -8.2, -1.2, 1.0, 3.4, 2.4, "secondary"),
        cube(-4.7, -14.0, -0.5, 0.7, 6.2, 0.7, "primary"),
        cube(4.0, -14.0, -0.5, 0.7, 6.2, 0.7, "primary"),
        cube(-5.2, -15.4, -1.0, 1.7, 1.7, 1.7, "emissive"),
        cube(3.5, -15.4, -1.0, 1.7, 1.7, 1.7, "emissive"),
        cube(-5.0, -10.8, 0.0, 1.2, 1.0, 2.4, "accent"),
    ])]


# ---------------------------------------------------------------------------
# Catalog Definition (105 UNIQUE Cosmetics — Exact Category Minimums)
# (id, name, category_key, slot, rarity, p, a, s, pattern, anim, translucent, desc)
# ---------------------------------------------------------------------------

CATALOG_DEFS: List[Tuple[Any, ...]] = [
    # === 3D Hats & Headwear (15) ===
    ("hat_abyss_cap", "Abyss Cap", "hats_headwear", "hat", "common", 0x1E78D8, 0x38BDF8, 0x0F172A, "fabric", "static", False, "Signature Abyss visor cap with glowing emblem."),
    ("hat_propeller", "Propeller Hat", "hats_headwear", "hat", "rare", 0x2196F3, 0xFACC15, 0x475569, "fabric", "spin_top", False, "Retro cap topped with a spinning sky-blade."),
    ("hat_royal_crown", "Royal Crown", "hats_headwear", "hat", "legendary", 0xF59E0B, 0xEF4444, 0x78350F, "metal", "static", False, "Gilded sovereign crown studded with ruby facets."),
    ("hat_grand_crown", "Grand Monarch", "hats_headwear", "hat", "mythic", 0xD97706, 0xFDE047, 0x7F1D1D, "metal", "static", False, "Imperial velvet-lined crown with cross spire."),
    ("hat_plant_sprout", "Leafy Sprout", "hats_headwear", "hat", "rare", 0x22C55E, 0x86EFAC, 0x14532D, "fabric", "sway", False, "Twin swaying garden leaves with dewdrop bud."),
    ("hat_frog_hood", "Frog Hood", "hats_headwear", "hat", "epic", 0x4ADE80, 0xFEF08A, 0x166534, "fabric", "static", False, "Plush amphibious hood with sculpted cheek blushes."),
    ("hat_wizard", "Starlight Hat", "hats_headwear", "hat", "epic", 0x4F46E5, 0xFACC15, 0x1E1B4B, "fabric", "static", False, "Tall crooked arcane hat with star buckle."),
    ("hat_top_hat", "Gentleman Top Hat", "hats_headwear", "hat", "rare", 0x1F2937, 0xF59E0B, 0x090D16, "fabric", "static", False, "Tall velvet stovepipe hat with gilded band."),
    ("hat_pirate_tricorn", "Corsair Tricorn", "hats_headwear", "hat", "epic", 0x2C1E18, 0xF59E0B, 0x160F0B, "fabric", "static", False, "Three-cornered captain hat with glowing plume."),
    ("hat_painter_beret", "Atelier Beret", "hats_headwear", "hat", "common", 0xBE123C, 0xFDA4AF, 0x4C0519, "fabric", "static", False, "Slanted soft wool beret with center stem."),
    ("hat_mushroom_cap", "Toadstool Cap", "hats_headwear", "hat", "epic", 0xDC2626, 0xFEF3C7, 0x7F1D1D, "fabric", "static", False, "Oversized spotted forest mushroom canopy."),
    ("hat_knit_beanie", "Alpine Beanie", "hats_headwear", "hat", "common", 0x0D9488, 0x5EEAD4, 0x134E4A, "fabric", "static", False, "Cuffed winter knit beanie with pom-pom."),
    ("hat_explorer_pith", "Safari Pith Helm", "hats_headwear", "hat", "rare", 0xD6C39A, 0x92400E, 0x5C4033, "wood", "static", False, "Ventilated expedition helmet with chin strap."),
    ("hat_straw_sunhat", "Harvest Sunhat", "hats_headwear", "hat", "common", 0xEAB308, 0xDC2626, 0x854D0E, "wood", "static", False, "Wide woven brim hat with trailing ribbon."),
    ("hat_festive_cone", "Aurora Party Cone", "hats_headwear", "hat", "rare", 0x9333EA, 0x22D3EE, 0xF8FAFC, "fabric", "static", False, "Tiered celebration cone topped with radiant orb."),

    # === 3D Wings (12) ===
    ("wings_celestial", "Celestial Wings", "wings", "wings", "legendary", 0x38BDF8, 0xE0F2FE, 0x0C4A6E, "feather", "wings_flap", False, "Five-tier angelic feathered wings with radiant tips."),
    ("wings_cyber", "Cyber Jet Wings", "wings", "wings", "epic", 0x334155, 0x22D3EE, 0x0F172A, "metal", "wings_flap", False, "Segmented mechanical thruster fins with neon blades."),
    ("wings_dragon", "Shadow Dragon", "wings", "wings", "mythic", 0x1E1B2E, 0xA855F7, 0x09070F, "scale", "wings_flap", False, "Ribbed wyvern membranes with glowing tip talons."),
    ("wings_fairy", "Crystal Fairy", "wings", "wings", "rare", 0xF472B6, 0xBAE6FD, 0x831843, "crystal", "wings_flap", True, "Translucent prism butterfly wings with filigree ribs."),
    ("wings_phoenix_plume", "Phoenix Plumes", "wings", "wings", "mythic", 0xEA580C, 0xFDE047, 0x7C2D12, "feather", "wings_flap", False, "Blazing layered firebird feathers with ember tails."),
    ("wings_crystal_seraph", "Prism Seraph", "wings", "wings", "legendary", 0x06B6D4, 0xC4B5FD, 0x1E293B, "crystal", "wings_flap", True, "Detached floating diamond blades in wing formation."),
    ("wings_steampunk_brass", "Clockwork Brass", "wings", "wings", "epic", 0xB45309, 0xFCD34D, 0x451A03, "metal", "wings_flap", False, "Articulated copper vanes driven by visible gears."),
    ("wings_void_moth", "Astral Moth", "wings", "wings", "legendary", 0x312E81, 0x818CF8, 0x0F0D2E, "fabric", "wings_flap", False, "Velvet nocturnal moth wings with twin eyespots."),
    ("wings_ice_glass", "Glacier Shards", "wings", "wings", "epic", 0x7DD3FC, 0xF0F9FF, 0x0369A1, "crystal", "wings_flap", True, "Shattered permafrost glass plates reflecting light."),
    ("wings_mech_blade", "Valkyrie Blades", "wings", "wings", "mythic", 0x475569, 0x38BDF8, 0x1E293B, "metal", "wings_flap", False, "Swept alloy combat blades locked to a central spine."),
    ("wings_sakura_petal", "Sakura Blossom", "wings", "wings", "rare", 0xF9A8D4, 0xFCE7F3, 0x831843, "feather", "wings_flap", False, "Overlapping soft cherry petal layers with gold hubs."),
    ("wings_shadow_bat", "Nightwing Bat", "wings", "wings", "rare", 0x27272A, 0x52525B, 0x09090B, "scale", "wings_flap", False, "Scalloped leather bat membranes with claw peaks."),

    # === 3D Back Accessories (12) ===
    ("back_backpack", "Explorer Pack", "back_accessories", "back", "common", 0x92400E, 0xF59E0B, 0x451A03, "fabric", "static", False, "Strapped field rucksack with side pouches and roll."),
    ("back_katana", "Twin Katanas", "back_accessories", "back", "legendary", 0x1F2937, 0xE2E8F0, 0x111827, "metal", "static", False, "Crossed forged blades with decorated guards."),
    ("back_jetpack", "Void Jetpack", "back_accessories", "back", "epic", 0x374151, 0x38BDF8, 0x111827, "metal", "float_bob", False, "Twin pressurized turbine pods with glowing thrusters."),
    ("back_kite_shield", "Aegis Kite Shield", "back_accessories", "back", "rare", 0x1D4ED8, 0xFBBF24, 0x1E293B, "metal", "static", False, "Tapered heraldic shield with embossed core boss."),
    ("back_warhammer", "Titan Maul", "back_accessories", "back", "epic", 0x64748B, 0x38BDF8, 0x422006, "metal", "static", False, "Oversized rune-etched warhammer strapped diagonally."),
    ("back_arcane_staff", "Astral Grimoire Staff", "back_accessories", "back", "legendary", 0x4C1D95, 0xC084FC, 0x3B0764, "wood", "static", False, "Crowned channeling staff holding a levitating gem."),
    ("back_quiver_bow", "Ranger Quiver & Bow", "back_accessories", "back", "rare", 0x78350F, 0xA3E635, 0x292524, "wood", "static", False, "Slanted arrow quiver paired with recurve bow frame."),
    ("back_clockwork_pack", "Chrono Gearpack", "back_accessories", "back", "epic", 0xB45309, 0xFDE68A, 0x451A03, "metal", "static", False, "Brass winding backpack featuring exposed cogwheels."),
    ("back_lantern_rack", "Wayfarer Lantern", "back_accessories", "back", "rare", 0x334155, 0xFBBF24, 0x1E293B, "metal", "sway", False, "Timber frame carrying a glowing iron expedition lamp."),
    ("back_frost_greatsword", "Glacier Claymore", "back_accessories", "back", "mythic", 0x0EA5E9, 0xE0F2FE, 0x1E293B, "crystal", "static", False, "Broad crystalline greatsword with fullered ice edge."),
    ("back_turtle_shell", "Bastion Shell", "back_accessories", "back", "common", 0x15803D, 0x84CC16, 0x78350F, "scale", "static", False, "Ridged tortoise carapace pack with banded rim."),
    ("back_crystal_reactor", "Aether Core Pack", "back_accessories", "back", "mythic", 0x1E293B, 0x22D3EE, 0x0F172A, "crystal", "float_bob", False, "Containment harness powering a bright energy core."),

    # === 3D Shoulder Pets (10) ===
    ("pet_star_drone", "Star Drone", "shoulder_pets", "pets", "legendary", 0x1E293B, 0x38BDF8, 0x0F172A, "metal", "pet_idle", False, "Hovering optic scout drone with side stabilizer fins."),
    ("pet_mini_chick", "Mini Chick", "shoulder_pets", "pets", "epic", 0xFACC15, 0xF97316, 0x111827, "fabric", "pet_idle", False, "Chirpy shoulder chick with fluttering tiny wings."),
    ("pet_void_slime", "Void Slime", "shoulder_pets", "pets", "rare", 0x7E22CE, 0xE879F9, 0x3B0764, "crystal", "pet_idle", True, "Translucent cube slime revealing an inner glowing core."),
    ("pet_fox_kit", "Autumn Fox Kit", "shoulder_pets", "pets", "epic", 0xEA580C, 0xFFF7ED, 0x1C1917, "fabric", "pet_idle", False, "Pointy-eared shoulder fox with swishing tipped tail."),
    ("pet_baby_dragon", "Ember Wyrmling", "shoulder_pets", "pets", "mythic", 0x991B1B, 0xF59E0B, 0x450A0A, "scale", "pet_idle", False, "Horned miniature dragon with flapping batlet wings."),
    ("pet_snowy_owl", "Frost Owl", "shoulder_pets", "pets", "rare", 0xF1F5F9, 0xCBD5E1, 0x334155, "feather", "pet_idle", False, "Perched winter owl with amber glowing eyes."),
    ("pet_mini_axolotl", "Coral Axolotl", "shoulder_pets", "pets", "epic", 0xF9A8D4, 0xF43F5E, 0x4C0519, "fabric", "pet_idle", False, "Six-frilled aquatic salamander riding your shoulder."),
    ("pet_red_panda", "Bamboo Panda", "shoulder_pets", "pets", "rare", 0xC2410C, 0xFEF3C7, 0x292524, "fabric", "pet_idle", False, "Fluffy ringed-tail red panda peeking beside you."),
    ("pet_robo_crab", "Mecha Crab", "shoulder_pets", "pets", "common", 0xDC2626, 0xFBBF24, 0x334155, "metal", "pet_idle", False, "Articulated claw-bot companion on four tiny legs."),
    ("pet_ember_gecko", "Cinder Gecko", "shoulder_pets", "pets", "rare", 0xF97316, 0xFDE047, 0x7C2D12, "scale", "pet_idle", False, "Bright spotted lizard clinging with curved tail."),

    # === 3D Masks & Face Accessories (12) ===
    ("face_visor", "Neo Visor", "masks_face", "face", "rare", 0x0EA5E9, 0xBAE6FD, 0x1E293B, "crystal", "static", True, "Wraparound holographic AR visor with side audio pods."),
    ("face_shades", "Pixel Shades", "masks_face", "face", "common", 0x171717, 0x525252, 0x0A0A0A, "metal", "static", False, "Sharp dual-lens shades with specular glint bars."),
    ("face_kitsune_mask", "Kitsune Mask", "masks_face", "face", "epic", 0xF8FAFC, 0xEF4444, 0x334155, "fabric", "static", False, "Porcelain fox festival mask with crimson markings."),
    ("face_plague_beak", "Alchemist Beak", "masks_face", "face", "epic", 0x3F3F46, 0xF59E0B, 0x18181B, "fabric", "static", False, "Curved stitched leather beak mask with amber lenses."),
    ("face_oni_half_mask", "Crimson Oni", "masks_face", "face", "legendary", 0xB91C1C, 0xFDE68A, 0x1F2937, "metal", "static", False, "Sculpted lower jaw demon mask with ivory fangs."),
    ("face_cyber_respirator", "Apex Respirator", "masks_face", "face", "rare", 0x1E293B, 0x22D3EE, 0x0F172A, "metal", "static", False, "Dual-filter half mask with illuminated vent grille."),
    ("face_brass_goggles", "Aviator Goggles", "masks_face", "face", "common", 0xB45309, 0x78350F, 0x292524, "metal", "static", False, "Twin brass flight lenses on a buckled leather band."),
    ("face_monocle_chain", "Grand Monocle", "masks_face", "face", "rare", 0xF59E0B, 0xBAE6FD, 0x78350F, "metal", "static", True, "Single rimmed glass lens with draped gold chain."),
    ("face_masquerade_domino", "Velvet Domino", "masks_face", "face", "rare", 0x6D28D9, 0xFDE047, 0x2E1065, "fabric", "static", False, "Winged ballroom eye mask with gilded crest."),
    ("face_crystal_visor", "Prism Blindfold", "masks_face", "face", "legendary", 0x8B5CF6, 0x67E8F9, 0x1E1B4B, "crystal", "static", True, "Faceted crystal eye guard flaring at the temples."),
    ("face_phantom_scarf", "Shadow Scarf", "masks_face", "face", "epic", 0x1E293B, 0x38BDF8, 0x0F172A, "fabric", "sway", False, "High-collar wrapped scarf with twin trailing tails."),
    ("face_owl_masquerade", "Nocturne Owl Mask", "masks_face", "face", "epic", 0x475569, 0xFBBF24, 0x0F172A, "feather", "static", False, "Feathered owl brow mask with sculpted beak bridge."),

    # === 3D Capes (8) ===
    ("cape_abyss_wave", "Abyss Wave Cape", "capes", "cape", "rare", 0x0F172A, 0x22D3EE, 0x1E293B, "fabric", "cape_billow", False, "Two-segment flowing cloak with cyan wave hem."),
    ("cape_magma", "Magma Core Cape", "capes", "cape", "epic", 0x450A0A, 0xFF6B35, 0x1C1917, "fabric", "cape_billow", False, "Notched obsidian mantle veined with molten seams."),
    ("cape_sakura", "Sakura Dusk", "capes", "cape", "rare", 0x4C1D42, 0xF472B6, 0x2E1065, "fabric", "cape_billow", False, "Flared evening cloak dusted with blossom petals."),
    ("cape_royal_ermine", "Sovereign Mantle", "capes", "cape", "mythic", 0x991B1B, 0xF8FAFC, 0x171717, "fabric", "cape_billow", False, "Broad fur-trimmed imperial cloak with shoulder clasp."),
    ("cape_starlight_cloak", "Starlight Cloak", "capes", "cape", "legendary", 0x1E1B4B, 0xFDE047, 0x0F172A, "fabric", "cape_billow", False, "Wide night-sky cape studded with glowing stars."),
    ("cape_ranger_cloak", "Sylvan Cloak", "capes", "cape", "common", 0x166534, 0xA16207, 0x14532D, "fabric", "cape_billow", False, "Split-tail scout mantle with leather shoulder cowl."),
    ("cape_phantom_tattered", "Wraith Shroud", "capes", "cape", "epic", 0x27272A, 0xA855F7, 0x09090B, "fabric", "cape_billow", False, "Torn spectral ribbons glowing with violet drift."),
    ("cape_gilded_banner", "Heraldic Banner", "capes", "cape", "legendary", 0x1D4ED8, 0xF59E0B, 0x1E293B, "fabric", "cape_billow", False, "Crossbar-hung pennant cape ending in tapered point."),

    # === 3D Auras & Effects (10) ===
    ("fx_frost_orbit", "Frost Sparkles", "auras_effects", "particles", "rare", 0x38BDF8, 0xFFFFFF, 0x0369A1, "crystal", "orbit_spin", True, "Orbiting glacial crystal shards with frost mist."),
    ("fx_sakura_drift", "Sakura Drift", "auras_effects", "particles", "epic", 0xF472B6, 0xFCE7F3, 0x831843, "fabric", "orbit_spin", False, "Swirling 3D cherry petals drifting gently."),
    ("fx_ember_ring", "Ember Sparks", "auras_effects", "particles", "legendary", 0xFF6B35, 0xFDE047, 0x7C2D12, "crystal", "orbit_spin", False, "Elevated blazing halo ring with rising embers."),
    ("fx_arcane_sigil", "Arcane Sigil", "auras_effects", "particles", "mythic", 0x8B5CF6, 0x22D3EE, 0x2E1065, "crystal", "orbit_spin", True, "Rotating octagonal spell circle above the crown."),
    ("fx_aurora_ribbon", "Aurora Ribbon", "auras_effects", "particles", "legendary", 0x14B8A6, 0xA78BFA, 0x0F766E, "crystal", "orbit_spin", True, "Undulating northern-lights band circling the body."),
    ("fx_thunder_orbit", "Storm Bolts", "auras_effects", "particles", "epic", 0xFACC15, 0x38BDF8, 0x1E293B, "crystal", "orbit_spin", False, "Zigzag lightning shards orbiting at shoulder height."),
    ("fx_void_rift_shards", "Void Rift Shards", "auras_effects", "particles", "mythic", 0x6D28D9, 0xE879F9, 0x09090B, "crystal", "orbit_spin", False, "Floating torn-space obelisks humming beside you."),
    ("fx_solar_corona", "Solar Corona", "auras_effects", "particles", "legendary", 0xF59E0B, 0xFEF08A, 0x78350F, "crystal", "orbit_spin", False, "Eight-node radiant starlight crown ring."),
    ("fx_toxic_swirl", "Alchemical Spores", "auras_effects", "particles", "rare", 0x4ADE80, 0xA3E635, 0x14532D, "crystal", "orbit_spin", True, "Rising helical emerald spore cubes."),
    ("fx_crystal_prism", "Prism Pillars", "auras_effects", "particles", "epic", 0x22D3EE, 0xF472B6, 0x1E293B, "crystal", "orbit_spin", True, "Four rotating tilted diamond monoliths."),

    # === 3D Hats/Helmets Fantasy Collection (8) ===
    ("helm_paladin", "Paladin Greathelm", "fantasy_helmets", "helmet", "legendary", 0xCBD5E1, 0xF59E0B, 0x475569, "metal", "static", False, "Full-face crusader helm crowned with tall crest."),
    ("helm_valkyrie", "Valkyrie Winghelm", "fantasy_helmets", "helmet", "mythic", 0xE2E8F0, 0xF59E0B, 0x334155, "metal", "static", False, "Nose-guard helm flanked by sweeping golden wings."),
    ("helm_dragonbone", "Dragonbone Helm", "fantasy_helmets", "helmet", "mythic", 0xE7E5E4, 0xDC2626, 0x44403C, "scale", "static", False, "Carved skull-maw helm with swept back horns."),
    ("helm_lich_diadem", "Lich Spired Crown", "fantasy_helmets", "helmet", "legendary", 0x1E293B, 0x22D3EE, 0x090D16, "metal", "static", False, "Towering iron necromancer spikes and cheek plates."),
    ("helm_astral_astrolabe", "Astrolabe Helm", "fantasy_helmets", "helmet", "mythic", 0x312E81, 0xFDE047, 0x0F172A, "metal", "orbit_spin", False, "Celestial visor enclosed by rotating brass rings."),
    ("helm_samurai_kabuto", "Shogun Kabuto", "fantasy_helmets", "helmet", "epic", 0x991B1B, 0xF59E0B, 0x1C1917, "metal", "static", False, "Layered neck-guard helmet with crescent maedate."),
    ("helm_runic_iron", "Runic Iron Helm", "fantasy_helmets", "helmet", "rare", 0x64748B, 0x38BDF8, 0x1E293B, "metal", "static", False, "Reinforced dwarf-forged iron helm with stub horns."),
    ("helm_solar_sentinel", "Solar Sentinel", "fantasy_helmets", "helmet", "legendary", 0xF59E0B, 0xFEF08A, 0x78350F, "metal", "static", False, "Sunburst crested helm radiating five gold blades."),

    # === 3D Shoulder & Floating Companions (8) ===
    ("comp_paper_lantern", "Spirit Lantern", "companions", "companion", "rare", 0xEF4444, 0xFDE047, 0x450A0A, "fabric", "float_bob", False, "Floating festival paper lantern with hanging tassel."),
    ("comp_arcane_grimoire", "Floating Grimoire", "companions", "companion", "legendary", 0x5B21B6, 0xFDE68A, 0x1E1B4B, "fabric", "float_bob", False, "Open levitating spellbook with glowing rune page."),
    ("comp_crystal_wisp", "Aether Wisp", "companions", "companion", "epic", 0x38BDF8, 0xE0F2FE, 0x0C4A6E, "crystal", "float_bob", True, "Diamond-cut floating wisp ringed by shard halo."),
    ("comp_mini_golem", "Pocket Golem", "companions", "companion", "epic", 0x78716C, 0x22C55E, 0x292524, "metal", "float_bob", False, "Hovering mossy stone sentinel with swinging arms."),
    ("comp_astral_compass", "Astral Compass", "companions", "companion", "legendary", 0xD97706, 0x38BDF8, 0x451A03, "metal", "orbit_spin", False, "Spinning gilded star-compass gimbal orb."),
    ("comp_spirit_jelly", "Moon Jelly", "companions", "companion", "rare", 0xC084FC, 0xE0F2FE, 0x581C87, "crystal", "float_bob", True, "Translucent drifting jellyfish with glowing tendrils."),
    ("comp_clockwork_owlbot", "Clockwork Owlbot", "companions", "companion", "epic", 0xB45309, 0x38BDF8, 0x292524, "metal", "float_bob", False, "Ticking brass automaton owl with twin glowing optics."),
    ("comp_lotus_drone", "Lotus Bloom", "companions", "companion", "rare", 0xF472B6, 0xFEF08A, 0x15803D, "fabric", "float_bob", False, "Levitation lotus flower cradling a warm pearl."),

    # === 3D Special Accessories (10) ===
    ("head_angel_halo", "Angel Halo", "special_accessories", "head", "legendary", 0xFACC15, 0xFFFFFF, 0xB45309, "crystal", "float_bob", False, "Luminous floating ring with winged accent tabs."),
    ("head_void_halo", "Void Ring", "special_accessories", "head", "mythic", 0x7C3AED, 0x22D3EE, 0x1E1B4B, "crystal", "orbit_spin", False, "Broken rotating dark-matter crown above the head."),
    ("head_cat_ears", "Cyber Cat Ears", "special_accessories", "head", "rare", 0x262626, 0x38BDF8, 0x0A0A0A, "metal", "static", False, "Sculpted sleek kitty ears with luminous inner vents."),
    ("head_demon_horns", "Ember Horns", "special_accessories", "head", "epic", 0x991B1B, 0xFF6B35, 0x292524, "scale", "static", False, "Swept segmented horns glowing molten at the tips."),
    ("spec_celestial_laurel", "Celestial Laurel", "special_accessories", "head", "legendary", 0xF59E0B, 0xFDE047, 0x78350F, "metal", "static", False, "Golden champion wreath curving around the temples."),
    ("spec_rune_crown", "Runestone Halo", "special_accessories", "head", "mythic", 0x06B6D4, 0xA855F7, 0x0F172A, "crystal", "orbit_spin", False, "Six carved rune monoliths orbiting above your brow."),
    ("spec_hachimaki", "Ronin Hachimaki", "special_accessories", "head", "common", 0xDC2626, 0xF8FAFC, 0x7F1D1D, "fabric", "sway", False, "Knotted headband with trailing windswept tails."),
    ("spec_crystal_antlers", "Frost Antlers", "special_accessories", "head", "epic", 0x38BDF8, 0xE0F2FE, 0x0C4A6E, "crystal", "static", False, "Branching crystalline stag antlers from both temples."),
    ("spec_phoenix_crest", "Phoenix Crest", "special_accessories", "head", "legendary", 0xEA580C, 0xFDE047, 0x7C2D12, "feather", "sway", False, "Swept triple-plume fire crest rising down the crown."),
    ("spec_cyber_antenna", "Signal Antennae", "special_accessories", "head", "rare", 0x334155, 0x22D3EE, 0x0F172A, "metal", "static", False, "Dual glowing comms antennae anchored to ear pods."),
]

ATTACHMENT_BY_SLOT = {
    "hat": "head",
    "head": "head",
    "face": "head",
    "helmet": "head",
    "wings": "body",
    "back": "body",
    "cape": "body",
    "pets": "shoulder_right",
    "companion": "shoulder_left",
    "particles": "body_orbit",
}

PREVIEW_CAM_BY_SLOT = {
    "hat": {"distance": 2.1, "yaw": 28, "pitch": 18, "targetY": 1.65},
    "head": {"distance": 2.2, "yaw": 24, "pitch": 14, "targetY": 1.72},
    "face": {"distance": 1.9, "yaw": 12, "pitch": 6, "targetY": 1.58},
    "helmet": {"distance": 2.1, "yaw": 24, "pitch": 12, "targetY": 1.62},
    "wings": {"distance": 3.2, "yaw": 152, "pitch": 12, "targetY": 1.15},
    "back": {"distance": 2.8, "yaw": 156, "pitch": 14, "targetY": 1.22},
    "cape": {"distance": 3.0, "yaw": 168, "pitch": 10, "targetY": 1.05},
    "pets": {"distance": 2.4, "yaw": -35, "pitch": 16, "targetY": 1.55},
    "companion": {"distance": 2.4, "yaw": 35, "pitch": 16, "targetY": 1.55},
    "particles": {"distance": 3.3, "yaw": 30, "pitch": 20, "targetY": 1.10},
}


def build_bones(category_key: str, cid: str) -> List[Dict[str, Any]]:
    if category_key == "hats_headwear":
        return build_hat_v2(cid, cube, bone)
    if category_key == "wings":
        return build_wings_v2(cid, cube, bone)
    if category_key == "back_accessories":
        return build_back_v2(cid, cube, bone)
    if category_key == "shoulder_pets":
        return build_pet_v2(cid, cube, bone)
    if category_key == "masks_face":
        return build_face_v2(cid, cube, bone)
    if category_key == "capes":
        return build_cape_v2(cid, cube, bone)
    if category_key == "auras_effects":
        return build_aura_v2(cid, cube, bone)
    if category_key == "fantasy_helmets":
        return build_helmet_v2(cid, cube, bone)
    if category_key == "companions":
        return build_companion_v2(cid, cube, bone)
    return build_special_v2(cid, cube, bone)


def geometry_fingerprint(bones: List[Dict[str, Any]]) -> str:
    """Topology signature ignoring color/texture/name so reskins can never slip past."""
    sig = []
    for b in bones:
        cubes = sorted(
            (
                tuple(c["origin"]),
                tuple(c["size"]),
                tuple(c.get("rotation", [0, 0, 0])),
            )
            for c in b["cubes"]
        )
        sig.append((b["name"], tuple(b["pivot"]), cubes))
    return hashlib.sha256(json.dumps(sig).encode()).hexdigest()[:16]


def main() -> None:
    for d in (MODELS_DIR, TEX_DIR, ANIM_DIR, MAT_DIR, CATALOG_DIR):
        d.mkdir(parents=True, exist_ok=True)

    catalog_entries = []
    seen_ids = set()
    seen_geo = {}
    counts: Dict[str, int] = {}

    for row in CATALOG_DEFS:
        cid, name, cat_key, slot, rarity, p, a, s, pattern, anim_type, translucent, desc = row
        assert cid not in seen_ids, f"Duplicate cosmetic id: {cid}"
        seen_ids.add(cid)
        counts[cat_key] = counts.get(cat_key, 0) + 1

        bones = build_bones(cat_key, cid)
        geo_hash = geometry_fingerprint(bones)
        if geo_hash in seen_geo:
            raise AssertionError(f"Duplicate 3D geometry detected: {cid} matches {seen_geo[geo_hash]} ({geo_hash})")
        seen_geo[geo_hash] = cid

        cube_count = sum(len(b["cubes"]) for b in bones)

        # 1) Bedrock / Blockbench compatible .geo.json
        model_doc = {
            "format_version": "1.12.0",
            "minecraft:geometry": [
                {
                    "description": {
                        "identifier": f"geometry.abyss.{cid}",
                        "texture_width": ATLAS_W,
                        "texture_height": ATLAS_H,
                        "visible_bounds_width": 3,
                        "visible_bounds_height": 3,
                        "visible_bounds_offset": [0, 1.0, 0],
                    },
                    "bones": bones,
                }
            ],
        }
        model_path = MODELS_DIR / f"{cid}.geo.json"
        model_bytes = json.dumps(model_doc, separators=(",", ":")).encode("utf-8")
        model_path.write_bytes(model_bytes)
        model_sha = hashlib.sha256(model_bytes).hexdigest()

        # 2) Procedural 64x64 RGBA PNG texture
        tex_path = TEX_DIR / f"{cid}.png"
        tex_sha, tex_size = paint_cosmetic_texture(tex_path, cid, p, a, s, pattern, translucent)

        # 3) Keyframe animation JSON
        anim_doc = build_animation(cid, anim_type)
        anim_path = ANIM_DIR / f"{cid}.animation.json"
        anim_bytes = json.dumps(anim_doc, separators=(",", ":")).encode("utf-8")
        anim_path.write_bytes(anim_bytes)
        anim_sha = hashlib.sha256(anim_bytes).hexdigest()

        # 4) Material JSON
        mat_doc = {
            "format_version": "1.0.0",
            "id": cid,
            "shaderMode": "translucent" if translucent else "cutout_no_cull",
            "emissiveQuadrant": True,
            "roughness": 0.25 if pattern == "metal" else (0.15 if pattern == "crystal" else 0.78),
            "metallic": 0.85 if pattern == "metal" else 0.05,
            "pattern": pattern,
            "cullBackfaces": False,
            "variants": ["standard", "metallic", "emissive", "matte"],
        }
        mat_path = MAT_DIR / f"{cid}.material.json"
        mat_bytes = json.dumps(mat_doc, separators=(",", ":")).encode("utf-8")
        mat_path.write_bytes(mat_bytes)

        # 5) Catalog entry
        tag = "ANIM" if anim_type != "static" else "3D"
        if rarity == "common" and anim_type == "static":
            tag = "FREE"
        catalog_entries.append({
            "id": cid,
            "name": name,
            "description": desc,
            "category": cat_key,
            "slot": slot,
            "rarity": rarity,
            "tag": tag,
            "free": True,
            "priceCoins": 0,
            "version": "2.0.0",
            "defaultPrimary": f"#{p:06X}",
            "defaultAccent": f"#{a:06X}",
            "defaultSecondary": f"#{s:06X}",
            "supportsTint": True,
            "supportedMaterials": ["standard", "metallic", "emissive", "matte"],
            "supportedAnimations": list(anim_doc["animations"].keys()),
            "animationType": anim_type,
            "attachment": ATTACHMENT_BY_SLOT[slot],
            "pivot": bones[0]["pivot"],
            "previewCamera": PREVIEW_CAM_BY_SLOT[slot],
            "translucent": translucent,
            "particleConfig": {
                "enabled": slot == "particles",
                "maxCount": 6 if slot == "particles" else 0,
                "style": cid if slot == "particles" else "none",
            },
            "assets": {
                "model": f"assets/abyss/models/cosmetics/{cid}.geo.json",
                "texture": f"assets/abyss/textures/cosmetics/{cid}.png",
                "animation": f"assets/abyss/animations/cosmetics/{cid}.animation.json",
                "material": f"assets/abyss/materials/cosmetics/{cid}.material.json",
            },
            "integrity": {
                "modelSha256": model_sha,
                "textureSha256": tex_sha,
                "animationSha256": anim_sha,
                "modelBytes": len(model_bytes),
                "textureBytes": tex_size,
                "cubeCount": cube_count,
                "boneCount": len(bones),
                "geometryHash": geo_hash,
            },
        })

    catalog_doc = {
        "schemaVersion": 1,
        "catalogVersion": "2.0.0",
        "brand": "Abyss Essentials",
        "totalCount": len(catalog_entries),
        "allFree": True,
        "categories": counts,
        "items": catalog_entries,
    }
    catalog_path = CATALOG_DIR / "cosmetics_catalog.json"
    catalog_path.write_text(json.dumps(catalog_doc, indent=2) + "\n", encoding="utf-8")

    print(f"Generated {len(catalog_entries)} unique 3D cosmetics into {ASSET_BASE}")
    for k, v in counts.items():
        print(f"  - {k}: {v}")


if __name__ == "__main__":
    main()
