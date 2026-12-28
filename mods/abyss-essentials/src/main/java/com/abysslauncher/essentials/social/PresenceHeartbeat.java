package com.abysslauncher.essentials.social;

/**
 * Pure-JVM rate-limited presence state tracker for Abyss Essentials.
 * Sends heartbeats on status changes or every HEARTBEAT_INTERVAL_MS (30s) — never spams the backend.
 */
public final class PresenceHeartbeat {
    public static final long HEARTBEAT_INTERVAL_MS = 30_000L;
    public static final long MIN_CHANGE_INTERVAL_MS = 3_000L;

    private String lastStatus = "";
    private String lastMcVersion = "";
    private long lastSentAtMs;

    public synchronized boolean shouldSend(String status, String mcVersion, long nowMs) {
        String safeStatus = status == null || status.isBlank() ? "online" : status.trim().toLowerCase();
        String safeVer = mcVersion == null ? "" : mcVersion.trim();
        if (lastSentAtMs == 0L) return true;
        boolean changed = !safeStatus.equals(lastStatus) || !safeVer.equals(lastMcVersion);
        long elapsed = nowMs - lastSentAtMs;
        if (changed && elapsed >= MIN_CHANGE_INTERVAL_MS) return true;
        return elapsed >= HEARTBEAT_INTERVAL_MS;
    }

    public synchronized void markSent(String status, String mcVersion, long nowMs) {
        this.lastStatus = status == null || status.isBlank() ? "online" : status.trim().toLowerCase();
        this.lastMcVersion = mcVersion == null ? "" : mcVersion.trim();
        this.lastSentAtMs = nowMs;
    }

    public synchronized void reset() {
        this.lastStatus = "";
        this.lastMcVersion = "";
        this.lastSentAtMs = 0L;
    }

    public synchronized String lastStatus() {
        return lastStatus;
    }
}
