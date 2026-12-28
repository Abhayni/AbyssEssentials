-- ============================================================================
-- Abyss Essentials — Dedicated 3D Cosmetics Database Schema (STAGED ONLY)
-- Migration: 20261229_abyss_cosmetics_schema.sql
--
-- IMPORTANT:
--   - NOT applied to production automatically. Requires explicit owner approval.
--   - Stores ONLY metadata, version strings, asset paths, and SHA-256 hashes.
--   - NEVER stores large 3D model files or PNG textures as database blobs.
--   - 100% FREE cosmetics catalog (no paid coins, no subscriptions, no paywalls).
--   - Row Level Security (RLS) enabled on every table.
-- ============================================================================

BEGIN;

-- 1. Core cosmetics catalog (free public read)
CREATE TABLE IF NOT EXISTS public.cosmetics_catalog (
    id                TEXT PRIMARY KEY CHECK (id ~ '^[a-z0-9_]{3,64}$'),
    display_name      TEXT NOT NULL CHECK (char_length(display_name) BETWEEN 2 AND 64),
    description       TEXT NOT NULL DEFAULT '' CHECK (char_length(description) <= 280),
    category          TEXT NOT NULL CHECK (category IN (
                          'hats_headwear','wings','back_accessories','shoulder_pets','masks_face',
                          'capes','auras_effects','fantasy_helmets','companions','special_accessories'
                      )),
    slot              TEXT NOT NULL CHECK (slot IN (
                          'hat','head','face','helmet','wings','back','cape','pets','companion','particles'
                      )),
    rarity            TEXT NOT NULL CHECK (rarity IN ('common','rare','epic','legendary','mythic')),
    attachment_point  TEXT NOT NULL CHECK (attachment_point IN ('head','body','shoulder_right','shoulder_left','body_orbit')),
    is_free           BOOLEAN NOT NULL DEFAULT TRUE CHECK (is_free = TRUE),
    price_coins       INTEGER NOT NULL DEFAULT 0 CHECK (price_coins = 0),
    supports_tint     BOOLEAN NOT NULL DEFAULT TRUE,
    translucent       BOOLEAN NOT NULL DEFAULT FALSE,
    catalog_version   TEXT NOT NULL DEFAULT '1.0.0',
    is_active         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Model file metadata & integrity references (NO binary blobs)
CREATE TABLE IF NOT EXISTS public.cosmetic_models (
    cosmetic_id       TEXT PRIMARY KEY REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    format_version    TEXT NOT NULL DEFAULT '1.12.0',
    asset_path        TEXT NOT NULL CHECK (asset_path LIKE 'assets/abyss/models/cosmetics/%.geo.json'),
    sha256            TEXT NOT NULL CHECK (sha256 ~ '^[a-f0-9]{64}$'),
    byte_size         INTEGER NOT NULL CHECK (byte_size > 0 AND byte_size <= 262144),
    cube_count        INTEGER NOT NULL CHECK (cube_count >= 5 AND cube_count <= 256),
    bone_count        INTEGER NOT NULL CHECK (bone_count >= 1 AND bone_count <= 32),
    geometry_hash     TEXT NOT NULL UNIQUE CHECK (char_length(geometry_hash) BETWEEN 8 AND 64),
    model_version     TEXT NOT NULL DEFAULT '1.0.0',
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Texture file metadata & integrity references (NO binary blobs)
CREATE TABLE IF NOT EXISTS public.cosmetic_textures (
    cosmetic_id       TEXT PRIMARY KEY REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    asset_path        TEXT NOT NULL CHECK (asset_path LIKE 'assets/abyss/textures/cosmetics/%.png'),
    sha256            TEXT NOT NULL CHECK (sha256 ~ '^[a-f0-9]{64}$'),
    byte_size         INTEGER NOT NULL CHECK (byte_size > 0 AND byte_size <= 262144),
    width_px          INTEGER NOT NULL DEFAULT 64 CHECK (width_px BETWEEN 16 AND 512),
    height_px         INTEGER NOT NULL DEFAULT 64 CHECK (height_px BETWEEN 16 AND 512),
    has_alpha         BOOLEAN NOT NULL DEFAULT TRUE,
    texture_version   TEXT NOT NULL DEFAULT '1.0.0',
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 4. Material descriptors
CREATE TABLE IF NOT EXISTS public.cosmetic_materials (
    cosmetic_id        TEXT PRIMARY KEY REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    asset_path         TEXT NOT NULL CHECK (asset_path LIKE 'assets/abyss/materials/cosmetics/%.material.json'),
    shader_mode        TEXT NOT NULL CHECK (shader_mode IN ('cutout_no_cull','translucent')),
    emissive_quadrant  BOOLEAN NOT NULL DEFAULT TRUE,
    roughness          REAL NOT NULL DEFAULT 0.7 CHECK (roughness >= 0.0 AND roughness <= 1.0),
    metallic           REAL NOT NULL DEFAULT 0.0 CHECK (metallic >= 0.0 AND metallic <= 1.0),
    pattern            TEXT NOT NULL DEFAULT 'default',
    supported_variants TEXT[] NOT NULL DEFAULT ARRAY['standard','metallic','emissive','matte'],
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. Animation clip metadata
CREATE TABLE IF NOT EXISTS public.cosmetic_animations (
    cosmetic_id       TEXT PRIMARY KEY REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    asset_path        TEXT NOT NULL CHECK (asset_path LIKE 'assets/abyss/animations/cosmetics/%.animation.json'),
    sha256            TEXT NOT NULL CHECK (sha256 ~ '^[a-f0-9]{64}$'),
    animation_type    TEXT NOT NULL CHECK (animation_type IN (
                          'static','wings_flap','spin_top','float_bob','orbit_spin','cape_billow','sway','pet_idle'
                      )),
    clip_names        TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 6. Player equipped cosmetics & safe per-item customization
CREATE TABLE IF NOT EXISTS public.player_cosmetics (
    player_id         UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    slot              TEXT NOT NULL CHECK (slot IN (
                          'hat','head','face','helmet','wings','back','cape','pets','companion','particles'
                      )),
    cosmetic_id       TEXT NOT NULL REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    tint_id           TEXT CHECK (tint_id IS NULL OR tint_id IN ('cyan','emerald','gold','crimson','amethyst','snow')),
    material_variant  TEXT NOT NULL DEFAULT 'standard' CHECK (material_variant IN ('standard','metallic','emissive','matte')),
    animation_preset  TEXT NOT NULL DEFAULT 'idle' CHECK (animation_preset IN ('idle','special')),
    particle_percent  INTEGER NOT NULL DEFAULT 100 CHECK (particle_percent BETWEEN 0 AND 100),
    scale_factor      REAL NOT NULL DEFAULT 1.0 CHECK (scale_factor >= 0.75 AND scale_factor <= 1.25),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, slot)
);

-- 7. Saved multi-slot cosmetic loadouts per player
CREATE TABLE IF NOT EXISTS public.cosmetic_loadouts (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    player_id         UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name              TEXT NOT NULL CHECK (char_length(name) BETWEEN 1 AND 32),
    equipped_json     JSONB NOT NULL DEFAULT '{}'::JSONB,
    custom_json       JSONB NOT NULL DEFAULT '{}'::JSONB,
    is_active         BOOLEAN NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (player_id, name)
);

-- 8. Free cosmetic unlocks ledger (tracks milestone/achievement/default free unlocks)
CREATE TABLE IF NOT EXISTS public.cosmetic_unlocks (
    player_id         UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    cosmetic_id       TEXT NOT NULL REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    unlock_source     TEXT NOT NULL DEFAULT 'free_catalog' CHECK (unlock_source IN ('free_catalog','starter','achievement','event')),
    unlocked_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, cosmetic_id)
);

-- 9. Extended cosmetic metadata & preview camera configuration
CREATE TABLE IF NOT EXISTS public.cosmetic_metadata (
    cosmetic_id       TEXT PRIMARY KEY REFERENCES public.cosmetics_catalog(id) ON DELETE CASCADE,
    default_primary   TEXT NOT NULL CHECK (default_primary ~ '^#[0-9A-Fa-f]{6}$'),
    default_accent    TEXT NOT NULL CHECK (default_accent ~ '^#[0-9A-Fa-f]{6}$'),
    default_secondary TEXT NOT NULL CHECK (default_secondary ~ '^#[0-9A-Fa-f]{6}$'),
    preview_camera    JSONB NOT NULL DEFAULT '{}'::JSONB,
    particle_config   JSONB NOT NULL DEFAULT '{}'::JSONB,
    tags              TEXT[] NOT NULL DEFAULT ARRAY['FREE','3D'],
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Helpful lookup indexes
CREATE INDEX IF NOT EXISTS idx_cosmetics_catalog_cat_rarity ON public.cosmetics_catalog(category, rarity) WHERE is_active = TRUE;
CREATE INDEX IF NOT EXISTS idx_cosmetics_catalog_slot ON public.cosmetics_catalog(slot) WHERE is_active = TRUE;
CREATE INDEX IF NOT EXISTS idx_cosmetic_loadouts_player ON public.cosmetic_loadouts(player_id);
CREATE INDEX IF NOT EXISTS idx_player_cosmetics_cosmetic ON public.player_cosmetics(cosmetic_id);

-- ============================================================================
-- ROW LEVEL SECURITY (RLS) — Catalog read-free; user tables owner-scoped
-- ============================================================================

ALTER TABLE public.cosmetics_catalog   ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_models     ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_textures   ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_materials  ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_animations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.player_cosmetics    ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_loadouts   ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_unlocks    ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.cosmetic_metadata   ENABLE ROW LEVEL SECURITY;

-- Public read access to the free catalog & asset metadata (no anon/auth writes allowed!)
DROP POLICY IF EXISTS cosmetics_catalog_read   ON public.cosmetics_catalog;
DROP POLICY IF EXISTS cosmetic_models_read     ON public.cosmetic_models;
DROP POLICY IF EXISTS cosmetic_textures_read   ON public.cosmetic_textures;
DROP POLICY IF EXISTS cosmetic_materials_read  ON public.cosmetic_materials;
DROP POLICY IF EXISTS cosmetic_animations_read ON public.cosmetic_animations;
DROP POLICY IF EXISTS cosmetic_metadata_read   ON public.cosmetic_metadata;

CREATE POLICY cosmetics_catalog_read   ON public.cosmetics_catalog   FOR SELECT USING (is_active = TRUE);
CREATE POLICY cosmetic_models_read     ON public.cosmetic_models     FOR SELECT USING (TRUE);
CREATE POLICY cosmetic_textures_read   ON public.cosmetic_textures   FOR SELECT USING (TRUE);
CREATE POLICY cosmetic_materials_read  ON public.cosmetic_materials  FOR SELECT USING (TRUE);
CREATE POLICY cosmetic_animations_read ON public.cosmetic_animations FOR SELECT USING (TRUE);
CREATE POLICY cosmetic_metadata_read   ON public.cosmetic_metadata   FOR SELECT USING (TRUE);

-- Player equipped cosmetics: authenticated players can read equipped IDs for multiplayer visibility,
-- and can ONLY insert/update/delete their own rows.
DROP POLICY IF EXISTS player_cosmetics_select_auth ON public.player_cosmetics;
DROP POLICY IF EXISTS player_cosmetics_insert_self ON public.player_cosmetics;
DROP POLICY IF EXISTS player_cosmetics_update_self ON public.player_cosmetics;
DROP POLICY IF EXISTS player_cosmetics_delete_self ON public.player_cosmetics;

CREATE POLICY player_cosmetics_select_auth ON public.player_cosmetics FOR SELECT TO authenticated USING (TRUE);
CREATE POLICY player_cosmetics_insert_self ON public.player_cosmetics FOR INSERT TO authenticated WITH CHECK (auth.uid() = player_id);
CREATE POLICY player_cosmetics_update_self ON public.player_cosmetics FOR UPDATE TO authenticated USING (auth.uid() = player_id) WITH CHECK (auth.uid() = player_id);
CREATE POLICY player_cosmetics_delete_self ON public.player_cosmetics FOR DELETE TO authenticated USING (auth.uid() = player_id);

-- Loadouts & unlocks: strictly private to owner
DROP POLICY IF EXISTS cosmetic_loadouts_owner ON public.cosmetic_loadouts;
DROP POLICY IF EXISTS cosmetic_unlocks_owner  ON public.cosmetic_unlocks;

CREATE POLICY cosmetic_loadouts_owner ON public.cosmetic_loadouts FOR ALL TO authenticated
    USING (auth.uid() = player_id) WITH CHECK (auth.uid() = player_id);
CREATE POLICY cosmetic_unlocks_owner  ON public.cosmetic_unlocks  FOR ALL TO authenticated
    USING (auth.uid() = player_id) WITH CHECK (auth.uid() = player_id);

COMMIT;
