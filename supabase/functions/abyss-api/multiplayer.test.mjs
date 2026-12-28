import assert from 'node:assert/strict'
import crypto from 'node:crypto'
import test from 'node:test'
import { handleMultiplayerRoute } from './multiplayer.ts'

const HOST = '11111111-1111-4111-8111-111111111111'
const GUEST = '22222222-2222-4222-8222-222222222222'
const STRANGER = '33333333-3333-4333-8333-333333333333'
const SESSION_ID = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const INVITE_ID = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
const EXPIRED_INVITE_ID = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc'
const STRONG_SECRET = 'abyss-p2p-ticket-signing-secret-32+bytes-long!'

function makeMockDb() {
  const now = Date.now()
  const state = {
    world_sessions: [{
      id: SESSION_ID,
      host_uid: HOST,
      world_name: 'Survival',
      mc_version: '1.21.4',
      game_mode: 'survival',
      allow_cheats: false,
      privacy: 'invite-only',
      connection_mode: 'relay',
      max_players: 5,
      joins_paused: false,
      status: 'active',
      last_heartbeat_at: new Date(now).toISOString(),
      expires_at: new Date(now + 3600_000).toISOString(),
      created_at: new Date(now).toISOString(),
    }],
    world_invitations: [
      {
        id: INVITE_ID,
        session_id: SESSION_ID,
        host_uid: HOST,
        recipient_uid: GUEST,
        status: 'pending',
        token_jti: 'initial-jti-1',
        expires_at: new Date(now + 30 * 60_000).toISOString(),
      },
      {
        id: EXPIRED_INVITE_ID,
        session_id: SESSION_ID,
        host_uid: HOST,
        recipient_uid: GUEST,
        status: 'pending',
        token_jti: 'expired-jti-1',
        expires_at: new Date(now - 60_000).toISOString(),
      },
    ],
    world_session_guests: [],
    world_session_events: [],
    user_blocks: [],
  }
  let evId = 1

  function matchFilters(row, query) {
    for (const [k, expr] of Object.entries(query)) {
      if (k === 'select' || k === 'order' || k === 'limit') continue
      if (expr.startsWith('eq.')) {
        if (String(row[k]) !== expr.slice(3)) return false
      } else if (expr.startsWith('in.(') && expr.endsWith(')')) {
        const vals = expr.slice(4, -1).split(',')
        if (!vals.includes(String(row[k]))) return false
      } else if (expr.startsWith('gt.')) {
        if (Date.parse(String(row[k])) <= Date.parse(expr.slice(3))) return false
      } else if (expr === 'not.like.used:%') {
        if (String(row[k] || '').startsWith('used:')) return false
      }
    }
    return true
  }

  const db = async (table, query = {}, method = 'GET', body) => {
    const rows = state[table] || []
    if (method === 'GET') {
      return rows.filter((r) => matchFilters(r, query))
    }
    if (method === 'POST') {
      const inserted = { ...body }
      if (table === 'world_session_events') inserted.id = evId++
      if (!inserted.created_at) inserted.created_at = new Date().toISOString()
      rows.push(inserted)
      return [inserted]
    }
    if (method === 'PATCH') {
      const matched = rows.filter((r) => matchFilters(r, query))
      for (const r of matched) Object.assign(r, body)
      return matched
    }
    return []
  }
  return { state, db }
}

async function call(db, { user, method, path, body, ticketSecret }) {
  const url = `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api${path}`
  const request = new Request(url, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  const res = await handleMultiplayerRoute({
    method,
    path: path.split('?')[0],
    me: { id: user, username: user === HOST ? 'HostUser' : user === GUEST ? 'GuestUser' : 'Stranger' },
    cors: {},
    request,
    db,
    bodyJson: async (r) => r.json().catch(() => ({})),
    response: (data, status = 200) => new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } }),
    fail: (error, status = 400) => new Response(JSON.stringify({ error }), { status, headers: { 'Content-Type': 'application/json' } }),
    nowIso: () => new Date().toISOString(),
    isFriend: async (a, b) => (a === HOST && b === GUEST) || (a === GUEST && b === HOST),
    notify: async () => {},
    getUser: async (id) => ({ id, username: id === HOST ? 'HostUser' : 'GuestUser' }),
    getPresence: async () => new Map(),
    view: (u) => u,
    ticketSecret,
  })
  return { status: res.status, data: await res.json() }
}

test('abyss-api multiplayer.ts fails closed (503) when ABYSS_P2P_TICKET_SECRET is absent or < 32 bytes', async () => {
  const { db, state } = makeMockDb()
  const rEmpty = await call(db, { user: GUEST, method: 'POST', path: '/api/world-share/join', body: { inviteId: INVITE_ID }, ticketSecret: '' })
  assert.equal(rEmpty.status, 503)
  const rShort = await call(db, { user: GUEST, method: 'POST', path: '/api/world-share/join', body: { inviteId: INVITE_ID }, ticketSecret: 'too-short' })
  assert.equal(rShort.status, 503)
  // Invite must remain unconsumed after fail-closed 503
  assert.equal(state.world_invitations[0].token_jti, 'initial-jti-1')
})

