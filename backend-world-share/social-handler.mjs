import { SocialError } from './social-store.mjs'
import { createRealtimeHub } from './realtime.mjs'

const RATE_WINDOW_MS = 60_000
const MAX_BODY_BYTES = 64 * 1024

/**
 * Phase 8 complete Social HTTP + SSE handler:
 *   Profiles:      GET /api/profile/me, POST /api/profile/update, GET /api/profile/:uid
 *   Search:        GET /api/friends/search?q=&limit=&offset=
 *   Blocks:        GET /api/blocks, POST /api/blocks/add, POST /api/blocks/remove
 *   Friends:       GET /api/friends, GET /api/friends/requests, POST /api/friends/request,
 *                  POST /api/friends/respond, POST /api/friends/cancel, POST /api/friends/remove
 *   Chat:          GET /api/conversations, POST /api/conversations/open,
 *                  GET /api/launcher/messages, GET /api/messages/history,
 *                  POST /api/messages/send, POST /api/messages/delivered,
 *                  POST /api/messages/read, POST /api/messages/delete
 *   Parties:       GET /api/party, POST /api/party/create, POST /api/party/invite,
 *                  POST /api/party/invite/cancel, POST /api/party/respond,
 *                  POST /api/party/leave, POST /api/party/disband,
 *                  POST /api/party/kick, POST /api/party/promote, POST /api/party/cleanup
 *   Presence:      POST /api/presence, POST /api/presence/offline, GET /api/presence?uids=
 *   Notifications: GET /api/notifications, POST /api/notifications/read
 *   Realtime SSE:  GET /api/realtime/stream
 */
