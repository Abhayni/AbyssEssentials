#!/usr/bin/env python3
"""
Abyss Essentials — Automated 3D Cosmetics Asset Validator.

Validates:
- Exact total count >= 105 and every required category minimum
- Unique cosmetic IDs (no duplicates)
- Unique 3D geometry topology hashes (rejects identical-geometry reskins!)
- Every model (.geo.json), texture (.png), animation (.animation.json), material (.material.json) exists
- Valid PNG signature, IHDR 64x64 RGBA, and SHA-256 integrity matching catalog
- Valid JSON schemas for Bedrock geometry 1.12.0 & animations 1.8.0
- Every cosmetic is free (free == true, priceCoins == 0)
- Zero unexpected placeholder single-cube models (every model >= 5 sculpted cubes!)
"""

from __future__ import annotations

import hashlib
import json
import struct
import sys
from pathlib import Path
from typing import Dict, List

ROOT = Path(__file__).resolve().parent.parent
RES_ROOT = ROOT / "mods" / "abyss-essentials" / "src" / "main" / "resources"
CATALOG_PATH = RES_ROOT / "assets" / "abyss" / "catalog" / "cosmetics_catalog.json"

REQUIRED_MINIMUMS: Dict[str, int] = {
    "hats_headwear": 15,
    "wings": 12,
    "back_accessories": 12,
    "shoulder_pets": 10,
    "masks_face": 12,
    "capes": 8,
    "auras_effects": 10,
    "fantasy_helmets": 8,
    "companions": 8,
    "special_accessories": 10,
}

PRESERVED_EXISTING_IDS = {
    "hat_abyss_cap", "hat_propeller", "hat_royal_crown", "hat_grand_crown",
    "hat_plant_sprout", "hat_frog_hood", "hat_wizard",
    "head_angel_halo", "head_void_halo", "head_cat_ears", "head_demon_horns",
    "face_visor", "face_shades", "face_kitsune_mask",
    "wings_celestial", "wings_cyber", "wings_dragon", "wings_fairy",
    "back_backpack", "back_katana", "back_jetpack",
    "cape_abyss_wave", "cape_magma", "cape_sakura",
    "pet_star_drone", "pet_mini_chick", "pet_void_slime",
    "fx_frost_orbit", "fx_sakura_drift", "fx_ember_ring",
}


def geometry_hash(bones: List[dict]) -> str:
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


