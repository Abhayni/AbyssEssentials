package com.abysslauncher.essentials.world;

import com.abysslauncher.essentials.connection.NatTraversalEngine;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Adapter connecting NatTraversalEngine.SignalTransport directly to the existing
 * WorldHostingApi signaling endpoints (no duplicate APIs).
 */
public final class WorldHostingSignalTransport implements NatTraversalEngine.SignalTransport {
    private static final long HTTP_TIMEOUT_SECONDS = 8L;
    private final WorldHostingApi api;

    public WorldHostingSignalTransport(WorldHostingApi api) {
        this.api = api;
    }

    @Override
    public void publishCandidates(String sessionId, String role, List<NatTraversalEngine.IceCandidate> candidates)
            throws IOException {
        JsonArray arr = new JsonArray();
        if (candidates != null) {
            for (NatTraversalEngine.IceCandidate c : candidates) {
                JsonObject obj = new JsonObject();
                obj.addProperty("id", c.id());
                obj.addProperty("type", c.type());
                obj.addProperty("ip", c.ip());
                obj.addProperty("port", c.port());
                obj.addProperty("priority", c.priority());
                obj.addProperty("expiresAtMs", c.expiresAtMs());
                arr.add(obj);
            }
        }
        try {
            api.postSignalCandidates(sessionId, role, arr).get(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted publishing ICE candidates.", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IOException("Failed to publish ICE candidates: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<NatTraversalEngine.IceCandidate> pollRemoteCandidates(String sessionId, String remoteRole)
            throws IOException {
        JsonElement el;
        try {
            el = api.getSignal(sessionId).get(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted polling ICE candidates.", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IOException("Failed to poll ICE candidates: " + ex.getMessage(), ex);
        }
        List<NatTraversalEngine.IceCandidate> out = new ArrayList<>();
        if (el == null || !el.isJsonObject()) return out;
        JsonObject root = el.getAsJsonObject();
        String key = "host".equalsIgnoreCase(remoteRole) ? "hostCandidates" : "guestCandidates";
        if (!root.has(key) || !root.get(key).isJsonArray()) return out;
        for (JsonElement item : root.getAsJsonArray(key)) {
            if (item == null || !item.isJsonObject()) continue;
            JsonObject c = item.getAsJsonObject();
            String ip = str(c, "ip");
            int port = intVal(c, "port", 0);
            if (ip.isBlank() || port <= 0 || port > 65535) continue;
            out.add(new NatTraversalEngine.IceCandidate(
                    str(c, "id"),
                    str(c, "type").isBlank() ? "srflx" : str(c, "type"),
                    ip,
                    port,
                    intVal(c, "priority", 50),
                    longVal(c, "expiresAtMs", System.currentTimeMillis() + 60_000L)
            ));
        }
        return out;
    }

    @Override
    public void reportState(String sessionId, String state, String mode) {
        api.postSignalState(sessionId, state, mode);
    }

    private static String str(JsonObject o, String k) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().trim() : ""; }
        catch (RuntimeException ignored) { return ""; }
    }

    private static int intVal(JsonObject o, String k, int fallback) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsInt() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static long longVal(JsonObject o, String k, long fallback) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }
}
