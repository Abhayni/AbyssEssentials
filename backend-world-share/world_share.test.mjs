import test from 'node:test'
import assert from 'node:assert/strict'
import http from 'node:http'
import net from 'node:net'
import crypto from 'node:crypto'
import fs from 'node:fs'
import { spawn } from 'node:child_process'
import { createWorldShareHandler } from './handler.mjs'
import { createMemoryStore } from './stores.mjs'
import { signRelayToken } from './token.mjs'
import { verifySupabaseJwtHs256 } from './supabase-auth.mjs'
import { createSupabaseStore } from './supabase-store.mjs'

const SECRET = crypto.randomBytes(32).toString('base64url')
const ADMIN_SECRET = crypto.randomBytes(32).toString('base64url')

function makeFixture() {
  const users = [
    { id: 'u-host', username: 'HostPlayer', mcUuid: '00000000-0000-0000-0000-000000000001' },
    { id: 'u-friend', username: 'FriendPlayer', mcUuid: '00000000-0000-0000-0000-000000000002' },
    { id: 'u-friend2', username: 'FriendTwo', mcUuid: '00000000-0000-0000-0000-000000000003' },
    { id: 'u-stranger', username: 'Stranger', mcUuid: '00000000-0000-0000-0000-000000000004' },
    { id: 'u-blocked', username: 'BlockedUser', mcUuid: '00000000-0000-0000-0000-000000000005' },
  ]
  const tokenMap = new Map(users.map((u) => [`tok-${u.id}`, u]))
  const store = createMemoryStore({
    users,
    friendships: [
      ['u-host', 'u-friend'],
      ['u-host', 'u-friend2'],
      ['u-host', 'u-blocked'],
    ],
    blocks: [['u-host', 'u-blocked']],
  })
  return { store, users, tokenMap }
}

async function startApi(fixture, relayOverrides = {}) {
  const handler = createWorldShareHandler({
    store: fixture.store,
    resolveUser: async (req) => {
      const auth = String(req.headers.authorization || '')
      const m = auth.match(/^Bearer\s+(.+)$/)
      return m ? fixture.tokenMap.get(m[1]) || null : null
    },
    relayConfig: {
      signingSecret: SECRET,
      adminSecret: ADMIN_SECRET,
      publicHost: '127.0.0.1',
      hostPort: 25569,
      guestPort: 25570,
      useTls: false,
      ...relayOverrides,
    },
  })
  const server = http.createServer(async (req, res) => {
    const ok = await handler(req, res)
    if (!ok) { res.writeHead(404); res.end('nope') }
  })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  const port = server.address().port
  const base = `http://127.0.0.1:${port}`
  const api = async (path, { method = 'GET', token, body } = {}) => {
    const headers = {}
    if (token) headers.Authorization = `Bearer ${token}`
    if (body !== undefined) headers['Content-Type'] = 'application/json'
    const res = await fetch(`${base}${path}`, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    })
    const json = await res.json().catch(() => ({}))
    return { status: res.status, json }
  }
  return { server, api, close: () => new Promise((r) => server.close(r)) }
}

function getFreePort() {
  return new Promise((resolve, reject) => {
    const s = net.createServer()
    s.listen(0, '127.0.0.1', () => {
      const port = s.address().port
      s.close(() => resolve(port))
    })
    s.on('error', reject)
  })
}

test('token signer rejects short secret and outputs valid Go-compatible format', () => {
  assert.throws(() => signRelayToken('short', { sessionId: 's', role: 'host', uid: 'u' }))
  const tok = signRelayToken(SECRET, { sessionId: 'sid-1', role: 'guest', uid: 'u-1' })
  const parts = tok.split('.')
  assert.equal(parts.length, 2)
  const claims = JSON.parse(Buffer.from(parts[0], 'base64url').toString('utf8'))
  assert.equal(claims.sid, 'sid-1')
  assert.equal(claims.role, 'guest')
  assert.equal(claims.uid, 'u-1')
  assert.ok(claims.jti && claims.exp > Math.floor(Date.now() / 1000))
})

