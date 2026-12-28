import crypto from 'node:crypto'

export const FRIEND_REQUEST_TTL_MS = 14 * 24 * 60 * 60 * 1000
export const PARTY_TTL_MS = 4 * 60 * 60 * 1000
export const PARTY_INVITE_TTL_MS = 10 * 60 * 1000
export const PRESENCE_TTL_MS = 2 * 60 * 1000
export const MAX_PARTY_SIZE_DEFAULT = 8
export const MAX_PARTY_SIZE_CAP = 16
export const MAX_MESSAGE_LEN = 2000
export const MAX_BIO_LEN = 240
export const MAX_STATUS_TEXT_LEN = 80
export const MAX_DISPLAY_NAME_LEN = 48

export const VALID_PRESENCE_STATUSES = new Set([
  'online', 'away', 'offline', 'in_minecraft', 'in_world', 'in_party',
])

export class SocialError extends Error {
  constructor(status, code, message) {
    super(message)
    this.status = status
    this.code = code
  }
}

export function sanitizePlainText(raw, maxLen = 200) {
  const s = String(raw ?? '')
    .replace(/\u00A7[0-9A-FK-ORa-fk-or]/g, '')
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '')
    .trim()
  return s.slice(0, maxLen)
}

export function sanitizeAvatarUrl(raw) {
  if (raw === null || raw === undefined || raw === '') return null
  const s = String(raw).trim()
  if (s.length > 512) throw new SocialError(400, 'INVALID_INPUT', 'Avatar URL too long.')
  let parsed
  try {
    parsed = new URL(s)
  } catch {
    throw new SocialError(400, 'INVALID_INPUT', 'Avatar URL must be valid HTTPS.')
  }
  if (parsed.protocol !== 'https:' || parsed.username || parsed.password) {
    throw new SocialError(400, 'INVALID_INPUT', 'Avatar URL must use HTTPS without credentials.')
  }
  return parsed.toString()
}

export function normalizePrivacySettings(input = {}, base = {}) {
  const merged = {
    friendRequests: 'all',
    privateMessages: 'friends',
    partyInvites: 'friends',
    showOnlineStatus: true,
    showLastSeen: true,
    profileVisibility: 'public',
    ...base,
  }
  const allowScope = (val, fallback) => {
    const v = String(val || '').toLowerCase()
    return ['all', 'friends', 'nobody'].includes(v) ? v : fallback
  }
  if (input.friendRequests !== undefined) merged.friendRequests = allowScope(input.friendRequests, merged.friendRequests)
  if (input.privateMessages !== undefined) merged.privateMessages = allowScope(input.privateMessages, merged.privateMessages)
  if (input.partyInvites !== undefined) merged.partyInvites = allowScope(input.partyInvites, merged.partyInvites)
  if (input.showOnlineStatus !== undefined) merged.showOnlineStatus = Boolean(input.showOnlineStatus)
  if (input.showLastSeen !== undefined) merged.showLastSeen = Boolean(input.showLastSeen)
  if (input.profileVisibility !== undefined) {
    const pv = String(input.profileVisibility).toLowerCase()
    if (['public', 'friends', 'private'].includes(pv)) merged.profileVisibility = pv
  }
  return merged
}

export function pairKey(a, b) {
  return a < b ? `${a}|${b}` : `${b}|${a}`
}

/**
 * Complete pure-Node in-memory social store mirroring the Phase 8 Supabase migration
 * (20261227_phase8_social_system.sql) for automated testing, two-account E2E tests, and local dry-runs.
 * Production deployments MUST use createSupabaseSocialStore(...) with server-only service_role key.
 */