def main() -> int:
    errors: List[str] = []
    if not CATALOG_PATH.is_file():
        print(f"FAIL: missing catalog at {CATALOG_PATH}")
        return 1

    catalog = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))
    items = catalog.get("items", [])
    if len(items) < 105:
        errors.append(f"Expected >= 105 cosmetics, found {len(items)}")

    seen_ids = set()
    seen_geo: Dict[str, str] = {}
    cat_counts: Dict[str, int] = {}
    total_cubes = 0
    total_model_bytes = 0
    total_tex_bytes = 0
    min_cubes = 9999
    max_cubes = 0

    for item in items:
        cid = item.get("id", "")
        if not cid or cid in seen_ids:
            errors.append(f"Duplicate or blank ID: {cid!r}")
        seen_ids.add(cid)

        cat = item.get("category", "")
        cat_counts[cat] = cat_counts.get(cat, 0) + 1

        if item.get("free") is not True or item.get("priceCoins", -1) != 0:
            errors.append(f"{cid}: must be 100% free (priceCoins=0)")

        assets = item.get("assets", {})
        integrity = item.get("integrity", {})

        # Model check
        mpath = RES_ROOT / assets.get("model", "")
        if not mpath.is_file():
            errors.append(f"{cid}: missing model {mpath}")
            continue
        mbytes = mpath.read_bytes()
        total_model_bytes += len(mbytes)
        if hashlib.sha256(mbytes).hexdigest() != integrity.get("modelSha256"):
            errors.append(f"{cid}: model SHA-256 mismatch")
        mdoc = json.loads(mbytes.decode("utf-8"))
        if mdoc.get("format_version") != "1.12.0":
            errors.append(f"{cid}: unexpected model format_version")
        geos = mdoc.get("minecraft:geometry", [])
        if len(geos) != 1:
            errors.append(f"{cid}: expected 1 geometry block")
            continue
        bones = geos[0].get("bones", [])
        cubes = sum(len(b.get("cubes", [])) for b in bones)
        total_cubes += cubes
        min_cubes = min(min_cubes, cubes)
        max_cubes = max(max_cubes, cubes)
        if cubes < 5:
            errors.append(f"{cid}: only {cubes} cubes (minimum 5 for detailed 3D geometry)")
        for b in bones:
            for c in b.get("cubes", []):
                sx, sy, sz = c.get("size", [0, 0, 0])
                if min(sx, sy, sz) < 0.25:
                    errors.append(f"{cid}: flat billboard/2D plane detected in bone {b.get('name')} size={[sx, sy, sz]} (must be >= 0.25 on all 3 axes)")
                    break
        ghash = geometry_hash(bones)
        if ghash in seen_geo:
            errors.append(f"{cid}: duplicate geometry matches {seen_geo[ghash]} (hash={ghash})")
        seen_geo[ghash] = cid

        # Texture PNG check
        tpath = RES_ROOT / assets.get("texture", "")
        if not tpath.is_file():
            errors.append(f"{cid}: missing texture {tpath}")
            continue
        tbytes = tpath.read_bytes()
        total_tex_bytes += len(tbytes)
        if hashlib.sha256(tbytes).hexdigest() != integrity.get("textureSha256"):
            errors.append(f"{cid}: texture SHA-256 mismatch")
        if tbytes[:8] != b"\x89PNG\r\n\x1a\n" or tbytes[12:16] != b"IHDR":
            errors.append(f"{cid}: invalid PNG header")
        w, h, depth, colortype = struct.unpack(">IIBB", tbytes[16:26])
        if (w, h, depth, colortype) not in ((64, 64, 8, 6), (128, 128, 8, 6)):
            errors.append(f"{cid}: unexpected PNG format {(w, h, depth, colortype)}")

        # Animation check
        apath = RES_ROOT / assets.get("animation", "")
        if not apath.is_file():
            errors.append(f"{cid}: missing animation {apath}")
            continue
        abytes = apath.read_bytes()
        if hashlib.sha256(abytes).hexdigest() != integrity.get("animationSha256"):
            errors.append(f"{cid}: animation SHA-256 mismatch")
        adoc = json.loads(abytes.decode("utf-8"))
        if adoc.get("format_version") != "1.8.0" or not adoc.get("animations"):
            errors.append(f"{cid}: invalid animation schema")

        # Material check
        matpath = RES_ROOT / assets.get("material", "")
        if not matpath.is_file():
            errors.append(f"{cid}: missing material {matpath}")
            continue
        matdoc = json.loads(matpath.read_text(encoding="utf-8"))
        if matdoc.get("id") != cid:
            errors.append(f"{cid}: material id mismatch")

    for req_cat, req_min in REQUIRED_MINIMUMS.items():
        actual = cat_counts.get(req_cat, 0)
        if actual < req_min:
            errors.append(f"Category {req_cat}: got {actual}, required >= {req_min}")

    missing_preserved = sorted(PRESERVED_EXISTING_IDS - seen_ids)
    if missing_preserved:
        errors.append(f"Missing preserved existing IDs: {missing_preserved}")

    if errors:
        print(f"FAIL: {len(errors)} validation errors:")
        for e in errors[:40]:
            print(f"  - {e}")
        return 1

    print("PASS: Abyss 3D Cosmetics Asset Pipeline Validation")
    print(f"  Total cosmetics:        {len(items)} (unique IDs={len(seen_ids)}, unique geometries={len(seen_geo)})")
    print(f"  Preserved existing IDs: {len(PRESERVED_EXISTING_IDS)}/{len(PRESERVED_EXISTING_IDS)}")
    print(f"  Total 3D cubes:         {total_cubes} (min={min_cubes}, max={max_cubes}, avg={total_cubes/len(items):.1f})")
    print(f"  Total model bytes:      {total_model_bytes:,} B ({total_model_bytes/1024:.1f} KiB)")
    print(f"  Total texture bytes:    {total_tex_bytes:,} B ({total_tex_bytes/1024:.1f} KiB)")
    for k, v in sorted(cat_counts.items()):
        print(f"  - {k}: {v} (min {REQUIRED_MINIMUMS.get(k, 0)})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
