# Abyss Essentials — Existing 105 Cosmetics Premium Redesign (v2.0.0)

- **Total Cosmetics:** `105` (ZERO new IDs, ZERO duplicates, `105/105` exact ID/name/category/slot/rarity match)
- **Total 3D Cubes:** `831` (v1) → **`2,103`** (v2, min `11`, max `40`, avg **`20.0`**)
- **Geometry Upgraded:** **`105 / 105`** (every single cosmetic gained sculpted 3D geometry; all 12 wing clasps anchored to static `root` bone)
- **Textures Upgraded:** **`105 / 105`** (`128×128` RGBA atlases with per-cosmetic engraved diamond motifs, caustic jewel glints & UV sub-crop diversity)
- **Free & Sync Compatible:** `allFree: true`, `priceCoins: 0`, Bedrock `.geo.json 1.12.0`, `.animation.json 1.8.0`, multiplayer sync schema preserved
- **Honest Verification Scope:** Headless Linux VM — before/after previews were software-rendered from the actual `.geo.json` cubes + PNG textures via `scripts/render_cosmetics_preview.py`. External desktop AI/mesh tools (Blender GUI, Meshy AI, Tripo AI, Blockbench GUI) and live GPU Minecraft 1.21.4 rendering were not available/executed in this environment.

## Complete 105-Cosmetic Before / After Inventory

