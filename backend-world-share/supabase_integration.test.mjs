import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import crypto from 'node:crypto'
import http from 'node:http'
import test from 'node:test'
import { createSocialHandler } from './social-handler.mjs'
import { createSupabaseSocialStore } from './supabase-social-store.mjs'
import { assertProductionStoreConfig, createJwtUserResolver, signHs256Jwt, verifyHs256Jwt } from './supabase-auth.mjs'

const PGRST_URL = process.env.TEST_POSTGREST_URL || 'http://127.0.0.1:53000'
const JWT_SECRET = process.env.TEST_JWT_SECRET || 'abyss-local-test-jwt-secret-at-least-32-bytes-long!'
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
    { role: 'authenticated', sub: id, aud: 'authenticated', exp: Math.floor(Date.now() / 1000) + 3600 },
    JWT_SECRET
  )
  return { id, username, token }
}

function startSocialServer(store) {
  const resolveUser = createJwtUserResolver({ jwtSecret: JWT_SECRET, store })
  const handler = createSocialHandler({ store, resolveUser })
  return new Promise((resolve) => {
    const server = http.createServer(async (req, res) => {
      const handled = await handler(req, res)
      if (!handled) {
        res.writeHead(404, { 'Content-Type': 'application/json' })
        res.end(JSON.stringify({ code: 'NOT_FOUND', error: 'Not found' }))
      }
    })
    server.listen(0, '127.0.0.1', () => {
      resolve({ server, baseUrl: `http://127.0.0.1:${server.address().port}` })
    })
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

function makeStore() {
  return createSupabaseSocialStore({
    url: PGRST_URL,
    serviceRoleKey: SERVICE_JWT,
    restPathPrefix: '', // Standalone PostgREST has no /rest/v1 prefix; Supabase Cloud uses default '/rest/v1'
    timeoutMs: 5000,
  })
}

test('JWT verification & fail-closed production guard', () => {
  const uid = crypto.randomUUID()
  const valid = signHs256Jwt({ sub: uid, role: 'authenticated', exp: Math.floor(Date.now() / 1000) + 300 }, JWT_SECRET)
  assert.equal(verifyHs256Jwt(valid, JWT_SECRET).ok, true)

  const expired = signHs256Jwt({ sub: uid, role: 'authenticated', exp: Math.floor(Date.now() / 1000) - 10 }, JWT_SECRET)
  assert.equal(verifyHs256Jwt(expired, JWT_SECRET).code, 'TOKEN_EXPIRED')

  const badSub = signHs256Jwt({ sub: 'not-a-uuid', role: 'authenticated', exp: Math.floor(Date.now() / 1000) + 300 }, JWT_SECRET)
  assert.equal(verifyHs256Jwt(badSub, JWT_SECRET).code, 'INVALID_SUB')

  const algNone = `${Buffer.from(JSON.stringify({ alg: 'none' })).toString('base64url')}.${Buffer.from(JSON.stringify({ sub: uid })).toString('base64url')}.sig`
  assert.equal(verifyHs256Jwt(algNone, JWT_SECRET).code, 'INVALID_ALG')

  assert.equal(verifyHs256Jwt('', '').code, 'JWT_CONFIG_ERROR')
  assert.equal(verifyHs256Jwt(valid, 'a'.repeat(32)).code, 'INVALID_SIGNATURE')

  // Must refuse silent memory fallback in production
  assert.throws(
    () => assertProductionStoreConfig({ NODE_ENV: 'production' }),
    /Silent fallback to in-memory storage is forbidden/
  )
  assert.doesNotThrow(() =>
    assertProductionStoreConfig({
      NODE_ENV: 'production',
      SUPABASE_URL: 'https://example.supabase.co',
      SUPABASE_SERVICE_ROLE_KEY: 'svc-placeholder',
      SUPABASE_JWT_SECRET: 'jwt-placeholder',
    })
  )
})

test('Real Postgres constraints reject invalid rows', () => {
  const u1 = seedUser(`c1_${Date.now().toString(36)}`)
  const u2 = seedUser(`c2_${Date.now().toString(36)}`)
  const [lo, hi] = u1.id < u2.id ? [u1.id, u2.id] : [u2.id, u1.id]

  const expectFail = (sql, label) => {
    let failed = false
    try { psql(sql) } catch { failed = true }
    assert.equal(failed, true, `Expected constraint failure for: ${label}`)
  }

  expectFail(`insert into public.friendships (user_a, user_b) values ('${hi}', '${lo}');`, 'chk_friendships_order')
  expectFail(`insert into public.user_blocks (blocker_id, blocked_id) values ('${u1.id}', '${u1.id}');`, 'chk_user_blocks_not_self')
  expectFail(`insert into public.friend_requests (from_uid, to_uid) values ('${u1.id}', '${u1.id}');`, 'chk_friend_requests_not_self')
  expectFail(`update public.profiles set avatar_url = 'http://insecure.example/a.png' where id = '${u1.id}';`, 'https avatar check')
  expectFail(`insert into public.user_presence (user_id, device_id, status) values ('${u1.id}', 'd1', 'hacked_status');`, 'presence status check')
  expectFail(`insert into public.profiles (id, username) values ('${crypto.randomUUID()}', 'orphan_usr');`, 'profiles_id_fkey')
})

test('Two-Account E2E over REAL Postgres 16 + PostgREST + HS256 JWT + Backend Restart Persistence', async () => {
  const tag = Date.now().toString(36)
  const a = seedUser(`e2ea_${tag}`)
  const b = seedUser(`e2eb_${tag}`)
  const c = seedUser(`e2ec_${tag}`) // unauthorized stranger

  // 1. First backend instance
  let srv = await startSocialServer(makeStore())
  let convId = ''
  let msgId = ''
  try {
    // Unauth & spoofed headers MUST fail closed with 401
    const unauth = await api(srv.baseUrl, '/api/profile/me', { extraHeaders: { 'x-user-id': a.id } })
    assert.equal(unauth.status, 401)

    // Profile update & search (never exposes private email!)
    const profUp = await api(srv.baseUrl, '/api/profile/update', {
      method: 'POST', token: a.token,
      body: { bio: 'Building Abyss!', statusText: 'Online on Fabric 1.21.4' },
    })
    assert.equal(profUp.status, 200)
    assert.equal(profUp.data.profile.bio, 'Building Abyss!')
    const search = await api(srv.baseUrl, `/api/friends/search?q=e2eb_${tag}`, { token: a.token })
    assert.equal(search.status, 200)
    assert.equal(search.data.results.length, 1)
    assert.equal(JSON.stringify(search.data).includes('@private.test'), false)

    // Friend request A -> B, B accepts atomically
    const fr = await api(srv.baseUrl, '/api/friends/request', {
      method: 'POST', token: a.token, body: { ref: b.username },
    })
    assert.equal(fr.status, 201)
    const reqId = fr.data.request.id

    // Stranger C cannot accept A->B request
    const badAcc = await api(srv.baseUrl, '/api/friends/respond', {
      method: 'POST', token: c.token, body: { requestId: reqId, action: 'accept' },
    })
    assert.equal(badAcc.status, 403)

    const acc = await api(srv.baseUrl, '/api/friends/respond', {
      method: 'POST', token: b.token, body: { requestId: reqId, action: 'accept' },
    })
    assert.equal(acc.status, 200)
    assert.equal(acc.data.request.status, 'accepted')

    // Send message A -> B (receipt starts strictly as 'sent')
    const sent = await api(srv.baseUrl, '/api/messages/send', {
      method: 'POST', token: a.token,
      body: { toUid: b.id, body: 'Hello from Postgres!', clientMsgId: `cm-${tag}` },
    })
    assert.equal(sent.status, 201)
    assert.equal(sent.data.message.status, 'sent')
    msgId = sent.data.message.id
    convId = sent.data.conversationId

    // Idempotent resend with same clientMsgId returns duplicate=true, same ID
    const dup = await api(srv.baseUrl, '/api/messages/send', {
      method: 'POST', token: a.token,
      body: { toUid: b.id, body: 'Hello from Postgres!', clientMsgId: `cm-${tag}` },
    })
    assert.equal(dup.status, 200)
    assert.equal(dup.data.duplicate, true)
    assert.equal(dup.data.message.id, msgId)

    // Stranger C cannot read A<->B conversation
    const badRead = await api(srv.baseUrl, `/api/messages/history?conversationId=${convId}`, { token: c.token })
    assert.equal(badRead.status, 403)

    // B marks delivered then read (never downgrades)
    const deliv = await api(srv.baseUrl, '/api/messages/delivered', {
      method: 'POST', token: b.token, body: { messageIds: [msgId] },
    })
    assert.equal(deliv.status, 200)
    assert.equal(deliv.data.updated, 1)

    const read = await api(srv.baseUrl, '/api/messages/read', {
      method: 'POST', token: b.token, body: { conversationId: convId },
    })
    assert.equal(read.status, 200)
    assert.ok(read.data.updatedMessageIds.includes(msgId))

    // Attempt downgrade delivered AFTER read -> updated must remain 0
    const down = await api(srv.baseUrl, '/api/messages/delivered', {
      method: 'POST', token: b.token, body: { messageIds: [msgId] },
    })
    assert.equal(down.data.updated, 0)

    // Party flow: A creates & invites B, B accepts, A transfers leader to B, B leaves
    const pInv = await api(srv.baseUrl, '/api/party/invite', {
      method: 'POST', token: a.token, body: { friendUid: b.id },
    })
    assert.equal(pInv.status, 200)
    const bParty = await api(srv.baseUrl, '/api/party', { token: b.token })
    const pInvId = bParty.data.invites[0].id
    const pAcc = await api(srv.baseUrl, '/api/party/respond', {
      method: 'POST', token: b.token, body: { inviteId: pInvId, action: 'accept' },
    })
    assert.equal(pAcc.status, 200)
    assert.equal(pAcc.data.party.members.length, 2)

    const prom = await api(srv.baseUrl, '/api/party/promote', {
      method: 'POST', token: a.token, body: { memberUid: b.id },
    })
    assert.equal(prom.status, 200)
    assert.equal(prom.data.party.leaderUid, b.id)

    // Non-leader A cannot kick B
    const badKick = await api(srv.baseUrl, '/api/party/kick', {
      method: 'POST', token: a.token, body: { memberUid: b.id },
    })
    assert.equal(badKick.status, 403)

    // Presence update
    const pres = await api(srv.baseUrl, '/api/presence', {
      method: 'POST', token: a.token, body: { deviceId: 'pc-1', status: 'in_minecraft', mcVersion: '1.21.4' },
    })
    assert.equal(pres.status, 200)
    assert.equal(pres.data.presence.inGame, true)

    // Direct PostgREST RLS verification with authenticated JWTs
    const cDirectMsgs = await fetch(`${PGRST_URL}/messages?conversation_id=eq.${convId}`, {
      headers: { Authorization: `Bearer ${c.token}` },
    })
    assert.deepEqual(await cDirectMsgs.json(), [], 'RLS must hide A<->B messages from stranger C')

    const cDirectRpc = await fetch(`${PGRST_URL}/rpc/send_dm_message_atomic`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${c.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ p_from_uid: a.id, p_to_uid: b.id, p_body: 'spoofed' }),
    })
    assert.equal(cDirectRpc.status, 403, 'authenticated MUST NOT execute service_role-only RPC')
  } finally {
    srv.server.close()
  }

  // 2. Restart Persistence Test: brand-new server & brand-new Supabase store instance
  const restarted = await startSocialServer(makeStore())
  try {
    const friendsAfter = await api(restarted.baseUrl, '/api/friends', { token: a.token })
    assert.equal(friendsAfter.status, 200)
    assert.equal(friendsAfter.data.friends.length, 1)
    assert.equal(friendsAfter.data.friends[0].id, b.id)

    const histAfter = await api(restarted.baseUrl, `/api/messages/history?conversationId=${convId}`, { token: a.token })
    assert.equal(histAfter.status, 200)
    assert.equal(histAfter.data.messages.length, 1)
    assert.equal(histAfter.data.messages[0].id, msgId)
    assert.equal(histAfter.data.messages[0].status, 'read')

    // Block B -> verifies block removes friendship and blocks messaging even after restart
    const blk = await api(restarted.baseUrl, '/api/blocks/add', {
      method: 'POST', token: a.token, body: { targetUid: b.id, reason: 'test' },
    })
    assert.equal(blk.status, 200)
    const afterBlockMsg = await api(restarted.baseUrl, '/api/messages/send', {
      method: 'POST', token: b.token, body: { toUid: a.id, body: 'bypass attempt' },
    })
    assert.equal(afterBlockMsg.status, 403)
    assert.equal(afterBlockMsg.data.code, 'USER_BLOCKED')
  } finally {
    restarted.server.close()
  }
})

test('Concurrent friend requests, concurrent idempotent messages & DB rollback atomicity', async () => {
  const tag = Date.now().toString(36)
  const a = seedUser(`conc_a_${tag}`)
  const b = seedUser(`conc_b_${tag}`)
  const store = makeStore()

  // 5 concurrent duplicate friend requests -> exactly 1 succeeds, 4 fail with 409 DUPLICATE_REQUEST
  const freqResults = await Promise.allSettled(
    Array.from({ length: 5 }, () => store.sendFriendRequest(a.id, b.id))
  )
  const okReqs = freqResults.filter((r) => r.status === 'fulfilled')
  const dupReqs = freqResults.filter((r) => r.status === 'rejected' && r.reason?.code === 'DUPLICATE_REQUEST')
  assert.equal(okReqs.length, 1, `expected 1 succeeded request, got ${okReqs.length}`)
  assert.equal(dupReqs.length, 4, `expected 4 duplicate rejections, got ${dupReqs.length}`)

  await store.respondFriendRequest(okReqs[0].value.id, b.id, 'accept')

  // 5 concurrent identical sends with same clientMsgId -> exactly 1 row persisted
  const cid = `idem-${tag}`
  const msgResults = await Promise.all(
    Array.from({ length: 5 }, () => store.sendMessage(a.id, b.id, 'Only once!', cid))
  )
  const uniqueIds = new Set(msgResults.map((m) => m.message.id))
  assert.equal(uniqueIds.size, 1)
  const rowCount = Number(psql(`select count(*) from public.messages where sender_id = '${a.id}' and client_msg_id = '${cid}';`))
  assert.equal(rowCount, 1)

  // Rollback verification: attempting to send empty message leaves zero new rows
  await assert.rejects(() => store.sendMessage(a.id, b.id, '   ', `empty-${tag}`), (err) => err.code === 'EMPTY_MESSAGE')
  const totalCount = Number(psql(`select count(*) from public.messages where sender_id = '${a.id}';`))
  assert.equal(totalCount, 1)
})

test('Database unavailable and timeout scenarios fail cleanly without silent fallback', async () => {
  const downStore = createSupabaseSocialStore({
    url: 'http://127.0.0.1:59999', // closed port
    serviceRoleKey: SERVICE_JWT,
    restPathPrefix: '',
    timeoutMs: 1000,
  })
  await assert.rejects(() => downStore.getUser(crypto.randomUUID()), (err) => err.code === 'DB_UNAVAILABLE' && err.status === 503)

  // Hanging HTTP server triggers DB_TIMEOUT (504)
  const hang = http.createServer(() => {})
  await new Promise((r) => hang.listen(0, '127.0.0.1', r))
  try {
    const slowStore = createSupabaseSocialStore({
      url: `http://127.0.0.1:${hang.address().port}`,
      serviceRoleKey: SERVICE_JWT,
      restPathPrefix: '',
      timeoutMs: 200,
    })
    await assert.rejects(() => slowStore.getUser(crypto.randomUUID()), (err) => err.code === 'DB_TIMEOUT' && err.status === 504)
  } finally {
    hang.close()
  }
})
