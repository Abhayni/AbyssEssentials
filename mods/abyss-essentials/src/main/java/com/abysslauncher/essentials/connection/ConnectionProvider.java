package com.abysslauncher.essentials.connection;

/**
 * Pluggable transport provider used by AbyssConnectionManager so the mod is never
 * tightly coupled to a single tunnel or relay implementation.
 */
public interface ConnectionProvider {
    String name();

    boolean isActive();

    String statusMessage();

    /** Starts host-side connectivity for the local singleplayer LAN port. */
    HostEndpoint startHost(int localLanPort, RelayCredentials credentials) throws Exception;

    /** Starts guest-side connectivity and returns a local loopback address for Minecraft to join. */
    GuestEndpoint startGuest(RelayCredentials credentials) throws Exception;

    /** Optional host-side guest stream kick support (no-op if provider does not multiplex). */
    default void kickStream(int streamId) {}

    /** Releases all sockets, threads, and temporary resources cleanly. */
    void stop();

    record RelayCredentials(String relayHost, int hostPort, int guestPort, boolean useTls, String token, String sessionId) {
        public boolean isUsableForHost() {
            return relayHost != null && !relayHost.isBlank() && hostPort > 0 && hostPort <= 65535
                    && token != null && !token.isBlank();
        }

        public boolean isUsableForGuest() {
            return relayHost != null && !relayHost.isBlank() && guestPort > 0 && guestPort <= 65535
                    && token != null && !token.isBlank();
        }
    }

    record HostEndpoint(String providerName, String mode, String publicAddress, boolean relayed) {}

    record GuestEndpoint(String providerName, String localConnectAddress, int localProxyPort, boolean relayed) {}
}
