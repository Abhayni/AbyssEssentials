/**
 * Ready-to-integrate TypeScript client contract for millida/launcher (Tauri 2 + React)
 * or any Abyss-compatible desktop/Android launcher wrapper.
 * Talks exclusively to HTTPS Abyss World-Share & Party endpoints + SSE event stream.
 * NEVER handles raw Minecraft TCP gameplay packets in JS/HTTP or Supabase REST.
 */
export interface RelayDescriptor {
  host: string
  hostPort?: number
  guestPort: number
  useTls: boolean
  hostToken?: string
  guestToken?: string
}

export interface WorldGuest {
  uid: string
  username: string
  mcUuid: string
  state: 'joining' | 'connected' | 'left' | 'kicked'
}

export interface WorldSession {
  id: string
  worldName: string
  mcVersion: string
  gameMode: 'survival' | 'creative' | 'adventure' | 'spectator'
  privacy: 'invite-only' | 'friends-only' | 'public-friends'
  maxPlayers: number
  joinsPaused: boolean
  status: 'starting' | 'active' | 'paused' | 'stopped' | 'expired'
  expiresAt: string
  guests: WorldGuest[]
}

export interface WorldInvite {
  id: string
  inviteId: string
  sessionId: string
  fromUid: string
  fromUsername: string
  mcUuid: string
  worldName: string
  maxPlayers: number
  privacy: string
  expiresAt: string
}

export interface AbyssWorldShareClientOptions {
  portalUrl: string
  getAccessToken: () => Promise<string | null>
  fetchImpl?: typeof fetch
}

export function createAbyssWorldShareClient({
  portalUrl,
  getAccessToken,
  fetchImpl = fetch,
}: AbyssWorldShareClientOptions) {
  const base = portalUrl.replace(/\/+$/, '')

  async function request<T>(path: string, method: 'GET' | 'POST' = 'GET', body?: unknown): Promise<T> {
    const token = await getAccessToken()
    if (!token) throw new Error('Abyss account sign-in required.')
    const res = await fetchImpl(`${base}${path}`, {
      method,
      headers: {
        Authorization: `Bearer ${token}`,
        Accept: 'application/json',
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    })
    const data = await res.json().catch(() => ({}))
    if (!res.ok) throw new Error(data?.error || `Request failed (${res.status})`)
    return data as T
  }

  return {
    health: () => fetchImpl(`${base}/api/world-share/health`).then((r) => r.json()),
    getState: () => request<{ session: WorldSession | null; invites: WorldInvite[]; friendWorlds: Array<Partial<WorldSession> & { sessionId: string; hostUid: string; hostUsername: string; mcUuid: string }> }>('/api/world-share'),
    createWorldShare: (payload: {
      worldName: string
      mcVersion: string
      gameMode?: string
      allowCheats?: boolean
      privacy?: string
      maxPlayers?: number
    }) => request<{ session: WorldSession; invites: WorldInvite[]; relay: RelayDescriptor }>('/api/world-share/create', 'POST', payload),
    heartbeat: (sessionId: string) => request<{ ok: boolean }>('/api/world-share/heartbeat', 'POST', { sessionId }),
    refreshHostToken: (sessionId: string) => request<{ ok: boolean; relay: RelayDescriptor }>('/api/world-share/refresh-host-token', 'POST', { sessionId }),
    inviteFriend: (sessionId: string, friendUid: string) => request('/api/world-share/invite', 'POST', { sessionId, friendUid }),
    revokeInvite: (sessionId: string, inviteId: string) => request('/api/world-share/revoke', 'POST', { sessionId, inviteId }),
    pauseJoins: (sessionId: string, paused: boolean) => request('/api/world-share/pause', 'POST', { sessionId, paused }),
    respondInvite: (inviteId: string, action: 'accept' | 'decline') => request('/api/world-share/respond', 'POST', { inviteId, action }),
    joinWorld: (inviteId: string) =>
      request<{ ok: boolean; sessionId: string; worldName: string; hostName: string; relay: RelayDescriptor }>('/api/world-share/join', 'POST', { inviteId }),
    joinFriendWorld: (sessionId: string) =>
      request<{ ok: boolean; sessionId: string; worldName: string; hostName: string; relay: RelayDescriptor }>('/api/world-share/join', 'POST', { sessionId }),
    kickGuest: (sessionId: string, guestUid: string) => request('/api/world-share/kick', 'POST', { sessionId, guestUid }),
    listHostTickets: (sessionId: string) =>
      request<{ ok: boolean; sessionId: string; tickets: Array<{ ticketJti: string; ticketSig: string; guestUid: string; guestName: string; sessionKeyB64: string; expiresAt: string }> }>(
        `/api/world-share/tickets?sessionId=${encodeURIComponent(sessionId)}`,
      ),
    ackHostTicket: (sessionId: string, ticketJti: string) =>
      request<{ ok: boolean; acked: boolean }>('/api/world-share/tickets/ack', 'POST', { sessionId, ticketJti }),
    stopSession: (sessionId: string) => request('/api/world-share/stop', 'POST', { sessionId }),
    getParty: () => request('/api/party'),
    createParty: () => request('/api/party/create', 'POST', {}),
    inviteParty: (friendUid: string) => request('/api/party/invite', 'POST', { friendUid }),
    respondParty: (inviteId: string, action: 'accept' | 'decline') => request('/api/party/respond', 'POST', { inviteId, action }),
    leaveParty: () => request('/api/party/leave', 'POST', {}),
    disbandParty: () => request('/api/party/disband', 'POST', {}),
    /** @deprecated Standalone backend-world-share/ only; live Direct P2P uses Supabase Realtime Broadcast (abyss-p2p:<sessionId>). */
    publishCandidates: (sessionId: string, candidates: Array<{ id?: string; type: string; ip: string; port: number; priority?: number; expiresAtMs?: number }>) =>
      request<{ ok: boolean; accepted: number }>('/api/world-share/signal/candidates', 'POST', { sessionId, candidates }),
    /** @deprecated Standalone backend-world-share/ only; live Direct P2P uses Supabase Realtime Broadcast (abyss-p2p:<sessionId>). */
    fetchPeerCandidates: (sessionId: string) =>
      request<{ ok: boolean; sessionId: string; peers: Record<string, Array<{ id: string; type: string; ip: string; port: number; priority: number; expiresAtMs: number }>> }>(
        `/api/world-share/signal?sessionId=${encodeURIComponent(sessionId)}`,
      ),
    /** @deprecated Standalone backend-world-share/ only; live Direct P2P uses Supabase Realtime Broadcast (abyss-p2p:<sessionId>). */
    reportConnectionState: (sessionId: string, state: string, mode: string) =>
      request<{ ok: boolean }>('/api/world-share/signal/state', 'POST', { sessionId, state, mode }),
    eventsUrl: `${base}/api/world-share/events`,
  }
}
