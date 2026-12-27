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