test('abyss-api v0.4.1 ticket flow: single-use atomic join, replay 409, expiry 404, host-only GET /tickets, ack & kick/stop redaction', async () => {
  const { db, state } = makeMockDb()

  // Expired invite rejected
  const rExp = await call(db, { user: GUEST, method: 'POST', path: '/api/world-share/join', body: { inviteId: EXPIRED_INVITE_ID }, ticketSecret: STRONG_SECRET })
  assert.equal(rExp.status, 404)

  // Valid guest join returns signed ticket & stores host-only p2p_ticket event
  const rJoin = await call(db, { user: GUEST, method: 'POST', path: '/api/world-share/join', body: { inviteId: INVITE_ID }, ticketSecret: STRONG_SECRET })
  assert.equal(rJoin.status, 200)
  assert.ok(rJoin.data.p2p?.ticketJti)
  assert.ok(rJoin.data.p2p?.ticketSig)
  assert.ok(rJoin.data.p2p?.sessionKeyB64)

  // Verify HMAC-SHA256 signature matches exact ticketPayload
  const p2p = rJoin.data.p2p
  const payload = `v1|${p2p.sessionId}|${p2p.ticketJti}|${p2p.hostUid}|${p2p.guestUid}|${p2p.expiresAt}`
  const expectedSig = crypto.createHmac('sha256', STRONG_SECRET).update(payload).digest('base64url')
  assert.equal(p2p.ticketSig, expectedSig)

  // Replay MUST return 409
  const rReplay = await call(db, { user: GUEST, method: 'POST', path: '/api/world-share/join', body: { inviteId: INVITE_ID }, ticketSecret: STRONG_SECRET })
  assert.equal(rReplay.status, 409)

  // Non-host (guest & stranger) MUST NOT read host tickets
  const rGuestTickets = await call(db, { user: GUEST, method: 'GET', path: `/api/world-share/tickets?sessionId=${SESSION_ID}`, ticketSecret: STRONG_SECRET })
  assert.equal(rGuestTickets.status, 404)
  const rStrangerTickets = await call(db, { user: STRANGER, method: 'GET', path: `/api/world-share/tickets?sessionId=${SESSION_ID}`, ticketSecret: STRONG_SECRET })
  assert.equal(rStrangerTickets.status, 404)

  // Host retrieves ticket matching guest's sessionKeyB64
  const rHostTickets = await call(db, { user: HOST, method: 'GET', path: `/api/world-share/tickets?sessionId=${SESSION_ID}`, ticketSecret: STRONG_SECRET })
  assert.equal(rHostTickets.status, 200)
  assert.equal(rHostTickets.data.tickets.length, 1)
  assert.equal(rHostTickets.data.tickets[0].sessionKeyB64, p2p.sessionKeyB64)

  // Host acks ticket -> key redacted immediately
  const rAck = await call(db, { user: HOST, method: 'POST', path: '/api/world-share/tickets/ack', body: { sessionId: SESSION_ID, ticketJti: p2p.ticketJti }, ticketSecret: STRONG_SECRET })
  assert.equal(rAck.status, 200)
  assert.equal(rAck.data.acked, true)
  const rAfterAck = await call(db, { user: HOST, method: 'GET', path: `/api/world-share/tickets?sessionId=${SESSION_ID}`, ticketSecret: STRONG_SECRET })
  assert.equal(rAfterAck.data.tickets.length, 0)
  assert.equal(state.world_session_events.find((e) => e.event_type === 'p2p_ticket').detail.sessionKeyB64, undefined)
  assert.equal(state.world_session_events.find((e) => e.event_type === 'p2p_ticket').detail.redacted, true)

  // Seed another unacked ticket and verify /stop redacts it
  state.world_session_events.push({
    id: 99,
    session_id: SESSION_ID,
    event_type: 'p2p_ticket',
    detail: { ticketJti: 'jti-stop', guestUid: GUEST, sessionKeyB64: 'SECRETKEY', expiresAt: new Date(Date.now() + 60_000).toISOString(), consumed: false },
  })
  const rStop = await call(db, { user: HOST, method: 'POST', path: '/api/world-share/stop', body: { sessionId: SESSION_ID }, ticketSecret: STRONG_SECRET })
  assert.equal(rStop.status, 200)
  assert.equal(state.world_session_events.find((e) => e.id === 99).detail.sessionKeyB64, undefined)
})

test('abyss-api v0.4.1 /kick immediately redacts target guest sessionKeyB64', async () => {
  const { db, state } = makeMockDb()
  const rJoin = await call(db, { user: GUEST, method: 'POST', path: '/api/world-share/join', body: { inviteId: INVITE_ID }, ticketSecret: STRONG_SECRET })
  assert.equal(rJoin.status, 200)
  const rKick = await call(db, { user: HOST, method: 'POST', path: '/api/world-share/kick', body: { sessionId: SESSION_ID, guestUid: GUEST }, ticketSecret: STRONG_SECRET })
  assert.equal(rKick.status, 200)
  assert.equal(state.world_session_events.find((e) => e.event_type === 'p2p_ticket').detail.sessionKeyB64, undefined)
  assert.equal(state.world_session_events.find((e) => e.event_type === 'p2p_ticket').detail.redacted, true)
})
