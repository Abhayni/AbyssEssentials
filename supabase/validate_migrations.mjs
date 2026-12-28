import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

// Base tables provided externally by Abhayni/AbyssBackend migration 20261225000001_abyss_schema.sql
const EXTERNAL_BASE_TABLES = new Set(['profiles', 'friendships', 'user_blocks'])

function stripSqlComments(sql) {
  return sql
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/--.*$/gm, '')
}

export function analyzeMigrations(migrationsDir) {
  const entries = fs.readdirSync(migrationsDir)
    .filter((f) => f.endsWith('.sql'))
    .sort((a, b) => (a < b ? -1 : a > b ? 1 : 0))

  const files = entries.map((name) => {
    const full = path.join(migrationsDir, name)
    const raw = fs.readFileSync(full, 'utf8')
    const clean = stripSqlComments(raw)
    return { name, raw, clean }
  })

  return analyzeMigrationList(files)
}

export function analyzeMigrationList(files) {
  const errors = []
  const warnings = []
  const objectOwner = new Map() // objName -> first defining filename
  const tablesDefined = []
  const rlsEnabled = new Set()

  // Pass 1: Collect definitions, RLS enables, destructive SQL, SECURITY DEFINER checks
  for (const file of files) {
    const { name, clean } = file
    if (!/^\d{8,14}_[a-z0-9_]+\.sql$/i.test(name)) {
      errors.push(`INVALID_FILENAME: ${name} does not match <timestamp>_<slug>.sql`)
    }

    if (/\b(drop\s+table|drop\s+schema|truncate\s+table|truncate\s+[a-z_])/i.test(clean)) {
      errors.push(`DESTRUCTIVE_DDL: ${name} contains DROP TABLE/SCHEMA or TRUNCATE`)
    }

    const tables = [...clean.matchAll(/create\s+table\s+(?:if\s+not\s+exists\s+)?(?:public\.)?([a-z_][a-z0-9_]*)/gi)].map((m) => m[1].toLowerCase())
    const views = [...clean.matchAll(/create\s+(?:or\s+replace\s+)?view\s+(?:public\.)?([a-z_][a-z0-9_]*)/gi)].map((m) => m[1].toLowerCase())
    const funcs = [...clean.matchAll(/create\s+(?:or\s+replace\s+)?function\s+(?:public\.)?([a-z_][a-z0-9_]*)/gi)].map((m) => m[1].toLowerCase())

    for (const r of clean.matchAll(/alter\s+table\s+(?:public\.)?([a-z_][a-z0-9_]*)\s+enable\s+row\s+level\s+security/gi)) {
      rlsEnabled.add(r[1].toLowerCase())
    }

    // Track object ownership; ignore IF NOT EXISTS re-declarations of external base tables
    for (const t of new Set(tables)) {
      tablesDefined.push({ table: t, file: name })
      if (!objectOwner.has(t)) {
        objectOwner.set(t, name)
      } else if (!EXTERNAL_BASE_TABLES.has(t)) {
        errors.push(`DUPLICATE_TABLE: ${t} defined in both ${objectOwner.get(t)} and ${name}`)
      }
    }
    for (const v of new Set(views)) {
      if (!objectOwner.has(v)) objectOwner.set(v, name)
    }
    for (const fn of new Set(funcs)) {
      if (!objectOwner.has(fn)) objectOwner.set(fn, name)
    }

    // Check every SECURITY DEFINER function has a locked search_path
    const secDefBlocks = clean.split(/create\s+(?:or\s+replace\s+)?function\s+/i).slice(1)
    for (const block of secDefBlocks) {
      const header = block.slice(0, block.indexOf('$$') === -1 ? 400 : block.indexOf('$$'))
      if (/security\s+definer/i.test(header)) {
        const fnName = (block.match(/^(?:public\.)?([a-z_][a-z0-9_]*)/i) || [])[1] || 'unknown'
        if (!/set\s+search_path\s*=/i.test(header)) {
          errors.push(`UNLOCKED_SEARCH_PATH: ${name} -> ${fnName} uses SECURITY DEFINER without SET search_path`)
        } else if (!/set\s+search_path\s*=\s*public\s*,\s*pg_temp/i.test(header)) {
          warnings.push(`HARDEN_SEARCH_PATH: ${name} -> ${fnName} locks search_path=public (consider public, pg_temp)`)
        }
      }
    }
  }

  // Pass 2: Verify every table has RLS enabled somewhere in the migration sequence
  for (const { table, file } of tablesDefined) {
    if (!rlsEnabled.has(table)) {
      errors.push(`MISSING_RLS: table public.${table} (created in ${file}) never enables ROW LEVEL SECURITY`)
    }
  }

  // Pass 3: Verify strict lexicographic dependency ordering
  const orderIndex = new Map(files.map((f, i) => [f.name, i]))
  const edges = []
  for (const file of files) {
    const idx = orderIndex.get(file.name)
    const refs = new Set([...file.clean.matchAll(/\bpublic\.([a-z_][a-z0-9_]*)\b/gi)].map((m) => m[1].toLowerCase()))
    for (const obj of refs) {
      const owner = objectOwner.get(obj)
      if (!owner || owner === file.name) continue
      const ownerIdx = orderIndex.get(owner)
      edges.push({ from: file.name, to: owner, object: obj })
      if (ownerIdx > idx) {
        if (EXTERNAL_BASE_TABLES.has(obj) && file.name.includes('phase34')) {
          warnings.push(`EXTERNAL_BASE_DEP: ${file.name} references public.${obj} (provided externally by AbyssBackend base migration; also created IF NOT EXISTS in ${owner})`)
        } else {
          errors.push(`ORDER_VIOLATION: ${file.name} (pos ${idx + 1}) references public.${obj} defined later in ${owner} (pos ${ownerIdx + 1})`)
        }
      }
    }
  }

  return {
    ok: errors.length === 0,
    order: files.map((f) => f.name),
    errors,
    warnings,
    edges,
    tableCount: new Set(tablesDefined.map((x) => x.table)).size,
    rlsCount: rlsEnabled.size,
  }
}

const isCli = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)
if (isCli) {
  const dir = process.argv[2] || path.join(path.dirname(fileURLToPath(import.meta.url)), 'migrations')
  const result = analyzeMigrations(dir)
  console.log(`Checked ${result.order.length} migrations in ${dir}`)
  for (let i = 0; i < result.order.length; i++) {
    console.log(`  ${i + 1}. ${result.order[i]}`)
  }
  if (result.warnings.length > 0) {
    console.log(`Warnings (${result.warnings.length}):`)
    for (const w of result.warnings) console.log(`  [WARN] ${w}`)
  }
  if (!result.ok) {
    console.error(`Validation FAILED (${result.errors.length} error(s)):`)
    for (const e of result.errors) console.error(`  [ERR] ${e}`)
    process.exit(1)
  }
  console.log(`Validation PASSED (${result.tableCount} tables, ${result.rlsCount} RLS-enabled, 0 errors).`)
}
