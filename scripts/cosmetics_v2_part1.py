#!/usr/bin/env python3
"""
Abyss Essentials — Premium v2 Individual 3D Model Sculpting (Part 1 of 2: 61/105).

Categories covered:
  - hats_headwear    (15)
  - wings            (12)
  - back_accessories (12)
  - shoulder_pets    (10)
  - masks_face       (12)

Every single cosmetic preserves its exact ID, attachment point, bone animation names,
and silhouette identity while adding multi-layered architectural depth, beveled rims,
ornamental trims, straps/buckles/clasps, articulated joints, and richer proportions.
Designed for Blockbench/Bedrock .geo.json 1.12.0 & Fabric 1.21.4 (PC + Android).
"""

from __future__ import annotations

import math
from typing import Any, Callable, Dict, List


# ---------------------------------------------------------------------------
# Reusable Precision Geometry Primitives (Bedrock pixel space: 1/16 block)
# ---------------------------------------------------------------------------

def ring_cubes(
    cube_fn: Callable[..., Dict[str, Any]],
    cx: float,
    cy: float,
    cz: float,
    rx: float,
    rz: float,
    segments: int,
    thickness: float,
    height: float,
    region: str = "primary",
    alt_region: str | None = None,
    overlap: float = 1.14,
    phase_deg: float = 0.0,
) -> List[Dict[str, Any]]:
    """Build a smooth polygonal 3D torus/ring using oriented chord segments."""
    out: List[Dict[str, Any]] = []
    seg_len = (2.0 * math.pi * max(rx, rz) / max(3, segments)) * overlap
    for i in range(segments):
        ang_deg = phase_deg + (360.0 * i) / segments
        rad = math.radians(ang_deg)
        mx = cx + math.cos(rad) * rx
        mz = cz + math.sin(rad) * rz
        reg = alt_region if (alt_region and i % 2 == 1) else region
        out.append(cube_fn(
            mx - thickness / 2, cy, mz - seg_len / 2,
            thickness, height, seg_len,
            reg,
            rotation=[0.0, -ang_deg, 0.0],
            pivot=[mx, cy + height / 2, mz],
        ))
    return out


def vertical_ring_cubes(
    cube_fn: Callable[..., Dict[str, Any]],
    cx: float,
    cy: float,
    cz: float,
    radius: float,
    segments: int,
    thickness: float,
    depth: float,
    region: str = "accent",
    alt_region: str | None = None,
    axis: str = "z",
) -> List[Dict[str, Any]]:
    """Build a vertical gimbal/frame ring in the XY plane (axis='z') or YZ plane (axis='x')."""
    out: List[Dict[str, Any]] = []
    seg_len = (2.0 * math.pi * radius / max(3, segments)) * 1.16
    for i in range(segments):
        ang_deg = (360.0 * i) / segments
        rad = math.radians(ang_deg)
        reg = alt_region if (alt_region and i % 2 == 1) else region
        if axis == "z":
            mx = cx + math.cos(rad) * radius
            my = cy + math.sin(rad) * radius
            out.append(cube_fn(
                mx - thickness / 2, my - seg_len / 2, cz - depth / 2,
                thickness, seg_len, depth,
                reg, rotation=[0.0, 0.0, ang_deg], pivot=[mx, my, cz],
            ))
        else:
            my = cy + math.sin(rad) * radius
            mz = cz + math.cos(rad) * radius
            out.append(cube_fn(
                cx - depth / 2, my - seg_len / 2, mz - thickness / 2,
                depth, seg_len, thickness,
                reg, rotation=[-ang_deg, 0.0, 0.0], pivot=[cx, my, mz],
            ))
    return out


def bezel_gem(
    cube_fn: Callable[..., Dict[str, Any]],
    cx: float,
    cy: float,
    cz: float,
    w: float,
    h: float,
    d: float,
    frame_reg: str = "accent",
    gem_reg: str = "emissive",
    facing: str = "north",
) -> List[Dict[str, Any]]:
    """Bezel-framed jewel protruding cleanly off a flat face."""
    pad = 0.28
    if facing in ("north", "south"):
        dz = -0.22 if facing == "north" else 0.22
        return [
            cube_fn(cx - w / 2 - pad, cy - h / 2 - pad, cz - d / 2, w + pad * 2, h + pad * 2, d, frame_reg),
            cube_fn(cx - w / 2, cy - h / 2, cz - d / 2 + dz, w, h, d, gem_reg),
        ]
    dx = -0.22 if facing == "west" else 0.22
    return [
        cube_fn(cx - d / 2, cy - h / 2 - pad, cz - w / 2 - pad, d, h + pad * 2, w + pad * 2, frame_reg),
        cube_fn(cx - d / 2 + dx, cy - h / 2, cz - w / 2, d, h, w, gem_reg),
    ]


def shoulder_harness(cube_fn: Callable[..., Dict[str, Any]], strap_reg: str = "secondary", buckle_reg: str = "accent") -> List[Dict[str, Any]]:
    """Tailored front + over-shoulder backpack/cape harness with sternum clasp."""
    return [
        # Over-shoulder arches
        cube_fn(-3.4, -0.35, -2.15, 1.15, 0.55, 4.4, strap_reg),
        cube_fn(2.25, -0.35, -2.15, 1.15, 0.55, 4.4, strap_reg),
        # Front vertical chest straps
        cube_fn(-3.35, 0.2, -2.25, 1.05, 8.2, 0.42, strap_reg),
        cube_fn(2.3, 0.2, -2.25, 1.05, 8.2, 0.42, strap_reg),
        # Under-arm side return straps
        cube_fn(-4.12, 7.6, -2.1, 0.4, 0.9, 4.3, strap_reg),
        cube_fn(3.72, 7.6, -2.1, 0.4, 0.9, 4.3, strap_reg),
        # Sternum cross strap & brass buckle
        cube_fn(-2.35, 3.3, -2.35, 4.7, 0.72, 0.35, strap_reg),
        cube_fn(-0.65, 3.1, -2.48, 1.3, 1.12, 0.42, buckle_reg),
        # Brass adjuster buckles on straps
        cube_fn(-3.48, 5.2, -2.42, 1.3, 0.65, 0.36, buckle_reg),
        cube_fn(2.18, 5.2, -2.42, 1.3, 0.65, 0.36, buckle_reg),
    ]


