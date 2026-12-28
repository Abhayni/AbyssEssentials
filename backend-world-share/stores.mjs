import crypto from 'node:crypto'

const MAX_PLAYERS_DEFAULT = 8
const MIN_PLAYERS = 2
const MAX_PLAYERS_CAP = 16
const INVITE_TTL_MS = 30 * 60 * 1000
const SESSION_TTL_MS = 4 * 60 * 60 * 1000

export function clampPlayers(v) {
  const n = Number(v)
  if (!Number.isFinite(n) || n <= 0) return MAX_PLAYERS_DEFAULT
  return Math.max(MIN_PLAYERS, Math.min(MAX_PLAYERS_CAP, Math.floor(n)))
}

export function normalizePrivacy(v) {
  const s = String(v || '').toLowerCase()
  if (s === 'friends-only' || s === 'friends') return 'friends-only'
  if (s === 'public-friends' || s === 'public') return 'public-friends'
  return 'invite-only'
}

export function sanitizeWorldName(raw) {
  const s = String(raw || '').replace(/[\r\n\t]/g, ' ').trim()
  return (s || 'Survival World').slice(0, 64)
}

export function hashSecret(raw) {
  return crypto.createHash('sha256').update(String(raw || ''), 'utf8').digest('hex')
}

export function generateOpaqueSecret(bytes = 24) {
  return crypto.randomBytes(bytes).toString('base64url')
}

/**
 * In-memory store implementing the exact data contract of the Supabase migrations
 * (20261227_phase33_world_hosting.sql + 2026122801_phase9_world_share.sql) for automated
 * testing and local dry-runs.
 * Production deployments MUST pass a Supabase-backed store using service_role.
 */
