# Abyss Essentials — Live P2P & Infrastructure Test Results

**Date:** `2026-12-28` (UTC)  
**Branch:** `feat/direct-p2p-matte-ui-3d-cosmetics`

## 1. Live Unauthenticated Probes (Verified From VM)

| Target | Test | Result | Status |
| :--- | :--- | :--- | :--- |
| `abyss-api` live Edge Function | `GET /api/health` | `HTTP 200` — still deployed as **`v0.4.0`** (`v0.4.1` staged locally, NOT deployed) | **PASS** *(old version)* |
| `abyss-api` auth guard | 5 protected routes unauthenticated | `HTTP 401` *(does NOT count as authenticated integration proof)* | **PASS** *(unauth only)* |
| Supabase Realtime gateway | TLS reachability check | `HTTP/2 401` reachable | **BLOCKED** *(auth needed)* |
| Legacy Cloud Run | `https://abyss-launcher.cloud.run/api/health` | `HTTP 200` (`3.08s`) | **PASS** |
| Google / Cloudflare STUN (3 endpoints) | `UDP Binding Request` + 3-sample repeat binding | All 3 live (`5.8ms`, `3.6ms`, `14.1ms`, `XOR-MAPPED-ADDRESS`); `a1=34176, a2=34176, b=34176` → **`ENDPOINT_INDEPENDENT`** | **PASS** |

## 2. Authenticated Live Tests (`v0.4.1` + Realtime + RLS)

All items below require missing environment credentials (`SUPABASE_ACCESS_TOKEN`, `SUPABASE_DB_PASSWORD`, `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `ABYSS_P2P_TICKET_SECRET`, `TEST_HOST_JWT`, `TEST_GUEST_JWT`, `STAGING_TEST_USER_{A,B}_JWT`):

| Check | Status | Notes |
| :--- | :--- | :--- |
| Deploy `abyss-api` `v0.4.1` with mandatory `ABYSS_P2P_TICKET_SECRET` (`>= 32B`, no fallback) | **BLOCKED** | Owner approval + secret setup required; local `multiplayer.test.mjs` `3/3` **PASS** |
| Two-user `POST /join` → `GET /tickets` → `POST /tickets/ack` → replay `409` → expiry `404` | **BLOCKED** | Note: `POST /api/world-share/tickets/ack` is intentionally **host-only** in `multiplayer.ts` (prevents guest self-DoS redacting `sessionKeyB64` before host fetches it) |
| Host-only ticket access, non-host rejection, kick/stop `sessionKeyB64` redaction | **BLOCKED** | Verified locally in `multiplayer.test.mjs` (`3/3` PASS) |
| Private Supabase Realtime Broadcast (`offer`/`answer`/`ICE`/`cancel`) + unauthorized rejection | **BLOCKED** | Missing 2 authenticated test JWTs & dashboard access |
| Live RLS policies on hosted `pxevwfkhrlesfsllsoqm` | **BLOCKED** | Missing live staging credentials for re-verification |

## 3. Physical Cross-Network Minecraft `1.21.4` Gameplay

| Scenario | Status | Reason |
| :--- | :--- | :--- |
| PC host + PC guest (same Wi-Fi, diff Wi-Fi) | **BLOCKED** | Headless Linux VM — no physical devices |
| PC host + Android guest (Wi-Fi ↔ mobile data, mobile ↔ mobile) | **BLOCKED** | No Android device or mobile carrier network |
| 4 simultaneous guests + host shutdown + guest reconnect | **BLOCKED** | Verified in loopback/unit tests (`P2PNetworkingTest` PASS), NOT real MC gameplay |
