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

/**
 * In-memory store implementing the exact data contract of the Supabase migration
 * (20261227_phase33_world_hosting.sql) for automated testing and local dry-runs.
 * Production deployments should pass a Supabase-backed store using service_role.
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
    listJoinableFriendSessions: async (viewerUid, nowMs = Date.now()) => {
      const out = []
      for (const s of sessions.values()) {
        if (s.hostUid === viewerUid) continue
        if (s.status !== 'active' && s.status !== 'paused') continue
        if (s.expiresAtMs <= nowMs) continue
        if (nowMs - s.lastHeartbeatAtMs > 3 * 60_000) continue
        if (s.privacy !== 'friends-only' && s.privacy !== 'public-friends') continue
        if (!friendPairs.has(pairKey(viewerUid, s.hostUid))) continue
        if (blockPairs.has(`${viewerUid}|${s.hostUid}`) || blockPairs.has(`${s.hostUid}|${viewerUid}`)) continue
        const host = userMap.get(s.hostUid)
        out.push({
          id: s.id,
          sessionId: s.id,
          hostUid: s.hostUid,
          hostUsername: host?.username || 'Friend',
          mcUuid: host?.mcUuid || '',
          worldName: s.worldName,
          mcVersion: s.mcVersion,
          privacy: s.privacy,
          maxPlayers: s.maxPlayers,
          joinsPaused: s.joinsPaused,
        })
      }
      return out
    },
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
        joinsPaused: false,
        status: 'active',
        lastHeartbeatAtMs: now,
        expiresAtMs: now + SESSION_TTL_MS,
        createdAtMs: now,
        stoppedAtMs: null,
      }
      sessions.set(s.id, s)
      return s
    },
    updateSession: async (sid, patch) => {
      const s = sessions.get(sid)
      if (!s) return null
      Object.assign(s, patch)
      return s
    },
    stopHostSessions: async (hostUid) => {
      const stopped = []
      const now = Date.now()
      for (const s of sessions.values()) {
        if (s.hostUid === hostUid && s.status !== 'stopped' && s.status !== 'expired') {
          s.status = 'stopped'
          s.stoppedAtMs = now
          stopped.push(s.id)
          for (const inv of invitations.values()) {
            if (inv.sessionId === s.id && inv.status === 'pending') inv.status = 'revoked'
          }
        }
      }
      return stopped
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
    createInvitation: async ({ sessionId, hostUid, recipientUid, ttlMs = INVITE_TTL_MS }) => {
      const now = Date.now()
      const inv = {
        id: crypto.randomUUID(),
        sessionId,
        hostUid,
        recipientUid,
        status: 'pending',
        tokenJti: crypto.randomUUID(),
        createdAtMs: now,
        expiresAtMs: now + ttlMs,
        respondedAtMs: null,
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
      for (const inv of invitations.values()) {
        if (inv.sessionId === sessionId && inv.status === 'pending') inv.status = 'revoked'
      }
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
