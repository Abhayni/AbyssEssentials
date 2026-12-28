# Abyss Essentials — Cross-Platform Test Report

**Date:** `2026-12-28` (UTC)  
**Environment:** Headless Linux VM (no physical Windows GPU, no Android phone, no interactive launcher login)  
**Strict Rule:** Only genuinely executed tests are marked `PASS`. Nothing is fabricated.

---

## 1. Test Results Matrix

| Test Item | Environment | Result | Evidence |
| --- | --- | --- | --- |
| **PC Launcher authentication (live endpoint)** | HTTP probe against `abyss-launcher.cloud.run` | **PARTIAL / NOT_RUN (interactive)** | `/api/health` → `200`; `/api/launcher/bootstrap` → `401` (missing Bearer). No real user password tested in VM. |
| **PC Launcher → Mod `session.json` handoff (published `AbyssLauncher-PC` v2.6.0)** | Static inspection of GitHub `Abhayni/AbyssLauncher-PC` | **FAIL** | `electron/main.cjs:1061` & `src/App.jsx:622` do not pass `portalSession` or write `abyss_essentials/session.json`. |
| **PC Launcher → Mod `session.json` handoff (local `AbyssEssentials` fix)** | `node --test electron/session-handoff.test.mjs` | **PASS (`4/4`, `153 ms`)** | Writes `0600` atomic `session.json`, supports Supabase Edge Function base path, empty-config fallback, rejects HTTP/traversal/CRLF/mismatch. |
| **Android Launcher authentication & handoff (`Abhayni/AbyssLauncher`)** | Static inspection of GitHub repo + physical device | **FAIL (code) / BLOCKED (device)** | `AbyssSocialClient.kt:91` keeps token in memory only; `AbyssWardrobeSync.kt` never writes `session.json`; no physical Android device in VM. |
| **Fabric Mod session recognition & auth client** | `./gradlew test build --no-daemon` (`PortalAuthAndSessionTest`, `PortalApiAndStateTest`) | **PASS (`6/6` unit tests)** / **NOT_RUN (live MC window)** | Unit tests verify `saveTo`/`readFrom`/`clearAt`, base-path preservation, token extraction, and `401` classification. |
| **Invite authentication & inbox security** | `WorldInviteInboxTest` (`9/9`) + `AddressValidatorTest` (`28/28`) | **PASS (unit)** / **BLOCKED (live portal)** | Rejects expired/non-friend/self/duplicate/injected invites locally; live portal `/api/world-share/*` returns `404`. |
| **Friend invitation delivery (local backend + Go relay)** | `node --test backend-world-share/world_share.test.mjs` + `ConnectionManagerTest` | **PASS (local)** | Prior full suite: Go `7/7 -race`, Node `9/9`, Java `62/62` (incl. `javaHostAndMultipleGuestsForwardThroughGoRelayBinary` in latest `task-1512`). |
| **Friend invitation delivery (live Cloud Run)** | Live HTTP probe | **FAIL (`404`)** | `/api/world-share/*` and `/api/party` return Express `404 Cannot GET` on `https://abyss-launcher.cloud.run`. |
| **Join request & cross-network P2P/relay gameplay** | Local loopback vs real separate networks | **PASS (loopback) / BLOCKED (cross-network)** | `P2PNetworkingTest` (`6/6`, incl. 128 KiB SHA-256 TCP bridge over AES-256-GCM UDP). Real Windows↔Windows & Windows↔Android across separate networks not run. |
| **Backend API responses (Supabase `abyss-api` `v0.2.0`)** | Live HTTP probe + `get_edge_function` | **PASS (auth/health) / FAIL (multiplayer)** | `/api/health` → `200`, protected routes → `401`. No `/api/world-share/*` or `/api/party` routes exist inside `abyss-api`. |
| **Session expiration and restoration** | `PortalApiAndStateTest` + code audit | **PARTIAL** | `401` is detected and sets `AUTH_EXPIRED = true` with clear message. Automatic token **refresh** is **not implemented** yet. |
| **UI double-blur & Chat header overlap fix (Minecraft 1.21.4)** | `./gradlew test build --no-daemon` (`task-1512`) | **PASS (`62/62`, `41s`)** / **NOT_RUN (visual GPU)** | JAR `f3d255331dcfc79a2f86177227cfa654cb1061923d15012cb2fdbe6165003fab` (`303,085` bytes). Needs visual confirmation in Minecraft `1.21.4`. |

---

## 2. Exact Latest Local Build Artifacts (Unpushed)
- **Mod JAR:** [`release/abyss-essentials-0.1.0/abyss-essentials-1.21.4-0.1.0.jar`](file:///home/antigravity/Abhayni/AbyssEssentials/release/abyss-essentials-0.1.0/abyss-essentials-1.21.4-0.1.0.jar) (mirrored to `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar`)
- **Size:** `303,085` bytes · **SHA-256:** `f3d255331dcfc79a2f86177227cfa654cb1061923d15012cb2fdbe6165003fab`
- **Java Suite (`task-1512`):** **`62/62` PASS** (`0` skipped, `0` failed, incl. live Go relay E2E)
- **Node Handoff Suite (`task-1512`):** **`4/4` PASS** (`153 ms`)
- **Go Vet (`task-1512`):** **PASS** (0 warnings)

---

## 3. Remaining Blockers Before Live Multiplayer Works
1. **External launcher handoff not pushed:** `Abhayni/AbyssLauncher-PC` and `Abhayni/AbyssLauncher` do not yet ship the `session.json` handoff code.
2. **Cloud Run project unknown:** Cannot inspect/update `https://abyss-launcher.cloud.run` from `shalinin312@gmail.com` (`gen-lang-client-0012155079` has `run.googleapis.com` disabled).
3. **Multiplayer routes absent live:** `/api/world-share/*` and `/api/party` return `404` on Cloud Run and are absent from Supabase `abyss-api` `v0.2.0`.
4. **No public TCP relay deployed:** `relay.abyss-launcher.cloud.run` points to `.cloud.run` wildcard IPs.
5. **Auth model split:** Cloud Run opaque portal token vs Supabase GoTrue JWT.
6. **Physical device testing blocked:** Headless VM cannot run real Windows/Android GUI or cross-network gameplay tests.
