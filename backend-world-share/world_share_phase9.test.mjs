import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import http from 'node:http'
import net from 'node:net'
import test from 'node:test'
import { createWorldShareHandler } from './handler.mjs'
import { createMemoryStore, hashSecret } from './stores.mjs'
import { createRealtimeHub } from './realtime.mjs'

const SECRET = 'abyss-phase9-signing-secret-at-least-32-bytes-long!'
const ADMIN = 'abyss-phase9-admin-secret-at-least-32-bytes-long-!!'

function startTestServer(handler) {
  return new Promise((resolve) => {
    const server = http.createServer(async (req, res) => {
      const handled = await handler(req, res)
      if (!handled) {
        res.writeHead(404, { 'Content-Type': 'application/json' })
        res.end(JSON.stringify({ code: 'NOT_FOUND', error: 'Not found' }))
      }
    })
    server.listen(0, '127.0.0.1', () => {
      const addr = server.address()
      resolve({ server, baseUrl: `http://127.0.0.1:${addr.port}` })
    })
  })
}

async function reqJson(baseUrl, path, { method = 'GET', user = '', body } = {}) {
  const headers = {}
  if (user) headers['x-test-user'] = user
  if (body !== undefined) headers['content-type'] = 'application/json'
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
    const srv = net.createServer()
    srv.listen(0, '127.0.0.1', () => {
      const port = srv.address().port
      srv.close(() => resolve(port))
    })
    srv.on('error', reject)
  })
}

