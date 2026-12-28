import crypto from 'node:crypto'

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

function b64urlDecode(str) {
  const padded = String(str).replace(/-/g, '+').replace(/_/g, '/')
  const padLen = (4 - (padded.length % 4)) % 4
  return Buffer.from(padded + '='.repeat(padLen), 'base64')
}

function b64urlEncode(buf) {
  return Buffer.from(buf).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

/**
 * Signs an HS256 JWT (for automated tests and local PostgREST integration only).
 */
export function signHs256Jwt(payload, secret) {
  if (!secret || Buffer.byteLength(secret, 'utf8') < 32) {
    throw new Error('JWT secret must be at least 32 bytes.')
  }
  const header = b64urlEncode(JSON.stringify({ alg: 'HS256', typ: 'JWT' }))
  const body = b64urlEncode(JSON.stringify(payload))
  const sig = b64urlEncode(crypto.createHmac('sha256', secret).update(`${header}.${body}`).digest())
  return `${header}.${body}.${sig}`
}

/**
 * Strictly verifies an HS256 Supabase JWT without external dependencies.
 * Rejects alg=none, wrong alg, invalid signatures, expired/nbf tokens, and non-UUID sub claims.
 */
export function verifyHs256Jwt(token, secret, { audience = '', issuer = '', nowSec = Math.floor(Date.now() / 1000) } = {}) {
  if (!secret || Buffer.byteLength(secret, 'utf8') < 32) {
    return { ok: false, code: 'JWT_CONFIG_ERROR', error: 'Server JWT secret misconfigured.' }
  }
  if (typeof token !== 'string' || token.length < 16 || token.length > 4096) {
    return { ok: false, code: 'INVALID_TOKEN', error: 'Malformed token.' }
  }
  const parts = token.split('.')
  if (parts.length !== 3) {
    return { ok: false, code: 'INVALID_TOKEN', error: 'Malformed token format.' }
  }
  const [headerB64, payloadB64, sigB64] = parts
  let header
  let claims
  try {
    header = JSON.parse(b64urlDecode(headerB64).toString('utf8'))
    claims = JSON.parse(b64urlDecode(payloadB64).toString('utf8'))
  } catch {
    return { ok: false, code: 'INVALID_TOKEN', error: 'Token decoding failed.' }
  }
  if (!header || typeof header !== 'object' || Array.isArray(header) || header.alg !== 'HS256') {
    return { ok: false, code: 'INVALID_ALG', error: 'Unsupported token algorithm.' }
  }
  if (!claims || typeof claims !== 'object' || Array.isArray(claims)) {
    return { ok: false, code: 'INVALID_TOKEN', error: 'Malformed token claims.' }
  }
  const expected = crypto.createHmac('sha256', secret).update(`${headerB64}.${payloadB64}`).digest()
  let provided
  try {
    provided = b64urlDecode(sigB64)
  } catch {
    return { ok: false, code: 'INVALID_SIGNATURE', error: 'Invalid token signature.' }
  }
  if (provided.length !== expected.length || !crypto.timingSafeEqual(provided, expected)) {
    return { ok: false, code: 'INVALID_SIGNATURE', error: 'Invalid token signature.' }
  }
  if (typeof claims.exp !== 'number' || !Number.isFinite(claims.exp)) {
    return { ok: false, code: 'TOKEN_EXPIRED', error: 'Session token missing valid expiration.' }
  }
  if (claims.exp <= nowSec) {
    return { ok: false, code: 'TOKEN_EXPIRED', error: 'Session token expired.' }
  }
  if (typeof claims.nbf === 'number' && Number.isFinite(claims.nbf) && claims.nbf > nowSec) {
    return { ok: false, code: 'TOKEN_NOT_ACTIVE', error: 'Session token not yet valid.' }
  }
  if (audience) {
    const audOk = claims.aud === audience || (Array.isArray(claims.aud) && claims.aud.includes(audience))
    if (!audOk) {
      return { ok: false, code: 'INVALID_AUDIENCE', error: 'Invalid token audience.' }
    }
  }
  if (issuer && claims.iss !== issuer) {
    return { ok: false, code: 'INVALID_ISSUER', error: 'Invalid token issuer.' }
  }
  if (!claims.sub || !UUID_RE.test(String(claims.sub))) {
    return { ok: false, code: 'INVALID_SUB', error: 'Token missing valid user UUID.' }
  }
  return { ok: true, claims }
}

/**
 * Extracts Bearer token from Authorization header ONLY (never from body/query/custom user-id headers).
 */
export function extractBearerToken(req) {
  const raw = req?.headers?.authorization || req?.headers?.Authorization || ''
  if (typeof raw !== 'string') return ''
  const match = /^Bearer\s+([^\s]+)$/i.exec(raw.trim())
  return match ? match[1] : ''
}

/**
 * Returns a resolveUser(req) function backed by strict HS256 JWT verification
 * and profile lookup from the database store. Never trusts client-provided user IDs.
 */
export function createJwtUserResolver({ jwtSecret, store, audience = '', issuer = '' } = {}) {
  if (!jwtSecret || Buffer.byteLength(jwtSecret, 'utf8') < 32) {
    throw new Error('SUPABASE_JWT_SECRET (>= 32 bytes) is required for JWT verification.')
  }
  return async function resolveUser(req) {
    const token = extractBearerToken(req)
    if (!token) return null
    const verified = verifyHs256Jwt(token, jwtSecret, { audience, issuer })
    if (!verified.ok) return null
    const uid = String(verified.claims.sub)
    if (store && typeof store.getUser === 'function') {
      const profile = await store.getUser(uid)
      if (!profile || profile.deletedAtMs) return null
      return { id: profile.id, username: profile.username, mcUuid: profile.mcUuid || '' }
    }
    return { id: uid, username: verified.claims.user_metadata?.username || 'Player', mcUuid: '' }
  }
}

/**
 * Resolves explicit storage mode from environment variables:
 *   - staging / production: SUPABASE REQUIRED (throws loudly if missing; never falls back to memory)
 *   - test / development:   memory allowed unless SUPABASE_* variables are fully provided
 */
export function resolveStorageMode(env = process.env) {
  const appEnv = String(env.APP_ENV || '').toLowerCase()
  const nodeEnv = String(env.NODE_ENV || '').toLowerCase()
  const requiresSupabase = appEnv === 'production' || appEnv === 'staging' || nodeEnv === 'production' || nodeEnv === 'staging'
  const effectiveMode = requiresSupabase
    ? (appEnv === 'production' || nodeEnv === 'production' ? 'production' : 'staging')
    : (appEnv || nodeEnv || 'development')
  const authMode = String(env.SUPABASE_AUTH_MODE || 'hs256').toLowerCase()
  if (authMode !== 'hs256' && authMode !== 'remote') {
    throw new Error(`Unsupported SUPABASE_AUTH_MODE "${authMode}". Must be "hs256" or "remote".`)
  }
  const hasUrl = Boolean(env.SUPABASE_URL)
  const hasSvcKey = Boolean(env.SUPABASE_SERVICE_ROLE_KEY)
  const hasAuth = authMode === 'remote' ? Boolean(env.SUPABASE_ANON_KEY) : Boolean(env.SUPABASE_JWT_SECRET)
  if (requiresSupabase) {
    if (!hasUrl || !hasSvcKey || !hasAuth) {
      throw new Error(
        `Refusing to start in ${effectiveMode} without SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, and ` +
        `${authMode === 'remote' ? 'SUPABASE_ANON_KEY' : 'SUPABASE_JWT_SECRET'}. ` +
        'Silent fallback to in-memory storage is forbidden.'
      )
    }
    return 'supabase'
  }
  return (hasUrl && hasSvcKey && hasAuth) ? 'supabase' : 'memory'
}

/**
 * Guards production & staging startup so the backend NEVER silently falls back to in-memory storage.
 */
export function assertProductionStoreConfig(env = process.env) {
  return resolveStorageMode(env)
}

/**
 * Alternative resolver for hosted Supabase projects using asymmetric RS256/ES256 signing keys.
 * Delegates cryptographic JWT verification to Supabase Auth GET /auth/v1/user with strict timeout.
 */
export function createRemoteSupabaseUserResolver({
  supabaseUrl,
  anonKey,
  store,
  timeoutMs = 5000,
  fetchImpl = fetch,
} = {}) {
  if (!supabaseUrl || !anonKey) {
    throw new Error('SUPABASE_URL and SUPABASE_ANON_KEY are required for remote auth mode.')
  }
  const base = supabaseUrl.replace(/\/+$/, '')
  return async function resolveUser(req) {
    const token = extractBearerToken(req)
    if (!token) return null
    let res
    try {
      res = await fetchImpl(`${base}/auth/v1/user`, {
        method: 'GET',
        headers: { apikey: anonKey, Authorization: `Bearer ${token}` },
        signal: AbortSignal.timeout(timeoutMs),
      })
    } catch {
      return null
    }
    if (!res.ok) return null
    const user = await res.json().catch(() => null)
    if (!user || !user.id || !UUID_RE.test(String(user.id))) return null
    if (store && typeof store.getUser === 'function') {
      const profile = await store.getUser(String(user.id))
      if (!profile || profile.deletedAtMs) return null
      return { id: profile.id, username: profile.username, mcUuid: profile.mcUuid || '' }
    }
    return { id: String(user.id), username: user.user_metadata?.username || 'Player', mcUuid: '' }
  }
}
