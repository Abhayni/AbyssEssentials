#!/usr/bin/env python3
"""
Abyss Essentials — Premium v2 Individual 3D Model Sculpting (Part 2 of 2: 44/105).

Categories covered:
  - capes               (8)
  - auras_effects       (10)  (pure 3D sculpted .geo.json models — no particle VFX engine)
  - fantasy_helmets     (8)
  - companions          (8)
  - special_accessories (10)
"""

from __future__ import annotations

import math
from typing import Any, Callable, Dict, List

from cosmetics_v2_part1 import bezel_gem, ring_cubes, vertical_ring_cubes


def _cape_mantle_clasp(
    cube: Callable[..., Dict[str, Any]],
    mantle_reg: str = "secondary",
    clasp_reg: str = "accent",
    gem_reg: str = "emissive",
) -> List[Dict[str, Any]]:
    """Tailored shoulder mantle collar with front chain & twin medallion clasps."""
    return [
        cube(-5.2, -0.35, 1.9, 10.4, 1.75, 1.5, mantle_reg),
        cube(-5.0, -0.35, -2.15, 1.85, 1.15, 4.35, mantle_reg),
        cube(3.15, -0.35, -2.15, 1.85, 1.15, 4.35, mantle_reg),
        cube(-3.4, 0.05, -2.28, 6.8, 0.55, 0.35, clasp_reg),
        cube(-4.2, -0.1, -2.42, 1.3, 1.3, 0.42, clasp_reg),
        cube(2.9, -0.1, -2.42, 1.3, 1.3, 0.42, clasp_reg),
        cube(-0.55, 0.0, -2.5, 1.1, 0.72, 0.38, gem_reg),
    ]


# ---------------------------------------------------------------------------
# 6. CAPES (8 individually redesigned)
# ---------------------------------------------------------------------------