test('world-share enforces auth, friendship, blocks, dupes, pause, cap, revoke, and refresh', async () => {
  const fix = makeFixture()
  const { api, close } = await startApi(fix)
  try {
    // Public health succeeds without auth
    const h = await api('/api/world-share/health')
    assert.equal(h.status, 200)
    assert.equal(h.json.relayAvailable, true)

    // Unauthenticated call returns 401
    assert.equal((await api('/api/world-share')).status, 401)

    // Create session with maxPlayers=2 (1 host + 1 guest max)
    const c = await api('/api/world-share/create', {
      method: 'POST', token: 'tok-u-host',
      body: { worldName: 'My SMP', mcVersion: '1.21.4', privacy: 'invite-only', maxPlayers: 2 },
    })
    assert.equal(c.status, 200)
    const sid = c.json.session.id
    assert.ok(c.json.relay.hostToken)

    // Non-host cannot heartbeat or refresh
    assert.equal((await api('/api/world-share/heartbeat', { method: 'POST', token: 'tok-u-friend', body: { sessionId: sid } })).status, 403)
    assert.equal((await api('/api/world-share/refresh-host-token', { method: 'POST', token: 'tok-u-friend', body: { sessionId: sid } })).status, 403)
    assert.equal((await api('/api/world-share/refresh-host-token', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid } })).status, 200)

    // Reject stranger, blocked friend, and self
    assert.equal((await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-stranger' } })).status, 403)
    assert.equal((await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-blocked' } })).status, 403)
    assert.equal((await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-host' } })).status, 400)

    // Invite friend1 & prevent duplicate
    const i1 = await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-friend' } })
    assert.equal(i1.status, 200)
    const inv1 = i1.json.invite.id
    assert.equal((await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-friend' } })).status, 409)

    // Invite friend2 (for capacity check)
    const i2 = await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-friend2' } })
    const inv2 = i2.json.invite.id

    // Wrong account cannot use friend1's invite
    assert.equal((await api('/api/world-share/join', { method: 'POST', token: 'tok-u-stranger', body: { inviteId: inv1 } })).status, 403)

    // Pause blocks join
    await api('/api/world-share/pause', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, paused: true } })
    assert.equal((await api('/api/world-share/join', { method: 'POST', token: 'tok-u-friend', body: { inviteId: inv1 } })).status, 409)
    await api('/api/world-share/pause', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, paused: false } })

    // Friend1 joins (fills 2/2 capacity)
    const j1 = await api('/api/world-share/join', { method: 'POST', token: 'tok-u-friend', body: { inviteId: inv1 } })
    assert.equal(j1.status, 200)
    assert.ok(j1.json.relay.guestToken)
    // Must not leak host home IP
    assert.equal(j1.json.hostIp, undefined)

    // Friend2 rejected because maxPlayers=2 is full
    assert.equal((await api('/api/world-share/join', { method: 'POST', token: 'tok-u-friend2', body: { inviteId: inv2 } })).status, 409)

    // Revoke inv2 & confirm blocked
    assert.equal((await api('/api/world-share/revoke', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, inviteId: inv2 } })).status, 200)
    assert.equal((await api('/api/world-share/join', { method: 'POST', token: 'tok-u-friend2', body: { inviteId: inv2 } })).status, 403)

    // Kick frees capacity
    assert.equal((await api('/api/world-share/kick', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, guestUid: 'u-friend' } })).status, 200)

    // Stop invalidates session completely
    assert.equal((await api('/api/world-share/stop', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid } })).status, 200)
    assert.equal((await api('/api/world-share/join', { method: 'POST', token: 'tok-u-friend', body: { inviteId: inv1 } })).status, 410)
  } finally {
    await close()
  }
})

