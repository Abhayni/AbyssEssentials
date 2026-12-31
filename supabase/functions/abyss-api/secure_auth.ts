// Abyss SecureAuth v2 — Complete Universal Authentication API (Supabase Edge Runtime).
// Zero raw tokens, zero raw IPs, zero private keys exposed. Reuses Vault-backed Ed25519 keypair.

import { loadOrInitKeypair, type ServerAuthContext } from "./server_auth.ts";

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const SERVER_ID_RE = /^[A-Za-z0-9._-]{3,64}$/;
const CONN_ID_RE = /^[A-Za-z0-9._-]{8,80}$/;
const NONCE_RE = /^[A-Za-z0-9_-]{8,128}$/;
const MC_NAME_RE = /^[A-Za-z0-9_]{1,24}$/;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const CREDENTIAL_TTL_MS = 45_000;
const CHALLENGE_TTL_MS = 180_000;
const SESSION_TTL_MS = 30 * 24 * 3600_000;

async function sha256Hex(input: string): Promise<string> {
  const buf = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(input)));
  return Array.from(buf, (b) => b.toString(16).padStart(2, "0")).join("");
}

function bytesToB64Url(bytes: Uint8Array): string {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function b64UrlToBytes(b64u: string): Uint8Array {
  const norm = b64u.replace(/-/g, "+").replace(/_/g, "/");
  const pad = norm.length % 4 === 0 ? "" : "=".repeat(4 - (norm.length % 4));
  const bin = atob(norm + pad);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function base64ToBytes(b64: string): Uint8Array {
  const bin = atob(b64.trim());
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function randomHex(nBytes: number): string {
  const arr = new Uint8Array(nBytes);
  crypto.getRandomValues(arr);
  return Array.from(arr, (b) => b.toString(16).padStart(2, "0")).join("");
}

function generateChallengeCode(): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  const pick = (i: number) => CODE_ALPHABET[bytes[i] % CODE_ALPHABET.length];
  return `${pick(0)}${pick(1)}${pick(2)}${pick(3)}-${pick(4)}${pick(5)}${pick(6)}${pick(7)}`;
}

async function keyIdFromPublicSpki(pubB64: string): Promise<string> {
  const hash = await sha256Hex(pubB64.trim());
  return `abyss-${hash.slice(0, 12)}`;
}

async function rpcCall(ctx: ServerAuthContext, fn: string, body: unknown): Promise<any> {
  const res = await fetch(`${ctx.baseUrl}/rest/v1/rpc/${fn}`, {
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
    const t = await res.text().catch(() => "");
    throw new Error(`RPC ${fn} failed (${res.status}): ${t.slice(0, 120)}`);
  }
  return await res.json();
}

export function buildV2Payload(f: {
  kid: string;
  iss: string;
  serverId: string;
  connectionId: string;
  jti: string;
  accountId: string;
  abyssUsername: string;
  mcUsername: string;
  mcUuid: string;
  sessionId: string;
  deviceId: string;
  method: string;
  iat: number;
  exp: number;
}): string {
  return [
    "v2",
    f.kid,
    f.iss,
    f.serverId,
    f.connectionId,
    f.jti,
    f.accountId,
    f.abyssUsername,
    f.mcUsername,
    f.mcUuid,
    f.sessionId,
    f.deviceId,
    f.method,
    String(f.iat),
    String(f.exp),
  ].join("|");
}

async function ensureAuthAccount(ctx: ServerAuthContext, userId: string): Promise<any> {
  const existing = (await ctx.db("auth_accounts", { id: `eq.${userId}`, select: "*", limit: "1" }))[0];
  if (existing) return existing;
  const created = await ctx.db(
    "auth_accounts",
    {},
    "POST",
    { id: userId, role: "user", status: "active", last_login_at: ctx.nowIso() },
    "resolution=merge-duplicates,return=representation",
  );
  return created[0];
}

async function audit(
  ctx: ServerAuthContext,
  eventType: string,
  opts: { actorId?: string | null; severity?: "info" | "warn" | "critical"; serverId?: string; targetRef?: string; metadata?: Record<string, unknown> } = {},
) {
  try {
    await ctx.db(
      "auth_audit_logs",
      {},
      "POST",
      {
        actor_account_id: opts.actorId || null,
        event_type: eventType.slice(0, 80),
        severity: opts.severity || "info",
        server_id: opts.serverId ? opts.serverId.slice(0, 64) : null,
        target_ref: opts.targetRef ? opts.targetRef.slice(0, 80) : null,
        metadata: opts.metadata || {},
      },
      "return=minimal",
    );
  } catch { /* non-fatal */ }
}

async function checkActiveRestriction(ctx: ServerAuthContext, accountId: string, mcUsernameKey: string): Promise<string | null> {
  const now = ctx.nowIso();
  const rows = await ctx.db("auth_restrictions", {
    active: "eq.true",
    or: `(and(target_type.eq.account,target_value.eq.${accountId}),and(target_type.eq.mc_username,target_value.eq.${mcUsernameKey}))`,
    select: "target_type,reason,expires_at",
    limit: "5",
  });
  for (const r of rows) {
    if (!r.expires_at || r.expires_at > now) {
      return String(r.reason || "Account restricted.");
    }
  }
  return null;
}

async function issueV2Credential(
  ctx: ServerAuthContext,
  params: {
    me: any;
    serverId: string;
    connectionId: string;
    mcUsername: string;
    mcUuid: string;
    method: "launcher" | "mod" | "website" | "official";
    sessionId?: string | null;
    deviceId?: string | null;
    route?: "abyss" | "microsoft";
  },
): Promise<{ credential: any; kid: string; publicKey: string } | { error: string; status: number }> {
  const mcKey = params.mcUsername.toLowerCase();
  const acct = await ensureAuthAccount(ctx, params.me.id);
  if (acct?.status === "suspended") {
    return { error: "Account is suspended.", status: 403 };
  }
  const restReason = await checkActiveRestriction(ctx, params.me.id, mcKey);
  if (restReason) {
    return { error: `Restricted: ${restReason}`, status: 403 };
  }

  // Enforce global Abyss username ownership
  const globalOwner = (await ctx.db("users", { username_key: `eq.${mcKey}`, select: "id", limit: "1" }))[0];
  if (globalOwner && globalOwner.id !== params.me.id) {
    return { error: "This Minecraft username belongs to another Abyss account.", status: 403 };
  }

  // Enforce identity binding in auth_identities (server-scoped) AND server_auth_bindings (legacy compat)
  const existingId = (
    await ctx.db("auth_identities", {
      server_scope: `eq.${params.serverId}`,
      mc_username_key: `eq.${mcKey}`,
      select: "id,account_id",
      limit: "1",
    })
  )[0];
  if (existingId && existingId.account_id !== params.me.id) {
    return { error: "This username is already bound to another Abyss account on this server.", status: 403 };
  }
  if (!existingId) {
    await ctx.db(
      "auth_identities",
      {},
      "POST",
      {
        account_id: params.me.id,
        route: params.route || "abyss",
        server_scope: params.serverId,
        mc_uuid: params.mcUuid || null,
        mc_username: params.mcUsername,
        mc_username_key: mcKey,
        verified: true,
        verified_at: ctx.nowIso(),
      },
      "resolution=ignore-duplicates,return=minimal",
    );
  } else {
    await ctx.db(
      "auth_identities",
      { id: `eq.${existingId.id}` },
      "PATCH",
      { ...(params.mcUuid ? { mc_uuid: params.mcUuid } : {}), verified: true, updated_at: ctx.nowIso() },
      "return=minimal",
    );
  }

  // Keep v1 table in sync so standalone AbyssAuth-1.0.0.jar shares the same bindings!
  const v1Existing = (
    await ctx.db("server_auth_bindings", {
      server_id: `eq.${params.serverId}`,
      mc_username_key: `eq.${mcKey}`,
      select: "id,user_id",
      limit: "1",
    })
  )[0];
  if (v1Existing && v1Existing.user_id !== params.me.id) {
    return { error: "Username already bound to another Abyss account.", status: 403 };
  }
  if (!v1Existing) {
    await ctx.db(
      "server_auth_bindings",
      {},
      "POST",
      {
        server_id: params.serverId,
        mc_username_key: mcKey,
        mc_username: params.mcUsername,
        mc_uuid: params.mcUuid || null,
        user_id: params.me.id,
        last_verified_at: ctx.nowIso(),
      },
      "resolution=ignore-duplicates,return=minimal",
    );
  }

  const kp = await loadOrInitKeypair(ctx);
  const kid = await keyIdFromPublicSpki(kp.publicKeyB64);
  const iss = "abyss-secureauth";
  const jti = randomHex(16);
  const iat = Date.now();
  const exp = iat + CREDENTIAL_TTL_MS;
  const sessionId = params.sessionId || "";
  const deviceId = params.deviceId || "";

  const payload = buildV2Payload({
    kid,
    iss,
    serverId: params.serverId,
    connectionId: params.connectionId,
    jti,
    accountId: String(params.me.id),
    abyssUsername: String(params.me.username),
    mcUsername: params.mcUsername,
    mcUuid: params.mcUuid,
    sessionId,
    deviceId,
    method: params.method,
    iat,
    exp,
  });

  const sigBuf = new Uint8Array(
    await crypto.subtle.sign({ name: "Ed25519" }, kp.cryptoPrivateKey, new TextEncoder().encode(payload)),
  );
  const sig = bytesToB64Url(sigBuf);

  await ctx.db(
    "auth_credentials",
    {},
    "POST",
    {
      jti,
      account_id: params.me.id,
      session_id: UUID_RE.test(sessionId) ? sessionId : null,
      device_id: UUID_RE.test(deviceId) ? deviceId : null,
      server_id: params.serverId,
      mc_username: params.mcUsername,
      mc_uuid: params.mcUuid || null,
      method: params.method,
      kid,
      issued_at: new Date(iat).toISOString(),
      expires_at: new Date(exp).toISOString(),
    },
    "return=minimal",
  );

  return {
    kid,
    publicKey: kp.publicKeyB64,
    credential: {
      v: 2,
      alg: "Ed25519",
      kid,
      iss,
      aud: params.serverId,
      serverId: params.serverId,
      connectionId: params.connectionId,
      jti,
      accountId: String(params.me.id),
      abyssUsername: String(params.me.username),
      mcUsername: params.mcUsername,
      mcUuid: params.mcUuid,
      sessionId,
      deviceId,
      method: params.method,
      iat,
      exp,
      sig,
    },
  };
}

// ---------- Public SecureAuth Routes (no user JWT required) ----------
export async function handleSecureAuthPublic(
  ctx: ServerAuthContext & {
    method: string;
    path: string;
    url: URL;
    request: Request;
    identity: (req: Request) => Promise<any>;
    getUser: (id: string) => Promise<any>;
    authFetch: (sub: string, method?: string, body?: unknown, bearer?: string) => Promise<any>;
  },
): Promise<Response | null> {
  const { method, path, url, request, cors, response, fail, db, bodyJson, nowIso } = ctx;

  if (method === "GET" && path === "/auth/health") {
    const start = Date.now();
    const kp = await loadOrInitKeypair(ctx);
    const kid = await keyIdFromPublicSpki(kp.publicKeyB64);
    return response(
      {
        ok: true,
        service: "abyss-secureauth",
        version: "2.0.0",
        alg: kp.alg,
        kid,
        latencyMs: Date.now() - start,
        ts: Date.now(),
        routes: ["launcher", "mod", "dual", "website", "official"],
      },
      200,
      cors,
    );
  }

  if (method === "GET" && path === "/auth/jwks") {
    const kp = await loadOrInitKeypair(ctx);
    const kid = await keyIdFromPublicSpki(kp.publicKeyB64);
    return response(
      {
        ok: true,
        keys: [
          {
            kid,
            alg: "Ed25519",
            use: "sig",
            spkiB64: kp.publicKeyB64,
            iss: "abyss-secureauth",
          },
        ],
      },
      200,
      cors,
    );
  }

  if (method === "POST" && path === "/auth/session/refresh") {
    const b = await bodyJson(request);
    const refreshToken = String(b.refreshToken || "").trim();
    if (!refreshToken) return fail("Missing refreshToken.", 400, cors);
    const tok = await ctx.authFetch("token?grant_type=refresh_token", "POST", { refresh_token: refreshToken });
    if (!tok.ok || !tok.data?.access_token) return fail("Session expired. Please sign in again.", 401, cors);
    const newHash = await sha256Hex(String(tok.data.access_token));
    const userId = String(tok.data.user?.id || "");
    if (UUID_RE.test(userId)) {
      await ensureAuthAccount(ctx, userId);
      await db(
        "auth_sessions",
        {},
        "POST",
        {
          account_id: userId,
          source: ["launcher", "mod", "website", "official"].includes(String(b.source)) ? String(b.source) : "launcher",
          token_hash: newHash,
          expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
          last_seen_at: nowIso(),
        },
        "resolution=ignore-duplicates,return=minimal",
      );
    }
    const expiresAt = tok.data?.expires_at || (tok.data?.expires_in ? Math.floor(Date.now() / 1000) + Number(tok.data.expires_in) : null);
    return response({ ok: true, token: tok.data.access_token, refreshToken: tok.data.refresh_token || refreshToken, expiresAt }, 200, cors);
  }

  if (method === "POST" && path === "/auth/challenge/create") {
    const b = await bodyJson(request);
    const serverId = String(b.serverId || "").trim();
    const serverName = String(b.serverName || "Abyss Server").replace(/[\r\n\t]/g, " ").trim().slice(0, 64) || "Abyss Server";
    const connectionId = String(b.connectionId || "").trim() || `conn_${randomHex(12)}`;
    const mcUsername = String(b.mcUsername || "").trim();
    const rawUuid = String(b.mcUuid || "").trim();
    const mcUuid = UUID_RE.test(rawUuid) ? rawUuid.toLowerCase() : "";

    if (!SERVER_ID_RE.test(serverId)) return fail("Invalid serverId.", 400, cors);
    if (!CONN_ID_RE.test(connectionId)) return fail("Invalid connectionId.", 400, cors);
    if (!MC_NAME_RE.test(mcUsername)) return fail("Invalid mcUsername.", 400, cors);

    // Rate limit per server_id: max 120 open challenges per minute to prevent DB flood
    const minAgo = new Date(Date.now() - 60_000).toISOString();
    const recent = await db("auth_challenges", { server_id: `eq.${serverId}`, created_at: `gt.${minAgo}`, select: "id", limit: "125" });
    if (recent.length >= 120) return fail("Rate limit reached for challenge creation.", 429, cors);

    const ttlSec = Math.max(30, Math.min(300, Number(b.ttlSeconds || CHALLENGE_TTL_MS / 1000)));
    const code = generateChallengeCode();
    const pollToken = `abt_${randomHex(24)}`;
    const pollTokenHash = await sha256Hex(pollToken);
    const expiresAt = new Date(Date.now() + ttlSec * 1000).toISOString();

    await db(
      "auth_challenges",
      {},
      "POST",
      {
        code,
        connection_id: connectionId,
        server_id: serverId,
        server_name: serverName,
        mc_username: mcUsername,
        mc_uuid: mcUuid || null,
        poll_token_hash: pollTokenHash,
        state: "WAITING_FOR_LOGIN",
        expires_at: expiresAt,
      },
      "return=minimal",
    );

    return response(
      {
        ok: true,
        code,
        connectionId,
        pollToken,
        serverId,
        serverName,
        expiresAt,
        verifyUrl: `https://abhayni.github.io/abyss-accounts/?code=${encodeURIComponent(code)}`,
      },
      201,
      cors,
    );
  }

  if (method === "GET" && path === "/auth/challenge/status") {
    const code = String(url.searchParams.get("code") || "").trim().toUpperCase();
    if (!/^[A-Z0-9-]{6,16}$/.test(code)) return fail("Invalid connection code.", 400, cors);

    const pollToken = String(request.headers.get("x-abyss-poll-token") || "").trim();
    if (pollToken) {
      const pollHash = await sha256Hex(pollToken);
      const res = await rpcCall(ctx, "consume_auth_challenge", { p_code: code, p_poll_token_hash: pollHash });
      if (!res?.ok) {
        const status = res?.code === "UNAUTHORIZED" ? 403 : res?.code === "EXPIRED" ? 410 : res?.code === "ALREADY_CONSUMED" ? 409 : 404;
        return response({ ok: false, error: res?.code || "NOT_FOUND", state: res?.state || "FAILED" }, status, cors);
      }
      return response(res, 200, cors);
    }

    // Safe metadata preview for authenticated website users (never returns credential or pollToken!)
    const who = await ctx.identity(request);
    if (!who) return fail("Authentication required.", 401, cors);
    const ch = (await db("auth_challenges", { code: `eq.${code}`, select: "code,server_name,mc_username,state,expires_at,consumed_at", limit: "1" }))[0];
    if (!ch) return fail("Connection code not found.", 404, cors);
    const expired = new Date(ch.expires_at).getTime() <= Date.now() && ch.state !== "SUCCESS";
    return response(
      {
        ok: true,
        code: ch.code,
        serverName: ch.server_name,
        mcUsername: ch.mc_username,
        state: expired ? "EXPIRED" : ch.state,
        expiresAt: ch.expires_at,
        consumed: Boolean(ch.consumed_at),
      },
      200,
      cors,
    );
  }

  if (method === "POST" && path === "/auth/identity/verify") {
    const b = await bodyJson(request);
    const cred = b.credential;
    const expectedServerId = String(b.serverId || "").trim();
    const expectedConnId = String(b.connectionId || "").trim();
    const expectedMcUsername = String(b.mcUsername || "").trim();
    if (!cred || typeof cred !== "object") return fail("Missing credential.", 400, cors);

    const kp = await loadOrInitKeypair(ctx);
    const activeKid = await keyIdFromPublicSpki(kp.publicKeyB64);
    if (String(cred.v) !== "2" || String(cred.alg) !== "Ed25519") {
      return fail("Unsupported credential version or algorithm.", 400, cors);
    }
    if (String(cred.kid || "") !== activeKid) {
      return fail("Unknown credential key ID.", 401, cors);
    }
    if (expectedServerId && cred.serverId !== expectedServerId) {
      return fail("Server scope mismatch.", 403, cors);
    }
    if (expectedConnId && cred.connectionId !== expectedConnId) {
      return fail("Connection challenge mismatch.", 403, cors);
    }
    if (expectedMcUsername && String(cred.mcUsername || "").toLowerCase() !== expectedMcUsername.toLowerCase()) {
      return fail("Minecraft username mismatch.", 403, cors);
    }
    if (Date.now() > Number(cred.exp || 0) + 15_000) {
      return fail("Credential expired.", 401, cors);
    }

    const payload = buildV2Payload({
      kid: String(cred.kid),
      iss: String(cred.iss || "abyss-secureauth"),
      serverId: String(cred.serverId),
      connectionId: String(cred.connectionId),
      jti: String(cred.jti),
      accountId: String(cred.accountId),
      abyssUsername: String(cred.abyssUsername),
      mcUsername: String(cred.mcUsername),
      mcUuid: String(cred.mcUuid || ""),
      sessionId: String(cred.sessionId || ""),
      deviceId: String(cred.deviceId || ""),
      method: String(cred.method || "mod"),
      iat: Number(cred.iat),
      exp: Number(cred.exp),
    });

    const pubCrypto = await crypto.subtle.importKey("spki", base64ToBytes(kp.publicKeyB64), { name: "Ed25519" }, false, ["verify"]);
    const validSig = await crypto.subtle.verify(
      { name: "Ed25519" },
      pubCrypto,
      b64UrlToBytes(String(cred.sig || "")),
      new TextEncoder().encode(payload),
    );
    if (!validSig) {
      return fail("Invalid credential signature.", 401, cors);
    }

    const consumed = await rpcCall(ctx, "consume_auth_credential", { p_jti: String(cred.jti) });
    if (!consumed?.ok) {
      const code = String(consumed?.code || "INVALID");
      const status = code === "REPLAY" ? 409 : code === "REVOKED" || code === "SESSION_REVOKED" ? 403 : 401;
      return response({ ok: false, error: code }, status, cors);
    }

    return response({ ok: true, verified: true, identity: consumed }, 200, cors);
  }

  if (method === "POST" && path === "/auth/security/event") {
    const b = await bodyJson(request);
    const serverId = String(b.serverId || "unknown").slice(0, 64);
    const outcome = ["AUTHENTICATED", "REJECTED", "EXPIRED", "REVOKED", "MISMATCH", "DISCONNECTED", "RATE_LIMITED", "FAILED"].includes(String(b.outcome))
      ? String(b.outcome)
      : "FAILED";
    const source = ["launcher", "mod", "dual", "website", "official", "none"].includes(String(b.source))
      ? String(b.source)
      : "none";
    const rawIp = String(b.ip || "").trim();
    const ipHash = rawIp ? await sha256Hex(rawIp) : null;

    await db(
      "auth_attempts",
      {},
      "POST",
      {
        server_id: serverId,
        connection_id: b.connectionId ? String(b.connectionId).slice(0, 80) : null,
        ip_hash: ipHash,
        mc_username: b.mcUsername ? String(b.mcUsername).slice(0, 24) : null,
        account_id: UUID_RE.test(String(b.accountId || "")) ? String(b.accountId) : null,
        source,
        outcome,
        reason: b.reason ? String(b.reason).slice(0, 200) : null,
        latency_ms: Number.isFinite(Number(b.latencyMs)) ? Math.max(0, Math.min(60000, Math.round(Number(b.latencyMs)))) : null,
      },
      "return=minimal",
    );
    return response({ ok: true }, 202, cors);
  }

  return null;
}

// ---------- Authenticated SecureAuth Routes (valid Supabase user JWT required) ----------
export async function handleSecureAuthAuthenticated(
  ctx: ServerAuthContext & { method: string; path: string; request: Request; me: any; who: any },
): Promise<Response | null> {
  const { method, path, request, me, who, cors, response, fail, db, bodyJson, nowIso } = ctx;
  if (!path.startsWith("/auth/")) return null;

  const acct = await ensureAuthAccount(ctx, me.id);

  if (method === "POST" && path === "/auth/device/register") {
    const b = await bodyJson(request);
    const deviceName = String(b.deviceName || "Unknown Device").replace(/[\r\n\t]/g, " ").trim().slice(0, 80) || "Unknown Device";
    const deviceType = ["launcher_pc", "launcher_android", "mod_fabric", "mod_forge", "website", "other"].includes(String(b.deviceType))
      ? String(b.deviceType)
      : "other";
    const fpHash = b.fingerprint ? await sha256Hex(String(b.fingerprint).slice(0, 256)) : null;

    const created = (
      await db(
        "auth_devices",
        {},
        "POST",
        {
          account_id: me.id,
          device_name: deviceName,
          device_type: deviceType,
          fingerprint_hash: fpHash,
          last_seen_at: nowIso(),
        },
        "return=representation",
      )
    )[0];
    await audit(ctx, "device_registered", { actorId: me.id, targetRef: created.id, metadata: { deviceType } });
    return response({ ok: true, device: { id: created.id, name: created.device_name, type: created.device_type, createdAt: created.created_at } }, 201, cors);
  }

  if (method === "POST" && path === "/auth/device/revoke") {
    const b = await bodyJson(request);
    const deviceId = String(b.deviceId || "").trim();
    if (!UUID_RE.test(deviceId)) return fail("Invalid deviceId.", 400, cors);
    const rows = await db(
      "auth_devices",
      { id: `eq.${deviceId}`, account_id: `eq.${me.id}` },
      "PATCH",
      { revoked_at: nowIso() },
      "return=representation",
    );
    if (!rows[0]) return fail("Device not found.", 404, cors);
    await db("auth_sessions", { device_id: `eq.${deviceId}`, account_id: `eq.${me.id}`, revoked_at: "is.null" }, "PATCH", { revoked_at: nowIso() }, "return=minimal");
    await db("auth_credentials", { device_id: `eq.${deviceId}`, account_id: `eq.${me.id}`, revoked_at: "is.null" }, "PATCH", { revoked_at: nowIso() }, "return=minimal");
    await audit(ctx, "device_revoked", { actorId: me.id, severity: "warn", targetRef: deviceId });
    return response({ ok: true }, 200, cors);
  }

  if (method === "POST" && path === "/auth/session/create") {
    const b = await bodyJson(request);
    const source = ["launcher", "mod", "website", "official"].includes(String(b.source)) ? String(b.source) : "website";
    const tokenHash = await sha256Hex(String(who.token));
    let deviceId = UUID_RE.test(String(b.deviceId || "")) ? String(b.deviceId) : null;

    if (!deviceId && b.deviceName) {
      const dev = (
        await db(
          "auth_devices",
          {},
          "POST",
          {
            account_id: me.id,
            device_name: String(b.deviceName).slice(0, 80),
            device_type: ["launcher_pc", "launcher_android", "mod_fabric", "mod_forge", "website", "other"].includes(String(b.deviceType))
              ? String(b.deviceType)
              : (source === "launcher" ? "launcher_pc" : source === "mod" ? "mod_fabric" : "website"),
            last_seen_at: nowIso(),
          },
          "return=representation",
        )
      )[0];
      deviceId = dev?.id || null;
    }

    const existing = (await db("auth_sessions", { token_hash: `eq.${tokenHash}`, select: "*", limit: "1" }))[0];
    let sess = existing;
    if (existing) {
      sess = (await db("auth_sessions", { id: `eq.${existing.id}` }, "PATCH", { last_seen_at: nowIso(), ...(deviceId ? { device_id: deviceId } : {}) }, "return=representation"))[0];
    } else {
      sess = (
        await db(
          "auth_sessions",
          {},
          "POST",
          {
            account_id: me.id,
            device_id: deviceId,
            source,
            token_hash: tokenHash,
            client_version: b.clientVersion ? String(b.clientVersion).slice(0, 32) : null,
            expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
            last_seen_at: nowIso(),
          },
          "return=representation",
        )
      )[0];
    }
    await db("auth_accounts", { id: `eq.${me.id}` }, "PATCH", { last_login_at: nowIso(), updated_at: nowIso() }, "return=minimal");
    return response({ ok: true, session: { id: sess.id, source: sess.source, deviceId: sess.device_id, expiresAt: sess.expires_at, revoked: Boolean(sess.revoked_at) }, role: acct.role }, 201, cors);
  }

  if (method === "GET" && path === "/auth/sessions") {
    const [sessions, devices, identities] = await Promise.all([
      db("auth_sessions", { account_id: `eq.${me.id}`, select: "id,device_id,source,client_version,expires_at,revoked_at,last_seen_at,created_at", order: "last_seen_at.desc", limit: "30" }),
      db("auth_devices", { account_id: `eq.${me.id}`, select: "id,device_name,device_type,revoked_at,last_seen_at,created_at", order: "last_seen_at.desc", limit: "30" }),
      db("auth_identities", { account_id: `eq.${me.id}`, select: "id,route,server_scope,mc_username,mc_uuid,verified,verified_at", order: "created_at.desc", limit: "30" }),
    ]);
    return response({ ok: true, role: acct.role, status: acct.status, sessions, devices, identities }, 200, cors);
  }

  if (method === "POST" && path === "/auth/session/revoke") {
    const b = await bodyJson(request);
    if (b.all === true) {
      await db("auth_sessions", { account_id: `eq.${me.id}`, revoked_at: "is.null" }, "PATCH", { revoked_at: nowIso() }, "return=minimal");
      await db("auth_credentials", { account_id: `eq.${me.id}`, revoked_at: "is.null" }, "PATCH", { revoked_at: nowIso() }, "return=minimal");
      await audit(ctx, "all_sessions_revoked", { actorId: me.id, severity: "warn" });
      return response({ ok: true, revokedAll: true }, 200, cors);
    }
    const sid = String(b.sessionId || "").trim();
    const targetFilter = UUID_RE.test(sid)
      ? { id: `eq.${sid}`, account_id: `eq.${me.id}` }
      : { token_hash: `eq.${await sha256Hex(String(who.token))}`, account_id: `eq.${me.id}` };
    const rows = await db("auth_sessions", targetFilter, "PATCH", { revoked_at: nowIso() }, "return=representation");
    if (rows[0]) {
      await db("auth_credentials", { session_id: `eq.${rows[0].id}`, revoked_at: "is.null" }, "PATCH", { revoked_at: nowIso() }, "return=minimal");
      await audit(ctx, "session_revoked", { actorId: me.id, targetRef: rows[0].id });
    }
    return response({ ok: true, revoked: rows.length }, 200, cors);
  }

  if (method === "POST" && path === "/auth/credential/issue") {
    const b = await bodyJson(request);
    const serverId = String(b.serverId || "").trim();
    const connectionId = String(b.connectionId || b.nonce || "").trim();
    const mcUsername = String(b.mcUsername || "").trim();
    const rawUuid = String(b.mcUuid || "").trim();
    const mcUuid = UUID_RE.test(rawUuid) ? rawUuid.toLowerCase() : "";
    const authMethod = (["launcher", "mod", "website", "official"].includes(String(b.method)) ? String(b.method) : "mod") as "launcher" | "mod" | "website" | "official";
    const deviceId = UUID_RE.test(String(b.deviceId || "")) ? String(b.deviceId) : null;

    if (!SERVER_ID_RE.test(serverId)) return fail("Invalid serverId.", 400, cors);
    if (!NONCE_RE.test(connectionId) && !CONN_ID_RE.test(connectionId)) return fail("Invalid connectionId or nonce.", 400, cors);
    if (!MC_NAME_RE.test(mcUsername)) return fail("Invalid mcUsername.", 400, cors);

    // Ensure non-revoked session record tracks this credential
    const tokenHash = await sha256Hex(String(who.token));
    let sess = (await db("auth_sessions", { token_hash: `eq.${tokenHash}`, select: "id,revoked_at,device_id", limit: "1" }))[0];
    if (sess?.revoked_at) return fail("Your session has been revoked. Please sign in again.", 403, cors);
    if (!sess) {
      sess = (
        await db(
          "auth_sessions",
          {},
          "POST",
          {
            account_id: me.id,
            device_id: deviceId,
            source: authMethod,
            token_hash: tokenHash,
            expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
            last_seen_at: nowIso(),
          },
          "return=representation",
        )
      )[0];
    }

    const issued = await issueV2Credential(ctx, {
      me,
      serverId,
      connectionId,
      mcUsername,
      mcUuid,
      method: authMethod,
      sessionId: sess?.id || null,
      deviceId: deviceId || sess?.device_id || null,
      route: authMethod === "official" ? "microsoft" : "abyss",
    });
    if ("error" in issued) {
      await audit(ctx, "credential_denied", { actorId: me.id, severity: "warn", serverId, targetRef: mcUsername, metadata: { reason: issued.error, method: authMethod } });
      return fail(issued.error, issued.status, cors);
    }
    return response({ ok: true, ...issued }, 200, cors);
  }

  if (method === "POST" && path === "/auth/challenge/verify") {
    const b = await bodyJson(request);
    const code = String(b.code || "").trim().toUpperCase();
    if (!/^[A-Z0-9-]{6,16}$/.test(code)) return fail("Enter a valid connection code (e.g. AB7K-9M2P).", 400, cors);

    const ch = (await db("auth_challenges", { code: `eq.${code}`, select: "*", limit: "1" }))[0];
    if (!ch) return fail("Connection code not found.", 404, cors);
    if (ch.consumed_at) return fail("This connection code was already used.", 409, cors);
    if (new Date(ch.expires_at).getTime() <= Date.now()) {
      await db("auth_challenges", { id: `eq.${ch.id}` }, "PATCH", { state: "EXPIRED", updated_at: nowIso() }, "return=minimal");
      return fail("This connection code has expired. Reconnect to get a new code.", 410, cors);
    }
    if (ch.state === "REVOKED" || ch.state === "FAILED") {
      return fail("This connection challenge is no longer valid.", 409, cors);
    }

    // Check active session (not revoked)
    const tokenHash = await sha256Hex(String(who.token));
    let sess = (await db("auth_sessions", { token_hash: `eq.${tokenHash}`, select: "id,revoked_at", limit: "1" }))[0];
    if (sess?.revoked_at) return fail("Your session has been revoked. Please sign in again.", 403, cors);
    if (!sess) {
      sess = (
        await db(
          "auth_sessions",
          {},
          "POST",
          {
            account_id: me.id,
            source: "website",
            token_hash: tokenHash,
            expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
            last_seen_at: nowIso(),
          },
          "return=representation",
        )
      )[0];
    }

    const issued = await issueV2Credential(ctx, {
      me,
      serverId: ch.server_id,
      connectionId: ch.connection_id,
      mcUsername: ch.mc_username,
      mcUuid: ch.mc_uuid || "",
      method: "website",
      sessionId: sess?.id || null,
      route: "abyss",
    });
    if ("error" in issued) {
      await db("auth_challenges", { id: `eq.${ch.id}` }, "PATCH", { state: "FAILED", error_message: issued.error, updated_at: nowIso() }, "return=minimal");
      await audit(ctx, "challenge_verify_failed", { actorId: me.id, severity: "warn", serverId: ch.server_id, targetRef: ch.mc_username, metadata: { reason: issued.error } });
      return fail(issued.error, issued.status, cors);
    }

    // Atomic state update ONLY while not yet consumed/expired
    const updated = await db(
      "auth_challenges",
      { id: `eq.${ch.id}`, consumed_at: "is.null", state: "in.(WAITING_FOR_LOGIN,ACCOUNT_VERIFIED)" },
      "PATCH",
      {
        state: "SUCCESS",
        verified_account_id: me.id,
        verified_session_id: sess?.id || null,
        issued_ticket_json: issued.credential,
        updated_at: nowIso(),
      },
      "return=representation",
    );
    if (!updated[0]) return fail("Connection challenge already processed.", 409, cors);

    await audit(ctx, "challenge_verified", { actorId: me.id, serverId: ch.server_id, targetRef: ch.mc_username, metadata: { code } });
    return response(
      {
        ok: true,
        state: "SUCCESS",
        code,
        serverName: ch.server_name,
        mcUsername: ch.mc_username,
        abyssUsername: me.username,
        message: "Verified! Return to Minecraft — you are joining automatically.",
      },
      200,
      cors,
    );
  }

  // ---------- Admin RBAC Dashboard & Restrictions ----------
  if (path === "/auth/dashboard" || path.startsWith("/auth/admin/")) {
    if (acct.role !== "admin") {
      return fail("Admin role required.", 403, cors);
    }

    if (method === "GET" && path === "/auth/dashboard") {
      const now = nowIso();
      const [accounts, activeSessions, devices, pendingChallenges, attempts, restrictions, revokedSessions, audits] = await Promise.all([
        db("auth_accounts", { select: "id,role,status,last_login_at,created_at", limit: "500" }),
        db("auth_sessions", { revoked_at: "is.null", expires_at: `gt.${now}`, select: "id,source,last_seen_at", limit: "500" }),
        db("auth_devices", { revoked_at: "is.null", select: "id,device_type", limit: "500" }),
        db("auth_challenges", { state: "in.(WAITING_FOR_LOGIN,ACCOUNT_VERIFIED,VERIFYING_CONNECTION)", expires_at: `gt.${now}`, select: "id,code,server_name,mc_username,state,expires_at", limit: "100" }),
        db("auth_attempts", { select: "id,server_id,mc_username,source,outcome,reason,latency_ms,created_at", order: "created_at.desc", limit: "100" }),
        db("auth_restrictions", { active: "eq.true", select: "id,target_type,target_value,reason,strikes,expires_at,created_at", order: "created_at.desc", limit: "100" }),
        db("auth_sessions", { revoked_at: "not.is.null", select: "id", limit: "500" }),
        db("auth_audit_logs", { select: "id,event_type,severity,server_id,target_ref,metadata,created_at", order: "created_at.desc", limit: "50" }),
      ]);

      const methodCounts: Record<string, number> = { launcher: 0, mod: 0, dual: 0, website: 0, official: 0, none: 0 };
      let latencySum = 0, latencyCount = 0, failedAttempts = 0, suspiciousEvents = 0;
      for (const a of attempts) {
        if (a.source && methodCounts[a.source] !== undefined) methodCounts[a.source]++;
        if (Number.isFinite(Number(a.latency_ms)) && Number(a.latency_ms) > 0) { latencySum += Number(a.latency_ms); latencyCount++; }
        if (a.outcome !== "AUTHENTICATED") failedAttempts++;
        if (["MISMATCH", "REVOKED", "RATE_LIMITED"].includes(String(a.outcome))) suspiciousEvents++;
      }

      return response(
        {
          ok: true,
          summary: {
            totalAccounts: accounts.length,
            activeSessions: activeSessions.length,
            revokedSessions: revokedSessions.length,
            registeredDevices: devices.length,
            pendingLimbo: pendingChallenges.length,
            failedAttempts,
            suspiciousEvents,
            activeRestrictions: restrictions.length,
            avgLatencyMs: latencyCount > 0 ? Math.round(latencySum / latencyCount) : 0,
            methodCounts,
          },
          pendingChallenges,
          recentAttempts: attempts,
          restrictions,
          auditLogs: audits,
          apiHealth: { ok: true, version: "2.0.0", ts: Date.now() },
        },
        200,
        cors,
      );
    }

    if (method === "POST" && path === "/auth/admin/restrict") {
      const b = await bodyJson(request);
      const targetType = ["ip_hash", "account", "mc_username"].includes(String(b.targetType)) ? String(b.targetType) : "account";
      const targetValue = String(b.targetValue || "").trim().slice(0, 128);
      const reason = String(b.reason || "Restricted by admin").trim().slice(0, 200);
      const durationMin = Number(b.durationMinutes || 0);
      const expiresAt = durationMin > 0 ? new Date(Date.now() + durationMin * 60_000).toISOString() : null;
      if (!targetValue) return fail("Missing targetValue.", 400, cors);

      await db(
        "auth_restrictions",
        {},
        "POST",
        { target_type: targetType, target_value: targetType === "mc_username" ? targetValue.toLowerCase() : targetValue, reason, active: true, expires_at: expiresAt, created_by: me.id },
        "resolution=merge-duplicates,return=minimal",
      );
      await audit(ctx, "admin_restriction_added", { actorId: me.id, severity: "warn", targetRef: targetValue, metadata: { targetType, durationMin } });
      return response({ ok: true }, 201, cors);
    }

    if (method === "POST" && path === "/auth/admin/unrestrict") {
      const b = await bodyJson(request);
      const id = String(b.id || "").trim();
      if (!UUID_RE.test(id)) return fail("Invalid restriction id.", 400, cors);
      await db("auth_restrictions", { id: `eq.${id}` }, "PATCH", { active: false }, "return=minimal");
      await audit(ctx, "admin_restriction_removed", { actorId: me.id, targetRef: id });
      return response({ ok: true }, 200, cors);
    }
  }

  return fail("Not found.", 404, cors);
}
