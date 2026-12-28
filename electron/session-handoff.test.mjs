import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const {
  DEFAULT_PORTAL_URL,
  writeEssentialsSession,
  clearEssentialsSession,
} = require('./session-handoff.cjs')

function withTmp(fn) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'abyss-handoff-'))
  try { return fn(dir) } finally { fs.rmSync(dir, { recursive: true, force: true }) }
}

test('writes exact session.json contract for default portal URL with 0600 mode', () => {
  withTmp((dir) => {
    const file = writeEssentialsSession(dir, `${DEFAULT_PORTAL_URL}/`, {
      portalUrl: DEFAULT_PORTAL_URL,
      token: 'tok-live-12345',
    })
    assert.equal(file, path.join(dir, 'abyss_essentials', 'session.json'))
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8'))
    assert.deepEqual(parsed, { portalUrl: DEFAULT_PORTAL_URL, token: 'tok-live-12345' })
    assert.equal(fs.statSync(file).mode & 0o777, 0o600)
    assert.equal(clearEssentialsSession(file), true)
    assert.equal(fs.existsSync(file), false)
  })
})

test('preserves Supabase Edge Function base path (regression fix)', () => {
  withTmp((dir) => {
    const fnUrl = 'https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api'
    const file = writeEssentialsSession(dir, `${fnUrl}/`, {
      portalUrl: fnUrl,
      token: 'sb-jwt-token',
    })
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8'))
    assert.deepEqual(parsed, { portalUrl: fnUrl, token: 'sb-jwt-token' })
  })
})

test('falls back to default/session portal URL when configuredPortalUrl is empty', () => {
  withTmp((dir) => {
    const file = writeEssentialsSession(dir, '', {
      portalUrl: DEFAULT_PORTAL_URL,
      token: 'tok-fallback',
    })
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8'))
    assert.deepEqual(parsed, { portalUrl: DEFAULT_PORTAL_URL, token: 'tok-fallback' })
  })
})

test('rejects mismatched URL, http://, traversal, query, CRLF tokens, and wipes stale file', () => {
  withTmp((dir) => {
    const seed = writeEssentialsSession(dir, DEFAULT_PORTAL_URL, {
      portalUrl: DEFAULT_PORTAL_URL,
      token: 'old-token',
    })
    assert.equal(fs.existsSync(seed), true)

    assert.throws(() => writeEssentialsSession(dir, 'https://a.example.com', { portalUrl: 'https://b.example.com', token: 't' }))
    assert.equal(fs.existsSync(seed), false)

    assert.throws(() => writeEssentialsSession(dir, 'http://abyss-launcher.cloud.run', { portalUrl: 'http://abyss-launcher.cloud.run', token: 't' }))
    assert.throws(() => writeEssentialsSession(dir, 'https://abyss-launcher.cloud.run/api/../x', { portalUrl: 'https://abyss-launcher.cloud.run/api/../x', token: 't' }))
    assert.throws(() => writeEssentialsSession(dir, 'https://abyss-launcher.cloud.run?x=1', { portalUrl: 'https://abyss-launcher.cloud.run?x=1', token: 't' }))
    assert.throws(() => writeEssentialsSession(dir, DEFAULT_PORTAL_URL, { portalUrl: DEFAULT_PORTAL_URL, token: 'bad\ntok' }))
    assert.equal(writeEssentialsSession(dir, DEFAULT_PORTAL_URL, null), null)
  })
})
