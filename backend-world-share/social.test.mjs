import test from 'node:test'
import assert from 'node:assert/strict'
import http from 'node:http'
import { createSocialMemoryStore } from './social-store.mjs'
import { createSocialHandler } from './social-handler.mjs'
import { createRealtimeHub } from './realtime.mjs'

function makeTestServer({ users, friendships = [], blocks = [], nowFn = () => Date.now(), rateLimits = {} } = {}) {
  const store = createSocialMemoryStore({ users, friendships, blocks, nowFn })
  const hub = createRealtimeHub({ heartbeatMs: 60_000 })
  const tokens = new Map(users.map((u) => [`tok_${u.id}`, u]))
  const handler = createSocialHandler({
    store,
    realtimeHub: hub,
    rateLimits,
    resolveUser: async (req) => {
      const auth = String(req.headers.authorization || '')
      if (!auth.startsWith('Bearer ')) return null
      return tokens.get(auth.slice(7).trim()) || null
    },
  })
  const server = http.createServer(async (req, res) => {
    const ok = await handler(req, res)
    if (!ok) {
      res.writeHead(404, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ code: 'NOT_FOUND', error: 'Not found' }))
    }
  })
  return { server, store, hub }
}

async function listen(server) {
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  const { port } = server.address()
  return `http://127.0.0.1:${port}`
}

async function reqJson(base, path, { method = 'GET', uid = null, body = undefined } = {}) {
  const headers = { Accept: 'application/json' }
  if (uid) headers.Authorization = `Bearer tok_${uid}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const res = await fetch(`${base}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : (typeof body === 'string' ? body : JSON.stringify(body)),
  })
  const json = await res.json()
  return { status: res.status, json }
}

