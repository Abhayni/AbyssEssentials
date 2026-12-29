#!/usr/bin/env python3
"""
Abyss Essentials — Importer for the 4 user-uploaded Minecraft Java Item-Model Packs:
  1. darkwitherset          (root of Drive pack folder)
  2. cosmo_pack             (contents/cosmo_pack/)
  3. dragonstone_guardians  (dragonstone_guardians/)
  4. galaxy_set             (GalaxyWeaponsTools/)

Copies ALL models, multi-frame .png.mcmeta flipbook animations, and paired *_e.png
emissive maps into mods/abyss-essentials/src/main/resources/assets/abyss_packs/ with
normalized resource paths, and writes pack_catalog.json for the live Java renderer.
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
PACK_ITEMS: List[Tuple[str, str, str, str, str, str, str, List[float], List[float], float]] = [
    # --- DARK WITHER SET (15) ---
    ("dw_cape",       "Dark Wither Cape",       "darkwitherset", "cape_cosmetic.json",      "cape",   "body", "legendary", [0.0, 2.0, 2.4],  [0.0, 180.0, 0.0], 1.15),
    ("dw_helmet",     "Dark Wither Helm",       "darkwitherset", "helmet.json",             "helmet", "head", "epic",      [0.0, -4.0, 0.0], [0.0, 0.0, 0.0],   1.02),
    ("dw_sword",      "Dark Wither Sword",      "darkwitherset", "sword.json",              "back",   "body", "epic",      [0.0, 5.0, 2.8],  [0.0, 0.0, -40.0], 1.05),
    ("dw_greatsword", "Dark Wither Greatsword", "darkwitherset", "greatsword.json",         "back",   "body", "legendary", [0.0, 5.5, 2.9],  [0.0, 0.0, -38.0], 1.12),
    ("dw_scythe",     "Dark Wither Scythe",     "darkwitherset", "scythe.json",             "back",   "body", "legendary", [0.0, 5.5, 2.9],  [0.0, 0.0, -34.0], 1.08),
    ("dw_staff",      "Dark Wither Staff",      "darkwitherset", "staff.json",              "back",   "body", "epic",      [0.0, 5.0, 2.9],  [0.0, 0.0, -32.0], 1.05),
    ("dw_hammer",     "Dark Wither Hammer",     "darkwitherset", "hammer.json",             "back",   "body", "legendary", [0.0, 5.0, 3.0],  [0.0, 0.0, -36.0], 1.02),
    ("dw_shield",     "Dark Wither Shield",     "darkwitherset", "shield.json",             "back",   "body", "epic",      [0.0, 5.5, 3.2],  [0.0, 180.0, 0.0], 0.92),
    ("dw_axe",        "Dark Wither Axe",        "darkwitherset", "axe.json",                "back",   "body", "rare",      [0.0, 5.0, 2.8],  [0.0, 0.0, -36.0], 1.02),
    ("dw_spear",      "Dark Wither Spear",      "darkwitherset", "spear.json",              "back",   "body", "rare",      [0.0, 5.5, 2.8],  [0.0, 0.0, -35.0], 1.08),
    ("dw_trident",    "Dark Wither Trident",    "darkwitherset", "trident.json",            "back",   "body", "epic",      [0.0, 5.5, 2.8],  [0.0, 0.0, -35.0], 1.06),
    ("dw_bow",        "Dark Wither Bow",        "darkwitherset", "bow.json",                "back",   "body", "rare",      [0.0, 5.0, 2.9],  [0.0, 0.0, -35.0], 0.95),
    ("dw_crossbow",   "Dark Wither Crossbow",   "darkwitherset", "crossbow.json",           "back",   "body", "rare",      [0.0, 5.0, 3.0],  [0.0, 180.0, 0.0], 0.85),
    ("dw_key",        "Dark Wither Relic Key",  "darkwitherset", "key.json",                "back",   "body", "rare",      [0.0, 5.0, 2.7],  [0.0, 0.0, -35.0], 0.88),
    ("dw_chest",      "Dark Wither Pack",       "darkwitherset", "chest.json",              "back",   "body", "epic",      [0.0, 6.2, 4.2],  [0.0, 180.0, 0.0], 0.65),

    # --- COSMO PACK (14) ---
    ("cp_wings",      "Cosmo Wings",            "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/wings.json",      "wings", "body", "mythic",    [0.0, 2.5, 2.6], [0.0, 180.0, 0.0], 1.38),
    ("cp_sword",      "Cosmo Sword",            "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/sword.json",      "back",  "body", "legendary", [0.0, 5.2, 2.8], [0.0, 0.0, -40.0], 1.06),
    ("cp_blade",      "Cosmo Blade",            "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/blade.json",      "back",  "body", "epic",      [0.0, 5.2, 2.8], [0.0, 0.0, -40.0], 1.06),
    ("cp_battle_axe", "Cosmo Battle Axe",       "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/battle_axe.json", "back", "body", "legendary", [0.0, 5.2, 2.9], [0.0, 0.0, -36.0], 1.04),
    ("cp_halberd",    "Cosmo Halberd",          "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/halberd.json",    "back",  "body", "epic",      [0.0, 5.5, 2.9], [0.0, 0.0, -34.0], 1.08),
    ("cp_sickle",     "Cosmo Sickle",           "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/sickle.json",     "back",  "body", "epic",      [0.0, 5.2, 2.9], [0.0, 0.0, -36.0], 1.05),
    ("cp_spear",      "Cosmo Spear",            "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/spear.json",      "back",  "body", "rare",      [0.0, 5.5, 2.8], [0.0, 0.0, -35.0], 1.08),
    ("cp_staff",      "Cosmo Staff",            "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/staff.json",      "back",  "body", "legendary", [0.0, 5.4, 2.9], [0.0, 0.0, -32.0], 1.06),
    ("cp_dagger",     "Cosmo Dagger",           "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/dagger.json",     "back",  "body", "rare",      [0.0, 5.2, 2.7], [0.0, 0.0, -40.0], 0.90),
    ("cp_shield",     "Cosmo Shield",           "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/shield.json",     "back",  "body", "epic",      [0.0, 5.5, 3.2], [0.0, 180.0, 0.0], 0.92),
    ("cp_bow",        "Cosmo Bow",              "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/bow.json",        "back",  "body", "rare",      [0.0, 5.0, 2.9], [0.0, 0.0, -35.0], 0.96),
    ("cp_axe",        "Cosmo Axe",              "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/axe.json",        "back",  "body", "rare",      [0.0, 5.0, 2.8], [0.0, 0.0, -36.0], 1.02),
    ("cp_chest",      "Cosmo Relic Pack",       "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/chest.json",      "back",  "body", "epic",      [0.0, 6.2, 4.2], [0.0, 180.0, 0.0], 0.65),
    ("cp_key",        "Cosmo Relic Key",        "cosmo_pack", "contents/cosmo_pack/resourcepack/assets/cosmo_pack/models/key.json",        "back",  "body", "rare",      [0.0, 5.0, 2.7], [0.0, 0.0, -35.0], 0.88),

    # --- DRAGONSTONE GUARDIANS (13) ---
    ("ds_wings",      "Dragonstone Wings",      "dragonstone_guardians", "dragonstone_guardians/models/wings.json",      "wings", "body", "mythic",    [0.0, 2.2, 2.7], [0.0, 180.0, 0.0], 1.32),
    ("ds_sword",      "Dragonstone Sword",      "dragonstone_guardians", "dragonstone_guardians/models/sword.json",      "back",  "body", "legendary", [0.0, 5.2, 2.8], [0.0, 0.0, -40.0], 1.06),
    ("ds_blade",      "Dragonstone Blade",      "dragonstone_guardians", "dragonstone_guardians/models/blade.json",      "back",  "body", "epic",      [0.0, 5.2, 2.8], [0.0, 0.0, -40.0], 1.06),
    ("ds_battle_axe", "Dragonstone Battle Axe", "dragonstone_guardians", "dragonstone_guardians/models/battle_axe.json", "back",  "body", "legendary", [0.0, 5.2, 2.9], [0.0, 0.0, -36.0], 1.04),
    ("ds_halberd",    "Dragonstone Halberd",    "dragonstone_guardians", "dragonstone_guardians/models/halberd.json",    "back",  "body", "epic",      [0.0, 5.5, 2.9], [0.0, 0.0, -34.0], 1.08),
    ("ds_spear",      "Dragonstone Spear",      "dragonstone_guardians", "dragonstone_guardians/models/spear.json",      "back",  "body", "epic",      [0.0, 5.5, 2.8], [0.0, 0.0, -35.0], 1.08),
    ("ds_staff",      "Dragonstone Staff",      "dragonstone_guardians", "dragonstone_guardians/models/staff.json",      "back",  "body", "legendary", [0.0, 5.4, 2.9], [0.0, 0.0, -32.0], 1.06),
    ("ds_dagger",     "Dragonstone Dagger",     "dragonstone_guardians", "dragonstone_guardians/models/dagger.json",     "back",  "body", "rare",      [0.0, 5.2, 2.7], [0.0, 0.0, -40.0], 0.90),
    ("ds_shield",     "Dragonstone Shield",     "dragonstone_guardians", "dragonstone_guardians/models/shield.json",     "back",  "body", "epic",      [0.0, 5.5, 3.2], [0.0, 180.0, 0.0], 0.92),
    ("ds_bow",        "Dragonstone Bow",        "dragonstone_guardians", "dragonstone_guardians/models/bow.json",        "back",  "body", "rare",      [0.0, 5.0, 2.9], [0.0, 0.0, -35.0], 0.96),
    ("ds_axe",        "Dragonstone Axe",        "dragonstone_guardians", "dragonstone_guardians/models/axe.json",        "back",  "body", "rare",      [0.0, 5.0, 2.8], [0.0, 0.0, -36.0], 1.02),
    ("ds_chest",      "Dragonstone Relic Pack", "dragonstone_guardians", "dragonstone_guardians/models/chest.json",      "back",  "body", "epic",      [0.0, 6.2, 4.2], [0.0, 180.0, 0.0], 0.65),
    ("ds_key",        "Dragonstone Relic Key",  "dragonstone_guardians", "dragonstone_guardians/models/key.json",        "back",  "body", "rare",      [0.0, 5.0, 2.7], [0.0, 0.0, -35.0], 0.88),

    # --- GALAXY SET (12) ---
    ("gx_wings",      "Galaxy Wings",           "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/wings.json",  "wings",  "body", "mythic",    [0.0, 2.8, 3.2],  [0.0, 90.0, 0.0],  1.15),
    ("gx_helmet",     "Galaxy Helm",            "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/helmet.json", "helmet", "head", "legendary", [0.0, -4.6, 0.0], [0.0, 0.0, 0.0],   1.04),
    ("gx_quiver",     "Galaxy Quiver",          "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/quiver.json", "back",   "body", "epic",      [0.0, 5.5, 3.1],  [0.0, 180.0, -20.0], 1.05),
    ("gx_sword",      "Galaxy Sword",           "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/sword.json",  "back",   "body", "legendary", [0.0, 5.2, 2.8],  [0.0, 0.0, -40.0], 1.06),
    ("gx_hammer",     "Galaxy Hammer",          "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/hammer.json", "back",   "body", "legendary", [0.0, 5.2, 3.0],  [0.0, 0.0, -36.0], 1.04),
    ("gx_mace",       "Galaxy Mace",            "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/mace.json",   "back",   "body", "epic",      [0.0, 5.2, 2.9],  [0.0, 0.0, -36.0], 1.04),
    ("gx_sickle",     "Galaxy Sickle",          "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/sickle.json", "back",   "body", "epic",      [0.0, 5.2, 2.9],  [0.0, 0.0, -36.0], 1.04),
    ("gx_wand",       "Galaxy Wand",            "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/wand.json",   "back",   "body", "epic",      [0.0, 5.4, 2.9],  [0.0, 0.0, -32.0], 1.04),
    ("gx_claws",      "Galaxy Claws",           "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/claws.json",  "back",   "body", "rare",      [0.0, 5.4, 2.9],  [0.0, 0.0, -25.0], 0.96),
    ("gx_bow",        "Galaxy Bow",             "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/bow.json",    "back",   "body", "rare",      [0.0, 5.0, 2.9],  [0.0, 0.0, -35.0], 0.96),
    ("gx_axe",        "Galaxy Axe",             "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/axe.json",    "back",   "body", "rare",      [0.0, 5.0, 2.8],  [0.0, 0.0, -36.0], 1.02),
    ("gx_chest",      "Galaxy Relic Pack",      "galaxy_set", "GalaxyWeaponsTools/resource_pack/assets/galaxy_set/models/galaxy_set/chest.json",  "back",   "body", "epic",      [0.0, 6.2, 4.2],  [0.0, 180.0, 0.0], 0.65),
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
    pdir = PACK_SEARCH_ROOTS[pack_key]
    for p in pdir.rglob(name):
        return p
    for p in DRIVE_ROOT.rglob(name):
        return p
    return None

def copy_texture_bundle(src_png: Path, pack_key: str, copied_tex: Dict[str, str]) -> Tuple[str, bool, bool]:
    """Copy base PNG + optional .mcmeta + optional *_e.png emissive (+ its .mcmeta). Return (rel_path, has_anim, has_emissive)."""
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
        # Auto-detect vertical strip sprite sheet even if .mcmeta wasn't present
        try:
            with Image.open(src_png) as im:
                if im.width > 0 and im.height >= im.width * 2 and im.height % im.width == 0:
                    meta = {"animation": {"frametime": 2, "interpolate": True}}
                    dest.with_suffix(dest.suffix + ".mcmeta").write_text(json.dumps(meta))
                    has_anim = True
        except Exception:
            pass

    has_em = False
    stem = src_png.stem
    src_em = src_png.parent / f"{stem}_e.png"
    if src_em.is_file():
        em_name = fname[:-4] + "_e.png"
        shutil.copy2(src_em, dest_dir / em_name)
        src_em_mc = src_em.with_suffix(src_em.suffix + ".mcmeta")
        if src_em_mc.is_file():
            shutil.copy2(src_em_mc, dest_dir / (em_name + ".mcmeta"))
        has_em = True
    return rel, has_anim, has_em

def main() -> int:
    if not DRIVE_ROOT.is_dir():
        raise SystemExit(f"Drive pack not found at {DRIVE_ROOT}")
    if OUT_ROOT.exists():
        shutil.rmtree(OUT_ROOT)
    OUT_ROOT.mkdir(parents=True, exist_ok=True)

    copied_tex: Dict[str, str] = {}
    catalog_items: List[Dict[str, Any]] = []
    total_elements = 0
    total_anim_items = 0
    total_em_items = 0

    for cid, name, pack_key, model_rel, slot, attach, rarity, off, rot, scale in PACK_ITEMS:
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

        # Keep compact normalized Java model JSON
        elements = raw.get("elements", [])
        total_elements += len(elements)
        if item_anim:
            total_anim_items += 1
        if item_em:
            total_em_items += 1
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

        catalog_items.append({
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

    # Copy armor skin layer sets (Dark Wither, Cosmo Pack, Dragonstone Guardians)
    armor_sets = [
        ("dw_armor_set", "Dark Wither Armor", "darkwitherset",
         DRIVE_ROOT / "dark_wither_armor_layer_1.png",
         DRIVE_ROOT / "dark_wither_armor_layer_2.png",
         DRIVE_ROOT / "dark_wither_armor_layer_1_e.png",
         DRIVE_ROOT / "dark_wither_armor_layer_2_e.png"),
        ("cp_armor_set", "Cosmo Armor", "cosmo_pack",
         DRIVE_ROOT / "contents/cosmo_pack/resourcepack/assets/cosmo_pack/textures/armor/cosmo_pack_armor_layer_1.png",
         DRIVE_ROOT / "contents/cosmo_pack/resourcepack/assets/cosmo_pack/textures/armor/cosmo_pack_armor_layer_2.png",
         None, None),
        ("ds_armor_set", "Dragonstone Armor", "dragonstone_guardians",
         DRIVE_ROOT / "dragonstone_guardians/textures/armor/dragonstone_armor_layer_1.png",
         DRIVE_ROOT / "dragonstone_guardians/textures/armor/dragonstone_armor_layer_2.png",
         None, None),
    ]
    armor_entries = []
    for aid, aname, apack, l1, l2, l1e, l2e in armor_sets:
        ad = OUT_ROOT / "textures" / apack / "armor"
        ad.mkdir(parents=True, exist_ok=True)
        entry: Dict[str, Any] = {"id": aid, "name": aname, "pack": apack, "free": True}
        if l1 and l1.is_file():
            shutil.copy2(l1, ad / l1.name); entry["layer1"] = f"textures/{apack}/armor/{l1.name}"
        if l2 and l2.is_file():
            shutil.copy2(l2, ad / l2.name); entry["layer2"] = f"textures/{apack}/armor/{l2.name}"
        if l1e and l1e.is_file():
            shutil.copy2(l1e, ad / l1e.name); entry["layer1Emissive"] = f"textures/{apack}/armor/{l1e.name}"
        if l2e and l2e.is_file():
            shutil.copy2(l2e, ad / l2e.name); entry["layer2Emissive"] = f"textures/{apack}/armor/{l2e.name}"
        armor_entries.append(entry)

    cat_doc = {
        "schemaVersion": 1,
        "packCount": 4,
        "totalItems": len(catalog_items),
        "totalArmorSets": len(armor_entries),
        "allFree": True,
        "items": catalog_items,
        "armorSets": armor_entries,
    }
    (OUT_ROOT / "pack_catalog.json").write_text(json.dumps(cat_doc, indent=2) + "\n", encoding="utf-8")

    raw_bytes = sum(p.stat().st_size for p in OUT_ROOT.rglob("*") if p.is_file())
    file_count = sum(1 for p in OUT_ROOT.rglob("*") if p.is_file())
    print(f"Imported {len(catalog_items)} animated multi-texture pack cosmetics + {len(armor_entries)} armor layer sets")
    print(f"  Total elements: {total_elements} (avg {total_elements/len(catalog_items):.1f})")
    print(f"  Animated flipbook items: {total_anim_items}/{len(catalog_items)}")
    print(f"  Emissive (*_e.png) items: {total_em_items}/{len(catalog_items)}")
    print(f"  Unique copied texture bases: {len(copied_tex)}")
    print(f"  Total output files: {file_count}, bytes: {raw_bytes:,} B ({raw_bytes/1024/1024:.2f} MiB)")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
