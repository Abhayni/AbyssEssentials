# Abyss Essentials — Multiplayer Backend Gap Report

**Date:** `2026-12-28` (UTC)  
**Mode:** Read-Only Audit (no deployments, migrations, or pushes performed)

---

## 1. Live Route Comparison Matrix

| Route | Cloud Run (`abyss-launcher.cloud.run`) | Supabase Edge Fn (`abyss-api` `v0.2.0`) | Local `backend-world-share/handler.mjs` | `Abhayni/AbyssBackend` (`server.mjs`) |
| --- | --- | --- | --- | --- |
| `GET /api/health` | **`200`** (`abyss-portal`) | **`200`** (`abyss-social-api` `v0.2.0`) | — | `/api/v1/health` (different path) |
| `POST /api/launcher/login` | Exists (`GET` → `404 Cannot GET`) | Exists (`GET` → `401` pre-route auth check) | — | `/api/v1/auth/login` (different path) |
| `GET /api/launcher/bootstrap` | **`401`** (missing Bearer) | **`401`** (Supabase JWT check) | — | Missing |
| `GET /api/friends/search` | **`401`** (missing Bearer) | Exists (line 171) | — | `/api/v1/friends/search` |
| `POST /api/friends/request` / `respond` / `remove` | Presumed present (not POST-probed) | Exists (lines 185–219) | — | `/api/v1/friends/*` |
| `GET /api/launcher/messages`, `POST /api/messages/*` | `GET /api/messages/send` → `404` (POST-only) | Exists (lines 221–239) | — | `/api/v1/messages/*` |
| `GET /api/world-share/health` | **`404 Cannot GET`** | **Missing** (returns `401` pre-auth, then `404` line 245) | **Implemented** (line 256) | **Missing** |
| `GET /api/world-share` | **`404 Cannot GET`** | **Missing** | **Implemented** (line 284) | **Missing** |
| `POST /api/world-share/create` | **`404 Cannot GET`** | **Missing** | **Implemented** (line 289) | **Missing** |
| `POST /api/world-share/heartbeat` | Missing | **Missing** | **Implemented** (line 324) | **Missing** |
| `POST /api/world-share/refresh-host-token` | Missing | **Missing** | **Implemented** (line 339) | **Missing** |
| `POST /api/world-share/invite` | **`404 Cannot GET`** | **Missing** | **Implemented** (line 369) | **Missing** |
| `POST /api/world-share/revoke` / `pause` / `respond` | Missing | **Missing** | **Implemented** (lines 414–440) | **Missing** |
| `POST /api/world-share/join` | **`404 Cannot GET`** | **Missing** | **Implemented** (line 468) | **Missing** |
| `POST /api/world-share/kick` / `stop` | Missing | **Missing** | **Implemented** (lines 565–583) | **Missing** |
| `GET/POST /api/world-share/signal{,/candidates,/state}` | **`404 Cannot GET`** | **Missing** | **Implemented** (lines 601–658) | **Missing** |
| `GET /api/world-share/events` (SSE) | **`404 Cannot GET`** | **Missing** | **Implemented** (line 279) | **Missing** |
| `GET /api/party` | **`404 Cannot GET`** | **Missing** | **Implemented** (line 678) | **Missing** |
| `POST /api/party/{create,invite,respond,leave,disband,kick,promote}` | Missing | **Missing** | **Implemented** (lines 683–793) | **Missing** |

---

## 2. Why Live Endpoints Return `404`
1. **Routes are genuinely absent on BOTH live backends** — verified by live HTTP probes on `abyss-launcher.cloud.run` (Express default HTML `Cannot GET ...`) AND by direct source inspection of Supabase Edge Function `abyss-api` (`index.ts`, `v0.2.0`, 18,880 chars — zero references to `world-share` or `party`).
2. **Backend implementation is NOT missing in this repo** — `backend-world-share/handler.mjs` + `supabase-store.mjs` + `supabase-auth.mjs` implement all **15** `/api/world-share/*` routes and **8** `/api/party/*` routes (`9/9` automated Node tests PASS against `relay-server/`).
3. **Deployment is outdated / fragmented** — the Cloud Run `abyss-portal` source lives in an **unknown, inaccessible GCP project** (not `gen-lang-client-0012155079`). Neither `abyss-portal` nor `abyss-api` has mounted `backend-world-share/handler.mjs`.
4. **Go TCP relay is NOT deployed** — `relay.abyss-launcher.cloud.run` resolves to Google Cloud Run's `.cloud.run` wildcard IPs (`34.143.72.2`–`79.2`), which cannot carry raw Minecraft TCP traffic.

---

## 3. API Contract Compatibility Check

| Client | Base URL Default | Auth Header | Compatible with `abyss-api`? | Compatible with `handler.mjs`? |
| --- | --- | --- | --- | --- |
| **PC Launcher (`AbyssLauncher-PC`)** | `https://abyss-launcher.cloud.run` | `Bearer <portalToken>` | Partial (different token issuer) | Needs shared auth secret/JWT |
| **Android Launcher (`AbyssLauncher`)** | `https://abyss-launcher.cloud.run` | `Bearer <portalToken>` | Partial (different token issuer) | Needs shared auth secret/JWT |
| **Fabric Mod (`mods/abyss-essentials`)** | `https://abyss-launcher.cloud.run` | `Bearer <token>` | Yes (with Session Token tab + base-path URL) | **Yes** (`/api/world-share/*`, `/api/party/*`) |
| **Tauri Desktop (`AbyssDesktop-Tauri`)** | `http://127.0.0.1:8787` | `AbyssBackend` `/api/v1/*` | **NO** | **NO** (different route schema) |
| **Mobile Compose (`AbyssMobile-Compose`)** | `http://10.0.2.2:8787` | `AbyssBackend` `/api/v1/*` | **NO** | **NO** (different route schema) |

---

## 4. Non-Destructive Deployment Plan (Requires Approval Before Executing)
1. **Locate Cloud Run owner project** for `abyss-launcher.cloud.run` (or decide to consolidate all APIs onto Supabase `pxevwfkhrlesfsllsoqm`).
2. **Mount `backend-world-share/handler.mjs`** onto the chosen HTTP backend using existing Supabase tables in `pxevwfkhrlesfsllsoqm` (`14/14` RLS-enabled, `0` security lints — **no destructive migrations needed**).
3. **Configure secrets via host secret manager** (never in Git/client): `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, `RELAY_SIGNING_SECRET`, `RELAY_HOST`, `RELAY_HOST_PORT`, `RELAY_GUEST_PORT`.
4. **Provision one persistent TCP host for `relay-server/`** (e.g., Oracle Always Free ARM VM or approved Mumbai VPS — **not** Cloud Run) with valid TLS certs on a real DNS record and private admin port (`127.0.0.1:9090` / private VPC only).
5. **Re-run read-only route probes & end-to-end invite flow** across two independent networks (broadband + mobile hotspot) before declaring multiplayer live.

*(Remember: Supabase MUST NOT transport Minecraft gameplay packets — only auth, friends, invitations, metadata, and signaling.)*