export function createMemoryStore({ users = [], friendships = [], blocks = [] } = {}) {
  const userMap = new Map(users.map((u) => [u.id, u]))
  const friendPairs = new Set(friendships.map(([a, b]) => (a < b ? `${a}|${b}` : `${b}|${a}`)))
  const blockPairs = new Set(blocks.map(([blocker, blocked]) => `${blocker}|${blocked}`))
  const sessions = new Map()
  const invitations = new Map()
  const guests = new Map()
  const parties = new Map()
  const partyInvites = new Map()
  const relayAllocations = new Map()
  const joinAuthorizations = new Map()
  const events = []

  const pairKey = (a, b) => (a < b ? `${a}|${b}` : `${b}|${a}`)

  return {
    getUser: async (id) => userMap.get(id) || null,
    areFriends: async (a, b) => a !== b && friendPairs.has(pairKey(a, b)),
    isBlocked: async (a, b) => blockPairs.has(`${a}|${b}`) || blockPairs.has(`${b}|${a}`),

    // World sessions
    getActiveSessionByHost: async (hostUid, nowMs = Date.now()) => {
      for (const s of sessions.values()) {
        if (s.hostUid === hostUid && (s.status === 'active' || s.status === 'paused' || s.status === 'starting') && s.expiresAtMs > nowMs) {
          return s
        }
      }
      return null
    },
    getSessionById: async (sid) => sessions.get(sid) || null,
    createSession: async (data) => {
      const now = Date.now()
      const s = {
        id: crypto.randomUUID(),
        hostUid: data.hostUid,
        worldName: sanitizeWorldName(data.worldName),
        mcVersion: String(data.mcVersion || '1.21.4').slice(0, 32),
        gameMode: ['survival', 'creative', 'adventure', 'spectator'].includes(String(data.gameMode || '').toLowerCase())
          ? String(data.gameMode).toLowerCase() : 'survival',
        allowCheats: Boolean(data.allowCheats),
        privacy: normalizePrivacy(data.privacy),
        maxPlayers: clampPlayers(data.maxPlayers),
        protocolVersion: Number(data.protocolVersion || 1),
        relayAllocationId: null,
        joinsPaused: false,
        status: 'active',
        lastHeartbeatAtMs: now,
        expiresAtMs: now + SESSION_TTL_MS,
        createdAtMs: now,
        updatedAtMs: now,
        stoppedAtMs: null,
      }
      sessions.set(s.id, s)
      return s
    },
    updateSession: async (sid, patch) => {
      const s = sessions.get(sid)
      if (!s) return null
      Object.assign(s, patch, { updatedAtMs: Date.now() })
      return s
    },
    stopHostSessions: async (hostUid) => {
      const stopped = []
      const now = Date.now()
      for (const s of sessions.values()) {
        if (s.hostUid === hostUid && s.status !== 'stopped' && s.status !== 'expired') {
          s.status = 'stopped'
          s.stoppedAtMs = now
          s.updatedAtMs = now
          stopped.push(s.id)
          for (const inv of invitations.values()) {
            if (inv.sessionId === s.id && inv.status === 'pending') inv.status = 'revoked'
          }
          for (const auth of joinAuthorizations.values()) {
            if (auth.sessionId === s.id && auth.status === 'issued') auth.status = 'revoked'
          }
          for (const alloc of relayAllocations.values()) {
            if (alloc.sessionId === s.id && (alloc.status === 'allocated' || alloc.status === 'host_connected')) {
              alloc.status = 'closed'
              alloc.closedAtMs = now
            }
          }
        }
      }
      return stopped
    },

    // Relay allocations
    createRelayAllocation: async (data) => {
      const now = Date.now()
      const alloc = {
        id: crypto.randomUUID(),
        sessionId: data.sessionId,
        hostUid: data.hostUid,
        relayHost: String(data.relayHost || ''),
        hostPort: Number(data.hostPort || 25569),
        guestPort: Number(data.guestPort || 25570),
        region: String(data.region || 'bom').slice(0, 32),
        useTls: data.useTls !== false,
        protocolVersion: Number(data.protocolVersion || 1),
        status: 'allocated',
        maxConnections: Math.max(1, Math.min(15, Number(data.maxConnections || 7))),
        allocatedAtMs: now,
        expiresAtMs: now + SESSION_TTL_MS,
        closedAtMs: null,
        updatedAtMs: now,
      }
      relayAllocations.set(alloc.sessionId, alloc)
      const s = sessions.get(alloc.sessionId)
      if (s) s.relayAllocationId = alloc.id
      return alloc
    },
    getRelayAllocationBySession: async (sessionId) => relayAllocations.get(sessionId) || null,
    updateRelayAllocation: async (sessionId, patch) => {
      const alloc = relayAllocations.get(sessionId)
      if (!alloc) return null
      Object.assign(alloc, patch, { updatedAtMs: Date.now() })
      return alloc
    },

    // One-time join authorizations (hashed ticket only; replay protected)
    createJoinAuthorization: async ({ sessionId, invitationId, hostUid, guestUid, ticketHash, protocolVersion = 1, ttlMs = 2 * 60 * 1000 }) => {
      const now = Date.now()
      const auth = {
        id: crypto.randomUUID(),
        sessionId,
        invitationId,
        hostUid,
        guestUid,
        ticketHash,
        protocolVersion,
        status: 'issued',
        createdAtMs: now,
        expiresAtMs: now + ttlMs,
        consumedAtMs: null,
      }
      joinAuthorizations.set(ticketHash, auth)
      return auth
    },
    getJoinAuthorizationByHash: async (ticketHash) => joinAuthorizations.get(ticketHash) || null,
    consumeJoinAuthorization: async (ticketHash, guestUid, expectedProtocol = 1, nowMs = Date.now()) => {
      const auth = joinAuthorizations.get(ticketHash)
      if (!auth) return { ok: false, code: 'JOIN_TICKET_NOT_FOUND', error: 'Join authorization not found.' }
      if (auth.guestUid !== guestUid) return { ok: false, code: 'JOIN_TICKET_FORBIDDEN', error: 'Join authorization belongs to another user.' }
      if (auth.status === 'consumed') return { ok: false, code: 'JOIN_TICKET_REPLAYED', error: 'Join authorization has already been used.' }
      if (auth.status !== 'issued') return { ok: false, code: 'JOIN_TICKET_REVOKED', error: 'Join authorization was revoked.' }
      if (auth.expiresAtMs <= nowMs) {
        auth.status = 'expired'
        return { ok: false, code: 'JOIN_TICKET_EXPIRED', error: 'Join authorization has expired.' }
      }
      if (auth.protocolVersion !== expectedProtocol) {
        return { ok: false, code: 'PROTOCOL_VERSION_MISMATCH', error: 'Incompatible relay protocol version.' }
      }
      auth.status = 'consumed'
      auth.consumedAtMs = nowMs
      return { ok: true, auth }
    },
    revokeSessionJoinAuthorizations: async (sessionId) => {
      let count = 0
      for (const auth of joinAuthorizations.values()) {
        if (auth.sessionId === sessionId && auth.status === 'issued') {
          auth.status = 'revoked'
          count++
        }
      }
      return count
    },

    // Audit events
    recordEvent: async (sessionId, actorUid, eventType, detail = {}) => {
      const ev = { id: events.length + 1, sessionId, actorUid, eventType, detail, createdAtMs: Date.now() }
      events.push(ev)
      if (events.length > 2000) events.shift()
      return ev
    },

    // Invitations
    getInvitationById: async (id) => invitations.get(id) || null,
    findPendingInvitation: async (sessionId, recipientUid, nowMs = Date.now()) => {
      for (const inv of invitations.values()) {
        if (inv.sessionId === sessionId && inv.recipientUid === recipientUid && inv.status === 'pending' && inv.expiresAtMs > nowMs) {
          return inv
        }
      }
      return null
    },
    createInvitation: async ({ sessionId, hostUid, recipientUid, partyId = null, inviteSecretHash = null, ttlMs = INVITE_TTL_MS }) => {
      const now = Date.now()
      const inv = {
        id: crypto.randomUUID(),
        sessionId,
        hostUid,
        recipientUid,
        partyId,
        inviteSecretHash,
        status: 'pending',
        tokenJti: crypto.randomUUID(),
        createdAtMs: now,
        expiresAtMs: now + ttlMs,
        respondedAtMs: null,
        consumedAtMs: null,
      }
      invitations.set(inv.id, inv)
      return inv
    },
    updateInvitation: async (id, patch) => {
      const inv = invitations.get(id)
      if (!inv) return null
      Object.assign(inv, patch)
      return inv
    },
    revokeSessionInvitations: async (sessionId) => {
      let revoked = 0
      for (const inv of invitations.values()) {
        if (inv.sessionId === sessionId && inv.status === 'pending') {
          inv.status = 'revoked'
          revoked++
        }
      }
      for (const auth of joinAuthorizations.values()) {
        if (auth.sessionId === sessionId && auth.status === 'issued') {
          auth.status = 'revoked'
        }
      }
      return revoked
    },
    listInvitationsBySession: async (sessionId, nowMs = Date.now()) => {
      const out = []
      for (const inv of invitations.values()) {
        if (inv.sessionId !== sessionId) continue
        if (inv.status === 'pending' && inv.expiresAtMs <= nowMs) inv.status = 'expired'
        const u = userMap.get(inv.recipientUid)
        out.push({
          id: inv.id,
          inviteId: inv.id,
          sessionId: inv.sessionId,
          recipientUid: inv.recipientUid,
          recipientUsername: u?.username || 'Player',
          partyId: inv.partyId || null,
          status: inv.status,
          expiresAt: new Date(inv.expiresAtMs).toISOString(),
        })
      }
      return out
    },
    listPendingInvitesForRecipient: async (recipientUid, nowMs = Date.now()) => {
      const out = []
      for (const inv of invitations.values()) {
        if (inv.recipientUid !== recipientUid || inv.status !== 'pending' || inv.expiresAtMs <= nowMs) continue
        const s = sessions.get(inv.sessionId)
        if (!s || (s.status !== 'active' && s.status !== 'paused') || s.expiresAtMs <= nowMs) continue
        const host = userMap.get(inv.hostUid)
        out.push({
          id: inv.id,
          inviteId: inv.id,
          sessionId: inv.sessionId,
          fromUid: inv.hostUid,
          fromUsername: host?.username || 'Friend',
          mcUuid: host?.mcUuid || '',
          worldName: s.worldName,
          maxPlayers: s.maxPlayers,
          privacy: s.privacy,
          partyId: inv.partyId || null,
          expiresAt: new Date(inv.expiresAtMs).toISOString(),
        })
      }
      return out
    },

    // Guests
    listActiveGuests: async (sessionId) => {
      const out = []
      for (const g of guests.values()) {
        if (g.sessionId === sessionId && (g.state === 'joining' || g.state === 'connected')) {
          const u = userMap.get(g.guestUid)
          out.push({
            uid: g.guestUid,
            id: g.guestUid,
            username: g.mcUsername || u?.username || 'Guest',
            mcUuid: u?.mcUuid || '',
            state: g.state,
          })
        }
      }
      return out
    },
    upsertGuest: async ({ sessionId, guestUid, mcUsername, state }) => {
      const key = `${sessionId}|${guestUid}`
      const g = { sessionId, guestUid, mcUsername, state, joinedAtMs: Date.now(), leftAtMs: null }
      guests.set(key, g)
      return g
    },
    markGuestState: async (sessionId, guestUid, state) => {
      const g = guests.get(`${sessionId}|${guestUid}`)
      if (!g) return null
      g.state = state
      if (state === 'left' || state === 'kicked') g.leftAtMs = Date.now()
      return g
    },

    // Parties
    getPartyByMember: async (uid) => {
      for (const p of parties.values()) {
        if (p.members.includes(uid)) return p
      }
      return null
    },
    getPartyById: async (id) => parties.get(id) || null,
    createParty: async (leaderUid) => {
      const p = {
        id: crypto.randomUUID(),
        leaderUid,
        members: [leaderUid],
        createdAtMs: Date.now(),
        expiresAtMs: Date.now() + SESSION_TTL_MS,
      }
      parties.set(p.id, p)
      return p
    },
    updateParty: async (id, fn) => {
      const p = parties.get(id)
      if (!p) return null
      fn(p)
      return p
    },
    deleteParty: async (id) => {
      parties.delete(id)
      for (const inv of partyInvites.values()) {
        if (inv.partyId === id && inv.status === 'pending') inv.status = 'canceled'
      }
    },
    createPartyInvite: async ({ partyId, fromUid, toUid }) => {
      const inv = {
        id: crypto.randomUUID(),
        partyId,
        fromUid,
        toUid,
        status: 'pending',
        createdAtMs: Date.now(),
        expiresAtMs: Date.now() + 10 * 60 * 1000,
      }
      partyInvites.set(inv.id, inv)
      return inv
    },
    getPartyInviteById: async (id) => partyInvites.get(id) || null,
    listPendingPartyInvites: async (uid, nowMs = Date.now()) => {
      const out = []
      for (const inv of partyInvites.values()) {
        if (inv.toUid !== uid || inv.status !== 'pending' || inv.expiresAtMs <= nowMs) continue
        if (!parties.has(inv.partyId)) continue
        const from = userMap.get(inv.fromUid)
        out.push({
          id: inv.id,
          inviteId: inv.id,
          partyId: inv.partyId,
          fromUid: inv.fromUid,
          fromUsername: from?.username || 'Friend',
          mcUuid: from?.mcUuid || '',
          expiresAt: new Date(inv.expiresAtMs).toISOString(),
        })
      }
      return out
    },
    updatePartyInvite: async (id, patch) => {
      const inv = partyInvites.get(id)
      if (!inv) return null
      Object.assign(inv, patch)
      return inv
    },
  }
}
