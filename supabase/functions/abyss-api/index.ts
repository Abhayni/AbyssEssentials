import { handleMultiplayerRoute } from "./multiplayer.ts";
import { handleServerAuthPublicKey, handleServerAuthTicket } from "./server_auth.ts";
import { handleSecureAuthPublic, handleSecureAuthAuthenticated } from "./secure_auth.ts";

const TTL = 75_000;
const BASE = (Deno.env.get("SUPABASE_URL") || "").replace(/\/$/, "");
const publishableKeys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") || "{}");
const secretKeys = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
const PUBLISHABLE = publishableKeys.default || Deno.env.get("SUPABASE_ANON_KEY") || "";
const SECRET = secretKeys.default || Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
const PORTAL_URL = `${BASE}/functions/v1/abyss-api`;
const WEB_URL = "https://abhayni.github.io/abyss-accounts/";
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const USERNAME_RE = /^[A-Za-z0-9_]{3,24}$/;

const allowedOrigins = new Set([
  "https://abhayni.github.io",
  "https://abyss-essentials-web.pages.dev",
  "http://127.0.0.1:5180",
  "http://localhost:5180",
  "http://localhost:5173",
  "http://127.0.0.1:5173",
  "http://localhost:4173",
]);

function corsHeaders(origin: string): Record<string, string> {
  if (!origin) return {};
  const allowed =
    allowedOrigins.has(origin) ||
    /^https:\/\/[a-z0-9-]+\.abyss-essentials-web\.pages\.dev$/.test(origin) ||
    /^http:\/\/(localhost|127\.0\.0\.1)(:\d{2,5})?$/.test(origin);
  if (!allowed) return {};
  return {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Headers": "Authorization, Content-Type, apikey, x-client-info, x-abyss-poll-token",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Vary": "Origin",
  };
}

function response(data: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...headers },
  });
}
function fail(message: string, status = 400, headers: HeadersInit = {}) {
  return response({ error: message }, status, headers);
}
function nowIso() {
  return new Date().toISOString();
}
function alive(value: unknown) {
  return value ? Date.now() - new Date(String(value)).getTime() <= TTL : false;
}
function normalUsername(value: unknown) {
  const username = String(value || "").trim();
  if (!USERNAME_RE.test(username)) {
    throw new Error("Username must be 3–24 letters, numbers, or underscores.");
  }
  return username;
}
function canonical(a: string, b: string) {
  return a < b ? [a, b] : [b, a];
}
function safeRef(value: unknown) {
  return /^[A-Za-z0-9_-]{3,64}$/.test(String(value || "").trim());
}

async function db(table: string, query: Record<string, string> = {}, method = "GET", body?: unknown, prefer?: string) {
  if (!BASE || !SECRET) throw new Error("Supabase server configuration is missing.");
  const params = new URLSearchParams(query);
  const res = await fetch(`${BASE}/rest/v1/${table}${params.size ? `?${params}` : ""}`, {
    method,
    headers: {
      apikey: SECRET,
      Authorization: `Bearer ${SECRET}`,
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...(prefer ? { Prefer: prefer } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(8_000),
  });
  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`Database request failed (${res.status}): ${errText.slice(0, 160)}`);
  }
  if (res.status === 204) return [];
  const text = await res.text();
  return text ? JSON.parse(text) : [];
}

let cachedTurnCfg: { keyId: string; apiToken: string; expiresAt: number } | null = null;
async function loadTurnConfig(): Promise<{ keyId: string; apiToken: string }> {
  const envId = (Deno.env.get("CLOUDFLARE_TURN_KEY_ID") || "").trim();
  const envTok = (Deno.env.get("CLOUDFLARE_TURN_API_TOKEN") || "").trim();
  if (envId && envTok) return { keyId: envId, apiToken: envTok };
  if (cachedTurnCfg && Date.now() < cachedTurnCfg.expiresAt) {
    return { keyId: cachedTurnCfg.keyId, apiToken: cachedTurnCfg.apiToken };
  }
  try {
    const res = await fetch(`${BASE}/rest/v1/rpc/get_abyss_turn_config`, {
      method: "POST",
      headers: { apikey: SECRET, Authorization: `Bearer ${SECRET}`, "Content-Type": "application/json" },
      body: "{}",
      signal: AbortSignal.timeout(4_000),
    });
    if (res.ok) {
      const data = await res.json();
      const keyId = String(data?.keyId || "").trim();
      const apiToken = String(data?.apiToken || "").trim();
      if (data?.configured && keyId && apiToken) {
        cachedTurnCfg = { keyId, apiToken, expiresAt: Date.now() + 5 * 60_000 };
        return { keyId, apiToken };
      }
    }
  } catch {
    // Vault fallback unavailable — treat TURN as unconfigured cleanly.
  }
  cachedTurnCfg = { keyId: "", apiToken: "", expiresAt: Date.now() + 30_000 };
  return { keyId: "", apiToken: "" };
}

