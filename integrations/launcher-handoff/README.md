# Launcher → Minecraft Session Handoff Patch Guide

Both external launcher repositories need the `session.json` handoff so players who are already logged into the launcher do not get prompted to sign in again inside Minecraft.

**Contract read by `PortalSession.java`:**
`<gameDir>/abyss_essentials/session.json`
```json
{
  "portalUrl": "https://abyss-launcher.cloud.run",
  "token": "<issued bearer token>"
}
```
- **HTTPS only** (base-path prefixes like `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api` are supported).
- **Never store passwords** and **never print tokens** to logs.
- **Delete on game exit** (per-process `sessionFilePath`, never a shared global path).

---

## 1. `Abhayni/AbyssLauncher-PC` (Electron)
1. Copy `electron/session-handoff.cjs` and `electron/session-handoff.test.mjs` from this repo into `AbyssLauncher-PC/electron/`.
2. Copy the updated `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` (`SHA-256: c86483f3d6cb13a231cffe837c6caedbfe606108f1db24bb6843eb32a7df76cb`).
3. In `AbyssLauncher-PC/electron/main.cjs`:
   - Require `writeEssentialsSession` & `clearEssentialsSession` from `./session-handoff.cjs`.
   - Accept `portalSession` in `ipcMain.handle('game:launch', async (_e, { instance, account, settings, cosmeticsManifest, portalSession }) => ...)`.
   - Write `sessionFilePath = writeEssentialsSession(instRoot, targetPortalUrl, portalSession)` and log safe metadata only (`portal=...`, `tokenLen=...`).
   - Clear only that launch's `sessionFilePath` inside `launcher.on('close', ...)`.
   - In `installAbyssEssentials`, compare SHA-256 when `abyss-essentials-1.21.4-0.1.0.jar` already exists so older `240 KB` builds are replaced cleanly.
4. In `AbyssLauncher-PC/src/App.jsx`:
   - Pass `portalSession: { portalUrl: clientPortalUrl, token: portalToken }` when `getPortalToken()` is present and matches `configuredPortalUrl` (otherwise log a warning).
5. Verify locally:
   ```bash
   node --check electron/session-handoff.cjs
   node --check electron/main.cjs
   node --test electron/session-handoff.test.mjs
   ```

## 2. `Abhayni/AbyssLauncher` (Android / ZalithLauncher fork)
1. Copy `AbyssSessionHandoff.kt` from this directory into:
   `ZalithLauncher/src/main/java/com/movtery/zalithlauncher/game/abyss/AbyssSessionHandoff.kt`
2. Right before launching a Fabric `1.21.4` game process:
   ```kotlin
   AbyssSessionHandoff.writeSession(context, gameDir, AbyssSocialClient.token)
   ```
3. When the game process exits, call:
   ```kotlin
   AbyssSessionHandoff.clearSession(gameDir)
   ```
4. Bundle the updated `abyss-essentials-1.21.4-0.1.0.jar` (`SHA-256: c86483f3d6cb13a231cffe837c6caedbfe606108f1db24bb6843eb32a7df76cb`) into `assets/abyss_mods/` if shipping it with Android builds.

---

> **Note:** No commits or pushes were made to `Abhayni/AbyssLauncher-PC` or `Abhayni/AbyssLauncher` — apply & push after owner approval.
