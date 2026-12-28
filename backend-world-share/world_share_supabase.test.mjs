import assert from 'node:assert/strict'
import { execFileSync, spawn } from 'node:child_process'
import crypto from 'node:crypto'
import http from 'node:http'
import net from 'node:net'
import test from 'node:test'
import { createWorldShareHandler } from './handler.mjs'
import { createSupabaseSocialStore } from './supabase-social-store.mjs'
import { createSupabaseWorldShareStore } from './supabase-world-share-store.mjs'
import {
  createJwtUserResolver,
  createRemoteSupabaseUserResolver,
  resolveStorageMode,
  signHs256Jwt,
} from './supabase-auth.mjs'
import { createRealtimeHub } from './realtime.mjs'
import { hashSecret } from './stores.mjs'

const PGRST_URL = process.env.TEST_POSTGREST_URL || 'http://127.0.0.1:53000'
const JWT_SECRET = process.env.TEST_JWT_SECRET || 'abyss-local-test-jwt-secret-at-least-32-bytes-long!'
const RELAY_SECRET = 'abyss-p91-relay-signing-secret-at-least-32-bytes-!'
const RELAY_ADMIN = 'abyss-p91-relay-admin-secret-at-least-32-bytes-!!!'
const PG_CONTAINER = process.env.TEST_PG_CONTAINER || 'abyss-p85-pg'

const SERVICE_JWT = signHs256Jwt(
  { role: 'service_role', iss: 'abyss-test', exp: Math.floor(Date.now() / 1000) + 3600 },
  JWT_SECRET
)

function psql(sql) {
  return execFileSync(
    'docker',
    ['exec', '-i', PG_CONTAINER, 'psql', '-v', 'ON_ERROR_STOP=1', '-U', 'postgres', '-d', 'abyss_test', '-At'],
    { input: sql, encoding: 'utf8' }
  ).trim()
}

function seedUser(username) {
  const id = crypto.randomUUID()
  psql(`
    insert into auth.users (id, email) values ('${id}', '${username}@private.test');
    insert into public.profiles (id, username, display_name) values ('${id}', '${username}', '${username} Display');
  `)
  const token = signHs256Jwt(
    { role: 'authenticated', sub: id, aud: 'authenticated', iss: 'abyss-test', exp: Math.floor(Date.now() / 1000) + 3600 },
    JWT_SECRET
  )
  return { id, username, token }
}

function makeWsStore(overrideUrl = PGRST_URL, timeoutMs = 5000) {
  return createSupabaseWorldShareStore({
    url: overrideUrl,
    serviceRoleKey: SERVICE_JWT,
    restPathPrefix: '',
    timeoutMs,
  })
}

function makeSocialStore() {
  return createSupabaseSocialStore({
    url: PGRST_URL,
    serviceRoleKey: SERVICE_JWT,
    restPathPrefix: '',
    timeoutMs: 5000,
  })
}

function startServer({ wsStore, socialStore, realtimeHub, relayConfig = {} }) {
  const resolveUser = createJwtUserResolver({
    jwtSecret: JWT_SECRET,
    store: socialStore,
    audience: 'authenticated',
    issuer: 'abyss-test',
  })
  const handler = createWorldShareHandler({
    store: wsStore,
    resolveUser,
    realtimeHub,
    relayConfig: {
      signingSecret: RELAY_SECRET,
      adminSecret: RELAY_ADMIN,
      publicHost: 'relay.abyss.local',
      hostPort: 25569,
      guestPort: 25570,
      useTls: true,
      ...relayConfig,
    },
  })
  return new Promise((resolve) => {
    const server = http.createServer(async (req, res) => {
      if (await handler(req, res)) return
      res.writeHead(404, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ code: 'NOT_FOUND', error: 'Not found' }))
    })
    server.listen(0, '127.0.0.1', () => resolve({ server, baseUrl: `http://127.0.0.1:${server.address().port}` }))
  })
}

async function api(baseUrl, path, { method = 'GET', token = '', body, extraHeaders = {} } = {}) {
  const headers = { ...extraHeaders }
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const res = await fetch(`${baseUrl}${path}`, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  const data = await res.json().catch(() => ({}))
  return { status: res.status, data }
}

function getFreePort() {
  return new Promise((resolve, reject) => {
    const s = net.createServer()
    s.listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => resolve(p)) })
    s.on('error', reject)
  })
}

