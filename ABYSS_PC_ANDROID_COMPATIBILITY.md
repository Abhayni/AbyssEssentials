# ABYSS PC & ANDROID COMPATIBILITY

**Date:** `2026-12-28` (UTC)  
**Access Note:** All 4 sibling repos were inspected **read-only via GitHub API (`gh api`)** — none are cloned locally in this VM, so external repo builds remain `BLOCKED`.

| Component | Test | Expected | Actual | Evidence | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `AbyssEssentials` Fabric Mod | `./gradlew test build --no-daemon` | `0` failures | `70/70` PASS (`1.394s`), Java 21 (`65`), `0` AWT/Swing | Gradle + JUnit XML | `PASS` |
| `electron/session-handoff.cjs` | `node --test electron/session-handoff.test.mjs` | `4/4` PASS | `4/4` PASS; `https://abyss-launcher.cloud.run` is live (`HTTP 200`); Supabase URL works via `configuredPortalUrl` | Node test + live `curl` | `PASS` |
| `integrations/millida-launcher/abyssWorldShareClient.ts` | Ticket helpers & `/signal*` deprecation | Aligned with `v0.4.1` | Added `listHostTickets`/`ackHostTicket`; `/signal*` marked `@deprecated` (`TS_OK`) | File check | `PASS` |
| `integrations/launcher-handoff/AbyssSessionHandoff.kt` | Contract check | HTTPS-only, `0600`, no passwords | Verified statically | File inspection | `PASS` |
| `Abhayni/AbyssLauncher-PC` | `gh api` audit + build | Uses `abyss-essentials` + `session-handoff` | **Not yet integrated:** still bundles `abyss-wardrobe-1.21.4-1.2.1.jar` & `DEFAULT_PORTAL_URL = 'https://abyss-launcher.cloud.run'`. Build not runnable locally. | `gh api` tree & file read | `BLOCKED` |
| `Abhayni/AbyssLauncher` (Zalith Android) | `gh api` audit + build | Uses `AbyssSessionHandoff.kt` + `abyss-essentials` | **Not yet integrated:** has `AbyssCrashFixer.kt`, `AbyssExtras.kt`, `AbyssLocalCosmeticsStore.kt`, `AbyssModToolkit.kt`, `abyss-wardrobe-1.21.4-1.7.0.jar`, and `Terracotta` (`libterracotta.so`). No `AbyssSessionHandoff.kt` yet. | `gh api` tree read | `BLOCKED` |
| `Abhayni/AbyssDesktop-Tauri` | `gh api` audit + build | Integrates `abyssWorldShareClient.ts` | **Not yet integrated:** has `abyssClient.ts`, `abyssSupabase.ts`, `AbyssHub.tsx`, `abyss_sync.rs`; no `world-share` client yet. | `gh api` tree read | `BLOCKED` |
| `Abhayni/AbyssMobile-Compose` | `gh api` audit + build | Integrates `world-share` + `AbyssSessionHandoff` | **Not yet integrated:** has `AbyssApiClient.kt`, `AbyssSupabaseClient.kt` (enforces `https://`), `AbyssHubScreen.kt`; no `world-share` P2P ticket flow yet. | `gh api` tree read | `BLOCKED` |
| Physical PC & Android Devices | Live install, sign-in, join, Survival play | Working end-to-end | No physical devices in VM | Headless VM | `BLOCKED` |
