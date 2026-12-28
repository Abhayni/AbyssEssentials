# Abyss Essentials — Public Relay Security Report

**Date:** 2026-12-28 (UTC)  
**Overall Classification:** **`LOCALLY_TESTED` (Live Public TLS: `BLOCKED` by `BLK-03`/`BLK-04`)**

## Verified Security Controls
| Control | Verification Evidence | Status |
| --- | --- | --- |
| **TLS Mandatory in Production** | `main.go` refuses to start without `RELAY_TLS_CERT`/`RELAY_TLS_KEY` unless `--dev-insecure-loopback` is passed. `MinVersion: tls.VersionTLS12`. | **LOCALLY_TESTED** |
| **Fail-Closed Client Cert Validation** | Untrusted self-signed cert rejected cleanly in TLS E2E probe & `ConnectionManagerTest.relayProviderRefusesInsecureNonLoopbackHost()`. | **LOCALLY_TESTED** |
| **Short-Lived HMAC-SHA256 Single-Use Tokens** | `token.go` & `token.mjs` byte-compatible; TTL capped at `120s`; `jti` consumed on first use; replay rejected with `ERR unauthorized`. | **LOCALLY_TESTED** |
| **Role Separation (`host` vs `guest`)** | Guest token rejected on `HOST_HELLO`; host token rejected on `GUEST_HELLO`. | **LOCALLY_TESTED** |
| **Strict Admin Listener Isolation** | `TestRelayReadyAndStrictAdminIsolation` confirms `/internal/sessions/*` returns **`404`** on public health listener when `AllowInsecure=false` and `AdminAddr` is empty. | **LOCALLY_TESTED** |
| **Constant-Time Admin Auth** | `subtle.ConstantTimeCompare` against `RELAY_ADMIN_SECRET` (`≥32` bytes). | **LOCALLY_TESTED** |
| **Head-of-Line & Abuse Protection** | Per-guest bounded send queue (`64`), `5s` write deadline, fair-use bandwidth cap (`60 MB/min` default), `MaxSessions` & `MaxGuestsCap`. | **LOCALLY_TESTED** |
| **No Plaintext Invite Secrets / No Client UID Trust** | Tokens carry backend-verified `uid` & `sid`; DB stores `token_jti` only; no home IP returned to guests. | **LOCALLY_TESTED** |
| **No Secrets in Git / Logs** | Secret scan clean; structured logs omit tokens/headers. | **LOCALLY_TESTED** |
| **Automated TLS Cert Reload** | `certReloader` checks cert `mtime` every `5m` and retains current cert on load error. | **IMPLEMENTED** |
