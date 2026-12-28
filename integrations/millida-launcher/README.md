# Abyss Essentials ↔ `millida/launcher` Integration Adapter Contract

**External Repository:** `https://github.com/millida/launcher` (Tauri 2 + Rust + React)  
**Access Status:** **READ-ONLY (`push: false`)** — we cannot push directly to `millida/launcher`.  
**Integration Strategy:** Use `millida/launcher`'s existing Tauri command + SSE stream pattern (verified in `src-tauri/src/commands/hosting.rs`, `accounts.rs`, `party_voice.rs`, `realtime_core.rs`) without copying proprietary secrets or weakening TLS.

## Exact Tauri Commands to Add in a Fork of `millida/launcher`

1. `abyss_world_events_start(base_url)` — opens authenticated SSE stream `GET /api/world-share/events` using `engine::api_client()` + `secrets::get("abyss")`, emitting `abyss-world-event` to React (same generation-counter cancellation pattern as `host_console_start` in `src-tauri/src/commands/hosting.rs`).
2. `abyss_world_host_start(payload)` — `POST /api/world-share/create` → returns `{ session, relay: { host, hostPort, guestPort, useTls, hostToken } }` (writes short-lived token ONLY to in-memory mod IPC or `0600` session file; never logs it).
3. `abyss_world_invite(session_id, friend_uid)` — `POST /api/world-share/invite`.
4. `abyss_world_join(invite_id)` — `POST /api/world-share/join` → returns temporary single-use `guestToken` + public TLS relay host/port.
5. `abyss_world_kick(session_id, guest_uid)` — `POST /api/world-share/kick`.
6. `abyss_world_stop(session_id)` — `POST /api/world-share/stop`.
7. `abyss_party_action(path, body)` — proxies `/api/party{,/create,/invite,/respond,/leave,/disband,/kick,/promote}`.

## React Frontend Bridge (`abyssWorldShareClient.ts`)
See [abyssWorldShareClient.ts](file:///home/antigravity/Abhayni/AbyssEssentials/integrations/millida-launcher/abyssWorldShareClient.ts) for the ready-to-drop TypeScript contract matching both `backend-world-share/handler.mjs` and `mods/abyss-essentials`.

## Android Launcher Compatibility Note (`Abhayni/AbyssLauncher`)
On Android (`ZalithLauncher 2` engine), keep the same HTTPS REST + SSE contract over Android foreground-service lifecycle (`specialUse`), validating TLS certificates with the system trust store (never trust-all `X509TrustManager`), and pausing/resuming SSE across Wi-Fi ↔ mobile handoffs.
