#!/usr/bin/env python3
"""
Non-destructive additive importer that completes the ENTIRE user-uploaded main Drive pack
(darkwitherset, cosmo_pack, dragonstone_guardians, galaxy_set) while preserving ALL existing
54 deluxe items, 20 classic_assets items, and 3 armor layer sets.

Adds the 33 previously-skipped unique models (rifle, knife, grenade, tools, fishing rods,
charged bows/crossbows, blocking shields, alternate full 3D capes) + extra unused animated
textures from the main Drive pack (elytra.png, soul_animation_sword_1/2, shield_animation_1,
cape_animation_2).
"""

from __future__ import annotations

import json
import shutil
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from PIL import Image

DRIVE_ROOT = Path(
    "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/"
    "1b00b775-a297-4bf7-9b93-238a710a7868/scratch/drive_pack/full"
)
REPO_ROOT = Path(__file__).resolve().parent.parent
OUT_ROOT = REPO_ROOT / "mods" / "abyss-essentials" / "src" / "main" / "resources" / "assets" / "abyss_packs"

# (id, name, pack_key, model_rel, slot, attachment, rarity, offset_xyz, rot_xyz, scale)
EXTRA_PACK_ITEMS: List[Tuple[str, str, str, str, str, str, str, List[float], List[float], float]] = [
    # --- DARK WITHER SET EXTRAS (11) ---
    ("dw_pickaxe",           "Dark Wither Pickaxe",       "darkwitherset", "pickaxe.json",                "back", "body", "rare",      [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("dw_hoe",               "Dark Wither Hoe",           "darkwitherset", "hoe.json",                    "back", "body", "rare",      [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("dw_shovel",            "Dark Wither Shovel",        "darkwitherset", "shovel.json",                 "back", "body", "common",    [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("dw_fishing_rod",       "Dark Wither Rod",           "darkwitherset", "fishing_rod.json",            "back", "body", "rare",      [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("dw_fishing_rod_cast",  "Dark Wither Cast Rod",      "darkwitherset", "fishing_rod_cast.json",       "back", "body", "rare",      [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("dw_shield_blocking",   "Dark Wither Guard Shield",  "darkwitherset", "shield_blocking.json",        "back", "body", "epic",      [0.0, 5.5, 3.2], [0.0, 180.0, 0.0], 0.94),
    ("dw_bow_charged",       "Dark Wither Charged Bow",   "darkwitherset", "bow_2.json",                  "back", "body", "epic",      [0.0, 5.0, 2.9], [0.0, 0.0, -35.0], 0.98),
    ("dw_crossbow_charged",  "Dark Wither Charged X-Bow", "darkwitherset", "crossbow_charged.json",       "back", "body", "epic",      [0.0, 5.0, 3.0], [0.0, 180.0, 0.0], 0.88),
    ("dw_crossbow_firework", "Dark Wither Rocket X-Bow",  "darkwitherset", "crossbow_firework.json",      "back", "body", "legendary", [0.0, 5.0, 3.0], [0.0, 180.0, 0.0], 0.88),
    ("dw_cape_full",         "Dark Wither Royal Cape",    "darkwitherset", "cape.json",                   "cape", "body", "legendary", [0.0, 2.0, 2.5], [0.0, 180.0, 0.0], 1.18),
    ("dw_cape_variant",      "Dark Wither Mantle Cape",   "darkwitherset", "cape_cosmetic_normal_2.json", "cape", "body", "epic",      [0.0, 2.0, 2.4], [0.0, 180.0, 0.0], 1.15),

    # --- COSMO PACK EXTRAS (7) ---
    ("cp_pickaxe",           "Cosmo Pickaxe",             "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/pickaxe.json",          "back", "body", "rare", [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("cp_hoe",               "Cosmo Hoe",                 "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/hoe.json",              "back", "body", "rare", [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("cp_shovel",            "Cosmo Shovel",              "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/shovel.json",           "back", "body", "common", [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("cp_fishing_rod",       "Cosmo Rod",                 "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/fishing_rod.json",      "back", "body", "rare", [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("cp_fishing_rod_cast",  "Cosmo Cast Rod",            "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/fishing_rod_cast.json", "back", "body", "rare", [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("cp_shield_blocking",   "Cosmo Guard Shield",        "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/shield_blocking.json",  "back", "body", "epic", [0.0, 5.5, 3.2], [0.0, 180.0, 0.0], 0.94),
    ("cp_bow_charged",       "Cosmo Charged Bow",         "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/bow_2.json",            "back", "body", "epic", [0.0, 5.0, 2.9], [0.0, 0.0, -35.0], 0.98),

    # --- DRAGONSTONE GUARDIANS EXTRAS (6) ---
    ("ds_pickaxe",           "Dragonstone Pickaxe",       "dragonstone_guardians", "dragonstone_guardians/models/pickaxe.json",          "back", "body", "rare",   [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("ds_hoe",               "Dragonstone Hoe",           "dragonstone_guardians", "dragonstone_guardians/models/hoe.json",              "back", "body", "rare",   [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("ds_shovel",            "Dragonstone Shovel",        "dragonstone_guardians", "dragonstone_guardians/models/shovel.json",           "back", "body", "common", [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("ds_fishing_rod",       "Dragonstone Rod",           "dragonstone_guardians", "dragonstone_guardians/models/fishing_rod.json",      "back", "body", "rare",   [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("ds_fishing_rod_cast",  "Dragonstone Cast Rod",      "dragonstone_guardians", "dragonstone_guardians/models/fishing_rod_cast.json", "back", "body", "rare",   [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("ds_bow_charged",       "Dragonstone Charged Bow",   "dragonstone_guardians", "dragonstone_guardians/models/bow_2.json",            "back", "body", "epic",   [0.0, 5.0, 2.9], [0.0, 0.0, -35.0], 0.98),

    # --- GALAXY SET EXTRAS (9) ---
    ("gx_rifle",             "Galaxy Blaster Rifle",      "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/rifle.json",            "back", "body", "legendary", [0.0, 5.2, 3.0], [0.0, 0.0, -35.0], 1.06),
    ("gx_knife",             "Galaxy Plasma Knife",       "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/knife.json",            "back", "body", "epic",      [0.0, 5.2, 2.8], [0.0, 0.0, -40.0], 0.96),
    ("gx_grenade",           "Galaxy Nova Grenade",       "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/grenade.json",          "back", "body", "rare",      [0.0, 5.6, 3.0], [0.0, 180.0, 0.0], 0.72),
    ("gx_pickaxe",           "Galaxy Pickaxe",            "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/pickaxe.json",          "back", "body", "rare",      [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("gx_hoe",               "Galaxy Hoe",                "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/hoe.json",              "back", "body", "rare",      [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("gx_shovel",            "Galaxy Shovel",             "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/shovel.json",           "back", "body", "common",    [0.0, 5.2, 2.8], [0.0, 0.0, -35.0], 1.00),
    ("gx_fishing_rod",       "Galaxy Rod",                "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/fishing_rod.json",      "back", "body", "rare",      [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("gx_fishing_rod_cast",  "Galaxy Cast Rod",           "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/fishing_rod_cast.json", "back", "body", "rare",      [0.0, 5.2, 2.9], [0.0, 0.0, -32.0], 1.00),
    ("gx_bow_charged",       "Galaxy Charged Bow",        "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/bow_2.json",            "back", "body", "epic",      [0.0, 5.0, 2.9], [0.0, 0.0, -35.0], 0.98),
]

PACK_SEARCH_ROOTS = {
    "darkwitherset": DRIVE_ROOT,
    "cosmo_pack": DRIVE_ROOT / "contents" / "cosmo_pack",
    "dragonstone_guardians": DRIVE_ROOT / "dragonstone_guardians",
    "galaxy_set": DRIVE_ROOT / "GalaxyWeaponsTools",
}


def find_pack_png(pack_key: str, ref: str) -> Optional[Path]:
    if not ref:
        return None
    name = ref.split(":")[-1].split("/")[-1]
    if not name.endswith(".png"):
        name += ".png"
    for p in PACK_SEARCH_ROOTS[pack_key].rglob(name):
        return p
    for p in DRIVE_ROOT.rglob(name):
        return p
    return None


def copy_texture_bundle(src_png: Path, pack_key: str, copied_tex: Dict[str, str]) -> Tuple[str, bool, bool]:
    fname = src_png.name.replace("-", "_")
    dest_dir = OUT_ROOT / "textures" / pack_key
    dest_dir.mkdir(parents=True, exist_ok=True)
    dest = dest_dir / fname
    rel = f"textures/{pack_key}/{fname}"
    if rel not in copied_tex:
        shutil.copy2(src_png, dest)
        copied_tex[rel] = str(src_png)

    has_anim = False
    src_mc = src_png.with_suffix(src_png.suffix + ".mcmeta")
    if src_mc.is_file():
        shutil.copy2(src_mc, dest.with_suffix(dest.suffix + ".mcmeta"))
        has_anim = True
    else:
        try:
            with Image.open(src_png) as im:
                if im.width > 0 and im.height >= im.width * 2 and im.height % im.width == 0:
                    dest.with_suffix(dest.suffix + ".mcmeta").write_text(
                        json.dumps({"animation": {"frametime": 2, "interpolate": True}})
                    )
                    has_anim = True
        except Exception:
            pass

    has_em = False
    src_em = src_png.parent / f"{src_png.stem}_e.png"
    if src_em.is_file():
        em_name = fname[:-4] + "_e.png"
        shutil.copy2(src_em, dest_dir / em_name)
        src_em_mc = src_em.with_suffix(src_em.suffix + ".mcmeta")
        if src_em_mc.is_file():
            shutil.copy2(src_em_mc, dest_dir / (em_name + ".mcmeta"))
        has_em = True
    return rel, has_anim, has_em


def build_elytra_model(tex_rel: str) -> Dict[str, Any]:
    return {
        "texture_size": [64, 32],
        "textures": {"0": tex_rel},
        "elements": [
            {
                "from": [-1.5, 1.5, 7.6],
                "to": [7.5, 16.0, 9.2],
                "rotation": {"origin": [7.5, 15.0, 8.4], "axis": "z", "angle": -15},
                "faces": {
                    "north": {"uv": [5.5, 0.0, 10.5, 10.5], "texture": "#0"},
                    "south": {"uv": [5.5, 0.0, 10.5, 10.5], "texture": "#0"},
                    "west": {"uv": [5.5, 0.0, 6.0, 10.5], "texture": "#0"},
                    "east": {"uv": [10.0, 0.0, 10.5, 10.5], "texture": "#0"},
                    "up": {"uv": [5.5, 0.0, 10.5, 1.0], "texture": "#0"},
                    "down": {"uv": [5.5, 9.5, 10.5, 10.5], "texture": "#0"},
                },
            },
            {
                "from": [8.5, 1.5, 7.6],
                "to": [17.5, 16.0, 9.2],
                "rotation": {"origin": [8.5, 15.0, 8.4], "axis": "z", "angle": 15},
                "faces": {
                    "north": {"uv": [10.5, 0.0, 5.5, 10.5], "texture": "#0"},
                    "south": {"uv": [10.5, 0.0, 5.5, 10.5], "texture": "#0"},
                    "west": {"uv": [10.0, 0.0, 10.5, 10.5], "texture": "#0"},
                    "east": {"uv": [5.5, 0.0, 6.0, 10.5], "texture": "#0"},
                    "up": {"uv": [10.5, 0.0, 5.5, 1.0], "texture": "#0"},
                    "down": {"uv": [10.5, 9.5, 5.5, 10.5], "texture": "#0"},
                },
            },
        ],
    }


def main() -> int:
    cat_path = OUT_ROOT / "pack_catalog.json"
    cat = json.loads(cat_path.read_text(encoding="utf-8"))
    items: List[Dict[str, Any]] = list(cat.get("items", []))
    existing_ids = {it["id"] for it in items}
    copied_tex: Dict[str, str] = {}

    added = 0
    for cid, name, pack_key, model_rel, slot, attach, rarity, off, rot, scale in EXTRA_PACK_ITEMS:
        if cid in existing_ids:
            continue
        src_model = DRIVE_ROOT / model_rel
        if not src_model.is_file():
            print(f"SKIP missing {src_model}")
            continue
        raw = json.loads(src_model.read_text(encoding="utf-8"))
        raw_tex = raw.get("textures", {})
        resolved_tex: Dict[str, str] = {}
        item_anim = False
        item_em = False
        for k, ref in raw_tex.items():
            if k == "particle":
                continue
            sp = find_pack_png(pack_key, ref)
            if sp is not None:
                rel, ha, he = copy_texture_bundle(sp, pack_key, copied_tex)
                resolved_tex[k] = rel
                item_anim = item_anim or ha
                item_em = item_em or he
        elements = raw.get("elements", [])
        clean_doc = {
            "id": cid,
            "pack": pack_key,
            "texture_size": raw.get("texture_size", [16, 16]),
            "textures": resolved_tex,
            "elements": elements,
            "display": raw.get("display", {}),
        }
        dest_model = OUT_ROOT / "models" / pack_key / f"{cid}.json"
        dest_model.parent.mkdir(parents=True, exist_ok=True)
        dest_model.write_text(json.dumps(clean_doc, separators=(",", ":")), encoding="utf-8")
        items.append({
            "id": cid,
            "name": name,
            "pack": pack_key,
            "slot": slot,
            "attachment": attach,
            "rarity": rarity,
            "free": True,
            "priceCoins": 0,
            "animated": item_anim,
            "emissive": item_em,
            "elementCount": len(elements),
            "textureCount": len(resolved_tex),
            "model": f"models/{pack_key}/{cid}.json",
            "offset": off,
            "rotation": rot,
            "scale": scale,
        })
        existing_ids.add(cid)
        added += 1

    # Also copy ALL remaining unused extra textures from main Drive pack root so 100% of pack art is included
    for extra_name in ["elytra.png", "soul_animation_sword_1.png", "soul_animation_sword_2.png", "shield_animation_1.png", "cape_animation_2.png"]:
        sp = DRIVE_ROOT / extra_name
        if sp.is_file():
            copy_texture_bundle(sp, "darkwitherset", copied_tex)

    # Create wearable Dark Wither Elytra Wings directly from main Drive pack's elytra.png!
    dw_elytra_id = "dw_elytra_wings"
    if dw_elytra_id not in existing_ids and (OUT_ROOT / "textures/darkwitherset/elytra.png").is_file():
        emod = build_elytra_model("textures/darkwitherset/elytra.png")
        emod["id"] = dw_elytra_id
        emod["pack"] = "darkwitherset"
        dest = OUT_ROOT / "models/darkwitherset" / f"{dw_elytra_id}.json"
        dest.write_text(json.dumps(emod, separators=(",", ":")), encoding="utf-8")
        items.append({
            "id": dw_elytra_id,
            "name": "Dark Wither Elytra",
            "pack": "darkwitherset",
            "slot": "wings",
            "attachment": "body",
            "rarity": "legendary",
            "free": True,
            "priceCoins": 0,
            "animated": False,
            "emissive": False,
            "elementCount": 2,
            "textureCount": 1,
            "model": f"models/darkwitherset/{dw_elytra_id}.json",
            "offset": [0.0, 2.2, 2.6],
            "rotation": [0.0, 180.0, 0.0],
            "scale": 1.35,
        })
        added += 1

    cat["totalItems"] = len(items)
    cat["packCount"] = 5
    cat["items"] = items
    cat_path.write_text(json.dumps(cat, indent=2) + "\n", encoding="utf-8")

    by_pack: Dict[str, int] = {}
    for it in items:
        by_pack[it["pack"]] = by_pack.get(it["pack"], 0) + 1
    total_el = sum(it.get("elementCount", 0) for it in items)
    total_anim = sum(1 for it in items if it.get("animated"))
    total_em = sum(1 for it in items if it.get("emissive"))
    raw_bytes = sum(p.stat().st_size for p in OUT_ROOT.rglob("*") if p.is_file())
    print(f"Added {added} items from main Drive pack! Total pack items: {len(items)} (+ {len(cat['armorSets'])} armor sets)")
    print(f"  By pack: {by_pack}")
    print(f"  Total elements: {total_el}, animated: {total_anim}, emissive: {total_em}")
    print(f"  Total abyss_packs size: {raw_bytes:,} B ({raw_bytes/1024/1024:.2f} MiB)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