export function createSocialHandler({
  store,
  resolveUser, // async (req) => ({ id, username, mcUuid }) | null
  realtimeHub = createRealtimeHub(),
  rateLimits = {},
} = {}) {
  const limits = {
    searchPerMin: rateLimits.searchPerMin ?? 20,
    friendReqPerMin: rateLimits.friendReqPerMin ?? 12,
    messagePerMin: rateLimits.messagePerMin ?? 30,
    partyInvitePerMin: rateLimits.partyInvitePerMin ?? 12,
    presencePerMin: rateLimits.presencePerMin ?? 10,
    profileUpdatePerMin: rateLimits.profileUpdatePerMin ?? 10,
  }
  const buckets = new Map()

  function checkRate(key, limit, nowMs = Date.now()) {
    if (buckets.size > 5000) {
      for (const [k, v] of buckets) {
        while (v.length > 0 && nowMs - v[0] > RATE_WINDOW_MS) v.shift()
        if (v.length === 0) buckets.delete(k)
      }
    }
    let arr = buckets.get(key)
    if (!arr) {
      arr = []
      buckets.set(key, arr)
    }
    while (arr.length > 0 && nowMs - arr[0] > RATE_WINDOW_MS) arr.shift()
    if (arr.length >= limit) return false
    arr.push(nowMs)
    return true
  }

  function sendJson(res, status, data, extraHeaders = {}) {
    res.writeHead(status, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
      ...extraHeaders,
    })
    res.end(JSON.stringify(data))
  }

  function sendError(res, err) {
    if (err instanceof SocialError) {
      sendJson(res, err.status, { code: err.code, error: err.message })
      return
    }
    if (err?.code === 'BODY_TOO_LARGE') {
      sendJson(res, 413, { code: 'PAYLOAD_TOO_LARGE', error: 'Request payload exceeds 64 KB limit.' })
      return
    }
    if (err instanceof SyntaxError) {
      sendJson(res, 400, { code: 'INVALID_JSON', error: 'Malformed JSON body.' })
      return
    }
    sendJson(res, 500, { code: 'INTERNAL_ERROR', error: 'Request could not be completed.' })
  }

  async function readJson(req) {
    if (req.body && typeof req.body === 'object') return req.body
    const chunks = []
    let total = 0
    for await (const chunk of req) {
      total += chunk.length
      if (total > MAX_BODY_BYTES) {
        const err = new Error('Body too large')
        err.code = 'BODY_TOO_LARGE'
        throw err
      }
      chunks.push(chunk)
    }
    const raw = Buffer.concat(chunks).toString('utf8').trim()
    return raw ? JSON.parse(raw) : {}
  }

  const SOCIAL_PREFIXES = [
    '/api/profile', '/api/blocks', '/api/friends', '/api/conversations',
    '/api/messages', '/api/launcher/messages', '/api/party',
    '/api/presence', '/api/notifications', '/api/realtime',
  ]

  function ownsPath(p) {
    return SOCIAL_PREFIXES.some((pref) => p === pref || p.startsWith(`${pref}/`))
  }

  async function handle(req, res) {
    const url = new URL(req.url || '/', 'http://localhost')
    const p = url.pathname.replace(/\/+$/, '') || '/'
    if (!ownsPath(p)) return false

    // Fail-closed authentication: NEVER trust client-supplied user IDs.
    let me = null
    try {
      me = await resolveUser(req)
    } catch {
      me = null
    }
    if (!me || !me.id) {
      sendJson(res, 401, { code: 'AUTH_REQUIRED', error: 'Authentication required.' })
      return true
    }

    try {
      const body = req.method === 'POST' || req.method === 'PATCH' || req.method === 'PUT'
        ? await readJson(req) : {}

      // ─── Realtime SSE ────────────────────────────────────────────────
      if (p === '/api/realtime/stream' && req.method === 'GET') {
        const lastId = url.searchParams.get('lastEventId') || req.headers?.['last-event-id'] || ''
        realtimeHub.attachSse(req, res, me.id, lastId)
        return true
      }

      // ─── Profile ─────────────────────────────────────────────────────
      if (p === '/api/profile/me' && req.method === 'GET') {
        const profile = await store.getPublicProfile(me.id, me.id)
        if (!profile) { sendJson(res, 404, { code: 'USER_NOT_FOUND', error: 'Account not found.' }); return true }
        sendJson(res, 200, { profile })
        return true
      }
      if (p === '/api/profile/update' && req.method === 'POST') {
        if (!checkRate(`prof:${me.id}`, limits.profileUpdatePerMin)) {
          sendJson(res, 429, { code: 'RATE_LIMITED', error: 'Too many profile updates.' }, { 'Retry-After': '10' })
          return true
        }
        const profile = await store.updateProfile(me.id, body)
        sendJson(res, 200, { profile })
        return true
      }
      if (p.startsWith('/api/profile/') && req.method === 'GET') {
        const targetUid = decodeURIComponent(p.slice('/api/profile/'.length))
        const profile = await store.getPublicProfile(targetUid, me.id)
        if (!profile) { sendJson(res, 404, { code: 'USER_NOT_FOUND', error: 'Profile unavailable.' }); return true }
        sendJson(res, 200, { profile })
        return true
      }

      // ─── Blocks ──────────────────────────────────────────────────────
      if (p === '/api/blocks' && req.method === 'GET') {
        sendJson(res, 200, { blocked: await store.listBlocked(me.id) })
        return true
      }
      if (p === '/api/blocks/add' && req.method === 'POST') {
        const targetUid = String(body.targetUid || body.userId || '').trim()
        const result = await store.blockUser(me.id, targetUid, body.reason || '')
        realtimeHub.publish([me.id, targetUid], 'friendship_removed', { uid: me.id, peerUid: targetUid, reason: 'blocked' })
        sendJson(res, 200, result)
        return true
      }
      if (p === '/api/blocks/remove' && req.method === 'POST') {
        const targetUid = String(body.targetUid || body.userId || '').trim()
        const result = await store.unblockUser(me.id, targetUid)
        sendJson(res, 200, result)
        return true
      }

      // ─── Friends & Search ────────────────────────────────────────────
      if (p === '/api/friends/search' && req.method === 'GET') {
        if (!checkRate(`search:${me.id}`, limits.searchPerMin)) {
          sendJson(res, 429, { code: 'RATE_LIMITED', error: 'Search rate limit reached.' }, { 'Retry-After': '10' })
          return true
        }
        const q = url.searchParams.get('q') || ''
        const limit = Number(url.searchParams.get('limit') || 20)
        const offset = Number(url.searchParams.get('offset') || 0)
        sendJson(res, 200, await store.searchProfiles(me.id, q, { limit, offset }))
        return true
      }
      if (p === '/api/friends' && req.method === 'GET') {
        const query = url.searchParams.get('q') || ''
        const onlineOnly = url.searchParams.get('online') === 'true'
        const limit = Number(url.searchParams.get('limit') || 50)
        const offset = Number(url.searchParams.get('offset') || 0)
        sendJson(res, 200, await store.listFriends(me.id, { query, onlineOnly, limit, offset }))
        return true
      }
      if (p === '/api/friends/requests' && req.method === 'GET') {
        sendJson(res, 200, await store.listFriendRequests(me.id))
        return true
      }
      if (p === '/api/friends/request' && req.method === 'POST') {
        if (!checkRate(`freq:${me.id}`, limits.friendReqPerMin)) {
          sendJson(res, 429, { code: 'RATE_LIMITED', error: 'Too many friend requests. Please wait.' }, { 'Retry-After': '10' })
          return true
        }
        const ref = String(body.ref || body.toUid || '').trim()
        const target = await store.findUserByRef(ref)
        if (!target) { sendJson(res, 404, { code: 'USER_NOT_FOUND', error: 'Player not found.' }); return true }
        const request = await store.sendFriendRequest(me.id, target.id)
        realtimeHub.publish([target.id], 'friend_request_received', { request })
        realtimeHub.publish([me.id], 'friend_request_updated', { request })
        sendJson(res, 201, { request })
        return true
      }
      if (p === '/api/friends/respond' && req.method === 'POST') {
        const requestId = String(body.requestId || body.id || '').trim()
        const action = String(body.action || '').trim()
        const updated = await store.respondFriendRequest(requestId, me.id, action)
        realtimeHub.publish([updated.fromUid, updated.toUid], 'friend_request_updated', { request: updated })
        if (updated.status === 'accepted') {
          realtimeHub.publish([updated.fromUid, updated.toUid], 'friendship_created', { userA: updated.fromUid, userB: updated.toUid })
        }
        sendJson(res, 200, { request: updated })
        return true
      }
      if (p === '/api/friends/cancel' && req.method === 'POST') {
        const requestId = String(body.requestId || body.id || '').trim()
        const updated = await store.cancelFriendRequest(requestId, me.id)
        realtimeHub.publish([updated.fromUid, updated.toUid], 'friend_request_updated', { request: updated })
        sendJson(res, 200, { request: updated })
        return true
      }
      if (p === '/api/friends/remove' && req.method === 'POST') {
        const friendUid = String(body.friendUid || '').trim()
        const result = await store.removeFriend(me.id, friendUid)
        if (result.removed) {
          realtimeHub.publish([me.id, friendUid], 'friendship_removed', { userA: me.id, userB: friendUid })
        }
        sendJson(res, 200, result)
        return true
      }

      // ─── Chat / Conversations / Messages ─────────────────────────────
      if (p === '/api/conversations' && req.method === 'GET') {
        sendJson(res, 200, { conversations: await store.listConversations(me.id) })
        return true
      }
      if (p === '/api/conversations/open' && req.method === 'POST') {
        const peerUid = String(body.peerUid || '').trim()
        const conv = await store.openConversation(me.id, peerUid)
        sendJson(res, 200, { conversation: conv })
        return true
      }
      if ((p === '/api/launcher/messages' || p === '/api/messages/history') && req.method === 'GET') {
        const peerUid = url.searchParams.get('peerUid') || ''
        const conversationId = url.searchParams.get('conversationId') || ''
        const before = url.searchParams.get('before') || null
        const limit = Number(url.searchParams.get('limit') || 40)
        sendJson(res, 200, await store.getMessages(me.id, { peerUid, conversationId, before, limit }))
        return true
      }
      if (p === '/api/messages/send' && req.method === 'POST') {
        if (!checkRate(`msg:${me.id}`, limits.messagePerMin)) {
          sendJson(res, 429, { code: 'RATE_LIMITED', error: 'Message rate limit reached.' }, { 'Retry-After': '5' })
          return true
        }
        const toUid = String(body.toUid || body.peerUid || '').trim()
        const resMsg = await store.sendMessage(me.id, toUid, body.body, body.clientMsgId || null)
        if (!resMsg.duplicate) {
          realtimeHub.publish([me.id, toUid], 'message_created', { message: resMsg.message })
          realtimeHub.publish([me.id, toUid], 'conversation_updated', { conversationId: resMsg.message.conversationId, lastMessageAt: resMsg.message.createdAt })
        }
        sendJson(res, resMsg.duplicate ? 200 : 201, resMsg)
        return true
      }
      if (p === '/api/messages/delivered' && req.method === 'POST') {
        const ids = Array.isArray(body.messageIds) ? body.messageIds.map(String) : []
        const updated = await store.markDelivered(me.id, ids)
        for (const item of updated) {
          realtimeHub.publish([item.senderId], 'message_read', {
            conversationId: item.conversationId,
            messageId: item.messageId,
            status: 'delivered',
            byUid: me.id,
          })
        }
        sendJson(res, 200, { updated: updated.length })
        return true
      }
      if (p === '/api/messages/read' && req.method === 'POST') {
        const result = await store.markRead(me.id, {
          peerUid: String(body.peerUid || '').trim(),
          conversationId: String(body.conversationId || '').trim(),
        })
        if (result.updatedMessageIds.length > 0 && result.peerUid) {
          realtimeHub.publish([result.peerUid, me.id], 'message_read', {
            conversationId: result.conversationId,
            messageIds: result.updatedMessageIds,
            status: 'read',
            byUid: me.id,
            readAt: result.readAt,
          })
        }
        sendJson(res, 200, result)
        return true
      }
      if (p === '/api/messages/delete' && req.method === 'POST') {
        const result = await store.deleteMessage(me.id, body.messageId)
        sendJson(res, 200, result)
        return true
      }

      // ─── Parties ─────────────────────────────────────────────────────
      if (p === '/api/party' && req.method === 'GET') {
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/create' && req.method === 'POST') {
        const party = await store.createParty(me.id, body.maxMembers)
        realtimeHub.publish([me.id], 'party_created', { partyId: party.id, leaderUid: party.leaderUid })
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/invite' && req.method === 'POST') {
        if (!checkRate(`pinv:${me.id}`, limits.partyInvitePerMin)) {
          sendJson(res, 429, { code: 'RATE_LIMITED', error: 'Party invite rate limit reached.' }, { 'Retry-After': '10' })
          return true
        }
        const friendUid = String(body.friendUid || '').trim()
        const { party, invite, created } = await store.inviteToParty(me.id, friendUid)
        if (created) realtimeHub.publish([me.id], 'party_created', { partyId: party.id, leaderUid: party.leaderUid })
        realtimeHub.publish([friendUid], 'party_invitation_received', {
          inviteId: invite.id,
          partyId: party.id,
          fromUid: me.id,
          fromUsername: me.username || 'Friend',
          expiresAt: new Date(invite.expiresAtMs).toISOString(),
        })
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/invite/cancel' && req.method === 'POST') {
        await store.cancelPartyInvite(me.id, body.inviteId)
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/respond' && req.method === 'POST') {
        const action = String(body.action || '').trim()
        const result = await store.respondPartyInvite(me.id, body.inviteId, action)
        if (action === 'accept' && result.party) {
          realtimeHub.publish(result.party.members, 'party_member_joined', {
            partyId: result.party.id,
            userId: me.id,
            username: me.username || 'Player',
          })
        }
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/leave' && req.method === 'POST') {
        const resLeave = await store.leaveParty(me.id)
        if (resLeave.disbanded) {
          realtimeHub.publish(resLeave.formerMembers, 'party_disbanded', { partyId: resLeave.party?.id })
        } else if (resLeave.party) {
          realtimeHub.publish(resLeave.formerMembers, 'party_member_left', { partyId: resLeave.party.id, userId: me.id })
          if (resLeave.newLeader) {
            realtimeHub.publish(resLeave.party.members, 'party_leader_changed', { partyId: resLeave.party.id, newLeaderUid: resLeave.newLeader })
          }
        }
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/disband' && req.method === 'POST') {
        const resDisband = await store.disbandParty(me.id)
        realtimeHub.publish(resDisband.formerMembers, 'party_disbanded', { partyId: resDisband.party.id })
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/kick' && req.method === 'POST') {
        const resKick = await store.kickPartyMember(me.id, String(body.memberUid || '').trim())
        realtimeHub.publish(resKick.formerMembers, 'party_member_removed', { partyId: resKick.party.id, userId: resKick.kickedUid })
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/promote' && req.method === 'POST') {
        const resProm = await store.promotePartyMember(me.id, String(body.memberUid || '').trim())
        realtimeHub.publish(resProm.party.members, 'party_leader_changed', {
          partyId: resProm.party.id,
          oldLeaderUid: resProm.oldLeader,
          newLeaderUid: resProm.newLeader,
        })
        sendJson(res, 200, await store.getPartySnapshot(me.id))
        return true
      }
      if (p === '/api/party/cleanup' && req.method === 'POST') {
        sendJson(res, 200, await store.cleanupStale())
        return true
      }

      // ─── Presence ────────────────────────────────────────────────────
      if (p === '/api/presence' && req.method === 'POST') {
        if (!checkRate(`pres:${me.id}`, limits.presencePerMin)) {
          sendJson(res, 429, { code: 'RATE_LIMITED', error: 'Presence update rate limit reached.' }, { 'Retry-After': '10' })
          return true
        }
        const { presence, notifyViewers } = await store.setPresence(me.id, {
          deviceId: body.deviceId || 'default',
          status: body.status || 'online',
          mcVersion: body.mcVersion || null,
          activity: body.activity || '',
        })
        if (notifyViewers.length > 0) {
          realtimeHub.publish(notifyViewers, 'user_presence_changed', { uid: me.id, presence })
        }
        sendJson(res, 200, { presence })
        return true
      }
      if (p === '/api/presence/offline' && req.method === 'POST') {
        const { presence, notifyViewers } = await store.setPresence(me.id, {
          deviceId: body.deviceId || 'default',
          status: 'offline',
        })
        if (notifyViewers.length > 0) {
          realtimeHub.publish(notifyViewers, 'user_presence_changed', { uid: me.id, presence })
        }
        sendJson(res, 200, { presence })
        return true
      }
      if (p === '/api/presence' && req.method === 'GET') {
        const uids = (url.searchParams.get('uids') || '').split(',').map((s) => s.trim()).filter(Boolean)
        sendJson(res, 200, { presence: await store.getPresenceForViewer(me.id, uids) })
        return true
      }

      // ─── Notifications ───────────────────────────────────────────────
      if (p === '/api/notifications' && req.method === 'GET') {
        const unreadOnly = url.searchParams.get('unread') === 'true'
        const limit = Number(url.searchParams.get('limit') || 30)
        sendJson(res, 200, await store.listNotifications(me.id, { unreadOnly, limit }))
        return true
      }
      if (p === '/api/notifications/read' && req.method === 'POST') {
        const ids = Array.isArray(body.ids) ? body.ids.map(String) : null
        sendJson(res, 200, await store.markNotificationsRead(me.id, ids))
        return true
      }

      sendJson(res, 404, { code: 'NOT_FOUND', error: 'Unknown social endpoint.' })
      return true
    } catch (err) {
      sendError(res, err)
      return true
    }
  }

  handle.realtimeHub = realtimeHub
  return handle
}