test('Two-Account E2E: full friends -> chat -> receipts -> party -> leadership -> block -> reconnect recovery', async () => {
  const users = [
    { id: 'u-alice', username: 'Alice', displayName: 'Alice Craft', email: 'alice-secret@example.com' },
    { id: 'u-bob', username: 'Bob', displayName: 'Bob Builder', email: 'bob-secret@example.com' },
    { id: 'u-eve', username: 'Eve', displayName: 'Eve Stranger', email: 'eve-secret@example.com' },
  ]
  const { server, hub } = makeTestServer({ users })
  const base = await listen(server)
  try {
    // 1. Account A sends friend request to Account B
    const fr = await reqJson(base, '/api/friends/request', { method: 'POST', uid: 'u-alice', body: { ref: 'Bob' } })
    assert.equal(fr.status, 201)
    const reqId = fr.json.request.id

    // 2. Account B receives request (and pendingCount == 1)
    const bReqs = await reqJson(base, '/api/friends/requests', { uid: 'u-bob' })
    assert.equal(bReqs.status, 200)
    assert.equal(bReqs.json.pendingCount, 1)
    assert.equal(bReqs.json.incoming[0].id, reqId)

    // 3. Account B accepts request
    const acc = await reqJson(base, '/api/friends/respond', { method: 'POST', uid: 'u-bob', body: { requestId: reqId, action: 'accept' } })
    assert.equal(acc.status, 200)
    assert.equal(acc.json.request.status, 'accepted')

    // 4. Both accounts see friendship (and ZERO private emails leaked)
    const aFriends = await reqJson(base, '/api/friends', { uid: 'u-alice' })
    const bFriends = await reqJson(base, '/api/friends', { uid: 'u-bob' })
    assert.equal(aFriends.json.friends.length, 1)
    assert.equal(bFriends.json.friends.length, 1)
    assert.equal(aFriends.json.friends[0].username, 'Bob')
    assert.equal(JSON.stringify(aFriends.json).includes('bob-secret@example.com'), false)

    // 5. Account A sends message (receipt starts strictly as 'sent', NOT 'delivered')
    const sent = await reqJson(base, '/api/messages/send', {
      method: 'POST',
      uid: 'u-alice',
      body: { toUid: 'u-bob', body: 'Hey Bob, ready for Abyss?', clientMsgId: 'cmsg-1' },
    })
    assert.equal(sent.status, 201)
    assert.equal(sent.json.message.status, 'sent')
    const msgId = sent.json.message.id

    // Idempotent duplicate send returns same message without creating duplicate
    const dup = await reqJson(base, '/api/messages/send', {
      method: 'POST',
      uid: 'u-alice',
      body: { toUid: 'u-bob', body: 'Hey Bob, ready for Abyss?', clientMsgId: 'cmsg-1' },
    })
    assert.equal(dup.status, 200)
    assert.equal(dup.json.duplicate, true)
    assert.equal(dup.json.message.id, msgId)

    // 6. Account B receives message & verifies Eve CANNOT read it
    const bHist = await reqJson(base, '/api/messages/history?peerUid=u-alice', { uid: 'u-bob' })
    assert.equal(bHist.json.messages.length, 1)
    assert.equal(bHist.json.messages[0].id, msgId)
    const eveRead = await reqJson(base, `/api/messages/history?conversationId=${sent.json.message.conversationId}`, { uid: 'u-eve' })
    assert.equal(eveRead.status, 403)

    // 7. Account B marks delivered then read
    const deliv = await reqJson(base, '/api/messages/delivered', { method: 'POST', uid: 'u-bob', body: { messageIds: [msgId] } })
    assert.equal(deliv.json.updated, 1)
    const readRes = await reqJson(base, '/api/messages/read', { method: 'POST', uid: 'u-bob', body: { peerUid: 'u-alice' } })
    assert.equal(readRes.status, 200)
    assert.equal(readRes.json.updatedMessageIds.includes(msgId), true)

    // 8. Account A verifies 'read' status
    const aHist = await reqJson(base, '/api/messages/history?peerUid=u-bob', { uid: 'u-alice' })
    assert.equal(aHist.json.messages[0].status, 'read')
    assert.ok(aHist.json.messages[0].readAt)

    // 9–12. Party create -> invite -> accept -> both see membership
    const pCreate = await reqJson(base, '/api/party/create', { method: 'POST', uid: 'u-alice', body: {} })
    assert.equal(pCreate.status, 200)
    assert.equal(pCreate.json.party.status, 'active')
    const pInv = await reqJson(base, '/api/party/invite', { method: 'POST', uid: 'u-alice', body: { friendUid: 'u-bob' } })
    assert.equal(pInv.status, 200)
    const bPartyInv = await reqJson(base, '/api/party', { uid: 'u-bob' })
    assert.equal(bPartyInv.json.invites.length, 1)
    const pAcc = await reqJson(base, '/api/party/respond', {
      method: 'POST',
      uid: 'u-bob',
      body: { inviteId: bPartyInv.json.invites[0].id, action: 'accept' },
    })
    assert.equal(pAcc.status, 200)
    assert.equal(pAcc.json.party.members.length, 2)

    // 13. Account A transfers leadership to Bob
    const prom = await reqJson(base, '/api/party/promote', { method: 'POST', uid: 'u-alice', body: { memberUid: 'u-bob' } })
    assert.equal(prom.json.party.leaderUid, 'u-bob')

    // 14. Account B (now leader) leaves -> deterministic succession back to Alice
    const leave = await reqJson(base, '/api/party/leave', { method: 'POST', uid: 'u-bob', body: {} })
    assert.equal(leave.json.party, null)
    const aAfter = await reqJson(base, '/api/party', { uid: 'u-alice' })
    assert.equal(aAfter.json.party.leaderUid, 'u-alice')

    // 15–16. Account A blocks Account B -> blocked actions MUST be rejected
    const blk = await reqJson(base, '/api/blocks/add', { method: 'POST', uid: 'u-alice', body: { targetUid: 'u-bob' } })
    assert.equal(blk.status, 200)
    const blkMsg = await reqJson(base, '/api/messages/send', { method: 'POST', uid: 'u-bob', body: { toUid: 'u-alice', body: 'bypass' } })
    assert.equal(blkMsg.status, 403)
    assert.equal(blkMsg.json.code, 'USER_BLOCKED')
    const blkReq = await reqJson(base, '/api/friends/request', { method: 'POST', uid: 'u-bob', body: { ref: 'u-alice' } })
    assert.equal(blkReq.status, 403)
    const blkParty = await reqJson(base, '/api/party/invite', { method: 'POST', uid: 'u-alice', body: { friendUid: 'u-bob' } })
    assert.equal(blkParty.status, 403)

    // 17–19. Reconnect recovery: persistent state & Last-Event-ID replay both work
    const missedForBob = hub.replaySince('u-bob', 0)
    assert.ok(missedForBob.some((e) => e.type === 'message_created'))
    assert.ok(missedForBob.some((e) => e.type === 'party_member_joined'))
    // Eve NEVER receives Alice/Bob private events
    assert.equal(hub.replaySince('u-eve', 0).length, 0)

    const aNotifs = await reqJson(base, '/api/notifications', { uid: 'u-alice' })
    assert.ok(aNotifs.json.notifications.length >= 1)
    const aBlocked = await reqJson(base, '/api/blocks', { uid: 'u-alice' })
    assert.equal(aBlocked.json.blocked.length, 1)
  } finally {
    hub.closeAll()
    server.close()
  }
})

