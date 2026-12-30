package com.abysslauncher.essentials.p2p;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parsed short-lived TURN credentials (RFC 8656 / Cloudflare Realtime TURN).
 * Credentials expire automatically (default 1 hour); secrets are redacted from toString().
 */
public record TurnCredentials(
        String host,
        int port,
        String username,
        String credential,
        int ttlSeconds,
        List<String> urls
) {
    public TurnCredentials {
        urls = urls == null ? List.of() : List.copyOf(urls);
    }

    public boolean isValid() {
        return host != null && !host.isBlank()
                && port >= 1 && port <= 65535
                && username != null && !username.isBlank()
                && credential != null && !credential.isBlank();
    }

    /**
     * Parses either an abyss-api /turn-creds JSON object ({configured, ttl, iceServers})
     * or a raw Cloudflare generate-ice-servers JSON object ({iceServers}).
     * Returns null when TURN is unconfigured or no UDP TURN URL is present.
     */
    public static TurnCredentials parseFromJson(JsonObject root) {
        if (root == null) return null;
        if (root.has("configured") && root.get("configured").isJsonPrimitive()
                && !root.get("configured").getAsBoolean()) {
            return null;
        }
        int ttl = 3600;
        if (root.has("ttl") && root.get("ttl").isJsonPrimitive()) {
            try { ttl = Math.max(60, Math.min(172800, root.get("ttl").getAsInt())); }
            catch (RuntimeException ignored) {}
        }
        JsonArray servers = null;
        if (root.has("iceServers")) {
            JsonElement el = root.get("iceServers");
            if (el.isJsonArray()) servers = el.getAsJsonArray();
            else if (el.isJsonObject()) {
                servers = new JsonArray();
                servers.add(el.getAsJsonObject());
            }
        }
        if (servers == null) return null;

        for (JsonElement el : servers) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String username = readStr(obj, "username");
            String credential = readStr(obj, "credential");
            if (username.isBlank() || credential.isBlank()) continue;

            List<String> urlList = readUrls(obj);
            if (urlList.isEmpty()) continue;

            HostPort selected = pickBestUdpTurn(urlList);
            if (selected != null) {
                return new TurnCredentials(selected.host(), selected.port(), username, credential, ttl, urlList);
            }
        }
        return null;
    }

    private record HostPort(String host, int port) {}

    private static HostPort pickBestUdpTurn(List<String> urls) {
        HostPort fallbackUdp = null;
        for (String raw : urls) {
            if (raw == null) continue;
            String u = raw.trim();
            String lower = u.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("turn:")) continue; // UDP client uses turn: (not turns: TLS-TCP)
            if (lower.contains("transport=tcp")) continue;

            String body = u.substring("turn:".length());
            int qIdx = body.indexOf('?');
            if (qIdx >= 0) body = body.substring(0, qIdx);
            if (body.isBlank()) continue;

            HostPort hp = parseHostPort(body, 3478);
            if (hp == null) continue;
            if (hp.port() == 3478 || lower.contains("transport=udp")) {
                if (hp.port() == 3478) return hp;
                if (fallbackUdp == null) fallbackUdp = hp;
            } else if (fallbackUdp == null) {
                fallbackUdp = hp;
            }
        }
        return fallbackUdp;
    }

    private static HostPort parseHostPort(String body, int defaultPort) {
        String host;
        int port = defaultPort;
        if (body.startsWith("[")) {
            int close = body.indexOf(']');
            if (close < 0) return null;
            host = body.substring(1, close);
            if (close + 1 < body.length() && body.charAt(close + 1) == ':') {
                port = parsePort(body.substring(close + 2));
            }
        } else {
            int colon = body.lastIndexOf(':');
            if (colon > 0) {
                host = body.substring(0, colon).trim();
                port = parsePort(body.substring(colon + 1));
            } else {
                host = body.trim();
            }
        }
        if (host.isBlank() || port < 1 || port > 65535) return null;
        return new HostPort(host, port);
    }

    private static int parsePort(String s) {
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException ex) { return -1; }
    }

    private static List<String> readUrls(JsonObject obj) {
        List<String> out = new ArrayList<>();
        if (!obj.has("urls") || obj.get("urls").isJsonNull()) return out;
        JsonElement u = obj.get("urls");
        if (u.isJsonArray()) {
            for (JsonElement item : u.getAsJsonArray()) {
                if (item.isJsonPrimitive()) out.add(item.getAsString());
            }
        } else if (u.isJsonPrimitive()) {
            out.add(u.getAsString());
        }
        return out;
    }

    private static String readStr(JsonObject obj, String key) {
        try {
            return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : "";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    @Override
    public String toString() {
        return "TurnCredentials[host=" + host + ", port=" + port + ", ttl=" + ttlSeconds + "s, credential=REDACTED]";
    }
}
