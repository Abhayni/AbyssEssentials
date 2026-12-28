# Abyss Essentials — Autonomous Infrastructure Inventory

**Generated:** 2026-12-28 (UTC)  
**Repository:** `/home/antigravity/Abhayni/AbyssEssentials` (`main` @ `6edff8b`)  
**Portal URL:** `https://abyss-launcher.cloud.run`  
**Secret Handling Policy:** Env vars checked via boolean presence only; zero secrets printed or committed.

---

## 1. Local Toolchain Discovery

| Tool | Status | Version / Path |
| --- | --- | --- |
| Docker | AVAILABLE | `29.10.0` (`/usr/bin/docker`), Ubuntu `24.04.5 LTS` |
| Docker Compose | AVAILABLE | `v5.8.0` |
| Node.js | AVAILABLE | `v22.23.5` (`/opt/nvm/current/bin/node`) |
| npm | AVAILABLE | `12.2.2` |
| Go | AVAILABLE | `go1.24.3 linux/amd64` (`/usr/local/go/bin/go`) |
| Java | AVAILABLE | OpenJDK `21.0.13.0.3` (`/usr/bin/java`) |
| javac | AVAILABLE | `21.0.13.0.3` |
| Gradle | AVAILABLE | `/usr/share/gradle/bin/gradle` + wrapper `./gradlew` |
| Git | AVAILABLE | `2.56.1` |
| curl | AVAILABLE | `8.5.0` |
| jq | AVAILABLE | `1.7` |
| gcloud | AVAILABLE | Google Cloud SDK `596.0.2` (signed in: `shalinin312@gmail.com`) |
| gh | AVAILABLE | `2.103.3` (signed in: `Abhayni`) |
| psql | MISSING | Will run PostgreSQL 17 client inside Docker container for DB verification |
| supabase CLI | MISSING | Using connected Supabase MCP directly |
| flyctl / fly | MISSING | Not installed; `FLY_API_TOKEN` unset |
| railway | MISSING | Not installed; `RAILWAY_TOKEN` unset |
| render | MISSING | Not installed |
| caddy | MISSING | Available via `caddy:2-alpine` Docker image |

---

## 2. Environment Variables (Boolean Check Only)

| Variable | Status |
| --- | --- |
| `CLOUDSDK_AUTH_ACCESS_TOKEN_FILE` | **SET** (pre-connected Google Cloud OAuth) |
| `SUPABASE_URL` | UNSET (discovered via MCP: `https://pxevwfkhrlesfsllsoqm.supabase.co`) |
| `SUPABASE_ANON_KEY` | UNSET |
| `SUPABASE_SERVICE_ROLE_KEY` | UNSET |
| `SUPABASE_JWT_SECRET` | UNSET |
| `SUPABASE_ACCESS_TOKEN` | UNSET (using MCP instead) |
| `DATABASE_URL` | UNSET |
| `FIREBASE_TOKEN` | UNSET |
| `GOOGLE_APPLICATION_CREDENTIALS` | UNSET |
| `FLY_API_TOKEN` | UNSET |
| `RAILWAY_TOKEN` | UNSET |
| `CLOUDFLARE_API_TOKEN` | UNSET (using MCP instead) |
| `RELAY_SIGNING_SECRET` | UNSET |
| `RELAY_ADMIN_TOKEN` | UNSET |

---

## 3. Connected Cloud & External Account Discovery

### 3.1 Supabase (`Abhayni's Org` — ID `llaqapodzwtepwqnlsiv`)
| Project Name | Ref | Region | Status | Postgres | Notes |
| --- | --- | --- | --- | --- | --- |
| **`AbyssEssentials`** | **`pxevwfkhrlesfsllsoqm`** | **`ap-south-1`** | **`ACTIVE_HEALTHY`** | **`17.12.0.012`** | **API URL:** `https://pxevwfkhrlesfsllsoqm.supabase.co`. Currently has 6 empty social tables (`0` rows) from `20261227083740_create_social_schema`, all RLS-enabled with 0 policies. |
| `devfolio` | `uvftbbuqlavhytqwtujd` | `ap-south-1` | `ACTIVE_HEALTHY` | `17.12.0.002` | Unrelated project — DO NOT TOUCH. |
| `MOD-VAULT` | `wegxeftmhraqlkcynius` | `ap-northeast-1` | `INACTIVE` | `17.11.0.019` | Unrelated — DO NOT TOUCH. |
| `Vault` | `kuimmnymuntkfxqxipxd` | `ap-southeast-2` | `INACTIVE` | `17.11.0.019` | Unrelated — DO NOT TOUCH. |

**Critical Schema Discovery:**  
`pxevwfkhrlesfsllsoqm` does **NOT** match `Abhayni/AbyssBackend`'s schema (`profiles`, `friendships.user_a/user_b`, `user_blocks`). Its live schema is:
- `public.users(id, email, abyss_id, username, username_key, created_at, mc_uuid, skin_url, invisible, share_server)`
- `public.friend_requests(id, from_uid, to_uid, status, created_at)`
- `public.friendships(user_low, user_high, created_at)`
- `public.presence(user_id, status, source, heartbeat_at, server_ip, mc_version)`
- `public.messages(id, from_uid, to_uid, body, created_at, read_at)`
- `public.notifications(id, user_id, kind, title, body, created_at, read_at)`

No `Phase 8`, `Phase 8.5`, `Phase 9`, `Phase 9.1`, or `Phase 9.2.1` SQL migrations exist in `AbyssEssentials` or `AbyssBackend`.

### 3.2 Google Cloud (`shalinin312@gmail.com`)
- Accessible project(s): `gen-lang-client-0012155079` (`Default Gemini Project`, ACTIVE).
- The GCP project hosting `https://abyss-launcher.cloud.run` is **NOT** visible to this credential.
- **Note:** Cloud Run supports HTTP/HTTPS/HTTP2/gRPC only — NOT arbitrary raw TCP Minecraft relay ports (`25569`/`25570`).

### 3.3 Cloudflare (`abhayn20234@gmail.com` — Account `e4c222a5f0055147b8c1e12d2c3f564c`)
- **Zones / Domains:** `[]` (ZERO domains configured).
- Workers/HTTP-only cannot host arbitrary persistent raw TCP Minecraft relays (Spectrum requires Enterprise).

### 3.4 Live Portal Probe (`https://abyss-launcher.cloud.run`)
- `GET /` → **`HTTP 200`**
- `GET /api/world-share/health` → **`HTTP 404`**
- `GET /api/party` → **`HTTP 404`**

### 3.5 External GitHub Repositories
| Repository | Access | Tech Stack | Relevance |
| --- | --- | --- | --- |
| `Abhayni/AbyssEssentials` | READ/WRITE | Electron/React + Fabric 1.21.4 + Go relay + Node backend | Primary workspace |
| `Abhayni/AbyssBackend` | READ (`public`) | Node.js `>=20` + Supabase Edge Functions | Reference backend (`profiles` schema differs from `pxevwfkhrlesfsllsoqm`) |
| `millida/launcher` | READ-ONLY (`push: false`) | Tauri 2 + Rust + React (`commands/hosting.rs`, `party_voice.rs`, `realtime_core.rs`) | External launcher target; cannot push directly |
