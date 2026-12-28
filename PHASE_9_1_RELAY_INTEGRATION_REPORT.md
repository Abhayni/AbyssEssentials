# PHASE 9.1 — RELAY INTEGRATION REPORT

**Relay Tested:** Rebuilt `/tmp/abyss-relay` (Go `1.24`, protocol `v1`, `go test -race -v ./...` → **9/9 top-level + 5 subtests PASSED**).

## 1. End-to-End Integration Verified (`world_share_supabase.test.mjs`)

1. Host authenticated with HS256 JWT calls `POST /api/world-share/create`.
2. Backend executes `create_world_session_atomic` on real `postgres:16-alpine` (creates `world_sessions`, `relay_allocations`, `world_session_events`) and signs a short-lived HMAC-SHA256 `hostToken`.
3. Host connects to `/tmp/abyss-relay` using v1 JSON `HOST_REGISTER` → receives `HOST_REGISTERED`.
4. Host calls `POST /api/world-share/stop` → backend executes `terminate_world_session_atomic` (marks session `'stopped'`, revokes pending invites & issued join tickets, closes allocation, emits `world_session_terminated` SSE) AND calls `POST /internal/sessions/{sid}/stop` on the Go relay admin listener.
5. Confirmed in Postgres: `world_sessions.status = 'stopped'`.

## 2. Guarantees Maintained
- Protocol v1 strict allow-list rejects arbitrary destination fields and unknown message types.
- `RELAY_SIGNING_SECRET` and `RELAY_ADMIN_SECRET` remain server-only; never returned to clients.
- Production cross-network NAT traversal & TLS deployment remain `BLOCKED` pending hosted staging relay deployment and real-device tests.
