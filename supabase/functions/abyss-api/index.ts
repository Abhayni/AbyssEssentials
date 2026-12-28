import { handleMultiplayerRoute } from "./multiplayer.ts";

const TTL = 75_000;
const BASE = (Deno.env.get("SUPABASE_URL") || "").replace(/\/$/, "");
const publishableKeys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") || "{}");
const secretKeys = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
const PUBLISHABLE = publishableKeys.default || Deno.env.get("SUPABASE_ANON_KEY") || "";
const SECRET = secretKeys.default || Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
const allowedOrigins = new Set([
  "https://abyss-essentials-web.pages.dev",
  "http://127.0.0.1:5180",
  "http://localhost:5180",
  "http://localhost:5173",
]);

function response(data: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(data), { status, headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...headers } });
}
function fail(message: string, status = 400, headers: HeadersInit = {}) { return response({ error: message }, status, headers); }
function nowIso() { return new Date().toISOString(); }
function alive(value: unknown) { return value ? Date.now() - new Date(String(value)).getTime() <= TTL : false; }
function normalUsername(value: unknown) {
  const username = String(value || "").trim();
  if (!/^[A-Za-z0-9_]{3,24}$/.test(username)) throw new Error("Username must be 3–24 letters, numbers, or underscores.");
  return username;
}
function canonical(a: string, b: string) { return a < b ? [a, b] : [b, a]; }
function safeRef(value: unknown) { return /^[A-Za-z0-9_-]{3,64}$/.test(String(value || "").trim()); }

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
  if (!res.ok) throw new Error(`Database request failed (${res.status}).`);
  if (res.status === 204) return [];
  return await res.json();
}
async function identity(request: Request) {
  const token = /^Bearer\s+([A-Za-z0-9._-]+)$/i.exec(request.headers.get("authorization") || "")?.[1];
  if (!token) return null;
  const res = await fetch(`${BASE}/auth/v1/user`, { headers: { apikey: PUBLISHABLE, Authorization: `Bearer ${token}` }, signal: AbortSignal.timeout(8_000) });
  if (!res.ok) return null;
  const user = await res.json();
  return user?.id ? { id: String(user.id), email: String(user.email || ""), metadata: user.user_metadata || {} } : null;
}
async function bodyJson(request: Request) {
  const raw = await request.text();
  if (raw.length > 16_384) throw new Error("Request is too large.");
  try { return raw ? JSON.parse(raw) : {}; } catch { throw new Error("Request body must be valid JSON."); }
}
function view(user: any, presence: any, self = false) {
  const live = alive(presence?.heartbeat_at);
  const status = live && (self || !user.invisible) ? presence.status : "offline";
  const out: any = {
    id: user.id, uid: user.id, username: user.username, abyssId: user.abyss_id,
    mcUuid: user.mc_uuid || null, skinUrl: user.skin_url || null,
    status, online: status !== "offline", inGame: status === "in_game",
    serverIp: status === "in_game" && (self || user.share_server) ? presence?.server_ip || null : null,
    mcVersion: status === "in_game" ? presence?.mc_version || null : null,
  };
  if (self) { out.invisible = Boolean(user.invisible); out.shareServer = Boolean(user.share_server); }
  return out;
}
async function getUser(id: string) { return (await db("users", { id: `eq.${id}`, select: "*", limit: "1" }))[0] || null; }
async function getPresence(ids: string[]) {
  if (!ids.length) return new Map();
  const rows = await db("presence", { user_id: `in.(${ids.join(",")})`, select: "*" });
  return new Map(rows.map((row: any) => [row.user_id, row]));
}
async function fullProfile(user: any, self = false) {
  const presence = (await getPresence([user.id])).get(user.id);
  return view(user, presence, self);
}
async function createProfile(identity: { id: string; email: string; metadata: any }, rawUsername: unknown) {
  const username = normalUsername(rawUsername);
  const alphabet = "0123456789ABCDEF";
  const part = () => Array.from(crypto.getRandomValues(new Uint8Array(4)), (v) => alphabet[v & 15]).join("");
  const profile = { id: identity.id, email: identity.email, abyss_id: `ABY-${part()}-${part()}`, username, username_key: username.toLowerCase() };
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
  const links = await db("friendships", { or: `(user_low.eq.${uid},user_high.eq.${uid})`, select: "user_low,user_high" });
  const friendIds = links.map((link: any) => link.user_low === uid ? link.user_high : link.user_low);
  const profiles = friendIds.length ? await db("users", { id: `in.(${friendIds.join(",")})`, select: "*" }) : [];
  const presences = await getPresence(friendIds);
  const unread = friendIds.length ? await db("messages", { to_uid: `eq.${uid}`, read_at: "is.null", select: "from_uid" }) : [];
  const messages = friendIds.length ? await db("messages", { or: `(from_uid.eq.${uid},to_uid.eq.${uid})`, select: "from_uid,to_uid,body,created_at", order: "created_at.desc", limit: "200" }) : [];
  const friends = profiles.map((friend: any) => {
    const last = messages.find((m: any) => m.from_uid === friend.id || m.to_uid === friend.id);
    return { ...view(friend, presences.get(friend.id)), unreadCount: unread.filter((m: any) => m.from_uid === friend.id).length, lastMessage: last?.body || null };
  }).sort((a: any, b: any) => Number(b.inGame) - Number(a.inGame) || Number(b.online) - Number(a.online) || a.username.localeCompare(b.username));
  const [incomingRows, outgoingRows, notes] = await Promise.all([
    db("friend_requests", { to_uid: `eq.${uid}`, status: "eq.pending", select: "*", order: "created_at.desc" }),
    db("friend_requests", { from_uid: `eq.${uid}`, status: "eq.pending", select: "*", order: "created_at.desc" }),
    db("notifications", { user_id: `eq.${uid}`, select: "id,kind,title,body,created_at,read_at", order: "created_at.desc", limit: "50" }),
  ]);
  const requestIds = [...incomingRows.map((r: any) => r.from_uid), ...outgoingRows.map((r: any) => r.to_uid)];
  const requestUsers = requestIds.length ? await db("users", { id: `in.(${requestIds.join(",")})`, select: "*" }) : [];
  const requestPresence = await getPresence(requestIds);
  const requestUser = (id: string) => requestUsers.find((u: any) => u.id === id);
  const incoming = incomingRows.map((r: any) => { const u = requestUser(r.from_uid); return { id: r.id, fromUid: r.from_uid, fromUsername: u?.username, fromAbyssId: u?.abyss_id, from: u ? view(u, requestPresence.get(u.id)) : null, createdAt: r.created_at }; });
  const outgoing = outgoingRows.map((r: any) => { const u = requestUser(r.to_uid); return { id: r.id, toUid: r.to_uid, toUsername: u?.username, toAbyssId: u?.abyss_id, to: u ? view(u, requestPresence.get(u.id)) : null, createdAt: r.created_at }; });
  return { profile: view(me, presences.get(uid), true), friends, incoming, outgoing, notifications: notes.map((n: any) => ({ id: n.id, kind: n.kind, title: n.title, body: n.body, createdAt: n.created_at, readAt: n.read_at })), unreadNotifs: notes.filter((n: any) => !n.read_at).length, messagesByPeer: {}, catalog: [] };
}

