// World Share & Party routes for Abyss Essentials (Supabase metadata, auth & invitations ONLY).
// NEVER route raw Minecraft gameplay TCP packets through Supabase or Edge Functions.

export interface MpCtx {
  method: string;
  path: string;
  me: any;
  cors: Record<string, string>;
  request: Request;
  db: (table: string, query?: Record<string, string>, method?: string, body?: unknown, prefer?: string) => Promise<any>;
  bodyJson: (request: Request) => Promise<any>;
  response: (data: unknown, status?: number, headers?: HeadersInit) => Response;
  fail: (message: string, status?: number, headers?: HeadersInit) => Response;
  nowIso: () => string;
  isFriend: (a: string, b: string) => Promise<boolean>;
  notify: (userId: string, kind: string, title: string, text: string) => Promise<void>;
  getUser: (id: string) => Promise<any>;
  getPresence: (ids: string[]) => Promise<Map<string, any>>;
  view: (user: any, presence: any, self?: boolean) => any;
  ticketSecret?: string;
  turnKeyId?: string;
  turnApiToken?: string;
}

// Per-isolate cookie cache for Cloudflare Realtime TURN k1 keys (per official CF docs).
let cfTurnCookie: string | undefined;

async function generateCloudflareTurnCreds(
  turnKeyId: string,
  turnApiToken: string,
  ttlSec: number,
  customIdentifier: string,
): Promise<{ configured: boolean; provider: string; ttl?: number; iceServers: any[]; error?: string }> {
  const fallbackStun = [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }];
  const kid = String(turnKeyId || "").trim();
  const tok = String(turnApiToken || "").trim();
  if (!kid || !tok) {
    return { configured: false, provider: "cloudflare-realtime", iceServers: fallbackStun };
  }
  const safeTtl = Math.max(60, Math.min(172800, Math.round(ttlSec || 3600)));
  const safeCid = String(customIdentifier || "").replace(/[^A-Za-z0-9_-]/g, "").slice(0, 64);
  const headers: Record<string, string> = {
    Authorization: `Bearer ${tok}`,
    "Content-Type": "application/json",
  };
  if (cfTurnCookie) headers["Cookie"] = cfTurnCookie;
  try {
    const res = await fetch(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(kid)}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers,
        body: JSON.stringify(safeCid ? { ttl: safeTtl, customIdentifier: safeCid } : { ttl: safeTtl }),
        signal: AbortSignal.timeout(6_000),
      },
    );
    const setCookie = res.headers.get("Set-Cookie");
    if (setCookie) cfTurnCookie = setCookie.split(";")[0];
    if (!res.ok) {
      return { configured: false, provider: "cloudflare-realtime", iceServers: fallbackStun, error: `TURN API returned ${res.status}` };
    }
    const data = await res.json().catch(() => null);
    const iceServers = Array.isArray(data?.iceServers)
      ? data.iceServers
      : (data?.iceServers ? [data.iceServers] : fallbackStun);
    return { configured: true, provider: "cloudflare-realtime", ttl: safeTtl, iceServers };
  } catch (err) {
    return {
      configured: false,
      provider: "cloudflare-realtime",
      iceServers: fallbackStun,
      error: err instanceof Error ? err.message : "TURN API timeout",
    };
  }
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const isUuid = (v: unknown): v is string => typeof v === "string" && UUID_RE.test(v.trim());
const clampInt = (v: unknown, min: number, max: number, fb: number) => {
  const n = Number(v);
  return Number.isFinite(n) ? Math.max(min, Math.min(max, Math.round(n))) : fb;
};
const cleanText = (v: unknown, max: number, fb = "") => {
  const s = String(v ?? "").replace(/[\r\n\t]+/g, " ").trim();
  return s ? s.slice(0, max) : fb;
};
const randHex = (bytes = 16) =>
  Array.from(crypto.getRandomValues(new Uint8Array(bytes)), (b) => b.toString(16).padStart(2, "0")).join("");

