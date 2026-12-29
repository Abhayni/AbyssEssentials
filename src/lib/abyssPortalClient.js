// Live client for Abyss Accounts Portal (https://abyss-launcher.cloud.run)
// Authenticates with the player's Abyss ID (ABY-XXXX-XXXX) or Username + Launcher Password
// set in Website -> Settings -> Launcher Login ID & Password.

export const DEFAULT_PORTAL_URL = 'https://abyss-launcher.cloud.run'
const TOKEN_KEY = 'abyss.portalToken.v1'

export function getPortalToken() {
  try { return localStorage.getItem(TOKEN_KEY) || null } catch { return null }
}

export function setPortalToken(tok) {
  try {
    if (tok) localStorage.setItem(TOKEN_KEY, tok)
    else localStorage.removeItem(TOKEN_KEY)
  } catch {}
}

async function portalReq(path, { method = 'GET', body, token = getPortalToken(), authRequired = true } = {}) {
  let portalUrl
  try {
    portalUrl = new URL(`${DEFAULT_PORTAL_URL}${path}`)
    if (portalUrl.protocol !== 'https:' || portalUrl.username || portalUrl.password || portalUrl.origin !== DEFAULT_PORTAL_URL) {
      throw new Error('Portal URL is not trusted.')
    }
  } catch {
    throw new Error('A valid HTTPS portal URL is required.')
  }
  const headers = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (authRequired) {
    if (!token) throw new Error('Please sign in with your Abyss ID & Password first.')
    headers.Authorization = `Bearer ${token}`
  }
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 10_000)
  let res
  let text
  try {
    res = await fetch(portalUrl.toString(), {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    })
    text = await res.text()
  } catch (cause) {
    if (cause?.name === 'AbortError') throw new Error('Portal request timed out. Check your connection and try again.')
    throw new Error('Abyss Portal is offline or unreachable.')
  } finally {
    clearTimeout(timer)
  }
  let data = {}
  if (text.trim()) {
    try { data = JSON.parse(text) } catch {
      throw new Error(res.ok ? 'Abyss Portal returned invalid JSON.' : `Portal request failed (HTTP ${res.status}) with an invalid response.`)
    }
  }
  if (!res.ok) {
    if (res.status === 401) setPortalToken(null)
    const err = new Error(res.status === 401 ? 'Your Abyss session expired. Sign in again.' : (data.error || `Portal request failed (HTTP ${res.status})`))
    err.status = res.status
    throw err
  }
  return data
}

