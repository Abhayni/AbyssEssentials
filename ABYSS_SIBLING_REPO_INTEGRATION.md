# Abyss Essentials — Sibling Repository Integration Report

**Date:** `2026-12-28` (UTC)  
**Rule Followed:** All 4 sibling repositories are cloned under `/home/antigravity/Abhayni/` and modified locally **without pushing or committing**.

| Repository | Integration Applied (Uncommitted Locally) | Build / Test Command | Result | Status |
| :--- | :--- | :--- | :--- | :--- |
| `Abhayni/AbyssLauncher-PC` | Added `electron/session-handoff.cjs` + `.test.mjs`; wired `writeEssentialsSession` / `clearEssentialsSession` into `electron/main.cjs` | `node --check`, `node --test electron/session-handoff.test.mjs`, `npm ci && npm run build` | `4/4` tests PASS (`69.7ms`), Vite build PASS (`9.05s`) | **PASS** |
| `Abhayni/AbyssDesktop-Tauri` | Added `src/lib/abyssWorldShareClient.ts` (v0.4.1 ticket flow, `/signal*` deprecated) | `bun install --frozen-lockfile && bun run typecheck`, `vite build`, `check-frontend-gate.mjs`, `check-startup-budget.mjs` | `tsc` PASS (`0` errors), Vite PASS (`3.12s`), frontend gate PASS; `check-startup-budget.mjs` **FAILED** on pre-existing excess (`888 KB > 857 KB` JS, `417 KB > 414 KB` CSS — unrelated to our unimported file) | **FAIL (pre-existing budget)** |
| `Abhayni/AbyssLauncher` (Zalith Android) | Added `ZalithLauncher/src/main/java/com/movtery/zalithlauncher/game/abyss/AbyssSessionHandoff.kt` | Full Android Gradle build | Not executed (avoiding rate-limit cascade after Maven Central `429`) | **NOT TESTED** |
| `Abhayni/AbyssMobile-Compose` | Added pure-JVM `core/src/main/kotlin/net/millida/launcher/core/abyss/{AbyssSessionHandoff.kt,AbyssWorldShareClient.kt}` + `core/src/test/kotlin/net/millida/launcher/core/AbyssSessionHandoffTest.kt` | `./gradlew :core:test --no-daemon` (`task-1314`) | Exited `1` after `3m 34s`: **Maven Central HTTP `429 Too Many Requests`** fetching transitive AGP/bundletool POMs (`error_prone_annotations`, `dagger`, `jose4j`, `slf4j-api`, `jdom2`, `commons-codec`, `javawriter`, `jsr305`) — zero Kotlin compile errors | **BLOCKED (Maven 429)** |

## Notes

- No sibling repo was committed, pushed, or altered beyond the scoped Abyss Essentials handoff/client files.
- `AbyssDesktop-Tauri`'s startup budget failure existed prior to adding our unimported `abyssWorldShareClient.ts` file; budget limits were **NOT** weakened.
- `AbyssMobile-Compose` `:core:test` should be re-run when Maven Central rate limiting clears (or with a local Gradle cache/mirror).
