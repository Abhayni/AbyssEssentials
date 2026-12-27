# Abyss Essentials — Production Deployment Guide

> **Safety Rule:** Execute these steps **only after explicit approval**. Never paste secrets into chat, commits, or client builds.

---

## Step 1 — Prerequisites & Domain
1. Choose **one** relay hosting option (see cost breakdown in `ABYSS_PRODUCTION_DEPLOYMENT_REPORT.md`):
   - **Recommended (Predictable India/Global Bandwidth):** AWS Lightsail Ubuntu 24.04 VPS (`$5/mo` IPv4 bundle, 1 TB transfer; Mumbai `ap-south-1` region).
   - **Alternative:** Fly.io `bom` (`shared-cpu-1x / 256MB`, `~$2.19/mo` + regional egress).
2. Create DNS `A` (and optional `AAAA`) record: `relay.<your-domain>` → VPS public IP.
   - **Do NOT** use `*.cloud.run` for raw TCP `:25569` / `:25570`.
3. Open firewall ports on VPS:
   - `80/tcp`, `443/tcp` (Caddy / Let's Encrypt TLS & public `/healthz` only)
   - `25569/tcp` (Host Control Tunnel — TLS)
   - `25570/tcp` (Guest Gateway — TLS)
   - **Keep `9090/tcp` (Admin `/internal/*`) CLOSED to the public internet** (bind `127.0.0.1:9090` or private VPC/WireGuard).

## Step 2 — Generate Strong Server-Side Secrets
Run locally on your admin shell (never commit outputs):
```bash
openssl rand -base64 48   # RELAY_SIGNING_SECRET (>= 32 bytes)
openssl rand -base64 48   # RELAY_ADMIN_SECRET   (>= 32 bytes)
```

## Step 3 — Deploy Dedicated Go TCP Relay (`relay-server/`)
### Option A — Docker Compose + Caddy (Recommended for Lightsail/VPS)
1. Copy `relay-server/` to `/opt/abyss-relay`.
2. Copy `/opt/abyss-relay/deploy/.env.relay.example` → `/opt/abyss-relay/deploy/.env.relay` (`chmod 600`), filling in `RELAY_DOMAIN`, `RELAY_SIGNING_SECRET`, and `RELAY_ADMIN_SECRET`.
3. Provision Let's Encrypt certs into `/opt/abyss-relay/deploy/certs/{fullchain.pem,privkey.pem}` readable by UID `100` (`abyss` user in container) — e.g. via `certbot` deploy hook:
   ```bash
   cp /etc/letsencrypt/live/relay.<your-domain>/fullchain.pem /opt/abyss-relay/deploy/certs/fullchain.pem
   cp /etc/letsencrypt/live/relay.<your-domain>/privkey.pem /opt/abyss-relay/deploy/certs/privkey.pem
   chown 100:101 /opt/abyss-relay/deploy/certs/*.pem && chmod 640 /opt/abyss-relay/deploy/certs/*.pem
   ```
   *(The Go relay auto-reloads renewed certs every 5 minutes without dropping active players.)*
4. Start:
   ```bash
   docker compose -f /opt/abyss-relay/deploy/docker-compose.yml up -d --build
   ```
5. Verify:
   ```bash
   curl -fsS https://relay.<your-domain>/healthz
   ```
   Expected: `{"activeGuests":0,"activeSessions":0,"bytesRelayed":0,"status":"ok","uptimeSeconds":...}`.

### Option B — Fly.io (`bom` Mumbai)
1. Mount a TLS certificate volume or deploy with TLS termination and set secrets via `fly secrets set RELAY_SIGNING_SECRET=... RELAY_ADMIN_SECRET=... RELAY_TLS_CERT=... RELAY_TLS_KEY=...`.
2. Deploy with `fly deploy` using `relay-server/fly.toml`.

## Step 4 — Apply Additive Supabase Migrations (Review First!)
Take a manual database backup/snapshot in the Supabase dashboard first, then run in order:
1. `supabase/migrations/20261227_phase33_world_hosting.sql`
2. `supabase/migrations/20261227_phase34_parties_and_fks.sql`

Both migrations are **non-destructive** (`CREATE TABLE IF NOT EXISTS`, `CREATE INDEX IF NOT EXISTS`, RLS enabled, client writes revoked, `service_role`-only cleanup function).
Optional: Schedule `select public.expire_stale_world_sessions();` every 1 minute via `pg_cron` or backend cron.

## Step 5 — Mount Backend APIs on `https://abyss-launcher.cloud.run`
1. Copy `backend-world-share/{token.mjs,stores.mjs,handler.mjs}` into the deployed portal backend service.
2. Replace `createMemoryStore()` with a **Supabase `service_role` store** implementing the exact methods in `stores.mjs` (never use `MemoryStore` in production).
3. Pass the existing portal auth verifier as `resolveUser(req)`.
4. Configure server-side env vars:
   - `RELAY_PUBLIC_HOST=relay.<your-domain>`
   - `RELAY_HOST_PORT=25569`
   - `RELAY_GUEST_PORT=25570`
   - `RELAY_USE_TLS=true`
   - `RELAY_HEALTH_URL=https://relay.<your-domain>`
   - `RELAY_ADMIN_URL=http://<PRIVATE_ADMIN_ENDPOINT>:9090` (VPC / WireGuard / loopback ONLY)
   - `RELAY_SIGNING_SECRET=<same as relay>`
   - `RELAY_ADMIN_SECRET=<same as relay>`
5. Verify live routes:
   - `GET https://abyss-launcher.cloud.run/api/world-share/health` → `HTTP 200` with `"relayAvailable": true`
   - `GET https://abyss-launcher.cloud.run/api/world-share` (unauth) → `HTTP 401`
   - `GET https://abyss-launcher.cloud.run/api/party` (unauth) → `HTTP 401`

## Step 6 — Distribute Mod & Run Real Cross-Network Verification
1. Publish `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` (`194 KB`) via your launcher auto-mod channel.
2. Run the full 2-device manual test matrix:
   - Same Wi-Fi (LAN)
   - Different Wi-Fi (Abyss Relay)
   - Home Wi-Fi ↔ Mobile data
   - Windows → Windows & Windows → Android
   - Host close/disconnect, guest kick, expired/revoked invite, player cap (`8`), public Wi-Fi neighbor block (`relayOnlyMode`)
3. Only **after** live cross-network tests pass should you change classification from `LOCAL ONLY` → `GLOBAL WITH RELAY`.
