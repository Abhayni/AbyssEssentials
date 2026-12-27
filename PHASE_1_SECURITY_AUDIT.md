# Abyss Essentials — Phase 1 Security Audit

**Audit Date:** 2026-12-27  
**Scope:** Existing `mods/abyss-essentials/` (38 main classes), `relay-server/`, `backend-world-share/`, `supabase/migrations/`, plus security requirements for the upcoming 3D Cosmetics, Pets, Emotes, Theme Engine, and Multiplayer Visual Sync expansion.  
**Hard Rule:** No secrets, tokens, service-role keys, or private credentials appear in source code or client artifacts.

---

## 1. Existing Surface Security Audit

| Domain | Files Audited | Current Controls (Verified) | Gaps / Risks & Severity |
| --- | --- | --- | --- |
| **Authentication & Session** | `auth/PortalSession.java`, `api/PortalApi.java` | Requires `https://`, rejects `userInfo` in URL, caps token at `8,192` chars, handles `HTTP 401` expiry explicitly. | **Low:** `session.json` has no client-side `expiresAt` pre-check (discovers expiry on first `401`). **Low:** Ensure `session.json` file permissions stay owner-only (`0600`) when written by launcher. |
| **Account Switcher** | `accounts/AccountStore.java`, `mixin/MinecraftClientAccessor.java` | **Strict zero-credential design:** never stores Microsoft passwords, OAuth refresh tokens, or access tokens. Only local offline metadata (`^[A-Za-z0-9_]{3,16}$`, max `24` profiles, deterministic `OfflinePlayer:` UUID). Boot session kept in memory only. | **Low:** Offline switching is intentionally unauthenticated for singleplayer/LAN; keep warning visible that Microsoft login happens in Abyss Launcher only. |
| **World Hosting & Relay** | `net/AddressValidator.java`, `connection/RelayConnectionProvider.java`, `relay-server/` | `28/28` address-injection tests PASS. Relay uses TLS fail-closed (`wss`/TLS, never plaintext fallback), single-use HMAC `jti` replay protection, per-guest buffered writers + `5s` write deadlines, `/kick/<guestUid>`, `RELAY_ADMIN_ADDR` split. | **High (Deployment):** Relay is not deployed yet; live `/api/world-share/*` & `/api/party` return `404`. **Medium:** Ensure production TLS certs auto-rotate cleanly via `certReloader` and admin port is never exposed publicly. |
| **Supabase / Backend** | `supabase/migrations/*.sql`, `backend-world-share/` | Metadata-only schema; RLS enabled; writes restricted to `service_role`; zero `DROP` statements; aligned with `Abhayni/AbyssBackend` (`profiles`, `friendships`, `user_blocks`). Zero Minecraft packets sent over REST. | **Medium (Deployment):** Migrations not yet applied to production DB. Verify rate limits on `/api/world-share/*` and `/api/party/*` at reverse proxy/app layer before launch. |
| **File Access (Screenshots)** | `screenshots/ScreenshotStore.java` | `resolveSafe` rejects `/`, `\`, `..`, `\0`, normalizes & verifies `startsWith(root)`, skips symlinks & hidden files, rejects Windows reserved names (`CON`, `PRN`, `NUL`, `COM1–9`, `LPT1–9`), caps filename length (`80`), checks PNG magic header. | **Low:** Add hard IHDR max dimension guard (e.g. `≤8192×8192`) if not already capped in `ScreenshotTextureCache` to avoid decoding malformed huge PNGs. |
| **Local Manifest Files** | `cosmetics/CosmeticsManager.java` | Reads `abyss_wardrobe/cosmetics_manifest.json` & `cosmetics.json` defensively; catches `IOException` & `RuntimeException` without crashing gameplay. | **Low:** No file-size cap before `Files.readString(source)`. Add a `256 KB` cap when evolving `CosmeticsManager` in Phase 3 to prevent accidental OOM from corrupted/tampered manifests. |
| **Remote Asset Loading** | `ui/PlayerHeadRenderer.java` | HTTPS-only, `ALLOWED_TEXTURE_HOSTS` allowlist (`textures.minecraft.net`, `crafatar.com`, `mc-heads.net`, `minotar.net`), `Redirect.NEVER`, `512 KB` stream cap, `8s` timeout, `128`-entry LRU, `5 min` failure backoff. | **Good baseline.** Future 3D asset fetcher (`TextureVault` / `ModelCache`) **must** reuse this pattern + add SHA-256 checksum pinning + PNG IHDR check before `NativeImage.read`. |
| **Text / UI Injection** | `ui/PlainText.java`, `AbyssFriendsScreen`, etc. | Uses `PlainText.fromUntrusted(value)` (`Text.literal(...)`) so untrusted usernames/messages cannot inject hover/click events or translation keys. | **Low:** Enforce `PlainText.fromUntrusted` everywhere future pet nicknames, theme names, and studio presets render. |
| **Player Privacy** | `connection/*`, `world/*`, `EssentialsConfig` | Supports `relayOnlyMode` so friends never receive the host's residential IP. | **Medium (Future):** For visual sync, use daily-salted truncated `worldHash` instead of sending raw server IPs/hostnames to the backend. |
| **Resource Cleanup** | `ScreenshotTextureCache.dispose`, `ConnectionSessionManager.clear`, `WorldInviteInbox.clear`, `NotificationService` | Explicit texture disposal on screen close; relay streams & invite inbox cleared on server stop/logout. | **Low:** Verify `CosmeticsManager` + future `ModelCache` / `TextureVault` destroy GL textures on `ClientPlayConnectionEvents.DISCONNECT` and account switch too. |

---

## 2. Supply-Chain, Build & Legal Hygiene Findings

| ID | Severity | Finding | Remediation (Scheduled Later) |
| --- | --- | --- | --- |
| `SEC-01` | **Medium** | **Missing GPL-3.0 `LICENSE` file** despite `fabric.mod.json` declaring `"license": "GPL-3.0-or-later"`. | Add official GPLv3 `LICENSE` to repo root and `mods/abyss-essentials/` before public release. |
| `SEC-02` | **Medium** | **Wardrobe JAR version drift:** `public/assets/mods/` ships `abyss-wardrobe-*-1.2.1.jar`, while `electron/main.cjs:948,1083` downloads `v1.8.0` from GitHub Releases without a pinned SHA-256 checksum check in the visible excerpt. | Pin SHA-256 verification for downloaded JARs & sync local bundle version with launcher download URL. |
| `SEC-03` | **Low** | **Deprecated `HudRenderCallback`** (`NotificationService.java:16,40`). | Migrate to Fabric `1.21.4` `HudLayerRegistrationCallback` in Phase 2. |
| `SEC-04` | **Low** | **Gradle 10 deprecation warning** (`build.gradle:31`: `exceptionFormat 'full'`). | Change to `exceptionFormat = 'full'` in Phase 2. |
| `SEC-05` | **Info** | **No telemetry / ads / paid gates:** Clean codebase with zero analytics trackers, zero ad SDKs, and zero hardcoded secrets. | Preserve this rule in every future phase. |

---

## 3. Mandatory Security Gates for New Expansion Features (Phases 2–7)

1. **Blockbench `.geo.json` & `.animation.json` Parser:**
   - Reject files `> 256 KB`, JSON nesting depth `> 12`, `> 24` bones (Balanced/Low) / `> 48` (High), `> 256` cubes (High), or `NaN`/`Infinity`/extreme coordinates (`|coord| > 256` units).
   - **NO arbitrary Molang / JS / script evaluation!** Pure numeric keyframes + tiny allowlisted math ops (`sin`, `cos`, `abs`, `clamp`) only.
2. **Texture Vault (3D Cosmetics & Pets):**
   - Reject non-HTTPS, non-allowlisted hosts, HTTP redirects (`Redirect.NEVER`), files `> 512 KB`, missing PNG magic header, or IHDR dimensions `> 512×512` (hard cap `1024×1024` only if atlas explicitly approved).
   - Verify SHA-256 digest against signed/portal catalog before loading remote downloaded textures.
3. **Custom Theme JSON Importer:**
   - Validate strict hex ARGB syntax (`^#[0-9A-Fa-f]{6,8}$`), reject unknown keys, cap file size at `32 KB`, enforce readable minimum contrast warnings. Zero file-system path references allowed inside theme JSON.
4. **Multiplayer Visual Sync (`abyss_sync_v1`):**
   - Token-bound `senderUuid` validated server-side; **zero trust** in client-claimed friend lists, ownership, or IDs.
   - **Zero arbitrary asset URLs** in peer packets — catalog IDs only!
   - Monotonic `seq` replay check, `±30s` timestamp skew check, `1,024 B` frame cap, per-UUID token-bucket rate limit, `user_blocks` enforced server-side AND client-side.
5. **No Secret Exposure Check:**
   - Run automated secret scan (`rg` for keys/JWTs/passwords) before any Git push or production deploy.
   - All player-facing cosmetics, pets, emotes, themes, and studio tools remain **100% free** (zero client-side payment SDKs).
