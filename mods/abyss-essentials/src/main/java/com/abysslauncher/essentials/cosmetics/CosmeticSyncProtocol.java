package com.abysslauncher.essentials.cosmetics;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compact, versioned, rate-limited UUID-based multiplayer cosmetic sync codec.
 * Sends ONLY cosmetic IDs and clamped customization parameters — NEVER 3D model blobs.
 * Unknown/unsupported cosmetic IDs are rejected safely so missing assets never crash clients.
 */
public final class CosmeticSyncProtocol {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MAX_PAYLOAD_BYTES = 2048;
    public static final long MIN_SYNC_INTERVAL_MS = 500L;
    public static final Set<String> VALID_SLOTS = Set.of(
            "hat", "head", "face", "helmet", "wings", "back", "cape", "pets", "companion", "particles"
    );

    public record SyncSnapshot(
            int version,
            String catalogVersion,
            UUID playerUuid,
            long timestampMs,
            Map<String, String> equipped,
            Map<String, CosmeticCustomization> customizations
    ) {}

    private final Map<UUID, Long> lastAcceptedMs = new ConcurrentHashMap<>();
    private final Map<UUID, SyncSnapshot> remoteStates = new ConcurrentHashMap<>();

    public static String encode(
            UUID playerUuid,
            Map<String, String> equipped,
            Map<String, CosmeticCustomization> customizations,
            long nowMs
    ) {
        JsonObject root = new JsonObject();
        root.addProperty("v", PROTOCOL_VERSION);
        root.addProperty("cv", CosmeticsCatalog.CATALOG_VERSION);
        root.addProperty("uuid", playerUuid.toString());
        root.addProperty("ts", nowMs);

        JsonObject eq = new JsonObject();
        JsonObject cust = new JsonObject();
        for (var e : equipped.entrySet()) {
            String slot = e.getKey();
            String cid = e.getValue();
            if (!VALID_SLOTS.contains(slot) || cid == null) continue;
            if (CosmeticsCatalog.findById(cid) == null) continue;
            eq.addProperty(slot, cid);
            CosmeticCustomization cc = customizations.get(cid);
            if (cc != null) cust.add(cid, cc.toJson());
        }
        root.add("eq", eq);
        root.add("cust", cust);
        return root.toString();
    }

    public static SyncSnapshot decode(String rawJson) {
        if (rawJson == null || rawJson.length() > MAX_PAYLOAD_BYTES) return null;
        try {
            JsonObject o = JsonParser.parseString(rawJson).getAsJsonObject();
            int v = o.has("v") ? o.get("v").getAsInt() : 0;
            if (v != PROTOCOL_VERSION) return null;
            String cv = o.has("cv") && o.get("cv").isJsonPrimitive() ? o.get("cv").getAsString() : "";
            UUID uuid = UUID.fromString(o.get("uuid").getAsString());
            long ts = o.has("ts") ? o.get("ts").getAsLong() : 0L;

            Map<String, String> eq = new LinkedHashMap<>();
            if (o.has("eq") && o.get("eq").isJsonObject()) {
                for (var e : o.getAsJsonObject("eq").entrySet()) {
                    if (!VALID_SLOTS.contains(e.getKey()) || !e.getValue().isJsonPrimitive()) continue;
                    String cid = e.getValue().getAsString().trim();
                    // Server/client catalog validation: ignore unknown cosmetic IDs safely.
                    if (CosmeticsCatalog.findById(cid) != null) {
                        eq.put(e.getKey(), cid);
                    }
                }
            }
            Map<String, CosmeticCustomization> cust = new LinkedHashMap<>();
            if (o.has("cust") && o.get("cust").isJsonObject()) {
                for (var e : o.getAsJsonObject("cust").entrySet()) {
                    if (eq.containsValue(e.getKey()) && e.getValue().isJsonObject()) {
                        cust.put(e.getKey(), CosmeticCustomization.fromJson(e.getValue().getAsJsonObject()));
                    }
                }
            }
            return new SyncSnapshot(v, cv, uuid, ts, Map.copyOf(eq), Map.copyOf(cust));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Applies an incoming remote sync payload with per-player rate limiting. */
    public boolean applyRemotePayload(String rawJson, long nowMs) {
        SyncSnapshot snap = decode(rawJson);
        if (snap == null) return false;
        Long prev = lastAcceptedMs.get(snap.playerUuid());
        if (prev != null && (nowMs - prev) < MIN_SYNC_INTERVAL_MS) {
            return false;
        }
        lastAcceptedMs.put(snap.playerUuid(), nowMs);
        if (snap.equipped().isEmpty()) {
            remoteStates.remove(snap.playerUuid());
        } else {
            remoteStates.put(snap.playerUuid(), snap);
        }
        return true;
    }

    public SyncSnapshot getRemoteState(UUID playerUuid) {
        return playerUuid == null ? null : remoteStates.get(playerUuid);
    }

    public void removePlayer(UUID playerUuid) {
        if (playerUuid == null) return;
        remoteStates.remove(playerUuid);
        lastAcceptedMs.remove(playerUuid);
    }

    public int trackedPlayerCount() {
        return remoteStates.size();
    }

    public void clear() {
        remoteStates.clear();
        lastAcceptedMs.clear();
    }
}