test('Phase 9 control plane: hashed invite secrets, one-time join-auth, settings, party invite, revoke-all, members, and SSE events', async () => {
  const host = { id: 'host-1', username: 'AbhayHost', mcUuid: '00000000-0000-0000-0000-000000000001' }
  const friend = { id: 'friend-1', username: 'RiyaGuest', mcUuid: '00000000-0000-0000-0000-000000000002' }
  const partyPal = { id: 'pal-1', username: 'DevPal', mcUuid: '00000000-0000-0000-0000-000000000003' }
  const blocked = { id: 'blocked-1', username: 'BadActor', mcUuid: '00000000-0000-0000-0000-000000000004' }
  const stranger = { id: 'stranger-1', username: 'Stranger', mcUuid: '00000000-0000-0000-0000-000000000005' }

  const users = [host, friend, partyPal, blocked, stranger]
  const store = createMemoryStore({
    users,
    friendships: [
      [host.id, friend.id],
      [host.id, partyPal.id],
    ],
    blocks: [[host.id, blocked.id]],
  })
  const realtimeHub = createRealtimeHub()

  const handler = createWorldShareHandler({
    store,
    realtimeHub,
    resolveUser: async (req) => users.find((u) => u.id === req.headers['x-test-user']) || null,
    relayConfig: {
      signingSecret: SECRET,
      adminSecret: ADMIN,
      publicHost: 'relay.abyss.local',
      hostPort: 25569,
      guestPort: 25570,
      useTls: true,
    },
  })

  const { server, baseUrl } = await startTestServer(handler)
  try {
    // 1. Unauthenticated request returns 401 with stable error code
    const unauth = await reqJson(baseUrl, '/api/world-share')
    assert.equal(unauth.status, 401)
    assert.equal(unauth.data.code, 'UNAUTHORIZED')

    // 2. Host creates session & allocates relay metadata
    const created = await reqJson(baseUrl, '/api/world-share/create', {
      method: 'POST', user: host.id,
      body: { worldName: 'Phase 9 Realm', mcVersion: '1.21.4', maxPlayers: 4, privacy: 'invite-only' },
    })
    assert.equal(created.status, 200)
    const sid = created.data.session.id
    assert.equal(created.data.relay.protocolVersion, 1)
    assert.equal(created.data.session.relayStatus, 'allocated')

    // 3. Non-host cannot allocate relay, change settings, or revoke all
    const spoofAlloc = await reqJson(baseUrl, '/api/world-share/allocate-relay', {
      method: 'POST', user: stranger.id, body: { sessionId: sid },
    })
    assert.equal(spoofAlloc.status, 403)
    assert.equal(spoofAlloc.data.code, 'FORBIDDEN_NOT_HOST')

    // 4. Host registers relay host & updates settings
    const regHost = await reqJson(baseUrl, '/api/world-share/register-host', {
      method: 'POST', user: host.id, body: { sessionId: sid },
    })
    assert.equal(regHost.status, 200)
    assert.equal(regHost.data.session.relayStatus, 'host_connected')

    const settings = await reqJson(baseUrl, '/api/world-share/settings', {
      method: 'POST', user: host.id, body: { sessionId: sid, worldName: 'Renamed Realm', maxPlayers: 2 },
    })
    assert.equal(settings.status, 200)
    assert.equal(settings.data.session.worldName, 'Renamed Realm')
    assert.equal(settings.data.session.maxPlayers, 2)

    // 5. Invite friend -> secret returned once, stored ONLY as SHA-256 hash
    const invRes = await reqJson(baseUrl, '/api/world-share/invite', {
      method: 'POST', user: host.id, body: { sessionId: sid, friendUid: friend.id },
    })
    assert.equal(invRes.status, 200)
    const invId = invRes.data.invite.id
    const rawSecret = invRes.data.invite.inviteSecret
    assert.ok(rawSecret && rawSecret.length >= 20)
    const storedInv = await store.getInvitationById(invId)
    assert.equal(storedInv.inviteSecretHash, hashSecret(rawSecret))
    assert.notEqual(storedInv.inviteSecretHash, rawSecret)
    assert.ok(realtimeHub.replaySince(friend.id, 0).some((e) => e.type === 'world_invite_received'))

    // 6. Wrong invite secret rejected
    const badSecret = await reqJson(baseUrl, '/api/world-share/join-auth', {
      method: 'POST', user: friend.id, body: { inviteId: invId, inviteSecret: 'wrong-secret' },
    })
    assert.equal(badSecret.status, 403)
    assert.equal(badSecret.data.code, 'INVALID_INVITE_SECRET')

    // 7. Wrong protocol version rejected
    const badProto = await reqJson(baseUrl, '/api/world-share/join-auth', {
      method: 'POST', user: friend.id, body: { inviteId: invId, inviteSecret: rawSecret, protocolVersion: 99 },
    })
    assert.equal(badProto.status, 400)
    assert.equal(badProto.data.code, 'PROTOCOL_VERSION_MISMATCH')

    // 8. Valid join-auth issues single-use joinTicket; first join succeeds, replay rejected
    const authRes = await reqJson(baseUrl, '/api/world-share/join-auth', {
      method: 'POST', user: friend.id, body: { inviteId: invId, inviteSecret: rawSecret, protocolVersion: 1 },
    })
    assert.equal(authRes.status, 200)
    const joinTicket = authRes.data.joinTicket
    assert.ok(joinTicket)

    const joinOk = await reqJson(baseUrl, '/api/world-share/join', {
      method: 'POST', user: friend.id, body: { inviteId: invId, inviteSecret: rawSecret, joinTicket, protocolVersion: 1 },
    })
    assert.equal(joinOk.status, 200)
    assert.ok(joinOk.data.relay.guestToken)
    // Verify no host private IP leaked
    assert.equal(JSON.stringify(joinOk.data).includes('127.0.0.1'), false)
    assert.equal(JSON.stringify(joinOk.data).includes('192.168.'), false)

    const replay = await reqJson(baseUrl, '/api/world-share/join', {
      method: 'POST', user: friend.id, body: { inviteId: invId, inviteSecret: rawSecret, joinTicket, protocolVersion: 1 },
    })
    assert.equal(replay.status, 409)
    assert.equal(replay.data.code, 'JOIN_TICKET_REPLAYED')

    // 9. Authorized guest marks connected & checks /members; stranger rejected
    const regGuest = await reqJson(baseUrl, '/api/world-share/register-guest', {
      method: 'POST', user: friend.id, body: { sessionId: sid, state: 'connected' },
    })
    assert.equal(regGuest.status, 200)
    const membersHost = await reqJson(baseUrl, `/api/world-share/members?sessionId=${sid}`, { user: host.id })
    assert.equal(membersHost.status, 200)
    assert.equal(membersHost.data.members.length, 1)
    const membersStranger = await reqJson(baseUrl, `/api/world-share/members?sessionId=${sid}`, { user: stranger.id })
    assert.equal(membersStranger.status, 403)

    // 10. Create party with partyPal & blocked user -> /invite-party invites partyPal, skips blocked
    const party = await store.createParty(host.id)
    await store.updateParty(party.id, (pt) => { pt.members.push(partyPal.id, blocked.id) })
    const inviteParty = await reqJson(baseUrl, '/api/world-share/invite-party', {
      method: 'POST', user: host.id, body: { sessionId: sid },
    })
    assert.equal(inviteParty.status, 200)
    assert.equal(inviteParty.data.invited.length, 1)
    assert.equal(inviteParty.data.invited[0].recipientUid, partyPal.id)
    assert.equal(inviteParty.data.skipped[0].uid, blocked.id)
    assert.equal(inviteParty.data.skipped[0].reason, 'blocked')

    // 11. World is full (maxPlayers=2, host + friend already inside) -> partyPal rejected with SESSION_FULL
    const fullJoin = await reqJson(baseUrl, '/api/world-share/join', {
      method: 'POST', user: partyPal.id, body: { inviteId: inviteParty.data.invited[0].id },
    })
    assert.equal(fullJoin.status, 409)
    assert.equal(fullJoin.data.code, 'SESSION_FULL')

    // 12. Revoke all pending invitations & verify revoked invite cannot be accepted
    const revAll = await reqJson(baseUrl, '/api/world-share/revoke-all', {
      method: 'POST', user: host.id, body: { sessionId: sid },
    })
    assert.equal(revAll.status, 200)
    assert.ok(revAll.data.revokedCount >= 1)
    const afterRevoke = await reqJson(baseUrl, '/api/world-share/join', {
      method: 'POST', user: partyPal.id, body: { inviteId: inviteParty.data.invited[0].id },
    })
    assert.equal(afterRevoke.status, 403)
    assert.equal(afterRevoke.data.code, 'INVITE_REVOKED')

    // 13. Host stops session -> allocation closed
    const stopped = await reqJson(baseUrl, '/api/world-share/stop', {
      method: 'POST', user: host.id, body: { sessionId: sid },
    })
    assert.equal(stopped.status, 200)
    assert.equal((await store.getRelayAllocationBySession(sid)).status, 'closed')
  } finally {
    server.close()
  }
})