async function authFetch(subPath: string, method = "GET", body?: unknown, bearerToken?: string) {
  const headers: Record<string, string> = {
    apikey: PUBLISHABLE,
    ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
    ...(bearerToken ? { Authorization: `Bearer ${bearerToken}` } : {}),
  };
  const res = await fetch(`${BASE}/auth/v1/${subPath}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(10_000),
  });
  const data = await res.json().catch(() => ({}));
  return { ok: res.ok, status: res.status, data };
}

async function identity(request: Request) {
  const token = /^Bearer\s+([A-Za-z0-9._-]+)$/i.exec(request.headers.get("authorization") || "")?.[1];
  if (!token) return null;
  const res = await authFetch("user", "GET", undefined, token);
  if (!res.ok || !res.data?.id) return null;
  return {
    id: String(res.data.id),
    email: String(res.data.email || ""),
    metadata: res.data.user_metadata || {},
    token,
  };
}

async function bodyJson(request: Request) {
  const raw = await request.text();
  if (raw.length > 16_384) throw new Error("Request is too large.");
  try {
    return raw ? JSON.parse(raw) : {};
  } catch {
    throw new Error("Request body must be valid JSON.");
  }
}

function view(user: any, presence: any, self = false) {
  const live = alive(presence?.heartbeat_at);
  const status = live && (self || !user.invisible) ? presence.status : "offline";
  const out: any = {
    id: user.id,
    uid: user.id,
    username: user.username,
    abyssId: user.abyss_id,
    mcUuid: user.mc_uuid || null,
    skinUrl: user.skin_url || null,
    status,
    online: status !== "offline",
    inGame: status === "in_game",
    serverIp: status === "in_game" && (self || user.share_server) ? presence?.server_ip || null : null,
    mcVersion: status === "in_game" ? presence?.mc_version || null : null,
  };
  if (self) {
    out.invisible = Boolean(user.invisible);
    out.shareServer = Boolean(user.share_server);
    out.email = user.email || null;
  }
  return out;
}

async function getUser(id: string) {
  return (await db("users", { id: `eq.${id}`, select: "*", limit: "1" }))[0] || null;
}

async function getUserByIdentifier(identifier: string) {
  const raw = identifier.trim();
  if (!raw) return null;
  if (EMAIL_RE.test(raw)) {
    return (await db("users", { email: `ilike.${raw}`, select: "*", limit: "1" }))[0] || null;
  }
  if (/^ABY-[A-Z0-9]{4}-[A-Z0-9]{4}$/i.test(raw)) {
    return (await db("users", { abyss_id: `ilike.${raw}`, select: "*", limit: "1" }))[0] || null;
  }
  if (safeRef(raw)) {
    return (await db("users", { username_key: `eq.${raw.toLowerCase()}`, select: "*", limit: "1" }))[0] || null;
  }
  return null;
}

async function getPresence(ids: string[]) {
  if (!ids.length) return new Map();
  const rows = await db("presence", { user_id: `in.(${ids.join(",")})`, select: "*" });
  return new Map(rows.map((row: any) => [row.user_id, row]));
}

async function fullProfile(user: any, self = false) {
  const presence = (await getPresence([user.id])).get(user.id);
  return view(user, presence, self);
}

async function createProfile(identityObj: { id: string; email: string; metadata: any }, rawUsername: unknown) {
  const username = normalUsername(rawUsername);
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const part = () => Array.from(crypto.getRandomValues(new Uint8Array(4)), (v) => alphabet[v % alphabet.length]).join("");
  const profile = {
    id: identityObj.id,
    email: identityObj.email,
    abyss_id: `ABY-${part()}-${part()}`,
    username,
    username_key: username.toLowerCase(),
  };
  const created = await db("users", {}, "POST", profile, "return=representation");
  return created[0];
}

async function isFriend(a: string, b: string) {
  const [low, high] = canonical(a, b);
  return (await db("friendships", { user_low: `eq.${low}`, user_high: `eq.${high}`, select: "user_low", limit: "1" })).length > 0;
}

async function notify(userId: string, kind: string, title: string, text: string) {
  await db("notifications", {}, "POST", { user_id: userId, kind, title, body: text.slice(0, 240) }, "return=minimal");
}

async function bootstrap(uid: string) {
  const me = await getUser(uid);
  if (!me) return null;
  const now = nowIso();
  const links = await db("friendships", { or: `(user_low.eq.${uid},user_high.eq.${uid})`, select: "user_low,user_high" });
  const friendIds = links.map((link: any) => (link.user_low === uid ? link.user_high : link.user_low));
  const profiles = friendIds.length ? await db("users", { id: `in.(${friendIds.join(",")})`, select: "*" }) : [];
  const presences = await getPresence([uid, ...friendIds]);
  const unread = friendIds.length ? await db("messages", { to_uid: `eq.${uid}`, read_at: "is.null", select: "from_uid" }) : [];
  const messages = friendIds.length
    ? await db("messages", {
        or: `(from_uid.eq.${uid},to_uid.eq.${uid})`,
        select: "from_uid,to_uid,body,created_at",
        order: "created_at.desc",
        limit: "200",
      })
    : [];
  const friends = profiles
    .map((friend: any) => {
      const last = messages.find((m: any) => m.from_uid === friend.id || m.to_uid === friend.id);
      return {
        ...view(friend, presences.get(friend.id)),
        unreadCount: unread.filter((m: any) => m.from_uid === friend.id).length,
        lastMessage: last?.body || null,
      };
    })
    .sort((a: any, b: any) => Number(b.inGame) - Number(a.inGame) || Number(b.online) - Number(a.online) || a.username.localeCompare(b.username));

  const [incomingRows, outgoingRows, notes, worldInvRows] = await Promise.all([
    db("friend_requests", { to_uid: `eq.${uid}`, status: "eq.pending", select: "*", order: "created_at.desc" }),
    db("friend_requests", { from_uid: `eq.${uid}`, status: "eq.pending", select: "*", order: "created_at.desc" }),
    db("notifications", { user_id: `eq.${uid}`, select: "id,kind,title,body,created_at,read_at", order: "created_at.desc", limit: "50" }),
    db("world_invitations", { recipient_uid: `eq.${uid}`, status: "eq.pending", expires_at: `gt.${now}`, select: "*", order: "created_at.desc", limit: "20" }),
  ]);

  const requestIds = [
    ...incomingRows.map((r: any) => r.from_uid),
    ...outgoingRows.map((r: any) => r.to_uid),
    ...worldInvRows.map((i: any) => i.host_uid),
  ];
  const uniqueIds = Array.from(new Set(requestIds));
  const requestUsers = uniqueIds.length ? await db("users", { id: `in.(${uniqueIds.join(",")})`, select: "*" }) : [];
  const requestPresence = await getPresence(uniqueIds);
  const requestUser = (id: string) => requestUsers.find((u: any) => u.id === id);

  const worldSessionIds = Array.from(new Set(worldInvRows.map((i: any) => i.session_id).filter(Boolean)));
  const worldSessions = worldSessionIds.length
    ? await db("world_sessions", { id: `in.(${worldSessionIds.join(",")})`, status: "in.(starting,active,paused)", select: "*" })
    : [];
  const wsMap = new Map<string, any>(worldSessions.map((s: any) => [s.id, s]));

  const incoming = incomingRows.map((r: any) => {
    const u = requestUser(r.from_uid);
    return { id: r.id, fromUid: r.from_uid, fromUsername: u?.username, fromAbyssId: u?.abyss_id, from: u ? view(u, requestPresence.get(u.id)) : null, createdAt: r.created_at };
  });
  const outgoing = outgoingRows.map((r: any) => {
    const u = requestUser(r.to_uid);
    return { id: r.id, toUid: r.to_uid, toUsername: u?.username, toAbyssId: u?.abyss_id, to: u ? view(u, requestPresence.get(u.id)) : null, createdAt: r.created_at };
  });
  const worldInvites = worldInvRows
    .filter((i: any) => wsMap.has(i.session_id))
    .map((i: any) => {
      const s = wsMap.get(i.session_id);
      const h = requestUser(i.host_uid);
      return {
        id: i.id,
        sessionId: i.session_id,
        hostUid: i.host_uid,
        hostName: h?.username || "Friend",
        fromUsername: h?.username || "Friend",
        worldName: s?.world_name || "Friend's World",
        mcVersion: s?.mc_version || "",
        privacy: s?.privacy || "invite-only",
        maxPlayers: s?.max_players || 5,
        status: i.status,
        expiresAt: i.expires_at,
        createdAt: i.created_at,
      };
    });

  return {
    profile: view(me, presences.get(uid), true),
    friends,
    incoming,
    outgoing,
    worldInvites,
    notifications: notes.map((n: any) => ({ id: n.id, kind: n.kind, title: n.title, body: n.body, createdAt: n.created_at, readAt: n.read_at })),
    unreadNotifs: notes.filter((n: any) => !n.read_at).length,
    messagesByPeer: {},
    catalog: [],
    ownedIds: [],
    equipped: {},
    coins: 0,
    freeAccess: true,
    portalUrl: PORTAL_URL,
  };
}

Deno.serve(async (request: Request) => {
  const origin = request.headers.get("origin") || "";
  const cors = corsHeaders(origin);
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });

  const url = new URL(request.url);
  const functionMarker = "/abyss-api";
  const functionIndex = url.pathname.indexOf(functionMarker);
  const path = functionIndex >= 0 ? url.pathname.slice(functionIndex + functionMarker.length) : url.pathname;
  const method = request.method;

  try {
    // ---------- Public Health & Config ----------
    if (method === "GET" && (path === "/api/health" || path === "/health" || path === "" || path === "/")) {
      return response(
        { ok: true, service: "abyss-social-api", provider: "supabase", version: "0.8.0", portalUrl: PORTAL_URL, webUrl: WEB_URL, free: true },
        200,
        cors,
      );
    }
    if (method === "GET" && path === "/api/world-share/health") {
      const turnCfg = await loadTurnConfig();
      const turnConfigured = Boolean(turnCfg.keyId && turnCfg.apiToken);
      return response(
        {
          ok: true,
          service: "abyss-social-api",
          provider: "supabase",
          version: "0.8.0",
          p2pEnabled: true,
          maxFreePlayers: 5,
          relayAvailable: false,
          turnConfigured,
          turnProvider: "cloudflare-realtime",
          freeTurnGbPerMonth: 1000,
          mode: turnConfigured ? "p2p-stun-turn" : "p2p-stun-only",
          signaling: "supabase-realtime-broadcast",
          stunServers: ["stun.cloudflare.com:3478", "stun.l.google.com:19302", "stun1.l.google.com:19302"],
        },
        200,
        cors,
      );
    }
    if (method === "GET" && path === "/api/server-auth/public-key") {
      return await handleServerAuthPublicKey({ baseUrl: BASE, serviceSecret: SECRET, cors, db, bodyJson, response, fail, nowIso });
    }
    if (path.startsWith("/auth/")) {
      const pubAuthRes = await handleSecureAuthPublic({
        baseUrl: BASE, serviceSecret: SECRET, cors, db, bodyJson, response, fail, nowIso,
        method, path, url, request, identity, getUser, authFetch,
      });
      if (pubAuthRes) return pubAuthRes;
    }
    if (method === "GET" && path === "/api/public/config") {
      return response({ ok: true, provider: "supabase", portalUrl: PORTAL_URL, supabaseUrl: BASE, webUrl: WEB_URL, free: true, downloads: {} }, 200, cors);
    }
    if (method === "GET" && path === "/api/public/catalog") {
      return response({ ok: true, items: [], free: true, note: "All 227 cosmetics are free and bundled directly in Abyss Launcher & Abyss Essentials." }, 200, cors);
    }
    if (method === "GET" && path.startsWith("/api/public/username-check/")) {
      const candidate = decodeURIComponent(path.slice("/api/public/username-check/".length)).trim();
      if (!USERNAME_RE.test(candidate)) {
        return response({ available: false, reason: "Use 3–24 letters, numbers, or underscore (_)." }, 200, cors);
      }
      const existing = await db("users", { username_key: `eq.${candidate.toLowerCase()}`, select: "id", limit: "1" });
      return response({ available: existing.length === 0, reason: existing.length === 0 ? "Available!" : "Already taken." }, 200, cors);
    }

    // ---------- Public Password Auth / Signup / Refresh / Reset ----------
    if (method === "POST" && path === "/api/launcher/register") {
      const existingAuth = await identity(request);
      const body = await bodyJson(request);
      if (existingAuth) {
        let profile = await getUser(existingAuth.id);
        if (!profile) profile = await createProfile(existingAuth, body.username || existingAuth.metadata?.username);
        return response({ ok: true, token: existingAuth.token, portalUrl: PORTAL_URL, profile: await fullProfile(profile, true) }, 201, cors);
      }
      const email = String(body.email || "").trim().toLowerCase();
      const password = String(body.password || "");
      const username = normalUsername(body.username);
      if (!EMAIL_RE.test(email)) return fail("Enter a valid email address.", 400, cors);
      if (password.length < 6 || password.length > 128) return fail("Password must be at least 6 characters.", 400, cors);

      const taken = await db("users", { username_key: `eq.${username.toLowerCase()}`, select: "id", limit: "1" });
      if (taken.length > 0) return fail("That username is already taken.", 409, cors);

      const su = await authFetch("signup", "POST", { email, password, data: { username } });
      if (!su.ok) {
        const msg = String(su.data?.msg || su.data?.error_description || su.data?.message || "Could not create account.");
        return fail(msg, su.status >= 400 && su.status < 500 ? su.status : 400, cors);
      }
      const authUser = su.data?.user || su.data;
      const accessToken = su.data?.access_token || su.data?.session?.access_token || null;
      const refreshToken = su.data?.refresh_token || su.data?.session?.refresh_token || null;
      const expiresAt = su.data?.expires_at || (su.data?.expires_in ? Math.floor(Date.now() / 1000) + Number(su.data.expires_in) : null);

      let profile = null;
      if (authUser?.id) {
        profile = await getUser(String(authUser.id));
        if (!profile) {
          profile = await createProfile({ id: String(authUser.id), email, metadata: { username } }, username);
        }
      }
      if (!accessToken) {
        return response(
          {
            ok: true,
            needsEmailConfirmation: true,
            message: "Account created! Check your email inbox to confirm your email, then sign in.",
            portalUrl: PORTAL_URL,
            profile: profile ? await fullProfile(profile, true) : null,
          },
          201,
          cors,
        );
      }
      return response(
        {
          ok: true,
          token: accessToken,
          refreshToken,
          expiresAt,
          portalUrl: PORTAL_URL,
          profile: profile ? await fullProfile(profile, true) : null,
        },
        201,
        cors,
      );
    }

    if (method === "POST" && path === "/api/launcher/login") {
      const existingAuth = await identity(request);
      const body = await bodyJson(request);
      if (existingAuth) {
        let profile = await getUser(existingAuth.id);
        if (!profile && (body.username || existingAuth.metadata?.username)) {
          profile = await createProfile(existingAuth, body.username || existingAuth.metadata.username);
        }
        if (!profile) return fail("Abyss profile not found. Create your profile first.", 404, cors);
        return response({ ok: true, token: existingAuth.token, portalUrl: PORTAL_URL, profile: await fullProfile(profile, true) }, 200, cors);
      }

      const rawId = String(body.identifier || body.email || body.username || "").trim();
      const password = String(body.password || "");
      if (!rawId || !password) return fail("Enter your email / username / Abyss ID and password.", 400, cors);

      let email = "";
      let profile = null;
      if (EMAIL_RE.test(rawId)) {
        email = rawId.toLowerCase();
      } else {
        profile = await getUserByIdentifier(rawId);
        if (!profile?.email) return fail("Invalid login credentials.", 401, cors);
        email = String(profile.email).trim().toLowerCase();
      }

      const tok = await authFetch("token?grant_type=password", "POST", { email, password });
      if (!tok.ok || !tok.data?.access_token) {
        const rawErr = String(tok.data?.error_description || tok.data?.msg || "");
        if (/email not confirmed/i.test(rawErr)) {
          return fail("Please confirm your email address first (check your inbox), then sign in.", 403, cors);
        }
        return fail("Invalid login credentials.", 401, cors);
      }
      const userId = String(tok.data.user?.id || "");
      const metaName = tok.data.user?.user_metadata?.username;
      if (!profile && userId) profile = await getUser(userId);
      if (!profile && userId && metaName) {
        try {
          profile = await createProfile({ id: userId, email, metadata: { username: metaName } }, metaName);
        } catch {
          profile = await getUser(userId);
        }
      }
      if (!profile) return fail("Abyss profile not found. Please complete signup on the Abyss Accounts website.", 404, cors);
      const expiresAt = tok.data?.expires_at || (tok.data?.expires_in ? Math.floor(Date.now() / 1000) + Number(tok.data.expires_in) : null);
      return response(
        {
          ok: true,
          token: tok.data.access_token,
          refreshToken: tok.data.refresh_token || null,
          expiresAt,
          portalUrl: PORTAL_URL,
          profile: await fullProfile(profile, true),
        },
        200,
        cors,
      );
    }

    if (method === "POST" && path === "/api/launcher/refresh") {
      const body = await bodyJson(request);
      const refreshToken = String(body.refreshToken || "").trim();
      if (!refreshToken) return fail("Missing refreshToken.", 400, cors);
      const tok = await authFetch("token?grant_type=refresh_token", "POST", { refresh_token: refreshToken });
      if (!tok.ok || !tok.data?.access_token) return fail("Session expired. Please sign in again.", 401, cors);
      const expiresAt = tok.data?.expires_at || (tok.data?.expires_in ? Math.floor(Date.now() / 1000) + Number(tok.data.expires_in) : null);
      return response({ ok: true, token: tok.data.access_token, refreshToken: tok.data.refresh_token || refreshToken, expiresAt, portalUrl: PORTAL_URL }, 200, cors);
    }

    if (method === "POST" && path === "/api/launcher/reset-password") {
      const body = await bodyJson(request);
      const email = String(body.email || "").trim().toLowerCase();
      if (EMAIL_RE.test(email)) {
        await authFetch("recover", "POST", { email }).catch(() => null);
      }
      return response({ ok: true, message: "If an account exists for that email, a password reset link has been sent." }, 200, cors);
    }

    // ---------- Authenticated Endpoints ----------
    const who = await identity(request);
    if (!who) return fail("Your Supabase login expired. Sign in again.", 401, cors);
    if (method === "POST" && path === "/api/launcher/logout") return response({ ok: true }, 200, cors);

    const me = await getUser(who.id);
    if (!me) return fail("Abyss profile not found. Create your profile first.", 404, cors);

    if (method === "GET" && path === "/api/launcher/bootstrap") {
      const data = await bootstrap(me.id);
      return data ? response(data, 200, cors) : fail("Abyss profile not found.", 404, cors);
    }

    // All cosmetics are 100% free (synced locally in PC/Android launcher & mod)
    if (method === "POST" && (path === "/api/cosmetics/buy" || path === "/api/cosmetics/equip" || path === "/api/cosmetics/favorite")) {
      return response({ ok: true, free: true, coins: 0 }, 200, cors);
    }

    if (method === "POST" && path === "/api/presence") {
      const body = await bodyJson(request);
      const status = ["online", "in_game", "offline"].includes(body.status) ? body.status : "online";
      const source = body.source === "mod" ? "mod" : "launcher";
      const old = (await db("presence", { user_id: `eq.${me.id}`, select: "*", limit: "1" }))[0];
      const keepGame = old?.status === "in_game" && old.source === "mod" && alive(old.heartbeat_at) && source === "launcher" && status !== "offline";
      const invisible = body.invisible === undefined ? Boolean(me.invisible) : Boolean(body.invisible);
      const shareServer = body.shareServer === undefined ? Boolean(me.share_server) : Boolean(body.shareServer);
      await db("users", { id: `eq.${me.id}` }, "PATCH", { invisible, share_server: shareServer }, "return=minimal");
      if (!keepGame) {
        await db(
          "presence",
          {},
          "POST",
          {
            user_id: me.id,
            source,
            status,
            heartbeat_at: nowIso(),
            server_ip: status === "in_game" && shareServer && typeof body.serverIp === "string" ? body.serverIp.slice(0, 255) : null,
            mc_version: status === "in_game" && typeof body.mcVersion === "string" ? body.mcVersion.slice(0, 32) : null,
          },
          "resolution=merge-duplicates,return=minimal",
        );
      }
      const profile = await getUser(me.id);
      return response({ ok: true, presence: await fullProfile(profile, true) }, 200, cors);
    }

    if (method === "GET" && path === "/api/friends/search") {
      const q = String(url.searchParams.get("q") || "").trim().toLowerCase();
      if (q.length < 2 || !/^[a-z0-9_-]+$/.test(q)) return response({ results: [] }, 200, cors);
      const users = await db("users", { or: `(username_key.ilike.*${q}*,abyss_id.ilike.*${q}*)`, id: `neq.${me.id}`, select: "*", limit: "20" });
      const presence = await getPresence(users.map((u: any) => u.id));
      const results = await Promise.all(
        users.map(async (u: any) => {
          const isF = await isFriend(me.id, u.id);
          const out = (await db("friend_requests", { from_uid: `eq.${me.id}`, to_uid: `eq.${u.id}`, status: "eq.pending", select: "id", limit: "1" }))[0];
          const incoming = (await db("friend_requests", { from_uid: `eq.${u.id}`, to_uid: `eq.${me.id}`, status: "eq.pending", select: "id", limit: "1" }))[0];
          return { ...view(u, presence.get(u.id)), isFriend: isF, pendingOut: Boolean(out), pendingIn: Boolean(incoming), requestId: incoming?.id || null };
        }),
      );
      results.sort((a: any, b: any) => Number(b.inGame) - Number(a.inGame) || Number(b.online) - Number(a.online) || a.username.localeCompare(b.username));
      return response({ results }, 200, cors);
    }

    if (method === "POST" && path === "/api/friends/request") {
      const body = await bodyJson(request);
      const ref = String(body.ref || body.username || body.abyssId || "").trim();
      if (!safeRef(ref)) return fail("Player not found.", 404, cors);
      let target = (await db("users", { username_key: `eq.${ref.toLowerCase()}`, select: "*", limit: "1" }))[0];
      target ||= (await db("users", { abyss_id: `ilike.${ref}`, select: "*", limit: "1" }))[0];
      if (!target) return fail("Player not found.", 404, cors);
      if (target.id === me.id) return fail("You can't add yourself.", 400, cors);
      if (await isFriend(me.id, target.id)) return fail("You are already friends.", 409, cors);
      const incoming = (await db("friend_requests", { from_uid: `eq.${target.id}`, to_uid: `eq.${me.id}`, status: "eq.pending", select: "id", limit: "1" }))[0];
      if (incoming) return fail("They already sent you a friend request. Accept it in Requests.", 409, cors);
      const anyRow = (await db("friend_requests", { from_uid: `eq.${me.id}`, to_uid: `eq.${target.id}`, select: "id,status", limit: "1" }))[0];
      if (anyRow?.status === "pending") return response({ request: { id: anyRow.id }, duplicate: true }, 200, cors);
      let created: any;
      if (anyRow) {
        created = (await db("friend_requests", { id: `eq.${anyRow.id}` }, "PATCH", { status: "pending", created_at: nowIso() }, "return=representation"))[0];
      } else {
        created = (await db("friend_requests", {}, "POST", { from_uid: me.id, to_uid: target.id, status: "pending" }, "return=representation"))[0];
      }
      await notify(target.id, "friend_request", "New friend request", `${me.username} sent you a friend request.`);
      return response(
        { request: { id: created.id, from: { id: me.id, username: me.username, abyssId: me.abyss_id }, to: { id: target.id, username: target.username, abyssId: target.abyss_id }, createdAt: created.created_at } },
        201,
        cors,
      );
    }

    if (method === "POST" && path === "/api/friends/respond") {
      const body = await bodyJson(request);
      const action = String(body.action || "");
      if (!["accept", "reject"].includes(action)) return fail("Action must be accept or reject.", 400, cors);
      const req = (await db("friend_requests", { id: `eq.${String(body.requestId || "")}`, to_uid: `eq.${me.id}`, status: "eq.pending", select: "*", limit: "1" }))[0];
      if (!req) return fail("Friend request not found.", 404, cors);
      await db("friend_requests", { id: `eq.${req.id}` }, "PATCH", { status: action === "accept" ? "accepted" : "rejected" }, "return=minimal");
      let friend = null;
      if (action === "accept") {
        const [low, high] = canonical(req.from_uid, req.to_uid);
        await db("friendships", {}, "POST", { user_low: low, user_high: high }, "resolution=ignore-duplicates,return=minimal");
        const user = await getUser(req.from_uid);
        friend = user ? await fullProfile(user) : null;
        await notify(req.from_uid, "friend_accepted", "Friend request accepted", `${me.username} accepted your request.`);
      }
      return response({ ok: true, friend }, 200, cors);
    }

    if (method === "POST" && path === "/api/friends/remove") {
      const friendUid = String((await bodyJson(request)).friendUid || "");
      if (!friendUid || !(await isFriend(me.id, friendUid))) return fail("Friend not found.", 404, cors);
      const [low, high] = canonical(me.id, friendUid);
      await db("friendships", { user_low: `eq.${low}`, user_high: `eq.${high}` }, "DELETE");
      return response({ ok: true }, 200, cors);
    }

    if (method === "GET" && path === "/api/launcher/messages") {
      const peer = url.searchParams.get("peerUid") || "";
      if (!(await isFriend(me.id, peer))) return fail("Messages are available between friends only.", 403, cors);
      const rows = await db("messages", {
        or: `(and(from_uid.eq.${me.id},to_uid.eq.${peer}),and(from_uid.eq.${peer},to_uid.eq.${me.id}))`,
        select: "id,from_uid,to_uid,body,created_at,read_at",
        order: "created_at.asc",
        limit: "200",
      });
      return response({ messages: rows.map((m: any) => ({ id: m.id, fromUid: m.from_uid, toUid: m.to_uid, body: m.body, createdAt: m.created_at, readAt: m.read_at })) }, 200, cors);
    }

    if (method === "POST" && path === "/api/messages/send") {
      const body = await bodyJson(request);
      const peer = String(body.toUid || "");
      const message = String(body.body || "").trim();
      if (!message || message.length > 1000) return fail("Message must contain 1–1000 characters.", 400, cors);
      if (!(await isFriend(me.id, peer))) return fail("You can message friends only.", 403, cors);
      const item = (await db("messages", {}, "POST", { from_uid: me.id, to_uid: peer, body: message }, "return=representation"))[0];
      await notify(peer, "message", me.username, message.slice(0, 80));
      return response({ message: { id: item.id, fromUid: item.from_uid, toUid: item.to_uid, body: item.body, createdAt: item.created_at, readAt: item.read_at } }, 201, cors);
    }

    if (method === "POST" && path === "/api/messages/read") {
      const peer = String((await bodyJson(request)).peerUid || "");
      if (!(await isFriend(me.id, peer))) return fail("Friend not found.", 404, cors);
      const result = await db("messages", { from_uid: `eq.${peer}`, to_uid: `eq.${me.id}`, read_at: "is.null" }, "PATCH", { read_at: nowIso() }, "return=representation");
      return response({ ok: true, updated: result.length }, 200, cors);
    }

    if (method === "POST" && path === "/api/notifications/read") {
      await db("notifications", { user_id: `eq.${me.id}`, read_at: "is.null" }, "PATCH", { read_at: nowIso() }, "return=minimal");
      return response({ ok: true }, 200, cors);
    }

    if (method === "POST" && path === "/api/server-auth/ticket") {
      return await handleServerAuthTicket({ baseUrl: BASE, serviceSecret: SECRET, cors, db, bodyJson, response, fail, nowIso }, request, me);
    }

    if (path.startsWith("/auth/")) {
      const authRes = await handleSecureAuthAuthenticated({
        baseUrl: BASE, serviceSecret: SECRET, cors, db, bodyJson, response, fail, nowIso,
        method, path, request, me, who,
      });
      if (authRes) return authRes;
    }

    const ticketSecret = Deno.env.get("ABYSS_P2P_TICKET_SECRET") || "";
    const { keyId: turnKeyId, apiToken: turnApiToken } = await loadTurnConfig();
    const mpRes = await handleMultiplayerRoute({ method, path, me, cors, request, db, bodyJson, response, fail, nowIso, isFriend, notify, getUser, getPresence, view, ticketSecret, turnKeyId, turnApiToken });
    if (mpRes) return mpRes;

    return fail("Not found.", 404, cors);
  } catch (error) {
    const message = error instanceof Error ? error.message : "Request failed.";
    if (message.startsWith("Username must") || message.startsWith("Request body") || message === "Request is too large.") {
      return fail(message, 400, cors);
    }
    if (message.includes("duplicate key") || message.includes("unique constraint")) {
      const isProfileConflict = message.includes("username") || message.includes("abyss_id");
      return fail(isProfileConflict ? "That username or Abyss ID is already in use." : "Conflict: that record already exists.", 409, cors);
    }
    return fail("Abyss service is temporarily unavailable.", 500, cors);
  }
});
