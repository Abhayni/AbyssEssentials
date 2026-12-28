# Abyss Essentials — Cosmetics Database Architecture Report

**Date:** `2026-12-28` (UTC)  
**Migration File (STAGED ONLY — NOT APPLIED):** [`supabase/migrations/20261229_abyss_cosmetics_schema.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/20261229_abyss_cosmetics_schema.sql)

## 1. Design Principles

- **Zero Binary Blobs in PostgreSQL:** Model (`.geo.json`), texture (`.png`), animation (`.animation.json`), and material (`.material.json`) files live in the mod/repository asset pipeline. The database stores only metadata, relative asset paths, versions, and SHA-256 integrity hashes.
- **100% Free Forever Enforced by DB Constraints:** `cosmetics_catalog` enforces `CHECK (is_free = TRUE)` and `CHECK (price_coins = 0)`.
- **No Duplicate Geometries:** `cosmetic_models.geometry_hash` carries a `UNIQUE` constraint to reject reskinned clones at the database layer.
- **No Extra Paid Databases:** Uses the existing Supabase PostgreSQL project (`pxevwfkhrlesfsllsoqm`).

## 2. Normalized Tables (`9/9`)

1. `public.cosmetics_catalog` — ID, display name, description, category, slot, rarity, attachment point, free/version flags.
2. `public.cosmetic_models` — format version, `.geo.json` path, SHA-256, byte size cap, cube/bone counts, unique `geometry_hash`.
3. `public.cosmetic_textures` — `.png` path, SHA-256, byte size cap, dimensions (`64×64`), alpha flag.
4. `public.cosmetic_materials` — shader mode (`cutout_no_cull`/`translucent`), emissive quadrant, roughness, metallic, pattern, variants.
5. `public.cosmetic_animations` — `.animation.json` path, SHA-256, animation type, clip names.
6. `public.player_cosmetics` — `(player_id, slot)` PK, equipped `cosmetic_id`, clamped `tint_id`, `material_variant`, `animation_preset`, `particle_percent (0..100)`, `scale_factor (0.75..1.25)`.
7. `public.cosmetic_loadouts` — owner-scoped saved multi-slot loadouts (`UNIQUE (player_id, name)`), JSONB equipped + customization maps.
8. `public.cosmetic_unlocks` — free unlock ledger (`free_catalog`, `starter`, `achievement`, `event`).
9. `public.cosmetic_metadata` — default hex colors, preview camera JSONB, particle config JSONB, tags.

## 3. Row Level Security (RLS)

| Table Group | `SELECT` | `INSERT / UPDATE / DELETE` |
| :--- | :--- | :--- |
| Catalog & Asset Metadata (6 tables) | Public read (`is_active = TRUE` / `TRUE`) | Denied for `anon`/`authenticated` (trusted pipeline/service-role only) |
| `player_cosmetics` | `authenticated` (enables multiplayer visibility) | Owner only (`auth.uid() = player_id`) |
| `cosmetic_loadouts`, `cosmetic_unlocks` | Owner only (`auth.uid() = player_id`) | Owner only (`auth.uid() = player_id`) |

## 4. Deployment Status

- **Migration Execution:** **NOT RUN / BLOCKED** (intentionally staged locally — requires explicit owner approval and staging credentials before applying to `pxevwfkhrlesfsllsoqm`).
- **Live RLS Test Against Hosted DB:** **BLOCKED** (missing `SUPABASE_ACCESS_TOKEN` / `DATABASE_URL`).
