# Abyss Relay Server (Go 1.24)

Dedicated, zero-dependency, TLS-capable TCP multiplexing relay for **Abyss Essentials Phase 3.3**.
Raw Minecraft gameplay packets pass exclusively through this relay — **never** through Supabase DB, REST, or Realtime.

## Ports & Protocol
- `:25569` — **Host Control Tunnel** (outbound TLS from host mod; `HOST_HELLO <hostToken>\n`, then 9-byte binary mux frames)
- `:25570` — **Guest Gateway** (TLS from guest mod loopback proxy; `GUEST_HELLO <guestToken>\n`, then raw Minecraft TCP)
- `:8080` — **Health & Admin** (`GET /healthz`, `POST /internal/sessions/<sid>/stop` with `RELAY_ADMIN_SECRET`)

## Required Environment Variables
- `RELAY_SIGNING_SECRET` — **required**, ≥32 random bytes, shared **only** with the Abyss Portal backend (never clients)
- `RELAY_TLS_CERT` / `RELAY_TLS_KEY` — **required** in production (server refuses plain TCP unless `--dev-insecure-loopback` is passed for localhost tests)
- `RELAY_ADMIN_SECRET` — optional, ≥32 random bytes, enables `/internal/sessions/<sid>/stop`
- `RELAY_MAX_SESSIONS` (default `100`), `RELAY_MAX_GUESTS_PER_SESSION` (default `15`), `RELAY_DEFAULT_BYTES_PER_MIN` (default `60 MB/min`), `RELAY_SESSION_MAX_MINUTES` (default `240`)

## Run Tests
```bash
go test -race -v ./...
go build -o abyss-relay .
```

## Bandwidth & Cost Estimate (Honest Planning Numbers)
- Typical Minecraft survival traffic: **~150–400 kbps** per active guest (~1.1–3.0 MB/min, ~65–180 MB/hour per guest). Heavy chunk loading bursts can reach 1–2 Mbps temporarily.
- Small 4-player session (3 guests, 2 hours): **~0.4–1.1 GB** egress through the relay.
- 100 active 2-hour sessions/month: **~40–110 GB** egress.
- Reference VPS floor:
  - Fly.io `shared-cpu-1x / 256MB` (~$2.19/mo) + ~$0.02/GB NA/EU egress (~$1–$2/mo at 50–100 GB; higher in APAC/India — check current pricing).
  - AWS Lightsail `$3.50/mo` (IPv6-only) / `$5/mo` (IPv4) bundle with 1 TB transfer (region limits apply).
- Fair-use default (`60 MB/min` per session) protects against accidental runaway bills or abuse while keeping normal gameplay **100% free for every player**.