export async function handleMultiplayerRoute(ctx: MpCtx): Promise<Response | null> {
  const { method, path, me, cors, request, db, bodyJson, response, fail, nowIso, isFriend, notify, getUser, getPresence, view } = ctx;
  if (!path.startsWith("/api/world-share") && !path.startsWith("/api/party")) return null;

  const isBlocked = async (a: string, b: string) => {
    if (!isUuid(a) || !isUuid(b)) return false;
    const rows = await db("user_blocks", {
      or: `(and(blocker_id.eq.${a},blocked_id.eq.${b}),and(blocker_id.eq.${b},blocked_id.eq.${a}))`,
      select: "blocker_id",
      limit: "1",
    });
    return rows.length > 0;
  };
  const logEvent = async (sessionId: string, eventType: string, detail: Record<string, unknown> = {}) => {
    try {
      await db("world_session_events", {}, "POST", { session_id: sessionId, actor_uid: me.id, event_type: eventType, detail }, "return=minimal");
    } catch { /* non-fatal audit log */ }
  };
  const userMap = async (ids: string[]) => {
    const clean = Array.from(new Set(ids.filter(isUuid)));
    if (!clean.length) return new Map<string, any>();
    const rows = await db("users", { id: `in.(${clean.join(",")})`, select: "id,username,abyss_id,mc_uuid,skin_url,invisible,share_server" });
    return new Map<string, any>(rows.map((u: any) => [u.id, u]));
  };
  const serializeSession = (s: any, host?: any) => ({
    id: s.id, sessionId: s.id, hostUid: s.host_uid, hostName: host?.username || "Host",
    worldName: s.world_name, mcVersion: s.mc_version, gameMode: s.game_mode,
    allowCheats: Boolean(s.allow_cheats), privacy: s.privacy, connectionMode: s.connection_mode,
    maxPlayers: s.max_players, joinsPaused: Boolean(s.joins_paused), status: s.status,
    lastHeartbeatAt: s.last_heartbeat_at, expiresAt: s.expires_at, createdAt: s.created_at,
    relayAvailable: false,
  });
  const activeHostSession = async () =>
    (await db("world_sessions", {
      host_uid: `eq.${me.id}`, status: "in.(starting,active,paused)",
      expires_at: `gt.${nowIso()}`, select: "*", order: "created_at.desc", limit: "1",
    }))[0] || null;

  const worldSnapshot = async () => {
    const now = nowIso();
    const session = await activeHostSession();
    const guestsRows = session ? await db("world_session_guests", { session_id: `eq.${session.id}`, state: "in.(joining,connected)", select: "*", order: "joined_at.asc" }) : [];
    const sentRows = session ? await db("world_invitations", { session_id: `eq.${session.id}`, host_uid: `eq.${me.id}`, status: "eq.pending", expires_at: `gt.${now}`, select: "*", order: "created_at.desc" }) : [];
    const incRows = await db("world_invitations", { recipient_uid: `eq.${me.id}`, status: "eq.pending", expires_at: `gt.${now}`, select: "*", order: "created_at.desc", limit: "30" });
    const links = await db("friendships", { or: `(user_low.eq.${me.id},user_high.eq.${me.id})`, select: "user_low,user_high" });
    const fids = links.map((l: any) => l.user_low === me.id ? l.user_high : l.user_low).filter(isUuid);
    const fwRows = fids.length ? await db("world_sessions", {
      host_uid: `in.(${fids.join(",")})`, privacy: "in.(friends-only,public-friends)",
      status: "eq.active", joins_paused: "eq.false", expires_at: `gt.${now}`,
      select: "*", order: "last_heartbeat_at.desc", limit: "30",
    }) : [];
    const uMap = await userMap([me.id, ...guestsRows.map((g: any) => g.guest_uid), ...sentRows.map((i: any) => i.recipient_uid), ...incRows.map((i: any) => i.host_uid), ...fwRows.map((s: any) => s.host_uid)]);
    const incSids = Array.from(new Set(incRows.map((i: any) => i.session_id).filter(isUuid)));
    const incSessRows = incSids.length ? await db("world_sessions", { id: `in.(${incSids.join(",")})`, status: "in.(starting,active,paused)", select: "*" }) : [];
    const incSessMap = new Map<string, any>(incSessRows.map((s: any) => [s.id, s]));
    return {
      ok: true, relayAvailable: false,
      session: session ? serializeSession(session, me) : null,
      guests: guestsRows.map((g: any) => ({ uid: g.guest_uid, guestUid: g.guest_uid, username: uMap.get(g.guest_uid)?.username || g.mc_username, mcUsername: g.mc_username, state: g.state, joinedAt: g.joined_at })),
      sentInvites: sentRows.map((i: any) => ({ id: i.id, sessionId: i.session_id, recipientUid: i.recipient_uid, recipientName: uMap.get(i.recipient_uid)?.username || "Friend", status: i.status, expiresAt: i.expires_at, createdAt: i.created_at })),
      incomingInvites: incRows.filter((i: any) => incSessMap.has(i.session_id)).map((i: any) => {
        const s = incSessMap.get(i.session_id);
        return {
          id: i.id, sessionId: i.session_id, hostUid: i.host_uid, hostName: uMap.get(i.host_uid)?.username || "Host",
          worldName: s?.world_name || "Friend's World", mcVersion: s?.mc_version || "",
          privacy: s?.privacy || "invite-only", maxPlayers: s?.max_players || 8,
          joinsPaused: Boolean(s?.joins_paused), status: i.status, expiresAt: i.expires_at, createdAt: i.created_at,
        };
      }),
      friendWorlds: fwRows.map((s: any) => serializeSession(s, uMap.get(s.host_uid))),
    };
  };

  const partySnapshot = async () => {
    const now = nowIso();
    const mems = await db("party_members", { user_id: `eq.${me.id}`, select: "party_id,joined_at", limit: "1" });
    let party: any = null;
    let members: any[] = [];
    if (mems[0]) {
      const p = (await db("parties", { id: `eq.${mems[0].party_id}`, expires_at: `gt.${now}`, select: "*", limit: "1" }))[0];
      if (p) {
        const rows = await db("party_members", { party_id: `eq.${p.id}`, select: "user_id,joined_at", order: "joined_at.asc" });
        const ids = rows.map((r: any) => r.user_id);
        const [uMap, pres] = await Promise.all([userMap(ids), getPresence(ids)]);
        members = rows.map((r: any) => {
          const u = uMap.get(r.user_id);
          return u ? { ...view(u, pres.get(u.id), u.id === me.id), role: u.id === p.leader_uid ? "leader" : "member", joinedAt: r.joined_at }
            : { id: r.user_id, uid: r.user_id, username: "Player", role: r.user_id === p.leader_uid ? "leader" : "member" };
        });
        party = { id: p.id, leaderUid: p.leader_uid, expiresAt: p.expires_at, createdAt: p.created_at, members };
      }
    }
    const invRows = await db("party_invites", { to_uid: `eq.${me.id}`, status: "eq.pending", expires_at: `gt.${now}`, select: "*", order: "created_at.desc", limit: "20" });
    const invMap = await userMap(invRows.map((i: any) => i.from_uid));
    return {
      ok: true, party, members,
      invites: invRows.map((i: any) => ({ id: i.id, partyId: i.party_id, fromUid: i.from_uid, fromUsername: invMap.get(i.from_uid)?.username || "Friend", status: i.status, expiresAt: i.expires_at, createdAt: i.created_at })),
    };
  };

  // ---- World Share ----
  if (method === "GET" && path === "/api/world-share") return response(await worldSnapshot(), 200, cors);
  if (method === "POST" && path === "/api/world-share/create") {
    const b = await bodyJson(request);
    const privacy = ["invite-only", "friends-only", "public-friends"].includes(String(b.privacy)) ? String(b.privacy) : "invite-only";
    const gameMode = ["survival", "creative", "adventure", "spectator"].includes(String(b.gameMode).toLowerCase()) ? String(b.gameMode).toLowerCase() : "survival";
    const maxPlayers = clampInt(b.maxPlayers, 2, 5, 5);
    const prev = await activeHostSession();
    if (prev) {
      await db("world_sessions", { id: `eq.${prev.id}` }, "PATCH", { status: "stopped", stopped_at: nowIso() }, "return=minimal");
      await db("world_invitations", { session_id: `eq.${prev.id}`, status: "eq.pending" }, "PATCH", { status: "revoked" }, "return=minimal");
    }
    const created = (await db("world_sessions", {}, "POST", {
      host_uid: me.id, world_name: cleanText(b.worldName, 64, "Abyss World"), mc_version: cleanText(b.mcVersion, 32, "1.21.4"),
      game_mode: gameMode, allow_cheats: Boolean(b.allowCheats), privacy, connection_mode: "relay",
      max_players: maxPlayers, joins_paused: false, status: "active",
      last_heartbeat_at: nowIso(), expires_at: new Date(Date.now() + 4 * 3600_000).toISOString(),
    }, "return=representation"))[0];
    await logEvent(created.id, "created", { privacy, maxPlayers });
    return response({ ok: true, relayAvailable: false, session: serializeSession(created, me), message: "Session registered on Supabase. Public TCP relay is not deployed yet — use P2P or Free Tunnel + DM." }, 201, cors);
  }
  if (method === "POST" && path === "/api/world-share/heartbeat") {
    const sid = String((await bodyJson(request)).sessionId || "");
    if (!isUuid(sid)) return fail("Invalid sessionId.", 400, cors);
    const rows = await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}`, status: "in.(starting,active,paused)", select: "id", limit: "1" });
    if (!rows[0]) return fail("Active session not found.", 404, cors);
    await db("world_sessions", { id: `eq.${sid}` }, "PATCH", { last_heartbeat_at: nowIso() }, "return=minimal");
    return response({ ok: true, ts: Date.now(), relayAvailable: false }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/invite") {
    const b = await bodyJson(request);
    const sid = String(b.sessionId || ""), fid = String(b.friendUid || "");
    if (!isUuid(sid) || !isUuid(fid) || fid === me.id) return fail("Invalid sessionId or friendUid.", 400, cors);
    const s = (await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}`, status: "in.(starting,active,paused)", expires_at: `gt.${nowIso()}`, select: "*", limit: "1" }))[0];
    if (!s) return fail("Active world session not found.", 404, cors);
    if (!(await isFriend(me.id, fid)) || (await isBlocked(me.id, fid))) return fail("You can only invite friends.", 403, cors);
    const dup = (await db("world_invitations", { session_id: `eq.${sid}`, recipient_uid: `eq.${fid}`, status: "eq.pending", expires_at: `gt.${nowIso()}`, select: "id", limit: "1" }))[0];
    if (dup) return response({ ok: true, duplicate: true, invite: { id: dup.id, sessionId: sid, recipientUid: fid } }, 200, cors);
    const minuteAgo = new Date(Date.now() - 60_000).toISOString();
    const recent = await db("world_session_events", { actor_uid: `eq.${me.id}`, event_type: "eq.invited", created_at: `gt.${minuteAgo}`, select: "id", limit: "12" });
    if (recent.length >= 10) return fail("Rate limit reached — wait a moment before sending more invites.", 429, cors);
    const inv = (await db("world_invitations", {}, "POST", {
      session_id: sid, host_uid: me.id, recipient_uid: fid, status: "pending",
      token_jti: randHex(16), expires_at: new Date(Date.now() + 30 * 60_000).toISOString(),
    }, "return=representation"))[0];
    await logEvent(sid, "invited", { recipientUid: fid, inviteId: inv.id });
    await notify(fid, "world_invite", "World Invite", `${me.username} invited you to ${s.world_name}.`);
    return response({ ok: true, invite: { id: inv.id, sessionId: sid, recipientUid: fid, status: inv.status, expiresAt: inv.expires_at } }, 201, cors);
  }
  if (method === "POST" && path === "/api/world-share/revoke") {
    const b = await bodyJson(request);
    const sid = String(b.sessionId || ""), iid = String(b.inviteId || "");
    if (!isUuid(sid) || !isUuid(iid)) return fail("Invalid sessionId or inviteId.", 400, cors);
    const rows = await db("world_invitations", { id: `eq.${iid}`, session_id: `eq.${sid}`, host_uid: `eq.${me.id}` }, "PATCH", { status: "revoked" }, "return=representation");
    if (!rows[0]) return fail("Invite not found.", 404, cors);
    await logEvent(sid, "revoked", { inviteId: iid });
    return response({ ok: true }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/pause") {
    const b = await bodyJson(request);
    const sid = String(b.sessionId || ""), paused = Boolean(b.paused);
    if (!isUuid(sid)) return fail("Invalid sessionId.", 400, cors);
    const rows = await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}`, status: "in.(starting,active,paused)" }, "PATCH", { joins_paused: paused, status: paused ? "paused" : "active", last_heartbeat_at: nowIso() }, "return=representation");
    if (!rows[0]) return fail("Active session not found.", 404, cors);
    await logEvent(sid, paused ? "paused" : "resumed", {});
    return response({ ok: true, paused }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/respond") {
    const b = await bodyJson(request);
    const iid = String(b.inviteId || ""), action = String(b.action || "");
    if (!isUuid(iid) || !["accept", "decline"].includes(action)) return fail("Invalid inviteId or action.", 400, cors);
    const inv = (await db("world_invitations", { id: `eq.${iid}`, recipient_uid: `eq.${me.id}`, status: "eq.pending", expires_at: `gt.${nowIso()}`, select: "id", limit: "1" }))[0];
    if (!inv) return fail("Invite not found or expired.", 404, cors);
    const next = action === "accept" ? "accepted" : "declined";
    await db("world_invitations", { id: `eq.${iid}` }, "PATCH", { status: next, responded_at: nowIso() }, "return=minimal");
    return response({ ok: true, status: next }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/join") {
    const signingSecret = String(ctx.ticketSecret || "").trim();
    if (!signingSecret || new TextEncoder().encode(signingSecret).length < 32) {
      return fail("Server P2P ticket signing key is not configured (minimum 32 bytes required).", 503, cors);
    }
    const b = await bodyJson(request);
    const iid = String(b.inviteId || ""), sidArg = String(b.sessionId || "");
    const ticketJti = randHex(16);
    let s: any = null, hostUid = "";
    if (isUuid(iid)) {
      // Atomic single-use redemption: swap token_jti -> "used:<ticketJti>" ONLY if not already consumed.
      // Works safely even if the user first called /respond (status='accepted').
      const consumed = await db("world_invitations", {
        id: `eq.${iid}`,
        recipient_uid: `eq.${me.id}`,
        status: "in.(pending,accepted)",
        token_jti: "not.like.used:%",
        expires_at: `gt.${nowIso()}`,
      }, "PATCH", {
        status: "accepted",
        token_jti: `used:${ticketJti}`,
        responded_at: nowIso(),
      }, "return=representation");
      const inv = consumed[0];
      if (!inv) {
        const existing = (await db("world_invitations", { id: `eq.${iid}`, recipient_uid: `eq.${me.id}`, select: "status,token_jti,expires_at", limit: "1" }))[0];
        if (existing && String(existing.token_jti || "").startsWith("used:")) {
          return fail("Invite ticket already consumed (replay rejected).", 409, cors);
        }
        return fail("Invite invalid, revoked, or expired.", 404, cors);
      }
      hostUid = inv.host_uid;
      s = (await db("world_sessions", { id: `eq.${inv.session_id}`, status: "in.(starting,active,paused)", expires_at: `gt.${nowIso()}`, select: "*", limit: "1" }))[0];
    } else if (isUuid(sidArg)) {
      s = (await db("world_sessions", { id: `eq.${sidArg}`, privacy: "in.(friends-only,public-friends)", status: "eq.active", expires_at: `gt.${nowIso()}`, select: "*", limit: "1" }))[0];
      hostUid = s?.host_uid || "";
    } else return fail("Provide a valid inviteId or sessionId.", 400, cors);
    if (!s) return fail("Host world is offline or expired.", 404, cors);
    if (s.joins_paused) return fail("Host has paused new joins.", 403, cors);
    if (!(await isFriend(me.id, hostUid)) || (await isBlocked(me.id, hostUid))) return fail("Not authorized to join this world.", 403, cors);
    const guests = await db("world_session_guests", { session_id: `eq.${s.id}`, state: "in.(joining,connected)", select: "guest_uid" });
    if (guests.length + 1 >= Math.min(s.max_players, 5) && !guests.some((g: any) => g.guest_uid === me.id)) return fail("World is full (max 5 players).", 409, cors);
    if (!guests.some((g: any) => g.guest_uid === me.id)) {
      await db("world_session_guests", {}, "POST", { session_id: s.id, guest_uid: me.id, mc_username: cleanText(me.username, 32, "Player"), state: "joining" }, "return=minimal");
    }
    const expiresAt = new Date(Date.now() + 5 * 60_000).toISOString();
    const ticketPayload = `v1|${s.id}|${ticketJti}|${hostUid}|${me.id}|${expiresAt}`;
    const cryptoKey = await crypto.subtle.importKey(
      "raw",
      new TextEncoder().encode(signingSecret),
      { name: "HMAC", hash: "SHA-256" },
      false,
      ["sign"],
    );
    const sigBuf = new Uint8Array(await crypto.subtle.sign("HMAC", cryptoKey, new TextEncoder().encode(ticketPayload)));
    const ticketSig = btoa(String.fromCharCode(...sigBuf)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

    await logEvent(s.id, "guest_joined", { inviteId: iid || null, ticketJti });
    const host = await getUser(hostUid);
    const sessionKeyBytes = crypto.getRandomValues(new Uint8Array(32));
    const sessionKeyB64 = btoa(String.fromCharCode(...sessionKeyBytes));
    // Store short-lived ticket material ONLY in host-scoped world_session_events (RLS restricts SELECT to host_uid).
    // Redacted immediately on host ack, kick, or stop. Never broadcast on Realtime signaling.
    await logEvent(s.id, "p2p_ticket", {
      ticketJti,
      ticketSig,
      guestUid: me.id,
      guestName: cleanText(me.username, 32, "Player"),
      sessionKeyB64,
      expiresAt,
      consumed: false,
    });
    const turnData = (ctx.turnKeyId && ctx.turnApiToken)
      ? await generateCloudflareTurnCreds(ctx.turnKeyId, ctx.turnApiToken, 3600, `s_${s.id.slice(0, 12)}`)
      : { configured: false, provider: "cloudflare-realtime", iceServers: [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }] };
    return response({
      ok: true, sessionId: s.id, hostUid, hostName: host?.username || "Host", worldName: s.world_name,
      relayAvailable: false, turnAvailable: turnData.configured, relay: null,
      p2p: {
        sessionId: s.id, ticketJti, ticketSig, ticketAlg: "HS256", hostUid, guestUid: me.id,
        sessionKeyB64, maxPlayers: Math.min(s.max_players, 5),
        realtimeChannel: `abyss-p2p:${s.id}`,
        expiresAt,
        stunServers: ["stun.cloudflare.com:3478", "stun.l.google.com:19302", "stun1.l.google.com:19302"],
        turn: turnData.configured ? turnData : null,
      },
      message: turnData.configured
        ? "Direct P2P + Cloudflare Realtime TURN fallback ready."
        : "Direct connection unavailable. No free relay fallback is configured.",
    }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/turn-creds") {
    const b = await bodyJson(request);
    const sid = String(b.sessionId || "").trim();
    if (!isUuid(sid)) return fail("Invalid sessionId.", 400, cors);
    const s = (await db("world_sessions", {
      id: `eq.${sid}`,
      status: "in.(starting,active,paused)",
      expires_at: `gt.${nowIso()}`,
      select: "id,host_uid,privacy,joins_paused",
      limit: "1",
    }))[0];
    if (!s) return fail("Active world session not found.", 404, cors);
    const isHost = s.host_uid === me.id;
    if (!isHost) {
      if (await isBlocked(me.id, s.host_uid)) return fail("Not authorized for this world session.", 403, cors);
      const guestRow = (await db("world_session_guests", {
        session_id: `eq.${sid}`,
        guest_uid: `eq.${me.id}`,
        state: "in.(joining,connected)",
        select: "guest_uid",
        limit: "1",
      }))[0];
      const invitedRow = !guestRow ? (await db("world_invitations", {
        session_id: `eq.${sid}`,
        recipient_uid: `eq.${me.id}`,
        status: "in.(pending,accepted)",
        expires_at: `gt.${nowIso()}`,
        select: "id",
        limit: "1",
      }))[0] : null;
      const friendOk = !guestRow && !invitedRow && s.privacy !== "invite-only" && (await isFriend(me.id, s.host_uid));
      if (!guestRow && !invitedRow && !friendOk) {
        return fail("Not authorized to request TURN credentials for this session.", 403, cors);
      }
    }
    const creds = await generateCloudflareTurnCreds(
      ctx.turnKeyId || "",
      ctx.turnApiToken || "",
      3600,
      `s_${sid.slice(0, 12)}_${isHost ? "h" : "g"}`,
    );
    return response({ ok: true, ...creds }, 200, cors);
  }
  const redactSessionTicketKeys = async (sessionId: string, guestUid?: string) => {
    try {
      const evs = await db("world_session_events", {
        session_id: `eq.${sessionId}`,
        event_type: "eq.p2p_ticket",
        select: "id,detail",
        order: "created_at.desc",
        limit: "50",
      });
      for (const ev of evs) {
        const d = ev?.detail || {};
        if (!d.sessionKeyB64) continue;
        if (guestUid && d.guestUid !== guestUid) continue;
        await db("world_session_events", { id: `eq.${ev.id}` }, "PATCH", {
          detail: { ticketJti: d.ticketJti || "", guestUid: d.guestUid || "", consumed: true, redacted: true },
        }, "return=minimal");
      }
    } catch { /* best-effort redaction */ }
  };
  if (method === "GET" && path === "/api/world-share/tickets") {
    const urlObj = new URL(request.url);
    const sid = String(urlObj.searchParams.get("sessionId") || "");
    if (!isUuid(sid)) return fail("Invalid sessionId.", 400, cors);
    const s = (await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}`, status: "in.(starting,active,paused)", expires_at: `gt.${nowIso()}`, select: "id", limit: "1" }))[0];
    if (!s) return fail("Active host session not found.", 404, cors);
    const activeGuests = new Set(
      (await db("world_session_guests", { session_id: `eq.${sid}`, state: "in.(joining,connected)", select: "guest_uid" }))
        .map((g: any) => String(g.guest_uid)),
    );
    const evs = await db("world_session_events", {
      session_id: `eq.${sid}`,
      event_type: "eq.p2p_ticket",
      select: "id,detail,created_at",
      order: "created_at.desc",
      limit: "20",
    });
    const nowMs = Date.now();
    const tickets = evs
      .map((ev: any) => ev?.detail || {})
      .filter((d: any) =>
        d.sessionKeyB64 && !d.consumed && !d.redacted
        && isUuid(d.guestUid) && activeGuests.has(d.guestUid)
        && Date.parse(String(d.expiresAt || "")) > nowMs
      )
      .map((d: any) => ({
        ticketJti: String(d.ticketJti || ""),
        ticketSig: String(d.ticketSig || ""),
        guestUid: String(d.guestUid),
        guestName: cleanText(d.guestName, 32, "Player"),
        sessionKeyB64: String(d.sessionKeyB64),
        expiresAt: String(d.expiresAt),
      }));
    return response({ ok: true, sessionId: sid, tickets }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/tickets/ack") {
    const b = await bodyJson(request);
    const sid = String(b.sessionId || ""), ticketJti = String(b.ticketJti || "").trim();
    if (!isUuid(sid) || !ticketJti || ticketJti.length > 80) return fail("Invalid sessionId or ticketJti.", 400, cors);
    const s = (await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}`, select: "id", limit: "1" }))[0];
    if (!s) return fail("Session not found.", 404, cors);
    const evs = await db("world_session_events", {
      session_id: `eq.${sid}`,
      event_type: "eq.p2p_ticket",
      select: "id,detail",
      order: "created_at.desc",
      limit: "30",
    });
    let acked = false;
    for (const ev of evs) {
      const d = ev?.detail || {};
      if (d.ticketJti === ticketJti) {
        await db("world_session_events", { id: `eq.${ev.id}` }, "PATCH", {
          detail: { ticketJti, guestUid: d.guestUid || "", consumed: true, redacted: true },
        }, "return=minimal");
        acked = true;
      }
    }
    return response({ ok: true, acked }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/kick") {
    const b = await bodyJson(request);
    const sid = String(b.sessionId || ""), gid = String(b.guestUid || "");
    if (!isUuid(sid) || !isUuid(gid)) return fail("Invalid sessionId or guestUid.", 400, cors);
    const s = (await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}`, select: "id", limit: "1" }))[0];
    if (!s) return fail("Session not found.", 404, cors);
    await db("world_session_guests", { session_id: `eq.${sid}`, guest_uid: `eq.${gid}`, state: "in.(joining,connected)" }, "PATCH", { state: "kicked", left_at: nowIso() }, "return=minimal");
    await redactSessionTicketKeys(sid, gid);
    await logEvent(sid, "guest_kicked", { guestUid: gid });
    return response({ ok: true }, 200, cors);
  }
  if (method === "POST" && path === "/api/world-share/stop") {
    const sid = String((await bodyJson(request)).sessionId || "");
    if (!isUuid(sid)) return fail("Invalid sessionId.", 400, cors);
    const rows = await db("world_sessions", { id: `eq.${sid}`, host_uid: `eq.${me.id}` }, "PATCH", { status: "stopped", stopped_at: nowIso() }, "return=representation");
    if (!rows[0]) return fail("Session not found.", 404, cors);
    await db("world_invitations", { session_id: `eq.${sid}`, status: "eq.pending" }, "PATCH", { status: "revoked" }, "return=minimal");
    await db("world_session_guests", { session_id: `eq.${sid}`, state: "in.(joining,connected)" }, "PATCH", { state: "left", left_at: nowIso() }, "return=minimal");
    await redactSessionTicketKeys(sid);
    await logEvent(sid, "stopped", {});
    return response({ ok: true }, 200, cors);
  }

  // ---- Party ----
  if (method === "GET" && path === "/api/party") return response(await partySnapshot(), 200, cors);
  if (method === "POST" && path === "/api/party/create") {
    const existing = await db("party_members", { user_id: `eq.${me.id}`, select: "party_id", limit: "1" });
    if (!existing[0]) {
      const p = (await db("parties", {}, "POST", { leader_uid: me.id, expires_at: new Date(Date.now() + 4 * 3600_000).toISOString() }, "return=representation"))[0];
      await db("party_members", {}, "POST", { party_id: p.id, user_id: me.id }, "resolution=ignore-duplicates,return=minimal");
      return response(await partySnapshot(), 201, cors);
    }
    return response(await partySnapshot(), 200, cors);
  }
  if (method === "POST" && path === "/api/party/invite") {
    const fid = String((await bodyJson(request)).friendUid || "");
    if (!isUuid(fid) || fid === me.id) return fail("Invalid friendUid.", 400, cors);
    if (!(await isFriend(me.id, fid)) || (await isBlocked(me.id, fid))) return fail("You can only invite friends to your party.", 403, cors);
    const p = (await db("parties", { leader_uid: `eq.${me.id}`, expires_at: `gt.${nowIso()}`, select: "id", limit: "1" }))[0];
    if (!p) return fail("Only a party leader can invite.", 403, cors);
    const dup = (await db("party_invites", { party_id: `eq.${p.id}`, to_uid: `eq.${fid}`, status: "eq.pending", expires_at: `gt.${nowIso()}`, select: "id", limit: "1" }))[0];
    if (dup) return response({ ok: true, duplicate: true, inviteId: dup.id }, 200, cors);
    const inv = (await db("party_invites", {}, "POST", { party_id: p.id, from_uid: me.id, to_uid: fid, status: "pending", expires_at: new Date(Date.now() + 10 * 60_000).toISOString() }, "return=representation"))[0];
    await notify(fid, "party_invite", "Party Invite", `${me.username} invited you to a party.`);
    return response({ ok: true, inviteId: inv.id }, 201, cors);
  }
  if (method === "POST" && path === "/api/party/respond") {
    const b = await bodyJson(request);
    const iid = String(b.inviteId || ""), action = String(b.action || "");
    if (!isUuid(iid) || !["accept", "decline"].includes(action)) return fail("Invalid inviteId or action.", 400, cors);
    const inv = (await db("party_invites", { id: `eq.${iid}`, to_uid: `eq.${me.id}`, status: "eq.pending", expires_at: `gt.${nowIso()}`, select: "*", limit: "1" }))[0];
    if (!inv) return fail("Party invite not found or expired.", 404, cors);
    await db("party_invites", { id: `eq.${iid}` }, "PATCH", { status: action === "accept" ? "accepted" : "declined" }, "return=minimal");
    if (action === "accept") {
      await db("party_members", { user_id: `eq.${me.id}` }, "DELETE");
      await db("party_members", {}, "POST", { party_id: inv.party_id, user_id: me.id }, "resolution=ignore-duplicates,return=minimal");
    }
    return response(await partySnapshot(), 200, cors);
  }
  if (method === "POST" && path === "/api/party/leave") {
    const mem = (await db("party_members", { user_id: `eq.${me.id}`, select: "party_id", limit: "1" }))[0];
    if (mem) {
      await db("party_members", { party_id: `eq.${mem.party_id}`, user_id: `eq.${me.id}` }, "DELETE");
      const rest = await db("party_members", { party_id: `eq.${mem.party_id}`, select: "user_id", order: "joined_at.asc" });
      if (!rest.length) await db("parties", { id: `eq.${mem.party_id}` }, "DELETE");
      else {
        const p = (await db("parties", { id: `eq.${mem.party_id}`, select: "leader_uid", limit: "1" }))[0];
        if (p?.leader_uid === me.id) await db("parties", { id: `eq.${mem.party_id}` }, "PATCH", { leader_uid: rest[0].user_id }, "return=minimal");
      }
    }
    return response(await partySnapshot(), 200, cors);
  }
  if (method === "POST" && path === "/api/party/disband") {
    const p = (await db("parties", { leader_uid: `eq.${me.id}`, select: "id", limit: "1" }))[0];
    if (!p) return fail("Only the party leader can disband.", 403, cors);
    await db("party_invites", { party_id: `eq.${p.id}` }, "DELETE");
    await db("party_members", { party_id: `eq.${p.id}` }, "DELETE");
    await db("parties", { id: `eq.${p.id}` }, "DELETE");
    return response(await partySnapshot(), 200, cors);
  }
  if (method === "POST" && path === "/api/party/kick") {
    const mid = String((await bodyJson(request)).memberUid || "");
    if (!isUuid(mid) || mid === me.id) return fail("Invalid memberUid.", 400, cors);
    const p = (await db("parties", { leader_uid: `eq.${me.id}`, select: "id", limit: "1" }))[0];
    if (!p) return fail("Only the party leader can kick.", 403, cors);
    await db("party_members", { party_id: `eq.${p.id}`, user_id: `eq.${mid}` }, "DELETE");
    return response(await partySnapshot(), 200, cors);
  }
  if (method === "POST" && path === "/api/party/promote") {
    const mid = String((await bodyJson(request)).memberUid || "");
    if (!isUuid(mid) || mid === me.id) return fail("Invalid memberUid.", 400, cors);
    const p = (await db("parties", { leader_uid: `eq.${me.id}`, select: "id", limit: "1" }))[0];
    if (!p) return fail("Only the party leader can promote.", 403, cors);
    const mem = (await db("party_members", { party_id: `eq.${p.id}`, user_id: `eq.${mid}`, select: "user_id", limit: "1" }))[0];
    if (!mem) return fail("Member not found in party.", 404, cors);
    await db("parties", { id: `eq.${p.id}` }, "PATCH", { leader_uid: mid }, "return=minimal");
    return response(await partySnapshot(), 200, cors);
  }
  return fail("Not found.", 404, cors);
}
