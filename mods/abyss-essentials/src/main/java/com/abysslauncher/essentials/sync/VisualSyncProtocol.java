package com.abysslauncher.essentials.sync;

import com.abysslauncher.essentials.ui.PlainText;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-JVM protocol encoder, decoder, and strict validator for abyss_sync_v1.
 *
 * Security invariants:
 * - Hard 1,024-byte UTF-8 frame cap.
 * - Catalog IDs only (zero URLs, file paths, or raw texture data).
 * - Daily-salted truncated SHA-256 worldScopeHash (never leaks raw server IPs).
 * - Clock skew check (+/- 30s), strict version range, pet scale [0.5..1.5], anim speed [0.5..2.0].
 * - Rejects control chars, section formatting codes, and injection tokens.
 */
public final class VisualSyncProtocol {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MIN_SUPPORTED_VERSION = 1;
    public static final int MAX_FRAME_BYTES = 1024;
    public static final int MAX_SLOTS = 12;
    public static final int MAX_PEERS_PER_SNAPSHOT_REQ = 32;
    public static final int MAX_NICKNAME_LEN = 24;
    public static final long MAX_CLOCK_SKEW_MS = 30_000L;
    public static final float MIN_PET_SCALE = 0.5f;
    public static final float MAX_PET_SCALE = 1.5f;
    public static final float MIN_ANIM_SPEED = 0.5f;
    public static final float MAX_ANIM_SPEED = 2.0f;
    public static final float MAX_EMOTE_DURATION_SEC = 30.0f;

    public static final Set<String> VALID_TYPES = Set.of(
            "hello", "welcome", "snapshot_req", "state_patch",
            "emote_start", "emote_stop", "visibility", "ping", "pong", "error"
    );

    public static final Set<String> VALID_SLOTS = Set.of(
            "cape", "wings", "head", "face", "back",
            "shoulder_pet", "floating_pet", "aura", "particles",
            "trail", "name_tag", "emote"
    );

    public static final Set<String> VALID_PET_STATES = Set.of(
            "IDLE", "WALK", "RUN", "FLY", "SIT", "SLEEP", "DANCE", "HIDDEN"
    );

    private static final Pattern CATALOG_ID = Pattern.compile("^[a-z0-9_]{3,48}$");
    private static final Pattern SCOPE_HASH = Pattern.compile("^[0-9a-f]{16}$");
    private static final Pattern SAFE_UID = Pattern.compile("^[A-Za-z0-9_-]{3,64}$");

    private VisualSyncProtocol() {}

    /** Computes a privacy-preserving 16-hex daily-salted SHA-256 scope identifier. */
    public static String computeWorldScopeHash(String normalizedServerOrSession) {
        return computeWorldScopeHash(normalizedServerOrSession, LocalDate.now(ZoneOffset.UTC));
    }

