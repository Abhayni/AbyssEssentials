# Abyss Essentials — Phase 8 Deployment Requirements

**Status:** Deployment Preparation Only — **DO NOT apply migrations or deploy to production without explicit approval.**

---

## 1. Required Environment Variables (Backend Server ONLY)

Never place any server secret or `service_role` key in client code, Fabric mod resources, or Git.

| Variable | Required | Purpose |
| --- | --- | --- |
| `SUPABASE_URL` | Yes | Project HTTPS URL (`https://<ref>.supabase.co`). |
| `SUPABASE_SERVICE_ROLE_KEY` | Yes (server-only) | Used by `createSupabaseRestClient(...)` / server auth middleware; **never** exposed to browsers or Java mod. |
| `RELAY_SIGNING_SECRET` | Yes (world hosting) | `>= 32` byte HMAC secret shared between Portal backend and Go `relay-server`. |
| `RELAY_ADMIN_SECRET` | Optional (kick/stop) | Bearer secret for Go relay admin listener. |
| `RELAY_PUBLIC_HOST`, `RELAY_HOST_PORT`, `RELAY_GUEST_PORT`, `RELAY_USE_TLS` | Yes (relay hosting) | TLS endpoint settings returned in world-share credentials. |
| `PORT` | Optional | HTTP listen port (default `8788`). |

---

## 2. Database Deployment Steps (Staging First!)

1. Take a Supabase backup/snapshot of staging/production before running migrations.
2. Apply existing migrations in order (if not already applied):
   - `supabase/migrations/20261227_phase33_world_hosting.sql`
   - `supabase/migrations/20261227_phase34_parties_and_fks.sql`
3. Apply Phase 8 migration:
   - `supabase/migrations/20261227_phase8_social_system.sql`
4. Run the rollback-wrapped RLS verification script on staging:
   - `psql "$STAGING_DB_URL" -v ON_ERROR_STOP=1 -f supabase/tests/phase8_rls_tests.sql`
   - Confirm notice: `ALL PHASE 8 RLS ALLOW & DENY ASSERTIONS PASSED`.
5. Schedule periodic cleanup (e.g., `pg_cron` every 5 minutes, running as `service_role`/postgres):
   - `SELECT public.cleanup_stale_social_state();`
   - `SELECT public.expire_stale_world_sessions();`

---

## 3. Backend Mounting & Realtime Proxy Configuration

- Mount `createSocialHandler({ store: supabaseSocialStore, resolveUser })` alongside `createWorldShareHandler(...)` in the Abyss Portal Express/Node server (`https://abyss-launcher.cloud.run`).
- Replace `createSocialMemoryStore` with a production Supabase-backed store implementing the same contract and invoking `accept_friend_request_atomic` / `cleanup_stale_social_state` RPCs.
- **SSE (`GET /api/realtime/stream`):**
  - Disable proxy response buffering (`X-Accel-Buffering: no`, `Cache-Control: no-cache, no-transform`).
  - Ensure load balancer / Cloud Run request timeout supports long-lived streams (or let clients reconnect seamlessly with `Last-Event-ID`).
  - For multi-instance horizontal scaling, back `realtimeHub.publish(...)` with Redis Pub/Sub or Supabase Realtime Broadcast so events reach subscribers connected to other instances.

---

## 4. Client Rollout & Backward Compatibility

- Mod artifact: `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` (`484K`, SHA-256 `21edab5bf29b2cf5fd8627dbd9d0d52a7b4817cb989f72a63b30413a377add86`).
- `AbyssFriendsScreen` gracefully falls back to `/api/launcher/messages` if `/api/messages/history` returns `404`/`405`/`501`, and `SocialRealtimeClient` enters `UNAVAILABLE` mode (using adaptive polling) if `/api/realtime/stream` is not yet deployed.
- **Before releasing publicly:** Complete live two-account E2E verification on staging, run `PHASE_7_QA_CHECKLIST.md` + `AbyssFriendsScreen` checks on Windows PC and Android Java launchers, and obtain explicit approval before any production push/migration/release.
