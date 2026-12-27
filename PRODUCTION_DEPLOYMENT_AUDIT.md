# Abyss Essentials — Production Deployment Audit

**Date:** 2026-12-27  
**Workspace Repo:** `Abhayni/AbyssEssentials` (PRIVATE, `main`, HEAD `1697fdd` + local uncommitted changes)  
**Verified Companion GitHub Repos (Read-Only via `gh api`):**
- `Abhayni/AbyssBackend` (PUBLIC) — Central Node.js (`>=20`) REST (`/api/v1/*`) + WebSocket (`/ws`) + Supabase Edge Functions + PostgreSQL schema (`public.profiles`, `public.friendships`, `public.user_blocks`, `public.presence_state`, `public.notifications`)
- `Abhayni/AbyssLauncher` (PUBLIC) — Android Minecraft: Java Edition launcher (ZalithLauncher 2 engine; already declares `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, and `foregroundServiceType="specialUse"` services, plus `Terracotta` module)
- `Abhayni/AbyssLauncher-PC` (PUBLIC), `Abhayni/AbyssWardrobeMod` (PUBLIC), `Abhayni/AbyssDesktop-Tauri` (PUBLIC), `Abhayni/AbyssMobile-Compose` (PUBLIC)

> **Important Honesty Note:** The deployed web portal `https://abyss-launcher.cloud.run` serves `/api/launcher/*`, `/api/friends/*`, `/api/messages/*` (Express app returning `Cannot GET /api/world-share`). Its exact source repo is **not** attached locally and differs in route prefix from `Abhayni/AbyssBackend` (`/api/v1/*`). Nothing was invented or assumed.

---

## 1. Current Live Production State (Probed 2026-12-27)

| Target | Live Result | Status |
| :--- | :--- | :--- |
| `GET https://abyss-launcher.cloud.run/api/launcher/bootstrap` (unauth) | `HTTP 401` (`0.91s`) | **ONLINE** (auth working) |
| `GET https://abyss-launcher.cloud.run/api/world-share/health` | `HTTP 404` (`2.86s`) | **MISSING** |
| `GET https://abyss-launcher.cloud.run/api/world-share` | `HTTP 404` (`0.87s`) | **MISSING** |
| `GET https://abyss-launcher.cloud.run/api/party` | `HTTP 404` (`0.90s`) | **MISSING** |
| `relay.abyss-launcher.cloud.run:25570` (TCP) | `CLOSED/TIMEOUT` | **UNSUPPORTED** (Cloud Run wildcard IPv6 cannot relay raw TCP `:25569`/`:25570`) |
| `abyss-relay.fly.dev` (DNS) | `NO_DNS` | **NOT DEPLOYED** |

**Current Live Classification:** **`LOCAL ONLY`** *(+ manual Playit.gg / Tailscale / ZeroTier + DM Invite fallback)*.

---

## 2. What Was Missing & What We Built/Fixed Locally

| Area | Previously Missing / Broken | Fixed Locally in This Repo | Still Requires Deployment / External Repo |
| :--- | :--- | :--- | :--- |
| **Backend APIs** | Only markdown spec existed; no runnable handler for `/api/world-share/*` or `/api/party/*` | Implemented zero-dependency **`backend-world-share/`** (`token.mjs`, `stores.mjs`, `handler.mjs`, `server.mjs`, `world_share.test.mjs`) matching Go relay tokens byte-for-byte | Wire `createWorldShareHandler` into `https://abyss-launcher.cloud.run` with real auth + Supabase `service_role` store |
| **Supabase Schema** | Migration lacked `public.profiles(id)` FKs, `parties` tables, and friendship/block helper functions | Added additive **`supabase/migrations/20261227_phase34_parties_and_fks.sql`** aligned to verified `Abhayni/AbyssBackend` schema + `revoke execute` hardening (`BUG-6`) | Review & apply both migrations to production Supabase project |
| **Go TCP Relay TLS & Ops** | No zero-downtime cert reload; `fly.toml` had no real TLS provisioning; admin route shared public port | Added **`certReloader`** (mtime auto-reload every 5m) in `relay-server/main.go`, `RELAY_ADMIN_ADDR`, non-blocking per-guest buffered queue (`BUG-5`), `/kick/<guestUid>` (`BUG-4`), plus **`relay-server/deploy/`** (`docker-compose.yml`, `Caddyfile`, `abyss-relay.service`, `.env.relay.example`) | Provision VPS/Fly.io + DNS + Let's Encrypt TLS + secrets |
| **Mod Hosting & Join** | `Y`-key/popup ignored relay invites; single-accept guest proxy broke reconnect; host didn't reopen tunnel on network switch; 4-click UX | Fixed `BUG-1`–`BUG-10` in `AbyssEssentialsClient`, `NotificationService`, `WorldInviteInbox`, `ServerJoinHelper`, `RelayConnectionProvider`, `AbyssConnectionManager`, `WorldHostingHelper`, `WorldHostingScreen`, `abyssPortalClient.js` | Live 2-device cross-network MC testing after deploy |
| **Android Launcher** | Separate repo (`Abhayni/AbyssLauncher`) not locally attached | Audited manifest (`INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `foregroundServiceType="specialUse"` already present) & documented plan in `docs/android-integration-plan.md` | Add Abyss Relay hosting foreground hook + `NetworkCallback` in `Abhayni/AbyssLauncher` |

---

## 3. Architecture Verification (No Supabase Packet Relay)

- **Supabase:** Auth, `profiles`, `friendships`, `user_blocks`, `world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events`, `parties`, `party_members`, `party_invites`. Zero gameplay bytes.
- **Dedicated Go TCP Relay (`relay-server/`):** Exclusively forwards Minecraft TCP packets over TLS (`:25569` host control mux, `:25570` guest gateway).
- **Secrets Hygiene:** Zero hardcoded secrets, zero client-bundled `service_role` keys, zero client-side signing secrets.
- **Safety Gate:** Zero production deploys, zero live DB changes, zero DNS edits, zero Git pushes performed.
