import crypto from 'node:crypto'

export const MIN_SECRET_BYTES = 32
export const DEFAULT_TOKEN_TTL_SEC = 120
export const MAX_TOKEN_TTL_SEC = 120

/**
 * Signs a short-lived, single-use relay token matching relay-server/token.go byte-for-byte:
 *   "<base64url(json)>.<base64url(hmac_sha256)>"
 */
export function signRelayToken(secret, { sessionId, role, uid, maxConn = 0, maxBytesPerMin = 0, ttlSec = DEFAULT_TOKEN_TTL_SEC, nowSec = Math.floor(Date.now() / 1000) }) {
  const key = Buffer.from(String(secret || ''), 'utf8')
  if (key.length < MIN_SECRET_BYTES) {
    throw new Error(`RELAY_SIGNING_SECRET must be at least ${MIN_SECRET_BYTES} bytes`)
  }
  if (!sessionId || !uid || (role !== 'host' && role !== 'guest')) {
    throw new Error('Invalid relay token claims')
  }
  const safeTtl = Math.max(15, Math.min(MAX_TOKEN_TTL_SEC, Math.floor(ttlSec)))
  const claims = {
    jti: crypto.randomUUID(),
    sid: String(sessionId),
    role,
    uid: String(uid),
    exp: nowSec + safeTtl,
  }
  if (maxConn > 0) claims.maxConn = Math.floor(maxConn)
  if (maxBytesPerMin > 0) claims.maxBytesPerMin = Math.floor(maxBytesPerMin)

  const payload = Buffer.from(JSON.stringify(claims), 'utf8').toString('base64url')
  const sig = crypto.createHmac('sha256', key).update(payload).digest('base64url')
  return `${payload}.${sig}`
}
