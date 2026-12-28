# PHASE 9.2 — WORLD SHARE E2E REPORT (HOSTED STAGING)

**Hosted Supabase Staging World Share E2E:** `BLOCKED` (no staging credentials, staging test accounts, or deployed staging relay available in VM).

| Flow | Hosted Staging | Local Docker Postgres 16 + Go Relay (Ph 9.1) | Local Memory Store (Fresh This Turn) |
| :--- | :--- | :--- | :--- |
| Host: auth → create → register → allocate → settings → invite → revoke → stop | `BLOCKED` | `PASSED` | `PASSED` |
| Guest: auth → receive → accept → join-auth → consume ticket → members → disconnect | `BLOCKED` | `PASSED` | `PASSED` |
| Reject expired / revoked / reused ticket / blocked / full / unauthorized / terminated | `BLOCKED` | `PASSED` | `PASSED` |
| Simultaneous double join-ticket race (`[200, 409]`) | `BLOCKED` | `PASSED` | `NOT_RUN` |
| Restart persistence (`world_sessions`, `relay_allocations`, guests) | `BLOCKED` | `PASSED` | `NOT_RUN` |
| DB timeout (`504`) / unavailable (`503`) / fail-closed staging mode | `BLOCKED` | `PASSED` | `NOT_RUN` |
| Cross-network PC / Android multiplayer | `BLOCKED` | `NOT_RUN` | `NOT_RUN` |