test('party API enforces leadership, friendship, promote, kick, leave, and disband', async () => {
  const fix = makeFixture()
  const { api, close } = await startApi(fix)
  try {
    assert.equal((await api('/api/party/create', { method: 'POST', token: 'tok-u-host' })).status, 200)
    assert.equal((await api('/api/party/invite', { method: 'POST', token: 'tok-u-host', body: { friendUid: 'u-stranger' } })).status, 403)
    const invRes = await api('/api/party/invite', { method: 'POST', token: 'tok-u-host', body: { friendUid: 'u-friend' } })
    assert.equal(invRes.status, 200)

    const friendList = await api('/api/party', { token: 'tok-u-friend' })
    assert.equal(friendList.json.invites.length, 1)
    const pInvId = friendList.json.invites[0].id

    const acc = await api('/api/party/respond', { method: 'POST', token: 'tok-u-friend', body: { inviteId: pInvId, action: 'accept' } })
    assert.equal(acc.status, 200)
    assert.equal(acc.json.party.members.length, 2)

    // Non-leader cannot kick or promote
    assert.equal((await api('/api/party/kick', { method: 'POST', token: 'tok-u-friend', body: { memberUid: 'u-host' } })).status, 403)
    assert.equal((await api('/api/party/promote', { method: 'POST', token: 'tok-u-host', body: { memberUid: 'u-friend' } })).status, 200)
    // New leader can disband
    assert.equal((await api('/api/party/disband', { method: 'POST', token: 'tok-u-friend' })).status, 200)
    assert.equal((await api('/api/party', { token: 'tok-u-host' })).json.party, null)
  } finally {
    await close()
  }
})

test('live backend API -> Go abyss-relay integration (tcp forward, single-guest kick, stop)', async (t) => {
  const relayBin = '/tmp/abyss-relay'
  if (!fs.existsSync(relayBin)) {
    t.skip('Build relay-server to /tmp/abyss-relay to run live 3-tier integration test')
    return
  }
  const hostPort = await getFreePort()
  const guestPort = await getFreePort()
  const healthPort = await getFreePort()
  const adminPort = await getFreePort()

  const proc = spawn(relayBin, ['--dev-insecure-loopback'], {
    env: {
      ...process.env,
      RELAY_SIGNING_SECRET: SECRET,
      RELAY_ADMIN_SECRET: ADMIN_SECRET,
      RELAY_HOST_ADDR: `127.0.0.1:${hostPort}`,
      RELAY_GUEST_ADDR: `127.0.0.1:${guestPort}`,
      RELAY_HEALTH_ADDR: `127.0.0.1:${healthPort}`,
      RELAY_ADMIN_ADDR: `127.0.0.1:${adminPort}`,
    },
    stdio: 'ignore',
  })

  const fix = makeFixture()
  const { api, close } = await startApi(fix, {
    hostPort,
    guestPort,
    healthUrl: `http://127.0.0.1:${healthPort}`,
    adminUrl: `http://127.0.0.1:${adminPort}`,
  })

  const sockets = []
  try {
    // Wait for Go relay healthz
    let ready = false
    for (let i = 0; i < 40; i++) {
      const h = await api('/api/world-share/health')
      if (h.json.relayAvailable) { ready = true; break }
      await new Promise((r) => setTimeout(r, 50))
    }
    assert.equal(ready, true)

    // 1. Host creates session via backend API
    const c = await api('/api/world-share/create', {
      method: 'POST', token: 'tok-u-host',
      body: { worldName: '3TierSMP', mcVersion: '1.21.4', privacy: 'invite-only', maxPlayers: 4 },
    })
    const sid = c.json.session.id
    const hostTok = c.json.relay.hostToken

    // 2. Host connects to Go relay with backend-signed hostToken
    const hostSock = net.connect(hostPort, '127.0.0.1')
    sockets.push(hostSock)
    await new Promise((res, rej) => {
      hostSock.once('connect', () => {
        hostSock.write(`HOST_HELLO ${hostTok}\n`)
      })
      hostSock.once('data', (d) => {
        if (d.toString('utf8').startsWith('OK ')) res()
        else rej(new Error(`host hello failed: ${d.toString('utf8')}`))
      })
      hostSock.once('error', rej)
    })

    // 3. Backend invites friend and friend calls /join to get guestToken
    const inv = await api('/api/world-share/invite', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, friendUid: 'u-friend' } })
    const join = await api('/api/world-share/join', { method: 'POST', token: 'tok-u-friend', body: { inviteId: inv.json.invite.id } })
    assert.equal(join.status, 200)

    const guestSock = net.connect(guestPort, '127.0.0.1')
    sockets.push(guestSock)
    await new Promise((res, rej) => {
      guestSock.once('connect', () => guestSock.write(`GUEST_HELLO ${join.json.relay.guestToken}\n`))
      guestSock.once('data', (d) => {
        if (d.toString('utf8').trim() === 'OK') res()
        else rej(new Error(`guest hello failed: ${d.toString('utf8')}`))
      })
      guestSock.once('error', rej)
    })

    // 4. Kick via backend API MUST immediately disconnect live TCP guestSock on Go relay
    const closedPromise = new Promise((res) => guestSock.once('close', () => res(true)))
    const kickRes = await api('/api/world-share/kick', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid, guestUid: 'u-friend' } })
    assert.equal(kickRes.status, 200)
    assert.equal(await Promise.race([closedPromise, new Promise((r) => setTimeout(() => r(false), 2000))]), true)

    // 5. Stop via backend API drops relay session count to 0
    await api('/api/world-share/stop', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid } })
    const after = await api('/api/world-share/health')
    assert.equal(after.json.activeSessions, 0)
  } finally {
    for (const s of sockets) s.destroy()
    await close()
    proc.kill('SIGTERM')
  }
})

