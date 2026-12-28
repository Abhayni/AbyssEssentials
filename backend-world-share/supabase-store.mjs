import crypto from 'node:crypto'
import { clampPlayers, normalizePrivacy, sanitizeWorldName } from './stores.mjs'

const INVITE_TTL_MS = 30 * 60 * 1000
const SESSION_TTL_MS = 4 * 60 * 60 * 1000

/**
 * Zero-dependency PostgREST service_role store adapter aligned to the live
 * AbyssEssentials Supabase schema (pxevwfkhrlesfsllsoqm):
 *   public.users, public.friendships(user_low, user_high), public.user_blocks,
 *   public.world_sessions, public.world_invitations, public.world_session_guests,
 *   public.world_session_events, public.parties, public.party_members, public.party_invites
 *
 * SECURITY:
 *   - Uses SUPABASE_SERVICE_ROLE_KEY strictly on the trusted backend (never in clients).
 *   - Stores metadata ONLY — NEVER stores Minecraft gameplay TCP packets.
 */
export function createSupabaseStore({
  supabaseUrl = process.env.SUPABASE_URL || '',
  serviceRoleKey = process.env.SUPABASE_SERVICE_ROLE_KEY || '',
  fetchImpl = fetch,
} = {}) {
  const baseUrl = supabaseUrl.replace(/\/+$/, '')
  if (!baseUrl || !serviceRoleKey) {
    throw new Error('SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are required for createSupabaseStore')
  }

  async function pg(path, { method = 'GET', body, prefer = 'return=representation' } = {}) {
    const headers = {
      apikey: serviceRoleKey,
      Authorization: `Bearer ${serviceRoleKey}`,
      'Content-Type': 'application/json',
      Prefer: prefer,
    }
    const res = await fetchImpl(`${baseUrl}/rest/v1/${path}`, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(5000),
    })
    if (!res.ok) {
      const text = await res.text().catch(() => '')
      throw new Error(`Supabase REST ${method} ${path} failed (${res.status}): ${text.slice(0, 200)}`)
    }
    if (res.status === 204) return null
    const text = await res.text()
    return text ? JSON.parse(text) : null
  }

  const enc = encodeURIComponent
  const pairLowHigh = (a, b) => (a < b ? [a, b] : [b, a])

  const mapSession = (r) => r && ({
    id: r.id,
    hostUid: r.host_uid,
    worldName: r.world_name,
    mcVersion: r.mc_version,
    gameMode: r.game_mode,
    allowCheats: Boolean(r.allow_cheats),
    privacy: r.privacy,
    maxPlayers: r.max_players,
    joinsPaused: Boolean(r.joins_paused),
    status: r.status,
    lastHeartbeatAtMs: Date.parse(r.last_heartbeat_at),
    expiresAtMs: Date.parse(r.expires_at),
    createdAtMs: Date.parse(r.created_at),
    stoppedAtMs: r.stopped_at ? Date.parse(r.stopped_at) : null,
  })

  const mapInvite = (r) => r && ({
    id: r.id,
    sessionId: r.session_id,
    hostUid: r.host_uid,
    recipientUid: r.recipient_uid,
    status: r.status,
    tokenJti: r.token_jti,
    createdAtMs: Date.parse(r.created_at),
    expiresAtMs: Date.parse(r.expires_at),
    respondedAtMs: r.responded_at ? Date.parse(r.responded_at) : null,
  })

  return {
    getUser: async (id) => {
      const rows = await pg(`users?id=eq.${enc(id)}&select=id,username,mc_uuid&limit=1`)
      const u = rows?.[0]
      return u ? { id: u.id, username: u.username, mcUuid: u.mc_uuid || '' } : null
    },
    areFriends: async (a, b) => {
      if (!a || !b || a === b) return false
      const [low, high] = pairLowHigh(String(a), String(b))
      const rows = await pg(`friendships?user_low=eq.${enc(low)}&user_high=eq.${enc(high)}&select=user_low&limit=1`)
      return Array.isArray(rows) && rows.length > 0
    },
    isBlocked: async (a, b) => {
      if (!a || !b) return false
      const rows = await pg(
        `user_blocks?or=(and(blocker_id.eq.${enc(a)},blocked_id.eq.${enc(b)}),and(blocker_id.eq.${enc(b)},blocked_id.eq.${enc(a)}))&select=blocker_id&limit=1`,
      )
      return Array.isArray(rows) && rows.length > 0
    },

    // World sessions
    getActiveSessionByHost: async (hostUid, nowMs = Date.now()) => {
      const iso = new Date(nowMs).toISOString()
      const rows = await pg(
        `world_sessions?host_uid=eq.${enc(hostUid)}&status=in.(starting,active,paused)&expires_at=gt.${enc(iso)}&order=created_at.desc&limit=1`,
      )
      return mapSession(rows?.[0] || null)
    },
    getSessionById: async (sid) => {
      const rows = await pg(`world_sessions?id=eq.${enc(sid)}&limit=1`)
      return mapSession(rows?.[0] || null)
    },
    listJoinableFriendSessions: async (viewerUid, nowMs = Date.now()) => {
      const iso = new Date(nowMs).toISOString()
      const hbIso = new Date(nowMs - 3 * 60_000).toISOString()
      const frRows = await pg(
        `friendships?or=(user_low.eq.${enc(viewerUid)},user_high.eq.${enc(viewerUid)})&select=user_low,user_high`,
      )
      const friendIds = (frRows || []).map((r) => (r.user_low === viewerUid ? r.user_high : r.user_low)).filter(Boolean)
      if (friendIds.length === 0) return []
      const blkRows = await pg(
        `user_blocks?or=(blocker_id.eq.${enc(viewerUid)},blocked_id.eq.${enc(viewerUid)})&select=blocker_id,blocked_id`,
      )
      const blocked = new Set((blkRows || []).map((b) => (b.blocker_id === viewerUid ? b.blocked_id : b.blocker_id)))
      const allowed = friendIds.filter((id) => !blocked.has(id))
      if (allowed.length === 0) return []
      const inList = allowed.map((id) => enc(id)).join(',')
      const rows = await pg(
        `world_sessions?host_uid=in.(${inList})&privacy=in.(friends-only,public-friends)&status=in.(active,paused)&expires_at=gt.${enc(iso)}&last_heartbeat_at=gt.${enc(hbIso)}&select=id,host_uid,world_name,mc_version,privacy,max_players,joins_paused,host:users!world_sessions_host_uid_fkey(username,mc_uuid)`,
      )
      return (rows || []).map((r) => ({
        id: r.id,
        sessionId: r.id,
        hostUid: r.host_uid,
        hostUsername: r.host?.username || 'Friend',
        mcUuid: r.host?.mc_uuid || '',
        worldName: r.world_name,
        mcVersion: r.mc_version,
        privacy: r.privacy,
        maxPlayers: r.max_players,
        joinsPaused: Boolean(r.joins_paused),
      }))
    },
    createSession: async (data) => {
      const now = Date.now()
      const rows = await pg('world_sessions', {
        method: 'POST',
        body: {
          host_uid: data.hostUid,
          world_name: sanitizeWorldName(data.worldName),
          mc_version: String(data.mcVersion || '1.21.4').slice(0, 32),
          game_mode: ['survival', 'creative', 'adventure', 'spectator'].includes(String(data.gameMode || '').toLowerCase())
            ? String(data.gameMode).toLowerCase() : 'survival',
          allow_cheats: Boolean(data.allowCheats),
          privacy: normalizePrivacy(data.privacy),
          connection_mode: 'relay',
          max_players: clampPlayers(data.maxPlayers),
          joins_paused: false,
          status: 'active',
          last_heartbeat_at: new Date(now).toISOString(),
          expires_at: new Date(now + SESSION_TTL_MS).toISOString(),
        },
      })
      return mapSession(rows[0])
    },
    updateSession: async (sid, patch) => {
      const dbPatch = {}
      if ('joinsPaused' in patch) dbPatch.joins_paused = Boolean(patch.joinsPaused)
      if ('status' in patch) dbPatch.status = patch.status
      if ('lastHeartbeatAtMs' in patch) dbPatch.last_heartbeat_at = new Date(patch.lastHeartbeatAtMs).toISOString()
      if ('stoppedAtMs' in patch) dbPatch.stopped_at = patch.stoppedAtMs ? new Date(patch.stoppedAtMs).toISOString() : null
      const rows = await pg(`world_sessions?id=eq.${enc(sid)}`, { method: 'PATCH', body: dbPatch })
      return mapSession(rows?.[0] || null)
    },
    stopHostSessions: async (hostUid) => {
      const nowIso = new Date().toISOString()
      const rows = await pg(
        `world_sessions?host_uid=eq.${enc(hostUid)}&status=in.(starting,active,paused)`,
        { method: 'PATCH', body: { status: 'stopped', stopped_at: nowIso } },
      )
      const ids = (rows || []).map((r) => r.id)
      for (const sid of ids) {
        await pg(
          `world_invitations?session_id=eq.${enc(sid)}&status=eq.pending`,
          { method: 'PATCH', body: { status: 'revoked' }, prefer: 'return=minimal' },
        )
      }
      return ids
    },

    // Invitations
    getInvitationById: async (id) => {
      const rows = await pg(`world_invitations?id=eq.${enc(id)}&limit=1`)
      return mapInvite(rows?.[0] || null)
    },
    findPendingInvitation: async (sessionId, recipientUid, nowMs = Date.now()) => {
      const iso = new Date(nowMs).toISOString()
      const rows = await pg(
        `world_invitations?session_id=eq.${enc(sessionId)}&recipient_uid=eq.${enc(recipientUid)}&status=eq.pending&expires_at=gt.${enc(iso)}&limit=1`,
      )
      return mapInvite(rows?.[0] || null)
    },
    createInvitation: async ({ sessionId, hostUid, recipientUid, ttlMs = INVITE_TTL_MS }) => {
      const rows = await pg('world_invitations', {
        method: 'POST',
        body: {
          session_id: sessionId,
          host_uid: hostUid,
          recipient_uid: recipientUid,
          status: 'pending',
          token_jti: crypto.randomUUID(),
          expires_at: new Date(Date.now() + ttlMs).toISOString(),
        },
      })
      return mapInvite(rows[0])
    },
    updateInvitation: async (id, patch) => {
      const dbPatch = {}
      if ('status' in patch) dbPatch.status = patch.status
      if ('respondedAtMs' in patch) dbPatch.responded_at = patch.respondedAtMs ? new Date(patch.respondedAtMs).toISOString() : null
      const rows = await pg(`world_invitations?id=eq.${enc(id)}`, { method: 'PATCH', body: dbPatch })
      return mapInvite(rows?.[0] || null)
    },
    revokeSessionInvitations: async (sessionId) => {
      await pg(
        `world_invitations?session_id=eq.${enc(sessionId)}&status=eq.pending`,
        { method: 'PATCH', body: { status: 'revoked' }, prefer: 'return=minimal' },
      )
    },
    listPendingInvitesForRecipient: async (recipientUid, nowMs = Date.now()) => {
      const iso = new Date(nowMs).toISOString()
      const rows = await pg(
        `world_invitations?recipient_uid=eq.${enc(recipientUid)}&status=eq.pending&expires_at=gt.${enc(iso)}&select=id,session_id,host_uid,expires_at,session:world_sessions(world_name,max_players,privacy,status,expires_at),host:users!world_invitations_host_uid_fkey(username,mc_uuid)`,
      )
      return (rows || [])
        .filter((r) => r.session && (r.session.status === 'active' || r.session.status === 'paused') && Date.parse(r.session.expires_at) > nowMs)
        .map((r) => ({
          id: r.id,
          inviteId: r.id,
          sessionId: r.session_id,
          fromUid: r.host_uid,
          fromUsername: r.host?.username || 'Friend',
          mcUuid: r.host?.mc_uuid || '',
          worldName: r.session.world_name,
          maxPlayers: r.session.max_players,
          privacy: r.session.privacy,
          expiresAt: r.expires_at,
        }))
    },

    // Guests
    listActiveGuests: async (sessionId) => {
      const rows = await pg(
        `world_session_guests?session_id=eq.${enc(sessionId)}&state=in.(joining,connected)&select=guest_uid,mc_username,state,guest:users!world_session_guests_guest_uid_fkey(username,mc_uuid)`,
      )
      return (rows || []).map((g) => ({
        uid: g.guest_uid,
        id: g.guest_uid,
        username: g.mc_username || g.guest?.username || 'Guest',
        mcUuid: g.guest?.mc_uuid || '',
        state: g.state,
      }))
    },
    upsertGuest: async ({ sessionId, guestUid, mcUsername, state }) => {
      const rows = await pg('world_session_guests?on_conflict=session_id,guest_uid', {
        method: 'POST',
        prefer: 'resolution=merge-duplicates,return=representation',
        body: {
          session_id: sessionId,
          guest_uid: guestUid,
          mc_username: String(mcUsername || 'Guest').slice(0, 32),
          state,
          joined_at: new Date().toISOString(),
          left_at: null,
        },
      })
      return rows?.[0] || null
    },
    markGuestState: async (sessionId, guestUid, state) => {
      const body = { state }
      if (state === 'left' || state === 'kicked') body.left_at = new Date().toISOString()
      const rows = await pg(
        `world_session_guests?session_id=eq.${enc(sessionId)}&guest_uid=eq.${enc(guestUid)}`,
        { method: 'PATCH', body },
      )
      return rows?.[0] || null
    },

    // Parties
    getPartyByMember: async (uid) => {
      const mRows = await pg(`party_members?user_id=eq.${enc(uid)}&select=party_id&limit=1`)
      const pid = mRows?.[0]?.party_id
      if (!pid) return null
      const pRows = await pg(`parties?id=eq.${enc(pid)}&limit=1`)
      const p = pRows?.[0]
      if (!p) return null
      const members = await pg(`party_members?party_id=eq.${enc(pid)}&select=user_id`)
      return {
        id: p.id,
        leaderUid: p.leader_uid,
        members: (members || []).map((m) => m.user_id),
        createdAtMs: Date.parse(p.created_at),
        expiresAtMs: Date.parse(p.expires_at),
      }
    },
    getPartyById: async (id) => {
      const pRows = await pg(`parties?id=eq.${enc(id)}&limit=1`)
      const p = pRows?.[0]
      if (!p) return null
      const members = await pg(`party_members?party_id=eq.${enc(id)}&select=user_id`)
      return {
        id: p.id,
        leaderUid: p.leader_uid,
        members: (members || []).map((m) => m.user_id),
        createdAtMs: Date.parse(p.created_at),
        expiresAtMs: Date.parse(p.expires_at),
      }
    },
    createParty: async (leaderUid) => {
      const pRows = await pg('parties', {
        method: 'POST',
        body: { leader_uid: leaderUid, expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString() },
      })
      const p = pRows[0]
      await pg('party_members', { method: 'POST', body: { party_id: p.id, user_id: leaderUid }, prefer: 'return=minimal' })
      return { id: p.id, leaderUid, members: [leaderUid], createdAtMs: Date.parse(p.created_at), expiresAtMs: Date.parse(p.expires_at) }
    },
    updateParty: async (id, fn) => {
      const current = await pg(`parties?id=eq.${enc(id)}&limit=1`).then((r) => r?.[0])
      if (!current) return null
      const mRows = await pg(`party_members?party_id=eq.${enc(id)}&select=user_id`)
      const pt = { id, leaderUid: current.leader_uid, members: (mRows || []).map((m) => m.user_id) }
      const beforeMembers = new Set(pt.members)
      fn(pt)
      if (pt.leaderUid !== current.leader_uid) {
        await pg(`parties?id=eq.${enc(id)}`, { method: 'PATCH', body: { leader_uid: pt.leaderUid }, prefer: 'return=minimal' })
      }
      const afterMembers = new Set(pt.members)
      for (const added of afterMembers) {
        if (!beforeMembers.has(added)) {
          await pg('party_members', { method: 'POST', body: { party_id: id, user_id: added }, prefer: 'resolution=ignore-duplicates,return=minimal' })
        }
      }
      for (const removed of beforeMembers) {
        if (!afterMembers.has(removed)) {
          await pg(`party_members?party_id=eq.${enc(id)}&user_id=eq.${enc(removed)}`, { method: 'DELETE', prefer: 'return=minimal' })
        }
      }
      return pt
    },
    deleteParty: async (id) => {
      await pg(`parties?id=eq.${enc(id)}`, { method: 'DELETE', prefer: 'return=minimal' })
    },
    createPartyInvite: async ({ partyId, fromUid, toUid }) => {
      const rows = await pg('party_invites', {
        method: 'POST',
        body: {
          party_id: partyId,
          from_uid: fromUid,
          to_uid: toUid,
          status: 'pending',
          expires_at: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
        },
      })
      const r = rows[0]
      return { id: r.id, partyId: r.party_id, fromUid: r.from_uid, toUid: r.to_uid, status: r.status, expiresAtMs: Date.parse(r.expires_at) }
    },
    getPartyInviteById: async (id) => {
      const rows = await pg(`party_invites?id=eq.${enc(id)}&limit=1`)
      const r = rows?.[0]
      return r ? { id: r.id, partyId: r.party_id, fromUid: r.from_uid, toUid: r.to_uid, status: r.status, expiresAtMs: Date.parse(r.expires_at) } : null
    },
    listPendingPartyInvites: async (uid, nowMs = Date.now()) => {
      const iso = new Date(nowMs).toISOString()
      const rows = await pg(
        `party_invites?to_uid=eq.${enc(uid)}&status=eq.pending&expires_at=gt.${enc(iso)}&select=id,party_id,from_uid,expires_at,sender:users!party_invites_from_uid_fkey(username,mc_uuid)`,
      )
      return (rows || []).map((r) => ({
        id: r.id,
        inviteId: r.id,
        partyId: r.party_id,
        fromUid: r.from_uid,
        fromUsername: r.sender?.username || 'Friend',
        mcUuid: r.sender?.mc_uuid || '',
        expiresAt: r.expires_at,
      }))
    },
    updatePartyInvite: async (id, patch) => {
      const dbPatch = {}
      if ('status' in patch) dbPatch.status = patch.status
      const rows = await pg(`party_invites?id=eq.${enc(id)}`, { method: 'PATCH', body: dbPatch })
      return rows?.[0] || null
    },
  }
}
