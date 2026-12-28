const fs = require('fs')
const net = require('net')
const path = require('path')

const DEFAULT_PORTAL_URL = 'https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api'
const MAX_TOKEN_LEN = 8192

function parseHttpsUrl(value) {
  let url
  try { url = new URL(String(value || '').trim()) } catch { throw new Error('A valid HTTPS URL is required.') }
  if (url.protocol !== 'https:' || !url.hostname || url.username || url.password) {
    throw new Error('Only HTTPS URLs without embedded credentials are allowed.')
  }
  if (url.search || url.hash) {
    throw new Error('Portal URL must not include query strings or fragments.')
  }
  const hostname = url.hostname.replace(/^\[|\]$/g, '').toLowerCase()
  if (hostname === 'localhost' || hostname.endsWith('.localhost') || hostname.endsWith('.local')) {
    throw new Error('Local network URLs are not allowed.')
  }
  if (net.isIP(hostname) === 4) {
    const [a, b] = hostname.split('.').map(Number)
    if (a === 0 || a === 10 || a === 127 || a >= 224 || (a === 169 && b === 254) ||
        (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 100 && b >= 64 && b <= 127)) {
      throw new Error('Private or reserved IP URLs are not allowed.')
    }
  }
  if (net.isIP(hostname) === 6 && (hostname === '::' || hostname === '::1' || /^(fc|fd|fe[89ab])/i.test(hostname))) {
    throw new Error('Private or reserved IP URLs are not allowed.')
  }
  return url
}

function normalizePortalBaseUrl(value) {
  const raw = String(value || '').trim()
  if (!raw || raw.includes('\r') || raw.includes('\n') || raw.includes('\\') || raw.includes('..')) {
    throw new Error('A valid HTTPS portal URL is required.')
  }
  const url = parseHttpsUrl(raw)
  const cleanPath = url.pathname.replace(/\/+$/, '')
  return {
    origin: url.origin,
    pathname: cleanPath,
    normalized: `${url.origin}${cleanPath}`,
  }
}

function clearEssentialsSession(filePath) {
  if (!filePath) return false
  try {
    fs.unlinkSync(filePath)
    return true
  } catch (err) {
    if (err.code === 'ENOENT') return false
    throw err
  }
}

/**
 * Atomically writes <instRoot>/abyss_essentials/session.json with owner-only (0600) permissions.
 * Allows HTTPS base-path prefixes (e.g. Supabase Edge Function URLs) while preserving exact
 * origin + normalized path matching between configuredPortalUrl and session.portalUrl.
 * SECURITY: Never logs or writes passwords.
 */
function writeEssentialsSession(instRoot, configuredPortalUrl, session) {
  const directory = path.join(instRoot, 'abyss_essentials')
  const filePath = path.join(directory, 'session.json')
  clearEssentialsSession(filePath)

  const token = typeof session?.token === 'string' ? session.token.trim() : ''
  if (!token) return null
  if (token.length > MAX_TOKEN_LEN || /[\r\n]/.test(token)) {
    throw new Error('The launcher session token is invalid.')
  }

  const effectivePortal = String(configuredPortalUrl || session?.portalUrl || DEFAULT_PORTAL_URL).trim()
  const configured = normalizePortalBaseUrl(effectivePortal)
  let supplied
  try {
    supplied = normalizePortalBaseUrl(session?.portalUrl || effectivePortal)
  } catch {
    throw new Error('The launcher session portal URL is invalid.')
  }
  if (configured.origin !== supplied.origin || configured.pathname !== supplied.pathname) {
    throw new Error(
      `The launcher session portal URL (${supplied.normalized}) does not match the configured HTTPS portal (${configured.normalized}).`
    )
  }

  fs.mkdirSync(directory, { recursive: true })
  const tmpPath = `${filePath}.${process.pid}.${Date.now()}.tmp`
  const payload = JSON.stringify({ portalUrl: configured.normalized, token })
  try {
    fs.writeFileSync(tmpPath, payload, { mode: 0o600 })
    fs.renameSync(tmpPath, filePath)
    try { fs.chmodSync(filePath, 0o600) } catch {}
  } catch (err) {
    try { fs.unlinkSync(tmpPath) } catch {}
    throw err
  }
  return filePath
}

module.exports = {
  DEFAULT_PORTAL_URL,
  MAX_TOKEN_LEN,
  parseHttpsUrl,
  normalizePortalBaseUrl,
  writeEssentialsSession,
  clearEssentialsSession,
}
