/**
 * Authenticated, user-scoped Server-Sent Events (SSE) realtime hub for Abyss Essentials Phase 8.
 *
 * Guarantees:
 * - Strict per-user routing: subscribers ONLY receive events explicitly addressed to their UID.
 * - Monotonic numeric event IDs with bounded ring buffer for Last-Event-ID replay on reconnect.
 * - Keepalive heartbeats and clean unsubscribe on socket close.
 */
export const REALTIME_EVENTS = Object.freeze([
  'friend_request_received',
  'friend_request_updated',
  'friendship_created',
  'friendship_removed',
  'user_presence_changed',
  'message_created',
  'message_read',
  'conversation_updated',
  'party_created',
  'party_invitation_received',
  'party_member_joined',
  'party_member_left',
  'party_member_removed',
  'party_leader_changed',
  'party_disbanded',
  'world_invite_received',
  'world_invite_revoked',
  'world_session_updated',
  'world_guest_removed',
  'world_session_created',
  'world_session_terminated',
  'world_settings_updated',
])

const VALID_EVENT_SET = new Set(REALTIME_EVENTS)

export function createRealtimeHub({ maxHistoryPerUser = 128, maxUsers = 10_000, heartbeatMs = 20_000 } = {}) {
  let seq = 0
  /** @type {Map<string, Set<{ write: (chunk: string) => void, close: () => void }>>} */
  const subscribers = new Map()
  /** @type {Map<string, Array<{ id: number, type: string, data: object, ts: number }>>} */
  const history = new Map()
  const timers = new Set()

  function formatSse(evt) {
    return `id: ${evt.id}\nevent: ${evt.type}\ndata: ${JSON.stringify(evt)}\n\n`
  }

  function recordEvent(uid, evt) {
    let list = history.get(uid)
    if (!list) {
      if (history.size >= maxUsers) {
        const oldestKey = history.keys().next().value
        if (oldestKey !== undefined) history.delete(oldestKey)
      }
      list = []
      history.set(uid, list)
    } else {
      history.delete(uid)
      history.set(uid, list)
    }
    list.push(evt)
    if (list.length > maxHistoryPerUser) {
      list.splice(0, list.length - maxHistoryPerUser)
    }
  }

  /** Publishes an event ONLY to the specified recipient UIDs (deduplicated). */
  function publish(recipientUids, type, payload = {}, nowMs = Date.now()) {
    if (!VALID_EVENT_SET.has(type)) {
      throw new Error(`Unsupported realtime event type: ${type}`)
    }
    const targets = new Set(Array.isArray(recipientUids) ? recipientUids.filter(Boolean) : [recipientUids].filter(Boolean))
    if (targets.size === 0) return null
    const evt = {
      id: ++seq,
      type,
      ts: nowMs,
      data: payload,
    }
    const frame = formatSse(evt)
    for (const uid of targets) {
      recordEvent(uid, evt)
      const subs = subscribers.get(uid)
      if (!subs) continue
      for (const sub of [...subs]) {
        try {
          sub.write(frame)
        } catch {
          subs.delete(sub)
        }
      }
    }
    return evt
  }

  /** Returns missed events for `uid` with id > lastEventId (strictly user-scoped). */
  function replaySince(uid, lastEventId) {
    if (lastEventId === '' || lastEventId === null || lastEventId === undefined) return []
    const id = Number(lastEventId)
    if (!Number.isFinite(id) || id < 0) return []
    const list = history.get(uid)
    if (!list || list.length === 0) return []
    return list.filter((e) => e.id > id)
  }

  /** Mounts an authenticated SSE stream onto a Node http.ServerResponse. */
  function attachSse(req, res, uid, lastEventIdHeader = '') {
    res.writeHead(200, {
      'Content-Type': 'text/event-stream; charset=utf-8',
      'Cache-Control': 'no-cache, no-transform',
      Connection: 'keep-alive',
      'X-Accel-Buffering': 'no',
    })
    res.write(`: connected uid=${encodeURIComponent(uid)}\n\n`)

    const sub = {
      write: (chunk) => {
        if (!res.writableEnded) res.write(chunk)
      },
      close: () => {
        if (!res.writableEnded) res.end()
      },
    }
    let set = subscribers.get(uid)
    if (!set) {
      set = new Set()
      subscribers.set(uid, set)
    }
    set.add(sub)

    const rawLastId = lastEventIdHeader || req.headers?.['last-event-id'] || ''
    if (rawLastId !== '') {
      const missed = replaySince(uid, rawLastId)
      for (const evt of missed) {
        sub.write(formatSse(evt))
      }
    }

    const ping = setInterval(() => {
      try {
        sub.write(`: ping ${Date.now()}\n\n`)
      } catch {
        cleanup()
      }
    }, heartbeatMs)
    if (typeof ping.unref === 'function') ping.unref()
    timers.add(ping)

    let cleaned = false
    function cleanup() {
      if (cleaned) return
      cleaned = true
      clearInterval(ping)
      timers.delete(ping)
      const current = subscribers.get(uid)
      if (current) {
        current.delete(sub)
        if (current.size === 0) subscribers.delete(uid)
      }
    }

    req.on?.('close', cleanup)
    res.on?.('close', cleanup)
    return cleanup
  }

  function closeAll() {
    for (const t of timers) clearInterval(t)
    timers.clear()
    for (const subs of subscribers.values()) {
      for (const sub of subs) sub.close()
    }
    subscribers.clear()
  }

  return {
    publish,
    replaySince,
    attachSse,
    closeAll,
    subscriberCount: (uid) => (uid ? (subscribers.get(uid)?.size || 0) : [...subscribers.values()].reduce((a, s) => a + s.size, 0)),
    latestEventId: () => seq,
  }
}