test('Phase 9.1 storage mode & auth guards: staging/production refuse memory fallback; remote auth mode verifies /auth/v1/user', async () => {
  assert.equal(resolveStorageMode({ NODE_ENV: 'test' }), 'memory')
  assert.equal(resolveStorageMode({ NODE_ENV: 'development' }), 'memory')
  assert.throws(() => resolveStorageMode({ NODE_ENV: 'staging' }), /staging.*forbidden/i)
  assert.throws(() => resolveStorageMode({ NODE_ENV: 'production' }), /production.*forbidden/i)
  assert.throws(() => resolveStorageMode({ APP_ENV: 'staging' }), /staging.*forbidden/i)
  assert.throws(() => resolveStorageMode({ NODE_ENV: 'production', SUPABASE_AUTH_MODE: 'remote', SUPABASE_URL: 'https://x.supabase.co', SUPABASE_SERVICE_ROLE_KEY: 'k' }), /SUPABASE_ANON_KEY/)

  assert.equal(
    resolveStorageMode({
      NODE_ENV: 'staging',
      SUPABASE_URL: 'https://x.supabase.co',
      SUPABASE_SERVICE_ROLE_KEY: 'k',
      SUPABASE_JWT_SECRET: 's'.repeat(32),
    }),
    'supabase'
  )

  // Verify remote auth resolver rejects invalid token & accepts valid /auth/v1/user response
  const uid = crypto.randomUUID()
  const mockAuth = http.createServer((req, res) => {
    if (req.headers.authorization === 'Bearer good-asymmetric-jwt') {
      res.writeHead(200, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ id: uid, user_metadata: { username: 'RemoteUsr' } }))
    } else {
      res.writeHead(401, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ error: 'invalid' }))
    }
  })
  await new Promise((r) => mockAuth.listen(0, '127.0.0.1', r))
  try {
    const resolver = createRemoteSupabaseUserResolver({
      supabaseUrl: `http://127.0.0.1:${mockAuth.address().port}`,
      anonKey: 'anon-test-key',
    })
    assert.equal(await resolver({ headers: { authorization: 'Bearer bad' } }), null)
    const ok = await resolver({ headers: { authorization: 'Bearer good-asymmetric-jwt' } })
    assert.equal(ok.id, uid)
  } finally {
    mockAuth.close()
  }
})