function makeHs256Jwt(claims, secret, header = { alg: 'HS256', typ: 'JWT' }) {
  const h = Buffer.from(JSON.stringify(header)).toString('base64url')
  const p = Buffer.from(JSON.stringify(claims)).toString('base64url')
  const s = crypto.createHmac('sha256', secret).update(`${h}.${p}`).digest('base64url')
  return `${h}.${p}.${s}`
}

test('Supabase HS256 JWT verification validates authentic tokens and rejects invalid/expired/tampered ones', () => {
  const jwtSecret = 'test-supabase-jwt-secret-at-least-32-bytes-long!'
  const now = Math.floor(Date.now() / 1000)

  const valid = makeHs256Jwt({
    sub: '11111111-1111-1111-1111-111111111111',
    role: 'authenticated',
    email: 'a@example.com',
    user_metadata: { username: 'AbyssHost' },
    exp: now + 300,
  }, jwtSecret)
  const parsed = verifySupabaseJwtHs256(valid, jwtSecret, now)
  assert.equal(parsed?.id, '11111111-1111-1111-1111-111111111111')
  assert.equal(parsed?.username, 'AbyssHost')

  // Expired
  const expired = makeHs256Jwt({ sub: 'u1', role: 'authenticated', exp: now - 10 }, jwtSecret)
  assert.equal(verifySupabaseJwtHs256(expired, jwtSecret, now), null)

  // Tampered signature
  assert.equal(verifySupabaseJwtHs256(valid.slice(0, -4) + 'AAAA', jwtSecret, now), null)

  // Wrong alg ("none")
  const noneAlg = makeHs256Jwt({ sub: 'u1', role: 'authenticated', exp: now + 300 }, jwtSecret, { alg: 'none' })
  assert.equal(verifySupabaseJwtHs256(noneAlg, jwtSecret, now), null)

  // Wrong role ("anon")
  const anonRole = makeHs256Jwt({ sub: 'u1', role: 'anon', exp: now + 300 }, jwtSecret)
  assert.equal(verifySupabaseJwtHs256(anonRole, jwtSecret, now), null)

  // Missing sub
  const noSub = makeHs256Jwt({ role: 'authenticated', exp: now + 300 }, jwtSecret)
  assert.equal(verifySupabaseJwtHs256(noSub, jwtSecret, now), null)
})

