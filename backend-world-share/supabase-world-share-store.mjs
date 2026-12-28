import { createSupabaseHttpClient } from './supabase-social-store.mjs'
import { clampPlayers, normalizePrivacy, sanitizeWorldName } from './stores.mjs'

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const INVITE_TTL_MS = 30 * 60 * 1000

function safeUuid(v) {
  const s = String(v ?? '').trim()
  return UUID_RE.test(s) ? s : ''
}

function enc(v) {
  return encodeURIComponent(String(v ?? ''))
}

function pairLeastGreatest(a, b) {
  return a < b ? [a, b] : [b, a]
}

function mapSessionRow(row) {
  if (!row) return null
  return {
    id: row.id,
    hostUid: row.host_uid,
    worldName: row.world_name,
    mcVersion: row.mc_version,
    gameMode: row.game_mode,
    allowCheats: Boolean(row.allow_cheats),
    privacy: row.privacy,
    maxPlayers: row.max_players,
    protocolVersion: row.protocol_version || 1,
    relayAllocationId: row.relay_allocation_id || null,
    relayHost: row.relay_host || null,
    relayGuestPort: row.relay_guest_port || null,
    relayRegion: row.relay_region || 'bom',
    joinsPaused: Boolean(row.joins_paused),
    status: row.status,
    lastHeartbeatAtMs: row.last_heartbeat_at ? Date.parse(row.last_heartbeat_at) : 0,
    expiresAtMs: row.expires_at ? Date.parse(row.expires_at) : 0,
    createdAtMs: row.created_at ? Date.parse(row.created_at) : Date.now(),
    updatedAtMs: row.updated_at ? Date.parse(row.updated_at) : Date.now(),
    stoppedAtMs: row.stopped_at ? Date.parse(row.stopped_at) : null,
  }
}

function mapAllocationRow(row) {
  if (!row) return null
  return {
    id: row.id,
    sessionId: row.session_id,
    hostUid: row.host_uid,
    relayHost: row.relay_host,
    hostPort: row.host_port,
    guestPort: row.guest_port,
    region: row.region,
    useTls: Boolean(row.use_tls),
    protocolVersion: row.protocol_version || 1,
    status: row.status,
    maxConnections: row.max_connections,
    allocatedAtMs: row.allocated_at ? Date.parse(row.allocated_at) : Date.now(),
    expiresAtMs: row.expires_at ? Date.parse(row.expires_at) : 0,
    closedAtMs: row.closed_at ? Date.parse(row.closed_at) : null,
    updatedAtMs: row.updated_at ? Date.parse(row.updated_at) : Date.now(),
  }
}

function mapInvitationRow(row) {
  if (!row) return null
  return {
    id: row.id,
    sessionId: row.session_id,
    hostUid: row.host_uid,
    recipientUid: row.recipient_uid,
    partyId: row.party_id || null,
    inviteSecretHash: row.invite_secret_hash || null,
    status: row.status,
    tokenJti: row.token_jti,
    createdAtMs: row.created_at ? Date.parse(row.created_at) : Date.now(),
    expiresAtMs: row.expires_at ? Date.parse(row.expires_at) : 0,
    respondedAtMs: row.responded_at ? Date.parse(row.responded_at) : null,
    consumedAtMs: row.consumed_at ? Date.parse(row.consumed_at) : null,
  }
}

/**
 * Persistent Supabase/PostgreSQL World Share Store (Phase 9.1).
 * Reuses createSupabaseHttpClient from Phase 8.5 (zero duplicate DB client code).
 * Uses atomic SECURITY DEFINER RPCs for session lifecycle, relay allocations,
 * invitations, single-use join-ticket consumption, guest state, kick, and termination.
 * NEVER silently falls back to memory storage.
 */
