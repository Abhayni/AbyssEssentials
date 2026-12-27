package com.abysslauncher.essentials.connection;

/**
 * In-memory session credential & lifecycle store for active Abyss hosting or guest sessions.
 * Temporary relay tokens are NEVER written to disk and are wiped immediately on stop().
 */
public final class ConnectionSessionManager {
    public enum Phase {
        IDLE,
        OPENING_LAN,
        CONNECTING_DIRECT,
        CONNECTING_RELAY,
        HOSTING_DIRECT,
        HOSTING_RELAY,
        JOINING,
        CONNECTED,
        RECONNECTING,
        STOPPING,
        FAILED
    }

    private volatile Phase phase = Phase.IDLE;
    private volatile String activeSessionId = "";
    private volatile String activeProvider = "";
    private volatile String activeEndpoint = "";
    private volatile String statusDetail = "Idle";
    private volatile String lastError = "";
    private volatile ConnectionProvider.RelayCredentials tempCredentials;
    private volatile int localLanPort;
    private volatile boolean relayed;
    private volatile long startedAtMs;
    private volatile long updatedAtMs;

    public synchronized void transition(Phase next, String detail) {
        this.phase = next;
        this.statusDetail = detail == null ? next.name() : detail;
        this.updatedAtMs = System.currentTimeMillis();
        if (next == Phase.HOSTING_DIRECT || next == Phase.HOSTING_RELAY || next == Phase.CONNECTED) {
            if (startedAtMs == 0L) startedAtMs = updatedAtMs;
            lastError = "";
        }
    }

    public synchronized void fail(String message) {
        this.phase = Phase.FAILED;
        this.lastError = message == null ? "Connection failed." : message;
        this.statusDetail = this.lastError;
        this.updatedAtMs = System.currentTimeMillis();
    }

    public synchronized void setHostSession(String sessionId, String provider, String endpoint, int lanPort,
                                            boolean relayed, ConnectionProvider.RelayCredentials creds) {
        this.activeSessionId = sessionId == null ? "" : sessionId;
        this.activeProvider = provider == null ? "" : provider;
        this.activeEndpoint = endpoint == null ? "" : endpoint;
        this.localLanPort = lanPort;
        this.relayed = relayed;
        this.tempCredentials = creds;
        this.updatedAtMs = System.currentTimeMillis();
    }

    public synchronized void setGuestSession(String sessionId, String provider, String localConnectAddr,
                                             boolean relayed, ConnectionProvider.RelayCredentials creds) {
        this.activeSessionId = sessionId == null ? "" : sessionId;
        this.activeProvider = provider == null ? "" : provider;
        this.activeEndpoint = localConnectAddr == null ? "" : localConnectAddr;
        this.relayed = relayed;
        this.tempCredentials = creds;
        this.updatedAtMs = System.currentTimeMillis();
    }

    /** Wipes temporary credentials and resets state back to IDLE immediately. */
    public synchronized void clear() {
        this.tempCredentials = null;
        this.activeSessionId = "";
        this.activeProvider = "";
        this.activeEndpoint = "";
        this.localLanPort = 0;
        this.relayed = false;
        this.startedAtMs = 0L;
        this.lastError = "";
        this.phase = Phase.IDLE;
        this.statusDetail = "Idle";
        this.updatedAtMs = System.currentTimeMillis();
    }

    public Phase phase() { return phase; }
    public String activeSessionId() { return activeSessionId; }
    public String activeProvider() { return activeProvider; }
    public String activeEndpoint() { return activeEndpoint; }
    public String statusDetail() { return statusDetail; }
    public String lastError() { return lastError; }
    public int localLanPort() { return localLanPort; }
    public boolean isRelayed() { return relayed; }
    public long startedAtMs() { return startedAtMs; }
    public long updatedAtMs() { return updatedAtMs; }
    public boolean hasCredentials() { return tempCredentials != null; }
    public ConnectionProvider.RelayCredentials credentials() { return tempCredentials; }
}
