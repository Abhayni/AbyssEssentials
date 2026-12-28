import {
  FRIEND_REQUEST_TTL_MS,
  MAX_BIO_LEN,
  MAX_DISPLAY_NAME_LEN,
  MAX_MESSAGE_LEN,
  MAX_STATUS_TEXT_LEN,
  PRESENCE_TTL_MS,
  SocialError,
  VALID_PRESENCE_STATUSES,
  normalizePrivacySettings,
  sanitizeAvatarUrl,
  sanitizePlainText,
} from './social-store.mjs'

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

const RPC_CODE_TO_STATUS = {
  INVALID_INPUT: 400,
  SELF_REQUEST: 400,
  EMPTY_MESSAGE: 400,
  INVALID_MEMBER: 400,
  INVALID_RECIPIENT: 400,
  INVALID_GUEST: 400,
  INVALID_JOIN_TICKET: 400,
  PROTOCOL_VERSION_MISMATCH: 400,
  USER_NOT_FOUND: 404,
  REQUEST_NOT_FOUND: 404,
  INVITE_NOT_FOUND: 404,
  CONVERSATION_NOT_FOUND: 404,
  MESSAGE_NOT_FOUND: 404,
  SESSION_NOT_FOUND: 404,
  JOIN_TICKET_NOT_FOUND: 404,
  SESSION_UNAVAILABLE: 410,
  FORBIDDEN: 403,
  FORBIDDEN_NOT_HOST: 403,
  FORBIDDEN_REVOKE: 403,
  GUEST_NOT_AUTHORIZED: 403,
  RECIPIENT_NOT_ALLOWED: 403,
  NOT_AUTHORIZED_FOR_WORLD: 403,
  JOIN_TICKET_FORBIDDEN: 403,
  JOIN_TICKET_REVOKED: 403,
  USER_BLOCKED: 403,
  PRIVACY_RESTRICTED: 403,
  NOT_FRIENDS: 403,
  ALREADY_FRIENDS: 409,
  DUPLICATE_REQUEST: 409,
  DUPLICATE_INVITE: 409,
  ALREADY_MEMBER: 409,
  PARTY_FULL: 409,
  SESSION_FULL: 409,
  SESSION_PAUSED: 409,
  JOIN_TICKET_REPLAYED: 409,
  INVALID_STATE: 409,
  REQUEST_EXPIRED: 410,
  FRIEND_REQUEST_EXPIRED: 410,
  INVITE_EXPIRED: 410,
  JOIN_TICKET_EXPIRED: 409,
  PARTY_GONE: 410,
}

function mapPgError(status, bodyText) {
  let parsed = null
  try {
    parsed = bodyText ? JSON.parse(bodyText) : null
  } catch {
    parsed = null
  }
  const msg = String(parsed?.message || '')
  const pgCode = String(parsed?.code || '')

  const m = /^([A-Z0-9_]+):(.*)$/.exec(msg)
  if (m && RPC_CODE_TO_STATUS[m[1]]) {
    return new SocialError(RPC_CODE_TO_STATUS[m[1]], m[1], m[2].trim() || 'Operation rejected.')
  }
  if (RPC_CODE_TO_STATUS[msg]) {
    return new SocialError(RPC_CODE_TO_STATUS[msg], msg, 'Operation rejected.')
  }
  if (pgCode === '23505') {
    return new SocialError(409, 'DUPLICATE_RECORD', 'Record already exists.')
  }
  if (pgCode === '22P02') {
    return new SocialError(400, 'INVALID_INPUT', 'Invalid identifier format.')
  }
  if (pgCode === '42501') {
    return new SocialError(403, 'FORBIDDEN', 'Permission denied.')
  }
  if (status >= 500) {
    return new SocialError(503, 'DB_UNAVAILABLE', 'Database is temporarily unavailable.')
  }
  return new SocialError(status || 500, 'DB_ERROR', 'Database request failed.')
}

function enc(val) {
  return encodeURIComponent(String(val ?? ''))
}

function safeUuid(val) {
  const s = String(val ?? '').trim()
  return UUID_RE.test(s) ? s : ''
}

function pairLeastGreatest(a, b) {
  return a < b ? [a, b] : [b, a]
}

/**
 * Full server-only Supabase/PostgREST client with timeout, error mapping, and zero secret logging.
 * Defaults to Supabase Cloud path prefix `/rest/v1`; pass `restPathPrefix: ''` for standalone PostgREST.
 */
export function createSupabaseHttpClient({
  url,
  serviceRoleKey,
  restPathPrefix = '/rest/v1',
  timeoutMs = 8000,
  fetchImpl = fetch,
} = {}) {
  if (!url || !serviceRoleKey) {
    throw new Error('Supabase server store requires SUPABASE_URL and server-only SUPABASE_SERVICE_ROLE_KEY.')
  }
  const base = url.replace(/\/+$/, '')
  const prefix = restPathPrefix ? `/${restPathPrefix.replace(/^\/+|\/+$/g, '')}` : ''

  return async function query(path, { method = 'GET', body = undefined, prefer = '', extraHeaders = {} } = {}) {
    const headers = {
      apikey: serviceRoleKey,
      Authorization: `Bearer ${serviceRoleKey}`,
      'Content-Type': 'application/json',
      ...extraHeaders,
    }
    if (prefer) headers.Prefer = prefer

    let res
    try {
      res = await fetchImpl(`${base}${prefix}/${path.replace(/^\/+/, '')}`, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        signal: AbortSignal.timeout(timeoutMs),
      })
    } catch (err) {
      if (err?.name === 'TimeoutError' || err?.name === 'AbortError') {
        throw new SocialError(504, 'DB_TIMEOUT', 'Database request timed out.')
      }
      throw new SocialError(503, 'DB_UNAVAILABLE', 'Database is unreachable.')
    }

    const text = await res.text()
    if (!res.ok) {
      throw mapPgError(res.status, text)
    }
    if (!text.trim()) return null
    try {
      return JSON.parse(text)
    } catch {
      throw new SocialError(502, 'DB_MALFORMED_RESPONSE', 'Database returned invalid JSON.')
    }
  }
}

