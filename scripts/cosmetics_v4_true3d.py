#!/usr/bin/env python3
"""
Abyss Essentials — v4.0.0 True 3D Volumetric Minecraft Cosmetics Generator.

100% GENUINE 3D MULTI-CUBE GEOMETRY + SMOOTH NOISE-FREE NATIVE 128x128 PIXEL-ART ATLASES.
- ZERO flat 2D sprite planes / billboards / cutout sheets pretending to be 3D.
  Every single cube across all 105 cosmetics has genuine 3D thickness (min dim >= 0.30).
- ZERO TV-static noise or blurry upscaling. Smooth hue-shifted Minecraft-style shading
  with crisp edge bevels, metallic specular bands, feather barbs, dragon scales, crimson
  velvet, faceted crystal, stitched leather, and glowing emissive cores.
- ZERO Android quality downgrades — full detail and animations stay enabled everywhere.
- Preserves ALL 105 exact existing cosmetic IDs, names, categories, slots, rarities,
  free=true, priceCoins=0, and animation contracts.

Atlas layout (128x128 RGBA, native 1:1):
  [0..63,   0..63]   Primary shaded material swatch
  [64..127, 0..63]   Accent / Highlight shaded material swatch
  [0..63,   64..127] Secondary / Trim / Structural material swatch
  [64..127, 64..127] Emissive core / Glowing eyes / Gems / Rune accents (auto-emissive!)
"""

from __future__ import annotations

import hashlib
import math
import struct
import zlib
from pathlib import Path
from typing import Any, Callable, Dict, List, Tuple

RGBA = Tuple[int, int, int, int]
CLEAR: RGBA = (0, 0, 0, 0)
ATLAS_PX = 128
QUAD_PX = 64
MIN_DIM = 0.30


