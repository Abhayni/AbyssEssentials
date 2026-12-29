#!/usr/bin/env python3
"""
Generates 12 dedicated 256x2048 (8-frame) counter-rotating outer rune-sigil halo flipbooks
under assets/abyss/textures/wing_fx/ for the 3-layer animated wing renderer in Abyss Essentials.
"""

from __future__ import annotations

import json
import math
import random
from pathlib import Path
from typing import Tuple

from PIL import Image, ImageDraw, ImageFilter

REPO = Path(__file__).resolve().parent.parent
FX_DIR = REPO / "mods" / "abyss-essentials" / "src" / "main" / "resources" / "assets" / "abyss" / "textures" / "wing_fx"

FX_THEMES = [
    ("celestial",  (125, 211, 252), (224, 242, 254), (56, 189, 248)),
    ("phoenix",    (251, 191, 36),  (254, 240, 138), (239, 68, 68)),
    ("dragon",     (192, 132, 252), (233, 213, 255), (126, 34, 206)),
    ("shadow",     (129, 140, 248), (199, 210, 254), (67, 56, 202)),
    ("sakura",     (253, 164, 175), (255, 228, 230), (244, 114, 182)),
    ("frost",      (186, 230, 253), (240, 249, 255), (14, 165, 233)),
    ("cyber",      (34, 211, 238),  (165, 243, 252), (14, 116, 144)),
    ("solar",      (245, 158, 11),  (254, 249, 195), (217, 119, 6)),
    ("emerald",    (52, 211, 153),  (167, 243, 208), (5, 150, 105)),
    ("crimson",    (248, 113, 113), (254, 202, 202), (185, 28, 28)),
    ("nebula",     (232, 121, 249), (245, 208, 254), (109, 40, 217)),
    ("phantom",    (45, 212, 191),  (204, 251, 241), (15, 118, 110)),
]


def draw_outer_ring(theme_name: str, c_main: Tuple[int, int, int], c_hi: Tuple[int, int, int], c_deep: Tuple[int, int, int]) -> None:
    w, frames = 256, 8
    sheet = Image.new("RGBA", (w, w * frames), (0, 0, 0, 0))
    c = w // 2
    for f in range(frames):
        phase = f / float(frames) * math.pi * 2.0
        frame = Image.new("RGBA", (w, w), (0, 0, 0, 0))
        glow = Image.new("RGBA", (w, w), (0, 0, 0, 0))
        gd = ImageDraw.Draw(glow)
        pulse = 0.8 + 0.2 * math.sin(phase)

        # Segmented glowing outer crescent arcs
        for k in range(6):
            start_deg = (k * 60) + (phase * 180 / math.pi)
            end_deg = start_deg + 36
            gd.arc([10, 10, w - 10, w - 10], start=start_deg, end=end_deg,
                   fill=(c_main[0], c_main[1], c_main[2], int(190 * pulse)), width=8)
            gd.arc([24, 24, w - 24, w - 24], start=start_deg + 14, end=start_deg + 46,
                   fill=(c_deep[0], c_deep[1], c_deep[2], int(145 * pulse)), width=5)
        glow = glow.filter(ImageFilter.GaussianBlur(5))
        frame = Image.alpha_composite(frame, glow)
        dr = ImageDraw.Draw(frame)

        # Crisp rune-compass rays and outer orbital diamond nodes
        for k in range(16):
            ang = -phase * 0.5 + k * (2 * math.pi / 16)
            inner = 96 if k % 2 == 0 else 104
            outer = 122 if k % 2 == 0 else 116
            x1, y1 = c + math.cos(ang) * inner, c + math.sin(ang) * inner
            x2, y2 = c + math.cos(ang) * outer, c + math.sin(ang) * outer
            dr.line([(x1, y1), (x2, y2)], fill=(c_hi[0], c_hi[1], c_hi[2], 215 if k % 2 == 0 else 140), width=3 if k % 2 == 0 else 2)
            if k % 4 == 0:
                dx, dy = c + math.cos(ang) * 112, c + math.sin(ang) * 112
                r = 6
                dr.polygon([(dx, dy - r), (dx + r, dy), (dx, dy + r), (dx - r, dy)],
                           fill=(255, 255, 255, 235), outline=(c_main[0], c_main[1], c_main[2], 255))

        # Orbiting stardust wisps
        rng = random.Random(hash(theme_name + "_outer") + f * 53)
        for _ in range(32):
            ang = rng.uniform(0, math.pi * 2)
            rad = rng.uniform(86, 123)
            sx, sy = c + math.cos(ang) * rad, c + math.sin(ang) * rad
            sr = rng.uniform(1.6, 3.8)
            dr.ellipse([sx - sr, sy - sr, sx + sr, sy + sr], fill=(c_hi[0], c_hi[1], c_hi[2], rng.randint(120, 245)))

        # Crisp concentric hairline compass rings
        dr.ellipse([16, 16, w - 16, w - 16], outline=(c_hi[0], c_hi[1], c_hi[2], int(135 * pulse)), width=2)
        dr.ellipse([30, 30, w - 30, w - 30], outline=(c_main[0], c_main[1], c_main[2], int(110 * pulse)), width=2)

        sheet.paste(frame, (0, f * w))

    FX_DIR.mkdir(parents=True, exist_ok=True)
    out = FX_DIR / f"ring_outer_{theme_name}.png"
    sheet.save(out, format="PNG", optimize=False, compress_level=2)
    out.with_suffix(".png.mcmeta").write_text(json.dumps({"animation": {"frametime": 2, "interpolate": True}}))


def main() -> int:
    for tname, c_main, c_hi, c_deep in FX_THEMES:
        draw_outer_ring(tname, c_main, c_hi, c_deep)
    total = sum(p.stat().st_size for p in FX_DIR.glob("ring_outer_*.png"))
    print(f"Generated 12 outer sigil halo flipbooks: {total/1024/1024:.2f} MiB")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
