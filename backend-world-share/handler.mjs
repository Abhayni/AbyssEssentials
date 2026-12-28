import { signRelayToken } from './token.mjs'
import { clampPlayers, normalizePrivacy, sanitizeWorldName } from './stores.mjs'

const DEFAULT_RATE_WINDOW_MS = 60_000
const MAX_INVITES_PER_MIN = 10
const MAX_CREATES_PER_MIN = 6
const MAX_JOINS_PER_MIN = 20
const MAX_PARTY_SIZE = 8
const HEARTBEAT_ONLINE_MS = 3 * 60_000

/**
 * Drop-in HTTP handler implementing all Phase 2 & Phase 3.3 endpoints:
 *   World Share: /api/world-share{,/health,/create,/heartbeat,/refresh-host-token,/invite,/revoke,/pause,/join,/respond,/kick,/stop}
 *   Parties:     /api/party{,/create,/invite,/respond,/leave,/disband,/kick,/promote}
 *
 * Designed to mount directly into Express on https://abyss-launcher.cloud.run OR run standalone.
 */
export function createWorldShareHandler({
  store,
  resolveUser, // async (req) => ({ id, username, mcUuid }) | null
  relayConfig = {},
  fetchImpl = fetch,
}) {
  const {
    signingSecret = process.env.RELAY_SIGNING_SECRET || '',
    adminSecret = process.env.RELAY_ADMIN_SECRET || '',
    publicHost = process.env.RELAY_PUBLIC_HOST || '',
    hostPort = Number(process.env.RELAY_HOST_PORT || 25569),
    guestPort = Number(process.env.RELAY_GUEST_PORT || 25570),
    useTls = process.env.RELAY_USE_TLS !== 'false',
    healthUrl = process.env.RELAY_HEALTH_URL || '',
    adminUrl = process.env.RELAY_ADMIN_URL || '',
    defaultBytesPerMin = Number(process.env.RELAY_DEFAULT_BYTES_PER_MIN || 60 * 1024 * 1024),
  } = relayConfig

  const rateBuckets = new Map()
  const sseClients = new Map() // uid -> Set<ServerResponse>
  const signalingStore = new Map() // sessionId -> Map<uid, Array<candidate>> (ephemeral metadata only; never persisted to DB)
  const MAX_ICE_CANDIDATES = 16
  const MAX_CANDIDATE_TTL_MS = 120_000

  function sanitizeIceCandidates(raw, nowMs = Date.now()) {
    if (!Array.isArray(raw)) return []
    const seen = new Set()
    const out = []
    for (const c of raw) {
      if (!c || typeof c !== 'object') continue
      const type = String(c.type || '').toLowerCase()
      if (!['host', 'prflx', 'srflx', 'relay'].includes(type)) continue
      const ip = String(c.ip || '').trim()
      if (!ip || ip === '0.0.0.0' || ip === '::' || ip.length > 45 || !/^[0-9a-fA-F.:]+$/.test(ip)) continue
      const port = Number(c.port)
      if (!Number.isInteger(port) || port < 1 || port > 65535) continue
      const exp = Math.min(nowMs + MAX_CANDIDATE_TTL_MS, Number(c.expiresAtMs || (nowMs + 60_000)))
      if (!Number.isFinite(exp) || exp <= nowMs) continue
      const key = `${type}|${ip}|${port}`
      if (seen.has(key)) continue
      seen.add(key)
      out.push({
        id: String(c.id || key).slice(0, 64),
        type,
        ip,
        port,
        priority: Number.isFinite(Number(c.priority)) ? Number(c.priority) : 0,
        expiresAtMs: exp,
      })
      if (out.length >= MAX_ICE_CANDIDATES) break
    }
    out.sort((a, b) => b.priority - a.priority)
    return out
  }

  function emitEvent(uid, event, data) {
    const conns = sseClients.get(uid)
    if (!conns || conns.size === 0) return
    const frame = `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`
    for (const res of [...conns]) {
      try {
        res.write(frame)
      } catch {
        conns.delete(res)
      }
    }
  }

  function handleSse(req, res, uid) {
    res.writeHead(200, {
      'Content-Type': 'text/event-stream; charset=utf-8',
      'Cache-Control': 'no-cache, no-store',
      Connection: 'keep-alive',
      'X-Accel-Buffering': 'no',
    })
    res.write(': connected\n\n')
    let conns = sseClients.get(uid)
    if (!conns) {
      conns = new Set()
      sseClients.set(uid, conns)
    }
    conns.add(res)
    const keepAlive = setInterval(() => {
      try {
        res.write(': ping\n\n')
      } catch {
        clearInterval(keepAlive)
        conns.delete(res)
      }
    }, 20_000)
    if (typeof keepAlive.unref === 'function') keepAlive.unref()
    req.on('close', () => {
      clearInterval(keepAlive)
      conns.delete(res)
      if (conns.size === 0) sseClients.delete(uid)
    })
  }

  function checkRate(bucketKey, limit, nowMs = Date.now()) {
    let hits = rateBuckets.get(bucketKey)
    if (!hits) {
      hits = []
      rateBuckets.set(bucketKey, hits)
    }
    while (hits.length > 0 && nowMs - hits[0] > DEFAULT_RATE_WINDOW_MS) hits.shift()
    if (hits.length >= limit) return false
    hits.push(nowMs)
    return true
  }

  async function callRelayAdmin(path) {
    if (!adminUrl || !adminSecret) return { skipped: true }
    try {
      const target = `${adminUrl.replace(/\/+$/, '')}${path}`
      const res = await fetchImpl(target, {
        method: 'POST',
        headers: { Authorization: `Bearer ${adminSecret}` },
        signal: AbortSignal.timeout(4000),
      })
      return { ok: res.ok, status: res.status }
    } catch {
      return { ok: false, unreachable: true }
    }
  }

  async function probeRelayHealth() {
    if (!publicHost || !signingSecret) {
      return { ok: true, relayAvailable: false, reason: 'relay_not_configured' }
    }
    if (!healthUrl) {
      return { ok: true, relayAvailable: true, host: publicHost, note: 'health_url_unset' }
    }
    try {
      const res = await fetchImpl(`${healthUrl.replace(/\/+$/, '')}/healthz`, {
        signal: AbortSignal.timeout(3000),
      })
      if (!res.ok) return { ok: true, relayAvailable: false, status: res.status }
      const body = await res.json().catch(() => ({}))
      return {
        ok: true,
        relayAvailable: body.status === 'ok',
        activeSessions: Number(body.activeSessions || 0),
        activeGuests: Number(body.activeGuests || 0),
      }
    } catch {
      return { ok: true, relayAvailable: false, reason: 'relay_unreachable' }
    }
  }

  function relayDescriptor(tokenKey, token) {
    const out = { host: publicHost, hostPort, guestPort, useTls }
    out[tokenKey] = token
    return out
  }

  async function serializeSession(session) {
    if (!session) return null
    const guests = await store.listActiveGuests(session.id)
    return {
      id: session.id,
      sessionId: session.id,
      worldName: session.worldName,
      mcVersion: session.mcVersion,
      gameMode: session.gameMode,
      allowCheats: session.allowCheats,
      privacy: session.privacy,
      maxPlayers: session.maxPlayers,
      joinsPaused: session.joinsPaused,
      status: session.status,
      expiresAt: new Date(session.expiresAtMs).toISOString(),
      guests,
    }
  }

  async function buildWorldSharePayload(uid) {
    const session = await store.getActiveSessionByHost(uid)
    const invites = await store.listPendingInvitesForRecipient(uid)
    const friendWorlds = store.listJoinableFriendSessions
      ? await store.listJoinableFriendSessions(uid)
      : []
    return { session: await serializeSession(session), invites, friendWorlds }
  }

  async function buildPartyPayload(uid) {
    const party = await store.getPartyByMember(uid)
    const invites = await store.listPendingPartyInvites(uid)
    if (!party) return { party: null, invites }
    const members = []
    for (const mid of party.members) {
      const u = await store.getUser(mid)
      members.push({
        uid: mid,
        id: mid,
        username: u?.username || 'Player',
        mcUuid: u?.mcUuid || '',
      })
    }
    return {
      party: {
        id: party.id,
        leaderUid: party.leaderUid,
        expiresAt: new Date(party.expiresAtMs).toISOString(),
        members,
      },
      invites,
    }
  }

  async function readJsonBody(req) {
    if (req.body && typeof req.body === 'object') return req.body
    const chunks = []
    let total = 0
    for await (const c of req) {
      total += c.length
      if (total > 64 * 1024) throw new Error('Request body too large')
      chunks.push(c)
    }
    const raw = Buffer.concat(chunks).toString('utf8').trim()
    return raw ? JSON.parse(raw) : {}
  }

  function sendJson(res, status, data) {
    const payload = JSON.stringify(data)
    res.writeHead(status, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    })
    res.end(payload)
  }

  return async function handle(req, res) {
    const url = new URL(req.url || '/', 'http://localhost')
    const p = url.pathname.replace(/\/+$/, '') || '/'
    const isWorldShare = p === '/api/world-share' || p.startsWith('/api/world-share/')
    const isParty = p === '/api/party' || p.startsWith('/api/party/')
    if (!isWorldShare && !isParty) return false

    // Public health check (no auth required)
    if (p === '/api/world-share/health' && req.method === 'GET') {
      const health = await probeRelayHealth()
      sendJson(res, 200, health)
      return true
    }

    const me = await resolveUser(req)
    if (!me || !me.id) {
      sendJson(res, 401, { error: 'Unauthorized — please sign in with your Abyss account.' })
      return true
    }

    let body = {}
    if (req.method === 'POST') {
      try {
        body = await readJsonBody(req)
      } catch {
        sendJson(res, 400, { error: 'Invalid JSON request body.' })
        return true
      }
    }

    // ─── World Share Routes ───────────────────────────────────────────────
    if (p === '/api/world-share/events' && req.method === 'GET') {
      handleSse(req, res, me.id)
      return true
    }

    if (p === '/api/world-share' && req.method === 'GET') {
      sendJson(res, 200, await buildWorldSharePayload(me.id))
      return true
    }

    if (p === '/api/world-share/create' && req.method === 'POST') {
      if (!checkRate(`create:${me.id}`, MAX_CREATES_PER_MIN)) {
        sendJson(res, 429, { error: 'Too many world share sessions created. Please wait.' })
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendJson(res, 503, { error: 'Abyss Relay is not configured yet.' })
        return true
      }
      // Stop any stale sessions owned by this host first.
      const prevIds = await store.stopHostSessions(me.id)
      for (const oldId of prevIds) {
        await callRelayAdmin(`/internal/sessions/${encodeURIComponent(oldId)}/stop`)
      }
      const session = await store.createSession({
        hostUid: me.id,
        worldName: sanitizeWorldName(body.worldName),
        mcVersion: body.mcVersion,
        gameMode: body.gameMode,
        allowCheats: body.allowCheats,
        privacy: normalizePrivacy(body.privacy),
        maxPlayers: clampPlayers(body.maxPlayers),
      })
      const hostToken = signRelayToken(signingSecret, {
        sessionId: session.id,
        role: 'host',
        uid: me.id,
        maxConn: Math.max(1, session.maxPlayers - 1),
        maxBytesPerMin: defaultBytesPerMin,
      })
      const payload = await buildWorldSharePayload(me.id)
      sendJson(res, 200, { ...payload, relay: relayDescriptor('hostToken', hostToken) })
      return true
    }

    if (p === '/api/world-share/heartbeat' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendJson(res, 404, { error: 'Session not found or expired.' })
        return true
      }
      if (s.hostUid !== me.id) {
        sendJson(res, 403, { error: 'Only the host can send heartbeats.' })
        return true
      }
      await store.updateSession(s.id, { lastHeartbeatAtMs: Date.now() })
      sendJson(res, 200, { ok: true })
      return true
    }

    if (p === '/api/world-share/refresh-host-token' && req.method === 'POST') {
      if (!checkRate(`refresh:${me.id}`, MAX_CREATES_PER_MIN)) {
        sendJson(res, 429, { error: 'Too many token refreshes. Please wait.' })
        return true
      }
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendJson(res, 404, { error: 'Session not found or expired.' })
        return true
      }
      if (s.hostUid !== me.id) {
        sendJson(res, 403, { error: 'Only the host can refresh the relay token.' })
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendJson(res, 503, { error: 'Abyss Relay is not configured.' })
        return true
      }
      const hostToken = signRelayToken(signingSecret, {
        sessionId: s.id,
        role: 'host',
        uid: me.id,
        maxConn: Math.max(1, s.maxPlayers - 1),
        maxBytesPerMin: defaultBytesPerMin,
      })
      await store.updateSession(s.id, { lastHeartbeatAtMs: Date.now() })
      sendJson(res, 200, { ok: true, relay: relayDescriptor('hostToken', hostToken) })
      return true
    }

    if (p === '/api/world-share/invite' && req.method === 'POST') {
      if (!checkRate(`invite:${me.id}`, MAX_INVITES_PER_MIN)) {
        sendJson(res, 429, { error: 'Invite rate limit reached. Please wait a moment.' })
        return true
      }
      const s = await store.getSessionById(String(body.sessionId || ''))
      const friendUid = String(body.friendUid || '').trim()
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendJson(res, 404, { error: 'Active hosting session not found.' })
        return true
      }
      if (s.hostUid !== me.id) {
        sendJson(res, 403, { error: 'Only the host can invite friends.' })
        return true
      }
      if (!friendUid || friendUid === me.id) {
        sendJson(res, 400, { error: 'Invalid friend ID.' })
        return true
      }
      if (!(await store.areFriends(me.id, friendUid)) || (await store.isBlocked(me.id, friendUid))) {
        sendJson(res, 403, { error: 'You can only invite verified, unblocked friends.' })
        return true
      }
      const dup = await store.findPendingInvitation(s.id, friendUid)
      if (dup) {
        sendJson(res, 409, { error: 'A pending invite already exists for this friend.' })
        return true
      }
      const inv = await store.createInvitation({ sessionId: s.id, hostUid: me.id, recipientUid: friendUid })
      emitEvent(friendUid, 'world_invite', {
        inviteId: inv.id,
        sessionId: s.id,
        fromUid: me.id,
        fromUsername: me.username,
        worldName: s.worldName,
        expiresAt: new Date(inv.expiresAtMs).toISOString(),
      })
      sendJson(res, 200, {
        ok: true,
        invite: { id: inv.id, sessionId: s.id, recipientUid: friendUid, expiresAt: new Date(inv.expiresAtMs).toISOString() },
        ...(await buildWorldSharePayload(me.id)),
      })
      return true
    }

    if (p === '/api/world-share/revoke' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      const inv = await store.getInvitationById(String(body.inviteId || ''))
      if (!s || s.hostUid !== me.id || !inv || inv.sessionId !== s.id) {
        sendJson(res, 403, { error: 'Not authorized to revoke this invitation.' })
        return true
      }
      await store.updateInvitation(inv.id, { status: 'revoked' })
      emitEvent(inv.recipientUid, 'world_invite_revoked', { inviteId: inv.id, sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/pause' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.hostUid !== me.id || s.status === 'stopped') {
        sendJson(res, 403, { error: 'Not authorized to modify this session.' })
        return true
      }
      const paused = Boolean(body.paused)
      await store.updateSession(s.id, { joinsPaused: paused, status: paused ? 'paused' : 'active' })
      emitEvent(me.id, 'world_session_updated', { sessionId: s.id, joinsPaused: paused })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/respond' && req.method === 'POST') {
      const inv = await store.getInvitationById(String(body.inviteId || ''))
      const action = String(body.action || '')
      if (!inv || inv.recipientUid !== me.id) {
        sendJson(res, 403, { error: 'Invitation not found or not addressed to you.' })
        return true
      }
      if (action !== 'accept' && action !== 'decline') {
        sendJson(res, 400, { error: 'Invalid invite action.' })
        return true
      }
      if (inv.status === 'revoked') {
        sendJson(res, 403, { error: 'This invitation was revoked by the host.' })
        return true
      }
      if (inv.expiresAtMs <= Date.now()) {
        await store.updateInvitation(inv.id, { status: 'expired' })
        sendJson(res, 410, { error: 'This invitation has expired.' })
        return true
      }
      await store.updateInvitation(inv.id, {
        status: action === 'accept' ? 'accepted' : 'declined',
        respondedAtMs: Date.now(),
      })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/join' && req.method === 'POST') {
      if (!checkRate(`join:${me.id}`, MAX_JOINS_PER_MIN)) {
        sendJson(res, 429, { error: 'Too many join attempts. Please wait.' })
        return true
      }
      const inviteId = String(body.inviteId || '').trim()
      const requestedSessionId = String(body.sessionId || '').trim()
      let inv = null
      let s = null

      if (inviteId) {
        inv = await store.getInvitationById(inviteId)
        if (!inv) {
          sendJson(res, 404, { error: 'Invitation not found.' })
          return true
        }
        if (inv.recipientUid !== me.id) {
          sendJson(res, 403, { error: 'This invitation does not belong to your account.' })
          return true
        }
        if (inv.status === 'revoked') {
          sendJson(res, 403, { error: 'This invitation was revoked by the host.' })
          return true
        }
        if (inv.expiresAtMs <= Date.now() || inv.status === 'expired') {
          await store.updateInvitation(inv.id, { status: 'expired' })
          sendJson(res, 410, { error: 'This invitation has expired.' })
          return true
        }
        s = await store.getSessionById(inv.sessionId)
      } else if (requestedSessionId) {
        s = await store.getSessionById(requestedSessionId)
        if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
          sendJson(res, 410, { error: "Host's world session is offline." })
          return true
        }
        if (s.hostUid === me.id) {
          sendJson(res, 400, { error: 'Cannot join your own hosted world as a guest.' })
          return true
        }
        if (s.privacy !== 'friends-only' && s.privacy !== 'public-friends') {
          sendJson(res, 403, { error: 'This world is invite-only. Ask the host for an invitation.' })
          return true
        }
      } else {
        sendJson(res, 400, { error: 'Provide either inviteId or sessionId.' })
        return true
      }

      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendJson(res, 410, { error: "Host's world session is offline." })
        return true
      }
      if (Date.now() - s.lastHeartbeatAtMs > HEARTBEAT_ONLINE_MS) {
        sendJson(res, 410, { error: "Host appears offline (heartbeat timed out)." })
        return true
      }
      if (!(await store.areFriends(s.hostUid, me.id)) || (await store.isBlocked(s.hostUid, me.id))) {
        sendJson(res, 403, { error: 'You are not authorized to join this world.' })
        return true
      }
      if (s.joinsPaused) {
        sendJson(res, 409, { error: 'Host has temporarily paused new joins.' })
        return true
      }
      const activeGuests = await store.listActiveGuests(s.id)
      const alreadyIn = activeGuests.some((g) => g.uid === me.id)
      if (!alreadyIn && activeGuests.length >= Math.max(1, s.maxPlayers - 1)) {
        sendJson(res, 409, { error: `World is full (${s.maxPlayers}/${s.maxPlayers} players).` })
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendJson(res, 503, { error: 'Abyss Relay is not configured yet.' })
        return true
      }
      if (inv) {
        await store.updateInvitation(inv.id, { status: 'accepted', respondedAtMs: Date.now() })
      }
      await store.upsertGuest({ sessionId: s.id, guestUid: me.id, mcUsername: me.username, state: 'joining' })
      emitEvent(s.hostUid, 'guest_joining', { sessionId: s.id, guestUid: me.id, username: me.username })
      const guestToken = signRelayToken(signingSecret, {
        sessionId: s.id,
        role: 'guest',
        uid: me.id,
      })
      const host = await store.getUser(s.hostUid)
      // NEVER return the host's private/home IP address to guests.
      sendJson(res, 200, {
        ok: true,
        sessionId: s.id,
        worldName: s.worldName,
        hostName: host?.username || 'Friend',
        relay: { host: publicHost, guestPort, useTls, guestToken },
      })
      return true
    }

    if (p === '/api/world-share/kick' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      const guestUid = String(body.guestUid || '').trim()
      if (!s || s.hostUid !== me.id) {
        sendJson(res, 403, { error: 'Only the host can kick guests.' })
        return true
      }
      if (!guestUid || guestUid === me.id) {
        sendJson(res, 400, { error: 'Invalid guest ID.' })
        return true
      }
      await store.markGuestState(s.id, guestUid, 'kicked')
      await callRelayAdmin(`/internal/sessions/${encodeURIComponent(s.id)}/kick/${encodeURIComponent(guestUid)}`)
      emitEvent(guestUid, 'guest_kicked', { sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/stop' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.hostUid !== me.id) {
        sendJson(res, 403, { error: 'Only the host can stop this session.' })
        return true
      }
      const prevGuests = await store.listActiveGuests(s.id)
      await store.updateSession(s.id, { status: 'stopped', stoppedAtMs: Date.now() })
      await store.revokeSessionInvitations(s.id)
      signalingStore.delete(s.id)
      await callRelayAdmin(`/internal/sessions/${encodeURIComponent(s.id)}/stop`)
      emitEvent(me.id, 'session_stopped', { sessionId: s.id })
      for (const g of prevGuests) emitEvent(g.uid, 'session_stopped', { sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    // ─── Ephemeral P2P ICE Signaling Routes (NEVER stores MC packets) ────
    if (p === '/api/world-share/signal/candidates' && req.method === 'POST') {
      if (!checkRate(`sig:${me.id}`, 30)) {
        sendJson(res, 429, { error: 'Too many signaling requests.' })
        return true
      }
      const sid = String(body.sessionId || '').trim()
      const s = await store.getSessionById(sid)
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendJson(res, 404, { error: 'Active session not found.' })
        return true
      }
      const isHost = s.hostUid === me.id
      if (!isHost && (!(await store.areFriends(s.hostUid, me.id)) || (await store.isBlocked(s.hostUid, me.id)))) {
        sendJson(res, 403, { error: 'Not authorized to exchange signaling for this session.' })
        return true
      }
      const clean = sanitizeIceCandidates(body.candidates)
      let byUid = signalingStore.get(sid)
      if (!byUid) {
        byUid = new Map()
        signalingStore.set(sid, byUid)
      }
      byUid.set(me.id, clean)
      if (isHost) {
        const guests = await store.listActiveGuests(sid)
        for (const g of guests) emitEvent(g.uid, 'p2p_candidates', { sessionId: sid, role: 'host', candidates: clean })
      } else {
        emitEvent(s.hostUid, 'p2p_candidates', { sessionId: sid, role: 'guest', fromUid: me.id, candidates: clean })
      }
      sendJson(res, 200, { ok: true, accepted: clean.length })
      return true
    }

    if (p === '/api/world-share/signal' && req.method === 'GET') {
      const sid = String(url.searchParams.get('sessionId') || '').trim()
      const s = await store.getSessionById(sid)
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendJson(res, 404, { error: 'Active session not found.' })
        return true
      }
      const isHost = s.hostUid === me.id
      if (!isHost && (!(await store.areFriends(s.hostUid, me.id)) || (await store.isBlocked(s.hostUid, me.id)))) {
        sendJson(res, 403, { error: 'Not authorized to read signaling for this session.' })
        return true
      }
      const byUid = signalingStore.get(sid) || new Map()
      const nowMs = Date.now()
      const peers = {}
      for (const [uid, cands] of byUid.entries()) {
        if (uid === me.id) continue
        if (!isHost && uid !== s.hostUid) continue // Guests only ever see the host's candidates
        peers[uid] = cands.filter((c) => c.expiresAtMs > nowMs)
      }
      sendJson(res, 200, { ok: true, sessionId: sid, peers })
      return true
    }

    if (p === '/api/world-share/signal/state' && req.method === 'POST') {
      const sid = String(body.sessionId || '').trim()
      const s = await store.getSessionById(sid)
      if (!s || s.status === 'stopped') {
        sendJson(res, 404, { error: 'Active session not found.' })
        return true
      }
      const isHost = s.hostUid === me.id
      if (!isHost && (!(await store.areFriends(s.hostUid, me.id)) || (await store.isBlocked(s.hostUid, me.id)))) {
        sendJson(res, 403, { error: 'Not authorized.' })
        return true
      }
      const state = String(body.state || '').slice(0, 32)
      const mode = String(body.mode || '').slice(0, 32)
      emitEvent(s.hostUid, 'p2p_state', { sessionId: sid, uid: me.id, state, mode })
      sendJson(res, 200, { ok: true })
      return true
    }

    // ─── Party Routes ─────────────────────────────────────────────────────
    if (p === '/api/party' && req.method === 'GET') {
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/create' && req.method === 'POST') {
      const existing = await store.getPartyByMember(me.id)
      if (!existing) await store.createParty(me.id)
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/invite' && req.method === 'POST') {
      if (!checkRate(`pinvite:${me.id}`, MAX_INVITES_PER_MIN)) {
        sendJson(res, 429, { error: 'Party invite rate limit reached.' })
        return true
      }
      const friendUid = String(body.friendUid || '').trim()
      if (!friendUid || friendUid === me.id || !(await store.areFriends(me.id, friendUid)) || (await store.isBlocked(me.id, friendUid))) {
        sendJson(res, 403, { error: 'You can only invite verified friends to a party.' })
        return true
      }
      let party = await store.getPartyByMember(me.id)
      if (!party) party = await store.createParty(me.id)
      if (party.leaderUid !== me.id) {
        sendJson(res, 403, { error: 'Only the party leader can invite players.' })
        return true
      }
      if (party.members.length >= MAX_PARTY_SIZE) {
        sendJson(res, 409, { error: `Party is full (max ${MAX_PARTY_SIZE}).` })
        return true
      }
      await store.createPartyInvite({ partyId: party.id, fromUid: me.id, toUid: friendUid })
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/respond' && req.method === 'POST') {
      const inv = await store.getPartyInviteById(String(body.inviteId || ''))
      const action = String(body.action || '')
      if (!inv || inv.toUid !== me.id || inv.status !== 'pending' || inv.expiresAtMs <= Date.now()) {
        sendJson(res, 404, { error: 'Party invitation not found or expired.' })
        return true
      }
      if (action !== 'accept' && action !== 'decline') {
        sendJson(res, 400, { error: 'Invalid party invite action.' })
        return true
      }
      if (action === 'decline') {
        await store.updatePartyInvite(inv.id, { status: 'declined' })
        sendJson(res, 200, await buildPartyPayload(me.id))
        return true
      }
      const party = await store.getPartyById(inv.partyId)
      if (!party) {
        sendJson(res, 410, { error: 'Party no longer exists.' })
        return true
      }
      if (party.members.length >= MAX_PARTY_SIZE && !party.members.includes(me.id)) {
        sendJson(res, 409, { error: 'Party is full.' })
        return true
      }
      await store.updateParty(party.id, (pt) => {
        if (!pt.members.includes(me.id)) pt.members.push(me.id)
      })
      await store.updatePartyInvite(inv.id, { status: 'accepted' })
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/leave' && req.method === 'POST') {
      const party = await store.getPartyByMember(me.id)
      if (party) {
        if (party.members.length <= 1) {
          await store.deleteParty(party.id)
        } else {
          await store.updateParty(party.id, (pt) => {
            pt.members = pt.members.filter((m) => m !== me.id)
            if (pt.leaderUid === me.id) pt.leaderUid = pt.members[0]
          })
        }
      }
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/disband' && req.method === 'POST') {
      const party = await store.getPartyByMember(me.id)
      if (!party || party.leaderUid !== me.id) {
        sendJson(res, 403, { error: 'Only the party leader can disband.' })
        return true
      }
      await store.deleteParty(party.id)
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/kick' && req.method === 'POST') {
      const party = await store.getPartyByMember(me.id)
      const target = String(body.memberUid || '').trim()
      if (!party || party.leaderUid !== me.id) {
        sendJson(res, 403, { error: 'Only the party leader can kick members.' })
        return true
      }
      if (!target || target === me.id || !party.members.includes(target)) {
        sendJson(res, 400, { error: 'Invalid party member.' })
        return true
      }
      await store.updateParty(party.id, (pt) => {
        pt.members = pt.members.filter((m) => m !== target)
      })
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    if (p === '/api/party/promote' && req.method === 'POST') {
      const party = await store.getPartyByMember(me.id)
      const target = String(body.memberUid || '').trim()
      if (!party || party.leaderUid !== me.id) {
        sendJson(res, 403, { error: 'Only the party leader can promote.' })
        return true
      }
      if (!target || !party.members.includes(target)) {
        sendJson(res, 400, { error: 'Target is not in your party.' })
        return true
      }
      await store.updateParty(party.id, (pt) => {
        pt.leaderUid = target
      })
      sendJson(res, 200, await buildPartyPayload(me.id))
      return true
    }

    sendJson(res, 404, { error: 'Unknown world-share or party endpoint.' })
    return true
  }
}