export function createSupabaseWorldShareStore({
  url,
  serviceRoleKey,
  restPathPrefix = '/rest/v1',
  timeoutMs = 8000,
  fetchImpl = fetch,
  nowFn = () => Date.now(),
} = {}) {
  const db = createSupabaseHttpClient({ url, serviceRoleKey, restPathPrefix, timeoutMs, fetchImpl })
  const rpc = (fn, args = {}) => db(`rpc/${fn}`, { method: 'POST', body: args })

  async function fetchProfilesMap(uids) {
    const unique = [...new Set(uids.map(safeUuid).filter(Boolean))]
    const map = new Map()
    if (unique.length === 0) return map
    const rows = await db(`profiles?id=in.(${unique.map(enc).join(',')})&select=id,username,mc_uuid,deleted_at`)
    for (const r of rows || []) {
      map.set(r.id, { id: r.id, username: r.deleted_at ? 'Deleted User' : r.username, mcUuid: r.mc_uuid || '' })
    }
    return map
  }

  return {
    // Shared identity/social helpers
    getUser: async (id) => {
      const uid = safeUuid(id)
      if (!uid) return null
      const rows = await db(`profiles?id=eq.${enc(uid)}&select=id,username,mc_uuid,deleted_at&limit=1`)
      const r = Array.isArray(rows) ? rows[0] : null
      if (!r) return null
      return { id: r.id, username: r.deleted_at ? 'Deleted User' : r.username, mcUuid: r.mc_uuid || '', deletedAtMs: r.deleted_at ? Date.parse(r.deleted_at) : null }
    },
    areFriends: async (a, b) => {
      const idA = safeUuid(a)
      const idB = safeUuid(b)
      if (!idA || !idB || idA === idB) return false
      const [lo, hi] = pairLeastGreatest(idA, idB)
      const rows = await db(`friendships?user_a=eq.${enc(lo)}&user_b=eq.${enc(hi)}&select=user_a&limit=1`)
      return Array.isArray(rows) && rows.length > 0
    },
    isBlocked: async (a, b) => {
      const idA = safeUuid(a)
      const idB = safeUuid(b)
      if (!idA || !idB || idA === idB) return false
      const rows = await db(
        `user_blocks?or=(and(blocker_id.eq.${enc(idA)},blocked_id.eq.${enc(idB)}),and(blocker_id.eq.${enc(idB)},blocked_id.eq.${enc(idA)}))&select=blocker_id&limit=1`
      )
      return Array.isArray(rows) && rows.length > 0
    },

    // World sessions
    getActiveSessionByHost: async (hostUid, nowMs = nowFn()) => {
      const uid = safeUuid(hostUid)
      if (!uid) return null
      const iso = new Date(nowMs).toISOString()
      const rows = await db(
        `world_sessions?host_uid=eq.${enc(uid)}&status=in.(starting,active,paused)&expires_at=gt.${enc(iso)}&order=created_at.desc&limit=1`
      )
      return Array.isArray(rows) && rows[0] ? mapSessionRow(rows[0]) : null
    },
    getSessionById: async (sid) => {
      const id = safeUuid(sid)
      if (!id) return null
      const rows = await db(`world_sessions?id=eq.${enc(id)}&limit=1`)
      return Array.isArray(rows) && rows[0] ? mapSessionRow(rows[0]) : null
    },
    createSession: async (data) => {
      const res = await rpc('create_world_session_atomic', {
        p_host_uid: data.hostUid,
        p_world_name: sanitizeWorldName(data.worldName),
        p_mc_version: String(data.mcVersion || '1.21.4').slice(0, 32),
        p_game_mode: String(data.gameMode || 'survival').toLowerCase(),
        p_allow_cheats: Boolean(data.allowCheats),
        p_privacy: normalizePrivacy(data.privacy),
        p_max_players: clampPlayers(data.maxPlayers),
        p_protocol_version: Number(data.protocolVersion || 1),
        p_relay_host: data.relayHost || null,
        p_host_port: Number(data.hostPort || 25569),
        p_guest_port: Number(data.guestPort || 25570),
        p_region: String(data.region || 'bom').slice(0, 32),
        p_use_tls: data.useTls !== false,
      })
      const rows = await db(`world_sessions?id=eq.${enc(res.sessionId)}&limit=1`)
      return Array.isArray(rows) && rows[0] ? mapSessionRow(rows[0]) : null
    },
    updateSession: async (sid, patch) => {
      const id = safeUuid(sid)
      if (!id) return null
      const body = { updated_at: new Date(nowFn()).toISOString() }
      if (patch.worldName !== undefined) body.world_name = sanitizeWorldName(patch.worldName)
      if (patch.privacy !== undefined) body.privacy = normalizePrivacy(patch.privacy)
      if (patch.maxPlayers !== undefined) body.max_players = clampPlayers(patch.maxPlayers)
      if (patch.joinsPaused !== undefined) body.joins_paused = Boolean(patch.joinsPaused)
      if (patch.status !== undefined) body.status = patch.status
      if (patch.lastHeartbeatAtMs !== undefined) body.last_heartbeat_at = new Date(patch.lastHeartbeatAtMs).toISOString()
      if (patch.stoppedAtMs !== undefined && patch.stoppedAtMs !== null) body.stopped_at = new Date(patch.stoppedAtMs).toISOString()
      const rows = await db(`world_sessions?id=eq.${enc(id)}`, {
        method: 'PATCH',
        prefer: 'return=representation',
        body,
      })
      return Array.isArray(rows) && rows[0] ? mapSessionRow(rows[0]) : null
    },
    updateSettingsAtomic: async (sessionId, hostUid, { worldName = null, privacy = null, maxPlayers = null, joinsPaused = null } = {}) => {
      return rpc('update_world_session_settings_atomic', {
        p_session_id: sessionId,
        p_host_uid: hostUid,
        p_world_name: worldName ?? null,
        p_privacy: privacy ?? null,
        p_max_players: maxPlayers ?? null,
        p_joins_paused: joinsPaused ?? null,
      })
    },
    registerHostAtomic: async (sessionId, hostUid) => rpc('register_world_host_atomic', {
      p_session_id: sessionId,
      p_host_uid: hostUid,
    }),
    registerGuestAtomic: async (sessionId, guestUid, state = 'connected') => rpc('register_world_guest_atomic', {
      p_session_id: sessionId,
      p_guest_uid: guestUid,
      p_state: state === 'left' ? 'left' : 'connected',
    }),
    kickGuestAtomic: async (sessionId, hostUid, guestUid) => rpc('kick_world_guest_atomic', {
      p_session_id: sessionId,
      p_host_uid: hostUid,
      p_guest_uid: guestUid,
    }),
    terminateSessionAtomic: async (sessionId, hostUid) => rpc('terminate_world_session_atomic', {
      p_session_id: sessionId,
      p_host_uid: hostUid,
    }),
    stopHostSessions: async (hostUid) => {
      const uid = safeUuid(hostUid)
      if (!uid) return []
      const rows = await db(
        `world_sessions?host_uid=eq.${enc(uid)}&status=in.(starting,active,paused)&select=id`
      )
      const stopped = []
      for (const r of rows || []) {
        await rpc('terminate_world_session_atomic', { p_session_id: r.id, p_host_uid: uid })
        stopped.push(r.id)
      }
      return stopped
    },

    // Relay allocations
    createRelayAllocation: async (data) => {
      const res = await rpc('allocate_world_relay_atomic', {
        p_session_id: data.sessionId,
        p_host_uid: data.hostUid,
        p_relay_host: data.relayHost,
        p_host_port: Number(data.hostPort || 25569),
        p_guest_port: Number(data.guestPort || 25570),
        p_region: String(data.region || 'bom').slice(0, 32),
        p_use_tls: data.useTls !== false,
        p_protocol_version: Number(data.protocolVersion || 1),
      })
      return {
        id: res.id,
        sessionId: res.sessionId,
        region: res.region,
        status: res.status,
        protocolVersion: res.protocolVersion,
        expiresAtMs: Date.parse(res.expiresAt),
      }
    },
    getRelayAllocationBySession: async (sessionId) => {
      const sid = safeUuid(sessionId)
      if (!sid) return null
      const rows = await db(`relay_allocations?session_id=eq.${enc(sid)}&limit=1`)
      return Array.isArray(rows) && rows[0] ? mapAllocationRow(rows[0]) : null
    },
    updateRelayAllocation: async (sessionId, patch) => {
      const sid = safeUuid(sessionId)
      if (!sid) return null
      const body = { updated_at: new Date(nowFn()).toISOString() }
      if (patch.status !== undefined) body.status = patch.status
      if (patch.closedAtMs !== undefined && patch.closedAtMs !== null) body.closed_at = new Date(patch.closedAtMs).toISOString()
      const rows = await db(`relay_allocations?session_id=eq.${enc(sid)}`, {
        method: 'PATCH',
        prefer: 'return=representation',
        body,
      })
      return Array.isArray(rows) && rows[0] ? mapAllocationRow(rows[0]) : null
    },

    // One-time join authorizations (hashed ticket only; atomic consume RPC)
    createJoinAuthorization: async ({ sessionId, invitationId, hostUid, guestUid, ticketHash, protocolVersion = 1, ttlMs = 2 * 60 * 1000 }) => {
      const expiresAt = new Date(nowFn() + ttlMs).toISOString()
      const rows = await db('join_authorizations', {
        method: 'POST',
        prefer: 'return=representation',
        body: {
          session_id: sessionId,
          invitation_id: invitationId,
          host_uid: hostUid,
          guest_uid: guestUid,
          ticket_hash: ticketHash,
          protocol_version: protocolVersion,
          status: 'issued',
          expires_at: expiresAt,
        },
      })
      const r = Array.isArray(rows) ? rows[0] : rows
      return {
        id: r.id,
        sessionId: r.session_id,
        invitationId: r.invitation_id,
        hostUid: r.host_uid,
        guestUid: r.guest_uid,
        ticketHash: r.ticket_hash,
        protocolVersion: r.protocol_version,
        status: r.status,
        expiresAtMs: Date.parse(r.expires_at),
      }
    },
    consumeJoinAuthorization: async (ticketHash, guestUid, expectedProtocol = 1) => {
      try {
        const rows = await rpc('consume_join_authorization_atomic', {
          p_ticket_hash: ticketHash,
          p_guest_uid: guestUid,
          p_expected_protocol: expectedProtocol,
        })
        const r = Array.isArray(rows) ? rows[0] : rows
        if (!r) return { ok: false, code: 'JOIN_TICKET_NOT_FOUND', error: 'Join authorization not found.' }
        return {
          ok: true,
          auth: {
            id: r.authorization_id,
            sessionId: r.session_id,
            invitationId: r.invitation_id,
            hostUid: r.host_uid,
          },
        }
      } catch (err) {
        const raw = String(err?.message || '')
        const code = ['JOIN_TICKET_NOT_FOUND', 'JOIN_TICKET_FORBIDDEN', 'JOIN_TICKET_REPLAYED', 'JOIN_TICKET_REVOKED', 'JOIN_TICKET_EXPIRED', 'PROTOCOL_VERSION_MISMATCH', 'SESSION_UNAVAILABLE', 'SESSION_PAUSED', 'USER_BLOCKED', 'NOT_AUTHORIZED_FOR_WORLD', 'SESSION_FULL']
          .find((c) => raw.includes(c)) || err?.code || 'JOIN_TICKET_INVALID'
        return { ok: false, code, error: err?.message || 'Join authorization rejected.' }
      }
    },
    revokeSessionJoinAuthorizations: async (sessionId) => {
      const sid = safeUuid(sessionId)
      if (!sid) return 0
      const rows = await db(`join_authorizations?session_id=eq.${enc(sid)}&status=eq.issued`, {
        method: 'PATCH',
        prefer: 'return=representation',
        body: { status: 'revoked' },
      })
      return Array.isArray(rows) ? rows.length : 0
    },

    // Audit events
    recordEvent: async (sessionId, actorUid, eventType, detail = {}) => {
      await db('world_session_events', {
        method: 'POST',
        prefer: 'return=minimal',
        body: { session_id: sessionId, actor_uid: actorUid, event_type: eventType, detail },
      })
    },

    // Invitations
    getInvitationById: async (id) => {
      const iid = safeUuid(id)
      if (!iid) return null
      const rows = await db(`world_invitations?id=eq.${enc(iid)}&limit=1`)
      return Array.isArray(rows) && rows[0] ? mapInvitationRow(rows[0]) : null
    },
    findPendingInvitation: async (sessionId, recipientUid, nowMs = nowFn()) => {
      const sid = safeUuid(sessionId)
      const rid = safeUuid(recipientUid)
      if (!sid || !rid) return null
      const iso = new Date(nowMs).toISOString()
      const rows = await db(
        `world_invitations?session_id=eq.${enc(sid)}&recipient_uid=eq.${enc(rid)}&status=eq.pending&expires_at=gt.${enc(iso)}&limit=1`
      )
      return Array.isArray(rows) && rows[0] ? mapInvitationRow(rows[0]) : null
    },
    createInvitation: async ({ sessionId, hostUid, recipientUid, partyId = null, inviteSecretHash = null, ttlMs = INVITE_TTL_MS }) => {
      const res = await rpc('create_world_invitation_atomic', {
        p_session_id: sessionId,
        p_host_uid: hostUid,
        p_recipient_uid: recipientUid,
        p_invite_secret_hash: inviteSecretHash,
        p_party_id: partyId || null,
        p_ttl_seconds: Math.floor(ttlMs / 1000),
      })
      return {
        id: res.id,
        sessionId: res.sessionId,
        hostUid,
        recipientUid: res.recipientUid,
        partyId: res.partyId || null,
        inviteSecretHash,
        status: res.status,
        expiresAtMs: Date.parse(res.expiresAt),
      }
    },
    updateInvitation: async (id, patch) => {
      const iid = safeUuid(id)
      if (!iid) return null
      const body = {}
      if (patch.status !== undefined) body.status = patch.status
      if (patch.respondedAtMs !== undefined && patch.respondedAtMs !== null) body.responded_at = new Date(patch.respondedAtMs).toISOString()
      if (patch.consumedAtMs !== undefined && patch.consumedAtMs !== null) body.consumed_at = new Date(patch.consumedAtMs).toISOString()
      const rows = await db(`world_invitations?id=eq.${enc(iid)}`, {
        method: 'PATCH',
        prefer: 'return=representation',
        body,
      })
      return Array.isArray(rows) && rows[0] ? mapInvitationRow(rows[0]) : null
    },
    revokeInvitationAtomic: async (sessionId, hostUid, inviteId) => rpc('revoke_world_invitation_atomic', {
      p_session_id: sessionId,
      p_host_uid: hostUid,
      p_invite_id: inviteId,
    }),
    revokeSessionInvitations: async (sessionId, hostUid = null) => {
      if (hostUid) {
        return rpc('revoke_all_world_invitations', { p_session_id: sessionId, p_host_uid: hostUid })
      }
      const sid = safeUuid(sessionId)
      if (!sid) return 0
      const rows = await db(`world_invitations?session_id=eq.${enc(sid)}&status=eq.pending`, {
        method: 'PATCH',
        prefer: 'return=representation',
        body: { status: 'revoked', responded_at: new Date(nowFn()).toISOString() },
      })
      await db(`join_authorizations?session_id=eq.${enc(sid)}&status=eq.issued`, {
        method: 'PATCH',
        prefer: 'return=minimal',
        body: { status: 'revoked' },
      })
      return Array.isArray(rows) ? rows.length : 0
    },
    listInvitationsBySession: async (sessionId, nowMs = nowFn()) => {
      const sid = safeUuid(sessionId)
      if (!sid) return []
      const rows = await db(`world_invitations?session_id=eq.${enc(sid)}&order=created_at.desc`)
      const profilesMap = await fetchProfilesMap((rows || []).map((r) => r.recipient_uid))
      return (rows || []).map((r) => {
        const expMs = Date.parse(r.expires_at)
        const status = r.status === 'pending' && expMs <= nowMs ? 'expired' : r.status
        const u = profilesMap.get(r.recipient_uid)
        return {
          id: r.id,
          inviteId: r.id,
          sessionId: r.session_id,
          recipientUid: r.recipient_uid,
          recipientUsername: u?.username || 'Player',
          partyId: r.party_id || null,
          status,
          expiresAt: r.expires_at,
        }
      })
    },
    listPendingInvitesForRecipient: async (recipientUid, nowMs = nowFn()) => {
      const uid = safeUuid(recipientUid)
      if (!uid) return []
      const iso = new Date(nowMs).toISOString()
      const rows = await db(
        `world_invitations?recipient_uid=eq.${enc(uid)}&status=eq.pending&expires_at=gt.${enc(iso)}&order=created_at.desc`
      )
      if (!Array.isArray(rows) || rows.length === 0) return []
      const sIds = [...new Set(rows.map((r) => r.session_id))]
      const [sessRows, profilesMap] = await Promise.all([
        db(`world_sessions?id=in.(${sIds.map(enc).join(',')})&status=in.(active,paused)&expires_at=gt.${enc(iso)}`),
        fetchProfilesMap(rows.map((r) => r.host_uid)),
      ])
      const sessMap = new Map((sessRows || []).map((s) => [s.id, mapSessionRow(s)]))
      const out = []
      for (const r of rows) {
        const s = sessMap.get(r.session_id)
        if (!s) continue
        const host = profilesMap.get(r.host_uid)
        out.push({
          id: r.id,
          inviteId: r.id,
          sessionId: r.session_id,
          fromUid: r.host_uid,
          fromUsername: host?.username || 'Friend',
          mcUuid: host?.mcUuid || '',
          worldName: s.worldName,
          maxPlayers: s.maxPlayers,
          privacy: s.privacy,
          partyId: r.party_id || null,
          expiresAt: r.expires_at,
        })
      }
      return out
    },

    // Guests
    listActiveGuests: async (sessionId) => {
      const sid = safeUuid(sessionId)
      if (!sid) return []
      const rows = await db(`world_session_guests?session_id=eq.${enc(sid)}&state=in.(joining,connected)&order=joined_at.asc`)
      const profilesMap = await fetchProfilesMap((rows || []).map((r) => r.guest_uid))
      return (rows || []).map((g) => {
        const u = profilesMap.get(g.guest_uid)
        return {
          uid: g.guest_uid,
          id: g.guest_uid,
          username: g.mc_username || u?.username || 'Guest',
          mcUuid: u?.mcUuid || '',
          state: g.state,
        }
      })
    },
    upsertGuest: async ({ sessionId, guestUid, mcUsername, state }) => {
      const safeName = String(mcUsername || 'Guest').slice(0, 32)
      const existing = await db(
        `world_session_guests?session_id=eq.${enc(sessionId)}&guest_uid=eq.${enc(guestUid)}&state=in.(joining,connected)&limit=1`
      )
      if (Array.isArray(existing) && existing[0]) {
        const rows = await db(`world_session_guests?id=eq.${enc(existing[0].id)}`, {
          method: 'PATCH',
          prefer: 'return=representation',
          body: { state, mc_username: safeName },
        })
        return Array.isArray(rows) ? rows[0] : existing[0]
      }
      const rows = await db('world_session_guests', {
        method: 'POST',
        prefer: 'return=representation',
        body: { session_id: sessionId, guest_uid: guestUid, mc_username: safeName, state },
      })
      return Array.isArray(rows) ? rows[0] : rows
    },
    markGuestState: async (sessionId, guestUid, state) => {
      const sid = safeUuid(sessionId)
      const gid = safeUuid(guestUid)
      if (!sid || !gid) return null
      const body = { state }
      if (state === 'left' || state === 'kicked') body.left_at = new Date(nowFn()).toISOString()
      const rows = await db(
        `world_session_guests?session_id=eq.${enc(sid)}&guest_uid=eq.${enc(gid)}&state=in.(joining,connected)`,
        { method: 'PATCH', prefer: 'return=representation', body }
      )
      return Array.isArray(rows) && rows[0] ? rows[0] : null
    },

    // Cleanup
    expireStaleResources: async () => rpc('expire_stale_world_share_resources', {}),

    // Parties (shared Phase 8.5 PostgreSQL tables so /invite-party works persistently)
    getPartyByMember: async (uid) => {
      const id = safeUuid(uid)
      if (!id) return null
      const memRows = await db(`party_members?user_id=eq.${enc(id)}&select=party_id`)
      for (const m of memRows || []) {
        const pRows = await db(`parties?id=eq.${enc(m.party_id)}&status=in.(active,full,recovering)&limit=1`)
        const p = Array.isArray(pRows) ? pRows[0] : null
        if (!p || Date.parse(p.expires_at) <= nowFn()) continue
        const allMem = await db(`party_members?party_id=eq.${enc(p.id)}&select=user_id&order=joined_at.asc`)
        return {
          id: p.id,
          leaderUid: p.leader_uid,
          members: (allMem || []).map((r) => r.user_id),
          expiresAtMs: Date.parse(p.expires_at),
        }
      }
      return null
    },
    getPartyById: async (id) => {
      const pid = safeUuid(id)
      if (!pid) return null
      const pRows = await db(`parties?id=eq.${enc(pid)}&status=in.(active,full,recovering)&limit=1`)
      const p = Array.isArray(pRows) ? pRows[0] : null
      if (!p || Date.parse(p.expires_at) <= nowFn()) return null
      const allMem = await db(`party_members?party_id=eq.${enc(p.id)}&select=user_id&order=joined_at.asc`)
      return {
        id: p.id,
        leaderUid: p.leader_uid,
        members: (allMem || []).map((r) => r.user_id),
        expiresAtMs: Date.parse(p.expires_at),
      }
    },
    listPendingPartyInvites: async () => [],
  }
}
