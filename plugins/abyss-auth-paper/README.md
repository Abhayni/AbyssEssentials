# AbyssAuth — Paper/Purpur/Spigot Anti-Spoof Plugin (`1.20.1`–`1.21.11`)

Zero-cost identity verification plugin that only allows players who are logged into **Abyss Launcher / Abyss Essentials** (`abyss-api` on Supabase) to play on your Minecraft server — blocking cracked username spoofing, alt-account impersonation, forged packets, replay attacks, and duplicate online sessions.

## Features
- **Cryptographic Ed25519 verification** — Signing private key lives ONLY in Supabase Vault (AES-256 encrypted, never exposed). Your Paper server holds **zero secret keys**, only the pinned Ed25519 public key.
- **Anti-spoof username binding** — `public.server_auth_bindings` locks each Minecraft username per server to one Abyss account, and blocks anyone from joining with another player's Abyss account name.
- **Automatic zero-typing join** — Players with **Abyss Essentials `v0.10.3+`** answer the `abyss:auth` challenge automatically using their existing launcher/in-game login.
- **Full pre-auth quarantine** — Unverified players are hidden from everyone, join messages are silenced, and movement/chat/commands/inventory/blocks/items/damage are all cancelled until verified.
- **Duplicate session block** — If someone tries to log in with a username that is already verified & online, the intruder is rejected in `AsyncPlayerPreLoginEvent` without touching the real player.
- **Persistent 3-strike IP ban** — Failed/unverified/spoof attempts record strikes inside a 10-minute rolling window; 3 strikes triggers an IP ban saved to `plugins/AbyssAuth/bans.json`:
  - `ban_mode: "escalating"` *(default — recommended for India Jio/Airtel/Wi-Fi shared IPs)*: `30m → 2h → 24h`
  - `ban_mode: "permanent"`: permanent IP ban on strike 3
  - `allow_localhost_ban: false` *(default)*: prevents locking yourself out during local tests.
- **Zero extra plugins / zero NMS** — Works on Paper, Purpur, and Spigot `1.20.1` through `1.21.11` with Java 21.

## Installation
1. Put **`AbyssAuth-1.0.0.jar`** into your server's `plugins/` folder.
2. Start (or restart) your Paper server.
   - `plugins/AbyssAuth/config.yml` is created automatically with a unique `server_id` and pinned Ed25519 public key (`fp=40:10:31:7f:60:43`).
3. Ensure players use **Abyss Essentials `v0.10.3+`** and are signed in via Abyss Launcher (or press `O` in-game to sign in).
4. Optional: keep `online-mode=false` in `server.properties` if cracked/Abyss-only players connect — AbyssAuth handles verification cryptographically.

## Admin Commands (`abyssauth.admin` / OP)
| Command | Description |
| --- | --- |
| `/abyssauth status` | Server ID, pinned key fingerprint, verified/pending counts, active bans |
| `/abyssauth bans` | List all active IP bans and remaining duration |
| `/abyssauth strikes <ip>` | Check current strike count and ban status for an IP |
| `/abyssauth unban <ip>` | Remove an IP ban and clear its strikes |
| `/abyssauth reload` | Reload `config.yml` and re-apply ban/key settings |

## Building from Source
```bash
../../mods/abyss-essentials/gradlew -p . clean test jar --no-daemon
```
Output: `build/libs/AbyssAuth-1.0.0.jar`