test('Phase 9.1 REAL Postgres 16 + PostgREST: full World Share lifecycle, concurrent ticket race, SSE isolation & backend restart persistence', async () => {
  const tag = Date.now().toString(36)
  const host = seedUser(`wsh_${tag}`)
  const friend = seedUser(`wsf_${tag}`)
  const partyPal = seedUser(`wsp_${tag}`)
  const blocked = seedUser(`wsb_${tag}`)
  const stranger = seedUser(`wss_${tag}`)

  const socialStore = makeSocialStore()
  // Seed friendships & block in REAL Postgres
  const fr1 = await socialStore.sendFriendRequest(host.id, friend.id)
  await socialStore.respondFriendRequest(fr1.id, friend.id, 'accept')
  const fr2 = await socialStore.sendFriendRequest(host.id, partyPal.id)
  await socialStore.respondFriendRequest(fr2.id, partyPal.id, 'accept')
  await socialStore.blockUser(host.id, blocked.id, 'blocked for test')

  // Seed party in REAL Postgres with host + partyPal
  const invP = await socialStore.inviteToParty(host.id, partyPal.id)
  await socialStore.respondPartyInvite(partyPal.id, invP.invite.id, 'accept')

  const realtimeHub = createRealtimeHub()
  let srv = await startServer({ wsStore: makeWsStore(), socialStore, realtimeHub })
  let sid = ''
  let invId = ''
  let rawSecret = ''
  try {
    // 1. Spoofed ownerUid / x-user-id without valid Bearer JWT fails closed (401)
    const spoofUnauth = await api(srv.baseUrl, '/api/world-share/create', {
      method: 'POST', extraHeaders: { 'x-user-id': host.id },
      body: { worldName: 'Spoof', hostUid: host.id, ownerUid: host.id },
    })
    assert.equal(spoofUnauth.status, 401)

    // Wrong audience/issuer JWT rejected
    const badIssJwt = signHs256Jwt({ sub: host.id, aud: 'authenticated', iss: 'evil-iss', exp: Math.floor(Date.now() / 1000) + 300 }, JWT_SECRET)
    const badIss = await api(srv.baseUrl, '/api/world-share', { token: badIssJwt })
    assert.equal(badIss.status, 401)

    // 2. Host creates session -> persisted in world_sessions + relay_allocations + world_session_events
    const created = await api(srv.baseUrl, '/api/world-share/create', {
      method: 'POST', token: host.token,
      body: { worldName: 'Persistent Realm', mcVersion: '1.21.4', maxPlayers: 4, privacy: 'invite-only', hostUid: stranger.id },
    })
    assert.equal(created.status, 200)
    sid = created.data.session.id
    assert.equal(psql(`select host_uid from public.world_sessions where id = '${sid}';`), host.id, 'Server must ignore client-provided hostUid')
    assert.equal(psql(`select status from public.relay_allocations where session_id = '${sid}';`), 'allocated')
    assert.ok(realtimeHub.replaySince(host.id, 0).some((e) => e.type === 'world_session_created'))

    // 3. Allocate relay & register host -> persisted status 'host_connected'
    const alloc = await api(srv.baseUrl, '/api/world-share/allocate-relay', {
      method: 'POST', token: host.token, body: { sessionId: sid, region: 'bom' },
    })
    assert.equal(alloc.status, 200)
    assert.equal(alloc.data.allocation.region, 'bom')

    const regHost = await api(srv.baseUrl, '/api/world-share/register-host', {
      method: 'POST', token: host.token, body: { sessionId: sid },
    })
    assert.equal(regHost.status, 200)
    assert.equal(psql(`select status from public.relay_allocations where session_id = '${sid}';`), 'host_connected')

    // 4. Settings update (host succeeds, stranger denied)
    const badSet = await api(srv.baseUrl, '/api/world-share/settings', {
      method: 'POST', token: stranger.token, body: { sessionId: sid, worldName: 'Hacked' },
    })
    assert.equal(badSet.status, 403)
    const goodSet = await api(srv.baseUrl, '/api/world-share/settings', {
      method: 'POST', token: host.token, body: { sessionId: sid, worldName: 'Renamed DB Realm', maxPlayers: 6 },
    })
    assert.equal(goodSet.status, 200)
    assert.equal(goodSet.data.session.worldName, 'Renamed DB Realm')
    assert.equal(goodSet.data.session.maxPlayers, 6)
    assert.ok(realtimeHub.replaySince(host.id, 0).some((e) => e.type === 'world_settings_updated'))

    // 5. Invite friend -> secret returned once, stored ONLY as SHA-256 hash in Postgres
    const inv = await api(srv.baseUrl, '/api/world-share/invite', {
      method: 'POST', token: host.token, body: { sessionId: sid, friendUid: friend.id },
    })
    assert.equal(inv.status, 200)
    invId = inv.data.invite.id
    rawSecret = inv.data.invite.inviteSecret
    assert.equal(psql(`select invite_secret_hash from public.world_invitations where id = '${invId}';`), hashSecret(rawSecret))
    assert.ok(realtimeHub.replaySince(friend.id, 0).some((e) => e.type === 'world_invite_received'))
    // Stranger MUST NOT receive friend's SSE event!
    assert.equal(realtimeHub.replaySince(stranger.id, 0).length, 0)

    // Blocked & duplicate invite rejections
    const blkInv = await api(srv.baseUrl, '/api/world-share/invite', {
      method: 'POST', token: host.token, body: { sessionId: sid, friendUid: blocked.id },
    })
    assert.equal(blkInv.status, 403)

    // Concurrent duplicate invites -> 1 succeeds (or 409 since already pending)
    const dupInv = await api(srv.baseUrl, '/api/world-share/invite', {
      method: 'POST', token: host.token, body: { sessionId: sid, friendUid: friend.id },
    })
    assert.equal(dupInv.status, 409)

    // 6. Invite party -> invites partyPal persistently via Phase 8.5 parties table!
    const invParty = await api(srv.baseUrl, '/api/world-share/invite-party', {
      method: 'POST', token: host.token, body: { sessionId: sid },
    })
    assert.equal(invParty.status, 200)
    assert.equal(invParty.data.invited.length, 1)
    assert.equal(invParty.data.invited[0].recipientUid, partyPal.id)

    // 7. One-time join ticket: TWO SIMULTANEOUS /join requests -> EXACTLY ONE succeeds!
    const authRes = await api(srv.baseUrl, '/api/world-share/join-auth', {
      method: 'POST', token: friend.token, body: { inviteId: invId, inviteSecret: rawSecret, protocolVersion: 1 },
    })
    assert.equal(authRes.status, 200)
    const ticket = authRes.data.joinTicket
    assert.equal(psql(`select ticket_hash from public.join_authorizations where id = '${authRes.data.authorizationId}';`), hashSecret(ticket))

    const [j1, j2] = await Promise.all([
      api(srv.baseUrl, '/api/world-share/join', {
        method: 'POST', token: friend.token, body: { inviteId: invId, inviteSecret: rawSecret, joinTicket: ticket, protocolVersion: 1 },
      }),
      api(srv.baseUrl, '/api/world-share/join', {
        method: 'POST', token: friend.token, body: { inviteId: invId, inviteSecret: rawSecret, joinTicket: ticket, protocolVersion: 1 },
      }),
    ])
    const statuses = [j1.status, j2.status].sort()
    assert.deepEqual(statuses, [200, 409], `Expected exactly one 200 and one 409 replay rejection, got ${JSON.stringify([j1, j2])}`)
    assert.equal(psql(`select status from public.join_authorizations where id = '${authRes.data.authorizationId}';`), 'consumed')

    // 8. Guest registers connected & checks /members
    const regGuest = await api(srv.baseUrl, '/api/world-share/register-guest', {
      method: 'POST', token: friend.token, body: { sessionId: sid, state: 'connected' },
    })
    assert.equal(regGuest.status, 200)
    assert.equal(psql(`select state from public.world_session_guests where session_id = '${sid}' and guest_uid = '${friend.id}';`), 'connected')

    const invList = await api(srv.baseUrl, '/api/world-share/invitations', { token: host.token })
    assert.equal(invList.status, 200)
    assert.ok(invList.data.outgoing.length >= 2)

    const members = await api(srv.baseUrl, `/api/world-share/members?sessionId=${sid}`, { token: host.token })
    assert.equal(members.status, 200)
    assert.equal(members.data.members.length, 1)

    const badMembers = await api(srv.baseUrl, `/api/world-share/members?sessionId=${sid}`, { token: stranger.token })
    assert.equal(badMembers.status, 403)
  } finally {
    srv.server.close()
  }

  // 9. Restart Persistence Test: brand-new server + brand-new Supabase store instance!
  const restartHub = createRealtimeHub()
  const restarted = await startServer({ wsStore: makeWsStore(), socialStore: makeSocialStore(), realtimeHub: restartHub })
  try {
    const statusAfter = await api(restarted.baseUrl, '/api/world-share', { token: host.token })
    assert.equal(statusAfter.status, 200)
    assert.equal(statusAfter.data.session.id, sid)
    assert.equal(statusAfter.data.session.worldName, 'Renamed DB Realm')
    assert.equal(statusAfter.data.session.relayStatus, 'host_connected')
    assert.equal(statusAfter.data.session.guests.length, 1)

    // 10. Revoke all pending invitations (cancels partyPal's pending invite atomically in Postgres)
    const revAll = await api(restarted.baseUrl, '/api/world-share/revoke-all', {
      method: 'POST', token: host.token, body: { sessionId: sid },
    })
    assert.equal(revAll.status, 200)
    assert.ok(revAll.data.revokedCount >= 1)

    // 11. Terminate session atomically -> emits world_session_terminated to host & connected guest
    const stop = await api(restarted.baseUrl, '/api/world-share/stop', {
      method: 'POST', token: host.token, body: { sessionId: sid },
    })
    assert.equal(stop.status, 200)
    assert.equal(psql(`select status from public.world_sessions where id = '${sid}';`), 'stopped')
    assert.equal(psql(`select status from public.relay_allocations where session_id = '${sid}';`), 'closed')
    assert.ok(restartHub.replaySince(friend.id, 0).some((e) => e.type === 'world_session_terminated'))
    assert.equal(restartHub.replaySince(stranger.id, 0).length, 0)
  } finally {
    restarted.server.close()
  }
})

