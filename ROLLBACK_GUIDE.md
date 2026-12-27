# Abyss Essentials — Rollback Guide

Follow this guide immediately if production deployment introduces downtime, unexpected bandwidth spikes, auth errors, or broken multiplayer.

---

## 1. Instant Safe Fallback (Zero Client Downtime)
Because `WorldHostingScreen` automatically falls back to **Free Tunnel + DM Invite** mode whenever `/api/world-share/health` returns `relayAvailable: false` or `404`:
1. Set `RELAY_PUBLIC_HOST=""` (or unset `RELAY_SIGNING_SECRET`) on the Portal backend, **OR** stop the relay container:
   ```bash
   docker compose -f /opt/abyss-relay/deploy/docker-compose.yml stop abyss-relay
   ```
2. Verify `GET https://abyss-launcher.cloud.run/api/world-share/health` returns `{"ok":true,"relayAvailable":false}`.
3. Existing singleplayer, Friends, Chat, Cosmetics, and Free Tunnel + DM Invite continue working immediately with **zero** client update required.

## 2. Roll Back Backend Routes
1. Redeploy the previous revision of `https://abyss-launcher.cloud.run` (Cloud Run traffic shift back to the prior healthy revision takes `< 15s` and preserves existing `/api/launcher/*`, `/api/friends/*`, and `/api/messages/*` routes).
2. Confirm `GET /api/launcher/bootstrap` (unauth) returns `HTTP 401`.

## 3. Rotate Compromised Relay Secrets
If `RELAY_SIGNING_SECRET` or `RELAY_ADMIN_SECRET` is suspected leaked:
1. Generate new 48-byte secrets with `openssl rand -base64 48`.
2. Update relay env and restart `abyss-relay` (all active single-use tokens instantly become invalid).
3. Update matching env vars on the Portal backend.
4. No client mod rebuild is needed because clients never hold relay secrets.

## 4. Database Rollback (Non-Destructive First!)
The Phase 3.3 / 3.4 migrations are strictly **additive** — they do **not** alter existing `profiles`, `friendships`, `user_blocks`, `messages`, or `cosmetics` rows.
- **Preferred rollback:** Leave the empty/inactive `world_*` and `party*` tables in place (zero risk to existing app data!) and simply disable the backend routes.
- **Only if complete removal is explicitly approved after backup:** Drop tables in reverse FK order (`world_session_events`, `world_session_guests`, `world_invitations`, `world_sessions`, `party_invites`, `party_members`, `parties`) and drop helper functions (`expire_stale_world_sessions`, `are_abyss_friends`, `is_abyss_blocked`).

## 5. Mod JAR Rollback
Revert `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` to the previous release JAR from Git history (`git checkout <prev-commit> -- public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar`) and publish through the launcher channel.