export function createSocialMemoryStore({ users = [], friendships = [], blocks = [], nowFn = () => Date.now() } = {}) {
  /** @type {Map<string, any>} */
  const profiles = new Map()
  for (const u of users) {
    const createdAtMs = u.createdAtMs || nowFn()
    profiles.set(u.id, {
      id: u.id,
      username: u.username,
      displayName: u.displayName || u.username,
      mcUuid: u.mcUuid || '',
      avatarUrl: u.avatarUrl || null,
      bio: u.bio || '',
      statusText: u.statusText || '',
      privacySettings: normalizePrivacySettings(u.privacySettings),
      createdAtMs,
      lastActiveAtMs: u.lastActiveAtMs || createdAtMs,
      deletedAtMs: u.deletedAtMs || null,
      // Never exposed in public payloads:
      _privateEmail: u.email || null,
    })
  }

  /** @type {Set<string>} */
  const friendPairs = new Set(friendships.map(([a, b]) => pairKey(a, b)))
  /** @type {Map<string, { blockerId: string, blockedId: string, reason: string, createdAtMs: number }>} */
  const blockMap = new Map()
  for (const [blockerId, blockedId] of blocks) {
    blockMap.set(`${blockerId}|${blockedId}`, { blockerId, blockedId, reason: '', createdAtMs: nowFn() })
  }
  /** @type {Map<string, any>} */
  const friendRequests = new Map()
  /** @type {Map<string, any>} */
  const conversations = new Map() // by id
  const convIdByPair = new Map() // pairKey -> id
  /** @type {Map<string, any>} */
  const messages = new Map() // by id
  const msgBySenderClientId = new Map() // `${senderId}|${clientMsgId}` -> msgId
  /** @type {Map<string, any>} */
  const messageReceipts = new Map() // `${messageId}|${userId}` -> receipt
  /** @type {Map<string, any>} */
  const parties = new Map()
  /** @type {Map<string, any>} */
  const partyInvites = new Map()
  /** @type {Map<string, any>} */
  const notifications = new Map()
  const notifDedupe = new Set()
  /** @type {Map<string, Map<string, any>>} userId -> deviceId -> presence */
  const presenceByUser = new Map()

  const areFriends = (a, b) => a && b && a !== b && friendPairs.has(pairKey(a, b))
  const isBlockedEitherWay = (a, b) => blockMap.has(`${a}|${b}`) || blockMap.has(`${b}|${a}`)
  const isActiveProfile = (id) => {
    const p = profiles.get(id)
    return Boolean(p && !p.deletedAtMs)
  }

  function effectivePresence(targetUid, viewerUid, nowMs = nowFn()) {
    const target = profiles.get(targetUid)
    if (!target || target.deletedAtMs) {
      return { status: 'offline', online: false, inGame: false, mcVersion: null, activity: '', lastSeenAt: null }
    }
    const isSelf = targetUid === viewerUid
    if (!isSelf && (isBlockedEitherWay(targetUid, viewerUid) || !target.privacySettings.showOnlineStatus)) {
      return { status: 'offline', online: false, inGame: false, mcVersion: null, activity: '', lastSeenAt: null }
    }
    const devices = presenceByUser.get(targetUid)
    let best = null
    if (devices) {
      for (const dev of devices.values()) {
        if (dev.expiresAtMs <= nowMs) {
          dev.status = 'offline'
          continue
        }
        if (dev.status === 'offline') continue
        const rank = (s) => ({ in_world: 5, in_party: 4, in_minecraft: 3, online: 2, away: 1, offline: 0 }[s] ?? 0)
        if (!best || rank(dev.status) > rank(best.status)) best = dev
      }
    }
    const status = best ? best.status : 'offline'
    const showLastSeen = isSelf || target.privacySettings.showLastSeen
    return {
      status,
      online: status !== 'offline',
      inGame: status === 'in_minecraft' || status === 'in_world' || status === 'in_party',
      mcVersion: best?.mcVersion || null,
      activity: best?.activity || '',
      lastSeenAt: showLastSeen ? new Date(target.lastActiveAtMs).toISOString() : null,
    }
  }

  function toPublicProfile(uid, viewerUid, nowMs = nowFn()) {
    const p = profiles.get(uid)
    if (!p) return null
    if (p.deletedAtMs) {
      return { id: p.id, uid: p.id, username: 'Deleted User', displayName: 'Deleted User', deleted: true, online: false, status: 'offline' }
    }
    const isSelf = uid === viewerUid
    const friend = areFriends(uid, viewerUid)
    if (!isSelf && isBlockedEitherWay(uid, viewerUid)) {
      return null
    }
    if (!isSelf && p.privacySettings.profileVisibility === 'private') {
      return { id: p.id, uid: p.id, username: p.username, displayName: p.displayName, mcUuid: p.mcUuid, avatarUrl: p.avatarUrl, restricted: true }
    }
    if (!isSelf && p.privacySettings.profileVisibility === 'friends' && !friend) {
      return { id: p.id, uid: p.id, username: p.username, displayName: p.displayName, mcUuid: p.mcUuid, avatarUrl: p.avatarUrl, restricted: true }
    }
    const pres = effectivePresence(uid, viewerUid, nowMs)
    const out = {
      id: p.id,
      uid: p.id,
      abyssId: p.id,
      username: p.username,
      displayName: p.displayName,
      mcUuid: p.mcUuid,
      avatarUrl: p.avatarUrl,
      bio: p.bio,
      statusText: p.statusText,
      createdAt: new Date(p.createdAtMs).toISOString(),
      online: pres.online,
      inGame: pres.inGame,
      presenceStatus: pres.status,
      mcVersion: pres.mcVersion,
      activity: pres.activity,
      lastSeenAt: pres.lastSeenAt,
      isFriend: friend,
    }
    if (isSelf) out.privacySettings = { ...p.privacySettings }
    return out
  }

  function addNotification({ recipientId, actorId = null, kind, entityId = '', title, body = '', dedupeKey = null }) {
    if (!recipientId || !isActiveProfile(recipientId)) return null
    if (dedupeKey) {
      const key = `${recipientId}|${dedupeKey}`
      if (notifDedupe.has(key)) return null
      notifDedupe.add(key)
    }
    const n = {
      id: crypto.randomUUID(),
      recipientId,
      actorId,
      kind,
      entityId: String(entityId || ''),
      title: sanitizePlainText(title, 80),
      body: sanitizePlainText(body, 240),
      readAtMs: null,
      createdAtMs: nowFn(),
    }
    notifications.set(n.id, n)
    return n
  }

  function serializeMessage(m, viewerUid) {
    const isDeleted = Boolean(m.deletedAtMs)
    // Derive verified receipt state across non-sender members
    let status = 'sent'
    let deliveredAt = null
    let readAt = null
    const conv = conversations.get(m.conversationId)
    if (conv) {
      for (const memberId of conv.members) {
        if (memberId === m.senderId) continue
        const rec = messageReceipts.get(`${m.id}|${memberId}`)
        if (!rec) continue
        if (rec.status === 'read') {
          status = 'read'
          readAt = new Date(rec.readAtMs).toISOString()
          deliveredAt = rec.deliveredAtMs ? new Date(rec.deliveredAtMs).toISOString() : readAt
        } else if (rec.status === 'delivered' && status !== 'read') {
          status = 'delivered'
          deliveredAt = rec.deliveredAtMs ? new Date(rec.deliveredAtMs).toISOString() : null
        }
      }
    }
    const sender = profiles.get(m.senderId)
    return {
      id: m.id,
      conversationId: m.conversationId,
      fromId: m.senderId,
      fromUid: m.senderId,
      fromUsername: sender?.deletedAtMs ? 'Deleted User' : (sender?.username || 'Player'),
      clientMsgId: m.senderId === viewerUid ? (m.clientMsgId || null) : null,
      body: isDeleted ? '' : m.body,
      deleted: isDeleted,
      status,
      deliveredAt,
      readAt,
      createdAt: new Date(m.createdAtMs).toISOString(),
      createdAtMs: m.createdAtMs,
    }
  }

  function getOrCreateConversationInternal(a, b) {
    const key = pairKey(a, b)
    const existingId = convIdByPair.get(key)
    if (existingId) return conversations.get(existingId)
    const now = nowFn()
    const conv = {
      id: crypto.randomUUID(),
      kind: 'dm',
      pairKey: key,
      members: [a, b].sort(),
      lastMessageId: null,
      lastMessageAtMs: 0,
      lastReadByUser: new Map(), // userId -> { msgId, atMs }
      createdAtMs: now,
    }
    conversations.set(conv.id, conv)
    convIdByPair.set(key, conv.id)
    return conv
  }

  function computeUnreadCount(conv, uid) {
    const lastRead = conv.lastReadByUser.get(uid)
    const cutoff = lastRead?.atMs || 0
    let count = 0
    for (const m of messages.values()) {
      if (m.conversationId !== conv.id || m.deletedAtMs || m.senderId === uid) continue
      if (m.createdAtMs > cutoff) count++
    }
    return count
  }

  function resolvePartyStatus(party, nowMs = nowFn()) {
    if (party.status === 'disbanded' || party.status === 'expired') return party.status
    if (party.expiresAtMs <= nowMs || party.members.length === 0) return 'expired'
    if (party.members.length >= party.maxMembers) return 'full'
    return party.status === 'recovering' ? 'recovering' : 'active'
  }

  function serializeParty(party, viewerUid, nowMs = nowFn()) {
    if (!party) return null
    const st = resolvePartyStatus(party, nowMs)
    if (st === 'disbanded' || st === 'expired') return null
    const members = party.members.map((mid) => {
      const u = profiles.get(mid)
      const pres = effectivePresence(mid, viewerUid, nowMs)
      return {
        uid: mid,
        id: mid,
        username: u?.deletedAtMs ? 'Deleted User' : (u?.username || 'Player'),
        displayName: u?.deletedAtMs ? 'Deleted User' : (u?.displayName || u?.username || 'Player'),
        mcUuid: u?.mcUuid || '',
        avatarUrl: u?.avatarUrl || null,
        role: mid === party.leaderUid ? 'leader' : 'member',
        online: pres.online,
        inGame: pres.inGame,
        presenceStatus: pres.status,
        joinedAt: new Date(party.joinedAtByUser.get(mid) || party.createdAtMs).toISOString(),
      }
    })
    return {
      id: party.id,
      partyId: party.id,
      leaderUid: party.leaderUid,
      maxMembers: party.maxMembers,
      status: st,
      serverIp: party.serverIp || '',
      expiresAt: new Date(party.expiresAtMs).toISOString(),
      members,
    }
  }

  function findActivePartyByMember(uid, nowMs = nowFn()) {
    for (const p of parties.values()) {
      const st = resolvePartyStatus(p, nowMs)
      if ((st === 'active' || st === 'full' || st === 'recovering') && p.members.includes(uid)) {
        return p
      }
    }
    return null
  }

  return {
    // Profiles
    getUser: async (id) => profiles.get(id) || null,
    getPublicProfile: async (targetUid, viewerUid) => toPublicProfile(targetUid, viewerUid),
    updateProfile: async (uid, patch) => {
      const p = profiles.get(uid)
      if (!p || p.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Account not found.')
      if (patch.displayName !== undefined) {
        const clean = sanitizePlainText(patch.displayName, MAX_DISPLAY_NAME_LEN)
        if (!clean) throw new SocialError(400, 'INVALID_INPUT', 'Display name cannot be empty.')
        p.displayName = clean
      }
      if (patch.bio !== undefined) p.bio = sanitizePlainText(patch.bio, MAX_BIO_LEN)
      if (patch.statusText !== undefined) p.statusText = sanitizePlainText(patch.statusText, MAX_STATUS_TEXT_LEN)
      if (patch.avatarUrl !== undefined) p.avatarUrl = sanitizeAvatarUrl(patch.avatarUrl)
      if (patch.privacySettings !== undefined && typeof patch.privacySettings === 'object' && patch.privacySettings !== null) {
        p.privacySettings = normalizePrivacySettings(patch.privacySettings, p.privacySettings)
      }
      p.lastActiveAtMs = nowFn()
      return toPublicProfile(uid, uid)
    },

    searchProfiles: async (viewerUid, rawQuery, { limit = 20, offset = 0 } = {}) => {
      const q = sanitizePlainText(rawQuery, 40).toLowerCase()
      if (q.length < 2) throw new SocialError(400, 'INVALID_INPUT', 'Search query must be at least 2 characters.')
      const safeLimit = Math.max(1, Math.min(25, Number(limit) || 20))
      const safeOffset = Math.max(0, Number(offset) || 0)
      const matches = []
      for (const p of profiles.values()) {
        if (p.deletedAtMs || p.id === viewerUid) continue
        if (isBlockedEitherWay(viewerUid, p.id)) continue
        if (p.privacySettings.profileVisibility === 'private') continue
        if (p.username.toLowerCase().includes(q) || (p.displayName || '').toLowerCase().includes(q)) {
          matches.push(toPublicProfile(p.id, viewerUid))
        }
      }
      matches.sort((a, b) => a.username.localeCompare(b.username))
      return {
        results: matches.slice(safeOffset, safeOffset + safeLimit),
        total: matches.length,
        hasMore: safeOffset + safeLimit < matches.length,
      }
    },

    // Blocks
    isBlocked: async (a, b) => isBlockedEitherWay(a, b),
    blockUser: async (blockerId, targetUid, reason = '') => {
      if (!targetUid || targetUid === blockerId) throw new SocialError(400, 'INVALID_INPUT', 'Cannot block yourself.')
      if (!profiles.has(targetUid)) throw new SocialError(404, 'USER_NOT_FOUND', 'User not found.')
      blockMap.set(`${blockerId}|${targetUid}`, {
        blockerId,
        blockedId: targetUid,
        reason: sanitizePlainText(reason, 120),
        createdAtMs: nowFn(),
      })
      // Remove friendship and cancel pending requests/party invites between them
      friendPairs.delete(pairKey(blockerId, targetUid))
      for (const req of friendRequests.values()) {
        if (req.status === 'pending' && ((req.fromUid === blockerId && req.toUid === targetUid) || (req.fromUid === targetUid && req.toUid === blockerId))) {
          req.status = 'canceled'
          req.updatedAtMs = nowFn()
        }
      }
      for (const inv of partyInvites.values()) {
        if (inv.status === 'pending' && ((inv.fromUid === blockerId && inv.toUid === targetUid) || (inv.fromUid === targetUid && inv.toUid === blockerId))) {
          inv.status = 'canceled'
        }
      }
      return { blocked: true, targetUid }
    },
    unblockUser: async (blockerId, targetUid) => {
      const removed = blockMap.delete(`${blockerId}|${targetUid}`)
      return { unblocked: removed, targetUid }
    },
    listBlocked: async (blockerId) => {
      const out = []
      for (const b of blockMap.values()) {
        if (b.blockerId !== blockerId) continue
        const target = profiles.get(b.blockedId)
        out.push({
          uid: b.blockedId,
          id: b.blockedId,
          username: target?.deletedAtMs ? 'Deleted User' : (target?.username || 'Player'),
          displayName: target?.deletedAtMs ? 'Deleted User' : (target?.displayName || 'Player'),
          reason: b.reason,
          blockedAt: new Date(b.createdAtMs).toISOString(),
        })
      }
      return out
    },

    // Friends & Friend Requests
    areFriends: async (a, b) => areFriends(a, b),
    findUserByRef: async (ref) => {
      const clean = String(ref || '').trim()
      if (!clean) return null
      if (profiles.has(clean)) return profiles.get(clean)
      const lower = clean.toLowerCase()
      for (const p of profiles.values()) {
        if (!p.deletedAtMs && p.username.toLowerCase() === lower) return p
      }
      return null
    },
    sendFriendRequest: async (fromUid, toUid) => {
      if (!fromUid || !toUid) throw new SocialError(400, 'INVALID_INPUT', 'Missing recipient.')
      if (fromUid === toUid) throw new SocialError(400, 'SELF_REQUEST', 'You cannot send a friend request to yourself.')
      const target = profiles.get(toUid)
      if (!target || target.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Player not found.')
      if (isBlockedEitherWay(fromUid, toUid)) throw new SocialError(403, 'USER_BLOCKED', 'Cannot send request to this user.')
      if (areFriends(fromUid, toUid)) throw new SocialError(409, 'ALREADY_FRIENDS', 'You are already friends.')
      if (target.privacySettings.friendRequests === 'nobody') {
        throw new SocialError(403, 'PRIVACY_RESTRICTED', 'This player is not accepting friend requests.')
      }
      const now = nowFn()
      for (const r of friendRequests.values()) {
        if (r.status === 'pending' && r.expiresAtMs <= now) r.status = 'expired'
        if (r.status === 'pending' && pairKey(r.fromUid, r.toUid) === pairKey(fromUid, toUid)) {
          throw new SocialError(409, 'DUPLICATE_REQUEST', 'A pending friend request already exists.')
        }
      }
      const from = profiles.get(fromUid)
      const req = {
        id: crypto.randomUUID(),
        fromUid,
        toUid,
        status: 'pending',
        createdAtMs: now,
        updatedAtMs: now,
        expiresAtMs: now + FRIEND_REQUEST_TTL_MS,
        respondedAtMs: null,
      }
      friendRequests.set(req.id, req)
      addNotification({
        recipientId: toUid,
        actorId: fromUid,
        kind: 'friend_request_received',
        entityId: req.id,
        title: 'Friend request',
        body: `${from?.username || 'Player'} sent you a friend request.`,
        dedupeKey: `fr:${req.id}`,
      })
      return {
        id: req.id,
        fromUid: req.fromUid,
        toUid: req.toUid,
        fromUsername: from?.username || 'Player',
        toUsername: target.username,
        status: req.status,
        createdAt: new Date(req.createdAtMs).toISOString(),
        expiresAt: new Date(req.expiresAtMs).toISOString(),
      }
    },
    respondFriendRequest: async (requestId, actorUid, action) => {
      if (action !== 'accept' && action !== 'reject') {
        throw new SocialError(400, 'INVALID_INPUT', 'Action must be accept or reject.')
      }
      const req = friendRequests.get(String(requestId || ''))
      if (!req) throw new SocialError(404, 'REQUEST_NOT_FOUND', 'Friend request not found.')
      if (req.toUid !== actorUid) throw new SocialError(403, 'FORBIDDEN', 'You cannot respond to this request.')
      const now = nowFn()
      if (req.status !== 'pending' || req.expiresAtMs <= now) {
        if (req.status === 'pending') req.status = 'expired'
        throw new SocialError(410, 'REQUEST_EXPIRED', 'Friend request is no longer pending.')
      }
      if (action === 'accept' && isBlockedEitherWay(req.fromUid, req.toUid)) {
        throw new SocialError(403, 'USER_BLOCKED', 'Cannot accept request from blocked user.')
      }
      req.status = action === 'accept' ? 'accepted' : 'rejected'
      req.respondedAtMs = now
      req.updatedAtMs = now
      if (action === 'accept') {
        friendPairs.add(pairKey(req.fromUid, req.toUid))
        const acceptor = profiles.get(actorUid)
        addNotification({
          recipientId: req.fromUid,
          actorId: actorUid,
          kind: 'friend_request_accepted',
          entityId: req.id,
          title: 'Friend added',
          body: `${acceptor?.username || 'Player'} accepted your friend request.`,
          dedupeKey: `fra:${req.id}`,
        })
      }
      return { id: req.id, fromUid: req.fromUid, toUid: req.toUid, status: req.status }
    },
    cancelFriendRequest: async (requestId, actorUid) => {
      const req = friendRequests.get(String(requestId || ''))
      if (!req) throw new SocialError(404, 'REQUEST_NOT_FOUND', 'Friend request not found.')
      if (req.fromUid !== actorUid) throw new SocialError(403, 'FORBIDDEN', 'Only the sender can cancel this request.')
      if (req.status !== 'pending') throw new SocialError(409, 'INVALID_STATE', 'Request is no longer pending.')
      req.status = 'canceled'
      req.updatedAtMs = nowFn()
      return { id: req.id, fromUid: req.fromUid, toUid: req.toUid, status: req.status }
    },
    removeFriend: async (uid, friendUid) => {
      const existed = friendPairs.delete(pairKey(uid, friendUid))
      return { removed: existed, friendUid }
    },
    listFriends: async (uid, { query = '', onlineOnly = false, limit = 50, offset = 0 } = {}) => {
      const q = sanitizePlainText(query, 40).toLowerCase()
      const items = []
      const now = nowFn()
      for (const pair of friendPairs) {
        const [a, b] = pair.split('|')
        const otherId = a === uid ? b : b === uid ? a : null
        if (!otherId || isBlockedEitherWay(uid, otherId)) continue
        const prof = toPublicProfile(otherId, uid, now)
        if (!prof || prof.deleted) continue
        if (q && !prof.username.toLowerCase().includes(q) && !(prof.displayName || '').toLowerCase().includes(q)) continue
        if (onlineOnly && !prof.online) continue
        const convId = convIdByPair.get(pairKey(uid, otherId))
        const conv = convId ? conversations.get(convId) : null
        items.push({ ...prof, unreadCount: conv ? computeUnreadCount(conv, uid) : 0 })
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
      const now = nowFn()
      const incoming = []
      const outgoing = []
      for (const r of friendRequests.values()) {
        if (r.status === 'pending' && r.expiresAtMs <= now) r.status = 'expired'
        if (r.status !== 'pending') continue
        if (r.toUid === uid && !isBlockedEitherWay(uid, r.fromUid)) {
          const from = profiles.get(r.fromUid)
          incoming.push({
            id: r.id,
            fromUid: r.fromUid,
            fromUsername: from?.username || 'Player',
            displayName: from?.displayName || from?.username || 'Player',
            mcUuid: from?.mcUuid || '',
            avatarUrl: from?.avatarUrl || null,
            status: r.status,
            createdAt: new Date(r.createdAtMs).toISOString(),
            expiresAt: new Date(r.expiresAtMs).toISOString(),
          })
        } else if (r.fromUid === uid) {
          const to = profiles.get(r.toUid)
          outgoing.push({
            id: r.id,
            toUid: r.toUid,
            toUsername: to?.username || 'Player',
            displayName: to?.displayName || to?.username || 'Player',
            mcUuid: to?.mcUuid || '',
            avatarUrl: to?.avatarUrl || null,
            status: r.status,
            createdAt: new Date(r.createdAtMs).toISOString(),
            expiresAt: new Date(r.expiresAtMs).toISOString(),
          })
        }
      }
      return { incoming, outgoing, pendingCount: incoming.length }
    },

    // Private Chat
    openConversation: async (uid, peerUid) => {
      if (!peerUid || peerUid === uid) throw new SocialError(400, 'INVALID_INPUT', 'Invalid conversation peer.')
      const peer = profiles.get(peerUid)
      if (!peer || peer.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Player not found.')
      if (isBlockedEitherWay(uid, peerUid)) throw new SocialError(403, 'USER_BLOCKED', 'Conversation blocked.')
      const conv = getOrCreateConversationInternal(uid, peerUid)
      return { id: conv.id, peerUid, members: [...conv.members], createdAt: new Date(conv.createdAtMs).toISOString() }
    },
    listConversations: async (uid) => {
      const out = []
      for (const conv of conversations.values()) {
        if (!conv.members.includes(uid)) continue
        const peerUid = conv.members.find((m) => m !== uid)
        if (!peerUid) continue
        const peer = profiles.get(peerUid)
        const lastMsg = conv.lastMessageId ? messages.get(conv.lastMessageId) : null
        out.push({
          id: conv.id,
          peerUid,
          peerUsername: peer?.deletedAtMs ? 'Deleted User' : (peer?.username || 'Player'),
          peerAvatarUrl: peer?.avatarUrl || null,
          lastMessage: lastMsg ? serializeMessage(lastMsg, uid) : null,
          unreadCount: computeUnreadCount(conv, uid),
          updatedAt: conv.lastMessageAtMs ? new Date(conv.lastMessageAtMs).toISOString() : new Date(conv.createdAtMs).toISOString(),
          blocked: isBlockedEitherWay(uid, peerUid),
        })
      }
      out.sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
      return out
    },
    sendMessage: async (fromUid, toUid, rawBody, clientMsgId = null) => {
      if (!toUid || toUid === fromUid) throw new SocialError(400, 'INVALID_INPUT', 'Invalid recipient.')
      const body = sanitizePlainText(rawBody, MAX_MESSAGE_LEN)
      if (!body) throw new SocialError(400, 'EMPTY_MESSAGE', 'Message cannot be empty.')
      const target = profiles.get(toUid)
      if (!target || target.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Recipient not found.')
      if (isBlockedEitherWay(fromUid, toUid)) throw new SocialError(403, 'USER_BLOCKED', 'You cannot message this user.')
      if (target.privacySettings.privateMessages === 'nobody') {
        throw new SocialError(403, 'PRIVACY_RESTRICTED', 'This player does not accept private messages.')
      }
      if (target.privacySettings.privateMessages === 'friends' && !areFriends(fromUid, toUid)) {
        throw new SocialError(403, 'NOT_FRIENDS', 'You must be friends to message this player.')
      }

      const cleanClientId = clientMsgId ? sanitizePlainText(clientMsgId, 64) : null
      if (cleanClientId) {
        const existingMsgId = msgBySenderClientId.get(`${fromUid}|${cleanClientId}`)
        if (existingMsgId) {
          const dup = messages.get(existingMsgId)
          if (dup) return { message: serializeMessage(dup, fromUid), duplicate: true }
        }
      }

      const conv = getOrCreateConversationInternal(fromUid, toUid)
      const now = nowFn()
      const msg = {
        id: crypto.randomUUID(),
        conversationId: conv.id,
        senderId: fromUid,
        clientMsgId: cleanClientId,
        body,
        deletedAtMs: null,
        createdAtMs: now,
      }
      messages.set(msg.id, msg)
      if (cleanClientId) msgBySenderClientId.set(`${fromUid}|${cleanClientId}`, msg.id)
      conv.lastMessageId = msg.id
      conv.lastMessageAtMs = now
      // Receipt starts strictly as 'sent' — NEVER claim 'delivered' on DB insert alone.
      messageReceipts.set(`${msg.id}|${toUid}`, { messageId: msg.id, userId: toUid, status: 'sent', deliveredAtMs: null, readAtMs: null })

      const sender = profiles.get(fromUid)
      addNotification({
        recipientId: toUid,
        actorId: fromUid,
        kind: 'message_created',
        entityId: conv.id,
        title: `Message from ${sender?.username || 'Player'}`,
        body: body.slice(0, 120),
        dedupeKey: `msg:${msg.id}`,
      })
      return { message: serializeMessage(msg, fromUid), duplicate: false, conversationId: conv.id }
    },
    getMessages: async (uid, { peerUid = '', conversationId = '', before = null, limit = 40 } = {}) => {
      let conv = conversationId ? conversations.get(conversationId) : null
      if (!conv && peerUid) {
        const cid = convIdByPair.get(pairKey(uid, peerUid))
        conv = cid ? conversations.get(cid) : null
      }
      if (!conv) {
        if (conversationId) throw new SocialError(404, 'CONVERSATION_NOT_FOUND', 'Conversation not found.')
        return { conversationId: null, messages: [], nextCursor: null, hasMore: false }
      }
      if (!conv.members.includes(uid)) {
        throw new SocialError(403, 'FORBIDDEN', 'You are not a member of this conversation.')
      }
      const safeLimit = Math.max(1, Math.min(100, Number(limit) || 40))
      let beforeTs = Number.POSITIVE_INFINITY
      let beforeId = null
      if (before) {
        const [tsPart, idPart] = String(before).split('|')
        const parsedTs = Number(tsPart)
        if (Number.isFinite(parsedTs)) {
          beforeTs = parsedTs
          beforeId = idPart || null
        }
      }
      const all = []
      for (const m of messages.values()) {
        if (m.conversationId !== conv.id) continue
        if (m.createdAtMs < beforeTs || (m.createdAtMs === beforeTs && beforeId && m.id < beforeId)) {
          all.push(m)
        }
      }
      all.sort((a, b) => b.createdAtMs - a.createdAtMs || b.id.localeCompare(a.id))
      const pageDesc = all.slice(0, safeLimit)
      const hasMore = all.length > safeLimit
      const nextCursor = hasMore && pageDesc.length > 0
        ? `${pageDesc[pageDesc.length - 1].createdAtMs}|${pageDesc[pageDesc.length - 1].id}`
        : null
      const pageAsc = pageDesc.reverse().map((m) => serializeMessage(m, uid))
      return { conversationId: conv.id, messages: pageAsc, nextCursor, hasMore }
    },
    markDelivered: async (uid, messageIds = []) => {
      const now = nowFn()
      const updated = []
      for (const mid of messageIds.slice(0, 100)) {
        const m = messages.get(mid)
        if (!m || m.senderId === uid) continue
        const conv = conversations.get(m.conversationId)
        if (!conv || !conv.members.includes(uid)) continue
        const key = `${mid}|${uid}`
        const rec = messageReceipts.get(key) || { messageId: mid, userId: uid, status: 'sent', deliveredAtMs: null, readAtMs: null }
        if (rec.status === 'sent') {
          rec.status = 'delivered'
          rec.deliveredAtMs = now
          messageReceipts.set(key, rec)
          updated.push({ messageId: mid, senderId: m.senderId, conversationId: conv.id })
        }
      }
      return updated
    },
    markRead: async (uid, { peerUid = '', conversationId = '' } = {}) => {
      let conv = conversationId ? conversations.get(conversationId) : null
      if (!conv && peerUid) {
        const cid = convIdByPair.get(pairKey(uid, peerUid))
        conv = cid ? conversations.get(cid) : null
      }
      if (!conv) return { conversationId: null, updatedMessageIds: [], peerUid }
      if (!conv.members.includes(uid)) throw new SocialError(403, 'FORBIDDEN', 'Not a conversation member.')
      const now = nowFn()
      let latestMs = conv.lastReadByUser.get(uid)?.atMs || 0
      let latestId = conv.lastReadByUser.get(uid)?.msgId || null
      const updatedMessageIds = []
      for (const m of messages.values()) {
        if (m.conversationId !== conv.id || m.senderId === uid) continue
        const key = `${m.id}|${uid}`
        const rec = messageReceipts.get(key) || { messageId: m.id, userId: uid, status: 'sent', deliveredAtMs: null, readAtMs: null }
        if (rec.status !== 'read') {
          rec.status = 'read'
          if (!rec.deliveredAtMs) rec.deliveredAtMs = now
          rec.readAtMs = now
          messageReceipts.set(key, rec)
          updatedMessageIds.push(m.id)
        }
        if (m.createdAtMs >= latestMs) {
          latestMs = m.createdAtMs
          latestId = m.id
        }
      }
      conv.lastReadByUser.set(uid, { msgId: latestId, atMs: Math.max(latestMs, now) })
      const otherPeer = conv.members.find((m) => m !== uid) || peerUid
      return { conversationId: conv.id, updatedMessageIds, peerUid: otherPeer, readAt: new Date(now).toISOString() }
    },
    deleteMessage: async (uid, messageId) => {
      const m = messages.get(String(messageId || ''))
      if (!m) throw new SocialError(404, 'MESSAGE_NOT_FOUND', 'Message not found.')
      if (m.senderId !== uid) throw new SocialError(403, 'FORBIDDEN', 'Only the sender can delete a message.')
      m.deletedAtMs = nowFn()
      return { deleted: true, messageId: m.id, conversationId: m.conversationId }
    },

    // Parties (Full Phase 8 state machine)
    getPartySnapshot: async (uid) => {
      const now = nowFn()
      const party = findActivePartyByMember(uid, now)
      const incoming = []
      const outgoing = []
      for (const inv of partyInvites.values()) {
        if (inv.status === 'pending' && inv.expiresAtMs <= now) inv.status = 'expired'
        if (inv.status !== 'pending') continue
        const pt = parties.get(inv.partyId)
        if (!pt || resolvePartyStatus(pt, now) === 'disbanded' || resolvePartyStatus(pt, now) === 'expired') continue
        if (inv.toUid === uid && !isBlockedEitherWay(uid, inv.fromUid)) {
          const from = profiles.get(inv.fromUid)
          incoming.push({
            id: inv.id,
            inviteId: inv.id,
            partyId: inv.partyId,
            fromUid: inv.fromUid,
            fromUsername: from?.username || 'Friend',
            mcUuid: from?.mcUuid || '',
            expiresAt: new Date(inv.expiresAtMs).toISOString(),
          })
        } else if (party && inv.partyId === party.id && inv.fromUid === uid) {
          const to = profiles.get(inv.toUid)
          outgoing.push({
            id: inv.id,
            inviteId: inv.id,
            partyId: inv.partyId,
            toUid: inv.toUid,
            toUsername: to?.username || 'Friend',
            expiresAt: new Date(inv.expiresAtMs).toISOString(),
          })
        }
      }
      return { party: serializeParty(party, uid, now), invites: incoming, outgoingInvites: outgoing }
    },
    createParty: async (leaderUid, maxMembers = MAX_PARTY_SIZE_DEFAULT) => {
      const existing = findActivePartyByMember(leaderUid)
      if (existing) return existing
      const safeMax = Math.max(2, Math.min(MAX_PARTY_SIZE_CAP, Number(maxMembers) || MAX_PARTY_SIZE_DEFAULT))
      const now = nowFn()
      const joinedAtByUser = new Map([[leaderUid, now]])
      const p = {
        id: crypto.randomUUID(),
        leaderUid,
        members: [leaderUid],
        joinedAtByUser,
        maxMembers: safeMax,
        status: 'active',
        serverIp: '',
        createdAtMs: now,
        expiresAtMs: now + PARTY_TTL_MS,
      }
      parties.set(p.id, p)
      return p
    },
    inviteToParty: async (fromUid, toUid) => {
      if (!toUid || toUid === fromUid) throw new SocialError(400, 'INVALID_INPUT', 'Invalid invite target.')
      const target = profiles.get(toUid)
      if (!target || target.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Player not found.')
      if (isBlockedEitherWay(fromUid, toUid)) throw new SocialError(403, 'USER_BLOCKED', 'Cannot invite blocked user.')
      if (!areFriends(fromUid, toUid)) throw new SocialError(403, 'NOT_FRIENDS', 'You can only invite friends to a party.')
      if (target.privacySettings.partyInvites === 'nobody') {
        throw new SocialError(403, 'PRIVACY_RESTRICTED', 'This player has party invites disabled.')
      }
      const now = nowFn()
      let party = findActivePartyByMember(fromUid, now)
      let created = false
      if (!party) {
        party = {
          id: crypto.randomUUID(),
          leaderUid: fromUid,
          members: [fromUid],
          joinedAtByUser: new Map([[fromUid, now]]),
          maxMembers: MAX_PARTY_SIZE_DEFAULT,
          status: 'active',
          serverIp: '',
          createdAtMs: now,
          expiresAtMs: now + PARTY_TTL_MS,
        }
        parties.set(party.id, party)
        created = true
      }
      if (party.leaderUid !== fromUid) throw new SocialError(403, 'FORBIDDEN', 'Only the party leader can invite players.')
      if (party.members.includes(toUid)) throw new SocialError(409, 'ALREADY_MEMBER', 'Player is already in your party.')
      if (party.members.length >= party.maxMembers) throw new SocialError(409, 'PARTY_FULL', `Party is full (max ${party.maxMembers}).`)
      for (const inv of partyInvites.values()) {
        if (inv.status === 'pending' && inv.expiresAtMs <= now) inv.status = 'expired'
        if (inv.partyId === party.id && inv.toUid === toUid && inv.status === 'pending') {
          throw new SocialError(409, 'DUPLICATE_REQUEST', 'Invitation already pending.')
        }
      }
      const inv = {
        id: crypto.randomUUID(),
        partyId: party.id,
        fromUid,
        toUid,
        status: 'pending',
        createdAtMs: now,
        expiresAtMs: now + PARTY_INVITE_TTL_MS,
      }
      partyInvites.set(inv.id, inv)
      const from = profiles.get(fromUid)
      addNotification({
        recipientId: toUid,
        actorId: fromUid,
        kind: 'party_invitation_received',
        entityId: inv.id,
        title: 'Party invite',
        body: `${from?.username || 'Friend'} invited you to a party.`,
        dedupeKey: `pi:${inv.id}`,
      })
      return { party, invite: inv, created }
    },
    cancelPartyInvite: async (actorUid, inviteId) => {
      const inv = partyInvites.get(String(inviteId || ''))
      if (!inv) throw new SocialError(404, 'INVITE_NOT_FOUND', 'Party invitation not found.')
      const party = parties.get(inv.partyId)
      if (inv.fromUid !== actorUid && party?.leaderUid !== actorUid) {
        throw new SocialError(403, 'FORBIDDEN', 'Only the sender or leader can cancel this invitation.')
      }
      if (inv.status !== 'pending') throw new SocialError(409, 'INVALID_STATE', 'Invitation is no longer pending.')
      inv.status = 'canceled'
      return { inv, party }
    },
    respondPartyInvite: async (actorUid, inviteId, action) => {
      if (action !== 'accept' && action !== 'decline') throw new SocialError(400, 'INVALID_INPUT', 'Invalid action.')
      const inv = partyInvites.get(String(inviteId || ''))
      const now = nowFn()
      if (!inv || inv.toUid !== actorUid) throw new SocialError(404, 'INVITE_NOT_FOUND', 'Party invitation not found.')
      if (inv.status !== 'pending' || inv.expiresAtMs <= now) {
        if (inv.status === 'pending') inv.status = 'expired'
        throw new SocialError(410, 'INVITE_EXPIRED', 'Party invitation expired.')
      }
      if (action === 'decline') {
        inv.status = 'declined'
        return { action, inv, party: parties.get(inv.partyId) || null }
      }
      const party = parties.get(inv.partyId)
      const st = party ? resolvePartyStatus(party, now) : 'expired'
      if (!party || st === 'disbanded' || st === 'expired') {
        throw new SocialError(410, 'PARTY_GONE', 'Party no longer exists.')
      }
      if (isBlockedEitherWay(actorUid, party.leaderUid) || isBlockedEitherWay(actorUid, inv.fromUid)) {
        throw new SocialError(403, 'USER_BLOCKED', 'Cannot join this party.')
      }
      if (party.members.length >= party.maxMembers && !party.members.includes(actorUid)) {
        throw new SocialError(409, 'PARTY_FULL', 'Party is full.')
      }
      // Leave any previous party deterministically first
      const prevParty = findActivePartyByMember(actorUid, now)
      if (prevParty && prevParty.id !== party.id) {
        prevParty.members = prevParty.members.filter((m) => m !== actorUid)
        if (prevParty.members.length === 0) prevParty.status = 'disbanded'
        else if (prevParty.leaderUid === actorUid) prevParty.leaderUid = prevParty.members[0]
      }
      if (!party.members.includes(actorUid)) {
        party.members.push(actorUid)
        party.joinedAtByUser.set(actorUid, now)
      }
      party.status = party.members.length >= party.maxMembers ? 'full' : 'active'
      inv.status = 'accepted'
      return { action, inv, party }
    },
    leaveParty: async (uid) => {
      const party = findActivePartyByMember(uid)
      if (!party) return { party: null, disbanded: false, oldLeader: null, newLeader: null, formerMembers: [] }
      const formerMembers = [...party.members]
      const oldLeader = party.leaderUid
      party.members = party.members.filter((m) => m !== uid)
      party.joinedAtByUser.delete(uid)
      if (party.members.length === 0) {
        party.status = 'disbanded'
        for (const inv of partyInvites.values()) {
          if (inv.partyId === party.id && inv.status === 'pending') inv.status = 'canceled'
        }
        return { party, disbanded: true, oldLeader, newLeader: null, formerMembers }
      }
      let newLeader = null
      if (party.leaderUid === uid) {
        // Deterministic succession: earliest joined remaining member
        party.members.sort((a, b) => (party.joinedAtByUser.get(a) || 0) - (party.joinedAtByUser.get(b) || 0) || a.localeCompare(b))
        party.leaderUid = party.members[0]
        newLeader = party.leaderUid
      }
      party.status = party.members.length >= party.maxMembers ? 'full' : 'active'
      return { party, disbanded: false, oldLeader, newLeader, formerMembers }
    },
    disbandParty: async (uid) => {
      const party = findActivePartyByMember(uid)
      if (!party || party.leaderUid !== uid) throw new SocialError(403, 'FORBIDDEN', 'Only the party leader can disband.')
      const formerMembers = [...party.members]
      party.status = 'disbanded'
      party.members = []
      for (const inv of partyInvites.values()) {
        if (inv.partyId === party.id && inv.status === 'pending') inv.status = 'canceled'
      }
      return { party, formerMembers }
    },
    kickPartyMember: async (uid, targetUid) => {
      const party = findActivePartyByMember(uid)
      if (!party || party.leaderUid !== uid) throw new SocialError(403, 'FORBIDDEN', 'Only the party leader can kick members.')
      if (!targetUid || targetUid === uid || !party.members.includes(targetUid)) {
        throw new SocialError(400, 'INVALID_MEMBER', 'Invalid party member.')
      }
      const formerMembers = [...party.members]
      party.members = party.members.filter((m) => m !== targetUid)
      party.joinedAtByUser.delete(targetUid)
      party.status = party.members.length >= party.maxMembers ? 'full' : 'active'
      return { party, kickedUid: targetUid, formerMembers }
    },
    promotePartyMember: async (uid, targetUid) => {
      const party = findActivePartyByMember(uid)
      if (!party || party.leaderUid !== uid) throw new SocialError(403, 'FORBIDDEN', 'Only the party leader can transfer leadership.')
      if (!targetUid || !party.members.includes(targetUid)) {
        throw new SocialError(400, 'INVALID_MEMBER', 'Target is not in your party.')
      }
      const oldLeader = party.leaderUid
      party.leaderUid = targetUid
      return { party, oldLeader, newLeader: targetUid }
    },
    cleanupStale: async (nowMs = nowFn()) => {
      let expiredFriendRequests = 0
      let expiredPartyInvites = 0
      let expiredParties = 0
      let offlinedPresence = 0
      for (const r of friendRequests.values()) {
        if (r.status === 'pending' && r.expiresAtMs <= nowMs) { r.status = 'expired'; expiredFriendRequests++ }
      }
      for (const inv of partyInvites.values()) {
        if (inv.status === 'pending' && inv.expiresAtMs <= nowMs) { inv.status = 'expired'; expiredPartyInvites++ }
      }
      for (const p of parties.values()) {
        if ((p.status === 'active' || p.status === 'full' || p.status === 'recovering') && (p.expiresAtMs <= nowMs || p.members.length === 0)) {
          p.status = 'expired'
          expiredParties++
        }
      }
      for (const devs of presenceByUser.values()) {
        for (const d of devs.values()) {
          if (d.status !== 'offline' && d.expiresAtMs <= nowMs) { d.status = 'offline'; offlinedPresence++ }
        }
      }
      return { expiredFriendRequests, expiredPartyInvites, expiredParties, offlinedPresence }
    },

    // Presence
    setPresence: async (uid, { deviceId = 'default', status = 'online', mcVersion = null, activity = '' } = {}) => {
      const p = profiles.get(uid)
      if (!p || p.deletedAtMs) throw new SocialError(404, 'USER_NOT_FOUND', 'Account not found.')
      const st = String(status || 'online').toLowerCase()
      if (!VALID_PRESENCE_STATUSES.has(st)) throw new SocialError(400, 'INVALID_INPUT', 'Invalid presence status.')
      const devId = sanitizePlainText(deviceId || 'default', 64) || 'default'
      const now = nowFn()
      let devs = presenceByUser.get(uid)
      if (!devs) {
        devs = new Map()
        presenceByUser.set(uid, devs)
      }
      devs.set(devId, {
        deviceId: devId,
        status: st,
        mcVersion: mcVersion ? sanitizePlainText(mcVersion, 32) : null,
        activity: sanitizePlainText(activity, 64),
        lastHeartbeatAtMs: now,
        expiresAtMs: st === 'offline' ? now : now + PRESENCE_TTL_MS,
      })
      p.lastActiveAtMs = now
      const viewers = []
      for (const pair of friendPairs) {
        const [a, b] = pair.split('|')
        const other = a === uid ? b : b === uid ? a : null
        if (other && !isBlockedEitherWay(uid, other) && p.privacySettings.showOnlineStatus) viewers.push(other)
      }
      return { presence: effectivePresence(uid, uid, now), notifyViewers: viewers }
    },
    getPresenceForViewer: async (viewerUid, targetUids = []) => {
      const out = {}
      const now = nowFn()
      for (const tid of targetUids.slice(0, 100)) {
        out[tid] = effectivePresence(tid, viewerUid, now)
      }
      return out
    },

    // Notifications
    listNotifications: async (uid, { unreadOnly = false, limit = 30 } = {}) => {
      const safeLimit = Math.max(1, Math.min(100, Number(limit) || 30))
      const all = []
      let unreadCount = 0
      for (const n of notifications.values()) {
        if (n.recipientId !== uid) continue
        if (!n.readAtMs) unreadCount++
        if (unreadOnly && n.readAtMs) continue
        all.push({
          id: n.id,
          kind: n.kind,
          actorId: n.actorId,
          entityId: n.entityId,
          title: n.title,
          body: n.body,
          read: Boolean(n.readAtMs),
          createdAt: new Date(n.createdAtMs).toISOString(),
        })
      }
      all.sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt))
      return { notifications: all.slice(0, safeLimit), unreadCount }
    },
    markNotificationsRead: async (uid, notificationIds = null) => {
      const now = nowFn()
      const filter = Array.isArray(notificationIds) && notificationIds.length > 0 ? new Set(notificationIds) : null
      let updated = 0
      for (const n of notifications.values()) {
        if (n.recipientId !== uid || n.readAtMs) continue
        if (filter && !filter.has(n.id)) continue
        n.readAtMs = now
        updated++
      }
      return { updated }
    },
  }
}

/**
 * Minimal server-only Supabase PostgREST helper (NEVER import from browser/Java client).
 * For the complete Phase 8.5 social store adapter, use createSupabaseSocialStore from
 * ./supabase-social-store.mjs. Fails closed if url or serviceRoleKey is missing.
 */
export function createSupabaseRestClient({ url, serviceRoleKey, fetchImpl = fetch } = {}) {
  if (!url || !serviceRoleKey) {
    throw new Error('Supabase server store requires SUPABASE_URL and server-only SUPABASE_SERVICE_ROLE_KEY.')
  }
  const base = url.replace(/\/+$/, '')
  return async function query(path, { method = 'GET', body = undefined, prefer = '' } = {}) {
    const headers = {
      apikey: serviceRoleKey,
      Authorization: `Bearer ${serviceRoleKey}`,
      'Content-Type': 'application/json',
    }
    if (prefer) headers.Prefer = prefer
    const res = await fetchImpl(`${base}/rest/v1/${path.replace(/^\/+/, '')}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(8000),
    })
    if (!res.ok) {
      throw new SocialError(res.status >= 500 ? 503 : res.status, 'DB_ERROR', 'Database request failed.')
    }
    const text = await res.text()
    return text ? JSON.parse(text) : null
  }
}