test('Phase 9.1 live Postgres -> Node Backend -> Go abyss-relay v1 handshake & admin stop', async () => {
  const hostPort = await getFreePort()
  const guestPort = await getFreePort()
  const healthPort = await getFreePort()
  const adminPort = await getFreePort()

  const proc = spawn('/tmp/abyss-relay', ['--dev-insecure-loopback'], {
    env: {
      ...process.env,
      RELAY_HOST_ADDR: `127.0.0.1:${hostPort}`,
      RELAY_GUEST_ADDR: `127.0.0.1:${guestPort}`,
      RELAY_HEALTH_ADDR: `127.0.0.1:${healthPort}`,
      RELAY_ADMIN_ADDR: `127.0.0.1:${adminPort}`,
      RELAY_SIGNING_SECRET: RELAY_SECRET,
      RELAY_ADMIN_SECRET: RELAY_ADMIN,
    },
    stdio: ['ignore', 'pipe', 'pipe'],
  })

  try {
    let ready = false
    for (let i = 0; i < 40; i++) {
      try {
        const res = await fetch(`http://127.0.0.1:${healthPort}/readyz`)
        if (res.ok && (await res.json()).ready) { ready = true; break }
      } catch {}
      await new Promise((r) => setTimeout(r, 100))
    }
    assert.equal(ready, true)

    const tag = Date.now().toString(36)
    const host = seedUser(`rlh_${tag}`)
    const guest = seedUser(`rlg_${tag}`)
    const socialStore = makeSocialStore()
    const fr = await socialStore.sendFriendRequest(host.id, guest.id)
    await socialStore.respondFriendRequest(fr.id, guest.id, 'accept')

    const { server, baseUrl } = await startServer({
      wsStore: makeWsStore(),
      socialStore,
      realtimeHub: createRealtimeHub(),
      relayConfig: {
        publicHost: '127.0.0.1',
        hostPort,
        guestPort,
        useTls: false,
        healthUrl: `http://127.0.0.1:${healthPort}`,
        adminUrl: `http://127.0.0.1:${adminPort}`,
      },
    })
    try {
      const created = await api(baseUrl, '/api/world-share/create', {
        method: 'POST', token: host.token, body: { worldName: 'Live PG Relay', maxPlayers: 4 },
      })
      assert.equal(created.status, 200)
      const sid = created.data.session.id

      const sock = net.connect(hostPort, '127.0.0.1')
      await new Promise((r) => sock.once('connect', r))
      sock.write(JSON.stringify({ v: 1, type: 'HOST_REGISTER', sessionId: sid, requestId: 'p91-h', auth: created.data.relay.hostToken }) + '\n')
      const ack = await new Promise((resolve) => sock.once('data', (d) => resolve(JSON.parse(String(d).split('\n')[0]))))
      assert.equal(ack.type, 'HOST_REGISTERED')

      const stopped = await api(baseUrl, '/api/world-share/stop', { method: 'POST', token: host.token, body: { sessionId: sid } })
      assert.equal(stopped.status, 200)
      sock.destroy()
      assert.equal(psql(`select status from public.world_sessions where id = '${sid}';`), 'stopped')
    } finally {
      server.close()
    }
  } finally {
    proc.kill('SIGTERM')
    await new Promise((r) => proc.once('exit', r))
  }
})

test('Phase 9.1 handler returns 503 DB_UNAVAILABLE when Postgres is unreachable (no silent memory fallback)', async () => {
  const uid = crypto.randomUUID()
  const tok = signHs256Jwt({ sub: uid, aud: 'authenticated', iss: 'abyss-test', exp: Math.floor(Date.now() / 1000) + 300 }, JWT_SECRET)
  const handler = createWorldShareHandler({
    store: makeWsStore('http://127.0.0.1:59998', 800),
    resolveUser: createJwtUserResolver({ jwtSecret: JWT_SECRET, audience: 'authenticated', issuer: 'abyss-test' }),
  })
  const server = http.createServer(async (req, res) => { await handler(req, res) })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  try {
    const res = await api(`http://127.0.0.1:${server.address().port}`, '/api/world-share', { token: tok })
    assert.equal(res.status, 503)
    assert.equal(res.data.code, 'DB_UNAVAILABLE')
  } finally {
    server.close()
  }
})
