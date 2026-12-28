package com.abysslauncher.essentials.connection;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Map;
import java.util.Set;

/**
 * Pure-JVM encoder/decoder/validator for the versioned v1 Abyss Relay JSON control protocol.
 * Mirrors relay-server/protocol.go strictly:
 * - Rejects unsupported protocol versions
 * - Rejects unknown message types
 * - Rejects unknown fields (blocks arbitrary destination / open-proxy injection)
 * - Enforces maximum control message size (4096 bytes)
 */
public final class RelayControlProtocol {
    public static final int VERSION = 1;
    public static final int MAX_MESSAGE_BYTES = 4096;
    public static final int MAX_TOKEN_LENGTH = 2048;

    public static final String MSG_HOST_REGISTER = "HOST_REGISTER";
    public static final String MSG_HOST_REGISTERED = "HOST_REGISTERED";
    public static final String MSG_GUEST_REQUEST = "GUEST_REQUEST";
    public static final String MSG_GUEST_AUTHORIZED = "GUEST_AUTHORIZED";
    public static final String MSG_GUEST_CONNECTED = "GUEST_CONNECTED";
    public static final String MSG_SESSION_STATUS = "SESSION_STATUS";
    public static final String MSG_HEARTBEAT = "HEARTBEAT";
    public static final String MSG_HEARTBEAT_ACK = "HEARTBEAT_ACK";
    public static final String MSG_CONNECTION_CLOSED = "CONNECTION_CLOSED";
    public static final String MSG_SESSION_CLOSED = "SESSION_CLOSED";
    public static final String MSG_ERROR = "ERROR";

    private static final Set<String> VALID_TYPES = Set.of(
            MSG_HOST_REGISTER,
            MSG_HOST_REGISTERED,
            MSG_GUEST_REQUEST,
            MSG_GUEST_AUTHORIZED,
            MSG_GUEST_CONNECTED,
            MSG_SESSION_STATUS,
            MSG_HEARTBEAT,
            MSG_HEARTBEAT_ACK,
            MSG_CONNECTION_CLOSED,
            MSG_SESSION_CLOSED,
            MSG_ERROR
    );

    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "v", "type", "sessionId", "requestId", "auth", "expiresAt",
            "streamId", "guests", "maxGuests", "code", "message"
    );

    private static final Gson GSON = new Gson();

    private RelayControlProtocol() {}

    public record Envelope(
            int version,
            String type,
            String sessionId,
            String requestId,
            String auth,
            long expiresAt,
            long streamId,
            int guests,
            int maxGuests,
            String code,
            String message
    ) {
        public static Envelope hostRegister(String sessionId, String requestId, String auth) {
            return new Envelope(VERSION, MSG_HOST_REGISTER, nonNull(sessionId), nonNull(requestId), nonNull(auth), 0, 0, 0, 0, "", "");
        }

        public static Envelope guestRequest(String sessionId, String requestId, String auth) {
            return new Envelope(VERSION, MSG_GUEST_REQUEST, nonNull(sessionId), nonNull(requestId), nonNull(auth), 0, 0, 0, 0, "", "");
        }

        public static Envelope heartbeat(String requestId) {
            return new Envelope(VERSION, MSG_HEARTBEAT, "", nonNull(requestId), "", 0, 0, 0, 0, "", "");
        }
    }

    public static String encode(Envelope env) {
        if (env == null) throw new IllegalArgumentException("Envelope is required.");
        if (env.version() != VERSION) throw new IllegalArgumentException("Unsupported protocol version: " + env.version());
        if (!VALID_TYPES.contains(env.type())) throw new IllegalArgumentException("Unknown control message type: " + env.type());
        if (nonNull(env.auth()).length() > MAX_TOKEN_LENGTH) throw new IllegalArgumentException("Auth token exceeds maximum length.");

        JsonObject obj = new JsonObject();
        obj.addProperty("v", VERSION);
        obj.addProperty("type", env.type());
        addIfNotBlank(obj, "sessionId", env.sessionId());
        addIfNotBlank(obj, "requestId", env.requestId());
        addIfNotBlank(obj, "auth", env.auth());
        if (env.expiresAt() > 0) obj.addProperty("expiresAt", env.expiresAt());
        if (env.streamId() > 0) obj.addProperty("streamId", env.streamId());
        if (env.guests() > 0) obj.addProperty("guests", env.guests());
        if (env.maxGuests() > 0) obj.addProperty("maxGuests", env.maxGuests());
        addIfNotBlank(obj, "code", env.code());
        addIfNotBlank(obj, "message", env.message());

        String json = GSON.toJson(obj);
        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("Encoded control message exceeds " + MAX_MESSAGE_BYTES + " bytes.");
        }
        return json;
    }

    public static Envelope decode(String line) {
        if (line == null || line.isBlank()) throw new IllegalArgumentException("Empty control message.");
        String trimmed = line.trim();
        if (trimmed.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("Control message exceeds " + MAX_MESSAGE_BYTES + " bytes.");
        }
        JsonElement el;
        try {
            el = JsonParser.parseString(trimmed);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Malformed control JSON.", ex);
        }
        if (!el.isJsonObject()) throw new IllegalArgumentException("Control message must be a JSON object.");
        JsonObject obj = el.getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            if (!ALLOWED_FIELDS.contains(e.getKey())) {
                throw new IllegalArgumentException("Forbidden or unknown control field: " + e.getKey());
            }
        }
        int version = intOr(obj, "v", -1);
        if (version != VERSION) throw new IllegalArgumentException("Unsupported protocol version: " + version);
        String type = strOr(obj, "type", "");
        if (!VALID_TYPES.contains(type)) throw new IllegalArgumentException("Unknown control message type: " + type);
        String auth = strOr(obj, "auth", "");
        if (auth.length() > MAX_TOKEN_LENGTH) throw new IllegalArgumentException("Auth token exceeds maximum length.");
        return new Envelope(
                version,
                type,
                strOr(obj, "sessionId", ""),
                strOr(obj, "requestId", ""),
                auth,
                longOr(obj, "expiresAt", 0L),
                longOr(obj, "streamId", 0L),
                intOr(obj, "guests", 0),
                intOr(obj, "maxGuests", 0),
                strOr(obj, "code", ""),
                strOr(obj, "message", "")
        );
    }

    private static void addIfNotBlank(JsonObject obj, String key, String value) {
        if (value != null && !value.isBlank()) obj.addProperty(key, value);
    }

    private static String nonNull(String s) { return s == null ? "" : s; }

    private static String strOr(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try { return obj.get(key).getAsString(); } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Invalid string field: " + key);
        }
    }

    private static int intOr(JsonObject obj, String key, int fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try { return obj.get(key).getAsInt(); } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Invalid integer field: " + key);
        }
    }

    private static long longOr(JsonObject obj, String key, long fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try { return obj.get(key).getAsLong(); } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Invalid long field: " + key);
        }
    }
}