    public static String computeWorldScopeHash(String normalizedServerOrSession, LocalDate utcDate) {
        String base = normalizedServerOrSession == null ? "singleplayer" : normalizedServerOrSession.trim().toLowerCase(Locale.ROOT);
        String salt = (utcDate == null ? LocalDate.now(ZoneOffset.UTC) : utcDate).toString();
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((salt + "|" + base).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(Character.forDigit((digest[i] >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static boolean isValidCatalogId(String raw) {
        return raw != null && CATALOG_ID.matcher(raw).matches();
    }

    public static boolean isValidScopeHash(String raw) {
        return raw != null && SCOPE_HASH.matcher(raw).matches();
    }

    public static boolean isValidUid(String raw) {
        return raw != null && SAFE_UID.matcher(raw).matches();
    }

    public static boolean hasForbiddenChars(String s) {
        if (s == null) return false;
        if (s.contains("://") || s.indexOf('/') >= 0 || s.indexOf('\\') >= 0
                || s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('\u00A7') >= 0) {
            return true;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) return true;
        }
        return false;
    }

    public static float clampPetScale(float raw) {
        if (!Float.isFinite(raw)) return 1.0f;
        return Math.max(MIN_PET_SCALE, Math.min(MAX_PET_SCALE, raw));
    }

    public static float clampAnimSpeed(float raw) {
        if (!Float.isFinite(raw)) return 1.0f;
        return Math.max(MIN_ANIM_SPEED, Math.min(MAX_ANIM_SPEED, raw));
    }

    public static ParseResult parseAndValidate(String rawJson, long nowMs, boolean checkSkew) {
        if (rawJson == null || rawJson.isBlank()) {
            return ParseResult.error("INVALID_PAYLOAD", "Empty frame.");
        }
        byte[] bytes = rawJson.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FRAME_BYTES) {
            return ParseResult.error("INVALID_PAYLOAD", "Frame exceeds 1,024-byte cap.");
        }
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(rawJson);
            if (!parsed.isJsonObject()) {
                return ParseResult.error("INVALID_PAYLOAD", "Frame must be a JSON object.");
            }
            root = parsed.getAsJsonObject();
        } catch (RuntimeException ex) {
            return ParseResult.error("INVALID_PAYLOAD", "Malformed JSON.");
        }

        int v = getInt(root, "v", -1);
        if (v < MIN_SUPPORTED_VERSION || v > PROTOCOL_VERSION) {
            return ParseResult.error("VERSION_MISMATCH", "Unsupported protocol version: " + v);
        }
        String t = getString(root, "t", "");
        if (!VALID_TYPES.contains(t)) {
            return ParseResult.error("INVALID_PAYLOAD", "Unknown message type.");
        }
        long seq = getLong(root, "seq", -1L);
        if (seq < 0L) {
            return ParseResult.error("INVALID_PAYLOAD", "Missing or negative seq.");
        }
        long ts = getLong(root, "ts", -1L);
        if (ts < 0L) {
            return ParseResult.error("INVALID_PAYLOAD", "Missing or negative ts.");
        }
        if (checkSkew && Math.abs(nowMs - ts) > MAX_CLOCK_SKEW_MS) {
            return ParseResult.error("INVALID_PAYLOAD", "Timestamp outside +/-30s clock skew window.");
        }
        String from = getString(root, "from", "");
        if (!from.isEmpty() && !isValidUid(from)) {
            return ParseResult.error("INVALID_PAYLOAD", "Invalid sender id.");
        }
        String scope = getString(root, "scope", "");
        if (!scope.isEmpty() && !isValidScopeHash(scope)) {
            return ParseResult.error("INVALID_PAYLOAD", "Invalid worldScopeHash.");
        }

        JsonObject payload = root.has("p") && root.get("p").isJsonObject()
                ? root.getAsJsonObject("p") : new JsonObject();

        String payloadErr = validatePayload(t, payload);
        if (payloadErr != null) {
            return ParseResult.error("INVALID_PAYLOAD", payloadErr);
        }
        return ParseResult.ok(new Envelope(v, t, seq, ts, from, scope, payload));
    }

    private static String validatePayload(String type, JsonObject p) {
        return switch (type) {
            case "state_patch" -> validateStatePatch(p);
            case "emote_start" -> {
                String emoteId = getString(p, "emoteId", "");
                if (!isValidCatalogId(emoteId)) yield "Invalid emoteId.";
                if (hasForbiddenChars(emoteId)) yield "Forbidden characters in emoteId.";
                yield null;
            }
            case "emote_stop" -> {
                String reason = getString(p, "reason", "");
                yield hasForbiddenChars(reason) ? "Forbidden characters in reason." : null;
            }
            case "snapshot_req" -> {
                if (p.has("peerUuids")) {
                    if (!p.get("peerUuids").isJsonArray()) yield "peerUuids must be an array.";
                    JsonArray arr = p.getAsJsonArray("peerUuids");
                    if (arr.size() > MAX_PEERS_PER_SNAPSHOT_REQ) yield "Too many peerUuids.";
                    for (JsonElement el : arr) {
                        if (!el.isJsonPrimitive() || !isValidUid(el.getAsString())) {
                            yield "Invalid peerUuid in snapshot_req.";
                        }
                    }
                }
                yield null;
            }
            case "visibility" -> {
                String mode = getString(p, "mode", "");
                if (!mode.equals("ALL") && !mode.equals("FRIENDS") && !mode.equals("FRIENDS_ONLY")
                        && !mode.equals("SELF") && !mode.equals("SELF_ONLY")) {
                    yield "Invalid visibility mode.";
                }
                yield null;
            }
            default -> null;
        };
    }

    private static String validateStatePatch(JsonObject p) {
        if (p.has("equipped")) {
            if (!p.get("equipped").isJsonObject()) return "equipped must be an object.";
            JsonObject eq = p.getAsJsonObject("equipped");
            if (eq.size() > MAX_SLOTS) return "Too many cosmetic slots.";
            for (Map.Entry<String, JsonElement> entry : eq.entrySet()) {
                if (!VALID_SLOTS.contains(entry.getKey())) return "Unknown cosmetic slot.";
                if (entry.getValue() == null || entry.getValue().isJsonNull()) continue;
                if (!entry.getValue().isJsonPrimitive()) return "Cosmetic value must be string.";
                String val = entry.getValue().getAsString();
                if (hasForbiddenChars(val)) return "Forbidden characters in cosmetic id.";
                if (!val.isEmpty() && !isValidCatalogId(val)) return "Invalid cosmetic catalog id.";
            }
        }
        if (p.has("pet") && p.get("pet").isJsonObject()) {
            JsonObject pet = p.getAsJsonObject("pet");
            String id = getString(pet, "id", "");
            if (!id.isEmpty() && !isValidCatalogId(id)) return "Invalid pet catalog id.";
            String nick = getString(pet, "nickname", "");
            if (nick.length() > MAX_NICKNAME_LEN) return "Pet nickname too long.";
            if (hasForbiddenChars(nick)) return "Forbidden characters in pet nickname.";
            String state = getString(pet, "state", "IDLE").toUpperCase(Locale.ROOT);
            if (!VALID_PET_STATES.contains(state)) return "Invalid pet state.";
            if (pet.has("scale") && !pet.get("scale").isJsonPrimitive()) return "Invalid pet scale.";
        }
        if (p.has("anim") && p.get("anim").isJsonObject()) {
            JsonObject anim = p.getAsJsonObject("anim");
            String clipId = getString(anim, "clipId", "");
            if (!clipId.isEmpty() && !isValidCatalogId(clipId)) return "Invalid clipId.";
            String state = getString(anim, "state", "IDLE").toUpperCase(Locale.ROOT);
            if (!VALID_PET_STATES.contains(state)) return "Invalid anim state.";
            if (anim.has("speed") && !anim.get("speed").isJsonPrimitive()) return "Invalid anim speed.";
        }
        return null;
    }

    public static String encodeHello(long seq, long ts, String token, String mcUuid,
                                     String scopeHash, VisibilityPolicy.Mode visibility, String clientVer) {
        JsonObject p = new JsonObject();
        if (token != null && !token.isBlank()) p.addProperty("token", token.trim());
        if (mcUuid != null && isValidUid(mcUuid)) p.addProperty("mcUuid", mcUuid);
        p.addProperty("worldScopeHash", scopeHash);
        p.addProperty("visibility", (visibility == null ? VisibilityPolicy.Mode.ALL : visibility).protocolWireValue());
        p.addProperty("minV", MIN_SUPPORTED_VERSION);
        p.addProperty("clientVer", PlainText.sanitize(clientVer == null ? "0.1.0" : clientVer));
        JsonArray caps = new JsonArray();
        caps.add("cosmetics");
        caps.add("pets");
        caps.add("emotes");
        p.add("caps", caps);
        return encodeEnvelope("hello", seq, ts, "", scopeHash, p);
    }

    public static String encodeStatePatch(long seq, long ts, String scopeHash,
                                          Map<String, String> equipped, PetState pet, AnimState anim) {
        JsonObject p = new JsonObject();
        if (equipped != null) {
            JsonObject eq = new JsonObject();
            int count = 0;
            for (Map.Entry<String, String> entry : equipped.entrySet()) {
                if (count >= MAX_SLOTS) break;
                String slot = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase(Locale.ROOT);
                String val = entry.getValue() == null ? "" : entry.getValue().trim().toLowerCase(Locale.ROOT);
                if (VALID_SLOTS.contains(slot) && isValidCatalogId(val)) {
                    eq.addProperty(slot, val);
                    count++;
                }
            }
            p.add("equipped", eq);
        }
        if (pet != null && isValidCatalogId(pet.id())) {
            JsonObject po = new JsonObject();
            po.addProperty("id", pet.id());
            String nick = PlainText.sanitize(pet.nickname());
            if (nick.length() > MAX_NICKNAME_LEN) nick = nick.substring(0, MAX_NICKNAME_LEN);
            if (!nick.isEmpty()) po.addProperty("nickname", nick);
            po.addProperty("state", VALID_PET_STATES.contains(pet.state()) ? pet.state() : "IDLE");
            po.addProperty("scale", clampPetScale(pet.scale()));
            p.add("pet", po);
        }
        if (anim != null) {
            JsonObject ao = new JsonObject();
            ao.addProperty("state", VALID_PET_STATES.contains(anim.state()) ? anim.state() : "IDLE");
            if (anim.clipId() != null && isValidCatalogId(anim.clipId())) ao.addProperty("clipId", anim.clipId());
            ao.addProperty("startedAt", Math.max(0L, anim.startedAtMs()));
            ao.addProperty("speed", clampAnimSpeed(anim.speed()));
            p.add("anim", ao);
        }
        return encodeEnvelope("state_patch", seq, ts, "", scopeHash, p);
    }

    public static String encodeEmoteStart(long seq, long ts, String scopeHash,
                                          String emoteId, long startedAtMs, boolean loop) {
        JsonObject p = new JsonObject();
        p.addProperty("emoteId", emoteId);
        p.addProperty("startedAt", Math.max(0L, startedAtMs));
        p.addProperty("loop", loop);
        return encodeEnvelope("emote_start", seq, ts, "", scopeHash, p);
    }

    public static String encodeEmoteStop(long seq, long ts, String scopeHash, String reason) {
        JsonObject p = new JsonObject();
        p.addProperty("reason", PlainText.sanitize(reason == null ? "cancelled" : reason));
        return encodeEnvelope("emote_stop", seq, ts, "", scopeHash, p);
    }

    public static String encodeVisibility(long seq, long ts, String scopeHash, VisibilityPolicy.Mode mode) {
        JsonObject p = new JsonObject();
        p.addProperty("mode", (mode == null ? VisibilityPolicy.Mode.ALL : mode).protocolWireValue());
        return encodeEnvelope("visibility", seq, ts, "", scopeHash, p);
    }

    public static String encodeSnapshotReq(long seq, long ts, String scopeHash, List<String> peerUuids) {
        JsonObject p = new JsonObject();
        p.addProperty("scope", scopeHash);
        JsonArray arr = new JsonArray();
        if (peerUuids != null) {
            for (String uid : peerUuids) {
                if (arr.size() >= MAX_PEERS_PER_SNAPSHOT_REQ) break;
                if (isValidUid(uid)) arr.add(uid);
            }
        }
        p.add("peerUuids", arr);
        return encodeEnvelope("snapshot_req", seq, ts, "", scopeHash, p);
    }

    public static String encodePing(long seq, long ts, String scopeHash) {
        JsonObject p = new JsonObject();
        p.addProperty("ts", ts);
        return encodeEnvelope("ping", seq, ts, "", scopeHash, p);
    }

    public static String encodePong(long seq, long ts, String scopeHash) {
        JsonObject p = new JsonObject();
        p.addProperty("ts", ts);
        return encodeEnvelope("pong", seq, ts, "", scopeHash, p);
    }

    public static String encodeEnvelope(String type, long seq, long ts, String from, String scope, JsonObject payload) {
        JsonObject root = new JsonObject();
        root.addProperty("v", PROTOCOL_VERSION);
        root.addProperty("t", type);
        root.addProperty("seq", seq);
        root.addProperty("ts", ts);
        if (from != null && !from.isEmpty()) root.addProperty("from", from);
        if (scope != null && !scope.isEmpty()) root.addProperty("scope", scope);
        root.add("p", payload == null ? new JsonObject() : payload);
        String json = root.toString();
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("Encoded frame exceeds " + MAX_FRAME_BYTES + " bytes");
        }
        return json;
    }

    public static Map<String, String> extractEquipped(JsonObject p) {
        Map<String, String> out = new LinkedHashMap<>();
        if (p == null || !p.has("equipped") || !p.get("equipped").isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> entry : p.getAsJsonObject("equipped").entrySet()) {
            if (out.size() >= MAX_SLOTS) break;
            if (VALID_SLOTS.contains(entry.getKey()) && entry.getValue().isJsonPrimitive()) {
                String val = entry.getValue().getAsString().trim().toLowerCase(Locale.ROOT);
                if (isValidCatalogId(val)) out.put(entry.getKey(), val);
            }
        }
        return out;
    }

    public static PetState extractPet(JsonObject p) {
        if (p == null || !p.has("pet") || !p.get("pet").isJsonObject()) return null;
        JsonObject po = p.getAsJsonObject("pet");
        String id = getString(po, "id", "");
        if (!isValidCatalogId(id)) return null;
        String nick = PlainText.sanitize(getString(po, "nickname", ""));
        if (nick.length() > MAX_NICKNAME_LEN) nick = nick.substring(0, MAX_NICKNAME_LEN);
        String state = getString(po, "state", "IDLE").toUpperCase(Locale.ROOT);
        if (!VALID_PET_STATES.contains(state)) state = "IDLE";
        float scale = clampPetScale(getFloat(po, "scale", 1.0f));
        return new PetState(id, nick, state, scale);
    }

    public static AnimState extractAnim(JsonObject p) {
        if (p == null || !p.has("anim") || !p.get("anim").isJsonObject()) return null;
        JsonObject ao = p.getAsJsonObject("anim");
        String state = getString(ao, "state", "IDLE").toUpperCase(Locale.ROOT);
        if (!VALID_PET_STATES.contains(state)) state = "IDLE";
        String clipId = getString(ao, "clipId", "");
        if (!isValidCatalogId(clipId)) clipId = "";
        long startedAt = Math.max(0L, getLong(ao, "startedAt", 0L));
        float speed = clampAnimSpeed(getFloat(ao, "speed", 1.0f));
        return new AnimState(state, clipId, startedAt, speed);
    }

    public static List<String> extractPeerUuids(JsonObject p) {
        List<String> out = new ArrayList<>();
        if (p == null || !p.has("peerUuids") || !p.get("peerUuids").isJsonArray()) return out;
        for (JsonElement el : p.getAsJsonArray("peerUuids")) {
            if (out.size() >= MAX_PEERS_PER_SNAPSHOT_REQ) break;
            if (el.isJsonPrimitive() && isValidUid(el.getAsString())) out.add(el.getAsString());
        }
        return out;
    }

    public static String getString(JsonObject obj, String key, String fallback) {
        try {
            return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsString() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static int getInt(JsonObject obj, String key, int fallback) {
        try {
            return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsInt() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static long getLong(JsonObject obj, String key, long fallback) {
        try {
            return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsLong() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static float getFloat(JsonObject obj, String key, float fallback) {
        try {
            return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsFloat() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static boolean getBoolean(JsonObject obj, String key, boolean fallback) {
        try {
            return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsBoolean() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public record Envelope(int v, String t, long seq, long ts, String from, String scope, JsonObject p) {}

    public record PetState(String id, String nickname, String state, float scale) {}

    public record AnimState(String state, String clipId, long startedAtMs, float speed) {}

    public record ParseResult(boolean ok, Envelope envelope, String errorCode, String errorMsg) {
        static ParseResult ok(Envelope env) { return new ParseResult(true, env, "", ""); }
        static ParseResult error(String code, String msg) { return new ParseResult(false, null, code, msg); }
    }
}