def mirror_x(cubes: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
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


# ---------------------------------------------------------------------------
# 1. HATS & HEADWEAR (15 individually redesigned)
# ---------------------------------------------------------------------------

def build_hat_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    if cid == "hat_abyss_cap":
        return [bone("root", [
            # Multi-panel contoured crown
            cube(-4.4, -8.6, -4.4, 8.8, 2.7, 8.8, "primary"),
            cube(-4.1, -9.4, -4.1, 8.2, 0.9, 8.2, "primary"),
            cube(-3.2, -9.8, -3.2, 6.4, 0.5, 6.4, "primary"),
            # Contrast side seam ribs & ventilation eyelets
            cube(-4.52, -8.6, -0.35, 0.25, 2.5, 0.7, "accent"),
            cube(4.27, -8.6, -0.35, 0.25, 2.5, 0.7, "accent"),
            cube(-0.35, -9.6, -4.48, 0.7, 3.3, 0.25, "secondary"),
            cube(-0.35, -9.6, 4.22, 0.7, 3.3, 0.25, "secondary"),
            cube(-4.55, -7.8, -2.2, 0.25, 0.55, 0.55, "accent"),
            cube(4.30, -7.8, -2.2, 0.25, 0.55, 0.55, "accent"),
            # Curved layered visor bill + stitched edge trim
            cube(-4.35, -6.2, -7.6, 8.7, 0.65, 3.5, "secondary"),
            cube(-3.9, -6.0, -8.6, 7.8, 0.5, 1.3, "secondary"),
            cube(-3.0, -5.85, -9.15, 6.0, 0.4, 0.8, "accent"),
            cube(-4.48, -6.35, -4.5, 8.96, 0.42, 8.96, "accent"),
            # Back snapback strap & buckle
            cube(-2.2, -6.65, 4.32, 4.4, 0.68, 0.35, "secondary"),
            cube(-0.6, -6.72, 4.5, 1.2, 0.82, 0.32, "accent"),
            # Top button & glowing Abyss crest emblem
            cube(-0.7, -10.1, -0.7, 1.4, 0.55, 1.4, "accent"),
            *bezel_gem(cube, 0.0, -7.6, -4.58, 2.2, 1.35, 0.36, "accent", "emissive", "north"),
            cube(-1.55, -7.75, -4.65, 0.45, 0.45, 0.25, "emissive"),
            cube(1.10, -7.75, -4.65, 0.45, 0.45, 0.25, "emissive"),
        ])]

    if cid == "hat_propeller":
        return [
            bone("root", [
                # Four-panel retro color-blocked beanie crown
                cube(-4.35, -8.6, -4.35, 8.7, 2.6, 8.7, "primary"),
                cube(-3.8, -9.35, -3.8, 7.6, 0.85, 7.6, "accent"),
                cube(-2.6, -9.75, -2.6, 5.2, 0.5, 5.2, "primary"),
                # Front curved brim + accent piping
                cube(-4.25, -6.3, -7.1, 8.5, 0.62, 3.0, "accent"),
                cube(-3.4, -6.12, -7.9, 6.8, 0.48, 1.0, "secondary"),
                # Side ear tabs & snap rivets
                cube(-4.58, -6.8, -1.6, 0.36, 1.3, 3.2, "secondary"),
                cube(4.22, -6.8, -1.6, 0.36, 1.3, 3.2, "secondary"),
                cube(-4.48, -6.45, -4.45, 8.96, 0.42, 8.9, "secondary"),
                # Brass mast collar + shaft + bearing ring
                cube(-1.6, -10.1, -1.6, 3.2, 0.55, 3.2, "secondary"),
                cube(-0.55, -11.4, -0.55, 1.1, 1.5, 1.1, "secondary"),
                cube(-0.95, -10.65, -0.95, 1.9, 0.42, 1.9, "accent"),
                # Back adjust strap
                cube(-2.0, -6.6, 4.3, 4.0, 0.65, 0.35, "secondary"),
                *bezel_gem(cube, 0.0, -7.5, -4.52, 1.2, 0.9, 0.3, "secondary", "emissive", "north"),
            ]),
            bone("spinner", [
                # Aerodynamic pitched propeller blades with glowing tips & spinner cone
                cube(-6.0, -11.55, -0.85, 5.0, 0.4, 1.7, "emissive", rotation=[10, 0, 0], pivot=[-3.5, -11.35, 0]),
                cube(1.0, -11.55, -0.85, 5.0, 0.4, 1.7, "emissive", rotation=[-10, 0, 0], pivot=[3.5, -11.35, 0]),
                cube(-0.85, -11.55, -6.0, 1.7, 0.4, 5.0, "accent", rotation=[0, 0, -10], pivot=[0, -11.35, -3.5]),
                cube(-0.85, -11.55, 1.0, 1.7, 0.4, 5.0, "accent", rotation=[0, 0, 10], pivot=[0, -11.35, 3.5]),
                cube(-6.5, -11.5, -0.55, 0.7, 0.35, 1.1, "primary"),
                cube(5.8, -11.5, -0.55, 0.7, 0.35, 1.1, "primary"),
                cube(-1.15, -11.95, -1.15, 2.3, 0.75, 2.3, "secondary"),
                cube(-0.65, -12.45, -0.65, 1.3, 0.6, 1.3, "emissive"),
            ], pivot=[0, -11.35, 0]),
        ]

    if cid == "hat_royal_crown":
        c: List[Dict[str, Any]] = [
            # Full 360 sculpted velvet liner + double-stepped gold band + engraved lower rim
            cube(-4.2, -9.4, -4.2, 8.4, 1.5, 8.4, "secondary"),
            cube(-4.55, -9.7, -4.55, 9.1, 2.0, 9.1, "primary"),
            cube(-4.72, -8.0, -4.72, 9.44, 0.58, 9.44, "accent"),
            cube(-4.68, -9.85, -4.68, 9.36, 0.42, 9.36, "accent"),
        ]
        # 8 sculpted royal spires around all 4 sides + pearls on tips
        spire_pos = [
            (0.0, -4.55, 2.4, 3.2, 0.0),
            (-4.1, -4.1, 1.8, 2.4, -10.0),
            (4.1, -4.1, 1.8, 2.4, 10.0),
            (-4.55, 0.0, 1.8, 2.6, 0.0),
            (4.55, 0.0, 1.8, 2.6, 0.0),
            (-4.1, 4.1, 1.8, 2.2, -10.0),
            (4.1, 4.1, 1.8, 2.2, 10.0),
            (0.0, 4.55, 2.1, 2.7, 0.0),
        ]
        for sx, sz, sw, sh, rz in spire_pos:
            d = 1.15 if abs(sz) > 4.2 or abs(sx) > 4.2 else 1.25
            w = sw if abs(sz) >= abs(sx) else d
            dp = d if abs(sz) >= abs(sx) else sw
            c.append(cube(sx - w / 2, -9.7 - sh, sz - dp / 2, w, sh + 0.3, dp, "primary", rotation=[0, 0, rz], pivot=[sx, -9.7, sz]))
            c.append(cube(sx - 0.52, -10.3 - sh, sz - 0.52, 1.04, 0.95, 1.04, "emissive"))
        # Bezel-set gemstones on all 4 cardinal sides + side pips
        c += bezel_gem(cube, 0.0, -8.85, -4.75, 1.55, 1.15, 0.42, "accent", "emissive", "north")
        c += bezel_gem(cube, 0.0, -8.85, 4.75, 1.25, 0.95, 0.38, "accent", "emissive", "south")
        c += bezel_gem(cube, -4.75, -8.85, 0.0, 1.25, 0.95, 0.38, "accent", "emissive", "west")
        c += bezel_gem(cube, 4.75, -8.85, 0.0, 1.25, 0.95, 0.38, "accent", "emissive", "east")
        c += [
            cube(-2.9, -9.15, -4.78, 0.72, 0.72, 0.35, "accent"),
            cube(2.18, -9.15, -4.78, 0.72, 0.72, 0.35, "accent"),
        ]
        return [bone("root", c)]

    if cid == "hat_grand_crown":
        c = [
            # Imperial velvet cushioned dome + ermine base fur + ornate double band
            cube(-4.85, -8.1, -4.85, 9.7, 0.8, 9.7, "accent"),
            cube(-4.65, -9.8, -4.65, 9.3, 1.85, 9.3, "primary"),
            cube(-4.78, -9.95, -4.78, 9.56, 0.42, 9.56, "accent"),
            cube(-4.0, -11.6, -4.0, 8.0, 2.0, 8.0, "secondary"),
            cube(-3.3, -12.8, -3.3, 6.6, 1.35, 6.6, "secondary"),
            cube(-2.2, -13.5, -2.2, 4.4, 0.9, 4.4, "secondary"),
            # Crossed royal gold arches cradling the imperial orb cleanly along velvet dome
            cube(-0.58, -14.1, -4.1, 1.16, 4.4, 0.78, "primary", rotation=[10, 0, 0], pivot=[0, -9.8, -3.7]),
            cube(-0.58, -14.1, 3.32, 1.16, 4.4, 0.78, "primary", rotation=[-10, 0, 0], pivot=[0, -9.8, 3.7]),
            cube(-4.1, -14.1, -0.58, 0.78, 4.4, 1.16, "primary", rotation=[0, 0, -10], pivot=[-3.7, -9.8, 0]),
            cube(3.32, -14.1, -0.58, 0.78, 4.4, 1.16, "primary", rotation=[0, 0, 10], pivot=[3.7, -9.8, 0]),
            cube(-0.6, -14.0, -3.6, 1.2, 0.75, 7.2, "primary"),
            cube(-3.6, -14.0, -0.6, 7.2, 0.75, 1.2, "primary"),
            # Imperial fleur-de-lis spires (front, back, sides, corners)
            cube(-4.7, -13.1, -4.7, 2.0, 3.3, 1.5, "primary"),
            cube(2.7, -13.1, -4.7, 2.0, 3.3, 1.5, "primary"),
            cube(-4.7, -12.7, 3.2, 2.0, 2.9, 1.5, "primary"),
            cube(2.7, -12.7, 3.2, 2.0, 2.9, 1.5, "primary"),
            cube(-1.35, -13.9, -4.8, 2.7, 4.1, 1.5, "primary"),
            cube(-1.2, -13.3, 3.3, 2.4, 3.5, 1.5, "primary"),
            # Monde orb + jeweled imperial cross finial
            cube(-1.3, -15.3, -1.3, 2.6, 1.7, 2.6, "primary"),
            cube(-0.52, -17.3, -0.52, 1.04, 2.2, 1.04, "emissive"),
            cube(-1.7, -16.5, -0.42, 3.4, 0.72, 0.84, "emissive"),
            cube(-0.68, -17.6, -0.68, 1.36, 0.55, 1.36, "accent"),
            *bezel_gem(cube, 0.0, -8.9, -4.85, 1.9, 1.25, 0.48, "accent", "emissive", "north"),
            *bezel_gem(cube, 0.0, -8.9, 4.85, 1.4, 1.0, 0.42, "accent", "emissive", "south"),
            *bezel_gem(cube, -4.85, -8.9, 0.0, 1.4, 1.0, 0.42, "accent", "emissive", "west"),
            *bezel_gem(cube, 4.85, -8.9, 0.0, 1.4, 1.0, 0.42, "accent", "emissive", "east"),
        ]
        return [bone("root", c)]

    if cid == "hat_plant_sprout":
        return [bone("root", [
            # Soil mound & mossy collar base
            cube(-1.8, -8.45, -1.8, 3.6, 0.65, 3.6, "secondary"),
            cube(-1.25, -8.9, -1.25, 2.5, 0.6, 2.5, "primary"),
            # Curved articulated stem
            cube(-0.52, -10.8, -0.52, 1.04, 2.3, 1.04, "secondary", rotation=[0, 0, -6], pivot=[0, -8.8, 0]),
            cube(-0.72, -12.6, -0.48, 0.96, 2.0, 0.96, "primary", rotation=[0, 0, 8], pivot=[-0.2, -10.8, 0]),
            # Sculpted left leaf (3 segments + central vein)
            cube(-3.4, -13.0, -1.5, 3.0, 0.72, 3.0, "primary", rotation=[6, 0, -16], pivot=[-0.4, -12.2, 0]),
            cube(-5.4, -13.4, -1.15, 2.2, 0.62, 2.3, "accent", rotation=[6, 0, -24], pivot=[-0.4, -12.2, 0]),
            cube(-6.6, -13.65, -0.65, 1.4, 0.48, 1.3, "emissive", rotation=[6, 0, -30], pivot=[-0.4, -12.2, 0]),
            cube(-4.8, -12.65, -0.2, 4.4, 0.35, 0.4, "secondary", rotation=[6, 0, -20], pivot=[-0.4, -12.2, 0]),
            # Sculpted right leaf (3 segments + central vein)
            cube(0.4, -13.0, -1.5, 3.0, 0.72, 3.0, "primary", rotation=[-6, 0, 16], pivot=[0.4, -12.2, 0]),
            cube(3.2, -13.4, -1.15, 2.2, 0.62, 2.3, "accent", rotation=[-6, 0, 24], pivot=[0.4, -12.2, 0]),
            cube(5.2, -13.65, -0.65, 1.4, 0.48, 1.3, "emissive", rotation=[-6, 0, 30], pivot=[0.4, -12.2, 0]),
            cube(0.4, -12.65, -0.2, 4.4, 0.35, 0.4, "secondary", rotation=[-6, 0, 20], pivot=[0.4, -12.2, 0]),
            # Back baby curl leaf & glowing dewdrop blossom bud
            cube(-0.8, -12.1, 0.4, 1.6, 0.55, 2.1, "accent", rotation=[24, 0, 0], pivot=[0, -12.0, 0.4]),
            cube(-0.65, -13.7, -0.65, 1.3, 1.3, 1.3, "emissive"),
            cube(-0.35, -14.2, -0.35, 0.7, 0.6, 0.7, "accent"),
        ], pivot=[0, -8.2, 0])]

    if cid == "hat_frog_hood":
        return [bone("root", [
            # Plush draped hood shell with back neck cowl & chin flap trim
            cube(-4.65, -8.85, -4.65, 9.3, 3.4, 9.3, "primary"),
            cube(-4.2, -9.4, -4.1, 8.4, 0.7, 8.2, "primary"),
            cube(-4.65, -5.8, 0.6, 9.3, 5.2, 4.05, "primary"),
            cube(-4.8, -6.2, -4.75, 9.6, 0.75, 5.6, "secondary"),
            # Side folded cheek cuffs + drawstrings
            cube(-4.95, -5.2, -3.2, 0.55, 3.6, 4.2, "primary"),
            cube(4.4, -5.2, -3.2, 0.55, 3.6, 4.2, "primary"),
            cube(-4.6, -2.0, -4.3, 0.7, 3.6, 0.7, "accent"),
            cube(3.9, -2.0, -4.3, 0.7, 3.6, 0.7, "accent"),
            cube(-4.8, 1.3, -4.5, 1.1, 0.8, 1.1, "emissive"),
            cube(3.7, 1.3, -4.5, 1.1, 0.8, 1.1, "emissive"),
            # Raised sculpted frog eye stalks (with eyelids, glossy pupils & glint)
            cube(-4.5, -11.6, -3.5, 2.95, 2.95, 3.0, "primary"),
            cube(1.55, -11.6, -3.5, 2.95, 2.95, 3.0, "primary"),
            cube(-4.65, -11.85, -3.65, 3.25, 0.85, 3.25, "secondary"),
            cube(1.4, -11.85, -3.65, 3.25, 0.85, 3.25, "secondary"),
            cube(-3.9, -10.8, -3.82, 1.75, 1.75, 0.45, "emissive"),
            cube(2.15, -10.8, -3.82, 1.75, 1.75, 0.45, "emissive"),
            cube(-3.4, -10.3, -4.02, 0.85, 0.85, 0.3, "secondary"),
            cube(2.65, -10.3, -4.02, 0.85, 0.85, 0.3, "secondary"),
            # Nostrils & rosy blush cheeks + tiny crown accent
            cube(-1.1, -8.1, -4.8, 0.55, 0.45, 0.3, "secondary"),
            cube(0.55, -8.1, -4.8, 0.55, 0.45, 0.3, "secondary"),
            cube(-5.05, -7.2, -4.75, 2.0, 1.1, 0.52, "accent"),
            cube(3.05, -7.2, -4.75, 2.0, 1.1, 0.52, "accent"),
            cube(-1.1, -10.3, -0.6, 2.2, 0.9, 1.2, "accent"),
        ])]

    if cid == "hat_wizard":
        return [bone("root", [
            # Multi-tiered scalloped wide brim
            cube(-6.6, -8.55, -6.6, 13.2, 0.78, 13.2, "primary"),
            cube(-7.4, -8.4, -5.2, 14.8, 0.58, 10.4, "primary"),
            cube(-5.2, -8.4, -7.4, 10.4, 0.58, 14.8, "primary"),
            cube(-6.8, -8.15, -6.8, 13.6, 0.36, 13.6, "secondary"),
            # Twisted leather belt hatband + ornate star buckle
            cube(-4.55, -11.4, -4.55, 9.1, 3.0, 9.1, "primary"),
            cube(-4.78, -9.8, -4.78, 9.56, 1.22, 9.56, "accent"),
            *bezel_gem(cube, 0.0, -9.2, -4.95, 1.8, 1.15, 0.42, "secondary", "emissive", "north"),
            # 5-stage curved crooked spire
            cube(-3.65, -14.2, -3.5, 7.3, 2.9, 7.0, "primary", rotation=[-6, 0, 2], pivot=[0, -11.4, 0]),
            cube(-2.75, -16.8, -2.4, 5.5, 2.7, 5.0, "primary", rotation=[-14, 0, 6], pivot=[0, -14.2, 0]),
            cube(-1.85, -19.0, -0.9, 3.7, 2.4, 3.6, "primary", rotation=[-24, 0, 10], pivot=[0, -16.8, 0.4]),
            cube(-1.1, -20.8, 1.1, 2.2, 2.0, 2.2, "accent", rotation=[-36, 0, 14], pivot=[0, -19.0, 1.4]),
            cube(-0.55, -21.9, 2.8, 1.1, 1.4, 1.1, "primary", rotation=[-44, 0, 16], pivot=[0, -20.8, 2.4]),
            # Hanging glowing crescent star charm off the tip + band star studs
            cube(-0.25, -20.9, 4.1, 0.5, 1.8, 0.5, "accent"),
            cube(-0.75, -19.5, 3.6, 1.5, 1.5, 1.5, "emissive", rotation=[0, 45, 45]),
            cube(3.2, -13.0, -3.2, 1.0, 1.0, 0.5, "emissive", rotation=[0, 0, 45]),
            cube(-4.2, -12.0, 2.8, 0.9, 0.9, 0.5, "emissive", rotation=[0, 0, 45]),
            cube(1.8, -15.6, -2.3, 0.9, 0.9, 0.5, "accent", rotation=[0, 0, 45]),
        ])]

    if cid == "hat_top_hat":
        return [bone("root", [
            # Curled gentleman brim + upturned side wings
            cube(-5.8, -8.45, -6.2, 11.6, 0.72, 12.4, "secondary"),
            cube(-6.6, -8.85, -4.6, 1.3, 0.78, 9.2, "secondary", rotation=[0, 0, -24], pivot=[-5.6, -8.3, 0]),
            cube(5.3, -8.85, -4.6, 1.3, 0.78, 9.2, "secondary", rotation=[0, 0, 24], pivot=[5.6, -8.3, 0]),
            cube(-5.95, -8.1, -6.35, 11.9, 0.35, 12.7, "accent"),
            # Tapered stovepipe cylinder with slight flare crown
            cube(-3.95, -11.8, -3.95, 7.9, 3.45, 7.9, "primary"),
            cube(-4.15, -15.4, -4.15, 8.3, 3.7, 8.3, "primary"),
            cube(-4.4, -15.9, -4.4, 8.8, 0.65, 8.8, "secondary"),
            # Satin ribbon band + ornate buckle + tucked playing card + side feather
            cube(-4.22, -9.95, -4.22, 8.44, 1.55, 8.44, "accent"),
            *bezel_gem(cube, 0.0, -9.2, -4.38, 1.7, 1.25, 0.42, "secondary", "emissive", "north"),
            cube(3.95, -12.6, -1.8, 0.4, 3.2, 2.2, "emissive", rotation=[0, 12, 14], pivot=[4.1, -9.8, -0.7]),
            cube(-4.4, -13.6, 1.0, 0.65, 4.4, 1.8, "accent", rotation=[-22, -10, -14], pivot=[-4.2, -9.6, 1.4]),
            cube(-4.6, -14.8, 2.4, 0.55, 2.4, 1.4, "emissive", rotation=[-32, -10, -18], pivot=[-4.2, -9.6, 1.4]),
        ])]

    if cid == "hat_pirate_tricorn":
        return [bone("root", [
            # Rounded captain skullcap
            cube(-4.35, -9.9, -4.35, 8.7, 2.5, 8.7, "primary"),
            cube(-3.6, -10.5, -3.6, 7.2, 0.75, 7.2, "primary"),
            # Three sharply folded gold-trimmed brim wings
            cube(-6.4, -9.6, -5.8, 12.8, 1.5, 1.6, "secondary", rotation=[16, 0, 0], pivot=[0, -8.4, -5.0]),
            cube(-6.5, -9.85, -6.05, 13.0, 0.42, 1.8, "accent", rotation=[16, 0, 0], pivot=[0, -8.4, -5.0]),
            cube(-6.2, -11.0, -4.4, 1.7, 3.1, 9.4, "secondary", rotation=[0, 0, 22], pivot=[-4.8, -8.2, 0]),
            cube(-6.35, -11.2, -4.5, 1.8, 0.42, 9.6, "accent", rotation=[0, 0, 22], pivot=[-4.8, -8.2, 0]),
            cube(4.5, -11.0, -4.4, 1.7, 3.1, 9.4, "secondary", rotation=[0, 0, -22], pivot=[4.8, -8.2, 0]),
            cube(4.55, -11.2, -4.5, 1.8, 0.42, 9.6, "accent", rotation=[0, 0, -22], pivot=[4.8, -8.2, 0]),
            cube(-6.0, -9.9, 3.9, 12.0, 2.2, 1.55, "secondary", rotation=[-14, 0, 0], pivot=[0, -8.4, 4.6]),
            cube(-6.1, -10.1, 3.8, 12.2, 0.42, 1.75, "accent", rotation=[-14, 0, 0], pivot=[0, -8.4, 4.6]),
            # Sculpted front skull crest + crossed brass bones
            cube(-1.1, -10.4, -6.2, 2.2, 1.6, 0.68, "emissive"),
            cube(-0.7, -8.9, -6.15, 1.4, 0.6, 0.55, "emissive"),
            cube(-1.9, -9.6, -6.0, 3.8, 0.45, 0.45, "accent", rotation=[0, 0, 22]),
            cube(-1.9, -9.6, -6.0, 3.8, 0.45, 0.45, "accent", rotation=[0, 0, -22]),
            # Sweeping multi-segment captain plume feather
            cube(-3.9, -11.8, 1.6, 1.2, 3.6, 2.6, "accent", rotation=[-18, 22, -16], pivot=[-3.4, -9.2, 2.4]),
            cube(-4.2, -13.4, 3.4, 1.0, 2.8, 2.8, "emissive", rotation=[-28, 24, -20], pivot=[-3.4, -9.2, 2.4]),
            cube(-4.4, -14.2, 5.4, 0.8, 1.8, 2.2, "emissive", rotation=[-38, 26, -24], pivot=[-3.4, -9.2, 2.4]),
        ])]

    if cid == "hat_painter_beret":
        return [bone("root", [
            # Fitted velvet headband + stitched welt
            cube(-4.45, -8.75, -4.45, 8.9, 1.15, 8.9, "secondary"),
            cube(-4.65, -8.95, -4.65, 9.3, 0.42, 9.3, "accent"),
            # Layered slanted sculpted wool crown
            cube(-5.5, -10.5, -5.25, 11.0, 1.75, 10.5, "primary", rotation=[0, 0, 9], pivot=[0, -8.9, 0]),
            cube(-4.8, -11.55, -4.6, 9.6, 1.2, 9.2, "primary", rotation=[0, 0, 9], pivot=[0, -8.9, 0]),
            cube(-3.3, -12.15, -3.2, 6.6, 0.72, 6.4, "accent", rotation=[0, 0, 9], pivot=[0, -8.9, 0]),
            # Curved center wool stem tail
            cube(-0.65, -12.9, -0.65, 1.3, 1.0, 1.3, "secondary", rotation=[0, 0, 9], pivot=[0, -8.9, 0]),
            cube(-0.5, -13.2, -0.2, 1.0, 0.55, 1.1, "secondary", rotation=[18, 0, 16], pivot=[0, -12.5, 0]),
            # Atelier enamel brooch pin + paint-brush accent tucked on side
            *bezel_gem(cube, -2.1, -9.75, -5.45, 1.4, 1.0, 0.38, "accent", "emissive", "north"),
            cube(4.2, -10.5, -2.0, 0.48, 0.48, 6.2, "secondary", rotation=[18, -14, 0], pivot=[4.4, -9.6, 0.6]),
            cube(4.1, -10.6, -3.0, 0.68, 0.68, 1.2, "accent", rotation=[18, -14, 0], pivot=[4.4, -9.6, 0.6]),
            cube(4.05, -10.65, -4.0, 0.78, 0.78, 1.1, "emissive", rotation=[18, -14, 0], pivot=[4.4, -9.6, 0.6]),
            # Side contrast seam pip
            cube(-5.6, -10.1, -0.4, 0.35, 1.0, 0.8, "accent", rotation=[0, 0, 9], pivot=[0, -8.9, 0]),
        ])]

    if cid == "hat_mushroom_cap":
        return [bone("root", [
            # Cream fluted under-gills + collared rim
            cube(-4.8, -8.75, -4.8, 9.6, 1.35, 9.6, "secondary"),
            cube(-6.0, -9.4, -6.0, 12.0, 0.75, 12.0, "accent"),
            # Sculpted dome canopy (4 smooth tiers)
            cube(-7.0, -10.9, -7.0, 14.0, 1.65, 14.0, "primary"),
            cube(-6.2, -12.4, -6.2, 12.4, 1.7, 12.4, "primary"),
            cube(-4.8, -13.6, -4.8, 9.6, 1.4, 9.6, "primary"),
            cube(-2.7, -14.4, -2.7, 5.4, 1.0, 5.4, "primary"),
            # Raised 3D cream spots all around 360 degrees
            cube(-4.8, -12.3, -6.65, 2.2, 1.8, 0.65, "accent"),
            cube(2.3, -10.8, -7.35, 2.4, 1.9, 0.65, "accent"),
            cube(-6.6, -11.3, 4.1, 2.3, 1.8, 2.7, "accent"),
            cube(4.4, -12.2, 3.0, 2.2, 1.7, 2.2, "accent"),
            cube(-7.35, -10.6, -2.4, 0.65, 1.6, 2.4, "accent"),
            cube(6.7, -10.7, -1.8, 0.65, 1.6, 2.2, "accent"),
            cube(-1.8, -14.65, -1.8, 2.1, 0.52, 2.1, "accent"),
            cube(2.4, -13.8, 1.8, 1.8, 0.52, 1.8, "emissive"),
            # Hanging bioluminescent spore drops beneath the brim
            cube(-5.4, -9.2, -5.4, 0.6, 1.1, 0.6, "emissive"),
            cube(4.8, -9.2, -4.6, 0.6, 0.9, 0.6, "emissive"),
            cube(-4.4, -9.2, 4.8, 0.6, 1.0, 0.6, "emissive"),
            cube(5.0, -9.2, 4.4, 0.6, 0.85, 0.6, "emissive"),
        ])]

    if cid == "hat_knit_beanie":
        c = [
            # Ribbed folded cuff with vertical knit ridges around front/sides/back
            cube(-4.6, -8.35, -4.6, 9.2, 2.25, 9.2, "accent"),
            cube(-4.4, -10.6, -4.4, 8.8, 2.4, 8.8, "primary"),
            cube(-3.75, -11.8, -3.75, 7.5, 1.4, 7.5, "primary"),
            cube(-2.7, -12.45, -2.7, 5.4, 0.8, 5.4, "primary"),
            # Fluffy multi-cluster pom-pom on top
            cube(-1.55, -14.6, -1.55, 3.1, 2.4, 3.1, "accent"),
            cube(-1.85, -14.1, -1.0, 3.7, 1.4, 2.0, "accent"),
            cube(-1.0, -14.1, -1.85, 2.0, 1.4, 3.7, "accent"),
            cube(-0.85, -14.9, -0.85, 1.7, 0.55, 1.7, "emissive"),
            # Woven leather front tag patch & brass corner pins
            cube(-1.6, -8.0, -4.88, 3.2, 1.5, 0.42, "secondary"),
            cube(-1.45, -7.85, -4.96, 0.4, 0.4, 0.25, "accent"),
            cube(1.05, -7.85, -4.96, 0.4, 0.4, 0.25, "accent"),
        ]
        # Ribbed knit ridges across cuff
        for rx in (-3.6, -2.1, 2.1, 3.6):
            c.append(cube(rx - 0.35, -8.45, -4.78, 0.7, 2.35, 0.32, "primary"))
            c.append(cube(rx - 0.35, -8.45, 4.46, 0.7, 2.35, 0.32, "primary"))
        return [bone("root", c)]

    if cid == "hat_explorer_pith":
        return [bone("root", [
            # Stepped safari brim with front peak & rear neck flap
            cube(-6.0, -8.45, -6.2, 12.0, 0.8, 12.4, "primary"),
            cube(-5.0, -8.25, -7.4, 10.0, 0.62, 1.6, "primary"),
            cube(-5.0, -8.1, 5.8, 10.0, 0.62, 1.5, "primary"),
            cube(-6.15, -8.02, -6.35, 12.3, 0.32, 12.7, "secondary"),
            # Domed ventilated helmet shell
            cube(-4.5, -11.2, -4.5, 9.0, 2.9, 9.0, "primary"),
            cube(-3.55, -12.35, -3.55, 7.1, 1.3, 7.1, "primary"),
            cube(-2.0, -12.9, -2.0, 4.0, 0.75, 4.0, "primary"),
            # Top brass vent cap & cross seam
            cube(-1.05, -13.35, -1.05, 2.1, 0.68, 2.1, "accent"),
            cube(-0.5, -13.7, -0.5, 1.0, 0.45, 1.0, "secondary"),
            # Pleated leather hatband + expedition emblem & side compass
            cube(-4.68, -9.35, -4.68, 9.36, 1.05, 9.36, "secondary"),
            *bezel_gem(cube, 0.0, -8.85, -4.85, 1.5, 0.95, 0.38, "accent", "emissive", "north"),
            cube(-4.92, -9.35, -1.8, 0.52, 1.3, 2.4, "accent"),
            cube(-5.05, -9.05, -1.3, 0.32, 0.7, 1.4, "emissive"),
            # Side chin-strap rivets & dangling leather straps
            cube(4.42, -9.35, -1.2, 0.5, 1.05, 2.4, "accent"),
            cube(-4.72, -8.0, -0.5, 0.42, 4.8, 0.65, "secondary"),
            cube(4.30, -8.0, -0.5, 0.42, 4.8, 0.65, "secondary"),
        ])]

    if cid == "hat_straw_sunhat":
        return [bone("root", [
            # Wide layered woven sunbrim (octagonal silhouette)
            cube(-7.4, -8.2, -7.4, 14.8, 0.68, 14.8, "primary"),
            cube(-8.8, -8.02, -4.6, 17.6, 0.52, 9.2, "primary"),
            cube(-4.6, -8.02, -8.8, 9.2, 0.52, 17.6, "primary"),
            cube(-7.6, -7.85, -7.6, 15.2, 0.28, 15.2, "secondary"),
            # Rounded woven crown
            cube(-4.25, -11.0, -4.25, 8.5, 2.9, 8.5, "primary"),
            cube(-3.65, -11.55, -3.65, 7.3, 0.7, 7.3, "primary"),
            # Silk ribbon band + side bow + trailing tails
            cube(-4.45, -9.4, -4.45, 8.9, 1.25, 8.9, "accent"),
            cube(4.15, -9.65, -1.4, 0.9, 1.65, 2.8, "accent", rotation=[0, 12, 0]),
            cube(4.35, -9.2, -0.6, 0.75, 0.9, 1.2, "emissive"),
            cube(4.3, -9.4, 1.2, 1.6, 0.9, 4.8, "accent", rotation=[-10, 16, 0], pivot=[4.5, -9.0, 1.2]),
            cube(3.7, -9.1, 4.8, 1.5, 3.0, 0.58, "accent", rotation=[14, 12, 0], pivot=[4.4, -8.9, 4.8]),
            cube(4.9, -9.1, 4.2, 1.3, 2.4, 0.58, "secondary", rotation=[20, 18, 0], pivot=[5.2, -8.9, 4.2]),
            # Woven sunflower rosette pin on front-left brim
            cube(-4.1, -9.5, -4.65, 1.8, 1.6, 0.58, "accent"),
            cube(-3.55, -9.05, -4.85, 0.75, 0.75, 0.36, "emissive"),
        ])]

    # hat_festive_cone
    return [bone("root", [
        # Ruffled collar rim & angled chin cord
        cube(-4.65, -8.35, -4.65, 9.3, 0.7, 9.3, "secondary"),
        cube(-4.85, -8.0, -4.85, 9.7, 0.42, 9.7, "accent"),
        # 6 tapered celebratory tiers + festive spiral pips
        cube(-4.1, -10.0, -4.1, 8.2, 1.8, 8.2, "primary"),
        cube(-3.4, -11.8, -3.4, 6.8, 1.9, 6.8, "accent"),
        cube(-2.7, -13.6, -2.7, 5.4, 1.9, 5.4, "primary"),
        cube(-2.0, -15.3, -2.0, 4.0, 1.8, 4.0, "accent"),
        cube(-1.3, -16.9, -1.3, 2.6, 1.7, 2.6, "primary"),
        cube(-0.7, -18.2, -0.7, 1.4, 1.4, 1.4, "accent"),
        # Radiant star orb topper + floating sparkle ring
        cube(-1.35, -19.8, -1.35, 2.7, 1.9, 2.7, "emissive"),
        cube(-1.95, -19.2, -0.5, 3.9, 0.7, 1.0, "emissive"),
        cube(-0.5, -19.2, -1.95, 1.0, 0.7, 3.9, "emissive"),
        # Raised confetti star buttons spiraling around the cone
        cube(-4.28, -9.5, -2.0, 0.4, 0.75, 0.75, "emissive"),
        cube(2.0, -11.4, -3.58, 0.75, 0.75, 0.4, "emissive"),
        cube(2.8, -13.2, 0.2, 0.4, 0.75, 0.75, "emissive"),
        cube(-1.4, -14.8, 2.05, 0.75, 0.75, 0.4, "emissive"),
        cube(-4.45, -7.8, -0.5, 0.38, 4.6, 0.38, "accent"),
        cube(4.08, -7.8, -0.5, 0.38, 4.6, 0.38, "accent"),
    ])]


# ---------------------------------------------------------------------------
# 2. WINGS (12 individually sculpted with harness, leading arm, & 3-tier layers)
# ---------------------------------------------------------------------------

def _back_clasp(cube: Callable[..., Dict[str, Any]], reg_base: str = "secondary", reg_trim: str = "accent", reg_gem: str = "emissive") -> List[Dict[str, Any]]:
    return [
        cube(-2.8, -1.4, -0.6, 5.6, 3.8, 1.5, reg_base),
        cube(-3.2, -0.8, -0.75, 6.4, 2.2, 1.1, reg_trim),
        *bezel_gem(cube, 0.0, 0.3, 0.95, 1.5, 1.6, 0.48, reg_trim, reg_gem, "south"),
    ]


def build_wings_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    pv_y, pv_z = 2.4, 2.5
    if cid == "wings_celestial":
        left = [
            # Arched golden shoulder arm
            cube(-5.8, -2.2, -0.4, 6.0, 1.85, 1.6, "accent", rotation=[0, 0, -14], pivot=[0, -0.5, 0]),
            cube(-10.8, -3.1, -0.2, 5.4, 1.45, 1.35, "accent", rotation=[0, 0, 8], pivot=[-5.8, -2.2, 0]),
            cube(-14.6, -2.6, 0.0, 4.2, 1.15, 1.1, "emissive", rotation=[0, 0, 22], pivot=[-10.8, -2.6, 0]),
            # Tier 1: Long layered primary flight feathers (staggered Z-depth!)
            cube(-20.4, -1.0, 0.25, 10.6, 2.1, 0.72, "primary", rotation=[0, 0, -8], pivot=[-10.0, 0.0, 0.5]),
            cube(-19.2, 1.2, 0.38, 11.4, 2.05, 0.72, "accent", rotation=[0, 0, -2], pivot=[-8.0, 2.0, 0.5]),
            cube(-17.4, 3.3, 0.48, 10.8, 2.05, 0.68, "primary", rotation=[0, 0, 5], pivot=[-7.0, 4.0, 0.5]),
            cube(-15.0, 5.4, 0.55, 9.6, 2.0, 0.65, "accent", rotation=[0, 0, 12], pivot=[-6.0, 6.0, 0.5]),
            cube(-12.2, 7.4, 0.62, 8.2, 1.9, 0.62, "primary", rotation=[0, 0, 19], pivot=[-4.5, 8.0, 0.5]),
            cube(-9.4, 9.1, 0.68, 6.6, 1.85, 0.58, "emissive", rotation=[0, 0, 26], pivot=[-3.2, 9.6, 0.5]),
            # Tier 2: Raised secondary feather mantle
            cube(-11.4, -0.5, -0.1, 9.6, 2.2, 0.65, "accent", rotation=[0, 0, -6]),
            cube(-9.8, 1.8, -0.02, 8.4, 2.2, 0.62, "primary", rotation=[0, 0, 4]),
            cube(-7.8, 4.1, 0.06, 6.8, 2.1, 0.58, "accent", rotation=[0, 0, 14]),
            # Glowing wingtip feather quill accents
            cube(-21.8, -0.6, 0.28, 2.2, 1.25, 0.5, "emissive", rotation=[0, 0, -14]),
            cube(-20.6, 1.6, 0.4, 2.0, 1.2, 0.48, "emissive", rotation=[0, 0, -6]),
        ]
    elif cid == "wings_cyber":
        left = [
            # Heavy articulated thruster housing + glowing intake core
            cube(-5.4, -1.8, -0.55, 5.6, 6.8, 2.35, "secondary"),
            cube(-5.9, -0.8, 0.2, 1.1, 4.8, 1.4, "accent"),
            cube(-4.2, 0.6, -0.75, 2.6, 2.4, 0.65, "emissive"),
            # Swept armored wing spar
            cube(-15.6, -1.2, 0.0, 10.6, 1.8, 1.3, "primary", rotation=[0, 0, -10], pivot=[-5.0, -0.5, 0.5]),
            cube(-18.2, -2.0, 0.1, 3.2, 1.35, 1.0, "accent", rotation=[0, 0, -20], pivot=[-15.2, -1.2, 0.5]),
            # Floating holographic energy feather blades (4 parallel arrays)
            cube(-18.6, 1.3, 0.35, 12.6, 1.15, 0.65, "emissive", rotation=[0, 0, -14]),
            cube(-17.4, 2.9, 0.42, 11.4, 0.95, 0.6, "primary", rotation=[0, 0, -16]),
            cube(-15.2, 4.5, 0.48, 9.6, 1.05, 0.6, "emissive", rotation=[0, 0, -19]),
            cube(-12.6, 6.2, 0.52, 7.6, 0.95, 0.55, "accent", rotation=[0, 0, -23]),
            cube(-9.8, 7.7, 0.55, 5.4, 0.85, 0.52, "emissive", rotation=[0, 0, -26]),
            # Dual vectored thruster nozzles beneath housing
            cube(-8.2, -3.4, 0.15, 2.6, 2.0, 1.6, "secondary"),
            cube(-7.9, -4.1, 0.38, 2.0, 0.85, 1.15, "emissive"),
            cube(-4.8, 4.8, 0.25, 2.2, 1.8, 1.4, "accent"),
        ]
    elif cid == "wings_dragon":
        left = [
            # Muscular shoulder root & jointed upper wing arm
            cube(-6.4, -1.4, -0.45, 6.6, 2.2, 1.65, "secondary", rotation=[0, 0, -14], pivot=[0, -0.4, 0]),
            cube(-13.4, -3.4, -0.25, 7.6, 1.8, 1.45, "secondary", rotation=[0, 0, -4], pivot=[-6.4, -1.4, 0]),
            cube(-19.4, -2.8, -0.1, 6.6, 1.4, 1.2, "secondary", rotation=[0, 0, 16], pivot=[-13.4, -3.0, 0]),
            # Carpal apex claw horn & tip spike
            cube(-14.2, -5.6, -0.2, 1.8, 2.5, 1.4, "accent", rotation=[0, 0, -22]),
            cube(-14.7, -7.2, -0.05, 1.1, 1.9, 1.0, "emissive", rotation=[0, 0, -30]),
            cube(-21.2, -3.9, 0.0, 2.2, 1.6, 1.0, "emissive", rotation=[0, 0, 24]),
            # Multi-panel dragon leather membranes (layered Z)
            cube(-18.6, -1.6, 0.32, 11.4, 6.2, 0.45, "primary", rotation=[0, 0, 6]),
            cube(-12.2, -1.2, 0.36, 10.6, 7.4, 0.48, "primary"),
            cube(-16.0, 4.4, 0.34, 8.2, 3.8, 0.42, "accent", rotation=[0, 0, 12]),
            cube(-8.2, 5.8, 0.38, 6.2, 3.6, 0.42, "accent", rotation=[0, 0, -6]),
            # Articulated finger bone ribs fanning across the membrane
            cube(-17.8, -1.8, -0.05, 1.1, 9.6, 0.95, "secondary", rotation=[0, 0, 16]),
            cube(-12.6, -2.2, -0.05, 1.05, 11.2, 0.95, "secondary", rotation=[0, 0, 6]),
            cube(-7.6, -1.0, -0.05, 1.0, 10.0, 0.9, "secondary", rotation=[0, 0, -6]),
            # Glowing membrane rune spines
            cube(-15.0, 1.4, 0.12, 0.75, 4.6, 0.45, "emissive", rotation=[0, 0, 12]),
            cube(-9.9, 1.8, 0.12, 0.75, 5.2, 0.45, "emissive", rotation=[0, 0, 2]),
        ]
    elif cid == "wings_fairy":
        left = [
            # Delicate gilded upper & lower gossamer veins
            cube(-13.6, -2.4, 0.28, 13.2, 5.8, 0.34, "primary", rotation=[0, 0, -8], pivot=[0, 0, 0.4]),
            cube(-16.0, -3.4, 0.3, 4.8, 4.2, 0.3, "accent", rotation=[0, 0, -20], pivot=[-11.8, -1.6, 0.4]),
            cube(-11.4, 3.0, 0.28, 9.8, 5.4, 0.34, "accent", rotation=[0, 0, 10], pivot=[-2.0, 3.5, 0.4]),
            cube(-8.2, 7.2, 0.3, 5.4, 3.6, 0.3, "primary", rotation=[0, 0, 18], pivot=[-2.8, 7.0, 0.4]),
            # Filigree outline ribs
            cube(-14.2, -3.0, 0.12, 14.0, 0.52, 0.52, "secondary", rotation=[0, 0, -10]),
            cube(-13.6, 2.8, 0.12, 12.6, 0.46, 0.48, "secondary", rotation=[0, 0, 4]),
            cube(-15.8, -2.4, 0.12, 0.65, 5.0, 0.52, "secondary", rotation=[0, 0, -16]),
            cube(-11.2, 3.2, 0.12, 0.55, 5.2, 0.46, "secondary", rotation=[0, 0, 16]),
            # Translucent sparkling eyespots & dust nodes
            cube(-10.8, -1.2, 0.05, 3.8, 2.8, 0.52, "emissive"),
            cube(-6.6, -0.2, 0.08, 2.4, 1.8, 0.48, "emissive"),
            cube(-7.4, 4.4, 0.08, 3.0, 2.4, 0.48, "emissive"),
            cube(-4.8, 7.6, 0.1, 1.8, 1.5, 0.45, "emissive"),
        ]
    elif cid == "wings_phoenix_plume":
        left = [
            # Golden shoulder collar bone
            cube(-5.8, -3.2, -0.35, 6.0, 2.0, 1.55, "accent", rotation=[0, 0, -16], pivot=[0, -1.2, 0]),
            cube(-11.0, -4.1, -0.2, 5.8, 1.6, 1.25, "emissive", rotation=[0, 0, -4], pivot=[-5.8, -3.2, 0]),
            # Blazing tiered sweeping fire plumes (7 sculpted feathers + flame tips!)
            cube(-17.8, -3.4, 0.18, 14.0, 2.1, 0.72, "emissive", rotation=[0, 0, -16]),
            cube(-21.0, -1.4, 0.28, 17.6, 2.15, 0.72, "primary", rotation=[0, 0, -8]),
            cube(-19.2, 1.0, 0.36, 16.4, 2.2, 0.7, "accent", rotation=[0, 0, 2]),
            cube(-16.4, 3.4, 0.42, 14.0, 2.2, 0.68, "emissive", rotation=[0, 0, 10]),
            cube(-13.4, 5.8, 0.48, 11.2, 2.3, 0.64, "primary", rotation=[0, 0, 18]),
            cube(-10.2, 8.2, 0.52, 8.2, 2.6, 0.6, "accent", rotation=[0, 0, 26]),
            cube(-7.4, 10.2, 0.56, 5.4, 2.8, 0.55, "emissive", rotation=[0, 0, 32]),
            # Upper covert fire crest
            cube(-12.2, -1.6, -0.1, 9.6, 2.2, 0.6, "accent", rotation=[0, 0, -10]),
            cube(-10.0, 0.8, -0.02, 8.0, 2.1, 0.58, "emissive", rotation=[0, 0, 4]),
            # Floating curling ember tail ribbons
            cube(-23.0, -2.5, 0.24, 3.4, 1.15, 0.5, "emissive", rotation=[0, 0, -22]),
            cube(-22.2, -0.3, 0.3, 2.8, 1.05, 0.48, "accent", rotation=[0, 0, -12]),
        ]
    elif cid == "wings_crystal_seraph":
        left = [
            # Ornate metal spinal pylon anchor
            cube(-4.4, -2.2, -0.35, 4.4, 4.6, 1.85, "secondary"),
            cube(-3.6, -1.4, 0.9, 2.8, 3.0, 0.6, "accent"),
            # 6 detached levitating faceted diamond-crystal wing blades + glowing spines
            cube(-13.4, -4.6, 0.18, 8.8, 1.65, 0.85, "emissive", rotation=[0, 0, -24]),
            cube(-17.4, -2.0, 0.28, 12.2, 1.8, 0.92, "accent", rotation=[0, 0, -12]),
            cube(-19.8, 0.9, 0.36, 13.6, 1.85, 0.92, "primary", rotation=[0, 0, 0]),
            cube(-17.6, 3.9, 0.42, 11.8, 1.75, 0.85, "emissive", rotation=[0, 0, 11]),
            cube(-14.4, 6.7, 0.46, 9.4, 1.6, 0.8, "accent", rotation=[0, 0, 21]),
            cube(-10.8, 9.2, 0.5, 6.8, 1.45, 0.72, "primary", rotation=[0, 0, 30]),
            # Floating diamond prism shards hovering along blade cores
            cube(-15.2, -5.1, 0.1, 1.6, 1.6, 1.2, "emissive", rotation=[0, 0, 45]),
            cube(-20.4, 0.8, 0.3, 1.8, 1.8, 1.2, "emissive", rotation=[0, 0, 45]),
            cube(-11.4, 9.4, 0.4, 1.5, 1.5, 1.1, "emissive", rotation=[0, 0, 45]),
            cube(-7.0, 1.2, 0.0, 1.2, 5.2, 0.7, "accent", rotation=[0, 0, -8]),
        ]
    elif cid == "wings_steampunk_brass":
        left = [
            # Riveted brass boiler housing & steam pipe
            cube(-5.2, -1.8, -0.45, 5.4, 5.6, 2.2, "secondary"),
            cube(-5.6, -2.5, 0.2, 1.6, 2.0, 1.6, "accent"),
            cube(-4.2, -0.6, 1.2, 2.8, 2.8, 0.75, "emissive"),
            # Layered articulated brass cogwheel assembly
            *vertical_ring_cubes(cube, -7.8, 0.8, -0.25, 2.6, 8, 0.68, 0.65, "accent", "primary", "z"),
            cube(-8.5, 0.1, -0.45, 1.4, 1.4, 1.0, "emissive"),
            # Telescoping copper vanes + diagonal piston rod
            cube(-15.6, -2.4, 0.18, 10.6, 1.7, 0.95, "primary", rotation=[0, 0, -14]),
            cube(-17.8, -0.3, 0.28, 12.2, 1.55, 0.85, "accent", rotation=[0, 0, -5]),
            cube(-16.4, 1.8, 0.36, 11.2, 1.5, 0.8, "secondary", rotation=[0, 0, 5]),
            cube(-14.0, 3.9, 0.42, 9.4, 1.45, 0.75, "primary", rotation=[0, 0, 14]),
            cube(-11.2, 5.8, 0.46, 7.2, 1.35, 0.7, "accent", rotation=[0, 0, 22]),
            cube(-12.6, -3.5, 0.05, 8.2, 0.68, 0.68, "secondary", rotation=[0, 0, 28]),
        ]
    elif cid == "wings_void_moth":
        left = [
            # Plush velvet moth thorax attachment + golden arc vein
            cube(-5.8, -1.6, -0.2, 6.0, 3.0, 1.3, "secondary"),
            cube(-17.0, -4.0, 0.22, 16.4, 7.4, 0.48, "primary", rotation=[0, 0, -10]),
            cube(-19.2, -5.0, 0.26, 4.4, 4.8, 0.45, "accent", rotation=[0, 0, -22]),
            # Hindwing with elegant swallowtail streamers
            cube(-13.2, 3.2, 0.26, 11.2, 6.8, 0.48, "secondary", rotation=[0, 0, 8]),
            cube(-10.4, 9.2, 0.28, 2.2, 5.4, 0.42, "accent", rotation=[0, 0, -14]),
            cube(-7.4, 9.0, 0.28, 1.8, 4.0, 0.42, "primary", rotation=[0, 0, 10]),
            # Layered concentric glowing celestial eyespots
            cube(-12.4, -2.0, -0.02, 5.0, 4.4, 0.62, "secondary"),
            cube(-11.6, -1.2, -0.14, 3.4, 2.8, 0.48, "emissive"),
            cube(-10.6, -0.25, -0.24, 1.4, 1.0, 0.35, "accent"),
            cube(-8.2, 5.8, -0.02, 3.2, 2.6, 0.56, "emissive"),
            cube(-7.5, 6.4, -0.12, 1.8, 1.4, 0.38, "accent"),
            # Delicate leading-edge bone trim
            cube(-16.8, -4.2, 0.05, 16.0, 0.65, 0.58, "accent", rotation=[0, 0, -10]),
            cube(-13.6, 3.0, 0.08, 12.2, 0.5, 0.52, "emissive", rotation=[0, 0, 6]),
        ]
    elif cid == "wings_ice_glass":
        left = [
            # Frost-crystal spine collar + base shards
            cube(-5.2, -2.0, -0.25, 5.4, 3.4, 1.35, "secondary"),
            cube(-17.8, -2.2, 0.22, 16.2, 2.8, 0.52, "primary", rotation=[0, 0, -12]),
            cube(-20.4, 0.6, 0.32, 15.2, 2.1, 0.48, "accent", rotation=[0, 0, -4]),
            cube(-16.8, 3.4, 0.38, 12.8, 2.2, 0.46, "emissive", rotation=[0, 0, 8]),
            cube(-13.0, 6.2, 0.42, 9.6, 2.6, 0.44, "primary", rotation=[0, 0, 18]),
            cube(-9.6, 8.8, 0.46, 6.6, 2.8, 0.4, "emissive", rotation=[0, 0, 26]),
            # Jagged hanging icicle blades & beveled frost spikes
            cube(-15.6, -4.8, 0.14, 1.8, 3.4, 0.6, "emissive", rotation=[0, 0, -24]),
            cube(-12.0, -4.4, 0.18, 1.5, 2.8, 0.55, "accent", rotation=[0, 0, -16]),
            cube(-18.6, 2.4, 0.3, 1.6, 3.8, 0.48, "emissive", rotation=[0, 0, 14]),
            cube(-14.2, 5.6, 0.34, 1.4, 3.6, 0.46, "accent", rotation=[0, 0, 22]),
            cube(-9.2, 1.0, 0.1, 1.1, 5.8, 0.55, "accent", rotation=[0, 0, -6]),
            cube(-13.8, -0.6, 0.12, 1.0, 4.8, 0.5, "primary", rotation=[0, 0, 8]),
        ]
    elif cid == "wings_mech_blade":
        left = [
            # Armored titanium vertebra hub + glowing reactor seam
            cube(-4.4, -1.6, -0.5, 4.6, 5.2, 2.35, "secondary"),
            cube(-3.8, -0.4, 1.25, 2.4, 2.8, 0.68, "emissive"),
            # Swept interlocking valkyrie alloy blades (5 tapered razor fins!)
            cube(-19.2, -3.6, 0.18, 15.2, 1.45, 0.72, "accent", rotation=[0, 0, -18]),
            cube(-21.6, -0.8, 0.28, 17.6, 1.55, 0.72, "primary", rotation=[0, 0, -8]),
            cube(-19.4, 2.0, 0.34, 15.2, 1.5, 0.68, "emissive", rotation=[0, 0, 2]),
            cube(-16.2, 4.8, 0.4, 12.2, 1.45, 0.65, "accent", rotation=[0, 0, 14]),
            cube(-12.6, 7.6, 0.44, 8.8, 1.35, 0.62, "primary", rotation=[0, 0, 24]),
            # Vertical armor lock ribs & plasma edge vents
            cube(-10.4, -2.8, -0.1, 2.6, 9.8, 1.15, "secondary", rotation=[0, 0, -4]),
            cube(-9.6, -1.8, 0.85, 1.0, 7.6, 0.45, "emissive", rotation=[0, 0, -4]),
            cube(-14.6, -1.4, -0.05, 1.6, 5.6, 0.95, "secondary", rotation=[0, 0, -8]),
            cube(-21.8, -1.2, 0.25, 1.4, 2.2, 0.52, "emissive", rotation=[0, 0, -32]),
        ]
    elif cid == "wings_sakura_petal":
        left = [
            # Gilded cherry-branch collar rib
            cube(-6.4, -3.4, -0.1, 6.6, 1.8, 0.95, "secondary", rotation=[0, 0, -16]),
            cube(-11.4, -3.8, 0.0, 5.4, 1.2, 0.8, "accent", rotation=[0, 0, 4]),
            # Overlapping fan of 6 softly layered curved blossom petals
            cube(-14.8, -2.8, 0.16, 13.8, 3.2, 0.46, "primary", rotation=[0, 0, -14]),
            cube(-17.4, 0.2, 0.26, 14.2, 3.0, 0.46, "accent", rotation=[0, 0, -2]),
            cube(-15.2, 3.0, 0.34, 12.2, 2.9, 0.44, "primary", rotation=[0, 0, 10]),
            cube(-12.0, 5.6, 0.4, 9.6, 2.8, 0.42, "emissive", rotation=[0, 0, 20]),
            cube(-8.8, 7.8, 0.45, 6.8, 2.8, 0.4, "accent", rotation=[0, 0, 28]),
            # Small detached falling petal accents near tips + gold floral boss
            cube(-19.0, -1.8, 0.22, 2.2, 1.4, 0.4, "emissive", rotation=[0, 0, -26]),
            cube(-18.6, 2.4, 0.32, 2.0, 1.3, 0.38, "primary", rotation=[0, 0, 12]),
            cube(-5.8, -0.8, -0.2, 2.2, 2.2, 0.72, "accent", rotation=[0, 0, 45]),
            cube(-5.2, -0.2, -0.32, 1.0, 1.0, 0.5, "emissive"),
        ]
    else:  # wings_shadow_bat
        left = [
            # Muscular upper bone arm + thumb hook claw
            cube(-7.4, -1.6, -0.2, 7.6, 1.5, 1.25, "secondary", rotation=[0, 0, -18], pivot=[0, -0.4, 0]),
            cube(-14.6, -3.4, -0.1, 7.6, 1.25, 1.1, "secondary", rotation=[0, 0, -4], pivot=[-7.4, -1.6, 0]),
            cube(-19.4, -2.4, 0.0, 5.2, 1.1, 0.95, "secondary", rotation=[0, 0, 18], pivot=[-14.6, -3.2, 0]),
            cube(-15.0, -5.6, -0.05, 1.3, 2.4, 1.0, "emissive", rotation=[0, 0, -20]),
            cube(-20.4, -3.4, 0.05, 1.4, 1.8, 0.85, "accent", rotation=[0, 0, 26]),
            # Scalloped multi-panel dark leather bat membrane
            cube(-18.8, -1.4, 0.25, 11.4, 5.4, 0.42, "primary"),
            cube(-12.6, -1.0, 0.28, 11.0, 5.8, 0.44, "primary"),
            cube(-14.4, 3.8, 0.26, 4.2, 3.4, 0.42, "accent", rotation=[0, 0, 14]),
            cube(-10.2, 4.4, 0.26, 3.6, 5.2, 0.42, "accent", rotation=[0, 0, 6]),
            cube(-5.8, 4.4, 0.26, 2.8, 4.0, 0.42, "accent", rotation=[0, 0, -4]),
            # Bony wing phalange struts
            cube(-17.4, -1.6, -0.02, 0.85, 8.6, 0.78, "secondary", rotation=[0, 0, 14]),
            cube(-12.2, -1.8, -0.02, 0.85, 10.6, 0.78, "secondary", rotation=[0, 0, 4]),
            cube(-7.0, -0.8, -0.02, 0.8, 9.2, 0.75, "secondary", rotation=[0, 0, -6]),
        ]

    # Keep the center spine clasp on a static root bone so it stays locked to the player's back while wings flap!
    clasp = _back_clasp(cube, "secondary", "accent", "emissive")
    return [
        bone("root", clasp, pivot=[0.0, pv_y, pv_z]),
        bone("wing_left", left, pivot=[-2.0, pv_y, pv_z]),
        bone("wing_right", mirror_x(left), pivot=[2.0, pv_y, pv_z]),
    ]


# ---------------------------------------------------------------------------
# 3. BACK ACCESSORIES (12 individually redesigned)
# ---------------------------------------------------------------------------

def build_back_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    if cid == "back_backpack":
        return [bone("root", [
            # Main rucksack body + reinforced padded bottom boot
            cube(-3.7, 1.3, 2.0, 7.4, 8.7, 3.8, "primary"),
            cube(-3.9, 8.0, 1.85, 7.8, 2.2, 4.2, "secondary"),
            # Overlapping curved top storm flap + leather trim + dual cinch straps
            cube(-3.95, 1.0, 1.9, 7.9, 2.1, 4.3, "primary"),
            cube(-4.02, 2.75, 5.82, 8.04, 0.55, 0.5, "accent"),
            cube(-2.5, 1.0, 5.85, 0.85, 4.2, 0.42, "secondary"),
            cube(1.65, 1.0, 5.85, 0.85, 4.2, 0.42, "secondary"),
            cube(-2.65, 4.6, 5.95, 1.15, 0.9, 0.38, "accent"),
            cube(1.5, 4.6, 5.95, 1.15, 0.9, 0.38, "accent"),
            # Front zippered utility pocket + brass badge & loop
            cube(-2.85, 5.0, 5.5, 5.7, 3.2, 1.35, "accent"),
            cube(-2.55, 5.55, 6.65, 5.1, 0.42, 0.32, "secondary"),
            *bezel_gem(cube, 0.0, 6.85, 6.85, 1.6, 1.05, 0.38, "secondary", "emissive", "south"),
            # Side utility pouches + rolled bottle holder
            cube(-5.05, 3.8, 2.4, 1.5, 4.5, 2.8, "secondary"),
            cube(-5.2, 4.4, 2.6, 0.4, 0.75, 2.4, "accent"),
            cube(3.55, 4.1, 2.4, 1.5, 4.2, 2.8, "secondary"),
            cube(3.7, 3.2, 2.8, 1.2, 1.2, 1.2, "emissive"),  # canteen cap
            # Top rolled bedroll with twin leather buckle straps
            cube(-3.6, -0.35, 2.25, 7.2, 1.5, 2.9, "accent"),
            cube(-3.75, -0.25, 2.1, 0.65, 1.7, 3.2, "secondary"),
            cube(3.1, -0.25, 2.1, 0.65, 1.7, 3.2, "secondary"),
            cube(-2.2, -0.45, 2.12, 0.75, 1.7, 3.2, "secondary"),
            cube(1.45, -0.45, 2.12, 0.75, 1.7, 3.2, "secondary"),
            # Hanging mini expedition lantern hook + full shoulder harness
            cube(-4.8, 8.6, 3.2, 0.9, 1.6, 0.9, "emissive"),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    if cid == "back_katana":
        c: List[Dict[str, Any]] = []
        for s in (-1, 1):
            pv = [0.0, 5.5, 2.9]
            rot = [0.0, 0.0, s * 40.0]
            c += [
                # Lacquered saya scabbard + brass kojiri tip cap + middle band
                cube(-0.82, -2.6, 2.45, 1.64, 17.6, 0.92, "secondary", rotation=rot, pivot=pv),
                cube(-0.92, 13.8, 2.38, 1.84, 1.4, 1.06, "accent", rotation=rot, pivot=pv),
                cube(-0.9, 4.2, 2.36, 1.8, 1.2, 1.1, "accent", rotation=rot, pivot=pv),
                cube(-0.9, -2.4, 2.36, 1.8, 0.85, 1.1, "accent", rotation=rot, pivot=pv),
                # Ornate circular tsuba handguard + habaki collar
                cube(-1.85, -3.5, 2.18, 3.7, 0.85, 1.45, "accent", rotation=rot, pivot=pv),
                cube(-1.4, -3.7, 2.08, 2.8, 0.45, 1.65, "emissive", rotation=rot, pivot=pv),
                # Diamond-wrapped tsuka handle + kashira pommel cap
                cube(-0.62, -8.2, 2.52, 1.24, 4.8, 0.78, "primary", rotation=rot, pivot=pv),
                cube(-0.72, -6.9, 2.44, 1.44, 0.55, 0.94, "accent", rotation=rot, pivot=pv),
                cube(-0.72, -5.3, 2.44, 1.44, 0.55, 0.94, "accent", rotation=rot, pivot=pv),
                cube(-0.8, -8.9, 2.4, 1.6, 0.85, 1.02, "emissive", rotation=rot, pivot=pv),
            ]
        c += [
            # Center X-mount clasp plate + draped sageo cord tassel
            cube(-2.0, 3.8, 2.08, 4.0, 3.2, 0.9, "accent"),
            *bezel_gem(cube, 0.0, 5.4, 3.05, 1.4, 1.4, 0.4, "secondary", "emissive", "south"),
            *shoulder_harness(cube, "secondary", "accent"),
        ]
        return [bone("root", c)]

    if cid == "back_jetpack":
        return [bone("root", [
            # Dual pressurized cylindrical-style fuel canisters with armor bands
            cube(-4.1, 1.4, 2.0, 3.5, 8.5, 3.6, "primary"),
            cube(0.6, 1.4, 2.0, 3.5, 8.5, 3.6, "primary"),
            cube(-4.28, 3.0, 1.85, 3.86, 0.85, 3.9, "secondary"),
            cube(0.42, 3.0, 1.85, 3.86, 0.85, 3.9, "secondary"),
            cube(-4.28, 7.2, 1.85, 3.86, 0.85, 3.9, "secondary"),
            cube(0.42, 7.2, 1.85, 3.86, 0.85, 3.9, "secondary"),
            # Rounded top pressure domes + glowing gauge strips
            cube(-3.65, 0.45, 2.35, 2.6, 1.15, 2.9, "accent"),
            cube(1.05, 0.45, 2.35, 2.6, 1.15, 2.9, "accent"),
            cube(-2.85, 4.4, 5.52, 1.0, 2.3, 0.42, "emissive"),
            cube(1.85, 4.4, 5.52, 1.0, 2.3, 0.42, "emissive"),
            # Center reactor spine & cross manifold pipe
            cube(-1.1, 2.6, 2.3, 2.2, 6.2, 2.5, "secondary"),
            *bezel_gem(cube, 0.0, 5.4, 4.85, 1.4, 2.0, 0.45, "accent", "emissive", "south"),
            cube(-1.0, 1.8, 3.0, 2.0, 0.75, 1.4, "accent"),
            # Flared thruster bells & glowing plasma exhaust cores
            cube(-3.8, 9.8, 2.2, 2.9, 1.5, 3.0, "secondary"),
            cube(0.9, 9.8, 2.2, 2.9, 1.5, 3.0, "secondary"),
            cube(-3.45, 11.1, 2.55, 2.2, 0.9, 2.3, "emissive"),
            cube(1.25, 11.1, 2.55, 2.2, 0.9, 2.3, "emissive"),
            # Swept angled stabilizer winglets + exhaust tips
            cube(-5.8, 2.8, 2.8, 1.85, 5.4, 1.25, "accent", rotation=[0, 0, -14]),
            cube(3.95, 2.8, 2.8, 1.85, 5.4, 1.25, "accent", rotation=[0, 0, 14]),
            cube(-6.3, 3.4, 3.0, 0.9, 3.8, 0.8, "emissive", rotation=[0, 0, -18]),
            cube(5.4, 3.4, 3.0, 0.9, 3.8, 0.8, "emissive", rotation=[0, 0, 18]),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    if cid == "back_kite_shield":
        return [bone("root", [
            # Tapered 4-tier kite body with raised outer metal rim
            cube(-5.1, 0.8, 2.15, 10.2, 7.6, 1.15, "primary"),
            cube(-4.2, 8.2, 2.15, 8.4, 3.1, 1.15, "primary"),
            cube(-2.7, 11.1, 2.15, 5.4, 2.0, 1.15, "primary"),
            cube(-1.2, 12.9, 2.15, 2.4, 1.3, 1.15, "accent"),
            # Beveled armored border frame
            cube(-5.55, 0.35, 1.95, 11.1, 1.05, 1.55, "secondary"),
            cube(-5.55, 1.2, 1.95, 0.95, 7.4, 1.55, "secondary"),
            cube(4.6, 1.2, 1.95, 0.95, 7.4, 1.55, "secondary"),
            cube(-4.65, 8.4, 1.95, 0.95, 3.2, 1.55, "secondary"),
            cube(3.7, 8.4, 1.95, 0.95, 3.2, 1.55, "secondary"),
            # Heraldic raised cross + beveled boss emblem
            cube(-1.1, 1.6, 3.18, 2.2, 10.8, 0.58, "accent"),
            cube(-4.5, 4.0, 3.18, 9.0, 1.85, 0.58, "accent"),
            *bezel_gem(cube, 0.0, 4.9, 3.55, 2.2, 2.2, 0.65, "secondary", "emissive", "south"),
            # Corner shield rivets
            cube(-4.8, 1.4, 3.3, 0.65, 0.65, 0.42, "accent"),
            cube(4.15, 1.4, 3.3, 0.65, 0.65, 0.42, "accent"),
            cube(-4.6, 7.4, 3.3, 0.65, 0.65, 0.42, "accent"),
            cube(3.95, 7.4, 3.3, 0.65, 0.65, 0.42, "accent"),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    if cid == "back_warhammer":
        pv = [0.0, 5.5, 3.1]
        r = [0.0, 0.0, -34.0]
        return [bone("root", [
            # Long leather-wrapped haft + steel grip rings + spiked pommel
            cube(-0.78, -4.8, 2.45, 1.56, 20.6, 1.35, "secondary", rotation=r, pivot=pv),
            cube(-1.02, 2.0, 2.28, 2.04, 1.1, 1.7, "accent", rotation=r, pivot=pv),
            cube(-1.02, 8.2, 2.28, 2.04, 1.1, 1.7, "accent", rotation=r, pivot=pv),
            cube(-1.25, 15.2, 2.1, 2.5, 1.5, 2.05, "accent", rotation=r, pivot=pv),
            cube(-0.65, 16.5, 2.55, 1.3, 1.6, 1.15, "emissive", rotation=r, pivot=pv),
            # Massive double-faced titan hammerhead + chamfered impact caps
            cube(-4.5, -8.2, 1.4, 9.0, 4.6, 3.6, "primary", rotation=r, pivot=pv),
            cube(-5.45, -7.85, 1.75, 1.25, 3.9, 2.9, "accent", rotation=r, pivot=pv),
            cube(4.2, -7.85, 1.75, 1.25, 3.9, 2.9, "accent", rotation=r, pivot=pv),
            cube(-5.85, -7.1, 2.2, 0.6, 2.4, 2.0, "emissive", rotation=r, pivot=pv),
            cube(5.25, -7.1, 2.2, 0.6, 2.4, 2.0, "emissive", rotation=r, pivot=pv),
            # Top crown spike + inlaid rune panels front & back
            cube(-0.95, -9.8, 2.35, 1.9, 1.8, 1.7, "accent", rotation=r, pivot=pv),
            cube(-0.55, -11.0, 2.65, 1.1, 1.4, 1.1, "emissive", rotation=r, pivot=pv),
            cube(-1.6, -7.25, 4.82, 3.2, 2.6, 0.45, "emissive", rotation=r, pivot=pv),
            cube(-1.6, -7.25, 1.15, 3.2, 2.6, 0.45, "emissive", rotation=r, pivot=pv),
            # Diagonal strap across torso
            cube(-3.5, 0.4, -2.25, 7.0, 0.9, 0.42, "secondary", rotation=[0, 0, 38], pivot=[0, 5.2, -2.0]),
            cube(-0.7, 4.8, -2.4, 1.4, 1.2, 0.42, "accent"),
        ])]

    if cid == "back_arcane_staff":
        pv = [0.0, 5.5, 3.2]
        r = [0.0, 0.0, 28.0]
        return [bone("root", [
            # Carved twisted wood shaft + golden ferrule bindings + tail crystal
            cube(-0.68, -6.2, 2.6, 1.36, 22.0, 1.36, "secondary", rotation=r, pivot=pv),
            cube(-0.92, 0.5, 2.4, 1.84, 0.95, 1.76, "accent", rotation=r, pivot=pv),
            cube(-0.92, 7.4, 2.4, 1.84, 0.95, 1.76, "accent", rotation=r, pivot=pv),
            cube(-1.05, 15.2, 2.3, 2.1, 1.2, 1.96, "accent", rotation=r, pivot=pv),
            cube(-0.75, 16.2, 2.55, 1.5, 1.8, 1.46, "emissive", rotation=r, pivot=pv),
            # Ornate double-prong crescent cradle
            cube(-2.7, -8.0, 2.25, 5.4, 1.5, 2.0, "accent", rotation=r, pivot=pv),
            cube(-3.8, -11.4, 2.55, 1.3, 4.0, 1.4, "primary", rotation=r, pivot=pv),
            cube(2.5, -11.4, 2.55, 1.3, 4.0, 1.4, "primary", rotation=r, pivot=pv),
            cube(-3.0, -12.8, 2.7, 1.2, 1.6, 1.1, "accent", rotation=r, pivot=pv),
            cube(1.8, -12.8, 2.7, 1.2, 1.6, 1.1, "accent", rotation=r, pivot=pv),
            # Levitating faceted astral crystal + mini orbit diamond
            cube(-1.45, -11.4, 2.15, 2.9, 2.9, 2.3, "emissive", rotation=[0, 0, 28 + 45], pivot=[0.0, -9.95, 3.3]),
            cube(-0.75, -13.9, 2.75, 1.5, 1.5, 1.1, "emissive", rotation=r, pivot=pv),
            cube(-2.5, -9.8, 3.85, 5.0, 0.55, 0.55, "accent", rotation=r, pivot=pv),
            cube(-3.4, 0.4, -2.25, 6.8, 0.9, 0.42, "secondary", rotation=[0, 0, -34], pivot=[0, 5.2, -2.0]),
        ])]

    if cid == "back_quiver_bow":
        pv = [0.0, 6.0, 3.4]
        rq = [0.0, 0.0, -24.0]
        rb = [0.0, 0.0, 32.0]
        return [bone("root", [
            # Cylindrical-feel stitched leather quiver + rim cuff + brass cap
            cube(-2.25, 1.4, 2.15, 4.5, 9.8, 3.2, "primary", rotation=rq, pivot=pv),
            cube(-2.55, 1.0, 1.95, 5.1, 1.35, 3.6, "secondary", rotation=rq, pivot=pv),
            cube(-2.5, 5.2, 2.0, 5.0, 0.85, 3.5, "accent", rotation=rq, pivot=pv),
            cube(-2.45, 10.6, 2.05, 4.9, 1.1, 3.4, "secondary", rotation=rq, pivot=pv),
            # 4 arrows with colored fletching feathers sticking out cleanly
            cube(-1.7, -2.0, 2.8, 0.52, 3.6, 0.52, "secondary", rotation=rq, pivot=pv),
            cube(-2.05, -2.4, 2.72, 1.2, 1.3, 0.68, "accent", rotation=rq, pivot=pv),
            cube(-0.35, -2.6, 3.55, 0.52, 4.2, 0.52, "secondary", rotation=rq, pivot=pv),
            cube(-0.7, -3.0, 3.45, 1.2, 1.4, 0.72, "emissive", rotation=rq, pivot=pv),
            cube(0.9, -1.8, 2.75, 0.52, 3.4, 0.52, "secondary", rotation=rq, pivot=pv),
            cube(0.55, -2.2, 2.66, 1.2, 1.25, 0.68, "accent", rotation=rq, pivot=pv),
            cube(1.45, -1.2, 3.7, 0.52, 3.0, 0.52, "secondary", rotation=rq, pivot=pv),
            # Curved recurve bow frame + grip wrap + taut bowstring
            cube(2.3, 2.4, 2.85, 1.25, 7.6, 1.25, "secondary", rotation=rb, pivot=pv),
            cube(1.5, -1.2, 2.9, 1.2, 4.2, 1.15, "secondary", rotation=[0, 0, 14], pivot=pv),
            cube(1.5, 9.2, 2.9, 1.2, 4.2, 1.15, "secondary", rotation=[0, 0, 50], pivot=pv),
            cube(2.2, 5.2, 2.75, 1.45, 2.2, 1.45, "accent", rotation=rb, pivot=pv),
            cube(-0.5, -0.5, 3.35, 0.3, 13.0, 0.3, "emissive", rotation=rb, pivot=pv),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    if cid == "back_clockwork_pack":
        return [bone("root", [
            # Riveted brass casing + raised face plate + corner bumpers
            cube(-4.1, 1.8, 2.0, 8.2, 8.2, 3.2, "secondary"),
            cube(-3.4, 2.5, 5.05, 6.8, 6.8, 0.95, "primary"),
            cube(-4.35, 1.55, 1.85, 1.2, 1.2, 3.5, "accent"),
            cube(3.15, 1.55, 1.85, 1.2, 1.2, 3.5, "accent"),
            cube(-4.35, 9.0, 1.85, 1.2, 1.2, 3.5, "accent"),
            cube(3.15, 9.0, 1.85, 1.2, 1.2, 3.5, "accent"),
            # Two detailed toothed cogwheels
            *vertical_ring_cubes(cube, -4.6, 2.2, 4.6, 2.1, 8, 0.65, 0.72, "accent", "primary", "z"),
            *vertical_ring_cubes(cube, 4.4, 8.6, 4.4, 1.9, 8, 0.6, 0.72, "accent", "secondary", "z"),
            # Glowing central chrono dial + clock hands
            *bezel_gem(cube, 0.0, 5.9, 6.05, 2.4, 2.4, 0.62, "accent", "emissive", "south"),
            cube(-0.2, 5.9, 6.45, 0.4, 1.35, 0.25, "secondary"),
            cube(-0.15, 5.7, 6.45, 1.0, 0.4, 0.25, "secondary"),
            # Winding key sticking out the top + twin exhaust pipes
            cube(-0.7, -1.6, 2.9, 1.4, 3.6, 1.4, "primary"),
            cube(-2.35, -2.55, 3.0, 4.7, 1.25, 1.2, "accent"),
            cube(-3.2, -0.4, 2.5, 1.0, 2.4, 1.0, "secondary"),
            cube(2.2, -0.4, 2.5, 1.0, 2.4, 1.0, "secondary"),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    if cid == "back_lantern_rack":
        return [bone("root", [
            # Sturdy timber expedition frame + cross brace + top hook beam
            cube(-4.0, 1.6, 2.0, 8.0, 1.2, 1.5, "secondary"),
            cube(-4.0, 1.6, 2.0, 1.25, 8.6, 1.5, "secondary"),
            cube(2.75, 1.6, 2.0, 1.25, 8.6, 1.5, "secondary"),
            cube(-4.0, 9.0, 2.0, 8.0, 1.2, 1.5, "secondary"),
            cube(-3.2, 4.8, 2.25, 6.4, 0.9, 0.9, "accent"),
            # Overhead hanging bracket arm + chain links
            cube(-3.8, -2.4, 2.3, 1.1, 4.2, 1.1, "secondary"),
            cube(-4.6, -3.0, 2.2, 4.2, 1.0, 1.3, "accent"),
            cube(-3.1, -2.0, 2.6, 0.55, 1.4, 0.55, "secondary"),
            # Detailed glowing iron expedition lantern (cap, glass, mullions, base!)
            cube(-4.75, -0.75, 1.45, 3.9, 0.72, 3.1, "secondary"),
            cube(-4.45, 0.0, 1.75, 3.3, 3.7, 2.5, "emissive"),
            cube(-4.6, 0.0, 1.6, 0.45, 3.7, 0.45, "secondary"),
            cube(-1.45, 0.0, 1.6, 0.45, 3.7, 0.45, "secondary"),
            cube(-4.6, 0.0, 3.95, 0.45, 3.7, 0.45, "secondary"),
            cube(-1.45, 0.0, 3.95, 0.45, 3.7, 0.45, "secondary"),
            cube(-4.8, 3.65, 1.4, 4.0, 0.75, 3.2, "accent"),
            # Bedroll pack & strapped satchel on opposite side
            cube(1.2, 3.2, 3.1, 3.8, 4.6, 2.8, "primary"),
            cube(1.05, 5.0, 2.95, 4.1, 0.7, 3.1, "accent"),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    if cid == "back_frost_greatsword":
        pv = [0.0, 6.0, 3.0]
        r = [0.0, 0.0, -40.0]
        return [bone("root", [
            # Broad faceted crystalline greatsword blade + beveled tip
            cube(-1.75, -2.4, 2.48, 3.5, 18.8, 1.0, "primary", rotation=r, pivot=pv),
            cube(-1.15, 16.0, 2.56, 2.3, 2.8, 0.85, "accent", rotation=r, pivot=pv),
            cube(-0.55, 18.5, 2.66, 1.1, 1.8, 0.65, "emissive", rotation=r, pivot=pv),
            # Fullered glowing ice spine channel + side crystal serrations
            cube(-0.55, -1.6, 2.28, 1.1, 16.6, 1.4, "emissive", rotation=r, pivot=pv),
            cube(-2.4, 0.2, 2.65, 0.9, 2.2, 0.65, "accent", rotation=r, pivot=pv),
            cube(1.5, 0.2, 2.65, 0.9, 2.2, 0.65, "accent", rotation=r, pivot=pv),
            # Swept winged crossguard + core gem
            cube(-4.8, -3.7, 2.08, 9.6, 1.55, 1.8, "accent", rotation=r, pivot=pv),
            cube(-5.8, -4.6, 2.25, 1.8, 1.6, 1.45, "emissive", rotation=r, pivot=pv),
            cube(4.0, -4.6, 2.25, 1.8, 1.6, 1.45, "emissive", rotation=r, pivot=pv),
            cube(-1.2, -4.0, 1.9, 2.4, 2.1, 2.15, "emissive", rotation=r, pivot=pv),
            # Wrapped hilt + twin grip bands + diamond pommel
            cube(-0.92, -9.2, 2.32, 1.84, 5.6, 1.35, "secondary", rotation=r, pivot=pv),
            cube(-1.05, -7.2, 2.22, 2.1, 0.65, 1.55, "accent", rotation=r, pivot=pv),
            cube(-1.05, -5.2, 2.22, 2.1, 0.65, 1.55, "accent", rotation=r, pivot=pv),
            cube(-1.45, -10.8, 2.15, 2.9, 2.0, 1.7, "emissive", rotation=[0, 0, -40 + 45], pivot=[0.0, -9.8, 3.0]),
            cube(-3.5, 0.4, -2.25, 7.0, 0.9, 0.42, "secondary", rotation=[0, 0, 38], pivot=[0, 5.2, -2.0]),
        ])]

    if cid == "back_turtle_shell":
        return [bone("root", [
            # Multi-tiered domed tortoise carapace + banded skirt rim
            cube(-5.5, 1.2, 1.85, 11.0, 10.2, 2.9, "primary"),
            cube(-4.7, 2.0, 4.45, 9.4, 8.6, 1.7, "primary"),
            cube(-3.5, 3.1, 5.85, 7.0, 6.4, 1.15, "accent"),
            cube(-2.2, 4.4, 6.7, 4.4, 3.8, 0.72, "primary"),
            # Heavy reinforced top/bottom/side rim armor
            cube(-6.0, 0.55, 1.65, 12.0, 1.1, 3.7, "secondary"),
            cube(-6.0, 10.95, 1.65, 12.0, 1.1, 3.7, "secondary"),
            cube(-6.0, 1.6, 1.65, 0.95, 9.4, 3.3, "secondary"),
            cube(5.05, 1.6, 1.65, 0.95, 9.4, 3.3, "secondary"),
            # Raised hexagonal scute ridges & glowing center gem
            cube(-4.2, 2.8, 5.95, 2.4, 2.4, 0.55, "secondary"),
            cube(1.8, 2.8, 5.95, 2.4, 2.4, 0.55, "secondary"),
            cube(-4.2, 7.4, 5.95, 2.4, 2.4, 0.55, "secondary"),
            cube(1.8, 7.4, 5.95, 2.4, 2.4, 0.55, "secondary"),
            *bezel_gem(cube, 0.0, 6.3, 7.35, 2.1, 2.1, 0.55, "accent", "emissive", "south"),
            *shoulder_harness(cube, "secondary", "accent"),
        ])]

    # back_crystal_reactor
    return [bone("root", [
        # Heavy steel chassis frame + armored shoulders
        cube(-4.0, 1.4, 2.0, 8.0, 8.8, 2.35, "secondary"),
        cube(-4.5, 1.0, 1.85, 9.0, 1.35, 2.8, "accent"),
        cube(-4.5, 9.3, 1.85, 9.0, 1.35, 2.8, "accent"),
        # Glowing crystal containment chamber core + diagonal prism bars
        cube(-2.2, 2.8, 4.15, 4.4, 5.8, 2.3, "emissive"),
        cube(-1.3, 3.8, 6.2, 2.6, 3.8, 0.6, "accent"),
        # Four armored containment claws/ribs framing the core
        cube(-3.45, 2.0, 3.9, 1.15, 7.4, 2.1, "accent"),
        cube(2.3, 2.0, 3.9, 1.15, 7.4, 2.1, "accent"),
        cube(-3.6, 5.2, 5.85, 7.2, 0.72, 0.75, "secondary"),
        cube(-3.6, 3.1, 5.85, 7.2, 0.55, 0.62, "secondary"),
        cube(-3.6, 7.5, 5.85, 7.2, 0.55, 0.62, "secondary"),
        # Side cooling turbine pods + glowing heat vents
        cube(-5.8, 3.4, 2.4, 2.0, 4.6, 2.2, "primary"),
        cube(3.8, 3.4, 2.4, 2.0, 4.6, 2.2, "primary"),
        cube(-6.0, 4.1, 2.8, 0.4, 3.2, 1.4, "emissive"),
        cube(5.6, 4.1, 2.8, 0.4, 3.2, 1.4, "emissive"),
        # Top power antenna + lower exhaust outlet
        cube(-1.7, -0.35, 2.8, 3.4, 1.65, 1.9, "primary"),
        cube(-0.85, -1.25, 3.15, 1.7, 1.0, 1.2, "emissive"),
        cube(-1.6, 10.4, 2.9, 3.2, 1.4, 1.6, "emissive"),
        *shoulder_harness(cube, "secondary", "accent"),
    ])]


# ---------------------------------------------------------------------------
# 4. SHOULDER PETS (10 individually redesigned with facial details & articulated bones)
# ---------------------------------------------------------------------------

def build_pet_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    ox, oy, oz = 10.5, -5.5, -0.5

    if cid == "pet_star_drone":
        return [
            bone("root", [
                # Beveled armored scout body + equatorial trim ring
                cube(ox - 2.5, oy - 2.5, oz - 2.5, 5.0, 5.0, 5.0, "primary"),
                cube(ox - 2.75, oy - 0.65, oz - 2.75, 5.5, 1.3, 5.5, "secondary"),
                cube(ox - 1.9, oy - 2.9, oz - 1.9, 3.8, 0.55, 3.8, "accent"),
                # Recessed optic visor screen + dual glowing iris + cheek sensors
                cube(ox - 1.75, oy - 1.5, oz - 2.88, 3.5, 2.4, 0.58, "secondary"),
                cube(ox - 1.4, oy - 1.15, oz - 3.05, 2.8, 1.7, 0.35, "emissive"),
                cube(ox - 0.85, oy - 0.75, oz - 3.2, 0.7, 0.7, 0.25, "accent"),
                cube(ox + 0.35, oy - 0.9, oz - 3.2, 0.45, 0.45, 0.25, "accent"),
                # Side ear telemetry pods
                cube(ox - 2.9, oy - 1.7, oz - 0.9, 0.55, 1.4, 1.8, "accent"),
                cube(ox + 2.35, oy - 1.7, oz - 0.9, 0.55, 1.4, 1.8, "accent"),
                # Top comms mast + glowing beacon sphere
                cube(ox - 0.48, oy - 4.7, oz - 0.48, 0.96, 2.0, 0.96, "secondary"),
                cube(ox - 1.05, oy - 5.6, oz - 1.05, 2.1, 1.15, 2.1, "emissive"),
                cube(ox - 0.5, oy - 6.1, oz - 0.5, 1.0, 0.6, 1.0, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 5.8, oy - 0.8, oz - 1.0, 3.4, 1.6, 2.0, "accent"),
                cube(ox - 7.3, oy - 0.45, oz - 0.55, 1.7, 0.9, 1.1, "emissive"),
                cube(ox - 4.6, oy - 1.6, oz - 0.6, 1.1, 0.9, 1.2, "secondary"),
            ], pivot=[ox - 2.5, oy, oz]),
            bone("wing_right", [
                cube(ox + 2.4, oy - 0.8, oz - 1.0, 3.4, 1.6, 2.0, "accent"),
                cube(ox + 5.6, oy - 0.45, oz - 0.55, 1.7, 0.9, 1.1, "emissive"),
                cube(ox + 3.5, oy - 1.6, oz - 0.6, 1.1, 0.9, 1.2, "secondary"),
            ], pivot=[ox + 2.5, oy, oz]),
            bone("tail", [
                cube(ox - 1.6, oy + 2.35, oz - 1.6, 3.2, 0.95, 3.2, "secondary"),
                cube(ox - 1.1, oy + 3.15, oz - 1.1, 2.2, 1.0, 2.2, "emissive"),
                cube(ox - 0.6, oy + 4.0, oz - 0.6, 1.2, 0.7, 1.2, "accent"),
            ], pivot=[ox, oy + 2.35, oz]),
        ]

    if cid == "pet_mini_chick":
        return [
            bone("root", [
                # Round fluffy body + chest belly patch + head tuft
                cube(ox - 2.4, oy - 2.0, oz - 2.3, 4.8, 4.5, 4.6, "primary"),
                cube(ox - 2.0, oy - 2.55, oz - 2.0, 4.0, 0.7, 4.0, "primary"),
                cube(ox - 1.75, oy + 0.1, oz - 2.48, 3.5, 1.85, 0.45, "accent"),
                # Sculpted upper/lower beak
                cube(ox - 1.05, oy - 0.25, oz - 3.65, 2.1, 0.85, 1.5, "accent"),
                cube(ox - 0.8, oy + 0.55, oz - 3.25, 1.6, 0.55, 1.05, "secondary"),
                # Expressive dark eyes + glossy white glint + rosy cheeks
                cube(ox - 1.65, oy - 1.2, oz - 2.58, 0.95, 0.95, 0.42, "secondary"),
                cube(ox + 0.7, oy - 1.2, oz - 2.58, 0.95, 0.95, 0.42, "secondary"),
                cube(ox - 1.52, oy - 1.15, oz - 2.75, 0.36, 0.36, 0.22, "emissive"),
                cube(ox + 0.84, oy - 1.15, oz - 2.75, 0.36, 0.36, 0.22, "emissive"),
                cube(ox - 2.2, oy - 0.25, oz - 2.52, 0.7, 0.45, 0.3, "accent"),
                cube(ox + 1.5, oy - 0.25, oz - 2.52, 0.7, 0.45, 0.3, "accent"),
                # Comb crest on crown
                cube(ox - 0.52, oy - 3.7, oz - 0.9, 1.04, 1.4, 1.8, "accent"),
                cube(ox - 0.45, oy - 3.3, oz + 0.7, 0.9, 1.0, 1.2, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 3.45, oy - 0.65, oz - 1.3, 1.15, 2.6, 2.8, "primary"),
                cube(ox - 4.1, oy + 0.1, oz - 0.85, 0.75, 1.8, 1.9, "accent"),
            ], pivot=[ox - 2.4, oy - 0.5, oz]),
            bone("wing_right", [
                cube(ox + 2.3, oy - 0.65, oz - 1.3, 1.15, 2.6, 2.8, "primary"),
                cube(ox + 3.35, oy + 0.1, oz - 0.85, 0.75, 1.8, 1.9, "accent"),
            ], pivot=[ox + 2.4, oy - 0.5, oz]),
            bone("tail", [
                cube(ox - 0.85, oy + 0.4, oz + 2.1, 1.7, 1.2, 1.4, "accent", rotation=[24, 0, 0]),
            ], pivot=[ox, oy + 0.8, oz + 2.1]),
            bone("leg_left", [
                cube(ox - 1.65, oy + 2.3, oz - 0.7, 1.0, 1.2, 1.5, "accent"),
                cube(ox - 1.85, oy + 3.25, oz - 1.35, 1.4, 0.45, 2.0, "secondary"),
            ], pivot=[ox - 1.15, oy + 2.3, oz]),
            bone("leg_right", [
                cube(ox + 0.65, oy + 2.3, oz - 0.7, 1.0, 1.2, 1.5, "accent"),
                cube(ox + 0.45, oy + 3.25, oz - 1.35, 1.4, 0.45, 2.0, "secondary"),
            ], pivot=[ox + 1.15, oy + 2.3, oz]),
        ]

    if cid == "pet_void_slime":
        return [
            bone("root", [
                # Translucent outer jelly + beveled top crown + glowing suspended core crystal
                cube(ox - 3.1, oy - 2.3, oz - 3.1, 6.2, 5.2, 6.2, "primary"),
                cube(ox - 2.5, oy - 2.85, oz - 2.5, 5.0, 0.7, 5.0, "primary"),
                cube(ox - 1.75, oy - 1.15, oz - 1.75, 3.5, 3.1, 3.5, "emissive"),
                cube(ox - 1.1, oy - 0.6, oz - 1.1, 2.2, 1.8, 2.2, "accent", rotation=[0, 45, 45], pivot=[ox, oy + 0.3, oz]),
                # Expressive wide eyes + mouth + shiny jelly droplets
                cube(ox - 2.2, oy - 1.0, oz - 3.38, 1.25, 1.25, 0.42, "accent"),
                cube(ox + 0.95, oy - 1.0, oz - 3.38, 1.25, 1.25, 0.42, "accent"),
                cube(ox - 1.95, oy - 0.85, oz - 3.58, 0.5, 0.5, 0.24, "emissive"),
                cube(ox + 1.15, oy - 0.85, oz - 3.58, 0.5, 0.5, 0.24, "emissive"),
                cube(ox - 1.05, oy + 0.75, oz - 3.32, 2.1, 0.85, 0.4, "secondary"),
                # Tiny royal slime crown + orbiting satellite bubbles
                cube(ox - 1.5, oy - 3.65, oz - 1.5, 3.0, 0.9, 3.0, "accent"),
                cube(ox + 2.0, oy - 3.4, oz - 0.7, 1.35, 1.3, 1.35, "emissive"),
                cube(ox - 2.9, oy - 3.0, oz + 0.9, 1.05, 1.05, 1.05, "accent"),
                cube(ox + 2.4, oy + 1.4, oz + 2.1, 1.2, 1.2, 1.2, "emissive"),
            ], pivot=[ox, oy, oz]),
        ]

    if cid == "pet_fox_kit":
        return [
            bone("root", [
                # Sculpted head, fluffy white cheek tufts, pointed muzzle & dark nose
                cube(ox - 2.1, oy - 2.65, oz - 2.5, 4.2, 3.45, 3.7, "primary"),
                cube(ox - 2.55, oy - 0.95, oz - 2.1, 0.65, 1.4, 2.2, "accent"),
                cube(ox + 1.9, oy - 0.95, oz - 2.1, 0.65, 1.4, 2.2, "accent"),
                cube(ox - 1.15, oy - 0.95, oz - 4.05, 2.3, 1.55, 1.8, "accent"),
                cube(ox - 0.52, oy - 0.85, oz - 4.28, 1.04, 0.7, 0.42, "secondary"),
                # Tall sculpted ears + cream inner fur + dark tips
                cube(ox - 2.25, oy - 4.8, oz - 1.05, 1.55, 2.35, 1.1, "primary"),
                cube(ox + 0.7, oy - 4.8, oz - 1.05, 1.55, 2.35, 1.1, "primary"),
                cube(ox - 2.0, oy - 4.25, oz - 1.25, 1.0, 1.5, 0.35, "accent"),
                cube(ox + 1.0, oy - 4.25, oz - 1.25, 1.0, 1.5, 0.35, "accent"),
                cube(ox - 2.25, oy - 5.15, oz - 1.05, 1.55, 0.55, 1.1, "secondary"),
                cube(ox + 0.7, oy - 5.15, oz - 1.05, 1.55, 0.55, 1.1, "secondary"),
                # Eyes + specular sparkle
                cube(ox - 1.65, oy - 1.65, oz - 2.7, 0.85, 0.85, 0.32, "secondary"),
                cube(ox + 0.8, oy - 1.65, oz - 2.7, 0.85, 0.85, 0.32, "secondary"),
                cube(ox - 1.52, oy - 1.6, oz - 2.84, 0.32, 0.32, 0.2, "emissive"),
                cube(ox + 0.94, oy - 1.6, oz - 2.84, 0.32, 0.32, 0.2, "emissive"),
                # Torso + fluffy cream chest bib + scarf collar
                cube(ox - 1.85, oy + 0.75, oz - 1.05, 3.7, 2.65, 4.75, "primary"),
                cube(ox - 2.0, oy + 0.55, oz - 1.25, 4.0, 1.0, 1.2, "accent"),
                cube(ox - 1.2, oy + 1.45, oz - 1.2, 2.4, 1.65, 0.55, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 1.75, oy + 3.2, oz - 0.65, 1.05, 1.9, 1.05, "secondary"), cube(ox - 1.8, oy + 4.85, oz - 0.95, 1.15, 0.48, 1.45, "accent")], pivot=[ox - 1.2, oy + 3.2, oz - 0.1]),
            bone("leg_fr", [cube(ox + 0.7, oy + 3.2, oz - 0.65, 1.05, 1.9, 1.05, "secondary"), cube(ox + 0.65, oy + 4.85, oz - 0.95, 1.15, 0.48, 1.45, "accent")], pivot=[ox + 1.2, oy + 3.2, oz - 0.1]),
            bone("leg_bl", [cube(ox - 1.75, oy + 3.2, oz + 2.25, 1.05, 1.9, 1.05, "secondary"), cube(ox - 1.8, oy + 4.85, oz + 1.95, 1.15, 0.48, 1.45, "accent")], pivot=[ox - 1.2, oy + 3.2, oz + 2.7]),
            bone("leg_br", [cube(ox + 0.7, oy + 3.2, oz + 2.25, 1.05, 1.9, 1.05, "secondary"), cube(ox + 0.65, oy + 4.85, oz + 1.95, 1.15, 0.48, 1.45, "accent")], pivot=[ox + 1.2, oy + 3.2, oz + 2.7]),
            bone("tail", [
                # 3-segment bushy curved fox tail
                cube(ox - 1.05, oy + 0.75, oz + 3.4, 2.1, 2.1, 2.2, "primary"),
                cube(ox - 1.35, oy + 0.45, oz + 5.2, 2.7, 2.55, 2.6, "primary"),
                cube(ox - 1.05, oy + 0.75, oz + 7.4, 2.1, 2.0, 2.0, "accent"),
                cube(ox - 0.65, oy + 1.05, oz + 9.0, 1.3, 1.3, 1.0, "emissive"),
            ], pivot=[ox, oy + 1.6, oz + 3.4]),
        ]

    if cid == "pet_baby_dragon":
        return [
            bone("root", [
                # Armored dragon head, snout, glowing nostrils & swept horns
                cube(ox - 2.05, oy - 2.85, oz - 2.65, 4.1, 3.45, 4.1, "primary"),
                cube(ox - 1.35, oy - 1.55, oz - 4.4, 2.7, 1.95, 2.0, "primary"),
                cube(ox - 0.9, oy - 1.3, oz - 4.6, 0.52, 0.52, 0.35, "emissive"),
                cube(ox + 0.38, oy - 1.3, oz - 4.6, 0.52, 0.52, 0.35, "emissive"),
                cube(ox - 1.95, oy - 4.7, oz - 0.95, 1.05, 2.1, 1.05, "accent", rotation=[-14, 0, -14]),
                cube(ox + 0.9, oy - 4.7, oz - 0.95, 1.05, 2.1, 1.05, "accent", rotation=[-14, 0, 14]),
                cube(ox - 2.25, oy - 5.9, oz - 0.1, 0.8, 1.45, 0.8, "emissive", rotation=[-22, 0, -20]),
                cube(ox + 1.45, oy - 5.9, oz - 0.1, 0.8, 1.45, 0.8, "emissive", rotation=[-22, 0, 20]),
                # Glowing amber eyes + fierce brow ridges
                cube(ox - 1.65, oy - 1.9, oz - 2.9, 0.95, 0.9, 0.35, "emissive"),
                cube(ox + 0.7, oy - 1.9, oz - 2.9, 0.95, 0.9, 0.35, "emissive"),
                cube(ox - 1.85, oy - 2.25, oz - 2.95, 1.25, 0.4, 0.45, "secondary"),
                cube(ox + 0.6, oy - 2.25, oz - 2.95, 1.25, 0.4, 0.45, "secondary"),
                # Torso, armored belly plates & glowing dorsal ridge spikes
                cube(ox - 1.85, oy + 0.55, oz - 1.4, 3.7, 3.2, 4.6, "secondary"),
                cube(ox - 1.35, oy + 2.95, oz - 1.2, 2.7, 0.9, 4.2, "accent"),
                cube(ox - 0.45, oy - 0.35, oz - 0.9, 0.9, 1.0, 1.0, "emissive"),
                cube(ox - 0.45, oy - 0.45, oz + 0.5, 0.9, 1.1, 1.0, "emissive"),
                cube(ox - 0.45, oy - 0.25, oz + 1.9, 0.9, 0.9, 1.0, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 5.6, oy - 1.2, oz - 0.2, 3.8, 0.9, 0.95, "secondary", rotation=[0, 0, -18], pivot=[ox - 1.8, oy - 0.4, oz]),
                cube(ox - 5.4, oy - 0.3, oz + 0.2, 3.6, 2.8, 0.42, "accent", rotation=[0, 0, -18], pivot=[ox - 1.8, oy - 0.4, oz]),
                cube(ox - 6.6, oy - 1.6, oz + 0.12, 1.6, 3.2, 0.42, "emissive", rotation=[0, 0, -24], pivot=[ox - 1.8, oy - 0.4, oz]),
            ], pivot=[ox - 1.8, oy - 0.2, oz + 0.2]),
            bone("wing_right", [
                cube(ox + 1.8, oy - 1.2, oz - 0.2, 3.8, 0.9, 0.95, "secondary", rotation=[0, 0, 18], pivot=[ox + 1.8, oy - 0.4, oz]),
                cube(ox + 1.8, oy - 0.3, oz + 0.2, 3.6, 2.8, 0.42, "accent", rotation=[0, 0, 18], pivot=[ox + 1.8, oy - 0.4, oz]),
                cube(ox + 5.0, oy - 1.6, oz + 0.12, 1.6, 3.2, 0.42, "emissive", rotation=[0, 0, 24], pivot=[ox + 1.8, oy - 0.4, oz]),
            ], pivot=[ox + 1.8, oy - 0.2, oz + 0.2]),
            bone("leg_fl", [cube(ox - 1.65, oy + 3.5, oz - 1.0, 1.05, 1.65, 1.05, "primary")], pivot=[ox - 1.1, oy + 3.5, oz - 0.5]),
            bone("leg_fr", [cube(ox + 0.6, oy + 3.5, oz - 1.0, 1.05, 1.65, 1.05, "primary")], pivot=[ox + 1.1, oy + 3.5, oz - 0.5]),
            bone("leg_bl", [cube(ox - 1.65, oy + 3.5, oz + 1.9, 1.05, 1.65, 1.05, "primary")], pivot=[ox - 1.1, oy + 3.5, oz + 2.4]),
            bone("leg_br", [cube(ox + 0.6, oy + 3.5, oz + 1.9, 1.05, 1.65, 1.05, "primary")], pivot=[ox + 1.1, oy + 3.5, oz + 2.4]),
            bone("tail", [
                cube(ox - 0.9, oy + 1.4, oz + 2.9, 1.8, 1.75, 2.6, "primary"),
                cube(ox - 0.7, oy + 1.5, oz + 5.3, 1.4, 1.4, 2.4, "accent"),
                cube(ox - 1.2, oy + 1.1, oz + 7.4, 2.4, 2.2, 1.6, "emissive"),
            ], pivot=[ox, oy + 2.0, oz + 2.9]),
        ]

    if cid == "pet_snowy_owl":
        return [
            bone("root", [
                # Layered winter head, broad facial disc, hooked beak & plump breast
                cube(ox - 2.3, oy - 3.3, oz - 2.1, 4.6, 3.7, 4.2, "primary"),
                cube(ox - 2.75, oy + 0.2, oz - 2.3, 5.5, 4.3, 4.6, "accent"),
                cube(ox - 1.8, oy + 0.8, oz - 2.52, 3.6, 3.1, 0.45, "primary"),
                cube(ox - 0.65, oy - 1.45, oz - 3.15, 1.3, 1.25, 1.25, "secondary"),
                # Amber glowing eyes + dark rim + feathery ear tufts
                cube(ox - 1.95, oy - 2.45, oz - 2.32, 1.35, 1.35, 0.42, "secondary"),
                cube(ox + 0.6, oy - 2.45, oz - 2.32, 1.35, 1.35, 0.42, "secondary"),
                cube(ox - 1.7, oy - 2.2, oz - 2.5, 0.85, 0.85, 0.25, "emissive"),
                cube(ox + 0.85, oy - 2.2, oz - 2.5, 0.85, 0.85, 0.25, "emissive"),
                cube(ox - 2.8, oy - 4.45, oz - 1.45, 1.4, 1.4, 1.6, "secondary", rotation=[0, 0, -14]),
                cube(ox + 1.4, oy - 4.45, oz - 1.45, 1.4, 1.4, 1.6, "secondary", rotation=[0, 0, 14]),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 3.95, oy + 0.15, oz - 1.2, 1.35, 3.8, 3.3, "secondary"),
                cube(ox - 4.5, oy + 0.9, oz - 0.8, 0.65, 2.7, 2.4, "primary"),
            ], pivot=[ox - 2.7, oy + 0.6, oz]),
            bone("wing_right", [
                cube(ox + 2.6, oy + 0.15, oz - 1.2, 1.35, 3.8, 3.3, "secondary"),
                cube(ox + 3.85, oy + 0.9, oz - 0.8, 0.65, 2.7, 2.4, "primary"),
            ], pivot=[ox + 2.7, oy + 0.6, oz]),
            bone("tail", [
                cube(ox - 1.6, oy + 3.0, oz + 2.1, 3.2, 1.1, 2.2, "secondary", rotation=[-22, 0, 0]),
                cube(ox - 1.2, oy + 3.4, oz + 3.8, 2.4, 0.7, 1.2, "primary", rotation=[-28, 0, 0]),
            ], pivot=[ox, oy + 3.1, oz + 2.1]),
            bone("leg_left", [cube(ox - 1.7, oy + 4.3, oz - 0.6, 1.05, 1.2, 1.4, "secondary"), cube(ox - 1.9, oy + 5.2, oz - 1.1, 1.4, 0.4, 1.8, "accent")], pivot=[ox - 1.15, oy + 4.3, oz]),
            bone("leg_right", [cube(ox + 0.65, oy + 4.3, oz - 0.6, 1.05, 1.2, 1.4, "secondary"), cube(ox + 0.5, oy + 5.2, oz - 1.1, 1.4, 0.4, 1.8, "accent")], pivot=[ox + 1.15, oy + 4.3, oz]),
        ]

    if cid == "pet_mini_axolotl":
        return [
            bone("root", [
                # Cute wide flat head + smile + blush + 6 sculpted frilly external gills
                cube(ox - 2.5, oy - 1.85, oz - 2.05, 5.0, 3.45, 3.9, "primary"),
                cube(ox - 4.6, oy - 2.1, oz - 0.55, 2.3, 0.75, 0.62, "accent", rotation=[0, 0, -14]),
                cube(ox - 4.9, oy - 0.9, oz - 0.55, 2.6, 0.78, 0.62, "emissive"),
                cube(ox - 4.5, oy + 0.3, oz - 0.55, 2.2, 0.72, 0.62, "accent", rotation=[0, 0, 14]),
                cube(ox + 2.3, oy - 2.1, oz - 0.55, 2.3, 0.75, 0.62, "accent", rotation=[0, 0, 14]),
                cube(ox + 2.3, oy - 0.9, oz - 0.55, 2.6, 0.78, 0.62, "emissive"),
                cube(ox + 2.3, oy + 0.3, oz - 0.55, 2.2, 0.72, 0.62, "accent", rotation=[0, 0, -14]),
                # Eyes + specular glints + tiny smiling mouth
                cube(ox - 1.7, oy - 0.9, oz - 2.28, 0.85, 0.85, 0.32, "secondary"),
                cube(ox + 0.85, oy - 0.9, oz - 2.28, 0.85, 0.85, 0.32, "secondary"),
                cube(ox - 1.55, oy - 0.85, oz - 2.42, 0.32, 0.32, 0.2, "emissive"),
                cube(ox + 0.98, oy - 0.85, oz - 2.42, 0.32, 0.32, 0.2, "emissive"),
                cube(ox - 0.95, oy + 0.35, oz - 2.22, 1.9, 0.38, 0.25, "secondary"),
                # Slim body + dorsal fin crest
                cube(ox - 1.65, oy + 1.4, oz - 1.25, 3.3, 2.05, 4.4, "primary"),
                cube(ox - 0.55, oy + 0.45, oz - 0.8, 1.1, 1.1, 3.6, "accent"),
                cube(ox - 0.38, oy + 0.2, oz - 0.4, 0.76, 0.55, 3.0, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 2.55, oy + 2.75, oz - 0.65, 1.1, 1.25, 1.05, "accent")], pivot=[ox - 1.9, oy + 2.75, oz - 0.1]),
            bone("leg_fr", [cube(ox + 1.45, oy + 2.75, oz - 0.65, 1.1, 1.25, 1.05, "accent")], pivot=[ox + 1.9, oy + 2.75, oz - 0.1]),
            bone("leg_bl", [cube(ox - 2.55, oy + 2.75, oz + 1.85, 1.1, 1.25, 1.05, "accent")], pivot=[ox - 1.9, oy + 2.75, oz + 2.3]),
            bone("leg_br", [cube(ox + 1.45, oy + 2.75, oz + 1.85, 1.1, 1.25, 1.05, "accent")], pivot=[ox + 1.9, oy + 2.75, oz + 2.3]),
            bone("tail", [
                cube(ox - 0.48, oy + 0.85, oz + 2.9, 0.96, 2.55, 3.2, "accent"),
                cube(ox - 0.36, oy + 0.95, oz + 5.7, 0.72, 2.3, 2.6, "emissive"),
                cube(ox - 0.28, oy + 1.35, oz + 7.9, 0.56, 1.5, 1.5, "emissive"),
            ], pivot=[ox, oy + 1.8, oz + 2.9]),
        ]

    if cid == "pet_red_panda":
        return [
            bone("root", [
                cube(ox - 2.45, oy - 2.45, oz - 2.25, 4.9, 3.65, 3.9, "primary"),
                # Cream eye brows & cheek markings + snout + button nose
                cube(ox - 1.4, oy - 0.55, oz - 3.2, 2.8, 1.55, 1.2, "accent"),
                cube(ox - 0.55, oy - 0.45, oz - 3.4, 1.1, 0.62, 0.36, "secondary"),
                cube(ox - 1.75, oy - 2.0, oz - 2.42, 1.05, 0.45, 0.25, "accent"),
                cube(ox + 0.7, oy - 2.0, oz - 2.42, 1.05, 0.45, 0.25, "accent"),
                cube(ox - 1.65, oy - 1.45, oz - 2.48, 0.85, 0.85, 0.32, "secondary"),
                cube(ox + 0.8, oy - 1.45, oz - 2.48, 0.85, 0.85, 0.32, "secondary"),
                # Round fluffy ears with dark center
                cube(ox - 2.95, oy - 4.0, oz - 0.9, 1.75, 1.75, 1.25, "accent"),
                cube(ox + 1.2, oy - 4.0, oz - 0.9, 1.75, 1.75, 1.25, "accent"),
                cube(ox - 2.55, oy - 3.6, oz - 1.05, 0.95, 0.95, 0.32, "secondary"),
                cube(ox + 1.6, oy - 3.6, oz - 1.05, 0.95, 0.95, 0.32, "secondary"),
                # Torso + rust back saddle + cream chest bib
                cube(ox - 2.05, oy + 1.15, oz - 1.2, 4.1, 2.65, 4.3, "secondary"),
                cube(ox - 1.85, oy + 0.9, oz - 0.4, 3.7, 1.1, 3.2, "primary"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 1.95, oy + 3.4, oz - 0.8, 1.15, 1.65, 1.15, "secondary")], pivot=[ox - 1.35, oy + 3.4, oz - 0.25]),
            bone("leg_fr", [cube(ox + 0.8, oy + 3.4, oz - 0.8, 1.15, 1.65, 1.15, "secondary")], pivot=[ox + 1.35, oy + 3.4, oz - 0.25]),
            bone("leg_bl", [cube(ox - 1.95, oy + 3.4, oz + 1.7, 1.15, 1.65, 1.15, "secondary")], pivot=[ox - 1.35, oy + 3.4, oz + 2.25]),
            bone("leg_br", [cube(ox + 0.8, oy + 3.4, oz + 1.7, 1.15, 1.65, 1.15, "secondary")], pivot=[ox + 1.35, oy + 3.4, oz + 2.25]),
            bone("tail", [
                # Classic 5-band fluffy striped ring tail
                cube(ox - 1.15, oy + 0.95, oz + 2.9, 2.3, 2.3, 1.5, "primary"),
                cube(ox - 1.2, oy + 0.9, oz + 4.3, 2.4, 2.4, 1.35, "secondary"),
                cube(ox - 1.18, oy + 0.92, oz + 5.6, 2.36, 2.36, 1.35, "accent"),
                cube(ox - 1.15, oy + 0.95, oz + 6.9, 2.3, 2.3, 1.25, "secondary"),
                cube(ox - 0.95, oy + 1.1, oz + 8.05, 1.9, 1.95, 1.1, "accent"),
            ], pivot=[ox, oy + 1.8, oz + 2.9]),
        ]

    if cid == "pet_robo_crab":
        return [
            bone("root", [
                # Armored hexagonal carapace + vent ribs + glowing core visor
                cube(ox - 2.95, oy - 1.5, oz - 2.1, 5.9, 2.95, 4.2, "primary"),
                cube(ox - 2.35, oy - 2.0, oz - 1.6, 4.7, 0.72, 3.2, "accent"),
                cube(ox - 1.2, oy - 0.85, oz - 2.42, 2.4, 1.05, 0.52, "emissive"),
                # Articulated glowing eye stalks
                cube(ox - 1.9, oy - 3.0, oz - 2.3, 1.05, 1.75, 1.05, "secondary"),
                cube(ox + 0.85, oy - 3.0, oz - 2.3, 1.05, 1.75, 1.05, "secondary"),
                cube(ox - 1.85, oy - 3.45, oz - 2.45, 0.95, 0.95, 0.95, "emissive"),
                cube(ox + 0.9, oy - 3.45, oz - 2.45, 0.95, 0.95, 0.95, "emissive"),
                # Oversized armored pincer claws (upper + lower jaws!)
                cube(ox - 4.9, oy - 1.1, oz - 4.1, 2.35, 1.25, 2.8, "accent"),
                cube(ox - 4.7, oy + 0.15, oz - 3.8, 1.95, 0.85, 2.3, "secondary"),
                cube(ox + 2.55, oy - 1.1, oz - 4.1, 2.35, 1.25, 2.8, "accent"),
                cube(ox + 2.75, oy + 0.15, oz - 3.8, 1.95, 0.85, 2.3, "secondary"),
                # Rear antenna fin
                cube(ox - 0.4, oy - 2.7, oz + 1.6, 0.8, 1.2, 0.8, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("leg_fl", [cube(ox - 4.4, oy + 0.65, oz - 1.0, 1.75, 1.5, 0.92, "secondary"), cube(ox - 4.8, oy + 1.8, oz - 0.95, 0.7, 1.1, 0.8, "accent")], pivot=[ox - 2.9, oy + 1.0, oz - 0.5]),
            bone("leg_fr", [cube(ox + 2.65, oy + 0.65, oz - 1.0, 1.75, 1.5, 0.92, "secondary"), cube(ox + 4.1, oy + 1.8, oz - 0.95, 0.7, 1.1, 0.8, "accent")], pivot=[ox + 2.9, oy + 1.0, oz - 0.5]),
            bone("leg_bl", [cube(ox - 4.4, oy + 0.65, oz + 0.8, 1.75, 1.5, 0.92, "secondary"), cube(ox - 4.8, oy + 1.8, oz + 0.85, 0.7, 1.1, 0.8, "accent")], pivot=[ox - 2.9, oy + 1.0, oz + 1.2]),
            bone("leg_br", [cube(ox + 2.65, oy + 0.65, oz + 0.8, 1.75, 1.5, 0.92, "secondary"), cube(ox + 4.1, oy + 1.8, oz + 0.85, 0.7, 1.1, 0.8, "accent")], pivot=[ox + 2.9, oy + 1.0, oz + 1.2]),
        ]

    # pet_ember_gecko
    return [
        bone("root", [
            # Tapered gecko head + rounded snout + glowing ridge spots + eyes
            cube(ox - 1.9, oy - 1.65, oz - 2.85, 3.8, 2.25, 3.5, "primary"),
            cube(ox - 1.25, oy - 1.0, oz - 3.9, 2.5, 1.4, 1.25, "primary"),
            cube(ox - 1.65, oy - 1.1, oz - 3.05, 0.9, 0.9, 0.36, "emissive"),
            cube(ox + 0.75, oy - 1.1, oz - 3.05, 0.9, 0.9, 0.36, "emissive"),
            cube(ox - 1.5, oy - 0.95, oz - 3.22, 0.35, 0.5, 0.2, "secondary"),
            cube(ox + 1.15, oy - 0.95, oz - 3.22, 0.35, 0.5, 0.2, "secondary"),
            # Sleek spotted body + glowing dorsal magma spine
            cube(ox - 1.55, oy + 0.35, oz - 0.25, 3.1, 1.85, 4.75, "primary"),
            cube(ox - 1.15, oy + 1.95, oz - 0.1, 2.3, 0.45, 4.35, "accent"),
            cube(ox - 0.55, oy - 0.35, oz + 0.2, 1.1, 0.9, 1.2, "emissive"),
            cube(ox - 0.55, oy - 0.35, oz + 1.9, 1.1, 0.9, 1.2, "emissive"),
            cube(ox - 0.5, oy - 0.25, oz + 3.4, 1.0, 0.8, 1.0, "emissive"),
        ], pivot=[ox, oy, oz]),
        bone("leg_fl", [cube(ox - 2.95, oy + 1.15, oz + 0.05, 1.5, 1.0, 1.05, "accent"), cube(ox - 3.2, oy + 1.65, oz - 0.35, 0.9, 0.45, 0.9, "secondary")], pivot=[ox - 1.55, oy + 1.15, oz + 0.55]),
        bone("leg_fr", [cube(ox + 1.45, oy + 1.15, oz + 0.05, 1.5, 1.0, 1.05, "accent"), cube(ox + 2.3, oy + 1.65, oz - 0.35, 0.9, 0.45, 0.9, "secondary")], pivot=[ox + 1.55, oy + 1.15, oz + 0.55]),
        bone("leg_bl", [cube(ox - 2.95, oy + 1.15, oz + 2.8, 1.5, 1.0, 1.05, "accent"), cube(ox - 3.2, oy + 1.65, oz + 2.4, 0.9, 0.45, 0.9, "secondary")], pivot=[ox - 1.55, oy + 1.15, oz + 3.3]),
        bone("leg_br", [cube(ox + 1.45, oy + 1.15, oz + 2.8, 1.5, 1.0, 1.05, "accent"), cube(ox + 2.3, oy + 1.65, oz + 2.4, 0.9, 0.45, 0.9, "secondary")], pivot=[ox + 1.55, oy + 1.15, oz + 3.3]),
        bone("tail", [
            # 3-segment curled flame gecko tail
            cube(ox - 1.05, oy + 0.55, oz + 4.3, 2.1, 1.25, 2.6, "primary", rotation=[0, 12, 0]),
            cube(ox - 0.85, oy + 0.65, oz + 6.7, 1.7, 1.1, 2.3, "emissive", rotation=[0, 26, 0]),
            cube(ox - 0.6, oy + 0.85, oz + 8.6, 1.2, 0.9, 1.6, "accent", rotation=[0, 42, 0]),
        ], pivot=[ox, oy + 1.0, oz + 4.3]),
    ]


# ---------------------------------------------------------------------------
# 5. MASKS & FACE ACCESSORIES (12 individually redesigned)
# ---------------------------------------------------------------------------

def build_face_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    if cid == "face_visor":
        return [bone("root", [
            # Wraparound AR chassis + chamfered corners + glowing holographic lens
            cube(-4.45, -5.3, -4.95, 8.9, 2.3, 1.05, "primary"),
            cube(-4.65, -5.1, -4.65, 9.3, 1.9, 0.65, "secondary"),
            cube(-3.95, -4.9, -5.22, 7.9, 1.5, 0.42, "emissive"),
            # Brow notch & subtle scanline bars
            cube(-1.0, -5.45, -5.08, 2.0, 0.5, 0.65, "accent"),
            cube(-3.6, -4.5, -5.32, 2.2, 0.28, 0.22, "accent"),
            # Side temples + illuminated audio ear pods + boom mic
            cube(-4.72, -4.85, -4.2, 0.6, 1.35, 5.8, "secondary"),
            cube(4.12, -4.85, -4.2, 0.6, 1.35, 5.8, "secondary"),
            cube(-5.15, -5.3, -2.1, 0.78, 2.3, 2.3, "accent"),
            cube(4.37, -5.3, -2.1, 0.78, 2.3, 2.3, "accent"),
            cube(-5.32, -4.7, -1.5, 0.32, 1.1, 1.1, "emissive"),
            cube(5.0, -4.7, -1.5, 0.32, 1.1, 1.1, "emissive"),
            cube(4.2, -3.2, -4.4, 0.38, 0.38, 3.2, "accent"),
            cube(2.2, -3.2, -4.75, 2.2, 0.38, 0.38, "emissive"),
        ])]

    if cid == "face_shades":
        return [bone("root", [
            # Double-rimmed geometric lenses + sculpted nose bridge + glints
            cube(-4.35, -4.95, -4.85, 3.7, 2.0, 0.72, "secondary"),
            cube(0.65, -4.95, -4.85, 3.7, 2.0, 0.72, "secondary"),
            cube(-4.5, -5.12, -4.7, 9.0, 0.45, 0.52, "accent"),
            cube(-0.8, -4.55, -4.78, 1.6, 0.65, 0.52, "accent"),
            # Crisp diagonal pixel specular glints across lenses
            cube(-3.9, -4.6, -5.05, 1.1, 0.42, 0.25, "emissive"),
            cube(-3.3, -4.2, -5.05, 1.0, 0.42, 0.25, "emissive"),
            cube(1.1, -4.6, -5.05, 1.1, 0.42, 0.25, "emissive"),
            cube(1.7, -4.2, -5.05, 1.0, 0.42, 0.25, "emissive"),
            # Tapered temple arms curving behind ears
            cube(-4.48, -4.6, -4.2, 0.45, 0.65, 5.4, "secondary"),
            cube(4.03, -4.6, -4.2, 0.45, 0.65, 5.4, "secondary"),
            cube(-4.55, -4.6, -3.8, 0.5, 0.75, 0.85, "accent"),
            cube(4.05, -4.6, -3.8, 0.5, 0.75, 0.85, "accent"),
        ])]

    if cid == "face_kitsune_mask":
        return [bone("root", [
            # Curved porcelain fox face + sculpted cheek flares + tapered muzzle
            cube(-4.4, -7.35, -4.95, 8.8, 6.1, 0.85, "primary"),
            cube(-4.95, -5.0, -4.75, 1.0, 2.8, 0.7, "primary", rotation=[0, 0, -14]),
            cube(3.95, -5.0, -4.75, 1.0, 2.8, 0.7, "primary", rotation=[0, 0, 14]),
            cube(-2.5, -1.75, -5.3, 5.0, 1.9, 1.25, "primary"),
            cube(-1.5, -0.5, -5.65, 3.0, 1.0, 1.0, "primary"),
            cube(-0.6, -0.55, -5.85, 1.2, 0.65, 0.4, "secondary"),
            # Glowing fox eye slits + brow markings + whisker stripes
            cube(-3.45, -4.7, -5.18, 2.15, 0.95, 0.4, "emissive", rotation=[0, 0, -12]),
            cube(1.3, -4.7, -5.18, 2.15, 0.95, 0.4, "emissive", rotation=[0, 0, 12]),
            cube(-3.6, -3.3, -5.1, 1.6, 0.38, 0.3, "accent"),
            cube(2.0, -3.3, -5.1, 1.6, 0.38, 0.3, "accent"),
            cube(-1.05, -7.0, -5.18, 2.1, 1.6, 0.42, "accent", rotation=[0, 0, 45]),
            # Tall painted fox ears + glowing inner ear + side cord tassels
            cube(-4.05, -9.55, -4.85, 2.1, 2.4, 0.78, "primary"),
            cube(1.95, -9.55, -4.85, 2.1, 2.4, 0.78, "primary"),
            cube(-3.55, -9.15, -5.05, 1.1, 1.65, 0.38, "accent"),
            cube(2.45, -9.15, -5.05, 1.1, 1.65, 0.38, "accent"),
            cube(-4.6, -4.8, -4.3, 0.45, 0.55, 8.8, "accent"),
            cube(4.15, -4.8, -4.3, 0.45, 0.55, 8.8, "accent"),
        ])]

    if cid == "face_plague_beak":
        return [bone("root", [
            # Full leather cowl mask + stitched forehead crest + rear strap
            cube(-4.5, -6.5, -4.85, 9.0, 5.6, 1.05, "secondary"),
            cube(-4.65, -4.7, -4.3, 0.5, 1.1, 8.8, "secondary"),
            cube(4.15, -4.7, -4.3, 0.5, 1.1, 8.8, "secondary"),
            cube(-4.4, -4.8, 4.1, 8.8, 1.2, 0.55, "accent"),
            # Multi-segment curved stitched alchemist beak + brass bands
            cube(-1.95, -4.75, -7.9, 3.9, 2.95, 3.3, "primary"),
            cube(-1.7, -4.55, -7.2, 3.4, 2.8, 0.5, "accent"),
            cube(-1.35, -3.9, -10.55, 2.7, 2.1, 2.9, "primary", rotation=[14, 0, 0]),
            cube(-1.25, -3.55, -9.9, 2.5, 2.0, 0.48, "accent", rotation=[14, 0, 0]),
            cube(-0.8, -3.05, -12.6, 1.6, 1.45, 2.35, "accent", rotation=[26, 0, 0]),
            cube(-0.45, -2.5, -13.9, 0.9, 0.9, 1.5, "secondary", rotation=[36, 0, 0]),
            # Recessed round glowing amber goggles with thick brass rims
            cube(-3.65, -5.25, -5.25, 2.2, 2.2, 0.68, "accent"),
            cube(1.45, -5.25, -5.25, 2.2, 2.2, 0.68, "accent"),
            cube(-3.25, -4.85, -5.48, 1.4, 1.4, 0.38, "emissive"),
            cube(1.85, -4.85, -5.48, 1.4, 1.4, 0.38, "emissive"),
        ])]

    if cid == "face_oni_half_mask":
        return [bone("root", [
            # Fierce sculpted demon jaw plate + cheek flares + chin crest
            cube(-4.55, -3.85, -5.05, 9.1, 3.85, 1.25, "primary"),
            cube(-5.15, -3.6, -4.75, 1.1, 2.8, 1.1, "secondary"),
            cube(4.05, -3.6, -4.75, 1.1, 2.8, 1.1, "secondary"),
            cube(-2.2, -0.5, -5.25, 4.4, 1.0, 1.1, "accent"),
            # Iconic curving ivory tusks / fangs
            cube(-3.95, -4.65, -5.6, 1.25, 2.65, 0.72, "emissive", rotation=[-12, 0, -14]),
            cube(2.7, -4.65, -5.6, 1.25, 2.65, 0.72, "emissive", rotation=[-12, 0, 14]),
            cube(-4.3, -5.5, -5.75, 0.75, 1.2, 0.55, "emissive", rotation=[-20, 0, -24]),
            cube(3.55, -5.5, -5.75, 0.75, 1.2, 0.55, "emissive", rotation=[-20, 0, 24]),
            # Grinning gold fangs & grimace bar
            cube(-1.85, -2.75, -5.52, 3.7, 1.25, 0.62, "accent"),
            cube(-1.45, -2.4, -5.68, 0.65, 0.85, 0.35, "emissive"),
            cube(0.8, -2.4, -5.68, 0.65, 0.85, 0.35, "emissive"),
            cube(-4.85, -3.25, -4.2, 0.55, 1.35, 5.2, "secondary"),
            cube(4.3, -3.25, -4.2, 0.55, 1.35, 5.2, "secondary"),
        ])]

    if cid == "face_cyber_respirator":
        return [bone("root", [
            # Angled armored nose/mouth chassis + glowing intake vent slats
            cube(-3.55, -3.5, -5.45, 7.1, 3.35, 1.85, "secondary"),
            cube(-2.7, -4.05, -5.05, 5.4, 0.85, 1.2, "primary"),
            cube(-2.35, -2.55, -5.85, 4.7, 1.4, 0.52, "emissive"),
            cube(-2.45, -2.0, -6.0, 4.9, 0.38, 0.25, "secondary"),
            # Dual chunky angled HEPA filter canisters + neon ring rims
            cube(-4.85, -2.9, -5.15, 1.9, 2.25, 2.1, "primary"),
            cube(2.95, -2.9, -5.15, 1.9, 2.25, 2.1, "primary"),
            cube(-5.1, -2.6, -4.85, 0.45, 1.65, 1.5, "emissive"),
            cube(4.65, -2.6, -4.85, 0.45, 1.65, 1.5, "emissive"),
            cube(-4.65, -3.1, -4.4, 0.6, 2.6, 0.6, "accent"),
            cube(4.05, -3.1, -4.4, 0.6, 2.6, 0.6, "accent"),
            # Rear braided wrap straps & buckle
            cube(-4.65, -2.65, -3.8, 0.52, 1.0, 5.2, "accent"),
            cube(4.13, -2.65, -3.8, 0.52, 1.0, 5.2, "accent"),
        ])]

    if cid == "face_brass_goggles":
        return [bone("root", [
            # Buckled leather headband encircling head + side rivet clasps
            cube(-4.65, -5.05, -4.65, 9.3, 1.45, 9.3, "secondary"),
            cube(-4.82, -5.2, -1.0, 0.5, 1.75, 2.0, "accent"),
            cube(4.32, -5.2, -1.0, 0.5, 1.75, 2.0, "accent"),
            cube(-1.1, -5.2, 4.45, 2.2, 1.75, 0.45, "accent"),
            # Twin thick machined brass lens barrels + knurled bezel rings + glass lenses
            cube(-4.05, -5.75, -5.45, 3.2, 3.2, 1.45, "primary"),
            cube(0.85, -5.75, -5.45, 3.2, 3.2, 1.45, "primary"),
            cube(-4.2, -5.9, -5.25, 3.5, 0.48, 1.15, "accent"),
            cube(0.7, -5.9, -5.25, 3.5, 0.48, 1.15, "accent"),
            cube(-3.45, -5.15, -5.78, 2.0, 2.0, 0.52, "emissive"),
            cube(1.45, -5.15, -5.78, 2.0, 2.0, 0.52, "emissive"),
            # Adjustable hinged nose bridge + screw pin
            cube(-0.95, -4.7, -5.3, 1.9, 0.9, 0.85, "accent"),
            cube(-0.4, -4.95, -5.55, 0.8, 1.3, 0.4, "secondary"),
            # Mini loupe flip lens on right barrel
            cube(3.75, -5.5, -5.85, 1.0, 1.4, 0.5, "accent"),
        ])]

    if cid == "face_monocle_chain":
        return [bone("root", [
            # Ornate octagonal gold monocle bezel + curved brow clip + clear lens
            *vertical_ring_cubes(cube, 2.2, -3.85, -4.95, 1.45, 8, 0.48, 0.52, "primary", "accent", "z"),
            cube(1.25, -4.8, -5.08, 1.9, 1.9, 0.32, "emissive"),
            # Sculpted brow arc on opposite side
            cube(-3.95, -5.55, -4.75, 2.9, 0.58, 0.45, "secondary"),
            # Multi-link draped gold chain curving down past ear
            cube(3.65, -3.3, -4.85, 0.55, 1.1, 0.5, "accent"),
            cube(3.75, -2.25, -4.75, 0.55, 1.1, 0.5, "primary"),
            cube(3.65, -1.25, -4.65, 0.55, 1.05, 0.5, "accent"),
            cube(3.55, -0.45, -4.55, 0.58, 0.58, 1.6, "primary"),
            cube(3.7, -0.65, -3.0, 0.58, 0.58, 1.6, "accent"),
            cube(3.8, -1.05, -1.45, 0.58, 0.58, 1.4, "primary"),
            # Tiny glowing clasp charm at ear hook
            cube(3.75, -1.55, -0.25, 0.72, 1.05, 0.72, "emissive"),
        ])]

    if cid == "face_masquerade_domino":
        return [bone("root", [
            # Sculpted velvet ballroom mask + swept wing flares + gold trim
            cube(-4.7, -5.9, -4.95, 9.4, 2.9, 0.72, "primary"),
            cube(-4.8, -6.1, -5.05, 9.6, 0.45, 0.5, "accent"),
            cube(-4.8, -3.2, -5.05, 9.6, 0.42, 0.5, "accent"),
            # Swept jeweled butterfly temple wings
            cube(-6.3, -7.2, -4.82, 2.4, 2.2, 0.55, "accent", rotation=[0, 0, -24]),
            cube(-7.3, -8.3, -4.78, 1.8, 1.8, 0.48, "emissive", rotation=[0, 0, -34]),
            cube(3.9, -7.2, -4.82, 2.4, 2.2, 0.55, "accent", rotation=[0, 0, 24]),
            cube(5.5, -8.3, -4.78, 1.8, 1.8, 0.48, "emissive", rotation=[0, 0, 34]),
            # Eye cutouts + gilded crown finial
            cube(-3.3, -4.85, -5.18, 1.9, 1.05, 0.32, "emissive"),
            cube(1.4, -4.85, -5.18, 1.9, 1.05, 0.32, "emissive"),
            *bezel_gem(cube, 0.0, -6.85, -5.05, 1.25, 1.65, 0.42, "accent", "emissive", "north"),
            cube(-4.65, -4.75, -4.3, 0.42, 0.65, 8.8, "accent"),
            cube(4.23, -4.75, -4.3, 0.42, 0.65, 8.8, "accent"),
        ])]

    if cid == "face_crystal_visor":
        return [bone("root", [
            # Multi-faceted prism blindfold plates
            cube(-4.7, -5.5, -5.05, 9.4, 2.75, 0.95, "primary"),
            cube(-3.8, -5.25, -5.3, 7.6, 2.2, 0.52, "emissive"),
            cube(-1.1, -5.8, -5.45, 2.2, 3.2, 0.68, "accent"),
            # Flared sharp crystal temple shards on both sides
            cube(-5.8, -6.6, -4.85, 2.0, 2.0, 0.82, "emissive", rotation=[0, 0, -18]),
            cube(-7.0, -7.8, -4.7, 1.6, 1.8, 0.7, "accent", rotation=[0, 0, -28]),
            cube(3.8, -6.6, -4.85, 2.0, 2.0, 0.82, "emissive", rotation=[0, 0, 18]),
            cube(5.4, -7.8, -4.7, 1.6, 1.8, 0.7, "accent", rotation=[0, 0, 28]),
            # Nose bridge bevel + side temple brackets
            cube(-1.7, -3.25, -5.25, 3.4, 0.95, 0.62, "accent"),
            cube(-4.9, -4.9, -4.2, 0.62, 1.3, 3.8, "accent"),
            cube(4.28, -4.9, -4.2, 0.62, 1.3, 3.8, "accent"),
            cube(-4.85, -4.6, -0.5, 0.55, 0.72, 4.9, "secondary"),
            cube(4.3, -4.6, -0.5, 0.55, 0.72, 4.9, "secondary"),
        ])]

    if cid == "face_phantom_scarf":
        return [bone("root", [
            # High wrapped multi-fold scarf collar covering lower face & neck
            cube(-4.55, -3.25, -4.8, 9.1, 3.4, 9.6, "primary"),
            cube(-4.75, -0.55, -4.95, 9.5, 1.45, 9.9, "accent"),
            cube(-4.65, -2.0, -4.92, 9.3, 0.55, 9.84, "secondary"),
            # Glowing front stitched sigil stripe
            cube(-1.75, -2.65, -5.12, 3.5, 0.85, 0.42, "emissive"),
            cube(-0.55, -1.65, -5.12, 1.1, 1.1, 0.42, "accent", rotation=[0, 0, 45]),
            # Sculpted layered back trailing scarf tails (3 segments each!)
            cube(-2.9, 0.5, 4.5, 2.4, 3.4, 0.88, "primary", rotation=[14, 0, -6]),
            cube(-3.2, 3.6, 5.1, 2.2, 3.2, 0.78, "accent", rotation=[20, 0, -10]),
            cube(-3.4, 6.4, 5.9, 1.8, 2.0, 0.68, "emissive", rotation=[26, 0, -14]),
            cube(0.7, 0.5, 4.5, 2.3, 2.9, 0.88, "accent", rotation=[18, 0, 10]),
            cube(1.1, 3.1, 5.2, 2.0, 2.8, 0.78, "primary", rotation=[24, 0, 14]),
            cube(1.5, 5.6, 6.0, 1.6, 1.8, 0.68, "emissive", rotation=[30, 0, 18]),
        ])]

    # face_owl_masquerade
    return [bone("root", [
        # Layered feathered owl brow mask + curved beak bridge
        cube(-4.6, -6.3, -4.95, 9.2, 3.7, 0.82, "primary"),
        cube(-0.9, -4.1, -5.65, 1.8, 2.15, 1.0, "accent"),
        cube(-0.6, -2.4, -5.85, 1.2, 0.9, 0.8, "secondary"),
        # Deep owl eye bezels + glowing amber optics
        cube(-3.75, -5.55, -5.25, 2.4, 2.4, 0.55, "secondary"),
        cube(1.35, -5.55, -5.25, 2.4, 2.4, 0.55, "secondary"),
        cube(-3.35, -5.15, -5.45, 1.6, 1.6, 0.35, "emissive"),
        cube(1.75, -5.15, -5.45, 1.6, 1.6, 0.35, "emissive"),
        # Swept multi-layer feathery horn tufts on both sides
        cube(-5.1, -7.8, -4.75, 2.5, 1.9, 0.72, "secondary", rotation=[0, 0, -18]),
        cube(-6.3, -8.9, -4.6, 2.0, 1.4, 0.62, "accent", rotation=[0, 0, -28]),
        cube(2.6, -7.8, -4.75, 2.5, 1.9, 0.72, "secondary", rotation=[0, 0, 18]),
        cube(4.3, -8.9, -4.6, 2.0, 1.4, 0.62, "accent", rotation=[0, 0, 28]),
        cube(-4.65, -4.8, -4.3, 0.45, 0.65, 8.8, "accent"),
        cube(4.2, -4.8, -4.3, 0.45, 0.65, 8.8, "accent"),
    ])]
