import http from 'node:http'
import { createWorldShareHandler } from './handler.mjs'
import { createMemoryStore } from './stores.mjs'

/**
 * Standalone dry-run / reference server for backend-world-share.
 * Production deployments should mount createWorldShareHandler(...) behind the real
 * Abyss Portal auth middleware and Supabase service_role store (NEVER MemoryStore).
 */
const port = Number(process.env.PORT || 8788)
const signingSecret = process.env.RELAY_SIGNING_SECRET || ''
if (Buffer.byteLength(signingSecret, 'utf8') < 32) {
  console.error('Refusing to start: RELAY_SIGNING_SECRET must be at least 32 bytes.')
  process.exit(1)
}

const handler = createWorldShareHandler({
  store: createMemoryStore(),
  resolveUser: async () => null, // Fail closed until wired to real Portal/Supabase JWT auth
})

const server = http.createServer(async (req, res) => {
  const handled = await handler(req, res)
  if (!handled) {
    res.writeHead(404, { 'Content-Type': 'application/json' })
    res.end(JSON.stringify({ error: 'Not found' }))
  }
})

server.listen(port, '127.0.0.1', () => {
  console.log(`backend-world-share listening on http://127.0.0.1:${port} (auth fail-closed)`)
})