export const portalClient = {
  url: DEFAULT_PORTAL_URL,
  login: (identifier, password, client = 'Abyss Launcher PC v2.1') =>
    portalReq('/api/launcher/login', { method: 'POST', body: { identifier, password, client }, authRequired: false }),
  logout: () => portalReq('/api/launcher/logout', { method: 'POST', body: {} }),
  bootstrap: () => portalReq('/api/launcher/bootstrap'),
  setPresence: (status, extra = {}) => portalReq('/api/presence', { method: 'POST', body: { status, ...extra } }),
  buyCosmetic: (cosmeticId) => portalReq('/api/cosmetics/buy', { method: 'POST', body: { cosmeticId } }),
  equipCosmetic: (slot, cosmeticId) => portalReq('/api/cosmetics/equip', { method: 'POST', body: { slot, cosmeticId } }),
  toggleFavorite: (cosmeticId) => portalReq('/api/cosmetics/favorite', { method: 'POST', body: { cosmeticId } }),
  searchPlayers: (q) => portalReq(`/api/friends/search?q=${encodeURIComponent(q)}`),
  sendFriendRequest: (ref) => portalReq('/api/friends/request', { method: 'POST', body: { ref } }),
  respondFriendRequest: (requestId, action) => portalReq('/api/friends/respond', { method: 'POST', body: { requestId, action } }),
  removeFriend: (friendUid) => portalReq('/api/friends/remove', { method: 'POST', body: { friendUid } }),
  getMessages: (peerUid) => portalReq(`/api/launcher/messages?peerUid=${encodeURIComponent(peerUid)}`),
  sendMessage: (toUid, body) => portalReq('/api/messages/send', { method: 'POST', body: { toUid, body } }),
  markMessagesRead: (peerUid) => portalReq('/api/messages/read', { method: 'POST', body: { peerUid } }),
  markNotificationsRead: () => portalReq('/api/notifications/read', { method: 'POST', body: {} }),
  getWorldShareHealth: () => portalReq('/api/world-share/health', { authRequired: false }),
  getWorldShare: () => portalReq('/api/world-share'),
  createWorldShare: (payload) => portalReq('/api/world-share/create', { method: 'POST', body: payload }),
  heartbeatWorldShare: (sessionId) => portalReq('/api/world-share/heartbeat', { method: 'POST', body: { sessionId } }),
  inviteToWorld: (sessionId, friendUid) => portalReq('/api/world-share/invite', { method: 'POST', body: { sessionId, friendUid } }),
  revokeWorldInvite: (sessionId, inviteId) => portalReq('/api/world-share/revoke', { method: 'POST', body: { sessionId, inviteId } }),
  refreshWorldHostToken: (sessionId) => portalReq('/api/world-share/refresh-host-token', { method: 'POST', body: { sessionId } }),
  joinWorldInvite: (inviteId) => portalReq('/api/world-share/join', { method: 'POST', body: { inviteId } }),
  joinWorldSession: (sessionId) => portalReq('/api/world-share/join', { method: 'POST', body: { sessionId } }),
  respondWorldInvite: (inviteId, action) => portalReq('/api/world-share/respond', { method: 'POST', body: { inviteId, action } }),
  pauseWorldJoins: (sessionId, paused) => portalReq('/api/world-share/pause', { method: 'POST', body: { sessionId, paused } }),
  kickWorldGuest: (sessionId, guestUid) => portalReq('/api/world-share/kick', { method: 'POST', body: { sessionId, guestUid } }),
  stopWorldShare: (sessionId) => portalReq('/api/world-share/stop', { method: 'POST', body: { sessionId } }),
  // Free Direct P2P + STUN tickets & signaling (matches https://abyss-launcher.cloud.run)
  getWorldTickets: (sessionId) => portalReq(`/api/world-share/tickets?sessionId=${encodeURIComponent(sessionId)}`),
  ackWorldTicket: (sessionId, ticketJti) => portalReq('/api/world-share/tickets/ack', { method: 'POST', body: { sessionId, ticketJti } }),
  postSignalCandidates: (sessionId, role, candidates) =>
    portalReq('/api/world-share/signal/candidates', { method: 'POST', body: { sessionId, role, candidates } }),
  getSignal: (sessionId) => portalReq(`/api/world-share/signal?sessionId=${encodeURIComponent(sessionId)}`),
  postSignalState: (sessionId, state, mode = 'p2p-stun-only') =>
    portalReq('/api/world-share/signal/state', { method: 'POST', body: { sessionId, state, mode } }),
  // Legacy / relay-server extended endpoints
  allocateRelay: (sessionId, region) => portalReq('/api/world-share/allocate-relay', { method: 'POST', body: { sessionId, region } }),
  registerWorldHost: (sessionId) => portalReq('/api/world-share/register-host', { method: 'POST', body: { sessionId } }),
  registerWorldGuest: (sessionId, state = 'connected') => portalReq('/api/world-share/register-guest', { method: 'POST', body: { sessionId, state } }),
  updateWorldSettings: (payload) => portalReq('/api/world-share/settings', { method: 'POST', body: payload }),
  invitePartyToWorld: (sessionId) => portalReq('/api/world-share/invite-party', { method: 'POST', body: { sessionId } }),
  getWorldInvitations: () => portalReq('/api/world-share/invitations'),
  getWorldMembers: (sessionId) => portalReq(`/api/world-share/members${sessionId ? `?sessionId=${encodeURIComponent(sessionId)}` : ''}`),
  revokeAllWorldInvites: (sessionId) => portalReq('/api/world-share/revoke-all', { method: 'POST', body: { sessionId } }),
  requestWorldJoinAuth: (inviteId, inviteSecret) => portalReq('/api/world-share/join-auth', { method: 'POST', body: { inviteId, inviteSecret, protocolVersion: 1 } }),
  // Party API (matches https://abyss-launcher.cloud.run)
  getParty: () => portalReq('/api/party'),
  createParty: () => portalReq('/api/party/create', { method: 'POST', body: {} }),
  inviteToParty: (friendUid) => portalReq('/api/party/invite', { method: 'POST', body: { friendUid } }),
  respondPartyInvite: (inviteId, action) => portalReq('/api/party/respond', { method: 'POST', body: { inviteId, action } }),
  leaveParty: () => portalReq('/api/party/leave', { method: 'POST', body: {} }),
  disbandParty: () => portalReq('/api/party/disband', { method: 'POST', body: {} }),
  kickPartyMember: (memberUid) => portalReq('/api/party/kick', { method: 'POST', body: { memberUid } }),
  promotePartyMember: (memberUid) => portalReq('/api/party/promote', { method: 'POST', body: { memberUid } }),
}
