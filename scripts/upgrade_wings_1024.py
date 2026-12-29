#!/usr/bin/env python3
"""
Upgrades all 24 Abyss wing diffuse textures (12 upgraded classic + 12 new Mythic) from
512x512 -> ultra-crisp 1024x1024 HD feather/scale/metal/crystal atlases while keeping the
exact logical 128x128 UV layout (8x sharper per axis!). Recomputes SHA-256 hashes in
cosmetics_catalog.json cleanly.
"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path
import sys

from PIL import Image

REPO = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO / "scripts"))
import upgrade_wings_and_hd_pack as v5  # noqa: E402

RES = 1024
HALF = RES // 2


def main() -> int:
    cat = json.loads(v5.CATALOG_PATH.read_text(encoding="utf-8"))
    upgraded = 0
    for it in cat["items"]:
        if it.get("slot") != "wings":
            continue
        cid = it["id"]
        mat_p = v5.MATS_DIR / f"{cid}.material.json"
        pattern = "feather"
        if mat_p.is_file():
            try:
                pattern = json.loads(mat_p.read_text(encoding="utf-8")).get("pattern", "feather")
            except Exception:
                pass
        p = v5.hex_rgb(it.get("defaultPrimary", "#38BDF8"))
        s = v5.hex_rgb(it.get("defaultSecondary", "#1E293B"))
        a = v5.hex_rgb(it.get("defaultAccent", "#E0F2FE"))
        e = a
        seed = int(hashlib.md5(cid.encode()).hexdigest()[:8], 16)

        img = Image.new("RGBA", (RES, RES), (0, 0, 0, 0))
        v5.paint_hd_quadrant(img, 0,    0,    HALF, p, v5.mix(p, (255, 255, 255), 0.36), v5.scale_rgb(p, 0.54), pattern, False, seed + 11)
        v5.paint_hd_quadrant(img, HALF, 0,    HALF, s, v5.mix(s, (255, 255, 255), 0.34), v5.scale_rgb(s, 0.50), "metal" if pattern == "feather" else pattern, False, seed + 22)
        v5.paint_hd_quadrant(img, 0,    HALF, HALF, a, v5.mix(a, (255, 255, 255), 0.42), v5.scale_rgb(a, 0.60), pattern, False, seed + 33)
        v5.paint_hd_quadrant(img, HALF, HALF, HALF, e, (255, 255, 255),                  v5.mix(e, a, 0.45),    "energy", True, seed + 44)

        out = v5.TEX_DIR / f"{cid}.png"
        img.save(out, format="PNG", optimize=False, compress_level=2)
        raw = out.read_bytes()
        it["integrity"]["textureSha256"] = hashlib.sha256(raw).hexdigest()
        it["integrity"]["textureBytes"] = len(raw)
        upgraded += 1

    v5.CATALOG_PATH.write_text(json.dumps(cat, indent=2) + "\n", encoding="utf-8")
    total_b = sum((v5.TEX_DIR / f"{it['id']}.png").stat().st_size for it in cat["items"] if it.get("slot") == "wings")
    print(f"Upgraded {upgraded} Abyss Wing atlases to 1024x1024 HD: {total_b/1024/1024:.2f} MiB")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
