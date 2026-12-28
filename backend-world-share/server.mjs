import http from 'node:http'
import { createWorldShareHandler } from './handler.mjs'
import { createSocialHandler } from './social-handler.mjs'
import { createMemoryStore } from './stores.mjs'
import { createSocialMemoryStore } from './social-store.mjs'
import { createSupabaseSocialStore } from './supabase-social-store.mjs'
import { createSupabaseWorldShareStore } from './supabase-world-share-store.mjs'
import { createJwtUserResolver, createRemoteSupabaseUserResolver, resolveStorageMode } from './supabase-auth.mjs'
import { createRealtimeHub } from './realtime.mjs'

/**
 * Reference server for Abyss Essentials Backend (World Share + Phase 8.5 Social).
 *
 * Explicit storage mode rules:
 * - test / development: memory allowed unless SUPABASE_* vars are provided
 * - staging / production: SUPABASE REQUIRED — fails startup loudly; NEVER falls back to memory.
 *
 * Auth mode rules (SUPABASE_AUTH_MODE):
 * - hs256 (default): strict HS256 JWT verification via createJwtUserResolver
 * - remote: verifies Bearer token via Supabase Auth GET /auth/v1/user (for RS256/ES256 keys)
 */
const port = Number(process.env.PORT || 8788)
const signingSecret = process.env.RELAY_SIGNING_SECRET || ''
if (Buffer.byteLength(signingSecret, 'utf8') < 32) {
  console.error('Refusing to start: RELAY_SIGNING_SECRET must be at least 32 bytes.')
  process.exit(1)
}

const storageMode = resolveStorageMode(process.env)
const useSupabase = storageMode === 'supabase'
const authMode = String(process.env.SUPABASE_AUTH_MODE || 'hs256').toLowerCase()
if (authMode !== 'hs256' && authMode !== 'remote') {
  console.error(`Refusing to start: unsupported SUPABASE_AUTH_MODE "${authMode}".`)
  process.exit(1)
}
const restPathPrefix = process.env.SUPABASE_REST_PREFIX ?? '/rest/v1'
const timeoutMs = Number(process.env.SUPABASE_TIMEOUT_MS || 8000)

const socialStore = useSupabase
  ? createSupabaseSocialStore({
    url: process.env.SUPABASE_URL,
    serviceRoleKey: process.env.SUPABASE_SERVICE_ROLE_KEY,
    restPathPrefix,
    timeoutMs,
  })
  : createSocialMemoryStore()

const worldShareStore = useSupabase
  ? createSupabaseWorldShareStore({
    url: process.env.SUPABASE_URL,
    serviceRoleKey: process.env.SUPABASE_SERVICE_ROLE_KEY,
    restPathPrefix,
    timeoutMs,
  })
  : createMemoryStore()

if (!useSupabase) {
  console.warn('WARNING: Running with in-memory stores (dev/test mode ONLY — forbidden in staging/production).')
}

const resolveUser = !useSupabase
  ? async () => null // Fail closed when auth secrets are absent
  : authMode === 'remote'
    ? createRemoteSupabaseUserResolver({
      supabaseUrl: process.env.SUPABASE_URL,
      anonKey: process.env.SUPABASE_ANON_KEY,
      store: socialStore,
      timeoutMs: Math.min(timeoutMs, 5000),
    })
    : createJwtUserResolver({
      jwtSecret: process.env.SUPABASE_JWT_SECRET,
      store: socialStore,
      audience: process.env.SUPABASE_JWT_AUD || '',
      issuer: process.env.SUPABASE_JWT_ISS || '',
    })

const realtimeHub = createRealtimeHub()

const worldShareHandler = createWorldShareHandler({
  store: worldShareStore,
  resolveUser,
  realtimeHub,
})

const socialHandler = createSocialHandler({
  store: socialStore,
  resolveUser,
  realtimeHub,
})

const server = http.createServer(async (req, res) => {
  if (await worldShareHandler(req, res)) return
  if (await socialHandler(req, res)) return
  res.writeHead(404, { 'Content-Type': 'application/json' })
  res.end(JSON.stringify({ code: 'NOT_FOUND', error: 'Not found' }))
})

const host = process.env.HOST || '127.0.0.1'
server.listen(port, host, () => {
  console.log(`backend-world-share listening on http://${host}:${port} (store=${storageMode}, auth=${useSupabase ? authMode : 'fail-closed'})`)
})

function shutdown() {
  realtimeHub.closeAll()
  server.close(() => process.exit(0))
  setTimeout(() => process.exit(0), 5000).unref()
}
process.on('SIGTERM', shutdown)
process.on('SIGINT', shutdown)
