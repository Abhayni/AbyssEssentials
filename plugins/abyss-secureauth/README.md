# Abyss SecureAuth — Deployment & Setup Guide

## Architecture
- **Supabase Backend (`abyss-api v0.8.0`)**: 9 RLS-locked `auth_*` tables + Vault-backed Ed25519 signing (`kid` rotation via `/auth/jwks`).
- **`AbyssVelocityAuth-1.0.0.jar`**: Velocity 3.3+ proxy plugin — dual-source parallel verification (`abyss:auth_launcher` + `abyss:auth_mod`), official Microsoft preservation (Route A), and **Auth Limbo** website connection-code flow (OptiFine / Vanilla).
- **`AbyssPaperGuard-1.0.0.jar`**: Paper backend proxy-only guard — blocks direct connections bypassing Velocity.
- **`AbyssAuth-1.0.0.jar`**: Standalone Paper plugin (no Velocity required) with pre-auth quarantine & 3-strike IP ban.
- **Website (`https://abhayni.github.io/abyss-accounts/`)**: Connection-code verification (`?code=XXXX-XXXX`), device/session revocation, and RBAC Admin Security Dashboard.

## Promote Yourself to Admin (Security Dashboard Access)
Run in Supabase SQL Editor:
```sql
UPDATE public.auth_accounts
SET role = 'admin'
WHERE id = (SELECT id FROM public.users WHERE lower(username) = 'your_abyss_username');
```

## Proxy Setup (Velocity + Limbo + Paper)
1. Put `AbyssVelocityAuth-1.0.0.jar` in Velocity `plugins/` and configure `plugins/abyssvelocityauth/config.properties` (`main_server=lobby`, `limbo_server=limbo`).
2. Put `AbyssPaperGuard-1.0.0.jar` in each Paper backend's `plugins/` and list your Velocity proxy IP in `allowed_proxy_ips`.
3. Enable modern Velocity forwarding in `velocity.toml` and Paper's `config/paper-global.yml` (`proxies.velocity.enabled: true` with shared secret).
