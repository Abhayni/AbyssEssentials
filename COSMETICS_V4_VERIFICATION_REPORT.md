# Abyss Essentials — v4.0.0 True 3D Cosmetics Verification Report

- **Catalog Version:** `4.0.0`
- **Total Cosmetics:** **105** (100% existing IDs preserved — **0** new IDs, **0** duplicates, **100%** free/`priceCoins: 0`)
- **Total Volumetric 3D Cubes:** **2093** (avg **19.9** cubes/model)
- **Minimum Cube Thickness Across All 105 Models:** **`0.30`** units (strict validator threshold: `>= 0.25`; **0 flat 2D sprite planes / billboards**)
- **Texture Format:** Native `128x128` RGBA smooth noise-free Minecraft pixel-art atlases (**273.4 KiB** total, lossless PNG)
- **Android Quality Policy:** `LOW_DETAIL_MODE = false` by default — full geometry, full `128x128` textures, full animations, and full emissive glow enabled on PC & Android
- **Renderer Upgrades:**
  - Precomputed immutable `GeometryDef.boneIndex` map (zero per-frame `HashMap` allocations)
  - Fixed `shoulder_right` / `shoulder_left` attachment to inherit `playerModel.body.rotate(ms)` (accurate sneaking/turning/jumping)
  - Added `64`-block remote-player distance culling (`MAX_REMOTE_RENDER_DIST_SQ`)
  - Explicit GPU texture disposal in `AbyssCosmeticsFeatureRenderer.releaseCaches()`
  - Fixed `back_frost_greatsword` detached pommel pivot defect caught during visual review
  - VFX engine remains completely removed (`0` VFX classes/refs)

> [!NOTE]
> Software-rendered visual previews were generated directly from the real `.geo.json` meshes and `128x128` PNG textures (headless Linux VM has no GPU Minecraft window). Live in-game Minecraft 1.21.4 GPU screenshots should be verified by the owner on PC / Android launchers.

## Individual Verification Matrix (All 105 Cosmetics)