test('Security, auth, spoofing, rate-limit, cursor pagination, presence privacy, and party edge cases', async () => {
  let clock = 1_766_853_000_000
  const users = [
    { id: 'u1', username: 'PlayerOne', email: 'secret1@example.com', privacySettings: { showOnlineStatus: false, showLastSeen: false } },
    { id: 'u2', username: 'PlayerTwo', email: 'secret2@example.com' },
    { id: 'u3', username: 'PlayerThree', email: 'secret3@example.com' },
  ]
  const { server, store, hub } = makeTestServer({
    users,
    friendships: [['u1', 'u2'], ['u1', 'u3']],
    nowFn: () => clock,
    rateLimits: { friendReqPerMin: 2, searchPerMin: 2 },
  })
  const base = await listen(server)
  try {
    // Unauthenticated rejected fail-closed
    const noAuth = await reqJson(base, '/api/friends')
    assert.equal(noAuth.status, 401)

    // Oversized & malformed JSON rejected cleanly
    const badJson = await reqJson(base, '/api/messages/send', { method: 'POST', uid: 'u1', body: '{bad json' })
    assert.equal(badJson.status, 400)
    assert.equal(badJson.json.code, 'INVALID_JSON')

    const huge = await reqJson(base, '/api/messages/send', { method: 'POST', uid: 'u1', body: { toUid: 'u2', body: 'x'.repeat(70_000) } })
    assert.equal(huge.status, 413)

    // Self-request rejected
    const selfReq = await reqJson(base, '/api/friends/request', { method: 'POST', uid: 'u2', body: { ref: 'u2' } })
    assert.equal(selfReq.status, 400)
    assert.equal(selfReq.json.code, 'SELF_REQUEST')

    // Search rate limiting + zero email leakage
    const s1 = await reqJson(base, '/api/friends/search?q=player', { uid: 'u2' })
    assert.equal(s1.status, 200)
    assert.equal(JSON.stringify(s1.json).includes('secret1@example.com'), false)
    assert.equal((await reqJson(base, '/api/friends/search?q=player', { uid: 'u2' })).status, 200)
    assert.equal((await reqJson(base, '/api/friends/search?q=player', { uid: 'u2' })).status, 429)

    // Sender cannot spoof fromUid in message body; cursor pagination stays stable
    for (let i = 0; i < 5; i++) {
      clock += 100
      const r = await reqJson(base, '/api/messages/send', {
        method: 'POST',
        uid: 'u1',
        body: { toUid: 'u2', fromUid: 'u3', body: `msg-${i}` },
      })
      assert.equal(r.status, 201)
      assert.equal(r.json.message.fromUid, 'u1') // server ignores spoofed fromUid
    }
    const p1 = await reqJson(base, '/api/messages/history?peerUid=u2&limit=2', { uid: 'u1' })
    assert.equal(p1.json.messages.length, 2)
    assert.equal(p1.json.hasMore, true)
    assert.ok(p1.json.nextCursor)
    const p2 = await reqJson(base, `/api/messages/history?peerUid=u2&limit=2&before=${encodeURIComponent(p1.json.nextCursor)}`, { uid: 'u1' })
    assert.equal(p2.json.messages.length, 2)
    assert.notEqual(p1.json.messages[0].id, p2.json.messages[0].id)

    // Sender-only message delete
    const msgId = p1.json.messages[0].id
    assert.equal((await reqJson(base, '/api/messages/delete', { method: 'POST', uid: 'u2', body: { messageId: msgId } })).status, 403)
    assert.equal((await reqJson(base, '/api/messages/delete', { method: 'POST', uid: 'u1', body: { messageId: msgId } })).status, 200)

    // Presence privacy respected (u1 has showOnlineStatus=false, showLastSeen=false)
    await reqJson(base, '/api/presence', { method: 'POST', uid: 'u1', body: { status: 'in_minecraft', mcVersion: '1.21.4' } })
    const pCheck = await reqJson(base, '/api/presence?uids=u1', { uid: 'u2' })
    assert.equal(pCheck.json.presence.u1.online, false)
    assert.equal(pCheck.json.presence.u1.lastSeenAt, null)

    // Party unauthorized promote/kick & duplicate invite & cancel & stale cleanup
    await reqJson(base, '/api/party/create', { method: 'POST', uid: 'u1', body: { maxMembers: 2 } })
    await reqJson(base, '/api/party/invite', { method: 'POST', uid: 'u1', body: { friendUid: 'u2' } })
    assert.equal((await reqJson(base, '/api/party/invite', { method: 'POST', uid: 'u1', body: { friendUid: 'u2' } })).status, 409)
    const u1Party = await reqJson(base, '/api/party', { uid: 'u1' })
    const invId = u1Party.json.outgoingInvites[0].id
    // Non-leader cannot cancel
    assert.equal((await reqJson(base, '/api/party/invite/cancel', { method: 'POST', uid: 'u3', body: { inviteId: invId } })).status, 403)
    // Accept -> party becomes FULL (2/2) -> u3 invite must fail with PARTY_FULL
    await reqJson(base, '/api/party/respond', { method: 'POST', uid: 'u2', body: { inviteId: invId, action: 'accept' } })
    const fullCheck = await reqJson(base, '/api/party/invite', { method: 'POST', uid: 'u1', body: { friendUid: 'u3' } })
    assert.equal(fullCheck.status, 409)
    assert.equal(fullCheck.json.code, 'PARTY_FULL')
    // Non-leader cannot promote/kick
    assert.equal((await reqJson(base, '/api/party/promote', { method: 'POST', uid: 'u2', body: { memberUid: 'u2' } })).status, 403)
    assert.equal((await reqJson(base, '/api/party/kick', { method: 'POST', uid: 'u2', body: { memberUid: 'u1' } })).status, 403)

    // Stale presence cleanup after TTL
    clock += 5 * 60 * 1000
    const cleaned = await store.cleanupStale(clock)
    assert.ok(cleaned.offlinedPresence >= 1)
  } finally {
    hub.closeAll()
    server.close()
  }
})