| # | ID | Name | Category | v1 Cubes | v2 Cubes | Delta | Bones | Texture Bytes |
| ---: | --- | --- | --- | ---: | ---: | ---: | ---: | ---: |
| 1 | `hat_abyss_cap` | Abyss Cap | `hats_headwear` | 7 | **20** | +13 | 1 | 25,431 |
| 2 | `hat_propeller` | Propeller Hat | `hats_headwear` | 8 | **22** | +14 | 2 | 27,144 |
| 3 | `hat_royal_crown` | Royal Crown | `hats_headwear` | 11 | **30** | +19 | 1 | 28,637 |
| 4 | `hat_grand_crown` | Grand Monarch | `hats_headwear` | 12 | **30** | +18 | 1 | 29,838 |
| 5 | `hat_plant_sprout` | Leafy Sprout | `hats_headwear` | 7 | **15** | +8 | 1 | 26,044 |
| 6 | `hat_frog_hood` | Frog Hood | `hats_headwear` | 10 | **23** | +13 | 1 | 25,319 |
| 7 | `hat_wizard` | Starlight Hat | `hats_headwear` | 7 | **18** | +11 | 1 | 25,969 |
| 8 | `hat_top_hat` | Gentleman Top Hat | `hats_headwear` | 5 | **13** | +8 | 1 | 22,336 |
| 9 | `hat_pirate_tricorn` | Corsair Tricorn | `hats_headwear` | 7 | **17** | +10 | 1 | 21,846 |
| 10 | `hat_painter_beret` | Atelier Beret | `hats_headwear` | 6 | **13** | +7 | 1 | 23,882 |
| 11 | `hat_mushroom_cap` | Toadstool Cap | `hats_headwear` | 8 | **18** | +10 | 1 | 22,821 |
| 12 | `hat_knit_beanie` | Alpine Beanie | `hats_headwear` | 5 | **19** | +14 | 1 | 26,041 |
| 13 | `hat_explorer_pith` | Safari Pith Helm | `hats_headwear` | 6 | **17** | +11 | 1 | 26,234 |
| 14 | `hat_straw_sunhat` | Harvest Sunhat | `hats_headwear` | 6 | **14** | +8 | 1 | 24,206 |
| 15 | `hat_festive_cone` | Aurora Party Cone | `hats_headwear` | 7 | **17** | +10 | 1 | 28,498 |
| 16 | `wings_celestial` | Celestial Wings | `wings` | 14 | **32** | +18 | 3 | 27,659 |
| 17 | `wings_cyber` | Cyber Jet Wings | `wings` | 12 | **30** | +18 | 3 | 27,081 |
| 18 | `wings_dragon` | Shadow Dragon | `wings` | 14 | **34** | +20 | 3 | 23,576 |
| 19 | `wings_fairy` | Crystal Fairy | `wings` | 10 | **28** | +18 | 3 | 26,092 |
| 20 | `wings_phoenix_plume` | Phoenix Plumes | `wings` | 14 | **30** | +16 | 3 | 29,414 |
| 21 | `wings_crystal_seraph` | Prism Seraph | `wings` | 12 | **28** | +16 | 3 | 26,278 |
| 22 | `wings_steampunk_brass` | Clockwork Brass | `wings` | 14 | **40** | +26 | 3 | 28,799 |
| 23 | `wings_void_moth` | Astral Moth | `wings` | 12 | **30** | +18 | 3 | 23,565 |
| 24 | `wings_ice_glass` | Glacier Shards | `wings` | 10 | **28** | +18 | 3 | 23,779 |
| 25 | `wings_mech_blade` | Valkyrie Blades | `wings` | 12 | **26** | +14 | 3 | 28,059 |
| 26 | `wings_sakura_petal` | Sakura Blossom | `wings` | 10 | **26** | +16 | 3 | 26,860 |
| 27 | `wings_shadow_bat` | Nightwing Bat | `wings` | 12 | **30** | +18 | 3 | 17,989 |
| 28 | `back_backpack` | Explorer Pack | `back_accessories` | 9 | **32** | +23 | 1 | 24,646 |
| 29 | `back_katana` | Twin Katanas | `back_accessories` | 9 | **33** | +24 | 1 | 23,976 |
| 30 | `back_jetpack` | Void Jetpack | `back_accessories` | 9 | **32** | +23 | 1 | 26,741 |
| 31 | `back_kite_shield` | Aegis Kite Shield | `back_accessories` | 7 | **27** | +20 | 1 | 29,597 |
| 32 | `back_warhammer` | Titan Maul | `back_accessories` | 5 | **16** | +11 | 1 | 28,011 |
| 33 | `back_arcane_staff` | Astral Grimoire Staff | `back_accessories` | 5 | **14** | +9 | 1 | 24,230 |
| 34 | `back_quiver_bow` | Ranger Quiver & Bow | `back_accessories` | 6 | **26** | +20 | 1 | 23,776 |
| 35 | `back_clockwork_pack` | Chrono Gearpack | `back_accessories` | 7 | **40** | +33 | 1 | 28,247 |
| 36 | `back_lantern_rack` | Wayfarer Lantern | `back_accessories` | 8 | **27** | +19 | 1 | 27,666 |
| 37 | `back_frost_greatsword` | Glacier Claymore | `back_accessories` | 5 | **15** | +10 | 1 | 23,947 |
| 38 | `back_turtle_shell` | Bastion Shell | `back_accessories` | 6 | **24** | +18 | 1 | 28,375 |
| 39 | `back_crystal_reactor` | Aether Core Pack | `back_accessories` | 7 | **27** | +20 | 1 | 26,365 |
| 40 | `pet_star_drone` | Star Drone | `shoulder_pets` | 12 | **21** | +9 | 4 | 26,576 |
| 41 | `pet_mini_chick` | Mini Chick | `shoulder_pets` | 14 | **22** | +8 | 6 | 25,073 |
| 42 | `pet_void_slime` | Void Slime | `shoulder_pets` | 9 | **13** | +4 | 1 | 27,760 |
| 43 | `pet_fox_kit` | Autumn Fox Kit | `shoulder_pets` | 17 | **30** | +13 | 6 | 20,726 |
| 44 | `pet_baby_dragon` | Ember Wyrmling | `shoulder_pets` | 22 | **30** | +8 | 8 | 25,916 |
| 45 | `pet_snowy_owl` | Frost Owl | `shoulder_pets` | 13 | **20** | +7 | 6 | 25,278 |
| 46 | `pet_mini_axolotl` | Coral Axolotl | `shoulder_pets` | 15 | **22** | +7 | 6 | 25,835 |
| 47 | `pet_red_panda` | Bamboo Panda | `shoulder_pets` | 15 | **22** | +7 | 6 | 22,831 |
| 48 | `pet_robo_crab` | Mecha Crab | `shoulder_pets` | 10 | **20** | +10 | 5 | 28,260 |
| 49 | `pet_ember_gecko` | Cinder Gecko | `shoulder_pets` | 11 | **22** | +11 | 6 | 28,169 |
| 50 | `face_visor` | Neo Visor | `masks_face` | 6 | **13** | +7 | 1 | 25,621 |
| 51 | `face_shades` | Pixel Shades | `masks_face` | 7 | **12** | +5 | 1 | 12,542 |
| 52 | `face_kitsune_mask` | Kitsune Mask | `masks_face` | 7 | **17** | +10 | 1 | 23,499 |
| 53 | `face_plague_beak` | Alchemist Beak | `masks_face` | 6 | **14** | +8 | 1 | 22,743 |
| 54 | `face_oni_half_mask` | Crimson Oni | `masks_face` | 6 | **13** | +7 | 1 | 26,995 |
| 55 | `face_cyber_respirator` | Apex Respirator | `masks_face` | 6 | **12** | +6 | 1 | 26,447 |
| 56 | `face_brass_goggles` | Aviator Goggles | `masks_face` | 6 | **13** | +7 | 1 | 28,414 |
| 57 | `face_monocle_chain` | Grand Monocle | `masks_face` | 5 | **17** | +12 | 1 | 29,078 |
| 58 | `face_masquerade_domino` | Velvet Domino | `masks_face` | 6 | **13** | +7 | 1 | 26,135 |
| 59 | `face_crystal_visor` | Prism Blindfold | `masks_face` | 6 | **12** | +6 | 1 | 26,801 |
| 60 | `face_phantom_scarf` | Shadow Scarf | `masks_face` | 5 | **11** | +6 | 1 | 23,224 |
| 61 | `face_owl_masquerade` | Nocturne Owl Mask | `masks_face` | 6 | **13** | +7 | 1 | 27,610 |
| 62 | `cape_abyss_wave` | Abyss Wave Cape | `capes` | 6 | **21** | +15 | 2 | 23,145 |
| 63 | `cape_magma` | Magma Core Cape | `capes` | 7 | **22** | +15 | 2 | 21,800 |
| 64 | `cape_sakura` | Sakura Dusk | `capes` | 6 | **20** | +14 | 2 | 24,721 |
| 65 | `cape_royal_ermine` | Sovereign Mantle | `capes` | 6 | **19** | +13 | 2 | 17,116 |
| 66 | `cape_starlight_cloak` | Starlight Cloak | `capes` | 7 | **20** | +13 | 2 | 23,199 |
| 67 | `cape_ranger_cloak` | Sylvan Cloak | `capes` | 6 | **16** | +10 | 2 | 24,863 |
| 68 | `cape_phantom_tattered` | Wraith Shroud | `capes` | 6 | **19** | +13 | 2 | 20,401 |
| 69 | `cape_gilded_banner` | Heraldic Banner | `capes` | 8 | **16** | +8 | 2 | 25,952 |
| 70 | `fx_frost_orbit` | Frost Sparkles | `auras_effects` | 6 | **20** | +14 | 1 | 20,480 |
| 71 | `fx_sakura_drift` | Sakura Drift | `auras_effects` | 5 | **14** | +9 | 1 | 23,909 |
| 72 | `fx_ember_ring` | Ember Sparks | `auras_effects` | 6 | **30** | +24 | 1 | 27,242 |
| 73 | `fx_arcane_sigil` | Arcane Sigil | `auras_effects` | 6 | **28** | +22 | 1 | 28,211 |
| 74 | `fx_aurora_ribbon` | Aurora Ribbon | `auras_effects` | 7 | **14** | +7 | 1 | 28,252 |
| 75 | `fx_thunder_orbit` | Storm Bolts | `auras_effects` | 5 | **16** | +11 | 1 | 26,946 |
| 76 | `fx_void_rift_shards` | Void Rift Shards | `auras_effects` | 5 | **18** | +13 | 1 | 23,668 |
| 77 | `fx_solar_corona` | Solar Corona | `auras_effects` | 8 | **24** | +16 | 1 | 26,357 |
| 78 | `fx_toxic_swirl` | Alchemical Spores | `auras_effects` | 6 | **18** | +12 | 1 | 28,505 |
| 79 | `fx_crystal_prism` | Prism Pillars | `auras_effects` | 5 | **20** | +15 | 1 | 27,367 |
| 80 | `helm_paladin` | Paladin Greathelm | `fantasy_helmets` | 7 | **15** | +8 | 1 | 29,398 |
| 81 | `helm_valkyrie` | Valkyrie Winghelm | `fantasy_helmets` | 7 | **15** | +8 | 1 | 28,492 |
| 82 | `helm_dragonbone` | Dragonbone Helm | `fantasy_helmets` | 7 | **15** | +8 | 1 | 25,177 |
| 83 | `helm_lich_diadem` | Lich Spired Crown | `fantasy_helmets` | 7 | **14** | +7 | 1 | 25,623 |
| 84 | `helm_astral_astrolabe` | Astrolabe Helm | `fantasy_helmets` | 7 | **28** | +21 | 2 | 27,560 |
| 85 | `helm_samurai_kabuto` | Shogun Kabuto | `fantasy_helmets` | 6 | **15** | +9 | 1 | 26,788 |
| 86 | `helm_runic_iron` | Runic Iron Helm | `fantasy_helmets` | 7 | **15** | +8 | 1 | 28,240 |
| 87 | `helm_solar_sentinel` | Solar Sentinel | `fantasy_helmets` | 7 | **14** | +7 | 1 | 29,149 |
| 88 | `comp_paper_lantern` | Spirit Lantern | `companions` | 6 | **13** | +7 | 1 | 24,162 |
| 89 | `comp_arcane_grimoire` | Floating Grimoire | `companions` | 5 | **11** | +6 | 1 | 25,131 |
| 90 | `comp_crystal_wisp` | Aether Wisp | `companions` | 8 | **17** | +9 | 3 | 25,400 |
| 91 | `comp_mini_golem` | Pocket Golem | `companions` | 7 | **13** | +6 | 1 | 27,376 |
| 92 | `comp_astral_compass` | Astral Compass | `companions` | 5 | **23** | +18 | 1 | 29,190 |
| 93 | `comp_spirit_jelly` | Moon Jelly | `companions` | 6 | **11** | +5 | 1 | 25,506 |
| 94 | `comp_clockwork_owlbot` | Clockwork Owlbot | `companions` | 10 | **16** | +6 | 3 | 29,018 |
| 95 | `comp_lotus_drone` | Lotus Bloom | `companions` | 6 | **11** | +5 | 1 | 25,837 |
| 96 | `head_angel_halo` | Angel Halo | `special_accessories` | 6 | **29** | +23 | 1 | 20,151 |
| 97 | `head_void_halo` | Void Ring | `special_accessories` | 5 | **16** | +11 | 1 | 27,222 |
| 98 | `head_cat_ears` | Cyber Cat Ears | `special_accessories` | 6 | **11** | +5 | 1 | 19,503 |
| 99 | `head_demon_horns` | Ember Horns | `special_accessories` | 6 | **11** | +5 | 1 | 25,683 |
| 100 | `spec_celestial_laurel` | Celestial Laurel | `special_accessories` | 7 | **16** | +9 | 1 | 30,123 |
| 101 | `spec_rune_crown` | Runestone Halo | `special_accessories` | 6 | **24** | +18 | 1 | 26,138 |
| 102 | `spec_hachimaki` | Ronin Hachimaki | `special_accessories` | 5 | **11** | +6 | 1 | 20,067 |
| 103 | `spec_crystal_antlers` | Frost Antlers | `special_accessories` | 8 | **17** | +9 | 1 | 24,646 |
| 104 | `spec_phoenix_crest` | Phoenix Crest | `special_accessories` | 5 | **11** | +6 | 1 | 29,377 |
| 105 | `spec_cyber_antenna` | Signal Antennae | `special_accessories` | 7 | **13** | +6 | 1 | 27,060 |
