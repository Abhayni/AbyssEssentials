import { signRelayToken } from './token.mjs'
import { clampPlayers, generateOpaqueSecret, hashSecret, normalizePrivacy, sanitizeWorldName } from './stores.mjs'

const DEFAULT_RATE_WINDOW_MS = 60_000
const MAX_INVITES_PER_MIN = 10
const MAX_CREATES_PER_MIN = 6
const MAX_JOINS_PER_MIN = 20
const MAX_PARTY_SIZE = 8
const HEARTBEAT_ONLINE_MS = 3 * 60_000
const RELAY_PROTOCOL_VERSION = 1

/**
 * Drop-in HTTP handler implementing all Phase 2, 3.3 & Phase 9 endpoints:
 *   World Share: /api/world-share{,/health,/create,/allocate-relay,/register-host,/register-guest,/heartbeat,
 *                /refresh-host-token,/settings,/invite,/invite-party,/invitations,/members,/revoke,/revoke-all,
 *                /pause,/join-auth,/join,/respond,/kick,/stop}
 *   Parties:     /api/party{,/create,/invite,/respond,/leave,/disband,/kick,/promote}
 *
 * Designed to mount directly into Express on https://abyss-launcher.cloud.run OR run standalone.
 */
export function createWorldShareHandler({
  store,
  resolveUser, // async (req) => ({ id, username, mcUuid }) | null
  relayConfig = {},
  realtimeHub = null,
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

  function emitEvent(userIds, type, payload) {
    if (!realtimeHub || typeof realtimeHub.publish !== 'function') return
    const list = Array.isArray(userIds) ? userIds : [userIds]
    for (const uid of list) {
      if (uid) realtimeHub.publish(uid, type, payload)
    }
  }

  function relayDescriptor(tokenKey, token) {
    const out = { host: publicHost, hostPort, guestPort, useTls, protocolVersion: RELAY_PROTOCOL_VERSION }
    out[tokenKey] = token
    return out
  }

  async function serializeSession(session) {
    if (!session) return null
    const guests = await store.listActiveGuests(session.id)
    const alloc = typeof store.getRelayAllocationBySession === 'function'
      ? await store.getRelayAllocationBySession(session.id) : null
    return {
      id: session.id,
      sessionId: session.id,
      worldName: session.worldName,
      mcVersion: session.mcVersion,
      gameMode: session.gameMode,
      allowCheats: session.allowCheats,
      privacy: session.privacy,
      maxPlayers: session.maxPlayers,
      protocolVersion: session.protocolVersion || RELAY_PROTOCOL_VERSION,
      relayStatus: alloc?.status || 'allocated',
      joinsPaused: session.joinsPaused,
      status: session.status,
      expiresAt: new Date(session.expiresAtMs).toISOString(),
      createdAt: new Date(session.createdAtMs || Date.now()).toISOString(),
      guests,
    }
  }

  async function buildWorldSharePayload(uid) {
    const session = await store.getActiveSessionByHost(uid)
    const invites = await store.listPendingInvitesForRecipient(uid)
    return { session: await serializeSession(session), invites }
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

  function sendError(res, status, code, message) {
    sendJson(res, status, { code, error: message })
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
      sendError(res, 401, 'UNAUTHORIZED', 'Unauthorized — please sign in with your Abyss account.')
      return true
    }

    let body = {}
    if (req.method === 'POST') {
      try {
        body = await readJsonBody(req)
      } catch {
        sendError(res, 400, 'INVALID_JSON', 'Invalid JSON request body.')
        return true
      }
    }

    // ─── World Share Routes ───────────────────────────────────────────────
    try {
    if (p === '/api/world-share' && req.method === 'GET') {
      sendJson(res, 200, await buildWorldSharePayload(me.id))
      return true
    }

    if (p === '/api/world-share/create' && req.method === 'POST') {
      if (!checkRate(`create:${me.id}`, MAX_CREATES_PER_MIN)) {
        sendError(res, 429, 'RATE_LIMITED', 'Too many world share sessions created. Please wait.')
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendError(res, 503, 'RELAY_NOT_CONFIGURED', 'Abyss Relay is not configured yet.')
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
        protocolVersion: RELAY_PROTOCOL_VERSION,
        relayHost: publicHost,
        hostPort,
        guestPort,
        region: body.region || 'bom',
        useTls,
      })
      if (!session.relayAllocationId && typeof store.createRelayAllocation === 'function') {
        await store.createRelayAllocation({
          sessionId: session.id,
          hostUid: me.id,
          relayHost: publicHost,
          hostPort,
          guestPort,
          region: body.region || 'bom',
          useTls,
          protocolVersion: RELAY_PROTOCOL_VERSION,
          maxConnections: Math.max(1, session.maxPlayers - 1),
        })
      }
      if (typeof store.recordEvent === 'function' && typeof store.registerHostAtomic !== 'function') {
        await store.recordEvent(session.id, me.id, 'created', { maxPlayers: session.maxPlayers, privacy: session.privacy })
      }
      emitEvent(me.id, 'world_session_created', { sessionId: session.id, worldName: session.worldName, status: session.status })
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

    if (p === '/api/world-share/allocate-relay' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found or expired.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can allocate a relay for this session.')
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendError(res, 503, 'RELAY_NOT_CONFIGURED', 'Abyss Relay is not configured yet.')
        return true
      }
      const alloc = typeof store.createRelayAllocation === 'function'
        ? await store.createRelayAllocation({
          sessionId: s.id,
          hostUid: me.id,
          relayHost: publicHost,
          hostPort,
          guestPort,
          region: body.region || 'bom',
          useTls,
          protocolVersion: RELAY_PROTOCOL_VERSION,
          maxConnections: Math.max(1, s.maxPlayers - 1),
        })
        : null
      const hostToken = signRelayToken(signingSecret, {
        sessionId: s.id,
        role: 'host',
        uid: me.id,
        maxConn: Math.max(1, s.maxPlayers - 1),
        maxBytesPerMin: defaultBytesPerMin,
      })
      sendJson(res, 200, {
        ok: true,
        sessionId: s.id,
        allocation: alloc ? {
          id: alloc.id,
          region: alloc.region,
          status: alloc.status,
          protocolVersion: alloc.protocolVersion,
          expiresAt: new Date(alloc.expiresAtMs).toISOString(),
        } : null,
        relay: relayDescriptor('hostToken', hostToken),
      })
      return true
    }

    if (p === '/api/world-share/register-host' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found or expired.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can register the relay host.')
        return true
      }
      if (typeof store.registerHostAtomic === 'function') {
        await store.registerHostAtomic(s.id, me.id)
      } else {
        if (typeof store.updateRelayAllocation === 'function') {
          await store.updateRelayAllocation(s.id, { status: 'host_connected' })
        }
        await store.updateSession(s.id, { status: s.joinsPaused ? 'paused' : 'active', lastHeartbeatAtMs: Date.now() })
        if (typeof store.recordEvent === 'function') {
          await store.recordEvent(s.id, me.id, 'started', { protocolVersion: RELAY_PROTOCOL_VERSION })
        }
      }
      emitEvent(me.id, 'world_session_updated', { sessionId: s.id, relayStatus: 'host_connected' })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/register-guest' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found or expired.')
        return true
      }
      const state = body.state === 'left' ? 'left' : 'connected'
      if (typeof store.registerGuestAtomic === 'function') {
        try {
          await store.registerGuestAtomic(s.id, me.id, state)
        } catch (err) {
          sendError(res, err?.status || 403, err?.code || 'GUEST_NOT_AUTHORIZED', err?.message || 'Guest must obtain join authorization first.')
          return true
        }
      } else {
        const activeGuests = await store.listActiveGuests(s.id)
        const existing = activeGuests.find((g) => g.uid === me.id)
        if (!existing) {
          sendError(res, 403, 'GUEST_NOT_AUTHORIZED', 'Guest must obtain join authorization first.')
          return true
        }
        await store.markGuestState(s.id, me.id, state)
        if (typeof store.recordEvent === 'function') {
          await store.recordEvent(s.id, me.id, state === 'left' ? 'guest_left' : 'guest_joined', {})
        }
      }
      emitEvent(s.hostUid, 'world_session_updated', { sessionId: s.id, guestUid: me.id, state })
      sendJson(res, 200, { ok: true, sessionId: s.id, state })
      return true
    }

    if (p === '/api/world-share/settings' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found or expired.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can update session settings.')
        return true
      }
      if (typeof store.updateSettingsAtomic === 'function') {
        await store.updateSettingsAtomic(s.id, me.id, {
          worldName: body.worldName !== undefined ? sanitizeWorldName(body.worldName) : null,
          privacy: body.privacy !== undefined ? normalizePrivacy(body.privacy) : null,
          maxPlayers: body.maxPlayers !== undefined ? clampPlayers(body.maxPlayers) : null,
          joinsPaused: body.joinsPaused !== undefined ? Boolean(body.joinsPaused) : null,
        })
      } else {
        const patch = {}
        if (body.worldName !== undefined) patch.worldName = sanitizeWorldName(body.worldName)
        if (body.privacy !== undefined) patch.privacy = normalizePrivacy(body.privacy)
        if (body.maxPlayers !== undefined) patch.maxPlayers = clampPlayers(body.maxPlayers)
        if (body.joinsPaused !== undefined) {
          patch.joinsPaused = Boolean(body.joinsPaused)
          patch.status = patch.joinsPaused ? 'paused' : 'active'
        }
        await store.updateSession(s.id, patch)
      }
      emitEvent(me.id, 'world_settings_updated', { sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/heartbeat' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found or expired.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can send heartbeats.')
        return true
      }
      await store.updateSession(s.id, { lastHeartbeatAtMs: Date.now() })
      sendJson(res, 200, { ok: true })
      return true
    }

    if (p === '/api/world-share/refresh-host-token' && req.method === 'POST') {
      if (!checkRate(`refresh:${me.id}`, MAX_CREATES_PER_MIN)) {
        sendError(res, 429, 'RATE_LIMITED', 'Too many token refreshes. Please wait.')
        return true
      }
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found or expired.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can refresh the relay token.')
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendError(res, 503, 'RELAY_NOT_CONFIGURED', 'Abyss Relay is not configured.')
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

    if (p === '/api/world-share/invitations' && req.method === 'GET') {
      const incoming = await store.listPendingInvitesForRecipient(me.id)
      const hostSession = await store.getActiveSessionByHost(me.id)
      const outgoing = hostSession && typeof store.listInvitationsBySession === 'function'
        ? await store.listInvitationsBySession(hostSession.id) : []
      sendJson(res, 200, { ok: true, incoming, outgoing })
      return true
    }

    if (p === '/api/world-share/members' && req.method === 'GET') {
      const requestedSid = url.searchParams.get('sessionId') || ''
      const s = requestedSid
        ? await store.getSessionById(requestedSid)
        : await store.getActiveSessionByHost(me.id)
      if (!s) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Session not found.')
        return true
      }
      const members = await store.listActiveGuests(s.id)
      const isHost = s.hostUid === me.id
      const isMember = members.some((m) => m.uid === me.id)
      if (!isHost && !isMember) {
        sendError(res, 403, 'FORBIDDEN_MEMBERS', 'Not authorized to view session members.')
        return true
      }
      sendJson(res, 200, { ok: true, sessionId: s.id, maxPlayers: s.maxPlayers, members })
      return true
    }

    if (p === '/api/world-share/invite' && req.method === 'POST') {
      if (!checkRate(`invite:${me.id}`, MAX_INVITES_PER_MIN)) {
        sendError(res, 429, 'RATE_LIMITED', 'Invite rate limit reached. Please wait a moment.')
        return true
      }
      const s = await store.getSessionById(String(body.sessionId || ''))
      const friendUid = String(body.friendUid || '').trim()
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Active hosting session not found.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can invite friends.')
        return true
      }
      if (!friendUid || friendUid === me.id) {
        sendError(res, 400, 'INVALID_RECIPIENT', 'Invalid friend ID.')
        return true
      }
      if (!(await store.areFriends(me.id, friendUid)) || (await store.isBlocked(me.id, friendUid))) {
        sendError(res, 403, 'RECIPIENT_NOT_ALLOWED', 'You can only invite verified, unblocked friends.')
        return true
      }
      const dup = await store.findPendingInvitation(s.id, friendUid)
      if (dup) {
        sendError(res, 409, 'DUPLICATE_INVITE', 'A pending invite already exists for this friend.')
        return true
      }
      const inviteSecret = generateOpaqueSecret(24)
      const inv = await store.createInvitation({
        sessionId: s.id,
        hostUid: me.id,
        recipientUid: friendUid,
        inviteSecretHash: hashSecret(inviteSecret),
      })
      if (typeof store.recordEvent === 'function') {
        await store.recordEvent(s.id, me.id, 'invited', { recipientUid: friendUid })
      }
      emitEvent(friendUid, 'world_invite_received', {
        inviteId: inv.id,
        sessionId: s.id,
        fromUid: me.id,
        fromUsername: me.username || 'Friend',
        worldName: s.worldName,
        expiresAt: new Date(inv.expiresAtMs).toISOString(),
      })
      sendJson(res, 200, {
        ok: true,
        invite: {
          id: inv.id,
          sessionId: s.id,
          recipientUid: friendUid,
          inviteSecret,
          expiresAt: new Date(inv.expiresAtMs).toISOString(),
        },
        ...(await buildWorldSharePayload(me.id)),
      })
      return true
    }

    if (p === '/api/world-share/invite-party' && req.method === 'POST') {
      if (!checkRate(`invite:${me.id}`, MAX_INVITES_PER_MIN)) {
        sendError(res, 429, 'RATE_LIMITED', 'Invite rate limit reached. Please wait a moment.')
        return true
      }
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 404, 'SESSION_NOT_FOUND', 'Active hosting session not found.')
        return true
      }
      if (s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can invite party members.')
        return true
      }
      const party = await store.getPartyByMember(me.id)
      if (!party) {
        sendError(res, 404, 'PARTY_NOT_FOUND', 'You are not currently in a party.')
        return true
      }
      const invited = []
      const skipped = []
      for (const memberUid of party.members) {
        if (memberUid === me.id) continue
        if (await store.isBlocked(me.id, memberUid)) {
          skipped.push({ uid: memberUid, reason: 'blocked' })
          continue
        }
        const dup = await store.findPendingInvitation(s.id, memberUid)
        if (dup) {
          skipped.push({ uid: memberUid, reason: 'already_invited' })
          continue
        }
        const inviteSecret = generateOpaqueSecret(24)
        const inv = await store.createInvitation({
          sessionId: s.id,
          hostUid: me.id,
          recipientUid: memberUid,
          partyId: party.id,
          inviteSecretHash: hashSecret(inviteSecret),
        })
        invited.push({ id: inv.id, recipientUid: memberUid, expiresAt: new Date(inv.expiresAtMs).toISOString() })
        emitEvent(memberUid, 'world_invite_received', {
          inviteId: inv.id,
          sessionId: s.id,
          fromUid: me.id,
          fromUsername: me.username || 'Friend',
          worldName: s.worldName,
          partyId: party.id,
          expiresAt: new Date(inv.expiresAtMs).toISOString(),
        })
      }
      sendJson(res, 200, { ok: true, invited, skipped, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/revoke' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      const inv = await store.getInvitationById(String(body.inviteId || ''))
      if (!s || s.hostUid !== me.id || !inv || inv.sessionId !== s.id) {
        sendError(res, 403, 'FORBIDDEN_REVOKE', 'Not authorized to revoke this invitation.')
        return true
      }
      if (typeof store.revokeInvitationAtomic === 'function') {
        await store.revokeInvitationAtomic(s.id, me.id, inv.id)
      } else {
        await store.updateInvitation(inv.id, { status: 'revoked' })
        if (typeof store.recordEvent === 'function') {
          await store.recordEvent(s.id, me.id, 'revoked', { inviteId: inv.id })
        }
      }
      emitEvent(inv.recipientUid, 'world_invite_revoked', { inviteId: inv.id, sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/revoke-all' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can revoke all invitations.')
        return true
      }
      const revokedCount = await store.revokeSessionInvitations(s.id, me.id)
      if (typeof store.recordEvent === 'function' && typeof store.revokeInvitationAtomic !== 'function') {
        await store.recordEvent(s.id, me.id, 'revoked', { scope: 'all', revokedCount: Number(revokedCount || 0) })
      }
      sendJson(res, 200, { ok: true, revokedCount: Number(revokedCount || 0), ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/pause' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.hostUid !== me.id || s.status === 'stopped') {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Not authorized to modify this session.')
        return true
      }
      const paused = Boolean(body.paused)
      await store.updateSession(s.id, { joinsPaused: paused, status: paused ? 'paused' : 'active' })
      if (typeof store.recordEvent === 'function') {
        await store.recordEvent(s.id, me.id, paused ? 'paused' : 'resumed', {})
      }
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/respond' && req.method === 'POST') {
      const inv = await store.getInvitationById(String(body.inviteId || ''))
      const action = String(body.action || '')
      if (!inv || inv.recipientUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_INVITE', 'Invitation not found or not addressed to you.')
        return true
      }
      if (action !== 'accept' && action !== 'decline') {
        sendError(res, 400, 'INVALID_ACTION', 'Invalid invite action.')
        return true
      }
      if (inv.status === 'revoked') {
        sendError(res, 403, 'INVITE_REVOKED', 'This invitation was revoked by the host.')
        return true
      }
      if (inv.expiresAtMs <= Date.now()) {
        await store.updateInvitation(inv.id, { status: 'expired' })
        sendError(res, 410, 'INVITE_EXPIRED', 'This invitation has expired.')
        return true
      }
      await store.updateInvitation(inv.id, {
        status: action === 'accept' ? 'accepted' : 'declined',
        respondedAtMs: Date.now(),
      })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/join-auth' && req.method === 'POST') {
      if (!checkRate(`join:${me.id}`, MAX_JOINS_PER_MIN)) {
        sendError(res, 429, 'RATE_LIMITED', 'Too many join authorization attempts. Please wait.')
        return true
      }
      const reqProtocol = Number(body.protocolVersion ?? RELAY_PROTOCOL_VERSION)
      if (reqProtocol !== RELAY_PROTOCOL_VERSION) {
        sendError(res, 400, 'PROTOCOL_VERSION_MISMATCH', `Unsupported protocol version (expected ${RELAY_PROTOCOL_VERSION}).`)
        return true
      }
      const inv = await store.getInvitationById(String(body.inviteId || ''))
      if (!inv) {
        sendError(res, 404, 'INVITE_NOT_FOUND', 'Invitation not found.')
        return true
      }
      if (inv.recipientUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_INVITE', 'This invitation does not belong to your account.')
        return true
      }
      if (inv.status === 'revoked') {
        sendError(res, 403, 'INVITE_REVOKED', 'This invitation was revoked by the host.')
        return true
      }
      if (inv.expiresAtMs <= Date.now() || inv.status === 'expired') {
        await store.updateInvitation(inv.id, { status: 'expired' })
        sendError(res, 410, 'INVITE_EXPIRED', 'This invitation has expired.')
        return true
      }
      if (body.inviteSecret && inv.inviteSecretHash && hashSecret(body.inviteSecret) !== inv.inviteSecretHash) {
        sendError(res, 403, 'INVALID_INVITE_SECRET', 'Invalid invitation secret.')
        return true
      }
      const s = await store.getSessionById(inv.sessionId)
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 410, 'SESSION_OFFLINE', "Host's world session is offline.")
        return true
      }
      if (Date.now() - s.lastHeartbeatAtMs > HEARTBEAT_ONLINE_MS) {
        sendError(res, 410, 'HOST_HEARTBEAT_TIMEOUT', 'Host appears offline (heartbeat timed out).')
        return true
      }
      if (await store.isBlocked(s.hostUid, me.id)) {
        sendError(res, 403, 'USER_BLOCKED', 'You are blocked from joining this world.')
        return true
      }
      const isFriend = await store.areFriends(s.hostUid, me.id)
      const isPartyOk = inv.partyId
        ? Boolean((await store.getPartyById(inv.partyId))?.members?.includes(me.id))
        : false
      if (!isFriend && !isPartyOk) {
        sendError(res, 403, 'NOT_AUTHORIZED', 'You are not authorized to join this world.')
        return true
      }
      if (s.joinsPaused) {
        sendError(res, 409, 'SESSION_PAUSED', 'Host has temporarily paused new joins.')
        return true
      }
      const activeGuests = await store.listActiveGuests(s.id)
      const alreadyIn = activeGuests.some((g) => g.uid === me.id)
      if (!alreadyIn && activeGuests.length >= Math.max(1, s.maxPlayers - 1)) {
        sendError(res, 409, 'SESSION_FULL', `World is full (${s.maxPlayers}/${s.maxPlayers} players).`)
        return true
      }
      const joinTicket = generateOpaqueSecret(24)
      const auth = await store.createJoinAuthorization({
        sessionId: s.id,
        invitationId: inv.id,
        hostUid: s.hostUid,
        guestUid: me.id,
        ticketHash: hashSecret(joinTicket),
        protocolVersion: RELAY_PROTOCOL_VERSION,
      })
      sendJson(res, 200, {
        ok: true,
        authorizationId: auth.id,
        sessionId: s.id,
        inviteId: inv.id,
        joinTicket,
        protocolVersion: RELAY_PROTOCOL_VERSION,
        expiresAt: new Date(auth.expiresAtMs).toISOString(),
      })
      return true
    }

    if (p === '/api/world-share/join' && req.method === 'POST') {
      if (!checkRate(`join:${me.id}`, MAX_JOINS_PER_MIN)) {
        sendError(res, 429, 'RATE_LIMITED', 'Too many join attempts. Please wait.')
        return true
      }
      const reqProtocol = Number(body.protocolVersion ?? RELAY_PROTOCOL_VERSION)
      if (reqProtocol !== RELAY_PROTOCOL_VERSION) {
        sendError(res, 400, 'PROTOCOL_VERSION_MISMATCH', `Unsupported protocol version (expected ${RELAY_PROTOCOL_VERSION}).`)
        return true
      }
      const inv = await store.getInvitationById(String(body.inviteId || ''))
      if (!inv) {
        sendError(res, 404, 'INVITE_NOT_FOUND', 'Invitation not found.')
        return true
      }
      if (inv.recipientUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_INVITE', 'This invitation does not belong to your account.')
        return true
      }
      if (inv.status === 'revoked') {
        sendError(res, 403, 'INVITE_REVOKED', 'This invitation was revoked by the host.')
        return true
      }
      if (inv.expiresAtMs <= Date.now() || inv.status === 'expired') {
        await store.updateInvitation(inv.id, { status: 'expired' })
        sendError(res, 410, 'INVITE_EXPIRED', 'This invitation has expired.')
        return true
      }
      if (body.inviteSecret && inv.inviteSecretHash && hashSecret(body.inviteSecret) !== inv.inviteSecretHash) {
        sendError(res, 403, 'INVALID_INVITE_SECRET', 'Invalid invitation secret.')
        return true
      }
      // If caller supplies a one-time joinTicket (Phase 9 flow), consume it atomically.
      if (body.joinTicket !== undefined && typeof store.consumeJoinAuthorization === 'function') {
        const consumed = await store.consumeJoinAuthorization(hashSecret(body.joinTicket), me.id, reqProtocol)
        if (!consumed.ok) {
          const status = consumed.code === 'JOIN_TICKET_REPLAYED' || consumed.code === 'JOIN_TICKET_EXPIRED' ? 409 : 403
          sendError(res, status, consumed.code, consumed.error)
          return true
        }
        if (consumed.auth.invitationId !== inv.id) {
          sendError(res, 403, 'JOIN_TICKET_MISMATCH', 'Join ticket does not match invitation.')
          return true
        }
      }
      const s = await store.getSessionById(inv.sessionId)
      if (!s || s.status === 'stopped' || s.status === 'expired' || s.expiresAtMs <= Date.now()) {
        sendError(res, 410, 'SESSION_OFFLINE', "Host's world session is offline.")
        return true
      }
      if (Date.now() - s.lastHeartbeatAtMs > HEARTBEAT_ONLINE_MS) {
        sendError(res, 410, 'HOST_HEARTBEAT_TIMEOUT', 'Host appears offline (heartbeat timed out).')
        return true
      }
      if (await store.isBlocked(s.hostUid, me.id)) {
        sendError(res, 403, 'USER_BLOCKED', 'You are not authorized to join this world.')
        return true
      }
      const isFriend = await store.areFriends(s.hostUid, me.id)
      const isPartyOk = inv.partyId
        ? Boolean((await store.getPartyById(inv.partyId))?.members?.includes(me.id))
        : false
      if (!isFriend && !isPartyOk) {
        sendError(res, 403, 'NOT_AUTHORIZED', 'You are not authorized to join this world.')
        return true
      }
      if (s.joinsPaused) {
        sendError(res, 409, 'SESSION_PAUSED', 'Host has temporarily paused new joins.')
        return true
      }
      const activeGuests = await store.listActiveGuests(s.id)
      const alreadyIn = activeGuests.some((g) => g.uid === me.id)
      if (!alreadyIn && activeGuests.length >= Math.max(1, s.maxPlayers - 1)) {
        sendError(res, 409, 'SESSION_FULL', `World is full (${s.maxPlayers}/${s.maxPlayers} players).`)
        return true
      }
      if (!publicHost || signingSecret.length < 32) {
        sendError(res, 503, 'RELAY_NOT_CONFIGURED', 'Abyss Relay is not configured yet.')
        return true
      }
      await store.updateInvitation(inv.id, { status: 'accepted', respondedAtMs: Date.now(), consumedAtMs: Date.now() })
      await store.upsertGuest({ sessionId: s.id, guestUid: me.id, mcUsername: me.username, state: 'joining' })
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
        relay: { host: publicHost, guestPort, useTls, protocolVersion: RELAY_PROTOCOL_VERSION, guestToken },
      })
      return true
    }

    if (p === '/api/world-share/kick' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      const guestUid = String(body.guestUid || '').trim()
      if (!s || s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can kick guests.')
        return true
      }
      if (!guestUid || guestUid === me.id) {
        sendError(res, 400, 'INVALID_GUEST', 'Invalid guest ID.')
        return true
      }
      if (typeof store.kickGuestAtomic === 'function') {
        await store.kickGuestAtomic(s.id, me.id, guestUid)
      } else {
        await store.markGuestState(s.id, guestUid, 'kicked')
        if (typeof store.recordEvent === 'function') {
          await store.recordEvent(s.id, me.id, 'guest_kicked', { guestUid })
        }
      }
      await callRelayAdmin(`/internal/sessions/${encodeURIComponent(s.id)}/kick/${encodeURIComponent(guestUid)}`)
      emitEvent(guestUid, 'world_guest_removed', { sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
      return true
    }

    if (p === '/api/world-share/stop' && req.method === 'POST') {
      const s = await store.getSessionById(String(body.sessionId || ''))
      if (!s || s.hostUid !== me.id) {
        sendError(res, 403, 'FORBIDDEN_NOT_HOST', 'Only the host can stop this session.')
        return true
      }
      const activeGuests = await store.listActiveGuests(s.id)
      const notifyIds = [me.id, ...activeGuests.map((g) => g.uid)]
      if (typeof store.terminateSessionAtomic === 'function') {
        await store.terminateSessionAtomic(s.id, me.id)
      } else {
        await store.updateSession(s.id, { status: 'stopped', stoppedAtMs: Date.now() })
        await store.revokeSessionInvitations(s.id)
        if (typeof store.updateRelayAllocation === 'function') {
          await store.updateRelayAllocation(s.id, { status: 'closed', closedAtMs: Date.now() })
        }
        if (typeof store.recordEvent === 'function') {
          await store.recordEvent(s.id, me.id, 'stopped', {})
        }
      }
      await callRelayAdmin(`/internal/sessions/${encodeURIComponent(s.id)}/stop`)
      emitEvent(notifyIds, 'world_session_terminated', { sessionId: s.id })
      sendJson(res, 200, { ok: true, ...(await buildWorldSharePayload(me.id)) })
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

    sendJson(res, 404, { code: 'NOT_FOUND', error: 'Unknown world-share or party endpoint.' })
    return true
    } catch (err) {
      const status = Number.isInteger(err?.status) && err.status >= 400 && err.status < 600 ? err.status : 500
      const code = typeof err?.code === 'string' && err.code ? err.code : 'INTERNAL_ERROR'
      const message = status >= 500 && !['DB_UNAVAILABLE', 'DB_TIMEOUT', 'DB_MALFORMED_RESPONSE'].includes(code)
        ? 'Request could not be completed.'
        : (err?.message || 'Request could not be completed.')
      sendError(res, status, code, message)
      return true
    }
  }
}