test('SSE /api/world-share/events delivers live world_invite and world_invite_revoked events', async () => {
  const { server, api, close } = await startApi(makeFixture())
  const baseUrl = `http://127.0.0.1:${server.address().port}`

  try {
    const createRes = await api('/api/world-share/create', {
      method: 'POST',
      token: 'tok-u-host',
      body: { worldName: 'SSE World', mcVersion: '1.21.4', privacy: 'invite-only', maxPlayers: 4 },
    })
    assert.equal(createRes.status, 200)
    const sid = createRes.json.session.id

    // Connect friend SSE stream
    const ac = new AbortController()
    const ssePromise = fetch(`${baseUrl}/api/world-share/events`, {
      headers: { Authorization: 'Bearer tok-u-friend' },
      signal: ac.signal,
    }).then(async (res) => {
      assert.equal(res.status, 200)
      assert.match(res.headers.get('content-type') || '', /text\/event-stream/)
      const reader = res.body.getReader()
      const dec = new TextDecoder()
      let buf = ''
      while (!buf.includes('world_invite_revoked')) {
        const { value, done } = await reader.read()
        if (done) break
        buf += dec.decode(value, { stream: true })
      }
      ac.abort()
      return buf
    }).catch((err) => {
      if (err?.name === 'AbortError') return ''
      throw err
    })

    // Brief yield to register SSE listener
    await new Promise((r) => setTimeout(r, 80))

    const inv = await api('/api/world-share/invite', {
      method: 'POST',
      token: 'tok-u-host',
      body: { sessionId: sid, friendUid: 'u-friend' },
    })
    assert.equal(inv.status, 200)

    const rev = await api('/api/world-share/revoke', {
      method: 'POST',
      token: 'tok-u-host',
      body: { sessionId: sid, inviteId: inv.json.invite.id },
    })
    assert.equal(rev.status, 200)

    const raw = await ssePromise
    assert.match(raw, /event: world_invite/)
    assert.match(raw, /SSE World/)
    assert.match(raw, /event: world_invite_revoked/)
  } finally {
    server.closeAllConnections?.()
    await close()
  }
})

test('friends-only world listing and join authorization enforce friendship, blocks, and privacy scope', async () => {
  const { server, api, close } = await startApi(makeFixture())
  try {
    // 1. Invite-only session MUST reject join by sessionId without invite
    const invOnly = await api('/api/world-share/create', {
      method: 'POST',
      token: 'tok-u-host',
      body: { worldName: 'Private Vault', mcVersion: '1.21.4', privacy: 'invite-only', maxPlayers: 4 },
    })
    assert.equal(invOnly.status, 200)
    const noInvAttempt = await api('/api/world-share/join', {
      method: 'POST',
      token: 'tok-u-friend',
      body: { sessionId: invOnly.json.session.id },
    })
    assert.equal(noInvAttempt.status, 403)

    // 2. Friends-only session MUST appear in friend's friendWorlds, NOT stranger/blocked
    const friendsOnly = await api('/api/world-share/create', {
      method: 'POST',
      token: 'tok-u-host',
      body: { worldName: 'Friends Hangout', mcVersion: '1.21.4', privacy: 'friends-only', maxPlayers: 4 },
    })
    assert.equal(friendsOnly.status, 200)
    const sid = friendsOnly.json.session.id

    const friendList = await api('/api/world-share', { token: 'tok-u-friend' })
    assert.equal(friendList.json.friendWorlds.length, 1)
    assert.equal(friendList.json.friendWorlds[0].sessionId, sid)

    const strangerList = await api('/api/world-share', { token: 'tok-u-stranger' })
    assert.equal(strangerList.json.friendWorlds.length, 0)

    const blockedList = await api('/api/world-share', { token: 'tok-u-blocked' })
    assert.equal(blockedList.json.friendWorlds.length, 0)

    // 3. Verified friend joins with sessionId only (no prior invite required)
    const okJoin = await api('/api/world-share/join', {
      method: 'POST',
      token: 'tok-u-friend',
      body: { sessionId: sid },
    })
    assert.equal(okJoin.status, 200)
    assert.ok(okJoin.json.relay.guestToken)

    // 4. Stranger and blocked friend rejected (403)
    const strangerJoin = await api('/api/world-share/join', {
      method: 'POST',
      token: 'tok-u-stranger',
      body: { sessionId: sid },
    })
    assert.equal(strangerJoin.status, 403)

    const blockedJoin = await api('/api/world-share/join', {
      method: 'POST',
      token: 'tok-u-blocked',
      body: { sessionId: sid },
    })
    assert.equal(blockedJoin.status, 403)
  } finally {
    server.closeAllConnections?.()
    await close()
  }
})

