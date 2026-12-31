// AbyssAuth v1 — Zero-cost Ed25519 server join ticket signing + anti-spoof username binding.
// Private signing key is generated once inside the Edge Runtime and stored AES-256 encrypted
// in Supabase Vault (`abyss_server_auth_private_key`). It is NEVER returned to any client or server.

const SERVER_ID_RE = /^[A-Za-z0-9._-]{3,64}$/;
const NONCE_RE = /^[A-Za-z0-9_-]{16,128}$/;
const MC_NAME_RE = /^[A-Za-z0-9_]{1,24}$/;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TICKET_TTL_MS = 45_000;
const KEY_CACHE_TTL_MS = 5 * 60_000;

export interface ServerAuthKeypair {
  alg: string;
  privateKeyB64: string;
  publicKeyB64: string;
  cryptoPrivateKey: CryptoKey;
}

export interface ServerAuthContext {
  baseUrl: string;
  serviceSecret: string;
  cors: Record<string, string>;
  db: (table: string, query?: Record<string, string>, method?: string, body?: unknown, prefer?: string) => Promise<any>;
  bodyJson: (request: Request) => Promise<any>;
  response: (data: unknown, status?: number, headers?: HeadersInit) => Response;
  fail: (message: string, status?: number, headers?: HeadersInit) => Response;
  nowIso: () => string;
}

let cachedKeypair: { value: ServerAuthKeypair; expiresAt: number } | null = null;

function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary);
}

