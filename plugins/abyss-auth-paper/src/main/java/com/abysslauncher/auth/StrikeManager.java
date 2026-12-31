package com.abysslauncher.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread-safe persistent 3-strike IP ban tracker (zero Bukkit dependencies).
 * Supports escalating temp bans (recommended for shared Jio/Airtel/Wi-Fi IPs) or permanent bans.
 */
public final class StrikeManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path storeFile;
    private int maxStrikes;
    private long strikeWindowMs;
    private boolean permanentMode;
    private List<Long> escalatingDurationsMs;
    private boolean allowLocalhostBan;

    private final Map<String, List<Long>> strikesByIp = new HashMap<>();
    private final Map<String, BanEntry> bansByIp = new HashMap<>();
    private final Map<String, Integer> offensesByIp = new HashMap<>();

    public StrikeManager(
            Path storeFile,
            int maxStrikes,
            long strikeWindowMinutes,
            String banMode,
            List<Integer> escalatingMinutes,
            boolean allowLocalhostBan
    ) {
        this.storeFile = storeFile;
        updateConfig(maxStrikes, strikeWindowMinutes, banMode, escalatingMinutes, allowLocalhostBan);
        load();
    }

    public synchronized void updateConfig(
            int maxStrikes,
            long strikeWindowMinutes,
            String banMode,
            List<Integer> escalatingMinutes,
            boolean allowLocalhostBan
    ) {
        this.maxStrikes = Math.max(1, maxStrikes);
        this.strikeWindowMs = Math.max(1L, strikeWindowMinutes) * 60_000L;
        this.permanentMode = "permanent".equalsIgnoreCase(banMode == null ? "" : banMode.trim());
        List<Long> durations = new ArrayList<>();
        if (escalatingMinutes != null) {
            for (Integer mins : escalatingMinutes) {
                if (mins != null && mins > 0) durations.add(mins.longValue() * 60_000L);
            }
        }
        if (durations.isEmpty()) {
            durations.add(30L * 60_000L);
            durations.add(120L * 60_000L);
            durations.add(1440L * 60_000L);
        }
        this.escalatingDurationsMs = durations;
        this.allowLocalhostBan = allowLocalhostBan;
    }

    public synchronized BanStatus checkBan(String rawIp, long nowMs) {
        String ip = normalizeIp(rawIp);
        if (ip.isEmpty()) return BanStatus.notBanned();
        BanEntry entry = bansByIp.get(ip);
        if (entry == null) return BanStatus.notBanned();
        if (entry.banUntilMs != -1L && nowMs >= entry.banUntilMs) {
            bansByIp.remove(ip);
            save();
            return BanStatus.notBanned();
        }
        long remainingMs = entry.banUntilMs == -1L ? -1L : Math.max(0L, entry.banUntilMs - nowMs);
        return new BanStatus(true, entry.banUntilMs == -1L, remainingMs, entry.reason, entry.offenseCount);
    }

    public synchronized StrikeOutcome recordStrike(String rawIp, String reason, long nowMs) {
        String ip = normalizeIp(rawIp);
        if (ip.isEmpty()) {
            return new StrikeOutcome(0, maxStrikes, false, false, 0L);
        }
        List<Long> list = strikesByIp.computeIfAbsent(ip, k -> new ArrayList<>());
        list.removeIf(ts -> nowMs - ts > strikeWindowMs);
        list.add(nowMs);
        int count = list.size();
        if (count < maxStrikes) {
            return new StrikeOutcome(count, maxStrikes, false, false, 0L);
        }

        // Reached max strikes within window.
        list.clear();
        if (!allowLocalhostBan && isLoopback(ip)) {
            return new StrikeOutcome(maxStrikes, maxStrikes, false, false, 0L);
        }

        int offense = offensesByIp.getOrDefault(ip, 0) + 1;
        offensesByIp.put(ip, offense);

        long durationMs;
        long banUntilMs;
        boolean perm = this.permanentMode;
        if (perm) {
            durationMs = -1L;
            banUntilMs = -1L;
        } else {
            int idx = Math.min(offense - 1, escalatingDurationsMs.size() - 1);
            durationMs = escalatingDurationsMs.get(idx);
            banUntilMs = nowMs + durationMs;
        }

        String safeReason = (reason == null || reason.isBlank()) ? "Repeated failed AbyssAuth attempts" : reason.trim();
        if (safeReason.length() > 160) safeReason = safeReason.substring(0, 160);
        bansByIp.put(ip, new BanEntry(ip, banUntilMs, safeReason, offense, nowMs));
        save();
        return new StrikeOutcome(maxStrikes, maxStrikes, true, perm, durationMs);
    }

    public synchronized int getStrikeCount(String rawIp, long nowMs) {
        String ip = normalizeIp(rawIp);
        List<Long> list = strikesByIp.get(ip);
        if (list == null) return 0;
        list.removeIf(ts -> nowMs - ts > strikeWindowMs);
        return list.size();
    }

    public synchronized boolean unban(String rawIp) {
        String ip = normalizeIp(rawIp);
        boolean removed = bansByIp.remove(ip) != null;
        strikesByIp.remove(ip);
        offensesByIp.remove(ip);
        if (removed) save();
        return removed;
    }

    public synchronized List<BanEntry> listActiveBans(long nowMs) {
        boolean dirty = false;
        List<BanEntry> active = new ArrayList<>();
        var it = bansByIp.entrySet().iterator();
        while (it.hasNext()) {
            BanEntry entry = it.next().getValue();
            if (entry.banUntilMs != -1L && nowMs >= entry.banUntilMs) {
                it.remove();
                dirty = true;
            } else {
                active.add(entry);
            }
        }
        if (dirty) save();
        return active;
    }

    public static String formatDuration(long ms) {
        if (ms < 0) return "PERMANENT";
        long totalSec = Math.max(1L, (ms + 999L) / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) return hours + "h" + (mins > 0 ? " " + mins + "m" : "");
        if (mins > 0) return mins + "m" + (secs > 0 && mins < 5 ? " " + secs + "s" : "");
        return secs + "s";
    }

    public static String normalizeIp(String rawIp) {
        if (rawIp == null) return "";
        String ip = rawIp.trim();
        if (ip.startsWith("/")) ip = ip.substring(1);
        int zone = ip.indexOf('%');
        if (zone > 0) ip = ip.substring(0, zone);
        return ip.toLowerCase();
    }

    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip)
                || "::1".equals(ip)
                || "0:0:0:0:0:0:0:1".equals(ip)
                || "localhost".equalsIgnoreCase(ip);
    }

    private synchronized void load() {
        if (storeFile == null || !Files.isRegularFile(storeFile)) return;
        try {
            String raw = Files.readString(storeFile, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            bansByIp.clear();
            offensesByIp.clear();
            if (root.has("bans") && root.get("bans").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("bans");
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    String ip = normalizeIp(o.has("ip") ? o.get("ip").getAsString() : "");
                    if (ip.isEmpty()) continue;
                    long until = o.has("banUntilMs") ? o.get("banUntilMs").getAsLong() : 0L;
                    String reason = o.has("reason") ? o.get("reason").getAsString() : "AbyssAuth 3-strike ban";
                    int offense = o.has("offenseCount") ? o.get("offenseCount").getAsInt() : 1;
                    long created = o.has("createdAtMs") ? o.get("createdAtMs").getAsLong() : 0L;
                    bansByIp.put(ip, new BanEntry(ip, until, reason, offense, created));
                }
            }
            if (root.has("offenses") && root.get("offenses").isJsonObject()) {
                JsonObject offs = root.getAsJsonObject("offenses");
                for (var entry : offs.entrySet()) {
                    if (entry.getValue().isJsonPrimitive()) {
                        offensesByIp.put(normalizeIp(entry.getKey()), entry.getValue().getAsInt());
                    }
                }
            }
        } catch (Exception ignored) {
            // Corrupt file starts clean rather than crashing the server.
        }
    }

    private synchronized void save() {
        if (storeFile == null) return;
        try {
            if (storeFile.getParent() != null) Files.createDirectories(storeFile.getParent());
            JsonObject root = new JsonObject();
            JsonArray arr = new JsonArray();
            for (BanEntry b : bansByIp.values()) {
                JsonObject o = new JsonObject();
                o.addProperty("ip", b.ip);
                o.addProperty("banUntilMs", b.banUntilMs);
                o.addProperty("reason", b.reason);
                o.addProperty("offenseCount", b.offenseCount);
                o.addProperty("createdAtMs", b.createdAtMs);
                arr.add(o);
            }
            root.add("bans", arr);
            JsonObject offs = new JsonObject();
            for (var e : offensesByIp.entrySet()) {
                offs.addProperty(e.getKey(), e.getValue());
            }
            root.add("offenses", offs);

            Path tmp = storeFile.resolveSibling(storeFile.getFileName().toString() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, storeFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, storeFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // Logging handled by plugin caller if needed.
        }
    }

    public record BanEntry(String ip, long banUntilMs, String reason, int offenseCount, long createdAtMs) {}

    public record BanStatus(boolean banned, boolean permanent, long remainingMs, String reason, int offenseCount) {
        static BanStatus notBanned() {
            return new BanStatus(false, false, 0L, "", 0);
        }
    }

    public record StrikeOutcome(int strikes, int maxStrikes, boolean bannedNow, boolean permanent, long banDurationMs) {}
}
