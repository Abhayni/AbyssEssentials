import assert from 'node:assert/strict'

// Minimal localStorage polyfill for Node execution
const mem = new Map()
globalThis.localStorage = {
  getItem: (k) => (mem.has(k) ? mem.get(k) : null),
  setItem: (k, v) => mem.set(k, String(v)),
  removeItem: (k) => mem.delete(k),
}

const { portalClient, setPortalToken } = await import('../src/lib/abyssPortalClient.js')

const runLive = process.env.SKIP_LIVE !== '1'
if (runLive) {
  // 1) Live public health check against deployed Cloud Run portal
  const health = await portalClient.getWorldShareHealth()
  assert.equal(health.ok, true)
  assert.equal(health.mode, 'p2p-stun-only')
  assert.equal(health.relayAvailable, false)
  assert.equal(health.maxFreePlayers, 5)
  assert.equal(Array.isArray(health.stunServers), true)
  assert.equal(health.stunServers.length, 3)
  console.log('LIVE_HEALTH_OK:', health.service, health.version, health.mode)

  // 2) Live auth enforcement (expect HTTP 401 on invalid token, NOT 404)
  for (const [name, fn] of [
    ['getWorldShare', () => portalClient.getWorldShare()],
    ['getParty', () => portalClient.getParty()],
  ]) {
    setPortalToken('invalid_test_token')
    let caught = null
    try { await fn() } catch (e) { caught = e }
    assert.ok(caught, `${name} should reject invalid token`)
    assert.equal(caught.status, 401, `${name} expected 401, got ${caught.status}: ${caught.message}`)
    console.log(`LIVE_AUTH_401_OK: ${name}`)
  }
}

// 3) Exhaustive contract test for all 16 World Share + 8 Party methods
const calls = []
const realFetch = globalThis.fetch
globalThis.fetch = async (url, opts) => {
  calls.push({
    url: new URL(url),
    method: opts.method,
    auth: opts.headers?.Authorization,
    body: opts.body ? JSON.parse(opts.body) : undefined,
  })
  return new Response(JSON.stringify({ ok: true }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })
}

try {
  setPortalToken('abyss_lt_dummy_test')
  const expected = [
    ['POST', '/api/world-share/create', () => portalClient.createWorldShare({ worldName: 'MyWorld', mcVersion: '1.21.4', lanPort: 25565, privacy: 'friends-only', maxPlayers: 5 })],
    ['POST', '/api/world-share/heartbeat', () => portalClient.heartbeatWorldShare('ws_1')],
    ['POST', '/api/world-share/refresh-host-token', () => portalClient.refreshWorldHostToken('ws_1')],
    ['POST', '/api/world-share/invite', () => portalClient.inviteToWorld('ws_1', 'uid_f1')],
    ['POST', '/api/world-share/revoke', () => portalClient.revokeWorldInvite('ws_1', 'winv_1')],
    ['POST', '/api/world-share/pause', () => portalClient.pauseWorldJoins('ws_1', true)],
    ['POST', '/api/world-share/respond', () => portalClient.respondWorldInvite('winv_1', 'accept')],
    ['POST', '/api/world-share/join', () => portalClient.joinWorldInvite('winv_1')],
    ['POST', '/api/world-share/join', () => portalClient.joinWorldSession('ws_1')],
    ['GET', '/api/world-share/tickets', () => portalClient.getWorldTickets('ws_1')],
    ['POST', '/api/world-share/tickets/ack', () => portalClient.ackWorldTicket('ws_1', 'jti_1')],
    ['POST', '/api/world-share/kick', () => portalClient.kickWorldGuest('ws_1', 'uid_g1')],
    ['POST', '/api/world-share/stop', () => portalClient.stopWorldShare('ws_1')],
    ['POST', '/api/world-share/signal/candidates', () => portalClient.postSignalCandidates('ws_1', 'host', [{ id: 'c1', type: 'srflx', ip: '1.2.3.4', port: 50000, priority: 100 }])],
    ['GET', '/api/world-share/signal', () => portalClient.getSignal('ws_1')],
    ['POST', '/api/world-share/signal/state', () => portalClient.postSignalState('ws_1', 'connecting', 'p2p-stun-only')],
    ['GET', '/api/party', () => portalClient.getParty()],
    ['POST', '/api/party/create', () => portalClient.createParty()],
    ['POST', '/api/party/invite', () => portalClient.inviteToParty('uid_f1')],
    ['POST', '/api/party/respond', () => portalClient.respondPartyInvite('pinv_1', 'accept')],
    ['POST', '/api/party/leave', () => portalClient.leaveParty()],
    ['POST', '/api/party/disband', () => portalClient.disbandParty()],
    ['POST', '/api/party/kick', () => portalClient.kickPartyMember('uid_f1')],
    ['POST', '/api/party/promote', () => portalClient.promotePartyMember('uid_f1')],
  ]

  for (let i = 0; i < expected.length; i++) {
    const [method, pathname, run] = expected[i]
    await run()
    const got = calls[i]
    assert.equal(got.method, method, `${pathname} method mismatch`)
    assert.equal(got.url.pathname, pathname, `path mismatch at #${i}`)
    assert.equal(got.auth, 'Bearer abyss_lt_dummy_test', `${pathname} missing Bearer header`)
  }
  assert.equal(calls.find((c) => c.url.pathname === '/api/world-share/tickets').url.searchParams.get('sessionId'), 'ws_1')
  assert.equal(calls.find((c) => c.url.pathname === '/api/world-share/signal').url.searchParams.get('sessionId'), 'ws_1')
  assert.equal(calls.find((c) => c.url.pathname === '/api/world-share/join' && c.body?.sessionId).body.sessionId, 'ws_1')
  console.log(`CONTRACT_CHECKS_OK: ${expected.length}/${expected.length} World Share + Party API methods passed`)
} finally {
  globalThis.fetch = realFetch
}