test('createSupabaseStore sends exact pxevwfkhrlesfsllsoqm PostgREST queries and service_role auth', async () => {
  const calls = []
  const fakeFetch = async (url, init = {}) => {
    calls.push({ url: String(url), method: init.method || 'GET', auth: init.headers?.Authorization, prefer: init.headers?.Prefer })
    if (String(url).includes('/rest/v1/friendships?')) {
      return new Response(JSON.stringify([{ user_low: 'a', user_high: 'b' }]), { status: 200 })
    }
    if (String(url).includes('/rest/v1/user_blocks?')) {
      return new Response(JSON.stringify([]), { status: 200 })
    }
    if (String(url).includes('/rest/v1/world_session_guests?')) {
      return new Response(JSON.stringify([{ session_id: 's1', guest_uid: 'b', state: 'joining' }]), { status: 201 })
    }
    return new Response(JSON.stringify([]), { status: 200 })
  }

  const store = createSupabaseStore({
    supabaseUrl: 'https://example.supabase.co',
    serviceRoleKey: 'srk-test-value',
    fetchImpl: fakeFetch,
  })

  // Must order user_low < user_high regardless of argument order
  assert.equal(await store.areFriends('b', 'a'), true)
  assert.equal(calls[0].url, 'https://example.supabase.co/rest/v1/friendships?user_low=eq.a&user_high=eq.b&select=user_low&limit=1')
  assert.equal(calls[0].auth, 'Bearer srk-test-value')

  assert.equal(await store.isBlocked('a', 'b'), false)
  assert.match(calls[1].url, /\/rest\/v1\/user_blocks\?or=/)

  await store.upsertGuest({ sessionId: 's1', guestUid: 'b', mcUsername: 'Bob', state: 'joining' })
  assert.match(calls[2].url, /on_conflict=session_id,guest_uid/)
  assert.match(calls[2].prefer, /merge-duplicates/)
})

test('P2P ICE signaling enforces auth, sanitizes candidates, isolates peers, and cleans up on stop', async () => {
  const { server, api, close } = await startApi(makeFixture())
  try {
    const create = await api('/api/world-share/create', {
      method: 'POST',
      token: 'tok-u-host',
      body: { worldName: 'P2P World', mcVersion: '1.21.4', privacy: 'friends-only', maxPlayers: 4 },
    })
    assert.equal(create.status, 200)
    const sid = create.json.session.id
    const now = Date.now()

    // Host publishes mix of valid + dup + wildcard + expired + invalid candidates
    const pubHost = await api('/api/world-share/signal/candidates', {
      method: 'POST',
      token: 'tok-u-host',
      body: {
        sessionId: sid,
        candidates: [
          { type: 'host', ip: '192.168.1.10', port: 50000, priority: 200, expiresAtMs: now + 30_000 },
          { type: 'host', ip: '192.168.1.10', port: 50000, priority: 100, expiresAtMs: now + 30_000 },
          { type: 'host', ip: '0.0.0.0', port: 50001, priority: 100, expiresAtMs: now + 30_000 },
          { type: 'srflx', ip: '203.0.113.9', port: 51234, priority: 150, expiresAtMs: now - 1000 },
          { type: 'srflx', ip: '203.0.113.9', port: 51235, priority: 150, expiresAtMs: now + 30_000 },
        ],
      },
    })
    assert.equal(pubHost.status, 200)
    assert.equal(pubHost.json.accepted, 2)

    // Stranger & blocked user MUST be rejected (403)
    const strangerRead = await api(`/api/world-share/signal?sessionId=${sid}`, { token: 'tok-u-stranger' })
    assert.equal(strangerRead.status, 403)
    const blockedPost = await api('/api/world-share/signal/candidates', {
      method: 'POST',
      token: 'tok-u-blocked',
      body: { sessionId: sid, candidates: [] },
    })
    assert.equal(blockedPost.status, 403)

    // Verified friend reads host's sanitized candidates
    const friendRead = await api(`/api/world-share/signal?sessionId=${sid}`, { token: 'tok-u-friend' })
    assert.equal(friendRead.status, 200)
    assert.equal(friendRead.json.peers['u-host'].length, 2)

    // Stop wipes signaling candidates cleanly
    await api('/api/world-share/stop', { method: 'POST', token: 'tok-u-host', body: { sessionId: sid } })
    const afterStop = await api(`/api/world-share/signal?sessionId=${sid}`, { token: 'tok-u-friend' })
    assert.equal(afterStop.status, 404)
  } finally {
    server.closeAllConnections?.()
    await close()
  }
})