function bytesToBase64Url(bytes: Uint8Array): string {
  return bytesToBase64(bytes).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64ToBytes(b64: string): Uint8Array {
  const binary = atob(b64.trim());
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
  return out;
}

function randomHex(byteCount: number): string {
  const bytes = new Uint8Array(byteCount);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

export function buildServerAuthPayload(fields: {
  serverId: string;
  nonce: string;
  jti: string;
  abyssUid: string;
  abyssUsername: string;
  mcUsername: string;
  mcUuid: string;
  issuedAtMs: number;
  expiresAtMs: number;
}): string {
  return [
    "v1",
    fields.serverId,
    fields.nonce,
    fields.jti,
    fields.abyssUid,
    fields.abyssUsername,
    fields.mcUsername,
    fields.mcUuid,
    String(fields.issuedAtMs),
    String(fields.expiresAtMs),
  ].join("|");
}

async function rpcCall(ctx: ServerAuthContext, fnName: string, body: unknown): Promise<any> {
  const res = await fetch(`${ctx.baseUrl}/rest/v1/rpc/${fnName}`, {
    method: "POST",
    headers: {
      apikey: ctx.serviceSecret,
      Authorization: `Bearer ${ctx.serviceSecret}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(6_000),
  });
  if (!res.ok) {
    const text = await res.text().catch(() => "");
    throw new Error(`Vault RPC ${fnName} failed (${res.status}): ${text.slice(0, 120)}`);
  }
  return await res.json();
}

export async function loadOrInitKeypair(ctx: ServerAuthContext): Promise<ServerAuthKeypair> {
  if (cachedKeypair && Date.now() < cachedKeypair.expiresAt) {
    return cachedKeypair.value;
  }

  let row = await rpcCall(ctx, "get_abyss_server_auth_keypair", {});
  if (!row?.configured) {
    const generated = (await crypto.subtle.generateKey(
      { name: "Ed25519" },
      true,
      ["sign", "verify"],
    )) as CryptoKeyPair;
    const privRaw = new Uint8Array(await crypto.subtle.exportKey("pkcs8", generated.privateKey));
    const pubRaw = new Uint8Array(await crypto.subtle.exportKey("spki", generated.publicKey));
    // Write-once RPC protected by pg_advisory_xact_lock; returns the winning keypair.
    row = await rpcCall(ctx, "init_abyss_server_auth_keypair", {
      p_private_key: bytesToBase64(privRaw),
      p_public_key: bytesToBase64(pubRaw),
      p_alg: "Ed25519",
    });
  }

  if (!row?.configured || !row?.privateKey || !row?.publicKey) {
    throw new Error("Server auth signing keypair could not be initialized.");
  }

  const cryptoPrivateKey = await crypto.subtle.importKey(
    "pkcs8",
    base64ToBytes(String(row.privateKey)),
    { name: "Ed25519" },
    false,
    ["sign"],
  );

  const kp: ServerAuthKeypair = {
    alg: String(row.alg || "Ed25519"),
    privateKeyB64: String(row.privateKey),
    publicKeyB64: String(row.publicKey),
    cryptoPrivateKey,
  };
  cachedKeypair = { value: kp, expiresAt: Date.now() + KEY_CACHE_TTL_MS };
  return kp;
}

export async function handleServerAuthPublicKey(ctx: ServerAuthContext): Promise<Response> {
  const kp = await loadOrInitKeypair(ctx);
  return ctx.response(
    {
      ok: true,
      alg: kp.alg,
      publicKey: kp.publicKeyB64,
      protocolVersion: 1,
      ticketTtlSeconds: TICKET_TTL_MS / 1000,
    },
    200,
    ctx.cors,
  );
}

export async function handleServerAuthTicket(ctx: ServerAuthContext, request: Request, me: any): Promise<Response> {
  const body = await ctx.bodyJson(request);
  const serverId = String(body.serverId || "").trim();
  const nonce = String(body.nonce || "").trim();
  const mcUsername = String(body.mcUsername || "").trim();
  const rawUuid = String(body.mcUuid || "").trim();
  const mcUuid = UUID_RE.test(rawUuid) ? rawUuid.toLowerCase() : "";

  if (!SERVER_ID_RE.test(serverId)) {
    return ctx.fail("Invalid serverId.", 400, ctx.cors);
  }
  if (!NONCE_RE.test(nonce)) {
    return ctx.fail("Invalid authentication nonce.", 400, ctx.cors);
  }
  if (!MC_NAME_RE.test(mcUsername)) {
    return ctx.fail("Invalid Minecraft username.", 400, ctx.cors);
  }

  const mcKey = mcUsername.toLowerCase();

  // Check 1: Nobody may join using another player's Abyss account username.
  const globalOwner = (await ctx.db("users", { username_key: `eq.${mcKey}`, select: "id,username", limit: "1" }))[0];
  if (globalOwner && globalOwner.id !== me.id) {
    return ctx.fail("This Minecraft username belongs to another Abyss account.", 403, ctx.cors);
  }

  // Check 2: Per-server username ownership lock (prevents alt-account name spoofing).
  const existing = (
    await ctx.db("server_auth_bindings", {
      server_id: `eq.${serverId}`,
      mc_username_key: `eq.${mcKey}`,
      select: "id,user_id,mc_uuid",
      limit: "1",
    })
  )[0];

  if (existing) {
    if (existing.user_id !== me.id) {
      return ctx.fail("This username is already bound to another Abyss account on this server.", 403, ctx.cors);
    }
    await ctx.db(
      "server_auth_bindings",
      { id: `eq.${existing.id}` },
      "PATCH",
      {
        mc_username: mcUsername,
        ...(mcUuid ? { mc_uuid: mcUuid } : {}),
        last_verified_at: ctx.nowIso(),
      },
      "return=minimal",
    );
  } else {
    await ctx.db(
      "server_auth_bindings",
      {},
      "POST",
      {
        server_id: serverId,
        mc_username_key: mcKey,
        mc_username: mcUsername,
        mc_uuid: mcUuid || null,
        user_id: me.id,
        last_verified_at: ctx.nowIso(),
      },
      "return=minimal",
    );
  }

  const kp = await loadOrInitKeypair(ctx);
  const jti = randomHex(16);
  const issuedAtMs = Date.now();
  const expiresAtMs = issuedAtMs + TICKET_TTL_MS;

  const payload = buildServerAuthPayload({
    serverId,
    nonce,
    jti,
    abyssUid: String(me.id),
    abyssUsername: String(me.username),
    mcUsername,
    mcUuid,
    issuedAtMs,
    expiresAtMs,
  });

  const sigBuf = new Uint8Array(
    await crypto.subtle.sign(
      { name: "Ed25519" },
      kp.cryptoPrivateKey,
      new TextEncoder().encode(payload),
    ),
  );

  return ctx.response(
    {
      ok: true,
      alg: kp.alg,
      ticket: {
        v: 1,
        serverId,
        nonce,
        jti,
        abyssUid: String(me.id),
        abyssUsername: String(me.username),
        mcUsername,
        mcUuid,
        issuedAtMs,
        expiresAtMs,
        sig: bytesToBase64Url(sigBuf),
      },
      publicKey: kp.publicKeyB64,
    },
    200,
    ctx.cors,
  );
}
