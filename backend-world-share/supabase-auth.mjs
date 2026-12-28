import crypto from 'node:crypto'

/**
 * Zero-dependency Supabase JWT authenticator for backend-world-share.
 *
 * Mode 1 (preferred, zero RTT): Local HS256 verification with SUPABASE_JWT_SECRET.
 * Mode 2 (fallback): Live verification via GET ${SUPABASE_URL}/auth/v1/user with SUPABASE_ANON_KEY.
 * Always fails closed (returns null) on missing, malformed, tampered, or expired tokens.
 */
export function verifySupabaseJwtHs256(token, jwtSecret, nowSec = Math.floor(Date.now() / 1000)) {
  if (!token || !jwtSecret || jwtSecret.length < 16) return null
  const parts = String(token).split('.')
  if (parts.length !== 3) return null
  const [headerB64, payloadB64, sigB64] = parts
  try {
    const header = JSON.parse(Buffer.from(headerB64, 'base64url').toString('utf8'))
    if (header.alg !== 'HS256') return null
    const expected = crypto.createHmac('sha256', jwtSecret).update(`${headerB64}.${payloadB64}`).digest()
    const got = Buffer.from(sigB64, 'base64url')
    if (expected.length !== got.length || !crypto.timingSafeEqual(expected, got)) return null
    const claims = JSON.parse(Buffer.from(payloadB64, 'base64url').toString('utf8'))
    if (!claims || typeof claims.sub !== 'string' || !claims.sub.trim()) return null
    if (typeof claims.exp !== 'number' || claims.exp <= nowSec) return null
    if (typeof claims.nbf === 'number' && claims.nbf > nowSec + 30) return null
    if (claims.role && claims.role !== 'authenticated') return null
    return {
      id: claims.sub,
      email: typeof claims.email === 'string' ? claims.email : '',
      username: typeof claims.user_metadata?.username === 'string' ? claims.user_metadata.username : '',
      mcUuid: typeof claims.user_metadata?.mc_uuid === 'string' ? claims.user_metadata.mc_uuid : '',
    }
  } catch {
    return null
  }
}

export function extractBearerToken(req) {
  const auth = String(req?.headers?.authorization || '')
  if (auth.toLowerCase().startsWith('bearer ')) {
    const tok = auth.slice(7).trim()
    return tok.length <= 8192 ? tok : ''
  }
  return ''
}

export function createSupabaseAuthResolver({
  supabaseUrl = process.env.SUPABASE_URL || '',
  anonKey = process.env.SUPABASE_ANON_KEY || '',
  jwtSecret = process.env.SUPABASE_JWT_SECRET || '',
  store = null,
  fetchImpl = fetch,
} = {}) {
  const baseUrl = supabaseUrl.replace(/\/+$/, '')

  return async function resolveUser(req) {
    const token = extractBearerToken(req)
    if (!token) return null

    let identity = null
    if (jwtSecret.length >= 16) {
      identity = verifySupabaseJwtHs256(token, jwtSecret)
    } else if (baseUrl && anonKey) {
      try {
        const res = await fetchImpl(`${baseUrl}/auth/v1/user`, {
          headers: {
            Authorization: `Bearer ${token}`,
            apikey: anonKey,
          },
          signal: AbortSignal.timeout(4000),
        })
        if (!res.ok) return null
        const u = await res.json()
        if (!u?.id) return null
        identity = {
          id: String(u.id),
          email: String(u.email || ''),
          username: String(u.user_metadata?.username || ''),
          mcUuid: String(u.user_metadata?.mc_uuid || ''),
        }
      } catch {
        return null
      }
    } else {
      return null // Fail closed
    }

    if (!identity) return null
    if (store?.getUser) {
      try {
        const profile = await store.getUser(identity.id)
        if (profile) {
          return {
            id: profile.id,
            username: profile.username || identity.username || 'Player',
            mcUuid: profile.mcUuid || identity.mcUuid || '',
          }
        }
      } catch {
        // Fall through to JWT identity only if store read fails temporarily.
      }
    }
    return {
      id: identity.id,
      username: identity.username || 'Player',
      mcUuid: identity.mcUuid || '',
    }
  }
}