def build_cape_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    if cid == "cape_abyss_wave":
        return [
            bone("root", [
                *_cape_mantle_clasp(cube, "secondary", "accent", "emissive"),
                cube(-4.9, 1.2, 2.2, 9.8, 6.8, 0.85, "primary"),
                cube(-4.4, 1.4, 1.95, 8.8, 6.4, 0.35, "secondary"),  # inner lining depth
                cube(-5.15, 1.3, 2.15, 0.55, 6.6, 0.95, "accent"),
                cube(4.6, 1.3, 2.15, 0.55, 6.6, 0.95, "accent"),
                cube(-1.5, 2.4, 2.92, 3.0, 4.8, 0.42, "emissive"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.1, 7.8, 2.2, 10.2, 6.8, 0.85, "primary"),
                cube(-4.6, 7.8, 1.95, 9.2, 6.4, 0.35, "secondary"),
                cube(-5.35, 7.8, 2.15, 0.55, 6.6, 0.95, "accent"),
                cube(4.8, 7.8, 2.15, 0.55, 6.6, 0.95, "accent"),
                # Scalloped luminous wave hem
                cube(-5.3, 14.3, 2.1, 2.6, 2.0, 1.0, "emissive"),
                cube(-2.6, 14.4, 2.1, 5.2, 2.6, 1.0, "emissive"),
                cube(2.7, 14.3, 2.1, 2.6, 2.0, 1.0, "emissive"),
                cube(-1.8, 8.2, 2.92, 3.6, 5.6, 0.45, "accent"),
                cube(-0.8, 9.6, 3.12, 1.6, 2.2, 0.35, "emissive"),
            ], pivot=[0, 7.8, 2.3]),
        ]

    if cid == "cape_magma":
        return [
            bone("root", [
                *_cape_mantle_clasp(cube, "secondary", "emissive", "accent"),
                # Volcanic shoulder rock pauldrons
                cube(-5.8, -0.7, 1.4, 2.2, 2.4, 2.6, "secondary"),
                cube(3.6, -0.7, 1.4, 2.2, 2.4, 2.6, "secondary"),
                cube(-4.8, 1.5, 2.2, 9.6, 6.5, 0.95, "primary"),
                cube(-1.6, 2.4, 2.98, 3.2, 5.4, 0.42, "emissive"),
                cube(-4.4, 4.0, 2.92, 1.6, 2.2, 0.38, "accent"),
                cube(2.8, 3.2, 2.92, 1.6, 2.6, 0.38, "accent"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.0, 7.8, 2.2, 10.0, 6.3, 0.95, "primary"),
                cube(-1.5, 7.8, 2.98, 3.0, 5.6, 0.45, "emissive"),
                cube(-3.8, 9.4, 2.92, 1.3, 3.2, 0.4, "emissive"),
                cube(2.5, 8.8, 2.92, 1.3, 3.4, 0.4, "emissive"),
                # Jagged obsidian & molten magma drip hem
                cube(-5.0, 13.8, 2.1, 2.3, 2.9, 1.05, "emissive"),
                cube(-2.3, 13.8, 2.1, 1.6, 1.8, 0.95, "secondary"),
                cube(-0.9, 13.8, 2.1, 2.0, 3.9, 1.05, "emissive"),
                cube(1.4, 13.8, 2.1, 1.4, 1.9, 0.95, "secondary"),
                cube(2.9, 13.8, 2.1, 2.2, 3.0, 1.05, "emissive"),
            ], pivot=[0, 7.8, 2.3]),
        ]

    if cid == "cape_sakura":
        return [
            bone("root", [
                *_cape_mantle_clasp(cube, "accent", "secondary", "emissive"),
                cube(-4.7, 1.4, 2.2, 9.4, 6.6, 0.78, "primary"),
                cube(-4.2, 1.6, 1.98, 8.4, 6.2, 0.32, "accent"),
                # Embroidered diagonal blossom branch motif
                cube(-3.6, 2.4, 2.86, 6.2, 0.65, 0.32, "secondary", rotation=[0, 0, -24]),
                cube(-2.2, 4.4, 2.88, 1.5, 1.5, 0.35, "emissive", rotation=[0, 0, 45]),
                cube(2.2, 2.6, 2.88, 1.3, 1.3, 0.35, "accent", rotation=[0, 0, 45]),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.6, 7.8, 2.2, 11.2, 5.9, 0.78, "primary"),
                cube(-5.0, 13.4, 2.1, 10.0, 2.2, 0.85, "accent"),
                cube(-3.2, 15.3, 2.1, 6.4, 1.4, 0.85, "emissive"),
                cube(-2.6, 10.0, 2.86, 1.9, 1.9, 0.38, "emissive", rotation=[0, 0, 45]),
                cube(1.4, 8.6, 2.86, 1.7, 1.7, 0.38, "accent", rotation=[0, 0, 45]),
                cube(0.0, 12.0, 2.86, 1.5, 1.5, 0.38, "emissive", rotation=[0, 0, 45]),
                # Hanging silk petal tassels
                cube(-5.4, 15.2, 2.2, 0.75, 1.8, 0.6, "emissive"),
                cube(4.65, 15.2, 2.2, 0.75, 1.8, 0.6, "emissive"),
            ], pivot=[0, 7.8, 2.3]),
        ]

    if cid == "cape_royal_ermine":
        return [
            bone("root", [
                # Plush broad royal ermine fur mantle + gold clasp & crimson jewel
                cube(-6.3, -0.5, -2.45, 12.6, 2.45, 5.9, "accent"),
                cube(-5.8, 1.7, 2.2, 11.6, 6.8, 1.0, "primary"),
                cube(-5.0, 1.8, 1.92, 10.0, 6.6, 0.38, "secondary"),
                # Classic black ermine spots on the fur collar
                cube(-4.8, 0.2, 3.2, 0.75, 0.9, 0.32, "secondary"),
                cube(-2.4, 0.6, 3.2, 0.75, 0.9, 0.32, "secondary"),
                cube(1.8, 0.6, 3.2, 0.75, 0.9, 0.32, "secondary"),
                cube(4.2, 0.2, 3.2, 0.75, 0.9, 0.32, "secondary"),
                *bezel_gem(cube, 0.0, 0.6, -2.55, 2.4, 1.25, 0.45, "secondary", "emissive", "north"),
                cube(-0.85, 3.4, 3.02, 1.7, 4.0, 0.42, "accent"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-6.0, 8.3, 2.2, 12.0, 7.6, 1.0, "primary"),
                cube(-6.2, 15.6, 2.0, 12.4, 2.3, 1.35, "accent"),
                cube(-5.4, 8.3, 1.92, 10.8, 7.4, 0.38, "secondary"),
                # Ermine spots along bottom hem & gold royal stripe
                cube(-4.2, 16.2, 3.15, 0.8, 1.05, 0.35, "secondary"),
                cube(-1.5, 16.2, 3.15, 0.8, 1.05, 0.35, "secondary"),
                cube(1.0, 16.2, 3.15, 0.8, 1.05, 0.35, "secondary"),
                cube(3.5, 16.2, 3.15, 0.8, 1.05, 0.35, "secondary"),
                cube(-0.9, 8.3, 3.02, 1.8, 7.2, 0.42, "accent"),
                cube(-1.2, 11.4, 3.2, 2.4, 2.4, 0.38, "emissive", rotation=[0, 0, 45]),
            ], pivot=[0, 8.3, 2.3]),
        ]

    if cid == "cape_starlight_cloak":
        return [
            bone("root", [
                *_cape_mantle_clasp(cube, "primary", "accent", "emissive"),
                cube(-4.9, 1.5, 2.2, 9.8, 6.8, 0.78, "secondary"),
                cube(-4.5, 1.7, 1.98, 9.0, 6.4, 0.32, "primary"),
                # Constellation glowing stars + delicate linking lines
                cube(-2.8, 3.0, 2.86, 1.15, 1.15, 0.32, "emissive", rotation=[0, 0, 45]),
                cube(1.8, 4.6, 2.86, 1.25, 1.25, 0.32, "emissive", rotation=[0, 0, 45]),
                cube(-0.4, 6.0, 2.86, 0.9, 0.9, 0.3, "accent", rotation=[0, 0, 45]),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.8, 8.2, 2.2, 11.6, 8.4, 0.78, "secondary"),
                cube(-6.0, 16.1, 2.1, 12.0, 0.9, 0.95, "accent"),
                # Crescent moon & dense starlight constellation field
                cube(-2.2, 9.4, 2.86, 1.5, 1.5, 0.36, "emissive", rotation=[0, 0, 45]),
                cube(2.4, 11.0, 2.86, 1.7, 1.7, 0.36, "emissive", rotation=[0, 0, 45]),
                cube(-3.8, 13.5, 2.86, 1.4, 1.4, 0.36, "accent", rotation=[0, 0, 45]),
                cube(0.5, 14.3, 2.86, 1.5, 1.5, 0.36, "emissive", rotation=[0, 0, 45]),
                cube(4.0, 14.0, 2.86, 1.0, 1.0, 0.32, "accent", rotation=[0, 0, 45]),
                cube(-1.0, 12.2, 2.86, 0.9, 0.9, 0.32, "emissive"),
            ], pivot=[0, 8.2, 2.3]),
        ]

    if cid == "cape_ranger_cloak":
        return [
            bone("root", [
                # Hooded draped forest cowl wrapping over shoulders
                cube(-5.2, -0.5, -2.35, 10.4, 2.8, 5.5, "primary"),
                cube(-4.2, -1.5, 1.8, 8.4, 1.4, 2.2, "primary"),  # folded resting hood
                cube(-3.6, -1.1, 3.6, 7.2, 0.9, 0.8, "secondary"),
                cube(-4.6, 2.2, 2.2, 9.2, 5.8, 0.82, "primary"),
                cube(-4.8, 2.2, 2.15, 0.55, 5.6, 0.9, "secondary"),
                cube(4.25, 2.2, 2.15, 0.55, 5.6, 0.9, "secondary"),
                # Leather leaf brooch clasp on chest
                *bezel_gem(cube, 0.0, 1.3, -2.5, 1.8, 1.25, 0.42, "accent", "emissive", "north"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                cube(-5.0, 7.8, 2.2, 10.0, 6.4, 0.82, "secondary"),
                cube(-5.15, 7.8, 2.15, 0.55, 6.4, 0.9, "accent"),
                cube(4.6, 7.8, 2.15, 0.55, 6.4, 0.9, "accent"),
                # Tailored split-tail scout hem
                cube(-5.0, 14.0, 2.2, 3.8, 2.8, 0.82, "primary"),
                cube(1.2, 14.0, 2.2, 3.8, 2.8, 0.82, "primary"),
                cube(-4.6, 16.5, 2.2, 2.4, 1.3, 0.78, "accent"),
                cube(2.2, 16.5, 2.2, 2.4, 1.3, 0.78, "accent"),
                cube(-0.8, 9.4, 2.95, 1.6, 3.4, 0.36, "accent"),
            ], pivot=[0, 7.8, 2.3]),
        ]

    if cid == "cape_phantom_tattered":
        return [
            bone("root", [
                *_cape_mantle_clasp(cube, "secondary", "accent", "emissive"),
                cube(-5.0, 1.5, 2.28, 10.0, 6.4, 0.65, "primary"),
                cube(-5.4, 1.4, 2.18, 1.2, 5.2, 0.55, "secondary", rotation=[0, 0, -10]),
                cube(4.2, 1.4, 2.18, 1.2, 5.2, 0.55, "secondary", rotation=[0, 0, 10]),
                cube(-0.9, 3.0, 2.85, 1.8, 4.2, 0.35, "emissive"),
            ], pivot=[0, 0.5, 2.3]),
            bone("cape_lower", [
                # Five staggered torn spectral ribbons
                cube(-4.9, 7.8, 2.28, 2.0, 8.8, 0.62, "primary", rotation=[0, 0, -4]),
                cube(-2.7, 7.8, 2.35, 1.6, 6.4, 0.58, "accent"),
                cube(-1.1, 7.8, 2.28, 2.2, 10.6, 0.62, "secondary"),
                cube(1.2, 7.8, 2.35, 1.6, 6.9, 0.58, "accent"),
                cube(2.9, 7.8, 2.28, 2.0, 8.2, 0.62, "primary", rotation=[0, 0, 4]),
                # Glowing tattered tips
                cube(-4.8, 16.0, 2.2, 1.6, 1.9, 0.52, "emissive", rotation=[0, 0, -8]),
                cube(-0.85, 17.6, 2.2, 1.7, 2.4, 0.52, "emissive"),
                cube(3.2, 15.4, 2.2, 1.5, 1.8, 0.52, "emissive", rotation=[0, 0, 8]),
            ], pivot=[0, 7.8, 2.3]),
        ]

    # cape_gilded_banner
    return [
        bone("root", [
            # Ornate gilded crossbar rod + twin glowing orb finials
            cube(-6.1, -0.35, 1.95, 12.2, 1.25, 1.45, "accent"),
            cube(-6.75, -0.75, 1.9, 1.3, 2.05, 1.6, "emissive"),
            cube(5.45, -0.75, 1.9, 1.3, 2.05, 1.6, "emissive"),
            cube(-4.9, 0.9, 2.3, 9.8, 7.0, 0.82, "primary"),
            cube(-5.15, 0.9, 2.25, 0.6, 7.0, 0.92, "accent"),
            cube(4.55, 0.9, 2.25, 0.6, 7.0, 0.92, "accent"),
            # Hanging gilded emblem crest & chest clasp
            *bezel_gem(cube, 0.0, 4.4, 3.08, 2.2, 2.8, 0.42, "accent", "emissive", "south"),
            cube(-3.4, 0.0, -2.25, 6.8, 0.55, 0.35, "accent"),
        ], pivot=[0, 0.5, 2.3]),
        bone("cape_lower", [
            cube(-4.9, 7.8, 2.3, 9.8, 6.0, 0.82, "primary"),
            cube(-5.15, 7.8, 2.25, 0.6, 6.0, 0.92, "accent"),
            cube(4.55, 7.8, 2.25, 0.6, 6.0, 0.92, "accent"),
            # Tapered royal pennant chevron + bottom finial tassel
            cube(-3.6, 13.6, 2.3, 7.2, 2.4, 0.82, "accent"),
            cube(-2.1, 15.8, 2.3, 4.2, 2.0, 0.82, "primary"),
            cube(-0.9, 17.6, 2.25, 1.8, 2.2, 0.92, "emissive"),
            cube(-1.2, 8.2, 2.98, 2.4, 5.2, 0.42, "accent"),
        ], pivot=[0, 7.8, 2.3]),
    ]


# ---------------------------------------------------------------------------
# 7. AURAS & EFFECTS (10 pure 3D geometric orbiting sculptures)
# ---------------------------------------------------------------------------

def build_aura_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    cubes: List[Dict[str, Any]] = []
    if cid == "fx_frost_orbit":
        # 6 sculpted ice crystal clusters + 8-segment delicate frost halo
        cubes += ring_cubes(cube, 0, 5.6, 0, 9.4, 9.4, 8, 0.55, 0.45, "primary", "accent", 0.55)
        for i in range(6):
            ang = math.radians(i * 60.0)
            x, z = math.cos(ang) * 9.8, math.sin(ang) * 9.8
            y = 1.6 + (i % 3) * 2.8
            cubes.append(cube(x - 0.75, y, z - 0.75, 1.5, 3.4, 1.5, "emissive" if i % 2 == 0 else "accent", rotation=[14, i * 60.0, 18]))
            cubes.append(cube(x - 0.4, y - 1.2, z - 0.4, 0.8, 1.4, 0.8, "primary", rotation=[14, i * 60.0, 18]))
    elif cid == "fx_sakura_drift":
        # 14 spiraling 3D curved blossom petals in double helix
        for i in range(14):
            ang = math.radians(i * 25.7)
            r = 9.0 + math.sin(i * 1.1) * 1.4
            x, z = math.cos(ang) * r, math.sin(ang) * r
            y = 0.6 + i * 0.92
            reg = ("primary", "accent", "emissive")[i % 3]
            cubes.append(cube(x - 1.2, y, z - 0.85, 2.4, 0.48, 1.65, reg, rotation=[18 + (i % 3) * 10, i * 28.0, 16 - (i % 2) * 32]))
    elif cid == "fx_ember_ring":
        # 12-segment blazing ring + 6 rising jagged ember shards
        cubes += ring_cubes(cube, 0, 12.2, 0, 9.6, 9.6, 12, 0.85, 0.78, "primary", "accent", 1.12)
        cubes += ring_cubes(cube, 0, 12.75, 0, 9.6, 9.6, 12, 0.45, 0.38, "emissive", None, 0.55)
        for i in range(6):
            ang = math.radians(i * 60.0)
            x, z = math.cos(ang) * 9.8, math.sin(ang) * 9.8
            y = 6.2 + (i % 3) * 2.1
            cubes.append(cube(x - 0.7, y, z - 0.7, 1.4, 2.8, 1.4, "emissive", rotation=[0, i * 60.0, 16]))
    elif cid == "fx_arcane_sigil":
        # Layered octagonal sacred spell circle + crossed rune star + hovering pylons
        cubes += ring_cubes(cube, 0, 14.0, 0, 10.6, 10.6, 12, 0.65, 0.52, "emissive", "accent", 1.14)
        cubes += ring_cubes(cube, 0, 14.0, 0, 7.6, 7.6, 8, 0.52, 0.45, "primary", "emissive", 1.05, 22.5)
        cubes += [
            cube(-10.4, 14.0, -0.75, 20.8, 0.42, 1.5, "emissive"),
            cube(-0.75, 14.0, -10.4, 1.5, 0.42, 20.8, "emissive"),
            cube(-7.4, 14.0, -0.55, 14.8, 0.42, 1.1, "accent", rotation=[0, 45, 0], pivot=[0, 14.2, 0]),
            cube(-7.4, 14.0, -0.55, 14.8, 0.42, 1.1, "accent", rotation=[0, -45, 0], pivot=[0, 14.2, 0]),
        ]
        for i in range(4):
            ang = math.radians(i * 90.0 + 45.0)
            x, z = math.cos(ang) * 10.6, math.sin(ang) * 10.6
            cubes.append(cube(x - 0.75, 10.6, z - 0.75, 1.5, 3.0, 1.5, "primary"))
    elif cid == "fx_aurora_ribbon":
        # Smooth undulating 14-segment northern-lights ribbon wrapping around player
        for i in range(14):
            ang = math.radians(i * (360.0 / 14.0))
            r = 10.0 + math.sin(ang * 2.0) * 0.9
            x, z = math.cos(ang) * r, math.sin(ang) * r
            y = 4.6 + math.sin(ang * 2.0) * 2.4
            reg = ("primary", "accent", "emissive")[i % 3]
            cubes.append(cube(x - 0.45, y, z - 2.3, 0.9, 1.15, 4.6, reg, rotation=[0, -math.degrees(ang), 0], pivot=[x, y + 0.55, z]))
    elif cid == "fx_thunder_orbit":
        # 4 sculpted zigzag lightning bolts + crackling node rings
        for i in range(4):
            ang_d = i * 90.0
            rad = math.radians(ang_d)
            bx, bz = math.cos(rad) * 9.8, math.sin(rad) * 9.8
            y0 = 1.4 + (i % 2) * 2.6
            cubes += [
                cube(bx - 0.55, y0, bz - 0.55, 1.1, 3.8, 1.1, "emissive", rotation=[0, -ang_d, -26]),
                cube(bx - 0.5, y0 + 2.8, bz - 0.5, 1.0, 3.2, 1.0, "accent", rotation=[0, -ang_d, 28]),
                cube(bx - 0.45, y0 + 5.2, bz - 0.45, 0.9, 2.6, 0.9, "emissive", rotation=[0, -ang_d, -22]),
                cube(bx - 0.9, y0 + 1.4, bz - 0.9, 1.8, 0.55, 1.8, "primary", rotation=[0, 45, 0]),
            ]
    elif cid == "fx_void_rift_shards":
        # 6 tall dark-matter obelisk shards with glowing core slits & broken top ring
        cubes += ring_cubes(cube, 0, 10.6, 0, 9.2, 9.2, 6, 0.65, 0.65, "accent", "emissive", 0.52)
        for i in range(6):
            ang_d = i * 60.0
            rad = math.radians(ang_d)
            x, z = math.cos(rad) * 10.2, math.sin(rad) * 10.2
            h = 5.4 + (i % 2) * 1.4
            cubes += [
                cube(x - 0.9, 0.6 + (i % 3) * 1.1, z - 0.55, 1.8, h, 1.1, "secondary", rotation=[0, -ang_d, 10 if i % 2 else -10]),
                cube(x - 0.5, 1.5 + (i % 3) * 1.1, z - 0.62, 1.0, h * 0.62, 1.24, "emissive", rotation=[0, -ang_d, 10 if i % 2 else -10]),
            ]
    elif cid == "fx_solar_corona":
        # 12-ray radiant starburst solar crown halo + stepped inner ring
        cubes += ring_cubes(cube, 0, -4.0, 0, 8.2, 8.2, 12, 0.52, 0.52, "primary", "accent", 1.1)
        for i in range(12):
            ang = i * 30.0
            rad = math.radians(ang)
            rx, rz = math.cos(rad) * 10.4, math.sin(rad) * 10.4
            long_r = 2.6 if i % 2 == 0 else 1.6
            cubes.append(cube(rx - 0.65, -4.35, rz - 0.65, long_r, 1.35, 1.35, "emissive" if i % 2 == 0 else "primary", rotation=[0, -ang, 45], pivot=[rx, -3.7, rz]))
    elif cid == "fx_toxic_swirl":
        # Helical ascending emerald spore clusters + glowing drip buds
        for i in range(12):
            ang = math.radians(i * 30.0)
            r = 9.0 + math.cos(i * 0.9) * 1.0
            x, z = math.cos(ang) * r, math.sin(ang) * r
            y = 1.0 + i * 1.05
            sz = 1.25 + (i % 3) * 0.45
            reg = ("primary", "emissive", "accent")[i % 3]
            cubes.append(cube(x - sz / 2, y, z - sz / 2, sz, sz, sz, reg, rotation=[12 * (i % 3), i * 30.0, 0]))
            if i % 2 == 0:
                cubes.append(cube(x - 0.4, y - 1.1, z - 0.4, 0.8, 0.9, 0.8, "emissive"))
    else:  # fx_crystal_prism
        # 4 tall diamond prism monoliths + orbiting micro-facets + basal ring
        cubes += ring_cubes(cube, 0, 5.2, 0, 8.8, 8.8, 8, 0.45, 0.42, "accent", "emissive", 0.6)
        for i in range(4):
            ang = math.radians(i * 90.0)
            x, z = math.cos(ang) * 9.8, math.sin(ang) * 9.8
            reg = ("primary", "accent", "emissive")[i % 3]
            cubes += [
                cube(x - 1.2, 2.6, z - 1.2, 2.4, 5.2, 2.4, reg, rotation=[16, i * 90.0, 14]),
                cube(x - 0.7, 7.2, z - 0.7, 1.4, 2.2, 1.4, "emissive", rotation=[16, i * 90.0, 14]),
                cube(x - 0.65, 0.9, z - 0.65, 1.3, 1.9, 1.3, "accent", rotation=[16, i * 90.0, 14]),
            ]
    return [bone("ring", cubes, pivot=[0, 6.0, 0])]


# ---------------------------------------------------------------------------
# 8. FANTASY HELMETS (8 individually redesigned)
# ---------------------------------------------------------------------------

def build_helmet_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    if cid == "helm_paladin":
        return [bone("root", [
            # Full steel greathelm shell + domed crown + reinforced chin/neck flange
            cube(-4.6, -8.85, -4.6, 9.2, 8.85, 9.2, "primary"),
            cube(-4.1, -9.45, -4.1, 8.2, 0.75, 8.2, "primary"),
            cube(-4.9, -0.5, -4.8, 9.8, 0.9, 9.6, "secondary"),
            # Ornate gilded cross-visor faceplate + breathing slits
            cube(-4.85, -6.2, -5.05, 9.7, 2.65, 1.1, "accent"),
            cube(-3.8, -5.35, -5.3, 7.6, 0.85, 0.42, "emissive"),
            cube(-0.9, -8.9, -5.18, 1.8, 8.9, 0.72, "accent"),
            cube(-2.8, -2.8, -4.98, 1.0, 1.5, 0.35, "secondary"),
            cube(1.8, -2.8, -4.98, 1.0, 1.5, 0.35, "secondary"),
            # Sweeping plumed crusader crest across top
            cube(-1.15, -11.4, -3.6, 2.3, 2.6, 8.2, "accent"),
            cube(-0.95, -12.9, -1.2, 1.9, 1.8, 6.2, "emissive"),
            cube(-0.75, -13.6, 3.6, 1.5, 2.4, 2.8, "emissive", rotation=[-24, 0, 0]),
            # Hinged side cheek medallions & rivets
            cube(-5.1, -7.8, -1.7, 0.65, 4.9, 3.4, "secondary"),
            cube(4.45, -7.8, -1.7, 0.65, 4.9, 3.4, "secondary"),
            cube(-5.25, -5.8, -0.65, 0.35, 1.3, 1.3, "accent"),
            cube(4.9, -5.8, -0.65, 0.35, 1.3, 1.3, "accent"),
        ])]

    if cid == "helm_valkyrie":
        return [bone("root", [
            # Sleek silver war crown + brow tiara + nasal blade guard
            cube(-4.55, -8.85, -4.55, 9.1, 5.4, 9.1, "primary"),
            cube(-4.0, -9.4, -4.0, 8.0, 0.72, 8.0, "primary"),
            cube(-4.75, -5.1, -4.85, 9.5, 1.4, 1.05, "accent"),
            cube(-1.0, -7.2, -5.05, 2.0, 3.9, 0.62, "accent"),
            cube(-4.8, -5.0, -2.0, 0.6, 4.4, 2.2, "primary"),
            cube(4.2, -5.0, -2.0, 0.6, 4.4, 2.2, "primary"),
            *bezel_gem(cube, 0.0, -7.8, -4.82, 1.4, 1.6, 0.45, "accent", "emissive", "north"),
            # Layered golden sweeping multi-feather Valkyrie side wings
            cube(-6.6, -11.4, -1.2, 2.4, 4.6, 1.15, "accent", rotation=[0, 14, -22]),
            cube(-8.2, -13.4, -0.1, 2.6, 5.2, 0.95, "emissive", rotation=[0, 18, -32]),
            cube(-9.6, -14.8, 1.0, 2.1, 3.6, 0.8, "primary", rotation=[0, 20, -40]),
            cube(4.2, -11.4, -1.2, 2.4, 4.6, 1.15, "accent", rotation=[0, -14, 22]),
            cube(5.6, -13.4, -0.1, 2.6, 5.2, 0.95, "emissive", rotation=[0, -18, 32]),
            cube(7.5, -14.8, 1.0, 2.1, 3.6, 0.8, "primary", rotation=[0, -20, 40]),
            # Swept rear neck guard
            cube(-4.2, -4.0, 3.8, 8.4, 3.2, 1.1, "secondary", rotation=[14, 0, 0]),
        ])]

    if cid == "helm_dragonbone":
        return [bone("root", [
            # Carved bone skull-maw helmet shell + brow fangs
            cube(-4.65, -8.85, -4.65, 9.3, 6.2, 9.3, "primary"),
            cube(-4.5, -5.65, -5.65, 9.0, 2.25, 1.45, "secondary"),
            # Fang brow ridge over glowing eyes
            cube(-3.55, -4.5, -5.9, 1.75, 1.05, 0.42, "emissive"),
            cube(1.8, -4.5, -5.9, 1.75, 1.05, 0.42, "emissive"),
            cube(-2.8, -3.5, -5.5, 1.1, 1.35, 0.72, "primary"),
            cube(1.7, -3.5, -5.5, 1.1, 1.35, 0.72, "primary"),
            # Swept 3-segment curved bone horns on both temples
            cube(-6.3, -10.8, -2.0, 2.0, 3.2, 2.0, "secondary", rotation=[-14, 0, -22]),
            cube(-7.6, -13.0, -0.8, 1.65, 3.0, 1.75, "primary", rotation=[-24, 0, -30]),
            cube(-8.5, -14.8, 0.8, 1.25, 2.5, 1.35, "emissive", rotation=[-34, 0, -36]),
            cube(4.3, -10.8, -2.0, 2.0, 3.2, 2.0, "secondary", rotation=[-14, 0, 22]),
            cube(5.95, -13.0, -0.8, 1.65, 3.0, 1.75, "primary", rotation=[-24, 0, 30]),
            cube(7.25, -14.8, 0.8, 1.25, 2.5, 1.35, "emissive", rotation=[-34, 0, 36]),
            # Articulated dragon spine dorsal ridge down the back
            cube(-0.85, -10.8, -2.6, 1.7, 2.1, 2.6, "accent"),
            cube(-0.8, -11.4, 0.4, 1.6, 2.8, 2.6, "secondary"),
            cube(-0.75, -10.4, 3.0, 1.5, 3.4, 2.6, "accent"),
        ])]

    if cid == "helm_lich_diadem":
        return [bone("root", [
            # Heavy obsidian iron crown base + rune band
            cube(-4.65, -8.85, -4.65, 9.3, 2.35, 9.3, "secondary"),
            cube(-4.8, -7.2, -4.8, 9.6, 0.55, 9.6, "accent"),
            # Towering jagged necromancer iron spires all around head
            cube(-4.75, -13.4, -4.75, 1.85, 4.7, 1.45, "primary", rotation=[0, 0, -8]),
            cube(2.9, -13.4, -4.75, 1.85, 4.7, 1.45, "primary", rotation=[0, 0, 8]),
            cube(-1.15, -15.6, -4.9, 2.3, 6.9, 1.45, "emissive"),
            cube(-4.8, -11.8, 3.3, 1.8, 3.2, 1.4, "primary"),
            cube(3.0, -11.8, 3.3, 1.8, 3.2, 1.4, "primary"),
            cube(-0.9, -12.8, 3.4, 1.8, 4.2, 1.4, "accent"),
            # Ornate armored cheek plates + forehead soul crystal
            cube(-5.05, -11.4, -1.2, 1.25, 4.4, 4.8, "secondary"),
            cube(3.8, -11.4, -1.2, 1.25, 4.4, 4.8, "secondary"),
            cube(-4.95, -6.5, -1.8, 0.65, 4.2, 1.8, "primary"),
            cube(4.3, -6.5, -1.8, 0.65, 4.2, 1.8, "primary"),
            *bezel_gem(cube, 0.0, -9.2, -5.15, 1.8, 2.5, 0.52, "accent", "emissive", "north"),
        ])]

    if cid == "helm_astral_astrolabe":
        return [
            bone("root", [
                # Smooth celestial midnight visor cap
                cube(-4.45, -8.85, -4.45, 8.9, 4.65, 8.9, "secondary"),
                cube(-4.0, -9.45, -4.0, 8.0, 0.72, 8.0, "primary"),
                cube(-4.6, -5.65, -4.85, 9.2, 1.8, 1.05, "emissive"),
                cube(-4.8, -5.8, -4.6, 9.6, 0.48, 0.65, "accent"),
                cube(-4.8, -4.0, -4.6, 9.6, 0.48, 0.65, "accent"),
            ]),
            bone("ring", [
                # Dual intersecting gilded gimbal astrolabe rings + orbiting star orb!
                *vertical_ring_cubes(cube, 0, -8.8, 0, 6.8, 12, 0.65, 0.9, "accent", "primary", "z"),
                *vertical_ring_cubes(cube, 0, -8.8, 0, 5.4, 10, 0.48, 0.65, "primary", "emissive", "x"),
                cube(-1.05, -16.8, -1.05, 2.1, 2.1, 2.1, "emissive", rotation=[0, 45, 45]),
            ], pivot=[0, -8.8, 0]),
        ]

    if cid == "helm_samurai_kabuto":
        return [bone("root", [
            # Rounded lacquered kabuto bowl + top tehen ring
            cube(-4.65, -8.85, -4.65, 9.3, 3.85, 9.3, "primary"),
            cube(-4.1, -9.55, -4.1, 8.2, 0.85, 8.2, "primary"),
            cube(-1.2, -9.9, -1.2, 2.4, 0.48, 2.4, "accent"),
            # Layered shikoro neck guard plates (3 fanned tiers!)
            cube(-6.3, -5.45, -4.8, 12.6, 1.15, 10.6, "secondary"),
            cube(-6.8, -4.45, 2.6, 13.6, 1.6, 3.1, "secondary"),
            cube(-7.2, -3.0, 3.0, 14.4, 1.55, 3.1, "primary"),
            cube(-7.5, -1.55, 3.4, 15.0, 1.45, 3.0, "secondary"),
            # Winged fukigaeshi side ear guards
            cube(-5.45, -6.2, -2.6, 1.1, 2.8, 2.8, "primary", rotation=[0, -18, 0]),
            cube(4.35, -6.2, -2.6, 1.1, 2.8, 2.8, "primary", rotation=[0, 18, 0]),
            # Iconic golden sweeping crescent maedate crest!
            cube(-4.9, -12.6, -5.0, 1.45, 4.6, 0.65, "accent", rotation=[0, 0, -28]),
            cube(-6.5, -14.8, -5.0, 1.15, 3.0, 0.55, "accent", rotation=[0, 0, -40]),
            cube(3.45, -12.6, -5.0, 1.45, 4.6, 0.65, "accent", rotation=[0, 0, 28]),
            cube(5.35, -14.8, -5.0, 1.15, 3.0, 0.55, "accent", rotation=[0, 0, 40]),
            *bezel_gem(cube, 0.0, -9.8, -5.15, 2.1, 2.1, 0.55, "accent", "emissive", "north"),
        ])]

    if cid == "helm_runic_iron":
        return [bone("root", [
            # Dwarf-forged riveted iron greathelm + T-bar nose & brow reinforcement
            cube(-4.65, -8.85, -4.65, 9.3, 8.65, 9.3, "secondary"),
            cube(-4.1, -9.45, -4.1, 8.2, 0.72, 8.2, "primary"),
            cube(-1.05, -8.85, -5.0, 2.1, 7.8, 0.75, "primary"),
            cube(-4.9, -5.7, -5.0, 9.8, 1.3, 0.75, "primary"),
            cube(-4.9, -8.75, -4.9, 9.8, 0.65, 9.8, "accent"),
            # Recessed glowing dwarf rune eyes + beard-guard jaw studs
            cube(-3.5, -4.45, -4.85, 1.9, 0.85, 0.36, "emissive"),
            cube(1.6, -4.45, -4.85, 1.9, 0.85, 0.36, "emissive"),
            cube(-2.8, -1.6, -4.95, 1.0, 1.0, 0.42, "emissive"),
            cube(1.8, -1.6, -4.95, 1.0, 1.0, 0.42, "emissive"),
            # Tapered brass-banded stub horns on sides
            cube(-6.0, -10.8, -1.65, 1.6, 3.2, 1.85, "accent", rotation=[0, 0, -18]),
            cube(-7.0, -12.4, -1.5, 1.2, 2.2, 1.4, "primary", rotation=[0, 0, -32]),
            cube(4.4, -10.8, -1.65, 1.6, 3.2, 1.85, "accent", rotation=[0, 0, 18]),
            cube(5.8, -12.4, -1.5, 1.2, 2.2, 1.4, "primary", rotation=[0, 0, 32]),
            cube(-5.05, -7.2, 0.0, 0.5, 4.4, 2.6, "primary"),
            cube(4.55, -7.2, 0.0, 0.5, 4.4, 2.6, "primary"),
        ])]

    # helm_solar_sentinel
    return [bone("root", [
        # Gilded sentinel dome + blazing horizon visor slit + cheek plates
        cube(-4.65, -8.85, -4.65, 9.3, 6.25, 9.3, "primary"),
        cube(-4.85, -5.85, -4.98, 9.7, 1.65, 0.82, "emissive"),
        cube(-4.95, -6.15, -4.85, 9.9, 0.42, 0.72, "accent"),
        cube(-4.95, -4.25, -4.85, 9.9, 0.42, 0.72, "accent"),
        cube(-4.85, -4.0, -2.6, 0.65, 3.6, 2.8, "secondary"),
        cube(4.2, -4.0, -2.6, 0.65, 3.6, 2.8, "secondary"),
        # Seven radiating golden sunburst blade spikes
        cube(-0.85, -14.2, -1.1, 1.7, 5.6, 2.2, "accent"),
        cube(-0.5, -15.6, -0.7, 1.0, 1.8, 1.4, "emissive"),
        cube(-4.9, -13.0, -1.1, 1.65, 4.7, 2.2, "accent", rotation=[0, 0, -26]),
        cube(3.25, -13.0, -1.1, 1.65, 4.7, 2.2, "accent", rotation=[0, 0, 26]),
        cube(-7.0, -10.2, -1.0, 2.6, 1.85, 2.0, "emissive", rotation=[0, 0, -52]),
        cube(4.4, -10.2, -1.0, 2.6, 1.85, 2.0, "emissive", rotation=[0, 0, 52]),
        cube(-7.4, -7.2, -0.9, 2.4, 1.35, 1.8, "accent", rotation=[0, 0, -76]),
        cube(5.0, -7.2, -0.9, 2.4, 1.35, 1.8, "accent", rotation=[0, 0, 76]),
    ])]


# ---------------------------------------------------------------------------
# 9. COMPANIONS (8 floating articulated companions)
# ---------------------------------------------------------------------------

def build_companion_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    ox, oy, oz = -11.0, -6.5, -0.5

    if cid == "comp_paper_lantern":
        return [bone("root", [
            # Curved timber eaves roof + top wire bail loop
            cube(ox - 2.35, oy - 3.75, oz - 2.35, 4.7, 0.95, 4.7, "secondary"),
            cube(ox - 1.5, oy - 4.45, oz - 1.5, 3.0, 0.8, 3.0, "accent"),
            cube(ox - 0.85, oy - 5.2, oz - 0.25, 1.7, 0.9, 0.5, "accent"),
            # Ribbed glowing paper lantern body + corner vertical ribs
            cube(ox - 2.65, oy - 2.75, oz - 2.65, 5.3, 5.3, 5.3, "primary"),
            cube(ox - 1.8, oy - 1.85, oz - 1.8, 3.6, 3.6, 3.6, "emissive"),
            cube(ox - 2.9, oy - 0.5, oz - 2.9, 5.8, 0.82, 5.8, "accent"),
            cube(ox - 2.85, oy - 2.75, oz - 2.85, 0.52, 5.3, 0.52, "secondary"),
            cube(ox + 2.33, oy - 2.75, oz - 2.85, 0.52, 5.3, 0.52, "secondary"),
            cube(ox - 2.85, oy - 2.75, oz + 2.33, 0.52, 5.3, 0.52, "secondary"),
            cube(ox + 2.33, oy - 2.75, oz + 2.33, 0.52, 5.3, 0.52, "secondary"),
            # Base ring & hanging silk tassel knot
            cube(ox - 2.25, oy + 2.55, oz - 2.25, 4.5, 0.95, 4.5, "secondary"),
            cube(ox - 0.75, oy + 3.4, oz - 0.75, 1.5, 0.8, 1.5, "accent"),
            cube(ox - 0.5, oy + 4.15, oz - 0.5, 1.0, 2.9, 1.0, "emissive"),
        ], pivot=[ox, oy, oz])]

    if cid == "comp_arcane_grimoire":
        return [bone("root", [
            # Leather cover boards with ornate gold corner protectors
            cube(ox - 3.1, oy - 1.9, oz - 0.85, 2.85, 4.0, 0.85, "primary", rotation=[0, -28, 0], pivot=[ox, oy, oz]),
            cube(ox + 0.25, oy - 1.9, oz - 0.85, 2.85, 4.0, 0.85, "primary", rotation=[0, 28, 0], pivot=[ox, oy, oz]),
            # Fanning layered parchment pages + glowing rune script
            cube(ox - 2.6, oy - 1.65, oz - 0.35, 2.4, 3.5, 0.65, "accent", rotation=[0, -24, 0], pivot=[ox, oy, oz]),
            cube(ox + 0.2, oy - 1.65, oz - 0.35, 2.4, 3.5, 0.65, "accent", rotation=[0, 24, 0], pivot=[ox, oy, oz]),
            cube(ox - 2.35, oy - 1.4, oz - 0.1, 2.1, 3.0, 0.42, "emissive", rotation=[0, -20, 0], pivot=[ox, oy, oz]),
            cube(ox + 0.25, oy - 1.4, oz - 0.1, 2.1, 3.0, 0.42, "emissive", rotation=[0, 20, 0], pivot=[ox, oy, oz]),
            # Reinforced leather spine & brass clasps
            cube(ox - 0.72, oy - 2.0, oz - 0.95, 1.44, 4.2, 1.4, "secondary"),
            cube(ox - 0.85, oy - 1.2, oz - 1.02, 1.7, 0.45, 1.54, "accent"),
            cube(ox - 0.85, oy + 0.75, oz - 1.02, 1.7, 0.45, 1.54, "accent"),
            # Hovering arcane sigil diamond above open pages & silk bookmark ribbon
            cube(ox - 0.95, oy - 4.3, oz - 0.45, 1.9, 1.9, 0.85, "emissive", rotation=[0, 0, 45]),
            cube(ox - 0.4, oy + 2.0, oz - 0.3, 0.8, 2.4, 0.4, "emissive", rotation=[14, 0, 0]),
        ], pivot=[ox, oy, oz])]

    if cid == "comp_crystal_wisp":
        return [
            bone("root", [
                # Faceted hovering diamond core + tilted shard orbit ring
                cube(ox - 1.9, oy - 2.9, oz - 1.9, 3.8, 5.8, 3.8, "emissive", rotation=[0, 45, 0], pivot=[ox, oy, oz]),
                cube(ox - 1.1, oy - 4.1, oz - 1.1, 2.2, 1.5, 2.2, "accent", rotation=[0, 45, 0], pivot=[ox, oy, oz]),
                cube(ox - 1.1, oy + 2.6, oz - 1.1, 2.2, 1.5, 2.2, "accent", rotation=[0, 45, 0], pivot=[ox, oy, oz]),
                *ring_cubes(cube, ox, oy - 0.4, oz, 3.4, 3.4, 8, 0.55, 0.65, "primary", "accent", 0.75),
                cube(ox - 0.65, oy - 5.5, oz - 0.65, 1.3, 1.3, 1.3, "emissive"),
                cube(ox - 0.65, oy + 4.3, oz - 0.65, 1.3, 1.3, 1.3, "emissive"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 4.6, oy - 2.3, oz - 0.55, 1.8, 3.0, 0.95, "primary", rotation=[0, 0, -24]),
                cube(ox - 5.5, oy - 1.3, oz - 0.42, 1.15, 1.8, 0.75, "emissive", rotation=[0, 0, -34]),
            ], pivot=[ox - 2.0, oy - 0.5, oz]),
            bone("wing_right", [
                cube(ox + 2.8, oy - 2.3, oz - 0.55, 1.8, 3.0, 0.95, "primary", rotation=[0, 0, 24]),
                cube(ox + 4.35, oy - 1.3, oz - 0.42, 1.15, 1.8, 0.75, "emissive", rotation=[0, 0, 34]),
            ], pivot=[ox + 2.0, oy - 0.5, oz]),
        ]

    if cid == "comp_mini_golem":
        return [bone("root", [
            # Mossy carved stone sentinel torso + glowing chest rune core
            cube(ox - 2.9, oy - 2.45, oz - 2.05, 5.8, 4.9, 4.1, "primary"),
            cube(ox - 2.35, oy - 2.8, oz - 1.75, 4.7, 0.55, 3.5, "accent"),  # mossy shoulders
            cube(ox - 1.0, oy - 1.1, oz - 2.3, 2.0, 2.0, 0.48, "emissive", rotation=[0, 0, 45]),
            # Sculpted stone head + glowing twin eyes + rune brow band
            cube(ox - 1.75, oy - 4.85, oz - 1.7, 3.5, 2.65, 3.4, "secondary"),
            cube(ox - 1.3, oy - 3.75, oz - 1.98, 0.85, 0.85, 0.4, "emissive"),
            cube(ox + 0.45, oy - 3.75, oz - 1.98, 0.85, 0.85, 0.4, "emissive"),
            cube(ox - 1.85, oy - 4.65, oz - 1.85, 3.7, 0.45, 3.7, "accent"),
            # Chunky floating shoulder pauldrons & armored stone gauntlets
            cube(ox - 4.6, oy - 2.1, oz - 1.2, 1.9, 2.1, 2.4, "accent"),
            cube(ox + 2.7, oy - 2.1, oz - 1.2, 1.9, 2.1, 2.4, "accent"),
            cube(ox - 4.4, oy + 0.1, oz - 1.0, 1.65, 3.2, 2.0, "primary"),
            cube(ox + 2.75, oy + 0.1, oz - 1.0, 1.65, 3.2, 2.0, "primary"),
            # Glowing hover thruster base core
            cube(ox - 1.5, oy + 2.35, oz - 1.1, 3.0, 1.9, 2.2, "emissive"),
            cube(ox - 1.0, oy + 4.1, oz - 0.7, 2.0, 0.85, 1.4, "accent"),
        ], pivot=[ox, oy, oz])]

    if cid == "comp_astral_compass":
        return [bone("root", [
            # Outer engraved brass gimbal ring + inner cross ring + floating core orb
            *vertical_ring_cubes(cube, ox, oy, oz, 3.2, 12, 0.58, 0.85, "accent", "primary", "z"),
            *vertical_ring_cubes(cube, ox, oy, oz, 2.3, 8, 0.42, 0.58, "primary", "secondary", "x"),
            cube(ox - 0.48, oy - 4.8, oz - 0.48, 0.96, 9.6, 0.96, "emissive"),
            cube(ox - 4.8, oy - 0.48, oz - 0.48, 9.6, 0.96, 0.96, "primary"),
            cube(ox - 1.15, oy - 1.15, oz - 1.15, 2.3, 2.3, 2.3, "emissive", rotation=[0, 45, 45]),
        ], pivot=[ox, oy, oz])]

    if cid == "comp_spirit_jelly":
        return [bone("root", [
            # Translucent domed bell + inner glowing nucleus + scalloped fringe rim
            cube(ox - 2.95, oy - 2.65, oz - 2.95, 5.9, 3.1, 5.9, "primary"),
            cube(ox - 2.2, oy - 3.85, oz - 2.2, 4.4, 1.4, 4.4, "accent"),
            cube(ox - 1.3, oy - 4.3, oz - 1.3, 2.6, 0.65, 2.6, "emissive"),
            cube(ox - 1.35, oy - 1.65, oz - 1.35, 2.7, 2.0, 2.7, "emissive"),
            cube(ox - 3.1, oy + 0.15, oz - 3.1, 6.2, 0.58, 6.2, "accent"),
            # Six graceful staggered flowing bioluminescent tendrils
            cube(ox - 2.3, oy + 0.5, oz - 0.5, 0.65, 4.4, 0.65, "emissive"),
            cube(ox - 1.2, oy + 0.5, oz - 2.0, 0.58, 3.6, 0.58, "accent"),
            cube(ox - 0.35, oy + 0.5, oz + 1.5, 0.68, 5.6, 0.68, "emissive"),
            cube(ox + 1.5, oy + 0.5, oz - 0.4, 0.62, 4.1, 0.62, "accent"),
            cube(ox + 0.9, oy + 0.5, oz + 1.3, 0.55, 3.4, 0.55, "emissive"),
            cube(ox - 1.1, oy + 0.5, oz + 1.9, 0.55, 3.8, 0.55, "primary"),
        ], pivot=[ox, oy, oz])]

    if cid == "comp_clockwork_owlbot":
        return [
            bone("root", [
                # Riveted brass automaton owl body + layered chest clock dial
                cube(ox - 2.5, oy - 2.25, oz - 2.25, 5.0, 4.9, 4.5, "primary"),
                cube(ox - 2.1, oy + 0.35, oz - 2.48, 4.2, 2.0, 0.45, "secondary"),
                cube(ox - 0.75, oy + 0.7, oz - 2.62, 1.5, 1.3, 0.32, "emissive"),
                # Big brass optical lens goggles & articulated hooked beak
                cube(ox - 2.0, oy - 1.65, oz - 2.7, 1.65, 1.65, 0.68, "accent"),
                cube(ox + 0.35, oy - 1.65, oz - 2.7, 1.65, 1.65, 0.68, "accent"),
                cube(ox - 1.65, oy - 1.3, oz - 2.9, 0.95, 0.95, 0.35, "emissive"),
                cube(ox + 0.7, oy - 1.3, oz - 2.9, 0.95, 0.95, 0.35, "emissive"),
                cube(ox - 0.52, oy - 0.15, oz - 3.05, 1.04, 1.05, 0.95, "secondary"),
                # Brass ear-tuft antennas + rear wind-up key
                cube(ox - 2.7, oy - 3.4, oz - 0.9, 1.25, 1.4, 1.25, "accent"),
                cube(ox + 1.45, oy - 3.4, oz - 0.9, 1.25, 1.4, 1.25, "accent"),
                cube(ox - 0.45, oy - 0.6, oz + 2.2, 0.9, 0.9, 1.1, "accent"),
                cube(ox - 1.4, oy - 1.2, oz + 3.1, 2.8, 0.65, 0.55, "accent"),
            ], pivot=[ox, oy, oz]),
            bone("wing_left", [
                cube(ox - 4.15, oy - 0.95, oz - 0.85, 1.65, 3.8, 1.9, "accent"),
                cube(ox - 4.9, oy - 0.1, oz - 0.55, 0.85, 2.4, 1.3, "emissive"),
            ], pivot=[ox - 2.5, oy - 0.4, oz]),
            bone("wing_right", [
                cube(ox + 2.5, oy - 0.95, oz - 0.85, 1.65, 3.8, 1.9, "accent"),
                cube(ox + 4.05, oy - 0.1, oz - 0.55, 0.85, 2.4, 1.3, "emissive"),
            ], pivot=[ox + 2.5, oy - 0.4, oz]),
        ]

    # comp_lotus_drone
    cubes = [
        # Glowing pearl core floating over sculpted double-ring lily pad base
        cube(ox - 1.3, oy - 1.4, oz - 1.3, 2.6, 2.6, 2.6, "emissive", rotation=[0, 45, 0], pivot=[ox, oy, oz]),
        cube(ox - 2.6, oy + 1.25, oz - 2.6, 5.2, 0.72, 5.2, "secondary"),
        cube(ox - 1.9, oy + 1.85, oz - 1.9, 3.8, 0.55, 3.8, "secondary"),
    ]
    # 8 blooming layered lotus petals around 360 degrees
    for i in range(8):
        ang_d = i * 45.0
        rad = math.radians(ang_d)
        r = 2.6 if i % 2 == 0 else 2.2
        px, pz = ox + math.cos(rad) * r, oz + math.sin(rad) * r
        py = oy + (0.0 if i % 2 == 0 else -0.6)
        reg = "primary" if i % 2 == 0 else "accent"
        cubes.append(cube(px - 1.45, py, pz - 0.9, 2.9, 1.15, 1.8, reg, rotation=[0, -ang_d, -26 if i % 2 == 0 else -42], pivot=[px, py + 0.5, pz]))
    return [bone("root", cubes, pivot=[ox, oy, oz])]


# ---------------------------------------------------------------------------
# 10. SPECIAL ACCESSORIES (10 individually redesigned — smooth halos, curves!)
# ---------------------------------------------------------------------------

def build_special_v2(cid: str, cube: Callable[..., Dict[str, Any]], bone: Callable[..., Dict[str, Any]]) -> List[Dict[str, Any]]:
    if cid == "head_angel_halo":
        # Smooth 12-segment golden 3D torus halo + miniature winged side tabs + floating star!
        cubes = ring_cubes(cube, 0, -13.0, 0, 4.3, 4.3, 12, 0.78, 0.78, "emissive", "primary", 1.18)
        cubes += ring_cubes(cube, 0, -13.45, 0, 4.3, 4.3, 12, 0.42, 0.35, "accent", None, 0.75)
        cubes += [
            cube(-5.4, -13.5, -0.7, 1.2, 1.6, 1.4, "accent", rotation=[0, 0, -24]),
            cube(-6.3, -14.3, -0.5, 1.1, 1.2, 1.0, "emissive", rotation=[0, 0, -34]),
            cube(4.2, -13.5, -0.7, 1.2, 1.6, 1.4, "accent", rotation=[0, 0, 24]),
            cube(5.2, -14.3, -0.5, 1.1, 1.2, 1.0, "emissive", rotation=[0, 0, 34]),
            cube(-0.6, -15.3, -0.6, 1.2, 1.2, 1.2, "emissive", rotation=[0, 45, 45]),
        ]
        return [bone("root", cubes, pivot=[0, -12.8, 0])]

    if cid == "head_void_halo":
        # Shattered 10-segment floating dark-matter crown ring + tilted spikes + rune core
        cubes = ring_cubes(cube, 0, -13.1, 0, 4.9, 4.9, 10, 0.85, 0.92, "primary", "emissive", 0.76)
        for i in range(4):
            ang = math.radians(i * 90.0 + 45.0)
            x, z = math.cos(ang) * 5.2, math.sin(ang) * 5.2
            cubes.append(cube(x - 0.55, -15.2, z - 0.55, 1.1, 2.2, 1.1, "emissive", rotation=[0, -i * 90.0, 20]))
        cubes += [
            cube(-1.15, -14.8, -1.15, 2.3, 0.85, 2.3, "accent", rotation=[0, 45, 0]),
            cube(-0.6, -15.9, -0.6, 1.2, 1.2, 1.2, "emissive", rotation=[45, 45, 0]),
        ]
        return [bone("ring", cubes, pivot=[0, -12.8, 0])]

    if cid == "head_cat_ears":
        return [bone("root", [
            # Sleek curved cyber headband + sculpted double-layer cat ears + glowing inner vents
            cube(-4.35, -8.35, -1.0, 8.7, 0.65, 1.4, "secondary"),
            cube(-4.45, -11.1, -1.25, 2.65, 3.2, 2.05, "primary", rotation=[0, 0, -6]),
            cube(1.8, -11.1, -1.25, 2.65, 3.2, 2.05, "primary", rotation=[0, 0, 6]),
            cube(-4.0, -12.45, -0.95, 1.85, 1.65, 1.45, "primary", rotation=[0, 0, -8]),
            cube(2.15, -12.45, -0.95, 1.85, 1.65, 1.45, "primary", rotation=[0, 0, 8]),
            cube(-3.55, -13.15, -0.7, 0.95, 0.95, 0.95, "accent", rotation=[0, 0, -12]),
            cube(2.6, -13.15, -0.7, 0.95, 0.95, 0.95, "accent", rotation=[0, 0, 12]),
            # Recessed glowing inner ear circuits
            cube(-3.75, -10.55, -1.48, 1.45, 2.1, 0.45, "emissive", rotation=[0, 0, -6]),
            cube(2.3, -10.55, -1.48, 1.45, 2.1, 0.45, "emissive", rotation=[0, 0, 6]),
            cube(-4.6, -8.1, -0.4, 0.65, 1.4, 1.4, "accent"),
            cube(3.95, -8.1, -0.4, 0.65, 1.4, 1.4, "accent"),
        ])]

    if cid == "head_demon_horns":
        return [bone("root", [
            # Heavy iron base collars + 4-segment tapering curved molten horns
            cube(-5.1, -9.0, -2.0, 2.2, 1.15, 2.4, "accent"),
            cube(-5.5, -10.5, -1.85, 2.0, 2.0, 2.1, "secondary", rotation=[-10, 0, -16]),
            cube(-6.6, -12.3, -2.25, 1.75, 2.35, 1.85, "primary", rotation=[-16, 0, -24]),
            cube(-7.6, -14.2, -2.35, 1.45, 2.4, 1.55, "primary", rotation=[-24, 0, -32]),
            cube(-8.2, -15.8, -1.9, 1.05, 2.1, 1.15, "emissive", rotation=[-34, 0, -38]),
            # Right horn mirror
            cube(2.9, -9.0, -2.0, 2.2, 1.15, 2.4, "accent"),
            cube(3.5, -10.5, -1.85, 2.0, 2.0, 2.1, "secondary", rotation=[-10, 0, 16]),
            cube(4.85, -12.3, -2.25, 1.75, 2.35, 1.85, "primary", rotation=[-16, 0, 24]),
            cube(6.15, -14.2, -2.35, 1.45, 2.4, 1.55, "primary", rotation=[-24, 0, 32]),
            cube(7.15, -15.8, -1.9, 1.05, 2.1, 1.15, "emissive", rotation=[-34, 0, 38]),
            # Glowing forehead ember sigil bridge
            cube(-0.75, -8.35, -4.45, 1.5, 1.5, 0.45, "emissive", rotation=[0, 0, 45]),
        ])]

    if cid == "spec_celestial_laurel":
        cubes = [
            # Curved golden champion circlet band
            cube(-4.85, -7.85, -4.4, 0.95, 1.3, 8.8, "primary"),
            cube(3.9, -7.85, -4.4, 0.95, 1.3, 8.8, "primary"),
            cube(-3.9, -7.65, -4.95, 7.8, 0.85, 0.72, "accent"),
            cube(-3.9, -7.65, 4.25, 7.8, 0.85, 0.72, "secondary"),
            *bezel_gem(cube, 0.0, -7.35, -5.08, 1.2, 1.2, 0.42, "accent", "emissive", "north"),
        ]
        # 5 layered sculpted golden laurel leaves fanning along each temple
        for i, z in enumerate((-3.2, -1.4, 0.4, 2.2, 3.8)):
            h_off = i * 0.42
            reg = "emissive" if i == 4 else ("accent" if i % 2 == 0 else "primary")
            cubes.append(cube(-5.55, -9.1 - h_off, z, 1.25, 2.15, 1.85, reg, rotation=[-14, 0, -24 - i * 3]))
            cubes.append(cube(4.3, -9.1 - h_off, z, 1.25, 2.15, 1.85, reg, rotation=[-14, 0, 24 + i * 3]))
        return [bone("root", cubes)]

    if cid == "spec_rune_crown":
        # 8 orbiting engraved runestone monoliths + delicate glowing link arc
        cubes = ring_cubes(cube, 0, -10.8, 0, 5.2, 5.2, 8, 0.35, 0.32, "primary", "accent", 0.65)
        for i in range(8):
            ang_d = i * 45.0
            rad = math.radians(ang_d)
            x, z = math.cos(rad) * 5.2, math.sin(rad) * 5.2
            h = 2.6 if i % 2 == 0 else 1.9
            cubes.append(cube(x - 0.68, -11.9 - (0.3 if i % 2 == 0 else 0.0), z - 0.52, 1.36, h, 1.04, "secondary", rotation=[0, -ang_d, 0]))
            cubes.append(cube(x - 0.42, -11.45, z - 0.58, 0.84, h * 0.55, 1.16, "emissive" if i % 2 == 0 else "accent", rotation=[0, -ang_d, 0]))
        return [bone("ring", cubes, pivot=[0, -10.4, 0])]

    if cid == "spec_hachimaki":
        return [bone("root", [
            # Layered folded martial headband with stitched crease & crest medallion
            cube(-4.45, -7.5, -4.45, 8.9, 1.45, 8.9, "primary"),
            cube(-4.58, -7.1, -4.58, 9.16, 0.45, 9.16, "accent"),
            cube(-1.85, -7.85, -4.8, 3.7, 2.1, 0.58, "accent"),
            cube(-0.85, -7.45, -5.0, 1.7, 1.3, 0.36, "emissive"),
            # Sculpted back samurai knot + twin fluttering 3-segment tails
            cube(-2.0, -7.6, 4.25, 4.0, 2.0, 1.1, "primary"),
            cube(-0.85, -7.4, 4.75, 1.7, 1.6, 0.85, "accent"),
            cube(-2.9, -6.2, 4.7, 1.9, 3.2, 0.65, "accent", rotation=[18, 0, -16]),
            cube(-3.5, -3.5, 5.4, 1.7, 3.2, 0.55, "primary", rotation=[26, 0, -22]),
            cube(-3.9, -0.9, 6.2, 1.4, 2.2, 0.48, "emissive", rotation=[32, 0, -26]),
            cube(1.0, -6.2, 4.7, 1.9, 3.4, 0.65, "primary", rotation=[22, 0, 18]),
            cube(1.8, -3.2, 5.6, 1.6, 3.0, 0.55, "accent", rotation=[28, 0, 24]),
        ])]

    if cid == "spec_crystal_antlers":
        left = [
            # Heavy frost-gold antler socket + branching crystalline stag tines
            cube(-4.85, -9.2, -1.25, 1.7, 1.3, 1.85, "accent"),
            cube(-5.1, -10.8, -1.0, 1.4, 2.4, 1.4, "secondary", rotation=[0, 0, -16]),
            cube(-7.0, -13.2, -1.0, 1.35, 3.4, 1.35, "primary", rotation=[0, 0, -34]),
            cube(-9.0, -15.8, -0.95, 1.15, 3.4, 1.15, "emissive", rotation=[0, 0, -20]),
            cube(-9.8, -18.2, -0.85, 0.85, 2.7, 0.85, "emissive", rotation=[0, 0, -10]),
            # Forward & upward branching tines
            cube(-6.3, -14.8, -1.9, 0.95, 2.8, 0.95, "accent", rotation=[-22, 0, 18]),
            cube(-8.1, -16.2, -1.3, 0.9, 2.3, 0.9, "accent", rotation=[-12, 0, -48]),
            cube(-5.8, -11.6, -2.0, 0.85, 2.2, 0.85, "emissive", rotation=[-32, 0, 8]),
        ]
        # Mirror cleanly for symmetrical majestic stag antlers
        right = []
        for c in left:
            ox, oy, oz = c["origin"]
            w, h, d = c["size"]
            nc = dict(c)
            nc["origin"] = [round(-(ox + w), 3), oy, oz]
            if "rotation" in c:
                rx, ry, rz = c["rotation"]
                px, py, pz = c["pivot"]
                nc["rotation"] = [rx, -ry, -rz]
                nc["pivot"] = [round(-px, 3), py, pz]
            right.append(nc)
        return [bone("root", left + right + [cube(-0.7, -8.5, -4.55, 1.4, 1.4, 0.45, "emissive", rotation=[0, 0, 45])])]

    if cid == "spec_phoenix_crest":
        return [bone("root", [
            # Gilded brow bezel + sweeping 5-tier firebird crown plumes!
            cube(-1.5, -9.2, -4.75, 3.0, 1.4, 1.15, "accent"),
            *bezel_gem(cube, 0.0, -8.6, -4.95, 1.4, 1.4, 0.42, "accent", "emissive", "north"),
            cube(-1.05, -11.2, -4.5, 2.1, 2.9, 3.2, "primary"),
            cube(-0.85, -13.8, -3.1, 1.7, 3.8, 3.8, "accent", rotation=[-18, 0, 0]),
            cube(-0.65, -15.8, -0.8, 1.3, 3.4, 4.4, "emissive", rotation=[-28, 0, 0]),
            cube(-0.5, -16.6, 2.0, 1.0, 2.4, 3.2, "emissive", rotation=[-38, 0, 0]),
            # Flanking side flare feathers
            cube(-2.6, -11.8, -2.5, 1.1, 2.4, 3.8, "primary", rotation=[-12, -20, -14]),
            cube(-3.5, -13.0, -0.6, 0.9, 2.0, 3.2, "emissive", rotation=[-22, -26, -20]),
            cube(1.5, -11.8, -2.5, 1.1, 2.4, 3.8, "primary", rotation=[-12, 20, 14]),
            cube(2.6, -13.0, -0.6, 0.9, 2.0, 3.2, "emissive", rotation=[-22, 26, 20]),
        ], pivot=[0, -8.5, 0])]

    # spec_cyber_antenna
    return [bone("root", [
        # Dual ruggedized comms ear pods + radar dish + tapered glowing masts
        cube(-5.0, -8.4, -1.35, 1.2, 3.7, 2.7, "secondary"),
        cube(3.8, -8.4, -1.35, 1.2, 3.7, 2.7, "secondary"),
        cube(-5.25, -7.7, -0.6, 0.45, 2.2, 1.2, "accent"),
        cube(4.8, -7.7, -0.6, 0.45, 2.2, 1.2, "accent"),
        cube(-4.85, -14.4, -0.5, 0.72, 6.4, 0.72, "primary"),
        cube(4.13, -14.4, -0.5, 0.72, 6.4, 0.72, "primary"),
        # Segmented signal collar rings along antennae
        cube(-5.05, -12.0, -0.7, 1.12, 0.55, 1.12, "accent"),
        cube(3.93, -12.0, -0.7, 1.12, 0.55, 1.12, "accent"),
        cube(-5.05, -10.2, -0.7, 1.12, 0.55, 1.12, "emissive"),
        cube(3.93, -10.2, -0.7, 1.12, 0.55, 1.12, "emissive"),
        # Glowing diamond signal beacons at tips + mini curved radar fin
        cube(-5.35, -15.9, -1.0, 1.75, 1.75, 1.75, "emissive", rotation=[0, 45, 45]),
        cube(3.6, -15.9, -1.0, 1.75, 1.75, 1.75, "emissive", rotation=[0, 45, 45]),
        cube(-5.2, -10.8, 0.4, 1.3, 1.2, 2.6, "accent", rotation=[-12, 0, 0]),
    ])]