| # | ID | Name | Category | Slot | Attachment | Bones | 3D Cubes | Min Thick | Anim | Model SHA | Tex SHA | Result |
| ---: | --- | --- | --- | --- | --- | ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | `hat_abyss_cap` | Abyss Cap | `hats_headwear` | `hat` | `head` | 1 | 10 | `0.36` | `static` | `097d988612` | `3bb7a67e2d` | PASS (True 3D) |
| 2 | `hat_propeller` | Propeller Hat | `hats_headwear` | `hat` | `head` | 2 | 22 | `0.30` | `spin_top` | `3cf97e6799` | `3ddd8d59d1` | PASS (True 3D) |
| 3 | `hat_royal_crown` | Royal Crown | `hats_headwear` | `hat` | `head` | 1 | 32 | `0.45` | `static` | `165ef0e906` | `c37e723ed1` | PASS (True 3D) |
| 4 | `hat_grand_crown` | Grand Monarch | `hats_headwear` | `hat` | `head` | 1 | 27 | `0.55` | `static` | `f744b3d628` | `761e50ce5c` | PASS (True 3D) |
| 5 | `hat_plant_sprout` | Leafy Sprout | `hats_headwear` | `hat` | `head` | 1 | 9 | `0.42` | `sway` | `24f8f9ab84` | `7ade110af6` | PASS (True 3D) |
| 6 | `hat_frog_hood` | Frog Hood | `hats_headwear` | `hat` | `head` | 1 | 13 | `0.36` | `static` | `3339d2d27c` | `defd61ead8` | PASS (True 3D) |
| 7 | `hat_wizard` | Starlight Hat | `hats_headwear` | `hat` | `head` | 1 | 18 | `0.36` | `static` | `b428224449` | `fcd7d468de` | PASS (True 3D) |
| 8 | `hat_top_hat` | Gentleman Top Hat | `hats_headwear` | `hat` | `head` | 1 | 13 | `0.35` | `static` | `dfc53b151b` | `9981b0be47` | PASS (True 3D) |
| 9 | `hat_pirate_tricorn` | Corsair Tricorn | `hats_headwear` | `hat` | `head` | 1 | 17 | `0.42` | `static` | `2b3dee722b` | `9cea196c57` | PASS (True 3D) |
| 10 | `hat_painter_beret` | Atelier Beret | `hats_headwear` | `hat` | `head` | 1 | 13 | `0.35` | `static` | `de85f21822` | `e5e0fdd6b8` | PASS (True 3D) |
| 11 | `hat_mushroom_cap` | Toadstool Cap | `hats_headwear` | `hat` | `head` | 1 | 11 | `0.55` | `static` | `8f45d65698` | `a05fc6d5e0` | PASS (True 3D) |
| 12 | `hat_knit_beanie` | Alpine Beanie | `hats_headwear` | `hat` | `head` | 1 | 19 | `0.30` | `static` | `695d18ce16` | `e6428e8f7d` | PASS (True 3D) |
| 13 | `hat_explorer_pith` | Safari Pith Helm | `hats_headwear` | `hat` | `head` | 1 | 17 | `0.32` | `static` | `7265f576c1` | `7360602b80` | PASS (True 3D) |
| 14 | `hat_straw_sunhat` | Harvest Sunhat | `hats_headwear` | `hat` | `head` | 1 | 14 | `0.30` | `static` | `7935b35a3c` | `7889ef7dd7` | PASS (True 3D) |
| 15 | `hat_festive_cone` | Aurora Party Cone | `hats_headwear` | `hat` | `head` | 1 | 17 | `0.38` | `static` | `1bb395943b` | `16b4f3f5b6` | PASS (True 3D) |
| 16 | `wings_celestial` | Celestial Wings | `wings` | `wings` | `body` | 3 | 42 | `0.42` | `wings_flap` | `bca0a4c807` | `14582c6859` | PASS (True 3D) |
| 17 | `wings_cyber` | Cyber Jet Wings | `wings` | `wings` | `body` | 3 | 24 | `0.42` | `wings_flap` | `b0dfa58e94` | `bbebf2be34` | PASS (True 3D) |
| 18 | `wings_dragon` | Shadow Dragon | `wings` | `wings` | `body` | 3 | 42 | `0.42` | `wings_flap` | `9fd75bb4b3` | `ba0683e4dd` | PASS (True 3D) |
| 19 | `wings_fairy` | Crystal Fairy | `wings` | `wings` | `body` | 3 | 24 | `0.42` | `wings_flap` | `c46d7971aa` | `e09253cd1b` | PASS (True 3D) |
| 20 | `wings_phoenix_plume` | Phoenix Plumes | `wings` | `wings` | `body` | 3 | 42 | `0.42` | `wings_flap` | `4d20e1a06f` | `b4dcccb9f0` | PASS (True 3D) |
| 21 | `wings_crystal_seraph` | Prism Seraph | `wings` | `wings` | `body` | 3 | 30 | `0.42` | `wings_flap` | `855d3d11cc` | `8515d3f1f0` | PASS (True 3D) |
| 22 | `wings_steampunk_brass` | Clockwork Brass | `wings` | `wings` | `body` | 3 | 30 | `0.42` | `wings_flap` | `f19234324f` | `f6691b9cf0` | PASS (True 3D) |
| 23 | `wings_void_moth` | Astral Moth | `wings` | `wings` | `body` | 3 | 24 | `0.42` | `wings_flap` | `c26e0f7df3` | `fd5581f564` | PASS (True 3D) |
| 24 | `wings_ice_glass` | Glacier Shards | `wings` | `wings` | `body` | 3 | 34 | `0.42` | `wings_flap` | `d6d569d83b` | `2257f5782c` | PASS (True 3D) |
| 25 | `wings_mech_blade` | Valkyrie Blades | `wings` | `wings` | `body` | 3 | 20 | `0.42` | `wings_flap` | `1142dc0d0d` | `5f08fd2a9f` | PASS (True 3D) |
| 26 | `wings_sakura_petal` | Sakura Blossom | `wings` | `wings` | `body` | 3 | 32 | `0.42` | `wings_flap` | `70038fac4e` | `8211ee8e06` | PASS (True 3D) |
| 27 | `wings_shadow_bat` | Nightwing Bat | `wings` | `wings` | `body` | 3 | 36 | `0.42` | `wings_flap` | `4716c38dc8` | `884f49848a` | PASS (True 3D) |
| 28 | `back_backpack` | Explorer Pack | `back_accessories` | `back` | `body` | 1 | 32 | `0.32` | `static` | `902a948958` | `fbac60782b` | PASS (True 3D) |
| 29 | `back_katana` | Twin Katanas | `back_accessories` | `back` | `body` | 1 | 33 | `0.35` | `static` | `07610d20a5` | `dc85539f08` | PASS (True 3D) |
| 30 | `back_jetpack` | Void Jetpack | `back_accessories` | `back` | `body` | 1 | 32 | `0.35` | `float_bob` | `795f6902e5` | `1f028b6342` | PASS (True 3D) |
| 31 | `back_kite_shield` | Aegis Kite Shield | `back_accessories` | `back` | `body` | 1 | 27 | `0.35` | `static` | `3be216c11c` | `815fdefb4d` | PASS (True 3D) |
| 32 | `back_warhammer` | Titan Maul | `back_accessories` | `back` | `body` | 1 | 16 | `0.42` | `static` | `1038a45ed1` | `db7ef0021c` | PASS (True 3D) |
| 33 | `back_arcane_staff` | Astral Grimoire Staff | `back_accessories` | `back` | `body` | 1 | 14 | `0.42` | `static` | `726823d5f5` | `9749b7b5b0` | PASS (True 3D) |
| 34 | `back_quiver_bow` | Ranger Quiver & Bow | `back_accessories` | `back` | `body` | 1 | 26 | `0.30` | `static` | `a838c3c917` | `043208d321` | PASS (True 3D) |
| 35 | `back_clockwork_pack` | Chrono Gearpack | `back_accessories` | `back` | `body` | 1 | 40 | `0.30` | `static` | `9c40cfaac0` | `f82658c8b6` | PASS (True 3D) |
| 36 | `back_lantern_rack` | Wayfarer Lantern | `back_accessories` | `back` | `body` | 1 | 27 | `0.35` | `sway` | `2781d5d3f0` | `2854b771f0` | PASS (True 3D) |
| 37 | `back_frost_greatsword` | Glacier Claymore | `back_accessories` | `back` | `body` | 1 | 15 | `0.42` | `static` | `7a24507d4e` | `a52a590559` | PASS (True 3D) |
| 38 | `back_turtle_shell` | Bastion Shell | `back_accessories` | `back` | `body` | 1 | 24 | `0.35` | `static` | `609e34bbd1` | `d9a8fd62bf` | PASS (True 3D) |
| 39 | `back_crystal_reactor` | Aether Core Pack | `back_accessories` | `back` | `body` | 1 | 27 | `0.35` | `float_bob` | `2fa12eaa48` | `35a362a074` | PASS (True 3D) |
| 40 | `pet_star_drone` | Star Drone | `shoulder_pets` | `pets` | `shoulder_right` | 4 | 21 | `0.30` | `pet_idle` | `763fc7afdc` | `cb141d9710` | PASS (True 3D) |
| 41 | `pet_mini_chick` | Mini Chick | `shoulder_pets` | `pets` | `shoulder_right` | 6 | 22 | `0.30` | `pet_idle` | `3eee43232e` | `df4bd2c5e9` | PASS (True 3D) |
| 42 | `pet_void_slime` | Void Slime | `shoulder_pets` | `pets` | `shoulder_right` | 1 | 13 | `0.30` | `pet_idle` | `e9784dd997` | `493cb95918` | PASS (True 3D) |
| 43 | `pet_fox_kit` | Autumn Fox Kit | `shoulder_pets` | `pets` | `shoulder_right` | 6 | 30 | `0.30` | `pet_idle` | `79cb653233` | `7df3cffa8a` | PASS (True 3D) |
| 44 | `pet_baby_dragon` | Ember Wyrmling | `shoulder_pets` | `pets` | `shoulder_right` | 8 | 30 | `0.35` | `pet_idle` | `ec8feb3cfc` | `ab550774ca` | PASS (True 3D) |
| 45 | `pet_snowy_owl` | Frost Owl | `shoulder_pets` | `pets` | `shoulder_right` | 6 | 20 | `0.30` | `pet_idle` | `4a22ac8dbc` | `ce2ecbc456` | PASS (True 3D) |
| 46 | `pet_mini_axolotl` | Coral Axolotl | `shoulder_pets` | `pets` | `shoulder_right` | 6 | 22 | `0.30` | `pet_idle` | `49be6037db` | `12f7c7aaac` | PASS (True 3D) |
| 47 | `pet_red_panda` | Bamboo Panda | `shoulder_pets` | `pets` | `shoulder_right` | 6 | 22 | `0.30` | `pet_idle` | `0c692edb85` | `4779b1c343` | PASS (True 3D) |
| 48 | `pet_robo_crab` | Mecha Crab | `shoulder_pets` | `pets` | `shoulder_right` | 5 | 20 | `0.52` | `pet_idle` | `0fad47c56b` | `54c421b99f` | PASS (True 3D) |
| 49 | `pet_ember_gecko` | Cinder Gecko | `shoulder_pets` | `pets` | `shoulder_right` | 6 | 22 | `0.30` | `pet_idle` | `d564ccadd7` | `ee7f04edae` | PASS (True 3D) |
| 50 | `face_visor` | Neo Visor | `masks_face` | `face` | `head` | 1 | 13 | `0.30` | `static` | `0a5ec2eab5` | `3a269c0224` | PASS (True 3D) |
| 51 | `face_shades` | Pixel Shades | `masks_face` | `face` | `head` | 1 | 12 | `0.30` | `static` | `583f9a36e6` | `9fc9368b3a` | PASS (True 3D) |
| 52 | `face_kitsune_mask` | Kitsune Mask | `masks_face` | `face` | `head` | 1 | 17 | `0.30` | `static` | `ca45574ab3` | `cda15efd65` | PASS (True 3D) |
| 53 | `face_plague_beak` | Alchemist Beak | `masks_face` | `face` | `head` | 1 | 14 | `0.38` | `static` | `63815fd592` | `ba8dd72463` | PASS (True 3D) |
| 54 | `face_oni_half_mask` | Crimson Oni | `masks_face` | `face` | `head` | 1 | 13 | `0.35` | `static` | `e148b97286` | `97d3493140` | PASS (True 3D) |
| 55 | `face_cyber_respirator` | Apex Respirator | `masks_face` | `face` | `head` | 1 | 12 | `0.30` | `static` | `40b016d59a` | `ff78f43ae5` | PASS (True 3D) |
| 56 | `face_brass_goggles` | Aviator Goggles | `masks_face` | `face` | `head` | 1 | 13 | `0.40` | `static` | `e3dc6b4f46` | `a60132bda8` | PASS (True 3D) |
| 57 | `face_monocle_chain` | Grand Monocle | `masks_face` | `face` | `head` | 1 | 17 | `0.32` | `static` | `0e5729c623` | `615bfac173` | PASS (True 3D) |
| 58 | `face_masquerade_domino` | Velvet Domino | `masks_face` | `face` | `head` | 1 | 13 | `0.32` | `static` | `86c54140a3` | `b679304e37` | PASS (True 3D) |
| 59 | `face_crystal_visor` | Prism Blindfold | `masks_face` | `face` | `head` | 1 | 12 | `0.52` | `static` | `43deecd5b5` | `8b86d524db` | PASS (True 3D) |
| 60 | `face_phantom_scarf` | Shadow Scarf | `masks_face` | `face` | `head` | 1 | 11 | `0.42` | `sway` | `afc012641f` | `3737e453f9` | PASS (True 3D) |
| 61 | `face_owl_masquerade` | Nocturne Owl Mask | `masks_face` | `face` | `head` | 1 | 13 | `0.35` | `static` | `fc146a3617` | `3522ec5a80` | PASS (True 3D) |
| 62 | `cape_abyss_wave` | Abyss Wave Cape | `capes` | `cape` | `body` | 2 | 21 | `0.35` | `cape_billow` | `8549e2ed37` | `0943656c5e` | PASS (True 3D) |
| 63 | `cape_magma` | Magma Core Cape | `capes` | `cape` | `body` | 2 | 22 | `0.35` | `cape_billow` | `95ce54a7a8` | `ffb8ff4069` | PASS (True 3D) |
| 64 | `cape_sakura` | Sakura Dusk | `capes` | `cape` | `body` | 2 | 20 | `0.32` | `cape_billow` | `9f9dc80b4c` | `fcf2082f50` | PASS (True 3D) |
| 65 | `cape_royal_ermine` | Sovereign Mantle | `capes` | `cape` | `body` | 2 | 19 | `0.32` | `cape_billow` | `7ad7ac62da` | `5821dcabff` | PASS (True 3D) |
| 66 | `cape_starlight_cloak` | Starlight Cloak | `capes` | `cape` | `body` | 2 | 20 | `0.30` | `cape_billow` | `b17a271870` | `ebb5d7b358` | PASS (True 3D) |
| 67 | `cape_ranger_cloak` | Sylvan Cloak | `capes` | `cape` | `body` | 2 | 16 | `0.36` | `cape_billow` | `ac7d84e5ab` | `1ecf848b26` | PASS (True 3D) |
| 68 | `cape_phantom_tattered` | Wraith Shroud | `capes` | `cape` | `body` | 2 | 19 | `0.35` | `cape_billow` | `7cbe30bcb0` | `a08e8fc381` | PASS (True 3D) |
| 69 | `cape_gilded_banner` | Heraldic Banner | `capes` | `cape` | `body` | 2 | 16 | `0.35` | `cape_billow` | `dd19fa9a8d` | `5eec7b990f` | PASS (True 3D) |
| 70 | `fx_frost_orbit` | Frost Sparkles | `auras_effects` | `particles` | `body_orbit` | 1 | 24 | `0.70` | `orbit_spin` | `ef4d16a165` | `f85033dcc3` | PASS (True 3D) |
| 71 | `fx_sakura_drift` | Sakura Drift | `auras_effects` | `particles` | `body_orbit` | 1 | 18 | `0.70` | `orbit_spin` | `9cb6e5bfe5` | `2e9a575d49` | PASS (True 3D) |
| 72 | `fx_ember_ring` | Ember Sparks | `auras_effects` | `particles` | `body_orbit` | 1 | 30 | `0.50` | `orbit_spin` | `193a1534ea` | `746c180a1c` | PASS (True 3D) |
| 73 | `fx_arcane_sigil` | Arcane Sigil | `auras_effects` | `particles` | `body_orbit` | 1 | 24 | `0.76` | `orbit_spin` | `6b06b05e22` | `0545061ca1` | PASS (True 3D) |
| 74 | `fx_aurora_ribbon` | Aurora Ribbon | `auras_effects` | `particles` | `body_orbit` | 1 | 33 | `0.76` | `orbit_spin` | `88395dc5f3` | `c9845610ed` | PASS (True 3D) |
| 75 | `fx_thunder_orbit` | Storm Bolts | `auras_effects` | `particles` | `body_orbit` | 1 | 18 | `0.80` | `orbit_spin` | `b3a372eb6b` | `abb5381cbd` | PASS (True 3D) |
| 76 | `fx_void_rift_shards` | Void Rift Shards | `auras_effects` | `particles` | `body_orbit` | 1 | 14 | `1.00` | `orbit_spin` | `04668aa934` | `e468e7e635` | PASS (True 3D) |
| 77 | `fx_solar_corona` | Solar Corona | `auras_effects` | `particles` | `body_orbit` | 1 | 36 | `0.76` | `orbit_spin` | `b3dd0c87eb` | `529bb93a1d` | PASS (True 3D) |
| 78 | `fx_toxic_swirl` | Alchemical Spores | `auras_effects` | `particles` | `body_orbit` | 1 | 18 | `0.50` | `orbit_spin` | `85dc57f084` | `66dac2c561` | PASS (True 3D) |
| 79 | `fx_crystal_prism` | Prism Pillars | `auras_effects` | `particles` | `body_orbit` | 1 | 16 | `1.00` | `orbit_spin` | `3d37ed142b` | `2e45b227db` | PASS (True 3D) |
| 80 | `helm_paladin` | Paladin Greathelm | `fantasy_helmets` | `helmet` | `head` | 1 | 15 | `0.35` | `static` | `923dcdc5d4` | `7e4b5b7f5c` | PASS (True 3D) |
| 81 | `helm_valkyrie` | Valkyrie Winghelm | `fantasy_helmets` | `helmet` | `head` | 1 | 15 | `0.45` | `static` | `6e344a2bd2` | `414eb221de` | PASS (True 3D) |
| 82 | `helm_dragonbone` | Dragonbone Helm | `fantasy_helmets` | `helmet` | `head` | 1 | 15 | `0.42` | `static` | `b0171a95d2` | `26af8c3078` | PASS (True 3D) |
| 83 | `helm_lich_diadem` | Lich Spired Crown | `fantasy_helmets` | `helmet` | `head` | 1 | 14 | `0.52` | `static` | `323685a433` | `ad2ee67245` | PASS (True 3D) |
| 84 | `helm_astral_astrolabe` | Astrolabe Helm | `fantasy_helmets` | `helmet` | `head` | 2 | 28 | `0.48` | `orbit_spin` | `f9cd4bb149` | `e78f3fde68` | PASS (True 3D) |
| 85 | `helm_samurai_kabuto` | Shogun Kabuto | `fantasy_helmets` | `helmet` | `head` | 1 | 15 | `0.48` | `static` | `a14472f295` | `49fc542ec2` | PASS (True 3D) |
| 86 | `helm_runic_iron` | Runic Iron Helm | `fantasy_helmets` | `helmet` | `head` | 1 | 15 | `0.36` | `static` | `dc2ac96960` | `6e49b37897` | PASS (True 3D) |
| 87 | `helm_solar_sentinel` | Solar Sentinel | `fantasy_helmets` | `helmet` | `head` | 1 | 14 | `0.42` | `static` | `53c5a6f195` | `ff04962959` | PASS (True 3D) |
| 88 | `comp_paper_lantern` | Spirit Lantern | `companions` | `companion` | `shoulder_left` | 1 | 13 | `0.50` | `float_bob` | `149965e149` | `ad97b0bc2a` | PASS (True 3D) |
| 89 | `comp_arcane_grimoire` | Floating Grimoire | `companions` | `companion` | `shoulder_left` | 1 | 11 | `0.40` | `float_bob` | `d2b193c8c6` | `cb8547e5a2` | PASS (True 3D) |
| 90 | `comp_crystal_wisp` | Aether Wisp | `companions` | `companion` | `shoulder_left` | 3 | 17 | `0.55` | `float_bob` | `23e55d290b` | `d926de0402` | PASS (True 3D) |
| 91 | `comp_mini_golem` | Pocket Golem | `companions` | `companion` | `shoulder_left` | 1 | 13 | `0.40` | `float_bob` | `ac45c1ec95` | `a867c5b5ad` | PASS (True 3D) |
| 92 | `comp_astral_compass` | Astral Compass | `companions` | `companion` | `shoulder_left` | 1 | 23 | `0.42` | `orbit_spin` | `26bf43aa28` | `f73dd013ca` | PASS (True 3D) |
| 93 | `comp_spirit_jelly` | Moon Jelly | `companions` | `companion` | `shoulder_left` | 1 | 11 | `0.55` | `float_bob` | `5580bf8082` | `e64115f0a4` | PASS (True 3D) |
| 94 | `comp_clockwork_owlbot` | Clockwork Owlbot | `companions` | `companion` | `shoulder_left` | 3 | 16 | `0.32` | `float_bob` | `2e293c4209` | `f2d6447fdc` | PASS (True 3D) |
| 95 | `comp_lotus_drone` | Lotus Bloom | `companions` | `companion` | `shoulder_left` | 1 | 11 | `0.55` | `float_bob` | `3133d63bfa` | `278a68df5f` | PASS (True 3D) |
| 96 | `head_angel_halo` | Angel Halo | `special_accessories` | `head` | `head` | 1 | 6 | `0.36` | `float_bob` | `63af06c9e1` | `4e2f16bac3` | PASS (True 3D) |
| 97 | `head_void_halo` | Void Ring | `special_accessories` | `head` | `head` | 1 | 16 | `0.85` | `orbit_spin` | `10c630422d` | `e3b169e683` | PASS (True 3D) |
| 98 | `head_cat_ears` | Cyber Cat Ears | `special_accessories` | `head` | `head` | 1 | 11 | `0.45` | `static` | `3faa210ca0` | `d63a6166b2` | PASS (True 3D) |
| 99 | `head_demon_horns` | Ember Horns | `special_accessories` | `head` | `head` | 1 | 11 | `0.45` | `static` | `382a87d63b` | `6d58763c39` | PASS (True 3D) |
| 100 | `spec_celestial_laurel` | Celestial Laurel | `special_accessories` | `head` | `head` | 1 | 16 | `0.42` | `static` | `98f4d44854` | `6f1cacb638` | PASS (True 3D) |
| 101 | `spec_rune_crown` | Runestone Halo | `special_accessories` | `head` | `head` | 1 | 24 | `0.32` | `orbit_spin` | `700000db55` | `26cf27aeb0` | PASS (True 3D) |
| 102 | `spec_hachimaki` | Ronin Hachimaki | `special_accessories` | `head` | `head` | 1 | 11 | `0.36` | `sway` | `4351d774fe` | `ca07e42f70` | PASS (True 3D) |
| 103 | `spec_crystal_antlers` | Frost Antlers | `special_accessories` | `head` | `head` | 1 | 17 | `0.45` | `static` | `acb0afefaf` | `4c4e8def45` | PASS (True 3D) |
| 104 | `spec_phoenix_crest` | Phoenix Crest | `special_accessories` | `head` | `head` | 1 | 11 | `0.42` | `sway` | `0e33e84da7` | `b4dcccb9f0` | PASS (True 3D) |
| 105 | `spec_cyber_antenna` | Signal Antennae | `special_accessories` | `head` | `head` | 1 | 13 | `0.45` | `static` | `61a80cf0e7` | `bbebf2be34` | PASS (True 3D) |
