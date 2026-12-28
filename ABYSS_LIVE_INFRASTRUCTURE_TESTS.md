# ABYSS LIVE INFRASTRUCTURE TESTS

**Date:** `2026-12-28` (UTC)  
**Target Project:** `pxevwfkhrlesfsllsoqm`  
**Owner Env Check (values never printed):** `SUPABASE_ACCESS_TOKEN`, `SUPABASE_DB_PASSWORD`, `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `ABYSS_P2P_TICKET_SECRET`, `TEST_HOST_JWT`, `TEST_GUEST_JWT` — all **`MISSING`**.

## 1. Live Infrastructure Results
| Component | Test | Expected | Actual | Evidence | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Live `abyss-api` | `GET /api/health` | `200` | `200` (`version: "0.4.0"`, `0.243s`) | Live `curl` | `PASS` |
| Live `abyss-api` | `GET /api/world-share/health` | `200` | `200` (`p2pEnabled:true, maxFreePlayers:5, relayAvailable:false`, `0.110s`) | Live `curl` | `PASS` |
| Live `abyss-api` | Unauth `/join`, `/tickets`, `/tickets/ack`, `/kick`, `/stop` | `401` | All 5 returned `401` | Live `curl` | `PASS` |
| Realtime Gateway | `HEAD /realtime/v1/websocket` | TLS gateway responds | `HTTP/2 401` (`UNAUTHORIZED_MISSING_API_KEY`) | Live `curl -I` | `PASS` |
| Legacy Cloud Run | `GET https://abyss-launcher.cloud.run/api/health` | Check live status | `200` (`3.083s`) | Live `curl` | `PASS` |
| Live `v0.4.1` Deploy | Deploy staged `index.ts` + `multiplayer.ts` | `version: "0.4.1"` | Requires owner approval & `SUPABASE_ACCESS_TOKEN` | Not deployed | `BLOCKED` |
| Live `ABYSS_P2P_TICKET_SECRET` | Confirm 32+ byte dedicated secret in Supabase Edge env | Set (mandatory; fallback removed!) | Dashboard/CLI unavailable | Env `MISSING` | `BLOCKED` |
| Live Realtime Broadcast 2-User Test | Offer, answer, ICE, cancel, unauth reject, room isolation | Delivered & isolated | No test JWTs / Dashboard access | Env `MISSING` | `BLOCKED` |
| Live Hosted RLS | `world_session_events_select_host` allow/deny | Host only | No DB password / service credentials | Static SQL verified | `BLOCKED` |

## 2. Exact Owner Setup Commands (Run Once Authorized)
```bash
# 1. Set a dedicated 32+ byte random signing secret (NEVER reuse service_role key!)
supabase secrets set --project-ref pxevwfkhrlesfsllsoqm \
  ABYSS_P2P_TICKET_SECRET="$(openssl rand -base64 48)"

# 2. Deploy staged Edge Function v0.4.1 (after reviewing git diff)
supabase functions deploy abyss-api --project-ref pxevwfkhrlesfsllsoqm

# 3. Verify deployed version reports "0.4.1"
curl -sS https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api/api/health
```
4. In Supabase Dashboard → **Realtime Settings**: confirm Realtime is enabled and private Broadcast channel policies restrict `abyss-p2p:<sessionId>` to authenticated session participants.
5. Verify with two authorized test accounts: host creates session → guest joins (`POST /join`) → replay returns `409` → stranger `GET /tickets` returns `404` → host `GET /tickets` returns ticket → host `POST /tickets/ack` redacts `sessionKeyB64` → confirm `Realtime` offer/answer/ICE/cancel delivery & unauthorized subscribe rejection.
