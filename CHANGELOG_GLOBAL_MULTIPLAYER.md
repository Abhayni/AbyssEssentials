# Changelog — Abyss Essentials Global Multiplayer Implementation

## Phase 1 — Critical Fixes (`BUG-1` through `BUG-10`) — 2026-12-27

**Status:** Implemented & Automated-Test Verified (**Code Ready for Phase 2/3 Deployment**).  
**Deployed Production Classification:** Still **`LOCAL ONLY`** until Phase 2 (relay deploy) and Phase 3 (backend `/api/world-share/*` deploy) complete and Phase 5 live tests pass.

### Fixed
- **BUG-1 — Actionable Relay Invite Popups & `Y`-Key Join:**
  - `WorldInviteInbox.java`: Added `RelayInvite` store, `updateRelayInvites`, `latestRelay`, `latestAny`, `totalCount`, and `removeRelayInvite` (with revocation memory).
  - `NotificationService.java`: Backend `worldInvites` now display the actionable bottom-right 15s popup with `[Y]` join hint and prune stale/revoked relay popups.
  - `AbyssEssentialsClient.java`: `Multiplayer → Friend Worlds (count)` uses `totalCount()`, and `Y` key calls `WorldHostingHelper.joinRelayInvite(...)` for relay invites.
- **BUG-2 — Guest Relay Probe Tolerance & Fresh-Token Reconnect:**
  - `RelayConnectionProvider.java`: `runGuestProxy()` skips zero-byte readiness probes before bridging the single-use upstream relay stream (backlog increased to `4`).
  - `ServerJoinHelper.java` + `WorldHostingHelper.java`: Added `joinRelayed(...)` and `setRelayReconnectHandler(...)` so **Reconnect** requests a fresh single-use `guestToken` via `/api/world-share/join` instead of dialing a dead `127.0.0.1:<port>`.
- **BUG-3 — Host Network-Change Recovery & Token Refresh:**
  - `WorldHostingApi.java` & `docs/phase-3.3-backend-api.md`: Added `POST /api/world-share/refresh-host-token`.
  - `RelayConnectionProvider.java` & `AbyssConnectionManager.java`: Added `intentionalStop` guard and `onUnexpectedDisconnect` callback.
  - `WorldHostingHelper.java` & `WorldHostingScreen.java`: Wired `attemptHostRelayRecovery(...)` with bounded backoff (3 attempts) on both network switch and unexpected relay disconnect.
- **BUG-4 — Single-Guest Kick & `guestUid → streamId` Mapping:**
  - `relay-server/relay.go`: Added `uidToStream` map and `POST /internal/sessions/<sid>/kick/<guestUid>` (admin-secret protected, sends `FRAME_KICK` to host and disconnects target guest only).
  - `WorldHostingHelper.java` & `WorldHostingScreen.java`: Added `kickGuestByName(...)` so kicking a relay guest disconnects them both locally and on the relay/backend.
- **BUG-5 — Eliminate Head-of-Line Blocking + Race-Free Guest Counter + Separate Admin Listener:**
  - `relay-server/relay.go` & `main.go`: Replaced blocking `gs.conn.Write` in `readHostLoop` with a bounded per-guest send channel (`64` chunks), dedicated writer goroutine with `5s` write deadline, non-blocking enqueue (drops stalled reader only), race-free `closeConn()` return value for `activeGuests`, and optional `RELAY_ADMIN_ADDR` to keep `/internal/*` off the public health listener.
  - `relay-server/fly.toml`: Documented `RELAY_ADMIN_ADDR` and honest TLS certificate provisioning requirement.
- **BUG-6 — Supabase `SECURITY DEFINER` Hardening:**
  - `supabase/migrations/20261227_phase33_world_hosting.sql`: Added `revoke execute on function public.expire_stale_world_sessions() from public, anon, authenticated;` and `grant execute ... to service_role;`.
- **BUG-7 — Safe Host Network Binding Guard:**
  - `WorldHostingHelper.java` & `WorldHostingScreen.java`: Added `relayOnlyMode` flag; when active, `ServerPlayConnectionEvents.JOIN` rejects direct non-loopback LAN connections from public Wi-Fi neighbors.
- **BUG-8 — Unified Host World Flow:**
  - `WorldHostingScreen.java`: Replaced separate `Open Local` step with unified `Host World → Confirm Host?`, which opens LAN and automatically starts Abyss Relay when available (falling back cleanly to Free Tunnel + DM mode when backend returns `404`/offline).
- **BUG-9 — Electron Portal Client Integration:**
  - `src/lib/abyssPortalClient.js`: Added HTTPS-pinned `worldShare` API methods (`getWorldShareHealth`, `getWorldShare`, `createWorldShare`, `heartbeatWorldShare`, `inviteToWorld`, `joinWorldInvite`, `respondWorldInvite`, `pauseWorldJoins`, `kickWorldGuest`, `stopWorldShare`).
- **BUG-10 — Android Integration Assessment:**
  - `docs/android-integration-plan.md`: Added concrete spec for the companion `Abhayni/AbyssLauncher` repo (foreground service, `NetworkCallback` handoff hook, battery guidance, and physical device checklist).

### Verification (Phase 1)
- Go Relay (`go test -race -v ./...`): **6/6 PASS** (`1.090s`)
- Fabric Mod (`./gradlew build --no-daemon`): **`BUILD SUCCESSFUL in 25s`** (`194 KB` JAR at `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar`)
- JUnit 5 Suite: **46/46 PASS** (`0` skipped, `0` failures, `0` errors) — includes live Java ↔ Go relay loopback test with zero-byte probe check
- JS Syntax (`node --check`): **`JS_SYNTAX_OK`**