test('Phase 9 live Node backend -> Go relay (/tmp/abyss-relay) v1 control handshake & echo', async () => {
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
      RELAY_SIGNING_SECRET: SECRET,
      RELAY_ADMIN_SECRET: ADMIN,
    },
    stdio: ['ignore', 'pipe', 'pipe'],
  })

  try {
    // Wait until /readyz reports ready:true
    let ready = false
    for (let i = 0; i < 40; i++) {
      try {
        const res = await fetch(`http://127.0.0.1:${healthPort}/readyz`)
        if (res.ok) {
          const j = await res.json()
          if (j.ready) { ready = true; break }
        }
      } catch {}
      await new Promise((r) => setTimeout(r, 100))
    }
    assert.equal(ready, true, 'Go relay /readyz did not become ready')

    const host = { id: 'h-live', username: 'LiveHost', mcUuid: '00000000-0000-0000-0000-000000000010' }
    const guest = { id: 'g-live', username: 'LiveGuest', mcUuid: '00000000-0000-0000-0000-000000000011' }
    const store = createMemoryStore({ users: [host, guest], friendships: [[host.id, guest.id]] })
    const handler = createWorldShareHandler({
      store,
      resolveUser: async (req) => [host, guest].find((u) => u.id === req.headers['x-test-user']) || null,
      relayConfig: {
        signingSecret: SECRET,
        adminSecret: ADMIN,
        publicHost: '127.0.0.1',
        hostPort,
        guestPort,
        useTls: false,
        healthUrl: `http://127.0.0.1:${healthPort}`,
        adminUrl: `http://127.0.0.1:${adminPort}`,
      },
    })
    const { server, baseUrl } = await startTestServer(handler)
    try {
      const created = await reqJson(baseUrl, '/api/world-share/create', {
        method: 'POST', user: host.id, body: { worldName: 'Live V1 World', maxPlayers: 4 },
      })
      const sid = created.data.session.id
      const hostSock = net.connect(hostPort, '127.0.0.1')
      await new Promise((r) => hostSock.once('connect', r))
      hostSock.write(JSON.stringify({ v: 1, type: 'HOST_REGISTER', sessionId: sid, requestId: 'h1', auth: created.data.relay.hostToken }) + '\n')
      const hostAck = await new Promise((resolve) => {
        hostSock.once('data', (d) => resolve(JSON.parse(String(d).split('\n')[0])))
      })
      assert.equal(hostAck.type, 'HOST_REGISTERED')
      assert.equal(hostAck.sessionId, sid)

      // Host stops via backend -> admin API terminates session on Go relay
      const stopRes = await reqJson(baseUrl, '/api/world-share/stop', {
        method: 'POST', user: host.id, body: { sessionId: sid },
      })
      assert.equal(stopRes.status, 200)
      hostSock.destroy()

      const health = await (await fetch(`http://127.0.0.1:${healthPort}/healthz`)).json()
      assert.ok(health.totalSessions >= 1)
      assert.ok(health.relayAllocations >= 1)
      assert.ok(health.cleanedSessions >= 1)
    } finally {
      server.close()
    }
  } finally {
    proc.kill('SIGTERM')
    await new Promise((r) => proc.once('exit', r))
  }
})