Deno.serve(async (request: Request) => {
  const origin = request.headers.get("origin") || "";
  const cors: Record<string, string> = origin && (allowedOrigins.has(origin) || /^https:\/\/[a-z0-9-]+\.abyss-essentials-web\.pages\.dev$/.test(origin)) ? {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Headers": "Authorization, Content-Type, apikey",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Vary": "Origin",
  } : {};
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
  const url = new URL(request.url);
  const functionMarker = "/abyss-api";
  const functionIndex = url.pathname.indexOf(functionMarker);
  const path = functionIndex >= 0 ? url.pathname.slice(functionIndex + functionMarker.length) : url.pathname;
  const method = request.method;
  try {
    if (method === "GET" && path === "/api/health") return response({ ok: true, service: "abyss-social-api", version: "0.4.1" }, 200, cors);
    if (method === "GET" && path === "/api/world-share/health") return response({ ok: true, service: "abyss-social-api", version: "0.4.1", p2pEnabled: true, maxFreePlayers: 5, relayAvailable: false, mode: "p2p-stun-only", stunServers: ["stun.l.google.com:19302", "stun1.l.google.com:19302", "stun.cloudflare.com:3478"] }, 200, cors);
    const who = await identity(request);
    if (!who) return fail("Your Supabase login expired. Sign in again.", 401, cors);

    if (method === "POST" && (path === "/api/launcher/register" || path === "/api/launcher/login")) {
      let profile = await getUser(who.id);
      if (!profile && path.endsWith("register")) profile = await createProfile(who, (await bodyJson(request)).username);
      if (!profile && path.endsWith("login") && who.metadata?.username) profile = await createProfile(who, who.metadata.username);
      if (!profile) return fail("Abyss profile not found. Create your profile first.", 404, cors);
      return response({ profile: await fullProfile(profile, true) }, path.endsWith("register") ? 201 : 200, cors);
    }
    if (method === "POST" && path === "/api/launcher/logout") return response({ ok: true }, 200, cors);

    const me = await getUser(who.id);
    if (!me) return fail("Abyss profile not found. Sign out and create your profile first.", 404, cors);
    if (method === "GET" && path === "/api/launcher/bootstrap") {
      const data = await bootstrap(me.id);
      return data ? response(data, 200, cors) : fail("Abyss profile not found.", 404, cors);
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
      if (!keepGame) await db("presence", {}, "POST", { user_id: me.id, source, status, heartbeat_at: nowIso(), server_ip: status === "in_game" && shareServer && typeof body.serverIp === "string" ? body.serverIp.slice(0, 255) : null, mc_version: status === "in_game" && typeof body.mcVersion === "string" ? body.mcVersion.slice(0, 32) : null }, "resolution=merge-duplicates,return=minimal");
      const profile = await getUser(me.id);
      return response({ ok: true, presence: await fullProfile(profile, true) }, 200, cors);
    }
    if (method === "GET" && path === "/api/friends/search") {
      const q = String(url.searchParams.get("q") || "").trim().toLowerCase();
      if (q.length < 2 || !/^[a-z0-9_-]+$/.test(q)) return response({ results: [] }, 200, cors);
      const users = await db("users", { or: `(username_key.ilike.*${q}*,abyss_id.ilike.*${q}*)`, id: `neq.${me.id}`, select: "*", limit: "20" });
      const presence = await getPresence(users.map((u: any) => u.id));
      const results = await Promise.all(users.map(async (u: any) => {
        const isF = await isFriend(me.id, u.id);
        const out = (await db("friend_requests", { from_uid: `eq.${me.id}`, to_uid: `eq.${u.id}`, status: "eq.pending", select: "id", limit: "1" }))[0];
        const incoming = (await db("friend_requests", { from_uid: `eq.${u.id}`, to_uid: `eq.${me.id}`, status: "eq.pending", select: "id", limit: "1" }))[0];
        return { ...view(u, presence.get(u.id)), isFriend: isF, pendingOut: Boolean(out), pendingIn: Boolean(incoming), requestId: incoming?.id || null };
      }));
      results.sort((a: any, b: any) => Number(b.inGame) - Number(a.inGame) || Number(b.online) - Number(a.online) || a.username.localeCompare(b.username));
      return response({ results }, 200, cors);
    }
    if (method === "POST" && path === "/api/friends/request") {
      const body = await bodyJson(request); const ref = String(body.ref || body.username || body.abyssId || "").trim();
      if (!safeRef(ref)) return fail("Player not found.", 404, cors);
      let target = (await db("users", { username_key: `eq.${ref.toLowerCase()}`, select: "*", limit: "1" }))[0];
      target ||= (await db("users", { abyss_id: `ilike.${ref}`, select: "*", limit: "1" }))[0];
      if (!target) return fail("Player not found.", 404, cors);
      if (target.id === me.id) return fail("You can’t add yourself.", 400, cors);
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
      return response({ request: { id: created.id, from: { id: me.id, username: me.username, abyssId: me.abyss_id }, to: { id: target.id, username: target.username, abyssId: target.abyss_id }, createdAt: created.created_at } }, 201, cors);
    }
    if (method === "POST" && path === "/api/friends/respond") {
      const body = await bodyJson(request); const action = String(body.action || "");
      if (!["accept", "reject"].includes(action)) return fail("Action must be accept or reject.");
      const req = (await db("friend_requests", { id: `eq.${String(body.requestId || "")}`, to_uid: `eq.${me.id}`, status: "eq.pending", select: "*", limit: "1" }))[0];
      if (!req) return fail("Friend request not found.", 404, cors);
      await db("friend_requests", { id: `eq.${req.id}` }, "PATCH", { status: action === "accept" ? "accepted" : "rejected" }, "return=minimal");
      let friend = null;
      if (action === "accept") {
        const [low, high] = canonical(req.from_uid, req.to_uid);
        await db("friendships", {}, "POST", { user_low: low, user_high: high }, "resolution=ignore-duplicates,return=minimal");
        const user = await getUser(req.from_uid); friend = user ? await fullProfile(user) : null;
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
      const rows = await db("messages", { or: `(and(from_uid.eq.${me.id},to_uid.eq.${peer}),and(from_uid.eq.${peer},to_uid.eq.${me.id}))`, select: "id,from_uid,to_uid,body,created_at,read_at", order: "created_at.asc", limit: "200" });
      return response({ messages: rows.map((m: any) => ({ id: m.id, fromUid: m.from_uid, toUid: m.to_uid, body: m.body, createdAt: m.created_at, readAt: m.read_at })) }, 200, cors);
    }
    if (method === "POST" && path === "/api/messages/send") {
      const body = await bodyJson(request); const peer = String(body.toUid || ""); const message = String(body.body || "").trim();
      if (!message || message.length > 1000) return fail("Message must contain 1–1000 characters.");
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
    const ticketSecret = Deno.env.get("ABYSS_P2P_TICKET_SECRET") || "";
    const mpRes = await handleMultiplayerRoute({ method, path, me, cors, request, db, bodyJson, response, fail, nowIso, isFriend, notify, getUser, getPresence, view, ticketSecret });
    if (mpRes) return mpRes;
    return fail("Not found.", 404, cors);
  } catch (error) {
    const message = error instanceof Error ? error.message : "Request failed.";
    if (message.startsWith("Username must") || message.startsWith("Request body") || message === "Request is too large.") return fail(message, 400, cors);
    if (message.includes("duplicate key") || message.includes("unique constraint")) {
      const isProfileConflict = message.includes("username") || message.includes("abyss_id");
      return fail(isProfileConflict ? "That username or Abyss ID is already in use." : "Conflict: that record already exists.", 409, cors);
    }
    return fail("Abyss service is temporarily unavailable.", 500, cors);
  }
});

