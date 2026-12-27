# Abyss Essentials — Phase 1 Security Audit

**Audit Date:** 2026-12-27  
**Scope:** `mods/abyss-essentials/` (38 main classes), `electron/main.cjs`, `electron/wardrobe-library.cjs`, `src/lib/abyssPortalClient.js`, `src/lib/abyssSupabase.js`, `relay-server/`, `backend-world-share/`, `supabase/migrations/`, and security gates for upcoming Phases 2–7.  
**Hard Rule:** Zero secrets, private keys, or real tokens appear in source code or this report.

---

## 1. Confirmed Security Findings (Prioritized)

| ID | Severity | Location | Finding | Recommended Fix (Phase 2) |
| --- | --- | --- | --- | --- |
| `SEC-01` | **High** | `mods/.../connection/RelayConnectionProvider.java:354-358` | **Missing TLS Hostname Verification.** `SSLSocketFactory.getDefault().createSocket()` followed by `connect()` and `startHandshake()` does **not** verify that the server certificate matches `credentials.relayHost()`. Any valid CA-signed cert for *any* domain would be accepted (MITM risk on public Wi-Fi). | Set `SSLParameters params = tls.getSSLParameters(); params.setEndpointIdentificationAlgorithm("HTTPS"); tls.setSSLParameters(params);` before `tls.startHandshake()`. Add unit test. |
| `DB-01` | **High** | `supabase/migrations/20261227_phase34_parties_and_fks.sql:93-102` | **Infinite Recursion in PostgreSQL RLS Policy.** `party_members_select_same_party` queries `public.party_members` inside its own `USING (EXISTS (SELECT 1 FROM public.party_members mine ...))`, causing PostgreSQL error `42P17` on authenticated reads. | Replace self-query with a `SECURITY DEFINER` helper `public.is_party_member(party_id uuid, uid uuid)` with `SET search_path = public` (revoked from `public`/`anon`). |
| `GPU-02` | **Medium** | `mods/.../ui/PlayerHeadRenderer.java:155,292-302` | **Unbounded GPU Texture Cache + Hash Collision Risk.** `evictOldest()` only removes failed entries (`textureId == null`), never loaded textures — potential memory exhaustion (DoS/OOM) when viewing many profiles. Uses `cacheKey.hashCode()` for `Identifier`. | Migrate to `TextureVault` with access-ordered LRU invoking `destroyTexture(id)` on eviction and SHA-256 hex prefix IDs. |
| `SEC-06` | **Medium** | `mods/.../world/WorldInviteInbox.java:84-85,345` | **Revoked ID Replay & Unbounded Set Growth.** `REVOKED_MESSAGE_IDS.clear()` wipes all 128 revoked IDs at capacity (allowing replay of previously revoked DM invites); `SEEN_MESSAGE_IDS` grows without bound across long sessions. | Use bounded FIFO/LRU `LinkedHashMap` sets (`MAX_REVOKED = 1024`, `MAX_SEEN = 2048`) evicting oldest entries instead of clearing all. |
| `GPU-01` | **Medium** | `mods/.../ui/ScreenshotManagerScreen.java:118` | **GPU Texture Leak on Non-`close()` Exit.** `textureCache.dispose(client)` only runs inside `close()`, not `removed()`. Navigating away via hotkey or disconnect leaves GPU textures allocated. | Override `removed()` to call `textureCache.dispose(client)`. |
| `VER-01` | **Medium** | `electron/main.cjs:948,1083` vs `public/assets/mods/` | **Unverified External JAR Download + Version Drift.** Launcher downloads `abyss-wardrobe-*-1.8.0.jar` from GitHub Releases without visible SHA-256 checksum verification, while repo bundles `1.2.1`. | Pin expected SHA-256 checksums for downloaded JARs and align bundled JAR versions. |
| `LIC-01` | **Medium** | Repo root & `mods/abyss-essentials/` | **Missing `LICENSE` file.** `fabric.mod.json` declares `GPL-3.0-or-later` and `package.json` declares `GPL-3.0`, but no `LICENSE` file exists on disk. | Add official GPLv3 `LICENSE` file before public release. |
| `IMG-01` | **Low** | `ScreenshotTextureCache.java:173`, `PlayerHeadRenderer.java:173` | **Missing Pre-Decode PNG Dimension Guard.** `NativeImage.read(...)` decodes full PNG bitmaps without checking IHDR width/height first (decompression bomb risk on crafted small PNGs with huge dimensions). | Call `ScreenshotStore.readPngDimensions` (or byte-array IHDR parser) and enforce max dimensions (e.g., `<= 8192×8192` screenshots, `<= 1024×1024` avatars) prior to `NativeImage.read`. |
| `DEAD-01` | **Low** | `mods/.../ui/PlainText.java` | **Unused Sanitization Helper.** `PlainText.fromUntrusted(...)` exists in `ui/` with **0 usages** across the codebase. Untrusted usernames/DM bodies go directly into `drawTextWithShadow` / `NotificationService.push`. | Wire `PlainText.fromUntrusted` (and strip `§` formatting / control chars where raw `String` is passed) across all social screens, toasts, pet names, and theme labels. |
| `AUTH-01` | **Low** | `mods/.../auth/PortalSession.java` | **No Client-Side Expiry Pre-Check.** `session.json` is written with `0600` mode in `electron/main.cjs:271` (good on Unix; note Windows ACLs depend on user profile folder), but mod detects expiry only after the first `HTTP 401`. Also `AccountSwitcherScreen.java:101` reads it from disk every frame (`PERF-01`). | Cache session in memory with short TTL and parse optional `expiresAt` field; keep strict `0600`/user-only ACLs. |
| `PRIV-01` | **Low** | `mods/.../world/WorldInviteInbox.java` | **DM World Invites Expose Addresses in Chat History.** Free-tunnel fallback mode transmits raw `playit/tailscale/LAN` addresses inside persistent DM messages. | Document clearly in UI (already warned for direct mode); prefer Relay mode once deployed. |
| `BE-01` | **Low** | `backend-world-share/handler.mjs`, `server.mjs` | **In-Memory Rate Limit Map & Unwired Reference Server.** `rateBuckets` is process-local (won't share limits across multiple instances) and `server.mjs` fails closed (`resolveUser: () => null`). | Wire real Portal JWT verification + shared rate-limit store (Redis/Postgres) + periodic stale-bucket pruning before production launch. |

---

## 2. Existing Positive Security Controls (Verified)

- **HTTPS Pinning & No Redirects:** `PortalApi.java` enforces `https://`, rejects `userInfo` in URLs, pins requests to `/api/` on the exact configured host, sets `Redirect.NEVER`, bounds timeouts (`10s`), and handles `401` expiry explicitly.
- **Zero-Credential Account Switcher:** `AccountStore.java` stores only offline profile metadata (`^[A-Za-z0-9_]{3,16}$`, max `24`, deterministic UUID). Boot-time Microsoft/launcher session stays in memory only.
- **Address Injection Defense:** `AddressValidator.java` passes all `28/28` tests rejecting schemes, traversal, shell metacharacters, control chars, em-dash spoofs, and invalid ports/octets.
- **Relay Token & Framing Security:** `relay-server/token.go` enforces `>= 32`-byte HMAC-SHA256 secret, single-use `jti` replay protection, role binding (`host`/`guest`), max lifetime (`10 min`), and `relay-server/main.go` fails closed without TLS unless `--dev-insecure-loopback` is passed. `framing.go` caps frames at `32 KiB`.
- **Screenshot Path Traversal Defense:** `ScreenshotStore.java` blocks `/`, `\`, `..`, `\0`, symlinks, hidden files, and Windows reserved device names (`CON`, `PRN`, `NUL`, `COM1–9`, `LPT1–9`).
- **Electron Launcher Hygiene:** `electron/main.cjs` validates instance IDs, blocks private/loopback/reserved IPs in `parseHttpsUrl`, sets `mode: 0o600` on `session.json`, and `src/lib/abyssSupabase.js` uses only client-safe publishable keys.
- **Zero Secrets in Repo:** Pattern scan confirmed no hardcoded private keys, passwords, or service-role secrets in source code.

---

## 3. Mandatory Security Gates for Future Phases (Phases 2–7)

1. **Blockbench `.geo.json` & `.animation.json` Parser:**
   - Reject files `> 256 KB` (model) / `> 128 KB` (animation), JSON nesting `> 12`, cyclic bone trees, depth `> 8`, bones/cubes exceeding active `PerformanceProfile` cap, `NaN`/`Infinity`, or coordinates `|c| > 256`.
   - **Strictly NO Molang / JavaScript / dynamic expression evaluation.**
2. **Remote Asset Loading (`TextureVault`):**
   - HTTPS-only, strict host allowlist, `Redirect.NEVER`, `512 KB` byte cap, **SHA-256 digest pinning**, PNG magic header + **IHDR dimension check prior to `NativeImage.read`**.
3. **Custom Theme JSON Importer:**
   - Max `32 KB`, strict `#RRGGBB`/`#AARRGGBB` regex validation, reject unknown keys, zero filesystem path references, minimum contrast warning.
4. **Multiplayer Visual Sync (`abyss_sync_v1`):**
   - Token-bound `from` UID enforced server-side; **zero arbitrary URLs** in packets (catalog IDs only).
   - `1,024 B` frame cap, monotonic `seq`, `±30s` timestamp skew check, per-UID token-bucket rate limits, bidirectional `user_blocks` enforcement (server + client), pet scale `[0.5, 1.5]` and animation speed `[0.5, 2.0]` clamping.
5. **Free-Tier & Privacy Guarantees:**
   - Zero telemetry trackers, zero ad SDKs, zero client-side payment gates. All player-facing features remain 100% free.
