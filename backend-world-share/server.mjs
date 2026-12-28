import http from 'node:http'
import { createWorldShareHandler } from './handler.mjs'
import { createMemoryStore } from './stores.mjs'
import { createSupabaseAuthResolver } from './supabase-auth.mjs'
import { createSupabaseStore } from './supabase-store.mjs'

/**
 * Abyss World-Share & Party Backend Server.
 * - Uses Supabase service_role store + real JWT auth when SUPABASE_URL & SUPABASE_SERVICE_ROLE_KEY are set.
 * - Refuses to start with MemoryStore unless ALLOW_MEMORY_STORE=true (explicit dry-run/test mode).
 * - Never stores Minecraft TCP gameplay packets in Supabase/PostgreSQL.
 */
const port = Number(process.env.PORT || 8788)
const bindHost = process.env.BIND_HOST || '127.0.0.1'
const signingSecret = process.env.RELAY_SIGNING_SECRET || ''
if (Buffer.byteLength(signingSecret, 'utf8') < 32) {
  console.error('Refusing to start: RELAY_SIGNING_SECRET must be at least 32 bytes.')
  process.exit(1)
}

const hasSupabase = Boolean(process.env.SUPABASE_URL && process.env.SUPABASE_SERVICE_ROLE_KEY)
let store
let resolveUser
if (hasSupabase) {
  store = createSupabaseStore()
  resolveUser = createSupabaseAuthResolver({ store })
} else if (process.env.ALLOW_MEMORY_STORE === 'true') {
  store = createMemoryStore()
  resolveUser = async () => null // Still fail-closed until real JWT auth is configured
} else {
  console.error('Refusing to start: SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are required (or set ALLOW_MEMORY_STORE=true for local dry-runs).')
  process.exit(1)
}

const handler = createWorldShareHandler({ store, resolveUser })

const server = http.createServer(async (req, res) => {
  const handled = await handler(req, res)
  if (!handled) {
    res.writeHead(404, { 'Content-Type': 'application/json' })
    res.end(JSON.stringify({ error: 'Not found' }))
  }
})

server.listen(port, bindHost, () => {
  console.log(JSON.stringify({
    event: 'world_share_started',
    host: bindHost,
    port,
    mode: hasSupabase ? 'supabase' : 'memory_dry_run',
  }))
})

for (const sig of ['SIGINT', 'SIGTERM']) {
  process.on(sig, () => {
    server.close(() => process.exit(0))
  })
}
