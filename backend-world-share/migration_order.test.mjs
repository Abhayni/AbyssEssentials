import assert from 'node:assert/strict'
import path from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { analyzeMigrationList, analyzeMigrations } from '../supabase/validate_migrations.mjs'

const REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const MIGRATIONS_DIR = path.join(REPO_ROOT, 'supabase', 'migrations')

test('Actual supabase/migrations directory passes dependency ordering, RLS, and DDL safety validation', () => {
  const result = analyzeMigrations(MIGRATIONS_DIR)
  assert.equal(result.ok, true, `Expected valid migrations, got errors: ${result.errors.join('; ')}`)
  assert.deepEqual(result.order, [
    '20261227_phase33_world_hosting.sql',
    '20261227_phase34_parties_and_fks.sql',
    '20261227_phase8_social_system.sql',
    '2026122801_phase9_world_share.sql',
    '2026122802_phase8_5_social_rpcs.sql',
    '2026122803_phase9_1_world_share_rpcs.sql',
  ])
  assert.equal(result.tableCount, 19)
  assert.equal(result.rlsCount, 19)
})

test('Validator fails loudly when unsafe alphabetical migration order is provided', () => {
  const unsafe = [
    {
      name: '20261228_phase8_5_social_rpcs.sql',
      clean: 'grant select on public.relay_allocations to authenticated;',
    },
    {
      name: '20261228_phase9_world_share.sql',
      clean: 'create table public.relay_allocations (id uuid primary key); alter table public.relay_allocations enable row level security;',
    },
  ]
  const res = analyzeMigrationList(unsafe)
  assert.equal(res.ok, false)
  assert.ok(res.errors.some((e) => e.startsWith('ORDER_VIOLATION:') && e.includes('relay_allocations')))
})

test('Validator rejects destructive DDL, missing RLS, and unlocked SECURITY DEFINER functions', () => {
  const bad = [
    {
      name: '20261229_bad.sql',
      clean: `
        drop table public.foo;
        create table public.bar (id uuid primary key);
        create function public.evil() returns void language plpgsql security definer as $$ begin end; $$;
      `,
    },
  ]
  const res = analyzeMigrationList(bad)
  assert.equal(res.ok, false)
  assert.ok(res.errors.some((e) => e.startsWith('DESTRUCTIVE_DDL:')))
  assert.ok(res.errors.some((e) => e.startsWith('MISSING_RLS:')))
  assert.ok(res.errors.some((e) => e.startsWith('UNLOCKED_SEARCH_PATH:')))
})
