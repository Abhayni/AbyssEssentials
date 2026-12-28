# Abyss Essentials — World-Share Hosted Integration Report

**Date:** 2026-12-28 (UTC)  
**Components:** `backend-world-share/` (zero-dep Node.js `>=20`), `relay-server/` (Go `1.24`), `mods/abyss-essentials/` (Fabric `1.21.4`)  
**Live Portal Probe:** `https://abyss-launcher.cloud.run` → `/`=`200`, `/api/world-share/health`=`404`, `/api/party`=`404`  
**Overall Classification:** **`LOCALLY_TESTED` · Hosted Portal Wiring: `BLOCKED` (`BLK-05`)**

## Architecture Implemented
```text
Abyss / Millida / Android Launcher
        │  HTTPS + Bearer Supabase JWT
        ▼
backend-world-share (Node.js)
  ├─ supabase-auth.mjs   (HS256 JWT or /auth/v1/user fallback, fail-closed)
  ├─ supabase-store.mjs  (PostgREST service_role -> pxevwfkhrlesfsllsoqm schema)
  ├─ handler.mjs         (REST + SSE /api/world-share/events + token minting)
  └─ token.mjs           (HMAC-SHA256 120s single-use relay tokens)
        │  POST /internal/sessions/{sid}/{stop|kick/uid} (private admin port)
        ▼
relay-server (Go 1.24 TLS TCP mux)
        ▲  HOST_HELLO / GUEST_HELLO (TLS, single-use jti)
        ▼
Host MC 1.21.4 Client ◄═══ Gameplay TCP ═══► Guest MC 1.21.4 Client
```
*(Zero Minecraft gameplay packets ever touch Supabase REST/DB.)*

## Implemented & Locally Verified Endpoints
- `GET /api/world-share/health`
- `GET /api/world-share/events` *(NEW: authenticated SSE stream pushing `world_invite`, `world_invite_revoked`, `world_session_updated`, `guest_joining`, `guest_kicked`, `session_stopped` + `: ping` keepalive)*
- `GET /api/world-share`
- `POST /api/world-share/{create,heartbeat,refresh-host-token,invite,revoke,pause,respond,join,kick,stop}`
- `GET /api/party` & `POST /api/party/{create,invite,respond,leave,disband,kick,promote}`

## Automated Verification Results
- **Node Backend (`node --test backend-world-share/world_share.test.mjs`):** **`6/6 PASS` (`2.84s`)**
  - Token format & short-secret rejection PASS
  - Auth, friendship, blocks, dupes, pause, cap, revoke, refresh PASS
  - Party leadership, friendship, promote, kick, leave, disband PASS
  - **Live Backend API → Go `/tmp/abyss-relay` TCP forward, single-guest kick, stop PASS**
  - **Supabase HS256 JWT verification (valid/expired/tampered/alg=none/anon/no-sub) PASS**
  - **SSE `/api/world-share/events` live `world_invite` + `world_invite_revoked` PASS**
- **Java Fabric Mod (`./gradlew clean test build --no-daemon`):** **`BUILD SUCCESSFUL in 38s`, `53/53 PASS` (0 skipped, 0 failed)** including `ConnectionManagerTest > javaHostAndMultipleGuestsForwardThroughGoRelayBinary() PASSED`!
- **Docker Compose Local Stack:** [docker-compose.local-staging.yml](file:///home/antigravity/Abhayni/AbyssEssentials/docker-compose.local-staging.yml) ready for one-command local staging reproduction.
- **GitHub Actions CI:** [ci-multiplayer.yml](file:///home/antigravity/Abhayni/AbyssEssentials/.github/workflows/ci-multiplayer.yml) runs Go, Node, and Java tests automatically on push/PR.
