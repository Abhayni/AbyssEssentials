# Abyss Essentials — Final Blockers & Exact Owner Actions

**Date:** 2026-12-28 (UTC)  
Every autonomous local task is **DONE and verified**. Only the external authorizations/resources below block live hosted multiplayer and physical cross-network acceptance:

| # | Blocker | What You Need to Approve / Provide (Minimum Action) | Resume Step Once Provided |
| --- | --- | --- | --- |
| 1 | **`BLK-01` Hosted Supabase Migration** | Confirm **`pxevwfkhrlesfsllsoqm`** (`AbyssEssentials`, `ap-south-1`, `ACTIVE_HEALTHY`, currently 6 empty tables) is your staging/target project and approve applying `supabase/migrations/20261228_abyss_essentials_hosted_alignment.sql`. | Run `supabase:apply_migration` via MCP, verify tables/RLS/advisors, and run live 2-account auth test. |
| 2 | **`BLK-02` Supabase Backend Secrets** | Provide/store `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, and `DATABASE_URL` in your backend host's secret manager (never paste secrets in chat). | Wire `backend-world-share/` to real Supabase and verify persistence across restart. |
| 3 | **`BLK-03` TCP-Capable Relay Host** | Approve/connect a persistent-TCP host (Cloud Run & CF Workers are HTTP-only!). Recommended: **Fly.io `bom` (Mumbai)** (`relay-server/fly.toml` ready, `~$2–5/mo` after free allowance), **Oracle Cloud Always Free ARM VPS**, or a small VPS (`docker-compose.yml` ready). | Deploy `relay-server/` with TLS, separate `RELAY_ADMIN_ADDR`, and verify `/healthz` + `/readyz` externally. |
| 4 | **`BLK-04` Relay Domain / Hostname for TLS** | Point a DNS A/AAAA record (e.g. `relay.yourdomain.com`) to the relay host IP so Caddy/Let's Encrypt can issue a valid TLS cert (Cloudflare currently has `0` zones). | Enable TLS cert issuance, verify strict client cert validation, and run external TCP probe. |
| 5 | **`BLK-05` Portal Backend (`abyss-launcher.cloud.run`)** | Grant access to the GCP project hosting `https://abyss-launcher.cloud.run` (currently inaccessible from `shalinin312@gmail.com`) **or** deploy `backend-world-share/` behind it so `/api/world-share/*` & `/api/party/*` stop returning `HTTP 404`. | Mount handler, configure `RELAY_*` + `SUPABASE_*` env vars, and verify live `HTTP 200` on `/api/world-share/health`. |
| 6 | **`BLK-06` `millida/launcher` Push Access** | Fork `millida/launcher` if you want us to commit/PR `integrations/millida-launcher/` directly into your fork. | Apply Tauri Rust commands + React bridge and run Tauri build. |
| 7 | **`BLK-07` Physical Cross-Network Devices** | Test with 2 real devices on separate networks (Windows PC broadband + Windows PC hotspot, plus a physical Android phone running `AbyssLauncher`/ZalithLauncher). | Record real ping/RTT, packet loss, reconnect time, and move status to `DEVICE_VERIFIED`. |

> **Cost Note:** All player-facing Abyss Essentials features remain **100% FREE forever**. Only infrastructure hosting for a persistent public TCP relay requires an account/free-tier VM (Oracle Always Free ARM / small Fly.io/VPS).
