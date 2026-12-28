# Abyss Essentials — Authentication Fix Plan

**Date:** `2026-12-28` (UTC)  
**Status:** Design & local artifacts prepared — **awaiting owner approval before pushing to GitHub or deploying**

---

## 1. Goals & Security Invariants
- Recognize existing PC & Android launcher login automatically (no second login in the normal flow).
- Keep the in-game `AbyssLoginScreen` fallback for standalone launches or expired sessions.
- **Never** pass auth tokens or secrets in JVM command-line arguments.
- **Never** log tokens or write passwords to disk.
- **Never** bypass authentication or trust client-supplied user IDs.
- Use one atomic, owner-only (`0600` POSIX) handoff file per instance:
  ```json
  // <gameDir>/abyss_essentials/session.json
  {
    "portalUrl": "https://abyss-launcher.cloud.run",
    "token": "<issued short-lived bearer token>"
  }
  ```

---

## 2. Step-by-Step Fix Plan

### A. PC Launcher (`Abhayni/AbyssLauncher-PC` — **Patch Ready Locally, Not Pushed**)
1. Copy `electron/session-handoff.cjs` and `electron/session-handoff.test.mjs` into `AbyssLauncher-PC/electron/`.
2. Update `electron/main.cjs` (`ipcMain.handle('game:launch', ...)`):
   - Accept `portalSession`.
   - Call `writeEssentialsSession(instRoot, targetPortalUrl, portalSession)`.
   - Log safe metadata only (`portal=...`, `tokenLen=...`), **never** the token value.
   - Delete only that launch's own `sessionFilePath` inside `launcher.on('close')`.
   - Update `installAbyssEssentials()` to compare SHA-256 and upgrade stale `abyss-essentials-1.21.4-0.1.0.jar` copies.
3. Update `src/App.jsx` (`handleLaunch`):
   - Normalize `essentialsPortalUrl`.
   - Pass `portalSession: { portalUrl, token }` when `getPortalToken()` exists and matches `configuredPortalUrl`.
   - Log a clear warning in Live Console when missing or mismatched.
4. Bundle the latest verified `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar`.

### B. Android Launcher (`Abhayni/AbyssLauncher` — **Patch Ready Locally, Not Pushed**)
1. Add [`integrations/launcher-handoff/AbyssSessionHandoff.kt`](file:///home/antigravity/Abhayni/AbyssEssentials/integrations/launcher-handoff/AbyssSessionHandoff.kt) to `ZalithLauncher/src/main/java/com/movtery/zalithlauncher/game/abyss/`.
2. Persist `AbyssSocialClient.token` securely (Android `EncryptedSharedPreferences` or existing keystore-backed store — do not store plaintext passwords) so token survives activity restarts.
3. Before starting a Fabric `1.21.4` launch, call `AbyssSessionHandoff.writeSession(context, gameDir, AbyssSocialClient.token)`.
4. On game exit, call `AbyssSessionHandoff.clearSession(gameDir)`.
5. Include `abyss-essentials-1.21.4-0.1.0.jar` in Android assets if bundled.

### C. Fabric Mod (`mods/abyss-essentials/` — **Implemented Locally, Unpushed**)
- `PortalSession.java`: supports HTTPS base-path prefixes, atomic read/write, `0600` perms, zero passwords.
- `AbyssLoginScreen.java` + `PortalAuthClient.java`: fallback in-game sign-in (ID/Password or Session Token mode) whenever `session.json` is absent or expired (`401`).
- **Recommended next improvement (after approval):**
  - Add token TTL / refresh endpoint support (if the backend issues refresh tokens) so long play sessions do not hit hard `401` expiry mid-game.
  - Link verified `mc_uuid` / `abyssId` consistently in backend `GET /api/launcher/bootstrap`.

### D. Single Canonical Auth Backend (Decision Required)
Pick **one** auth issuer for PC, Android, Mod, and Multiplayer:
- **Option 1 (Recommended, `$0` Supabase Free Tier):** Migrate portal auth to Supabase Auth JWTs on `pxevwfkhrlesfsllsoqm` (matching `abyss-api` and `backend-world-share/supabase-auth.mjs`).
- **Option 2 (Keep Cloud Run Portal):** Gain access to the GCP project owning `abyss-launcher.cloud.run`, inspect its token signing key/issuer, and mount `backend-world-share/handler.mjs` onto that same Express server so one token works for auth, friends, parties, and world-share.

---

## 3. Rollback Plan
- All launcher changes are strictly additive around `session.json` and preserve existing `abyss_wardrobe/` sync and offline launch.
- Rolling back simply omits `session.json` write (and users can still sign in manually via in-game `AbyssLoginScreen`).