def hex_rgba(c: int, a: int = 255) -> RGBA:
    return ((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, a)


def clamp_b(v: float) -> int:
    return max(0, min(255, int(round(v))))


def hue_shift(col: RGBA, f: float, warmth: float = 0.0) -> RGBA:
    return (
        clamp_b(col[0] * f + warmth * 16),
        clamp_b(col[1] * f + warmth * 7),
        clamp_b(col[2] * f - warmth * 11),
        col[3],
    )


def mix(a: RGBA, b: RGBA, t: float) -> RGBA:
    t = max(0.0, min(1.0, t))
    return (
        clamp_b(a[0] + (b[0] - a[0]) * t),
        clamp_b(a[1] + (b[1] - a[1]) * t),
        clamp_b(a[2] + (b[2] - a[2]) * t),
        clamp_b(a[3] + (b[3] - a[3]) * t),
    )


def ramp(base_hex: int, alpha: int = 255) -> List[RGBA]:
    """6-step painter-grade Minecraft pixel ramp: [outline, deep, dark, base, light, highlight]."""
    b = hex_rgba(base_hex, alpha)
    return [
        hue_shift(b, 0.38, -0.55),
        hue_shift(b, 0.60, -0.35),
        hue_shift(b, 0.80, -0.18),
        b,
        hue_shift(b, 1.18, 0.25),
        mix(hue_shift(b, 1.32, 0.38), (255, 255, 255, alpha), 0.42),
    ]


class SmoothAtlas:
    """Smooth, noise-free native 128x128 RGBA Minecraft pixel-art material atlas."""

    def __init__(self) -> None:
        self.px: List[RGBA] = [CLEAR] * (ATLAS_PX * ATLAS_PX)

    def set(self, x: int, y: int, c: RGBA) -> None:
        if 0 <= x < ATLAS_PX and 0 <= y < ATLAS_PX:
            self.px[y * ATLAS_PX + x] = c

    def fill_quad(self, ox: int, oy: int, r: List[RGBA], pattern: str) -> None:
        for ly in range(QUAD_PX):
            for lx in range(QUAD_PX):
                tx, ty = lx // 2, ly // 2  # Crisp coherent 32x32 Minecraft texel feel on 64x64 swatch
                edge = tx == 0 or ty == 0 or tx == 31 or ty == 31
                bevel_hi = (tx == 1 or ty == 1) and not edge
                bevel_lo = (tx == 30 or ty == 30) and not edge
                grad = 1.0 - (tx * 0.35 + ty * 0.65) / 31.0

                if edge:
                    col = r[1]
                elif pattern == "metal":
                    sheen = tx + ty
                    if sheen in (15, 16, 17, 36, 37):
                        col = r[5] if sheen in (16, 36) else r[4]
                    elif bevel_hi:
                        col = r[4]
                    elif bevel_lo:
                        col = r[2]
                    else:
                        col = mix(r[2], r[4], grad * 0.88)
                elif pattern == "crystal":
                    facet = (tx - ty + 32) % 14
                    if bevel_hi or facet in (1, 2):
                        col = r[5] if facet == 1 else r[4]
                    elif facet in (11, 12):
                        col = r[2]
                    elif facet == 13:
                        col = r[1]
                    else:
                        col = mix(r[2], r[4], grad)
                elif pattern == "feather":
                    spine = abs(tx - 15.5) < 1.3
                    barb = (ty + abs(tx - 15) // 2) % 5 == 0
                    if spine:
                        col = r[5]
                    elif barb:
                        col = mix(r[2], r[3], 0.35)
                    else:
                        col = mix(r[2], r[4], 0.38 + grad * 0.60)
                elif pattern == "scale":
                    sy = ty // 4
                    sx = (tx + (sy % 2) * 3) % 6
                    if ty % 4 == 3 or sx == 0:
                        col = r[2]
                    elif ty % 4 == 0 and sx in (2, 3):
                        col = r[4]
                    else:
                        col = mix(r[2], r[3], 0.25 + grad * 0.65)
                elif pattern == "wood":
                    plank = ty % 8
                    if plank == 0:
                        col = r[1]
                    elif plank == 1:
                        col = r[4]
                    elif (tx + plank * 3) % 14 == 0:
                        col = r[2]
                    else:
                        col = mix(r[2], r[3], 0.28 + grad * 0.60)
                else:  # Smooth crisp Minecraft fabric / fur / leather / hood / armor
                    seam = (ty in (3, 28) and tx % 4 in (1, 2)) or (tx in (3, 28) and ty % 4 in (1, 2))
                    if bevel_hi:
                        col = r[4]
                    elif bevel_lo:
                        col = r[2]
                    elif seam:
                        col = mix(r[3], r[4], 0.50)
                    else:
                        col = mix(r[2], r[4], 0.30 + grad * 0.56)
                self.set(ox + lx, oy + ly, col)

    def fill_emissive(self, ox: int, oy: int, ar: List[RGBA]) -> None:
        for ly in range(QUAD_PX):
            for lx in range(QUAD_PX):
                d = math.hypot((lx - 31.5) / 31.5, (ly - 31.5) / 31.5)
                if d < 0.28:
                    self.set(ox + lx, oy + ly, (255, 255, 255, 255))
                elif d < 0.56:
                    self.set(ox + lx, oy + ly, ar[5])
                elif d < 0.84:
                    self.set(ox + lx, oy + ly, ar[4])
                else:
                    self.set(ox + lx, oy + ly, ar[3])

    def to_png_bytes(self) -> bytes:
        buf = bytearray(ATLAS_PX * ATLAS_PX * 4)
        for i, (r, g, b, a) in enumerate(self.px):
            o = i * 4
            buf[o] = r
            buf[o + 1] = g
            buf[o + 2] = b
            buf[o + 3] = a
        raw = bytearray()
        stride = ATLAS_PX * 4
        for y in range(ATLAS_PX):
            raw.append(0)
            raw.extend(buf[y * stride:(y + 1) * stride])

        def chunk(tag: bytes, data: bytes) -> bytes:
            return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

        ihdr = struct.pack(">IIBBBBB", ATLAS_PX, ATLAS_PX, 8, 6, 0, 0, 0)
        return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")


def box_uv(region: str, ox: float = 0.0, oy: float = 0.0) -> Dict[str, Any]:
    rx, ry = {
        "primary": (0, 0),
        "accent": (64, 0),
        "secondary": (0, 64),
        "emissive": (64, 64),
    }[region]
    return {
        "north": {"uv": [rx + 4 + ox, ry + 4 + oy], "uv_size": [52, 52]},
        "south": {"uv": [rx + 6 + oy, ry + 6 + ox], "uv_size": [50, 50]},
        "east":  {"uv": [rx + 4 + ox, ry + 4 + oy], "uv_size": [36, 52]},
        "west":  {"uv": [rx + 20 + oy, ry + 4 + ox], "uv_size": [36, 52]},
        "up":    {"uv": [rx + 4 + ox, ry + 4 + oy], "uv_size": [52, 36]},
        "down":  {"uv": [rx + 4 + oy, ry + 20 + ox], "uv_size": [52, 36]},
    }


def c3d(
    x: float, y: float, z: float, w: float, h: float, d: float,
    region: str = "primary", rotation: List[float] | None = None, pivot: List[float] | None = None,
    inflate: float = 0.0,
) -> Dict[str, Any]:
    """Create a strictly volumetric 3D cube (EVERY dimension >= MIN_DIM so NO flat billboards exist!)."""
    w = max(MIN_DIM, w)
    h = max(MIN_DIM, h)
    d = max(MIN_DIM, d)
    jit = abs(int(round(x * 3 + y * 5 + z * 7))) % 4
    obj: Dict[str, Any] = {
        "origin": [round(x, 3), round(y, 3), round(z, 3)],
        "size": [round(w, 3), round(h, 3), round(d, 3)],
        "uv": box_uv(region, jit, jit),
    }
    if inflate != 0.0:
        obj["inflate"] = round(inflate, 3)
    if rotation:
        obj["rotation"] = [round(v, 2) for v in rotation]
        obj["pivot"] = [round(v, 3) for v in (pivot if pivot else [x + w / 2, y + h / 2, z + d / 2])]
    return obj


def _mirror_x(cubes: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """Mirror a left-wing cube list across X=0 into an exact symmetrical right wing."""
    out: List[Dict[str, Any]] = []
    for c in cubes:
        ox, oy, oz = c["origin"]
        sw, sh, sd = c["size"]
        m: Dict[str, Any] = {
            "origin": [round(-(ox + sw), 3), oy, oz],
            "size": [sw, sh, sd],
            "uv": c["uv"],
        }
        if "rotation" in c:
            rx, ry, rz = c["rotation"]
            m["rotation"] = [rx, -ry, -rz]
            px, py, pz = c["pivot"]
            m["pivot"] = [round(-px, 3), py, pz]
        if "inflate" in c:
            m["inflate"] = c["inflate"]
        out.append(m)
    return out


# ---------------------------------------------------------------------------
# TRUE 3D MULTI-LAYER SCULPTED WINGS (12 bespoke silhouettes, ZERO flat planes!)
# ---------------------------------------------------------------------------

def _build_wing_3d(cid: str, bone_fn: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    pv_y, pv_z = 2.6, 2.5
    # Sleek compact shoulder harness tucked cleanly against back (NO boxy brick!)
    clasp = [
        c3d(-1.7, 1.3, 1.9, 3.4, 2.4, 0.9, "secondary"),
        c3d(-0.6, 1.9, 2.65, 1.2, 1.2, 0.42, "emissive" if cid in ("wings_phoenix_plume", "wings_crystal_seraph", "wings_cyber", "wings_void_moth") else "accent"),
    ]
    left: List[Dict[str, Any]] = []

    if cid in ("wings_celestial", "wings_phoenix_plume"):
        gold = cid == "wings_phoenix_plume"
        span_s = 1.08 if gold else 1.0
        # Curved arched 3D shoulder arm rising upward
        left.append(c3d(-5.8 * span_s, -0.4, 2.1, 4.6 * span_s, 1.6, 1.15, "secondary", [0, -10, -28], [-1.5, 2.2, 2.5]))
        left.append(c3d(-10.8 * span_s, -3.2, 2.4, 5.8 * span_s, 1.5, 1.05, "primary", [0, -14, -18], [-5.2 * span_s, -0.8, 2.5]))
        left.append(c3d(-16.2 * span_s, -4.4, 2.75, 6.2 * span_s, 1.3, 0.92, "accent", [0, -16, -6], [-10.5 * span_s, -2.8, 2.6]))
        # Upper covert 3D feather tier (staggered z for rich light & shadow!)
        for i in range(6):
            t = i / 5.0
            fx = -3.8 - i * (2.6 * span_s)
            fy = 0.2 - math.sin(t * math.pi * 0.85) * 4.2
            fw = 2.65 - t * 0.55
            fh = 4.6 + math.sin(t * math.pi) * 2.2
            reg = "accent" if (i in (0, 5) or (gold and i % 2 == 0)) else "primary"
            left.append(c3d(fx - fw, fy, 2.35 + (i % 2) * 0.28, fw, fh, 0.68, reg, [4, -12, 16 + i * 5], [fx, fy, 2.6]))
        # Long dramatic lower sweeping 3D flight feathers fanning gracefully outward
        for i in range(7):
            t = i / 6.0
            fx = -3.4 - i * (2.45 * span_s)
            fy = 3.2 - math.sin(t * math.pi * 0.82) * 5.2
            fw = 2.2 - t * 0.45
            fh = 7.4 - abs(t - 0.55) * 2.8
            reg = "emissive" if (gold and i >= 5) else ("accent" if i >= 4 else "primary")
            left.append(c3d(fx - fw, fy, 2.65 + (i % 2) * 0.26, fw, fh, 0.56, reg, [6, -15, 24 + i * 6], [fx, fy, 2.8]))
        # Detached floating 3D feather tips for airy silhouette (real 3D mini-voxels!)
        for ox, oy, oz in ((-19.2 * span_s, 3.8, 3.3), (-16.8 * span_s, 7.6, 3.1), (-12.8 * span_s, 9.8, 2.9), (-20.8 * span_s, 0.4, 3.5)):
            left.append(c3d(ox, oy, oz, 1.35, 1.0, 0.52, "emissive" if gold else "accent", [0, -14, 28]))

    elif cid in ("wings_dragon", "wings_shadow_bat"):
        is_bat = cid == "wings_shadow_bat"
        sc = 0.92 if is_bat else 1.06
        # Bold curved dark 3D wing arm bone sweeping high above shoulders
        left.append(c3d(-6.2 * sc, -1.6, 2.1, 5.2 * sc, 1.55, 1.25, "secondary", [0, -10, -34], [-1.5, 2.4, 2.5]))
        left.append(c3d(-12.4 * sc, -5.6, 2.45, 7.4 * sc, 1.45, 1.15, "secondary", [0, -14, -14], [-5.8 * sc, -1.8, 2.5]))
        left.append(c3d(-19.2 * sc, -4.6, 2.95, 7.6 * sc, 1.25, 0.98, "secondary", [0, -18, 18], [-12.0 * sc, -5.2, 2.7]))
        # Pointed upper thumb claw at wrist!
        left.append(c3d(-13.2 * sc, -8.2, 2.4, 1.35, 3.1, 0.95, "accent", [8, -12, -22], [-12.2 * sc, -5.6, 2.7]))
        left.append(c3d(-14.0 * sc, -9.8, 2.45, 0.9, 1.8, 0.72, "emissive" if not is_bat else "accent", [8, -12, -28], [-12.8 * sc, -8.0, 2.7]))
        # 4 thick 3D finger bone ribs radiating down & outward
        ribs = [
            (-18.6 * sc, -1.2, 1.1, 10.2, 34),
            (-14.8 * sc, -3.2, 1.1, 12.6, 20),
            (-10.8 * sc, -3.6, 1.15, 13.0, 8),
            (-6.6 * sc,  -1.8, 1.2, 10.4, -6),
        ]
        for rx, ry, rw, rh, rz in ribs:
            left.append(c3d(rx, ry, 2.55, rw, rh, 0.88, "secondary", [4, -14, rz], [rx + 0.5, ry, 2.8]))
        # Vivid scalloped volumetric 3D membrane panels between bones (stepped glowing depth!)
        panels = [
            (-18.2 * sc, -1.8, 4.4, 7.2, 28, "primary"),
            (-14.6 * sc, -3.4, 4.6, 9.2, 15, "accent"),
            (-10.6 * sc, -3.4, 4.8, 9.8, 2,  "primary"),
            (-6.6 * sc,  -1.4, 4.4, 7.8, -10, "accent"),
        ]
        for px, py, pw, ph, rz, reg in panels:
            left.append(c3d(px, py, 2.72, pw, ph, 0.52, reg, [3, -14, rz], [px + pw * 0.5, py, 2.9]))
            # Deeper lower hem trim for sharp scalloped wing silhouette
            left.append(c3d(px + 0.4, py + ph - 1.6, 2.66, pw - 0.8, 1.6, 0.62, "secondary", [3, -14, rz], [px + pw * 0.5, py, 2.9]))
        # Glowing energy spine accent dots on dragon wing
        if not is_bat:
            for gx, gy in ((-12.2 * sc, -4.8), (-16.2 * sc, -4.6), (-8.4 * sc, -2.4)):
                left.append(c3d(gx, gy, 2.45, 1.1, 1.1, 1.0, "emissive"))

    elif cid in ("wings_fairy", "wings_sakura_petal", "wings_void_moth"):
        is_moth = cid == "wings_void_moth"
        is_sakura = cid == "wings_sakura_petal"
        # Tall lush rounded upper 3D lobe (layered multi-depth petals/membranes)
        upper_layers = [
            (-15.4, -5.2, 13.6, 8.2, 0.65, -24, "primary"),
            (-17.8, -3.4, 10.6, 6.2, 0.54, -18, "accent"),
            (-11.4, -6.2, 7.8, 4.8, 0.58, -30, "emissive" if is_moth else "accent"),
        ]
        for ux, uy, uw, uh, ud, rz, reg in upper_layers:
            left.append(c3d(ux, uy, 2.55, uw, uh, ud, reg, [4, -12, rz], [-1.8, 1.8, 2.6]))
        # Lower teardrop 3D lobe
        lower_layers = [
            (-12.6, 3.0, 10.8, 6.6, 0.62, 22, "primary"),
            (-10.2, 6.2, 7.4, 5.2, 0.52, 30, "accent"),
        ]
        for lx, ly, lw, lh, ld, rz, reg in lower_layers:
            left.append(c3d(lx, ly, 2.75, lw, lh, ld, reg, [6, -14, rz], [-2.0, 3.4, 2.8]))
        # Wing frame ribs
        left.append(c3d(-16.2, -3.8, 2.38, 14.8, 0.95, 0.88, "secondary", [0, -12, -24], [-1.6, 2.0, 2.6]))
        left.append(c3d(-11.8, 3.4, 2.48, 10.4, 0.88, 0.82, "secondary", [0, -14, 24], [-1.8, 3.4, 2.7]))
        # Unique signature 3D accents!
        if is_moth:
            # Raised 3D glowing astral eyespot medallion on upper lobe
            left.append(c3d(-11.8, -2.6, 2.28, 3.6, 3.4, 1.15, "secondary", [4, -12, -22], [-1.8, 1.8, 2.6]))
            left.append(c3d(-11.0, -1.8, 2.15, 2.0, 1.8, 1.38, "emissive", [4, -12, -22], [-1.8, 1.8, 2.6]))
            # Swallowtail hind ribbons
            left.append(c3d(-9.6, 9.6, 2.7, 1.4, 4.4, 0.52, "primary", [4, -14, 26]))
            left.append(c3d(-6.8, 10.2, 2.7, 1.2, 3.8, 0.52, "accent", [4, -14, 18]))
        elif is_sakura:
            for fx, fy in ((-15.6, -1.8), (-13.2, 5.4), (-18.4, 2.4), (-10.6, 8.8)):
                left.append(c3d(fx, fy, 2.4, 1.7, 1.2, 0.62, "accent", [0, -12, 20]))
                left.append(c3d(fx + 0.4, fy + 0.3, 2.25, 0.9, 0.6, 0.92, "emissive", [0, -12, 20]))
        else:  # fairy sparkles + vein arches
            for fx, fy in ((-17.2, -5.6), (-18.6, 0.8), (-12.8, 8.6), (-14.4, 4.6)):
                left.append(c3d(fx, fy, 2.4, 1.2, 1.2, 0.62, "emissive", [0, -10, 45]))

    elif cid in ("wings_cyber", "wings_mech_blade", "wings_crystal_seraph", "wings_ice_glass", "wings_steampunk_brass"):
        # Armored / crystalline / brass swept-back 3D blade arrays (distinct proportions & extras per item!)
        cfg = {
            "wings_cyber":           (5, 16.5, 1.15, -18, 20),
            "wings_mech_blade":      (4, 18.2, 1.55, -26, 24),
            "wings_crystal_seraph":  (6, 17.6, 1.35, -30, 16),
            "wings_ice_glass":       (5, 16.8, 1.28, -22, 14),
            "wings_steampunk_brass": (5, 16.0, 1.22, -16, 18),
        }[cid]
        n_blades, max_len, thick, top_ang, yaw_ang = cfg
        # Heavy sculpted root pylon
        left.append(c3d(-4.4, -0.8, 1.95, 3.4, 5.8, 1.55, "secondary", [0, -yaw_ang * 0.5, -14], [-1.5, 2.2, 2.5]))
        if cid == "wings_steampunk_brass":
            # Prominent 3D interlocking brass clockwork cog wheel!
            left.append(c3d(-6.2, -0.6, 2.2, 4.2, 4.2, 1.1, "accent", [0, -12, 22]))
            left.append(c3d(-5.4, 0.2, 2.0, 2.6, 2.6, 1.5, "secondary", [0, -12, 45]))
            left.append(c3d(-4.7, 0.9, 1.85, 1.2, 1.2, 1.8, "emissive"))
        elif cid == "wings_crystal_seraph":
            # Floating golden seraph halo arc above shoulder!
            left.append(c3d(-6.4, -6.2, 2.2, 4.8, 1.0, 0.9, "emissive", [0, -16, -24]))
        for i in range(n_blades):
            t = i / max(1, n_blades - 1)
            blen = max_len - t * 6.2
            by = -2.2 + i * 2.15
            ang = top_ang + i * 11.5
            reg = "emissive" if (cid in ("wings_cyber", "wings_crystal_seraph") and i == 0) else ("accent" if i % 2 == 0 else "primary")
            left.append(c3d(-3.0 - blen, by, 2.35 + (i % 2) * 0.35, blen, thick, 0.72, reg, [4, -yaw_ang, ang], [-3.0, by + thick * 0.5, 2.6]))
            # Sharp outer bevel / energy blade edge
            left.append(c3d(-3.0 - blen * 0.85, by + thick * 0.65, 2.48 + (i % 2) * 0.35, blen * 0.78, 0.45, 0.48, "emissive" if cid in ("wings_cyber", "wings_ice_glass") else "secondary", [4, -yaw_ang, ang], [-3.0, by + thick * 0.5, 2.6]))
            if cid == "wings_ice_glass":
                left.append(c3d(-4.2 - blen, by - 0.6, 2.55, 1.1, 1.1, 0.6, "emissive", [0, -yaw_ang, 45]))

    right = _mirror_x(left)
    return [
        bone_fn("root", clasp, pivot=[0.0, pv_y, pv_z]),
        bone_fn("wing_left", left, pivot=[-1.5, pv_y, pv_z]),
        bone_fn("wing_right", right, pivot=[1.5, pv_y, pv_z]),
    ]


# ---------------------------------------------------------------------------
# TRUE 3D SCULPTED CROWNS, CAP, SPROUT, FROG HOOD, MUSHROOM CAP
# ---------------------------------------------------------------------------

def _build_hat_3d(cid: str, bone_fn: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]] | None:
    if cid == "hat_royal_crown":
        c = [
            # Solid thick 3D gold crown band
            c3d(-4.5, -9.8, -4.5, 9.0, 2.0, 0.9, "primary"),
            c3d(-4.5, -9.8, 3.6, 9.0, 2.0, 0.9, "primary"),
            c3d(-4.5, -9.8, -3.6, 0.9, 2.0, 7.2, "primary"),
            c3d(3.6, -9.8, -3.6, 0.9, 2.0, 7.2, "primary"),
            # Rim bevel trim
            c3d(-4.7, -8.3, -4.7, 9.4, 0.65, 9.4, "secondary"),
            c3d(-4.2, -8.6, -4.2, 8.4, 0.45, 8.4, "secondary"),
        ]
        # 8 tall sculpted individual 3D crown spikes + pearl tips around all 4 sides!
        spikes = [
            (-4.4, -4.4), (0.0, -4.5), (4.4, -4.4),
            (-4.5, 0.0), (4.5, 0.0),
            (-4.4, 4.4), (0.0, 4.5), (4.4, 4.4),
        ]
        for i, (sx, sz) in enumerate(spikes):
            sh = 2.6 if i in (1, 6) else (2.2 if i in (3, 4) else 1.85)
            c.append(c3d(sx - 0.65, -9.8 - sh, sz - 0.65, 1.3, sh + 0.2, 1.3, "primary"))
            c.append(c3d(sx - 0.48, -9.8 - sh - 0.72, sz - 0.48, 0.96, 0.78, 0.96, "accent"))
        # Crisp protruding 3D ruby/emerald/sapphire jewels along all 4 faces!
        for jx in (-2.6, 0.0, 2.6):
            c.append(c3d(jx - 0.55, -9.25, -4.85, 1.1, 1.1, 0.55, "emissive"))
            c.append(c3d(jx - 0.55, -9.25, 4.30, 1.1, 1.1, 0.55, "emissive"))
        for jz in (-2.4, 2.4):
            c.append(c3d(-4.85, -9.25, jz - 0.55, 0.55, 1.1, 1.1, "emissive"))
            c.append(c3d(4.30, -9.25, jz - 0.55, 0.55, 1.1, 1.1, "emissive"))
        return [bone_fn("root", c)]

    if cid == "hat_grand_crown":
        c = [
            # Heavy imperial 3D gold rim band
            c3d(-4.6, -10.1, -4.6, 9.2, 2.3, 0.95, "primary"),
            c3d(-4.6, -10.1, 3.65, 9.2, 2.3, 0.95, "primary"),
            c3d(-4.6, -10.1, -3.65, 0.95, 2.3, 7.3, "primary"),
            c3d(3.65, -10.1, -3.65, 0.95, 2.3, 7.3, "primary"),
            c3d(-4.8, -8.35, -4.8, 9.6, 0.7, 9.6, "accent"),
            # Plush layered crimson velvet 3D cushion peeking out inside gold cage!
            c3d(-3.8, -12.1, -3.8, 7.6, 3.6, 7.6, "secondary"),
            c3d(-3.0, -13.1, -3.0, 6.0, 1.15, 6.0, "secondary"),
            c3d(-2.0, -13.6, -2.0, 4.0, 0.65, 4.0, "secondary"),
            # 4 smooth arched 3D golden cage ribs curving neatly over the velvet dome
            c3d(-0.7, -13.8, -4.45, 1.4, 3.8, 0.85, "primary", [16, 0, 0], [0, -10.1, -4.1]),
            c3d(-0.7, -13.8, 3.60, 1.4, 3.8, 0.85, "primary", [-16, 0, 0], [0, -10.1, 4.1]),
            c3d(-4.45, -13.8, -0.7, 0.85, 3.8, 1.4, "primary", [0, 0, -16], [-4.1, -10.1, 0]),
            c3d(3.60, -13.8, -0.7, 0.85, 3.8, 1.4, "primary", [0, 0, 16], [4.1, -10.1, 0]),
            c3d(-0.7, -14.2, -3.3, 1.4, 0.82, 6.6, "primary"),
            c3d(-3.3, -14.2, -0.7, 6.6, 0.82, 1.4, "primary"),
            # Neat imperial gold orb + tiny top cross finial
            c3d(-1.05, -15.3, -1.05, 2.1, 1.4, 2.1, "accent"),
            c3d(-0.42, -16.8, -0.42, 0.84, 1.65, 0.84, "emissive"),
            c3d(-1.0, -16.25, -0.35, 2.0, 0.6, 0.7, "emissive"),
        ]
        # Corner crown peaks & front/side/back protruding 3D gems
        for sx in (-4.4, 4.4):
            for sz in (-4.4, 4.4):
                c.append(c3d(sx - 0.65, -11.9, sz - 0.65, 1.3, 2.0, 1.3, "accent"))
        for jx in (-2.5, 0.0, 2.5):
            c.append(c3d(jx - 0.55, -9.4, -4.95, 1.1, 1.15, 0.55, "emissive"))
            c.append(c3d(jx - 0.55, -9.4, 4.40, 1.1, 1.15, 0.55, "emissive"))
        return [bone_fn("root", c)]

    if cid == "hat_abyss_cap":
        return [bone_fn("root", [
            # Tall upright sleek 3D baseball cap crown + slight top dome step
            c3d(-4.4, -10.3, -4.4, 8.8, 4.3, 8.8, "primary"),
            c3d(-3.8, -10.7, -3.8, 7.6, 0.55, 7.6, "primary"),
            c3d(-0.65, -11.05, -0.65, 1.3, 0.45, 1.3, "accent"),
            # Swept curved 3D brim with crisp layered lip
            c3d(-4.4, -6.25, -8.3, 8.8, 0.58, 4.1, "primary"),
            c3d(-3.8, -6.12, -8.7, 7.6, 0.42, 0.85, "accent"),
            c3d(-4.45, -6.4, -4.5, 8.9, 0.48, 9.0, "secondary"),
            # Raised 3D original Abyss diamond crest on upright front panel!
            c3d(-1.55, -9.2, -4.72, 3.1, 2.2, 0.42, "secondary"),
            c3d(-0.82, -8.9, -4.92, 1.64, 1.64, 0.42, "accent", [0, 0, 45]),
            c3d(-0.42, -8.5, -5.06, 0.84, 0.84, 0.36, "emissive", [0, 0, 45]),
            # Rear snapback strap
            c3d(-2.0, -6.6, 4.25, 4.0, 0.65, 0.42, "secondary"),
        ])]

    if cid == "hat_plant_sprout":
        return [bone_fn("root", [
            # Compact cute 3D soil mound + gentle curved 3D stem + two multi-segment 3D emerald leaves
            c3d(-1.5, -8.35, -1.5, 3.0, 0.55, 3.0, "secondary"),
            c3d(-0.45, -10.4, -0.45, 0.9, 2.2, 0.9, "secondary"),
            c3d(-0.42, -11.5, -0.42, 0.84, 1.3, 0.84, "primary", [6, 0, 6], [0, -10.3, 0]),
            # Left arched 3D leaf (2 sculpted overlapping thickness layers + tip)
            c3d(-2.8, -11.9, -0.9, 2.5, 0.62, 1.8, "primary", [0, 0, -24], [-0.3, -11.3, 0]),
            c3d(-4.7, -12.6, -0.7, 2.3, 0.52, 1.4, "accent", [0, 0, -10], [-2.5, -11.8, 0]),
            c3d(-5.7, -12.5, -0.45, 1.2, 0.42, 0.9, "accent", [0, 0, 8], [-4.5, -12.3, 0]),
            # Right arched 3D leaf
            c3d(0.3, -11.9, -0.9, 2.5, 0.62, 1.8, "primary", [0, 0, 24], [0.3, -11.3, 0]),
            c3d(2.4, -12.6, -0.7, 2.3, 0.52, 1.4, "accent", [0, 0, 10], [2.5, -11.8, 0]),
            c3d(4.5, -12.5, -0.45, 1.2, 0.42, 0.9, "accent", [0, 0, -8], [4.5, -12.3, 0]),
        ], pivot=[0, -8.2, 0])]

    if cid == "hat_frog_hood":
        return [bone_fn("root", [
            # Smooth vibrant lime 3D hood with cute side ear-flaps + perched glossy frog eyes!
            c3d(-4.5, -8.9, -4.5, 9.0, 3.1, 9.0, "primary"),
            c3d(-4.5, -6.0, 1.4, 9.0, 4.5, 3.1, "primary"),
            c3d(-4.7, -6.4, -1.8, 0.65, 3.6, 3.6, "primary"),
            c3d(4.05, -6.4, -1.8, 0.65, 3.6, 3.6, "primary"),
            # Perched 3D eye domes
            c3d(-4.2, -11.1, -3.2, 2.5, 2.4, 2.5, "primary"),
            c3d(1.7, -11.1, -3.2, 2.5, 2.4, 2.5, "primary"),
            c3d(-3.7, -10.5, -3.45, 1.5, 1.5, 0.48, "secondary"),
            c3d(2.2, -10.5, -3.45, 1.5, 1.5, 0.48, "secondary"),
            c3d(-3.25, -10.1, -3.65, 0.65, 0.65, 0.36, "emissive"),
            c3d(2.65, -10.1, -3.65, 0.65, 0.65, 0.36, "emissive"),
            # Cute 3D rosy blush cheeks + smile
            c3d(-4.7, -7.25, -4.68, 1.45, 0.78, 0.42, "accent"),
            c3d(3.25, -7.25, -4.68, 1.45, 0.78, 0.42, "accent"),
            c3d(-1.2, -6.7, -4.65, 2.4, 0.42, 0.36, "secondary"),
        ])]

    if cid == "hat_mushroom_cap":
        return [bone_fn("root", [
            # Smooth crimson layered 3D dome cap + cream underside gills + 3D raised spots!
            c3d(-4.7, -8.6, -4.7, 9.4, 1.1, 9.4, "secondary"),
            c3d(-6.8, -10.6, -6.8, 13.6, 2.1, 13.6, "primary"),
            c3d(-5.5, -12.4, -5.5, 11.0, 1.9, 11.0, "primary"),
            c3d(-3.3, -13.5, -3.3, 6.6, 1.2, 6.6, "primary"),
            # Crisp raised 3D cream spots on all sides
            c3d(-4.8, -12.1, -5.85, 2.1, 1.5, 0.6, "accent"),
            c3d(2.4, -10.4, -7.05, 2.2, 1.5, 0.6, "accent"),
            c3d(-5.8, -10.8, 4.4, 2.1, 1.5, 2.6, "accent"),
            c3d(2.3, -12.7, 1.8, 2.1, 0.6, 2.1, "accent"),
            c3d(-2.4, -13.75, -1.6, 2.0, 0.55, 2.0, "accent"),
            c3d(5.1, -10.3, -1.5, 1.9, 1.4, 2.2, "accent"),
            c3d(-7.05, -10.2, -1.2, 0.6, 1.5, 2.1, "accent"),
        ])]
    return None


# ---------------------------------------------------------------------------
# TRUE 3D FULL-BODY VOLUMETRIC AURAS (10 bespoke animated 3D shapes!)
# ---------------------------------------------------------------------------

def _build_aura_3d(cid: str, bone_fn: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    cfg = {
        "fx_frost_orbit":      (8, 8.8),
        "fx_sakura_drift":     (9, 9.0),
        "fx_ember_ring":       (10, 8.6),
        "fx_arcane_sigil":     (8, 9.4),
        "fx_aurora_ribbon":    (11, 9.2),
        "fx_thunder_orbit":    (6, 8.9),
        "fx_void_rift_shards": (7, 9.5),
        "fx_solar_corona":     (12, 9.8),
        "fx_toxic_swirl":      (9, 8.4),
        "fx_crystal_prism":    (8, 9.6),
    }
    count, base_r = cfg[cid]
    cubes: List[Dict[str, Any]] = []
    for i in range(count):
        ang = math.radians((360.0 * i) / count + 14.0)
        r = base_r + (i % 2) * 1.1
        cx = math.cos(ang) * r
        cz = math.sin(ang) * r
        cy = -6.8 + ((i * 3) % 10) * 1.65  # Full-body vertical scatter (head -> torso -> legs!)
        yaw = -math.degrees(ang) + 90.0
        pv = [cx, cy, cz]
        if cid in ("fx_crystal_prism", "fx_void_rift_shards"):
            # Tall faceted 3D diamond crystal shard!
            cubes.append(c3d(cx - 0.72, cy - 1.4, cz - 0.72, 1.44, 2.8, 1.44, "primary" if i % 2 else "emissive", [14, yaw, 24], pv))
            cubes.append(c3d(cx - 0.5, cy - 1.9, cz - 0.5, 1.0, 3.8, 1.0, "accent", [14, yaw, 24], pv))
        elif cid == "fx_sakura_drift":
            # Volumetric 3D blossom petal cluster!
            cubes.append(c3d(cx - 1.05, cy - 0.5, cz - 0.35, 2.1, 1.0, 0.7, "primary", [18, yaw, 25], pv))
            cubes.append(c3d(cx - 0.55, cy - 0.9, cz - 0.35, 1.1, 1.8, 0.7, "accent", [18, yaw, 25], pv))
        elif cid == "fx_frost_orbit":
            # 3D 6-point crossed crystalline snowflake!
            cubes.append(c3d(cx - 1.4, cy - 0.35, cz - 0.35, 2.8, 0.7, 0.7, "emissive", [0, yaw, 0], pv))
            cubes.append(c3d(cx - 0.35, cy - 1.4, cz - 0.35, 0.7, 2.8, 0.7, "accent", [0, yaw, 0], pv))
            cubes.append(c3d(cx - 0.85, cy - 0.85, cz - 0.4, 1.7, 1.7, 0.8, "primary", [0, yaw, 45], pv))
        elif cid == "fx_ember_ring":
            # 3D stepped flickering flame tongue!
            cubes.append(c3d(cx - 0.85, cy - 0.8, cz - 0.65, 1.7, 1.6, 1.3, "primary", [0, yaw, 0], pv))
            cubes.append(c3d(cx - 0.55, cy - 1.9, cz - 0.5, 1.1, 1.2, 1.0, "accent", [0, yaw, 8], pv))
            cubes.append(c3d(cx - 0.35, cy - 0.4, cz - 0.72, 0.7, 0.8, 0.5, "emissive", [0, yaw, 0], pv))
        elif cid == "fx_thunder_orbit":
            # 3D stepped zigzag electric lightning bolt!
            cubes.append(c3d(cx - 0.45, cy - 2.2, cz - 0.4, 1.4, 1.5, 0.8, "emissive", [0, yaw, 22], pv))
            cubes.append(c3d(cx - 0.75, cy - 0.9, cz - 0.4, 1.8, 1.2, 0.8, "accent", [0, yaw, -28], pv))
            cubes.append(c3d(cx - 0.45, cy + 0.1, cz - 0.4, 1.1, 1.7, 0.8, "emissive", [0, yaw, 22], pv))
        elif cid in ("fx_solar_corona", "fx_arcane_sigil", "fx_aurora_ribbon"):
            # 3D radiant floating star diamond!
            cubes.append(c3d(cx - 1.25, cy - 0.38, cz - 0.38, 2.5, 0.76, 0.76, "accent", [0, yaw, 0], pv))
            cubes.append(c3d(cx - 0.38, cy - 1.25, cz - 0.38, 0.76, 2.5, 0.76, "accent", [0, yaw, 0], pv))
            cubes.append(c3d(cx - 0.6, cy - 0.6, cz - 0.6, 1.2, 1.2, 1.2, "emissive", [0, yaw, 45], pv))
        else:  # fx_toxic_swirl — glowing 3D alchemical floating orb
            cubes.append(c3d(cx - 0.95, cy - 0.95, cz - 0.95, 1.9, 1.9, 1.9, "primary", [12, yaw, 18], pv))
            cubes.append(c3d(cx - 0.55, cy - 0.55, cz - 1.05, 1.1, 1.1, 0.5, "emissive", [12, yaw, 18], pv))
    return [bone_fn("ring", cubes, pivot=[0, 2.0, 0])]


# ---------------------------------------------------------------------------
# MASTER v4.0.0 BUILDER (ALL 105 EXACT EXISTING COSMETICS!)
# ---------------------------------------------------------------------------

def build_v4_cosmetic(
    cid: str,
    cat_key: str,
    slot: str,
    p_hex: int,
    a_hex: int,
    s_hex: int,
    pattern: str,
    translucent: bool,
    out_tex_path: Path,
    bone_fn: Callable[..., Dict[str, Any]],
) -> Tuple[List[Dict[str, Any]], str, int]:
    """Generate genuine volumetric 3D .geo.json bones + smooth noise-free native 128x128 RGBA PNG."""
    atlas = SmoothAtlas()
    pr = ramp(p_hex, 218 if translucent else 255)
    ar = ramp(a_hex, 232 if translucent else 255)
    sr = ramp(s_hex, 255)

    atlas.fill_quad(0, 0, pr, pattern)
    atlas.fill_quad(64, 0, ar, "metal" if pattern == "crystal" else pattern)
    atlas.fill_quad(0, 64, sr, "fabric" if pattern == "feather" else pattern)
    atlas.fill_emissive(64, 64, ar)

    bones: List[Dict[str, Any]] | None = None

    if cat_key == "wings":
        bones = _build_wing_3d(cid, bone_fn)
    elif cat_key == "hats_headwear":
        bones = _build_hat_3d(cid, bone_fn)
        if bones is None:
            from cosmetics_v2_part1 import build_hat_v2
            bones = build_hat_v2(cid, c3d, bone_fn)
    elif cat_key == "auras_effects":
        bones = _build_aura_3d(cid, bone_fn)
    elif cat_key == "special_accessories" and cid == "head_angel_halo":
        # Sleek crisp thin volumetric 3D golden halo ring floating cleanly above the head
        bones = [bone_fn("root", [
            c3d(-4.0, -13.1, -4.0, 8.0, 0.72, 0.92, "emissive"),
            c3d(-4.0, -13.1, 3.08, 8.0, 0.72, 0.92, "accent"),
            c3d(-4.0, -13.1, -3.08, 0.92, 0.72, 6.16, "primary"),
            c3d(3.08, -13.1, -3.08, 0.92, 0.72, 6.16, "primary"),
            c3d(-2.5, -13.2, -4.12, 2.2, 0.88, 0.36, "emissive"),
            c3d(0.4, -13.2, 3.76, 2.2, 0.88, 0.36, "emissive"),
        ], pivot=[0, -12.8, 0])]
    elif cat_key == "back_accessories":
        from cosmetics_v2_part1 import build_back_v2
        bones = build_back_v2(cid, c3d, bone_fn)
    elif cat_key == "shoulder_pets":
        from cosmetics_v2_part1 import build_pet_v2
        bones = build_pet_v2(cid, c3d, bone_fn)
    elif cat_key == "masks_face":
        from cosmetics_v2_part1 import build_face_v2
        bones = build_face_v2(cid, c3d, bone_fn)
    elif cat_key == "capes":
        from cosmetics_v2_part2 import build_cape_v2
        bones = build_cape_v2(cid, c3d, bone_fn)
    elif cat_key == "fantasy_helmets":
        from cosmetics_v2_part2 import build_helmet_v2
        bones = build_helmet_v2(cid, c3d, bone_fn)
    elif cat_key == "companions":
        from cosmetics_v2_part2 import build_companion_v2
        bones = build_companion_v2(cid, c3d, bone_fn)
    else:
        from cosmetics_v2_part2 import build_special_v2
        bones = build_special_v2(cid, c3d, lambda n, cs, pivot=None, parent=None, rotation=None: bone_fn(n, cs, pivot, parent, rotation))

    # Guarantee every cube in EVERY model meets genuine 3D minimum thickness >= MIN_DIM
    for b in bones:
        for c in b.get("cubes", []):
            sx, sy, sz = c["size"]
            if sx < MIN_DIM or sy < MIN_DIM or sz < MIN_DIM:
                c["size"] = [round(max(MIN_DIM, sx), 3), round(max(MIN_DIM, sy), 3), round(max(MIN_DIM, sz), 3)]

    png_bytes = atlas.to_png_bytes()
    out_tex_path.parent.mkdir(parents=True, exist_ok=True)
    out_tex_path.write_bytes(png_bytes)
    return bones, hashlib.sha256(png_bytes).hexdigest(), len(png_bytes)
