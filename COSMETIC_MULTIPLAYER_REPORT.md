# Abyss Essentials — Cosmetics Multiplayer Visibility Report

**Date:** `2026-12-28` (UTC)  
**Core Class:** [`CosmeticSyncProtocol.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticSyncProtocol.java)

## 1. Sync Protocol Design (Zero Paid Relay Required)

- **Compact JSON Codec (`v = 1`):** Transmits ONLY `{ v, cv, uuid, ts, eq: {slot: cosmeticId}, cust: {cosmeticId: {tint, material, anim, particles, scale}} }`.
- **Zero Model Blobs on the Wire:** All 105 `.geo.json` models and PNG textures are bundled/cached locally inside the client; gameplay sync packets are strictly capped at **`MAX_PAYLOAD_BYTES = 2048` bytes** (typical loadout < `350` bytes).
- **UUID-Keyed Remote State:** [`AbyssCosmeticsFeatureRenderer.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/AbyssCosmeticsFeatureRenderer.java) resolves `Entity ent = mc.world.getEntityById(state.id)` → `ent.getUuid()` → `SYNC.getRemoteState(uuid)` to render other players' equipped cosmetics and customizations in real time.
- **Transport Agnostic:** Designed to ride directly over existing Abyss P2P / Realtime signaling / portal channels with zero paid servers or VPS relays.

## 2. Security & Compatibility Controls

| Control | Implementation | Verification |
| :--- | :--- | :--- |
| Protocol Version Check | Rejects payloads where `v != 1` | `CosmeticsSystemTest` **PASS** |
| Payload Size Cap | Rejects raw JSON `> 2048` bytes | `CosmeticsSystemTest` **PASS** |
| Valid Slot Allowlist | Only the 10 canonical slots accepted | `CosmeticsSystemTest` **PASS** |
| Catalog ID Validation | Unknown/spoofed cosmetic IDs silently stripped; never crashes client | `CosmeticsSystemTest` **PASS** |
| Per-Player Rate Limit | `MIN_SYNC_INTERVAL_MS = 500ms` rejects rapid update spam | `CosmeticsSystemTest` **PASS** |
| Safe Leave Cleanup | `SYNC.removePlayer(uuid)` drops cached state & rate-limit timestamp | `CosmeticsSystemTest` **PASS** |
| Missing Asset Handling | `CosmeticModelCache` memoizes missing IDs; `resolveTexture` falls back to `WHITE_TEX` | `CosmeticsSystemTest` **PASS** |

## 3. Transport Integration Status

- Codec, validation, rate limiting, and `FeatureRenderer` remote-player lookup: **IMPLEMENTED & UNIT-TESTED (`PASS`)**.
- Live multi-client gameplay sync test (PC ↔ PC, PC ↔ Android): **BLOCKED** (requires physical devices and live authenticated transport session).
