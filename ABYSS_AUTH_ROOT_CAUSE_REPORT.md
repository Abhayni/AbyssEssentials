# Abyss Essentials — Authentication Root Cause Report

**Date:** `2026-12-28` (UTC)  
**Mode:** Read-Only Investigation (no production DB, Cloud Run, relay, billing, or GitHub push performed)  
**Repository:** `https://github.com/Abhayni/AbyssEssentials`  
**Live Portal:** `https://abyss-launcher.cloud.run` · **Supabase Project:** `pxevwfkhrlesfsllsoqm` (`ap-south-1`)

---

## 1. Executive Verdict

**Root cause:** **Broken/missing launcher → Minecraft session handoff (`session.json` is never written by the published PC or Android launchers)** — **NOT** a broken portal login endpoint.

Specifically, the mod checks `<gameDir>/abyss_essentials/session.json` via [`PortalSession.read()`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/auth/PortalSession.java#L31-L33). Because the published launchers never create that file, `PortalSession.read()` returns `Optional.empty()`, causing the game to immediately display `"Sign in through Abyss Launcher..."` with no additional popup or error code.

---

## 2. End-to-End Authentication Flow Trace

| Stage | Component | Exact Behavior Observed | Status |
| --- | --- | --- | --- |
| **1. Launcher Login** | PC: `src/lib/abyssPortalClient.js:70-71` → `POST /api/launcher/login` | Sends `{ identifier, password, client }` to `https://abyss-launcher.cloud.run`; stores token in `localStorage` key `abyss.portalToken.v1`. | **WORKING** (portal `/api/health` → `200`, `/api/launcher/bootstrap` → `401` w/o token) |
| **2. Launcher Session** | PC: `src/App.jsx:238-255` · Android: `AbyssSocialClient.kt:91` | PC keeps `portalToken` in renderer `localStorage`. Android (`Abhayni/AbyssLauncher`) keeps `@Volatile var token: String? = null` in memory only. | **FRAGILE** (renderer/memory only; not passed to game process) |
| **3. Minecraft Launch** | PC (`Abhayni/AbyssLauncher-PC` v2.6.0): `src/App.jsx:622` → `electron/main.cjs:1061` | Published PC launcher does **NOT** pass `portalSession` over IPC and does **NOT** write `abyss_essentials/session.json`. Also only bundles `abyss-wardrobe-*.jar` (no `abyss-essentials-*.jar` in `public/assets/mods/`). | **BROKEN (PRIMARY CAUSE)** |
| **3b. Android Launch** | Android (`Abhayni/AbyssLauncher`): `AbyssWardrobeSync.kt` + `LaunchArgs.kt:382-390` | `AbyssWardrobeSync.kt` writes `abyss_wardrobe/` (`portalUrl` only, no token). `LaunchArgs.kt` passes only Minecraft/Mojang `auth_access_token`/`auth_uuid`/`game_directory` — no Abyss Portal token. | **BROKEN (PRIMARY CAUSE)** |
| **4. Session Handoff (Local Repo)** | `AbyssEssentials` `electron/main.cjs` + `src/App.jsx` | Previously had 4 handoff defects: (a) silently returned `null` if `configuredPortalUrl` empty, (b) rejected HTTPS base-path URLs (e.g. Supabase Edge Function `/functions/v1/abyss-api`), (c) zero console logging on skip, (d) global `activeSessionFilePath` deleted on any child close (multi-launch race). Local fixes exist in `electron/session-handoff.cjs` (unpushed). | **FIXED LOCALLY / UNPUSHED** |
| **5. JVM Launch Args** | `electron/main.cjs:1276-1290` | Deliberately launches Minecraft with `access_token: '0'`, `client_token: '0'`, `meta.type: 'legacy'`, and Mojang-spec `offlineUuid(playerName)`. **Does NOT carry Abyss Portal auth** (which is correct — avoids leaking secrets on CLI args). | **EXPECTED** |
| **6. Fabric Mod Init** | `AbyssEssentialsClient.java:43-84, 239-280` | Calls `PortalSession.read()` on screen open / Multiplayer button render. No background import from launcher storage exists. | **DEPENDS ON `session.json`** |
| **7. `PortalSession`** | `PortalSession.java:27-50` | Reads `<FabricLoader.getGameDir()>/abyss_essentials/session.json` expecting `{ "portalUrl": "https://...", "token": "..." }` (<=32 KB file, <=8192-char token, HTTPS only, no userInfo/query/fragment/CRLF). | **WORKING (strict)** |
| **8. Backend Auth Validation** | Cloud Run `abyss-portal` vs Supabase `abyss-api` (`v0.2.0`) | **MISMATCH:** Cloud Run issues/checks its own opaque portal token (`401 Missing Authorization Bearer token`). Supabase Edge Function `abyss-api` validates **Supabase GoTrue JWTs** via `GET ${BASE}/auth/v1/user` (`401 Your Supabase login expired. Sign in again.`). Tokens are **not** interchangeable across the two backends. | **SPLIT AUTH MODELS** |
| **9. Token Expiry & Refresh** | `PortalApi.java:26-46, 58-96` | Sets static `AUTH_EXPIRED = true` on `401`; **zero automatic token refresh** exists in either the mod or `abyssPortalClient.js`. | **NO REFRESH FLOW** |
| **10. Friends / Invite UI** | Older `240 KB` JAR vs updated local JAR | See §3 below for exact file/method emitting the message. | **STALE JAR + MISSING `session.json`** |

---

## 3. Exact Source Files & Methods Causing `"Sign in through the Abyss Launcher."`

| File / Class | Method / Line | Exact Message Emitted |
| --- | --- | --- |
| **Old `240 KB` `abyss-essentials-1.21.4-0.1.0.jar`** *(previously in `public/assets/mods/`)* | `AbyssEssentialsClient` (`open`, `openWorldHost`, `openCosmetics`) | `"Sign in through Abyss Launcher to use Friends."` / `"World Hosting."` / `"Cosmetics."` |
| [`WorldHostingHelper.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingHelper.java#L166-L170) | `joinRelayInvite(...)` (line 168) | Previously: `"Sign in through Abyss Launcher first."` *(updated locally to `"Sign in required — press [O] or open Abyss Login."`)* |
| [`WorldHostingScreen.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/WorldHostingScreen.java#L202-L205) | `refreshFriends()` (line 203), `render()` (lines 314, 387) | Previously: `"Session expired. Sign in again in Abyss Launcher."` *(updated locally to mention `[O]` in-game login)* |
| [`NotificationService.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java#L64-L67) | `tick(...)` (line 67) | Previously: `"Sign in again in Abyss Launcher"` *(updated locally)* |
| [`PortalApi.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/api/PortalApi.java#L58-L84) | `request(...)` (lines 59, 83) | `"Your Abyss session expired. Sign in again in-game or in the launcher."` |

> **Why there was no error code or popup:** When `session.json` is absent, `PortalSession.read()` returns `Optional.empty()` without making any network request — so no HTTP status code exists to display.

---

## 4. Account ID Consistency Audit

| Identity Layer | Format / Source | Linked to Others? |
| --- | --- | --- |
| **Minecraft Process Session** | Deterministic **OfflinePlayer v3 UUID** (`offlineUuid(playerName)` in `electron/main.cjs:1277`) | **NO** — derived only from username |
| **Supabase (`pxevwfkhrlesfsllsoqm`)** | `public.users.id` (Auth **v4 UUID**), `abyss_id` (`ABY-XXXX-XXXX`), `mc_uuid` (nullable — `abyss-api/index.ts:64`) | **Partial** (`mc_uuid` optional, never verified against Mojang) |
| **Cloud Run Portal (`abyss-launcher.cloud.run`)** | Backing database & GCP project **`UNKNOWN`** (not accessible from `shalinin312@gmail.com`) | **UNKNOWN** |

---

## 5. Additional Live API Probe Evidence (Read-Only)

- `GET https://abyss-launcher.cloud.run/api/health` → `200 {"ok":true,"service":"abyss-portal","ts":1798450390154}`
- `GET https://abyss-launcher.cloud.run/api/launcher/bootstrap` → `401 {"error":"Missing Authorization Bearer token"}`
- `GET https://abyss-launcher.cloud.run/api/friends/search` → `401 {"error":"Missing Authorization Bearer token"}`
- `GET https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api/api/health` → `200 {"ok":true,"service":"abyss-social-api","version":"0.2.0"}`
- `GET https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api/api/launcher/bootstrap` → `401 {"error":"Your Supabase login expired. Sign in again."}`
