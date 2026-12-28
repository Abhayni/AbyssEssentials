# Abyss Essentials — Autonomous Blocker Tracker

**Updated:** 2026-12-28 (UTC)

| ID | Phase | Blocker | Severity | Owner Action Required | Status |
| --- | --- | --- | --- | --- | --- |
| `BLK-01` | Phase B | **Confirm hosted Supabase migration target (`pxevwfkhrlesfsllsoqm`)** — Project `AbyssEssentials` exists (`ACTIVE_HEALTHY`, 6 empty tables, 0 policies). Applying `20261228_abyss_essentials_hosted_alignment.sql` modifies the hosted DB. | High | Confirm `pxevwfkhrlesfsllsoqm` is approved for migration (and note schema uses `public.users` + `friendships.user_low/user_high`). | OPEN (Awaiting Approval) |
| `BLK-02` | Phase B | **Missing `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, `DATABASE_URL` in runtime env** for live backend connection. | High | Inject secrets into your hosting secret manager (never commit/paste in chat). | OPEN (External Auth) |
| `BLK-03` | Phase C | **No persistent TCP hosting provider connected** (`flyctl`, `railway`, VPS SSH absent; Cloud Run & CF Workers are HTTP-only; Cloudflare has 0 zones). | Critical | Provide/approve a TCP-capable host (e.g., Fly.io `bom` / Oracle Free ARM VPS / DigitalOcean / Hetzner) + domain hostname for Let's Encrypt TLS. | OPEN (External Auth / Infra) |
| `BLK-04` | Phase C | **No domain name for public relay TLS cert** (`cloudflare:zones` returned `[]`). | High | Register or connect a domain (e.g. `relay.abyss-launcher.com` DNS A/AAAA record → relay IP). | OPEN (External Auth) |
| `BLK-05` | Phase D | **`https://abyss-launcher.cloud.run` GCP project not accessible** from current `gcloud` credentials (`gen-lang-client-0012155079` only). Live `/api/world-share/*` & `/api/party` return `HTTP 404`. | High | Connect the GCP project hosting `abyss-launcher.cloud.run` or deploy `backend-world-share/` alongside it with `SUPABASE_*` + `RELAY_*` env vars. | OPEN (External Auth) |
| `BLK-06` | Phase F | **`millida/launcher` is read-only (`push: false`)**. | Medium | Fork/PR `integrations/millida-launcher/` adapter contract into your own fork of `millida/launcher`. | OPEN (External Repo Access) |
| `BLK-07` | Phase H | **No physical Windows PC or Android devices on separate networks** inside this Linux container VM. | Critical (for final acceptance) | Run the provided cross-network test script on two real devices (broadband + mobile hotspot) once `BLK-01`–`BLK-05` are live. | OPEN (Physical Hardware) |
| `BLK-08` | Phase B | **Referenced `Phase 8 / 8.5 / 9 / 9.1 / 9.2.1` SQL migrations do not exist** in `AbyssEssentials` or `AbyssBackend`. | Info | Using verified `20261227083740_create_social_schema` base + new `20261228_abyss_essentials_hosted_alignment.sql`. Supply any private migrations if stored elsewhere. | DOCUMENTED |