/**
 * Complete Supabase/PostgreSQL-backed Social Store matching 100% of createSocialMemoryStore's contract.
 * Uses PostgreSQL atomic SECURITY DEFINER RPCs for multi-table invariants, blocks, DM sends, receipts,
 * and row-locked party operations. NEVER silently falls back to memory storage.
 */
export function createSupabaseSocialStore({
  url,
  serviceRoleKey,
  restPathPrefix = '/rest/v1',
  timeoutMs = 8000,
  fetchImpl = fetch,
  nowFn = () => Date.now(),
} = {}) {
  const db = createSupabaseHttpClient({ url, serviceRoleKey, restPathPrefix, timeoutMs, fetchImpl })

  const rpc = (fn, args = {}) => db(`rpc/${fn}`, { method: 'POST', body: args })

  function normalizeProfileRow(row) {
    if (!row) return null
    return {
      id: row.id,
      username: row.username,
      displayName: row.display_name || row.username,
      mcUuid: row.mc_uuid || '',
      avatarUrl: row.avatar_url || null,
      bio: row.bio || '',
      statusText: row.status_text || '',
      privacySettings: normalizePrivacySettings(row.privacy_settings || {}),
      createdAtMs: row.created_at ? Date.parse(row.created_at) : nowFn(),
      lastActiveAtMs: row.last_active_at ? Date.parse(row.last_active_at) : nowFn(),
      deletedAtMs: row.deleted_at ? Date.parse(row.deleted_at) : null,
    }
  }

  async function fetchProfileRow(uid) {
    const id = safeUuid(uid)
    if (!id) return null
    const rows = await db(
      `profiles?id=eq.${enc(id)}&select=id,username,display_name,mc_uuid,avatar_url,bio,status_text,privacy_settings,created_at,last_active_at,deleted_at&limit=1`
    )
    return Array.isArray(rows) && rows.length > 0 ? normalizeProfileRow(rows[0]) : null
  }

  async function fetchProfilesMap(uids) {
    const unique = [...new Set(uids.map(safeUuid).filter(Boolean))]
    const map = new Map()
    if (unique.length === 0) return map
    const rows = await db(
      `profiles?id=in.(${unique.map(enc).join(',')})&select=id,username,display_name,mc_uuid,avatar_url,bio,status_text,privacy_settings,created_at,last_active_at,deleted_at`
    )
    for (const r of rows || []) map.set(r.id, normalizeProfileRow(r))
    return map
  }

  async function areFriends(a, b) {
    const idA = safeUuid(a)
    const idB = safeUuid(b)
    if (!idA || !idB || idA === idB) return false
    const [lo, hi] = pairLeastGreatest(idA, idB)
    const rows = await db(`friendships?user_a=eq.${enc(lo)}&user_b=eq.${enc(hi)}&select=user_a&limit=1`)
    return Array.isArray(rows) && rows.length > 0
  }

  async function isBlockedEitherWay(a, b) {
    const idA = safeUuid(a)
    const idB = safeUuid(b)
    if (!idA || !idB || idA === idB) return false
    const rows = await db(
      `user_blocks?or=(and(blocker_id.eq.${enc(idA)},blocked_id.eq.${enc(idB)}),and(blocker_id.eq.${enc(idB)},blocked_id.eq.${enc(idA)}))&select=blocker_id&limit=1`
    )
    return Array.isArray(rows) && rows.length > 0
  }

  async function getBlockedSet(uid) {
    const id = safeUuid(uid)
    const set = new Set()
    if (!id) return set
    const rows = await db(
      `user_blocks?or=(blocker_id.eq.${enc(id)},blocked_id.eq.${enc(id)})&select=blocker_id,blocked_id`
    )
    for (const r of rows || []) {
      if (r.blocker_id === id) set.add(r.blocked_id)
      if (r.blocked_id === id) set.add(r.blocker_id)
    }
    return set
  }

  async function getFriendSet(uid) {
    const id = safeUuid(uid)
    const set = new Set()
    if (!id) return set
    const rows = await db(`friendships?or=(user_a.eq.${enc(id)},user_b.eq.${enc(id)})&select=user_a,user_b`)
    for (const r of rows || []) {
      set.add(r.user_a === id ? r.user_b : r.user_a)
    }
    return set
  }

  function rankPresence(status) {
    return { in_world: 5, in_party: 4, in_minecraft: 3, online: 2, away: 1, offline: 0 }[status] ?? 0
  }

  async function getPresenceMap(uids, nowMs = nowFn()) {
    const unique = [...new Set(uids.map(safeUuid).filter(Boolean))]
    const map = new Map()
    if (unique.length === 0) return map
    const rows = await db(
      `user_presence?user_id=in.(${unique.map(enc).join(',')})&select=user_id,device_id,status,mc_version,activity,expires_at`
    )
    for (const r of rows || []) {
      const exp = r.expires_at ? Date.parse(r.expires_at) : 0
      if (exp <= nowMs || r.status === 'offline') continue
      const cur = map.get(r.user_id)
      if (!cur || rankPresence(r.status) > rankPresence(cur.status)) {
        map.set(r.user_id, r)
      }
    }
    return map
  }

  function computeEffectivePresence(target, viewerUid, blockedSet, bestRow) {
    if (!target || target.deletedAtMs) {
      return { status: 'offline', online: false, inGame: false, mcVersion: null, activity: '', lastSeenAt: null }
    }
    const isSelf = target.id === viewerUid
    if (!isSelf && (blockedSet.has(target.id) || !target.privacySettings.showOnlineStatus)) {
      return { status: 'offline', online: false, inGame: false, mcVersion: null, activity: '', lastSeenAt: null }
    }
    const status = bestRow ? bestRow.status : 'offline'
    const showLastSeen = isSelf || target.privacySettings.showLastSeen
    return {
      status,
      online: status !== 'offline',
      inGame: status === 'in_minecraft' || status === 'in_world' || status === 'in_party',
      mcVersion: bestRow?.mc_version || null,
      activity: bestRow?.activity || '',
      lastSeenAt: showLastSeen ? new Date(target.lastActiveAtMs).toISOString() : null,
    }
  }

  function formatPublicProfile(target, viewerUid, friendSet, blockedSet, presMap) {
    if (!target) return null
    if (target.deletedAtMs) {
      return { id: target.id, uid: target.id, username: 'Deleted User', displayName: 'Deleted User', deleted: true, online: false, status: 'offline' }
    }
    const isSelf = target.id === viewerUid
    const isFriend = friendSet.has(target.id)
    if (!isSelf && blockedSet.has(target.id)) return null
    if (!isSelf && target.privacySettings.profileVisibility === 'private') {
      return { id: target.id, uid: target.id, username: target.username, displayName: target.displayName, mcUuid: target.mcUuid, avatarUrl: target.avatarUrl, restricted: true }
    }
    if (!isSelf && target.privacySettings.profileVisibility === 'friends' && !isFriend) {
      return { id: target.id, uid: target.id, username: target.username, displayName: target.displayName, mcUuid: target.mcUuid, avatarUrl: target.avatarUrl, restricted: true }
    }
    const pres = computeEffectivePresence(target, viewerUid, blockedSet, presMap.get(target.id))
    const out = {
      id: target.id,
      uid: target.id,
      abyssId: target.id,
      username: target.username,
      displayName: target.displayName,
      mcUuid: target.mcUuid,
      avatarUrl: target.avatarUrl,
      bio: target.bio,
      statusText: target.statusText,
      createdAt: new Date(target.createdAtMs).toISOString(),
      online: pres.online,
      inGame: pres.inGame,
      presenceStatus: pres.status,
      mcVersion: pres.mcVersion,
      activity: pres.activity,
      lastSeenAt: pres.lastSeenAt,
      isFriend,
    }
    if (isSelf) out.privacySettings = { ...target.privacySettings }
    return out
  }

  async function hydratePartyById(partyId, viewerUid) {
    const id = safeUuid(partyId)
    if (!id) return null
    const rows = await db(`parties?id=eq.${enc(id)}&select=id,leader_uid,max_members,status,server_ip,expires_at&limit=1`)
    const p = Array.isArray(rows) ? rows[0] : null
    if (!p) return null
    const expMs = Date.parse(p.expires_at)
    if (p.status === 'disbanded' || p.status === 'expired' || expMs <= nowFn()) return null
    const memRows = await db(`party_members?party_id=eq.${enc(p.id)}&select=user_id,joined_at&order=joined_at.asc,user_id.asc`)
    const memberIds = (memRows || []).map((m) => m.user_id)
    const [profilesMap, presMap, blockedSet] = await Promise.all([
      fetchProfilesMap(memberIds),
      getPresenceMap(memberIds),
      getBlockedSet(viewerUid),
    ])
    const members = (memRows || []).map((m) => {
      const u = profilesMap.get(m.user_id)
      const pres = computeEffectivePresence(u, viewerUid, blockedSet, presMap.get(m.user_id))
      return {
        uid: m.user_id,
        id: m.user_id,
        username: u?.deletedAtMs ? 'Deleted User' : (u?.username || 'Player'),
        displayName: u?.deletedAtMs ? 'Deleted User' : (u?.displayName || u?.username || 'Player'),
        mcUuid: u?.mcUuid || '',
        avatarUrl: u?.avatarUrl || null,
        role: m.user_id === p.leader_uid ? 'leader' : 'member',
        online: pres.online,
        inGame: pres.inGame,
        presenceStatus: pres.status,
        joinedAt: m.joined_at,
      }
    })
    return {
      id: p.id,
      partyId: p.id,
      leaderUid: p.leader_uid,
      maxMembers: p.max_members,
      status: memberIds.length >= p.max_members ? 'full' : p.status,
      serverIp: p.server_ip || '',
      expiresAt: p.expires_at,
      members,
    }
  }

  return {
    // Profiles
    getUser: async (id) => fetchProfileRow(id),
    getPublicProfile: async (targetUid, viewerUid) => {
      const target = await fetchProfileRow(targetUid)
      if (!target) return null
      const [friendSet, blockedSet, presMap] = await Promise.all([
        getFriendSet(viewerUid),
        getBlockedSet(viewerUid),
        getPresenceMap([target.id]),
      ])
      return formatPublicProfile(target, viewerUid, friendSet, blockedSet, presMap)
    },
    updateProfile: async (uid, patch) => {
      const cur = await fetchProfileRow(uid)
      if (!cur || cur.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Account not found.')
      const update = { last_active_at: new Date(nowFn()).toISOString() }
      if (patch.displayName !== undefined) {
        const clean = sanitizePlainText(patch.displayName, MAX_DISPLAY_NAME_LEN)
        if (!clean) throw new SocialError(400, 'INVALID_INPUT', 'Display name cannot be empty.')
        update.display_name = clean
      }
      if (patch.bio !== undefined) update.bio = sanitizePlainText(patch.bio, MAX_BIO_LEN)
      if (patch.statusText !== undefined) update.status_text = sanitizePlainText(patch.statusText, MAX_STATUS_TEXT_LEN)
      if (patch.avatarUrl !== undefined) update.avatar_url = sanitizeAvatarUrl(patch.avatarUrl)
      if (patch.privacySettings !== undefined && typeof patch.privacySettings === 'object' && patch.privacySettings !== null) {
        update.privacy_settings = normalizePrivacySettings(patch.privacySettings, cur.privacySettings)
      }
      await db(`profiles?id=eq.${enc(cur.id)}`, { method: 'PATCH', body: update, prefer: 'return=minimal' })
      return fetchProfileRow(cur.id).then(async (updated) => {
        const presMap = await getPresenceMap([cur.id])
        return formatPublicProfile(updated, cur.id, new Set(), new Set(), presMap)
      })
    },
    searchProfiles: async (viewerUid, rawQuery, { limit = 20, offset = 0 } = {}) => {
      const q = sanitizePlainText(rawQuery, 40)
      if (q.length < 2) throw new SocialError(400, 'INVALID_INPUT', 'Search query must be at least 2 characters.')
      const safeLimit = Math.max(1, Math.min(25, Number(limit) || 20))
      const safeOffset = Math.max(0, Number(offset) || 0)
      const pattern = `*${q.replace(/[%*,()]/g, '')}*`
      const rows = await db(
        `profiles?deleted_at=is.null&id=neq.${enc(viewerUid)}&or=(username.ilike.${enc(pattern)},display_name.ilike.${enc(pattern)})&select=id,username,display_name,mc_uuid,avatar_url,bio,status_text,privacy_settings,created_at,last_active_at,deleted_at&order=username.asc&limit=100`
      )
      const [friendSet, blockedSet, presMap] = await Promise.all([
        getFriendSet(viewerUid),
        getBlockedSet(viewerUid),
        getPresenceMap((rows || []).map((r) => r.id)),
      ])
      const matches = []
      for (const r of rows || []) {
        const p = normalizeProfileRow(r)
        if (blockedSet.has(p.id) || p.privacySettings.profileVisibility === 'private') continue
        matches.push(formatPublicProfile(p, viewerUid, friendSet, blockedSet, presMap))
      }
      return {
        results: matches.slice(safeOffset, safeOffset + safeLimit),
        total: matches.length,
        hasMore: safeOffset + safeLimit < matches.length,
      }
    },

    // Blocks
    isBlocked: async (a, b) => isBlockedEitherWay(a, b),
    blockUser: async (blockerId, targetUid, reason = '') => {
      const target = safeUuid(targetUid)
      if (!target) throw new SocialError(404, 'USER_NOT_FOUND', 'User not found.')
      return rpc('block_user_atomic', {
        p_blocker_id: blockerId,
        p_blocked_id: target,
        p_reason: sanitizePlainText(reason, 120),
      })
    },
    unblockUser: async (blockerId, targetUid) => {
      const target = safeUuid(targetUid)
      if (!target) return { unblocked: false, targetUid }
      const rows = await db(
        `user_blocks?blocker_id=eq.${enc(blockerId)}&blocked_id=eq.${enc(target)}`,
        { method: 'DELETE', prefer: 'return=representation' }
      )
      return { unblocked: Array.isArray(rows) && rows.length > 0, targetUid: target }
    },
    listBlocked: async (blockerId) => {
      const rows = await db(
        `user_blocks?blocker_id=eq.${enc(blockerId)}&select=blocked_id,reason,created_at&order=created_at.desc`
      )
      const profilesMap = await fetchProfilesMap((rows || []).map((r) => r.blocked_id))
      return (rows || []).map((r) => {
        const target = profilesMap.get(r.blocked_id)
        return {
          uid: r.blocked_id,
          id: r.blocked_id,
          username: target?.deletedAtMs ? 'Deleted User' : (target?.username || 'Player'),
          displayName: target?.deletedAtMs ? 'Deleted User' : (target?.displayName || 'Player'),
          reason: r.reason || '',
          blockedAt: r.created_at,
        }
      })
    },

    // Friends & Requests
    areFriends: async (a, b) => areFriends(a, b),
    findUserByRef: async (ref) => {
      const clean = String(ref || '').trim()
      if (!clean) return null
      if (UUID_RE.test(clean)) return fetchProfileRow(clean)
      const rows = await db(
        `profiles?deleted_at=is.null&username=ilike.${enc(clean)}&select=id,username,display_name,mc_uuid,avatar_url,bio,status_text,privacy_settings,created_at,last_active_at,deleted_at&limit=1`
      )
      return Array.isArray(rows) && rows.length > 0 ? normalizeProfileRow(rows[0]) : null
    },
    sendFriendRequest: async (fromUid, toUid) => {
      return rpc('send_friend_request_atomic', {
        p_from_uid: fromUid,
        p_to_uid: toUid,
        p_ttl_seconds: Math.floor(FRIEND_REQUEST_TTL_MS / 1000),
      })
    },
    respondFriendRequest: async (requestId, actorUid, action) => {
      const id = safeUuid(requestId)
      if (!id) throw new SocialError(404, 'REQUEST_NOT_FOUND', 'Friend request not found.')
      return rpc('respond_friend_request_atomic', {
        p_request_id: id,
        p_actor_uid: actorUid,
        p_action: action,
      })
    },
    cancelFriendRequest: async (requestId, actorUid) => {
      const id = safeUuid(requestId)
      if (!id) throw new SocialError(404, 'REQUEST_NOT_FOUND', 'Friend request not found.')
      const existingRows = await db(`friend_requests?id=eq.${enc(id)}&select=id,from_uid,to_uid,status&limit=1`)
      const req = Array.isArray(existingRows) ? existingRows[0] : null
      if (!req) throw new SocialError(404, 'REQUEST_NOT_FOUND', 'Friend request not found.')
      if (req.from_uid !== actorUid) throw new SocialError(403, 'FORBIDDEN', 'Only the sender can cancel this request.')
      if (req.status !== 'pending') throw new SocialError(409, 'INVALID_STATE', 'Request is no longer pending.')
      await db(`friend_requests?id=eq.${enc(id)}&status=eq.pending`, {
        method: 'PATCH',
        body: { status: 'canceled', updated_at: new Date(nowFn()).toISOString() },
        prefer: 'return=minimal',
      })
      return { id: req.id, fromUid: req.from_uid, toUid: req.to_uid, status: 'canceled' }
    },
    removeFriend: async (uid, friendUid) => {
      const fid = safeUuid(friendUid)
      if (!fid || fid === uid) return { removed: false, friendUid }
      const [lo, hi] = pairLeastGreatest(uid, fid)
      const rows = await db(`friendships?user_a=eq.${enc(lo)}&user_b=eq.${enc(hi)}`, {
        method: 'DELETE',
        prefer: 'return=representation',
      })
      return { removed: Array.isArray(rows) && rows.length > 0, friendUid: fid }
    },
    listFriends: async (uid, { query = '', onlineOnly = false, limit = 50, offset = 0 } = {}) => {
      const [friendSet, blockedSet] = await Promise.all([getFriendSet(uid), getBlockedSet(uid)])
      const friendIds = [...friendSet].filter((id) => !blockedSet.has(id))
      if (friendIds.length === 0) return { friends: [], total: 0, hasMore: false }
      const [profilesMap, presMap, convMembers] = await Promise.all([
        fetchProfilesMap(friendIds),
        getPresenceMap(friendIds),
        db(`conversation_members?user_id=eq.${enc(uid)}&left_at=is.null&select=conversation_id,last_read_at`),
      ])
      // Compute unread counts per peer cleanly without N+1 message fetches
      const unreadByPeer = new Map()
      const convIds = (convMembers || []).map((c) => c.conversation_id)
      if (convIds.length > 0) {
        const readAtByConv = new Map((convMembers || []).map((c) => [c.conversation_id, c.last_read_at ? Date.parse(c.last_read_at) : 0]))
        const otherMembers = await db(
          `conversation_members?conversation_id=in.(${convIds.map(enc).join(',')})&user_id=neq.${enc(uid)}&select=conversation_id,user_id`
        )
        const convToPeer = new Map((otherMembers || []).map((m) => [m.conversation_id, m.user_id]))
        const msgRows = await db(
          `messages?conversation_id=in.(${convIds.map(enc).join(',')})&sender_id=neq.${enc(uid)}&deleted_at=is.null&select=conversation_id,created_at&limit=500`
        )
        for (const m of msgRows || []) {
          const peer = convToPeer.get(m.conversation_id)
          if (!peer) continue
          const cutoff = readAtByConv.get(m.conversation_id) || 0
          if (Date.parse(m.created_at) > cutoff) {
            unreadByPeer.set(peer, (unreadByPeer.get(peer) || 0) + 1)
          }
        }
      }
      const q = sanitizePlainText(query, 40).toLowerCase()
      const items = []
      for (const fid of friendIds) {
        const prof = formatPublicProfile(profilesMap.get(fid), uid, friendSet, blockedSet, presMap)
        if (!prof || prof.deleted) continue
        if (q && !prof.username.toLowerCase().includes(q) && !(prof.displayName || '').toLowerCase().includes(q)) continue
        if (onlineOnly && !prof.online) continue
        items.push({ ...prof, unreadCount: unreadByPeer.get(fid) || 0 })
      }
      items.sort((x, y) => Number(y.inGame) - Number(x.inGame) || Number(y.online) - Number(x.online) || x.username.localeCompare(y.username))
      const safeLimit = Math.max(1, Math.min(100, Number(limit) || 50))
      const safeOffset = Math.max(0, Number(offset) || 0)
      return {
        friends: items.slice(safeOffset, safeOffset + safeLimit),
        total: items.length,
        hasMore: safeOffset + safeLimit < items.length,
      }
    },
    listFriendRequests: async (uid) => {
      const [rows, blockedSet] = await Promise.all([
        db(
          `friend_requests?status=eq.pending&or=(to_uid.eq.${enc(uid)},from_uid.eq.${enc(uid)})&select=id,from_uid,to_uid,status,created_at,expires_at&order=created_at.desc`
        ),
        getBlockedSet(uid),
      ])
      const now = nowFn()
      const valid = (rows || []).filter((r) => Date.parse(r.expires_at) > now)
      const userIds = valid.flatMap((r) => [r.from_uid, r.to_uid])
      const profilesMap = await fetchProfilesMap(userIds)
      const incoming = []
      const outgoing = []
      for (const r of valid) {
        if (r.to_uid === uid && !blockedSet.has(r.from_uid)) {
          const from = profilesMap.get(r.from_uid)
          incoming.push({
            id: r.id,
            fromUid: r.from_uid,
            fromUsername: from?.username || 'Player',
            displayName: from?.displayName || from?.username || 'Player',
            mcUuid: from?.mcUuid || '',
            avatarUrl: from?.avatarUrl || null,
            status: r.status,
            createdAt: r.created_at,
            expiresAt: r.expires_at,
          })
        } else if (r.from_uid === uid) {
          const to = profilesMap.get(r.to_uid)
          outgoing.push({
            id: r.id,
            toUid: r.to_uid,
            toUsername: to?.username || 'Player',
            displayName: to?.displayName || to?.username || 'Player',
            mcUuid: to?.mcUuid || '',
            avatarUrl: to?.avatarUrl || null,
            status: r.status,
            createdAt: r.created_at,
            expiresAt: r.expires_at,
          })
        }
      }
      return { incoming, outgoing, pendingCount: incoming.length }
    },

    // Private Chat
    openConversation: async (uid, peerUid) => {
      const peer = safeUuid(peerUid)
      if (!peer) throw new SocialError(400, 'INVALID_INPUT', 'Invalid conversation peer.')
      return rpc('open_dm_conversation_atomic', { p_user_a: uid, p_user_b: peer })
    },
    listConversations: async (uid) => {
      const myRows = await db(
        `conversation_members?user_id=eq.${enc(uid)}&left_at=is.null&select=conversation_id,last_read_at`
      )
      if (!myRows || myRows.length === 0) return []
      const convIds = myRows.map((r) => r.conversation_id)
      const readAtByConv = new Map(myRows.map((r) => [r.conversation_id, r.last_read_at ? Date.parse(r.last_read_at) : 0]))
      const [convs, allMembers, blockedSet] = await Promise.all([
        db(`conversations?id=in.(${convIds.map(enc).join(',')})&select=id,last_message_id,last_message_at,created_at`),
        db(`conversation_members?conversation_id=in.(${convIds.map(enc).join(',')})&user_id=neq.${enc(uid)}&select=conversation_id,user_id`),
        getBlockedSet(uid),
      ])
      const peerByConv = new Map((allMembers || []).map((m) => [m.conversation_id, m.user_id]))
      const lastMsgIds = (convs || []).map((c) => c.last_message_id).filter(Boolean)
      const [profilesMap, lastMsgRows, unreadMsgs] = await Promise.all([
        fetchProfilesMap([...peerByConv.values()]),
        lastMsgIds.length > 0
          ? db(`messages?id=in.(${lastMsgIds.map(enc).join(',')})&select=id,conversation_id,sender_id,client_msg_id,body,deleted_at,created_at`)
          : [],
        db(`messages?conversation_id=in.(${convIds.map(enc).join(',')})&sender_id=neq.${enc(uid)}&deleted_at=is.null&select=conversation_id,created_at&limit=500`),
      ])
      const lastMsgMap = new Map((lastMsgRows || []).map((m) => [m.id, m]))
      const receiptsRows = lastMsgIds.length > 0
        ? await db(`message_receipts?message_id=in.(${lastMsgIds.map(enc).join(',')})&select=message_id,user_id,status,delivered_at,read_at`)
        : []
      const receiptByMsg = new Map()
      for (const rec of receiptsRows || []) {
        const cur = receiptByMsg.get(rec.message_id)
        if (!cur || rec.status === 'read' || (rec.status === 'delivered' && cur.status === 'sent')) {
          receiptByMsg.set(rec.message_id, rec)
        }
      }
      const unreadCountByConv = new Map()
      for (const m of unreadMsgs || []) {
        if (Date.parse(m.created_at) > (readAtByConv.get(m.conversation_id) || 0)) {
          unreadCountByConv.set(m.conversation_id, (unreadCountByConv.get(m.conversation_id) || 0) + 1)
        }
      }
      const out = []
      for (const c of convs || []) {
        const peerUid = peerByConv.get(c.id)
        if (!peerUid) continue
        const peer = profilesMap.get(peerUid)
        const lm = c.last_message_id ? lastMsgMap.get(c.last_message_id) : null
        const rec = lm ? receiptByMsg.get(lm.id) : null
        const lmSender = lm ? (lm.sender_id === uid ? null : peer) : null
        out.push({
          id: c.id,
          peerUid,
          peerUsername: peer?.deletedAtMs ? 'Deleted User' : (peer?.username || 'Player'),
          peerAvatarUrl: peer?.avatarUrl || null,
          lastMessage: lm ? {
            id: lm.id,
            conversationId: lm.conversation_id,
            fromId: lm.sender_id,
            fromUid: lm.sender_id,
            fromUsername: lmSender?.deletedAtMs ? 'Deleted User' : (lmSender?.username || 'You'),
            clientMsgId: lm.sender_id === uid ? lm.client_msg_id : null,
            body: lm.deleted_at ? '' : lm.body,
            deleted: Boolean(lm.deleted_at),
            status: rec?.status || 'sent',
            deliveredAt: rec?.delivered_at || null,
            readAt: rec?.read_at || null,
            createdAt: lm.created_at,
            createdAtMs: Date.parse(lm.created_at),
          } : null,
          unreadCount: unreadCountByConv.get(c.id) || 0,
          updatedAt: c.last_message_at || c.created_at,
          blocked: blockedSet.has(peerUid),
        })
      }
      out.sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
      return out
    },
    sendMessage: async (fromUid, toUid, rawBody, clientMsgId = null) => {
      const peer = safeUuid(toUid)
      if (!peer) throw new SocialError(400, 'INVALID_INPUT', 'Invalid recipient.')
      const cleanBody = sanitizePlainText(rawBody, MAX_MESSAGE_LEN)
      if (!cleanBody) throw new SocialError(400, 'EMPTY_MESSAGE', 'Message cannot be empty.')
      const cleanClientId = clientMsgId ? sanitizePlainText(clientMsgId, 64) : null
      return rpc('send_dm_message_atomic', {
        p_from_uid: fromUid,
        p_to_uid: peer,
        p_body: cleanBody,
        p_client_msg_id: cleanClientId,
      })
    },
    getMessages: async (uid, { peerUid = '', conversationId = '', before = null, limit = 40 } = {}) => {
      let cid = safeUuid(conversationId)
      if (!cid && peerUid) {
        const peer = safeUuid(peerUid)
        if (!peer) return { conversationId: null, messages: [], nextCursor: null, hasMore: false }
        const [lo, hi] = pairLeastGreatest(uid, peer)
        const cRows = await db(`conversations?pair_key=eq.${enc(`${lo}|${hi}`)}&select=id&limit=1`)
        cid = Array.isArray(cRows) && cRows[0] ? cRows[0].id : ''
      }
      if (!cid) {
        if (conversationId) throw new SocialError(404, 'CONVERSATION_NOT_FOUND', 'Conversation not found.')
        return { conversationId: null, messages: [], nextCursor: null, hasMore: false }
      }
      // Verify conversation membership
      const memRows = await db(
        `conversation_members?conversation_id=eq.${enc(cid)}&user_id=eq.${enc(uid)}&left_at=is.null&select=user_id&limit=1`
      )
      if (!Array.isArray(memRows) || memRows.length === 0) {
        throw new SocialError(403, 'FORBIDDEN', 'You are not a member of this conversation.')
      }
      const safeLimit = Math.max(1, Math.min(100, Number(limit) || 40))
      let cursorFilter = ''
      if (before) {
        const [tsPart, idPart] = String(before).split('|')
        const parsedTs = Number(tsPart)
        if (Number.isFinite(parsedTs)) {
          const iso = new Date(parsedTs).toISOString()
          if (idPart && UUID_RE.test(idPart)) {
            cursorFilter = `&or=(created_at.lt.${enc(iso)},and(created_at.eq.${enc(iso)},id.lt.${enc(idPart)}))`
          } else {
            cursorFilter = `&created_at=lt.${enc(iso)}`
          }
        }
      }
      const rows = await db(
        `messages?conversation_id=eq.${enc(cid)}${cursorFilter}&select=id,conversation_id,sender_id,client_msg_id,body,deleted_at,created_at&order=created_at.desc,id.desc&limit=${safeLimit + 1}`
      )
      const list = Array.isArray(rows) ? rows : []
      const hasMore = list.length > safeLimit
      const pageDesc = list.slice(0, safeLimit)
      const msgIds = pageDesc.map((m) => m.id)
      const senderIds = pageDesc.map((m) => m.sender_id)
      const [profilesMap, receiptRows] = await Promise.all([
        fetchProfilesMap(senderIds),
        msgIds.length > 0
          ? db(`message_receipts?message_id=in.(${msgIds.map(enc).join(',')})&select=message_id,user_id,status,delivered_at,read_at`)
          : [],
      ])
      const receiptByMsg = new Map()
      for (const rec of receiptRows || []) {
        const cur = receiptByMsg.get(rec.message_id)
        if (!cur || rec.status === 'read' || (rec.status === 'delivered' && cur.status === 'sent')) {
          receiptByMsg.set(rec.message_id, rec)
        }
      }
      const nextCursor = hasMore && pageDesc.length > 0
        ? `${Date.parse(pageDesc[pageDesc.length - 1].created_at)}|${pageDesc[pageDesc.length - 1].id}`
        : null
      const pageAsc = pageDesc.reverse().map((m) => {
        const sender = profilesMap.get(m.sender_id)
        const rec = receiptByMsg.get(m.id)
        return {
          id: m.id,
          conversationId: m.conversation_id,
          fromId: m.sender_id,
          fromUid: m.sender_id,
          fromUsername: sender?.deletedAtMs ? 'Deleted User' : (sender?.username || 'Player'),
          clientMsgId: m.sender_id === uid ? m.client_msg_id : null,
          body: m.deleted_at ? '' : m.body,
          deleted: Boolean(m.deleted_at),
          status: rec?.status || 'sent',
          deliveredAt: rec?.delivered_at || null,
          readAt: rec?.read_at || null,
          createdAt: m.created_at,
          createdAtMs: Date.parse(m.created_at),
        }
      })
      return { conversationId: cid, messages: pageAsc, nextCursor, hasMore }
    },
    markDelivered: async (uid, messageIds = []) => {
      const ids = messageIds.map(safeUuid).filter(Boolean).slice(0, 100)
      if (ids.length === 0) return []
      return rpc('mark_messages_delivered_atomic', { p_actor_uid: uid, p_message_ids: ids })
    },
    markRead: async (uid, { peerUid = '', conversationId = '' } = {}) => {
      return rpc('mark_conversation_read_atomic', {
        p_actor_uid: uid,
        p_conv_id: safeUuid(conversationId) || null,
        p_peer_uid: safeUuid(peerUid) || null,
      })
    },
    deleteMessage: async (uid, messageId) => {
      const id = safeUuid(messageId)
      if (!id) throw new SocialError(404, 'MESSAGE_NOT_FOUND', 'Message not found.')
      return rpc('delete_message_atomic', { p_actor_uid: uid, p_message_id: id })
    },

    // Parties
    getPartySnapshot: async (uid) => {
      const [memRows, invRows, blockedSet] = await Promise.all([
        db(`party_members?user_id=eq.${enc(uid)}&select=party_id`),
        db(`party_invites?status=eq.pending&or=(to_uid.eq.${enc(uid)},from_uid.eq.${enc(uid)})&select=id,party_id,from_uid,to_uid,expires_at`),
        getBlockedSet(uid),
      ])
      let party = null
      for (const m of memRows || []) {
        const hydrated = await hydratePartyById(m.party_id, uid)
        if (hydrated) { party = hydrated; break }
      }
      const now = nowFn()
      const validInvites = (invRows || []).filter((i) => Date.parse(i.expires_at) > now)
      const invUserIds = validInvites.flatMap((i) => [i.from_uid, i.to_uid])
      const profilesMap = await fetchProfilesMap(invUserIds)
      const incoming = []
      const outgoing = []
      for (const i of validInvites) {
        if (i.to_uid === uid && !blockedSet.has(i.from_uid)) {
          const from = profilesMap.get(i.from_uid)
          incoming.push({
            id: i.id,
            inviteId: i.id,
            partyId: i.party_id,
            fromUid: i.from_uid,
            fromUsername: from?.username || 'Friend',
            mcUuid: from?.mcUuid || '',
            expiresAt: i.expires_at,
          })
        } else if (party && i.party_id === party.id && i.from_uid === uid) {
          const to = profilesMap.get(i.to_uid)
          outgoing.push({
            id: i.id,
            inviteId: i.id,
            partyId: i.party_id,
            toUid: i.to_uid,
            toUsername: to?.username || 'Friend',
            expiresAt: i.expires_at,
          })
        }
      }
      return { party, invites: incoming, outgoingInvites: outgoing }
    },
    createParty: async (leaderUid, maxMembers = 8) => {
      const partyId = await rpc('create_party_atomic', {
        p_leader_uid: leaderUid,
        p_max_members: Math.max(2, Math.min(16, Number(maxMembers) || 8)),
      })
      return { id: partyId, leaderUid }
    },
    inviteToParty: async (fromUid, toUid) => {
      const peer = safeUuid(toUid)
      if (!peer) throw new SocialError(400, 'INVALID_INPUT', 'Invalid invite target.')
      const res = await rpc('invite_to_party_atomic', { p_from_uid: fromUid, p_to_uid: peer })
      return {
        created: Boolean(res.created),
        party: { id: res.partyId, leaderUid: res.leaderUid },
        invite: {
          id: res.invite.id,
          partyId: res.invite.partyId,
          fromUid: res.invite.fromUid,
          toUid: res.invite.toUid,
          expiresAtMs: Date.parse(res.invite.expiresAt),
        },
      }
    },
    cancelPartyInvite: async (actorUid, inviteId) => {
      const id = safeUuid(inviteId)
      if (!id) throw new SocialError(404, 'INVITE_NOT_FOUND', 'Party invitation not found.')
      const rows = await db(`party_invites?id=eq.${enc(id)}&select=id,party_id,from_uid,status&limit=1`)
      const inv = Array.isArray(rows) ? rows[0] : null
      if (!inv) throw new SocialError(404, 'INVITE_NOT_FOUND', 'Party invitation not found.')
      const pRows = await db(`parties?id=eq.${enc(inv.party_id)}&select=leader_uid&limit=1`)
      const leaderUid = Array.isArray(pRows) && pRows[0] ? pRows[0].leader_uid : null
      if (inv.from_uid !== actorUid && leaderUid !== actorUid) {
        throw new SocialError(403, 'FORBIDDEN', 'Only the sender or leader can cancel this invitation.')
      }
      if (inv.status !== 'pending') throw new SocialError(409, 'INVALID_STATE', 'Invitation is no longer pending.')
      await db(`party_invites?id=eq.${enc(id)}&status=eq.pending`, {
        method: 'PATCH',
        body: { status: 'canceled' },
        prefer: 'return=minimal',
      })
      return { inv: { ...inv, status: 'canceled' }, party: { id: inv.party_id, leaderUid } }
    },
    respondPartyInvite: async (actorUid, inviteId, action) => {
      const id = safeUuid(inviteId)
      if (!id) throw new SocialError(404, 'INVITE_NOT_FOUND', 'Party invitation not found.')
      const res = await rpc('respond_party_invite_atomic', {
        p_actor_uid: actorUid,
        p_invite_id: id,
        p_action: action,
      })
      return { action: res.action, party: { id: res.partyId, members: res.members || [] } }
    },
    leaveParty: async (uid) => {
      const res = await rpc('leave_party_atomic', { p_uid: uid })
      return {
        party: res.partyId ? { id: res.partyId, members: res.members || [] } : null,
        disbanded: Boolean(res.disbanded),
        oldLeader: res.oldLeader || null,
        newLeader: res.newLeader || null,
        formerMembers: res.formerMembers || [],
      }
    },
    disbandParty: async (uid) => {
      const res = await rpc('disband_party_atomic', { p_leader_uid: uid })
      return { party: { id: res.partyId }, formerMembers: res.formerMembers || [] }
    },
    kickPartyMember: async (uid, targetUid) => {
      const target = safeUuid(targetUid)
      if (!target) throw new SocialError(400, 'INVALID_MEMBER', 'Invalid party member.')
      const res = await rpc('kick_party_member_atomic', { p_leader_uid: uid, p_target_uid: target })
      return { party: { id: res.partyId }, kickedUid: res.kickedUid, formerMembers: res.formerMembers || [] }
    },
    promotePartyMember: async (uid, targetUid) => {
      const target = safeUuid(targetUid)
      if (!target) throw new SocialError(400, 'INVALID_MEMBER', 'Target is not in your party.')
      const res = await rpc('promote_party_member_atomic', { p_leader_uid: uid, p_target_uid: target })
      return {
        party: { id: res.partyId, members: res.members || [] },
        oldLeader: res.oldLeader,
        newLeader: res.newLeader,
      }
    },
    cleanupStale: async () => rpc('cleanup_stale_social_state', {}),

    // Presence
    setPresence: async (uid, { deviceId = 'default', status = 'online', mcVersion = null, activity = '' } = {}) => {
      const profile = await fetchProfileRow(uid)
      if (!profile || profile.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Account not found.')
      const st = String(status || 'online').toLowerCase()
      if (!VALID_PRESENCE_STATUSES.has(st)) throw new SocialError(400, 'INVALID_INPUT', 'Invalid presence status.')
      const devId = sanitizePlainText(deviceId || 'default', 64) || 'default'
      const now = nowFn()
      const expIso = new Date(st === 'offline' ? now : now + PRESENCE_TTL_MS).toISOString()
      const nowIso = new Date(now).toISOString()
      await db('user_presence?on_conflict=user_id,device_id', {
        method: 'POST',
        prefer: 'resolution=merge-duplicates,return=minimal',
        body: {
          user_id: uid,
          device_id: devId,
          status: st,
          mc_version: mcVersion ? sanitizePlainText(mcVersion, 32) : null,
          activity: sanitizePlainText(activity, 64),
          last_heartbeat_at: nowIso,
          expires_at: expIso,
        },
      })
      await db(`profiles?id=eq.${enc(uid)}`, {
        method: 'PATCH',
        prefer: 'return=minimal',
        body: { last_active_at: nowIso },
      })
      const [friendSet, blockedSet, presMap] = await Promise.all([
        getFriendSet(uid),
        getBlockedSet(uid),
        getPresenceMap([uid], now),
      ])
      const notifyViewers = profile.privacySettings.showOnlineStatus
        ? [...friendSet].filter((f) => !blockedSet.has(f))
        : []
      return {
        presence: computeEffectivePresence({ ...profile, lastActiveAtMs: now }, uid, new Set(), presMap.get(uid)),
        notifyViewers,
      }
    },
    getPresenceForViewer: async (viewerUid, targetUids = []) => {
      const targets = [...new Set(targetUids.map(safeUuid).filter(Boolean))].slice(0, 100)
      if (targets.length === 0) return {}
      const [profilesMap, presMap, blockedSet] = await Promise.all([
        fetchProfilesMap(targets),
        getPresenceMap(targets),
        getBlockedSet(viewerUid),
      ])
      const out = {}
      for (const tid of targets) {
        out[tid] = computeEffectivePresence(profilesMap.get(tid), viewerUid, blockedSet, presMap.get(tid))
      }
      return out
    },

    // Notifications
    listNotifications: async (uid, { unreadOnly = false, limit = 30 } = {}) => {
      const safeLimit = Math.max(1, Math.min(100, Number(limit) || 30))
      const filter = unreadOnly ? '&read_at=is.null' : ''
      const [rows, unreadRows] = await Promise.all([
        db(`social_notifications?recipient_id=eq.${enc(uid)}${filter}&select=id,kind,actor_id,entity_id,title,body,read_at,created_at&order=created_at.desc&limit=${safeLimit}`),
        db(`social_notifications?recipient_id=eq.${enc(uid)}&read_at=is.null&select=id&limit=101`),
      ])
      return {
        notifications: (rows || []).map((n) => ({
          id: n.id,
          kind: n.kind,
          actorId: n.actor_id,
          entityId: n.entity_id,
          title: n.title,
          body: n.body,
          read: Boolean(n.read_at),
          createdAt: n.created_at,
        })),
        unreadCount: Array.isArray(unreadRows) ? unreadRows.length : 0,
      }
    },
    markNotificationsRead: async (uid, notificationIds = null) => {
      const filterIds = Array.isArray(notificationIds)
        ? notificationIds.map(safeUuid).filter(Boolean)
        : []
      const idFilter = filterIds.length > 0 ? `&id=in.(${filterIds.map(enc).join(',')})` : ''
      const rows = await db(
        `social_notifications?recipient_id=eq.${enc(uid)}&read_at=is.null${idFilter}`,
        {
          method: 'PATCH',
          prefer: 'return=representation',
          body: { read_at: new Date(nowFn()).toISOString() },
        }
      )
      return { updated: Array.isArray(rows) ? rows.length : 0 }
    },
  }
}
