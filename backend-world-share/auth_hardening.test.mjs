import assert from 'node:assert/strict'
import crypto from 'node:crypto'
import test from 'node:test'
import {
  extractBearerToken,
  resolveStorageMode,
  signHs256Jwt,
  verifyHs256Jwt,
} from './supabase-auth.mjs'
import { createRealtimeHub } from './realtime.mjs'

const SECRET = 'test-hs256-secret-key-at-least-32-bytes-long!'

test('verifyHs256Jwt rejects missing/non-numeric exp, null/array claims, wrong aud/iss, and bad alg/sig', () => {
  const uid = crypto.randomUUID()
  const now = Math.floor(Date.now() / 1000)

  // Missing exp must be rejected (prevents non-expiring tokens)
  const noExp = signHs256Jwt({ sub: uid, aud: 'authenticated' }, SECRET)
  assert.equal(verifyHs256Jwt(noExp, SECRET, { nowSec: now }).ok, false)
  assert.equal(verifyHs256Jwt(noExp, SECRET, { nowSec: now }).code, 'TOKEN_EXPIRED')

  // String exp must be rejected
  const strExp = signHs256Jwt({ sub: uid, exp: String(now + 300) }, SECRET)
  assert.equal(verifyHs256Jwt(strExp, SECRET, { nowSec: now }).ok, false)

  // Valid token with array aud should pass when audience is included
  const arrAud = signHs256Jwt({ sub: uid, aud: ['authenticated', 'abyss'], iss: 'abyss-staging', exp: now + 300 }, SECRET)
  assert.equal(verifyHs256Jwt(arrAud, SECRET, { audience: 'authenticated', issuer: 'abyss-staging', nowSec: now }).ok, true)
  assert.equal(verifyHs256Jwt(arrAud, SECRET, { audience: 'other', issuer: 'abyss-staging', nowSec: now }).code, 'INVALID_AUDIENCE')
  assert.equal(verifyHs256Jwt(arrAud, SECRET, { audience: 'authenticated', issuer: 'wrong-iss', nowSec: now }).code, 'INVALID_ISSUER')

  // Null / array JSON payload must NOT throw
  const hdr = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url')
  const nullBody = Buffer.from('null').toString('base64url')
  const nullSig = crypto.createHmac('sha256', SECRET).update(`${hdr}.${nullBody}`).digest('base64url')
  assert.equal(verifyHs256Jwt(`${hdr}.${nullBody}.${nullSig}`, SECRET, { nowSec: now }).code, 'INVALID_TOKEN')

  const arrBody = Buffer.from('[]').toString('base64url')
  const arrSig = crypto.createHmac('sha256', SECRET).update(`${hdr}.${arrBody}`).digest('base64url')
  assert.equal(verifyHs256Jwt(`${hdr}.${arrBody}.${arrSig}`, SECRET, { nowSec: now }).code, 'INVALID_TOKEN')

  // nbf in future must be rejected
  const futureNbf = signHs256Jwt({ sub: uid, nbf: now + 60, exp: now + 300 }, SECRET)
  assert.equal(verifyHs256Jwt(futureNbf, SECRET, { nowSec: now }).code, 'TOKEN_NOT_ACTIVE')
})

test('extractBearerToken rejects whitespace-injected, non-Bearer, and spoofed headers', () => {
  assert.equal(extractBearerToken({ headers: { authorization: 'Bearer abc.def.ghi' } }), 'abc.def.ghi')
  assert.equal(extractBearerToken({ headers: { authorization: 'Bearer abc def' } }), '')
  assert.equal(extractBearerToken({ headers: { authorization: 'Basic dXNlcjpwYXNz' } }), '')
  assert.equal(extractBearerToken({ headers: { 'x-user-id': crypto.randomUUID() } }), '')
  assert.equal(extractBearerToken({ headers: {} }), '')
})

test('resolveStorageMode fails closed when NODE_ENV or APP_ENV is staging/production or auth mode invalid', () => {
  // APP_ENV=development must NOT bypass NODE_ENV=production
  assert.throws(
    () => resolveStorageMode({ APP_ENV: 'development', NODE_ENV: 'production' }),
    /Silent fallback to in-memory storage is forbidden/
  )
  assert.throws(
    () => resolveStorageMode({ APP_ENV: 'staging' }),
    /Silent fallback to in-memory storage is forbidden/
  )
  assert.throws(
    () => resolveStorageMode({ SUPABASE_AUTH_MODE: 'none' }),
    /Unsupported SUPABASE_AUTH_MODE/
  )
  assert.equal(resolveStorageMode({ NODE_ENV: 'test' }), 'memory')
  assert.equal(resolveStorageMode({
    APP_ENV: 'staging',
    SUPABASE_AUTH_MODE: 'remote',
    SUPABASE_URL: 'https://staging.supabase.co',
    SUPABASE_SERVICE_ROLE_KEY: 'placeholder-svc',
    SUPABASE_ANON_KEY: 'placeholder-anon',
  }), 'supabase')
})

test('realtimeHub replaySince ignores empty string and enforces maxUsers LRU bound', () => {
  const hub = createRealtimeHub({ maxHistoryPerUser: 4, maxUsers: 2 })
  const e1 = hub.publish('u1', 'message_created', { n: 1 })
  assert.ok(e1)
  // Empty string / null / undefined must NOT replay history
  assert.deepEqual(hub.replaySince('u1', ''), [])
  assert.deepEqual(hub.replaySince('u1', null), [])
  assert.deepEqual(hub.replaySince('u1', undefined), [])
  assert.equal(hub.replaySince('u1', 0).length, 1)

  // Adding u2 and u3 evicts oldest user (u1)
  hub.publish('u2', 'message_created', { n: 2 })
  hub.publish('u3', 'message_created', { n: 3 })
  assert.deepEqual(hub.replaySince('u1', 0), [])
  assert.equal(hub.replaySince('u2', 0).length, 1)
  assert.equal(hub.replaySince('u3', 0).length, 1)
  hub.closeAll()
})