test('Realtime SSE stream: enforces 401, delivers live events, replays Last-Event-ID, and cleans up', async () => {
  const users = [
    { id: 's-a', username: 'StreamA' },
    { id: 's-b', username: 'StreamB' },
    { id: 's-c', username: 'StreamC' },
  ]
  const { server, hub } = makeTestServer({ users, friendships: [['s-a', 's-b']] })
  const base = await listen(server)
  try {
    // 1. Unauthorized SSE MUST fail with 401
    const unauth = await fetch(`${base}/api/realtime/stream`)
    assert.equal(unauth.status, 401)

    // 2. Subscribe StreamB via real chunked HTTP SSE
    const ac = new AbortController()
    const sseRes = await fetch(`${base}/api/realtime/stream`, {
      headers: { Authorization: 'Bearer tok_s-b', Accept: 'text/event-stream' },
      signal: ac.signal,
    })
    assert.equal(sseRes.status, 200)
    const reader = sseRes.body.getReader()
    const dec = new TextDecoder()

    // Consume initial comment banner
    let chunk = dec.decode((await reader.read()).value)
    assert.ok(chunk.includes('connected'))

    // 3. Publish private message from StreamA -> StreamB; verify StreamB receives it live
    const sendPromise = reqJson(base, '/api/messages/send', {
      method: 'POST',
      uid: 's-a',
      body: { toUid: 's-b', body: 'live sse ping' },
    })
    const [{ json: sentJson }, nextRead] = await Promise.all([sendPromise, reader.read()])
    const eventText = dec.decode(nextRead.value)
    assert.ok(eventText.includes('event: message_created'))
    assert.ok(eventText.includes('live sse ping'))
    assert.equal(sentJson.message.body, 'live sse ping')

    // 4. Disconnect & verify subscriber cleanup
    ac.abort()
    await new Promise((r) => setTimeout(r, 40))
    assert.equal(hub.subscriberCount('s-b'), 0)

    // 5. Reconnect with Last-Event-ID=0 and verify missed-event recovery (and StreamC sees NOTHING)
    const replayedB = hub.replaySince('s-b', 0)
    assert.ok(replayedB.some((e) => e.type === 'message_created'))
    assert.equal(hub.replaySince('s-c', 0).length, 0)
  } finally {
    hub.closeAll()
    server.close()
  }
})

