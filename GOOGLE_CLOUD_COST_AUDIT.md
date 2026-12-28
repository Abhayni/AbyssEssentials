# Abyss Essentials — Google Cloud Infrastructure & Cost Audit

**Audit Date:** `2026-12-28` (UTC)  
**Mode:** Strictly Read-Only (zero code, config, database, deployment, or billing changes made)  
**Audited GCP Account:** `shalinin312@gmail.com`  
**Audited Workspace:** `/home/antigravity/Abhayni/AbyssEssentials` (`Abhayni/AbyssEssentials`)

---

## Executive Summary

| Question | Finding | Current Cost | Status / Confidence |
| --- | --- | --- | --- |
| **Visible GCP Project (`shalinin312@gmail.com`)** | `gen-lang-client-0012155079` (*Default Gemini Project*, `#753585550277`) | **`$0` (Unbilled)** — `billingEnabled: false`, `0` billing accounts | **VERIFIED** |
| **Live Portal (`https://abyss-launcher.cloud.run`)** | **Google Cloud Run** (`server: Google Frontend`, `x-cloud-trace-context`, Express) — hosted in a **different GCP project** NOT visible to `shalinin312@gmail.com` | **UNKNOWN** (depends on owning project's tier/billing) | **VERIFIED HOST / UNKNOWN PROJECT & BILLING** |
| **Primary Database** | **Supabase PostgreSQL 17.12** (`pxevwfkhrlesfsllsoqm`, `ap-south-1` Mumbai, `12 MB`) | **`$0 / mo`** (`tier_free`) | **VERIFIED** |
| **File Storage** | **Supabase Storage** bucket `abyss-site` (`3` files, `170,829` bytes / `~167 KB`); **0** GCS buckets in `gen-lang-client-0012155079` | **`$0 / mo`** (`tier_free`) | **VERIFIED** |
| **Domain & DNS** | Free **`.cloud.run`** subdomain (`abyss-launcher.cloud.run`) + free **`*.supabase.co`** subdomain | **`$0 / mo`** (no paid registrar found) | **VERIFIED** |
| **TCP Multiplayer Relay (`relay-server/`)** | **Not deployed.** `relay.abyss-launcher.cloud.run` resolves to `.cloud.run` wildcard IPs (not a TCP relay). `relay-server/fly.toml` is a local template only. | **`$0 / mo`** (inactive) | **VERIFIED** |
| **Unified Backend Across Apps?** | **Partially.** `AbyssLauncher-PC`, `AbyssLauncher` (Android), and `abyss-essentials` mod share `abyss-launcher.cloud.run`, while `AbyssDesktop-Tauri` / `AbyssMobile-Compose` default to local `AbyssBackend` (`:8787`), and `/api/world-share/*` + `/api/party` return **`404`** on the live portal. | — | **VERIFIED** |

> **Important Discovery:** `https://abyss-launcher.cloud.run` **is** running on Google Cloud Run, **but** `run.googleapis.com` is **disabled** in the only project visible to `shalinin312@gmail.com` (`gen-lang-client-0012155079`). Therefore, the portal lives inside **another GCP project** (for example, a different Google account or an isolated managed/Starter Tier project), so its exact project ID, region, CPU/RAM/scaling, logs, and billing configuration are **`UNKNOWN`** from this session.

---

## 1. Backend Hosting

| Component / Service | Provider | Exact Identifier / Config | Live Status | Free-Tier Eligible? | Monthly Cost |
| --- | --- | --- | --- | --- | --- |
| **Abyss Accounts Portal** | **Google Cloud Run** (inferred from `server: Google Frontend`, `x-cloud-trace-context`, `.cloud.run` IPs) | `https://abyss-launcher.cloud.run` (Express); GCP project ID, region, vCPU, RAM, `min-instances`: **`UNKNOWN`** | **LIVE** (`GET /api/health` → `200`, `GET /api/launcher/bootstrap` → `401`, `/api/world-share/health` → `404`, `/api/party` → `404`) | **Yes** (within monthly Cloud Run free quota or Starter Tier limits) | **`UNKNOWN`** (project inaccessible) |
| **Social Edge API (`abyss-api`)** | **Supabase Edge Functions** | Project `pxevwfkhrlesfsllsoqm`, slug `abyss-api`, `v2`, `verify_jwt: false` | **LIVE** (`GET /functions/v1/abyss-api/api/health` → `200`) | **Yes** (`500,000` invocations/mo on Free Plan) | **`$0`** |
| **World-Share Backend (`backend-world-share/`)** | Local Node.js code (not deployed) | Expects `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `RELAY_*`; `docker-compose.local-staging.yml` for local testing | **NOT DEPLOYED** | N/A | **`$0`** |
| **Go TCP Relay (`relay-server/`)** | Template config for **Fly.io** (`relay-server/fly.toml`) | `app = "abyss-relay"`, `primary_region = "bom"` (Mumbai), `shared-cpu-1x`, `256mb`, `min_machines_running = 1` | **NOT DEPLOYED** | Fly.io has no unlimited always-on free TCP tier | **`$0` now** *(paid if deployed)* |
| **Google Compute Engine** | GCP (`compute.googleapis.com`) | Disabled in `gen-lang-client-0012155079`; external portal project: **`UNKNOWN`** | **DISABLED / UNKNOWN** | `e2-micro` US-only Always Free (billed account required) | **`$0`** (visible project) |
| **Google Cloud Functions** | GCP (`cloudfunctions.googleapis.com`) | Disabled in `gen-lang-client-0012155079`; external portal project: **`UNKNOWN`** | **DISABLED / UNKNOWN** | Shares Cloud Run / Functions free tier | **`$0`** (visible project) |
| **Google Gemini API (`generativelanguage.googleapis.com`)** | GCP (`gen-lang-client-0012155079`) | Enabled API; project unbilled | Enabled (no billing attached) | Free usage tier available (rate-limited) | **`$0`** |
| **Telemetry API (`telemetry.googleapis.com`)** | GCP (`gen-lang-client-0012155079`) | Enabled API; project unbilled | Enabled | Yes (free GCP telemetry) | **`$0`** |

---

## 2. Database

| Service | Used? | Exact Identifier / Config | Usage Measured | Free-Tier Quota | Monthly Cost |
| --- | --- | --- | --- | --- | --- |
| **Supabase PostgreSQL 17.12** | **YES (Primary)** | Org: `Abhayni's Org` (`llaqapodzwtepwqnlsiv`, plan: **`free` / `tier_free`**)<br>Project: `AbyssEssentials` (`pxevwfkhrlesfsllsoqm`, region `ap-south-1` Mumbai, `ACTIVE_HEALTHY`) | **`12 MB`** database size (`14` RLS-enabled tables) | `500 MB` DB, `500 MB` shared RAM, `50,000` MAUs, max **`2` active projects** | **`$0`** |
| **Other Supabase Projects in Org** | Separate projects | `devfolio` (`uvftbbuqlavhytqwtujd`, **`ACTIVE_HEALTHY`**), `MOD-VAULT` (`INACTIVE`), `Vault` (`INACTIVE`) | Uses **2 / 2** active Free-tier project slots | Max `2` active free projects | **`$0`** |
| **Google Cloud SQL** | **NO** (visible project) | `sqladmin.googleapis.com` **DISABLED** in `gen-lang-client-0012155079`; external portal project: **`UNKNOWN`** | None visible | No always-free tier (except limited Starter Tier allowance) | **`$0`** (visible project) |
| **Firebase / Cloud Firestore** | **NO** | No `firebase.json`, `.firebaserc`, `apphosting.yaml`, or `firebase-applet-config.json` in repo | None | Spark Free (1 GiB, daily read/write caps) | **`$0`** |

---

## 3. File Storage

| Service | Used? | Bucket / Config | Measured Usage | Free-Tier Quota | Monthly Cost |
| --- | --- | --- | --- | --- | --- |
| **Supabase Storage** | **YES** | Bucket `abyss-site` (`public: true`, `file_size_limit: null`, MIME: `html/css/js`) | **`3` objects**, **`170,829` bytes (`~167 KB`)**: `index.html`, `assets/index-Js-K-0Ww.css`, `assets/index-B8JGMOUB.js` | `1 GB` storage, `5 GB` uncached + `5 GB` cached egress/mo (org-wide) | **`$0`** |
| **Google Cloud Storage (GCS)** | **NO** (visible project) | `gcloud storage buckets list --project=gen-lang-client-0012155079` → **`[]`**; external portal project: **`UNKNOWN`** | `0` buckets visible | `5 GB-mo` Standard (`us-east1`/`us-west1`/`us-central1` only) | **`$0`** (visible project) |
| **Google Maven Central Mirror** | Build-time only | `mods/abyss-essentials/build.gradle`: `https://maven-central.storage-download.googleapis.com/maven2/` | Read-only public dependency download | Public free mirror | **`$0`** |
| **Cloudflare R2 / AWS S3** | **NO** | Not configured in repository | None | — | **`$0`** |

---

## 4. Domain and DNS

| Hostname | DNS Records Observed | Provider / Registrar | Paid or Free? | Recurring Charge | Notes |
| --- | --- | --- | --- | --- | --- |
| `abyss-launcher.cloud.run` | `34.143.72.2`–`34.143.79.2`, `2600:1900:4240:200::` etc. (Google Cloud Run Frontend) | **Google Cloud Run** `.cloud.run` subdomain | **FREE** | **`$0 / yr`** | Managed subdomain (no custom registrar detected) |
| `relay.abyss-launcher.cloud.run` | **Identical IP pool** (`34.143.72.2`–`34.143.79.2`, `2600:1900:4240:200::` etc.) | `.cloud.run` wildcard DNS | **FREE** (not a relay!) | **`$0 / yr`** | **Does NOT point to a Go TCP relay**; Cloud Run only serves HTTP/HTTPS/gRPC/WS, not raw Minecraft TCP |
| `pxevwfkhrlesfsllsoqm.supabase.co` | `104.18.38.10`, `172.64.149.246` (Cloudflare edge) | **Supabase** managed domain | **FREE** | **`$0 / yr`** | Auto-provisioned with Supabase project |
| Custom paid domain (`.com`/`.in`/`.net`) | None found in repo or accessible GCP project | None | N/A | **`$0`** | Cloud Domains offers no free tier (e.g., `.co.in` ~$11/yr, `.cloud` ~$20/yr) |

---

## 5. Google Cloud Billing & Free-Tier Eligibility

### Accessible GCP Project (`gen-lang-client-0012155079`)
- **Project Name / Number:** `Default Gemini Project` / `753585550277` (created `2026-03-12T16:44:21Z`)
- **Tier Classification:** Standard unbilled GCP project (effective tags = `[]`; **not** a Starter Tier project)
- **Billing Enabled:** **`false`** (`billingAccountName: ""`)
- **Accessible Billing Accounts:** **`[]`** (none visible to `shalinin312@gmail.com`)
- **Enabled APIs:** `generativelanguage.googleapis.com`, `telemetry.googleapis.com` only
- **Active Paid Resources Found:** **None (`0`)**

### Inaccessible External GCP Project (Hosting `abyss-launcher.cloud.run`)
- **Project ID / Owner Account:** **`UNKNOWN`**
- **Billing Enabled / Starter Tier Status:** **`UNKNOWN`**
- **Region / Min Instances / Egress / Logs:** **`UNKNOWN`**

### Applicable Official Free-Tier Quotas (for Reference)
| Service | Free-Tier Allowance (2026) | Billing Card Needed? |
| --- | --- | --- |
| **Google Cloud Run (Standard)** | Request-based: `180,000` vCPU-sec + `360,000` GiB-sec + `2M` requests/mo + `1 GB` NA egress (resets monthly per billing account) | Yes (unless on Starter Tier) |
| **Google Cloud Run (Starter Tier)** | No billing account required; fixed sandbox caps + free `.cloud.run` subdomain | **No** |
| **Supabase Free Plan (`tier_free`)** | `500 MB` DB, `1 GB` storage, `5 GB` uncached + `5 GB` cached egress, `50,000` MAUs, `500,000` Edge Function calls/mo, max `2` active projects | **No** |

---

## 6. Services That Could Generate Unexpected Charges

| Service | Trigger / Risk Scenario | Estimated Possible Monthly Cost | Risk Level |
| --- | --- | --- | --- |
| **Cloud Run (`abyss-launcher.cloud.run`)** *(if billed)* | `min-instances >= 1`, `instance-based` billing, traffic spikes, or heavy egress (especially outside North America) | `$0` (within free tier) → **`$9.86–$44.71+/mo`** if kept always on (1 vCPU, 512 MiB, Tier 1) | **MEDIUM (UNKNOWN — inspect owning project)** |
| **Fly.io Go Relay (`relay-server/fly.toml`)** *(if deployed)* | `min_machines_running = 1` + raw Minecraft TCP egress (India `bom` bandwidth adds up quickly if relay carries all gameplay instead of P2P) | **`~$2–$15+/mo`** depending on VM uptime & GB egress | **MEDIUM (currently `$0`, not deployed)** |
| **Cloud SQL / Compute Engine / GKE** *(if enabled later)* | Enabling paid APIs and provisioning managed SQL or always-on VMs outside `e2-micro` US free tier | **`$10–$50+/mo`** | **LOW (currently disabled)** |
| **Cloud Build / Artifact Registry** *(if deploying custom containers)* | Repeated Docker builds / storing old image revisions beyond free quota (`0.5 GB` storage) | **`$0–$5/mo`** | **LOW** |
| **Gemini API (`generativelanguage.googleapis.com`)** | Linking a billing account and exceeding Gemini Free usage tier | Variable pay-per-token | **LOW (currently unbilled)** |
| **Supabase Free → Pro Plan** | Exceeding `500 MB` DB, `1 GB` storage, `5 GB` egress, or needing >2 active projects / preventing 7-day inactivity pause | `$0` (Free pauses/caps) or **`$25/mo`** if upgraded to Pro | **LOW (currently `tier_free`, no auto-charge)** |
| **Paid Custom Domain / Cloud Domains** | Registering a domain (e.g., `.com` / `.cloud` / `.co.in`) | **`$10–$20+/yr`** | **LOW (not used)** |

---

## 7. Cross-Platform Backend Alignment (PC, Android, Mod, Multiplayer)

| Client / Repository | Default Backend URL | Optional Supabase Config? | Same Backend as Others? | Live Status |
| --- | --- | --- | --- | --- |
| **PC Launcher (`AbyssEssentials` / `AbyssLauncher-PC`, Electron)** | `https://abyss-launcher.cloud.run` (`src/lib/abyssPortalClient.js`) | Yes (`src/lib/abyssSupabase.js`); also legacy `abyssEcosystem.js` → `http://127.0.0.1:8787` | **Yes** (with Android & Mod) | Auth/health **LIVE**, `/api/world-share/*` & `/api/party` **`404`** |
| **Android Launcher (`Abhayni/AbyssLauncher`, Zalith fork)** | `https://abyss-launcher.cloud.run` (`AbyssLocalCosmeticsStore.DEFAULT_PORTAL_URL`) | Yes (`AbyssSupabaseClient.kt`) | **Yes** (with PC & Mod) | Same as above |
| **Minecraft Mod (`mods/abyss-essentials`, Fabric 1.21.4)** | `https://abyss-launcher.cloud.run` (`PortalSession.DEFAULT_PORTAL_URL`) | Yes — **Session Token** login supports `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api` | **Yes** (configurable) | Login UI built; `/api/world-share/*` **`404`** on Cloud Run |
| **Tauri Desktop (`Abhayni/AbyssDesktop-Tauri`)** | **`http://127.0.0.1:8787`** (`src/lib/abyssClient.ts` → `AbyssBackend`) | Yes (`src/lib/abyssSupabase.ts`) | **NO** (different default backend!) | Localhost only unless reconfigured |
| **Mobile Compose (`Abhayni/AbyssMobile-Compose`)** | **`http://10.0.2.2:8787`** (`AbyssApiClient.kt` → `AbyssBackend`) | Yes (`AbyssSupabaseClient.kt`) | **NO** (different default backend!) | Emulator localhost only unless reconfigured |
| **Multiplayer (`backend-world-share/` + `relay-server/`)** | Expects `SUPABASE_URL` (`pxevwfkhrlesfsllsoqm`) + Go TCP relay | Direct Supabase REST + JWT | **Schema aligned** with `pxevwfkhrlesfsllsoqm`, **not** wired into `abyss-launcher.cloud.run` | **NOT DEPLOYED** |

> **Bottom line:** PC Launcher (Electron), Android Launcher (`AbyssLauncher`), and the Minecraft Mod all point to **`https://abyss-launcher.cloud.run`**, whereas the live **`abyss-api`** Edge Function runs on **Supabase (`pxevwfkhrlesfsllsoqm`)** and **Tauri/Compose launchers** still default to local `AbyssBackend` (`:8787`). Multiplayer (`/api/world-share/*`, `/api/party`) is **not** live on `abyss-launcher.cloud.run`.

---

## 8. Zero-Cost Recommendations (No Changes Made)

1. **Identify the GCP project owning `abyss-launcher.cloud.run`:** Check your other Google account(s) in Google Cloud Console (or confirm if it's on a no-billing Starter Tier project) and verify `min-instances = 0` + request-based billing so it stays **`$0/mo`**.
2. **Keep Supabase on `tier_free` (`$0/mo`):** Current usage is only `12 MB / 500 MB` DB and `167 KB / 1 GB` storage. Because `devfolio` + `AbyssEssentials` already fill `2 / 2` active free projects, keep `MOD-VAULT` and `Vault` paused/inactive. Remember free projects pause after **7 days of inactivity**.
3. **Avoid deploying a paid TCP relay until needed:** Keep **P2P-first** (`p2p/`) as the default transport. When a fallback relay is required, test genuinely free options first (e.g., Oracle Cloud Always Free ARM VM if eligible, or self-hosted community host) before enabling Fly.io.
4. **Never rely on `.cloud.run` for raw TCP:** Cloud Run cannot carry raw Minecraft TCP (`:25565`) traffic.
5. **Unify backend URLs later:** Point `AbyssDesktop-Tauri`, `AbyssMobile-Compose`, PC Launcher, Android Launcher, and the Mod to the single backend hosting both auth and `/api/world-share/*` + `/api/party`.
6. **Set a `$1` Billing Budget Alert** on whichever GCP account owns `abyss-launcher.cloud.run` (if billed) to catch any unexpected spikes immediately.

---

## 9. Verification Commands Run (Read-Only)
- `gcloud projects list --limit=50 --format="json(...)" --quiet`
- `gcloud projects describe gen-lang-client-0012155079 --quiet`
- `gcloud resource-manager tags bindings list --parent="//cloudresourcemanager.googleapis.com/projects/gen-lang-client-0012155079" --effective --quiet`
- `gcloud services list --enabled --project=gen-lang-client-0012155079 --limit=500 --quiet`
- `gcloud billing projects describe gen-lang-client-0012155079 --quiet`
- `gcloud billing accounts list --limit=20 --quiet`
- `gcloud storage buckets list --project=gen-lang-client-0012155079 --limit=20 --quiet`
- `gcloud run services list / compute instances list / sql instances list / functions list` (all returned `SERVICE_DISABLED` on `gen-lang-client-0012155079`)
- Supabase MCP read-only: `list_projects`, `get_organization`, `list_edge_functions`, `execute_sql` on `storage.buckets`, `storage.objects`, `pg_database_size`
- `curl -I` / `GET` health probes & DNS lookup on `abyss-launcher.cloud.run`, `relay.abyss-launcher.cloud.run`, `pxevwfkhrlesfsllsoqm.supabase.co`
- `gh api` read-only inspection of `Abhayni/AbyssLauncher`, `Abhayni/AbyssLauncher-PC`, `Abhayni/AbyssBackend`, `Abhayni/AbyssDesktop-Tauri`, `Abhayni/AbyssMobile-Compose`
