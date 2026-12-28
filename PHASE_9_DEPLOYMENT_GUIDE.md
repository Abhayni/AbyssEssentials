# PHASE 9 — DEPLOYMENT & OPERATIONS GUIDE

> **Production Safety:** Do NOT execute production database migrations, deploy production services, change DNS, rotate secrets, or create paid cloud resources without explicit owner approval.

---

## 1. Go TCP Relay (`relay-server/`)

### Build & Container
- Dockerfile: [`relay-server/Dockerfile`](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/Dockerfile) (non-root static Go 1.24 binary on Alpine 3.21).
- Fly.io template: [`relay-server/fly.toml`](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/fly.toml) (primary region `bom` / Mumbai, `256mb` VM).

### Required Secrets & Environment Variables
```text
RELAY_SIGNING_SECRET=<CSPRNG >= 32 bytes, shared ONLY with backend-world-share>
RELAY_ADMIN_SECRET=<CSPRNG >= 32 bytes, distinct from signing secret>
RELAY_TLS_CERT=/certs/fullchain.pem
RELAY_TLS_KEY=/certs/privkey.pem
RELAY_HOST_ADDR=:25569
RELAY_GUEST_ADDR=:25570
RELAY_HEALTH_ADDR=:8080
RELAY_ADMIN_ADDR=127.0.0.1:9090
RELAY_MAX_SESSIONS=100
RELAY_MAX_GUESTS_PER_SESSION=15
RELAY_DEFAULT_BYTES_PER_MIN=62914560
RELAY_SESSION_MAX_MINUTES=240
```

### Health & Readiness Checks
- Liveness: `GET http://host:8080/healthz` → HTTP `200`, JSON metrics.
- Readiness: `GET http://host:8080/readyz` → HTTP `200` (`ready: true`) or `503`.
- **Important:** Do NOT expose `RELAY_ADMIN_ADDR` (`:9090`) to the public internet; keep it on loopback or private Fly 6PN / VPC network.

---

## 2. Backend API (`backend-world-share/`)

Mount `createWorldShareHandler` (and Phase 8 `social-handler.mjs` + shared `realtimeHub`) behind your HTTPS Express server (`https://abyss-launcher.cloud.run`):

```text
RELAY_PUBLIC_HOST=relay.abyss-launcher.example
RELAY_HOST_PORT=25569
RELAY_GUEST_PORT=25570
RELAY_USE_TLS=true
RELAY_HEALTH_URL=https://relay.abyss-launcher.example
RELAY_ADMIN_URL=http://<private-relay-admin>:9090
RELAY_SIGNING_SECRET=<same >= 32-byte secret as Go relay>
RELAY_ADMIN_SECRET=<same >= 32-byte secret as Go relay>
RELAY_DEFAULT_BYTES_PER_MIN=62914560
```

**Required Before Production:**
1. Replace `createMemoryStore()` with a real Supabase `service_role` PostgreSQL adapter.
2. Replace `resolveUser: async () => null` with real Abyss/Supabase JWT authentication middleware.

---

## 3. Supabase Migrations (Staging First)

Apply in strict order against a **staging** project first:
1. `supabase/migrations/20261227_phase33_world_hosting.sql`
2. `supabase/migrations/20261227_phase34_parties_and_fks.sql`
3. `supabase/migrations/20261227_phase8_social_system.sql`
4. `supabase/migrations/2026122801_phase9_world_share.sql`
5. `supabase/migrations/2026122802_phase8_5_social_rpcs.sql`
6. `supabase/migrations/2026122803_phase9_1_world_share_rpcs.sql`

Then run rollback-wrapped verification scripts:
- `supabase/tests/phase8_rls_tests.sql`
- `supabase/tests/phase9_world_share_rls_tests.sql`

Schedule `public.expire_stale_world_share_resources()` via `pg_cron` (e.g., every 5 minutes) or backend sweeper.

---

## 4. Realistic Capacity & Cost Estimate

> Never assume unlimited free relay capacity.

- A single `256 MB` / `shared-cpu-1x` VM (e.g., Fly.io `bom`) comfortably handles ~10–30 concurrent small Minecraft survival worlds depending on chunk loading & player density.
- Default cap: `60 MB/min` per session (`1 MB/s`). A 4-player active session typically uses `100–600 KB/s` bidirectional bandwidth.
- Egress bandwidth is the primary scaling cost driver — monitor `bytesRelayed`, `activeSessions`, `activeGuests`, and `rateLimitedConns` via `/healthz`.
