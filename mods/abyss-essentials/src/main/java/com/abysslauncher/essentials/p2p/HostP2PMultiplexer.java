package com.abysslauncher.essentials.p2p;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Host-side multi-guest P2P multiplexer for private 4–5 player Minecraft sessions.
 *
 * Capacity: MAX_TOTAL_PLAYERS = 5 (1 host + up to MAX_GUESTS = 4 concurrent guests).
 * Each guest receives an isolated UDP socket, directional AES-256-GCM keys,
 * ReliableStreamTransport, MinecraftTcpBridge (connecting to 127.0.0.1:<lanPort>),
 * and rolling ConnectionDiagnostics — so kicking one guest never disrupts others.
 */
public final class HostP2PMultiplexer implements AutoCloseable {
    public static final int MAX_TOTAL_PLAYERS = 5;
    public static final int MAX_GUESTS = MAX_TOTAL_PLAYERS - 1;

    private final Map<String, GuestSlot> guests = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile int localLanPort;

    public HostP2PMultiplexer() {
        this(0);
    }

    public HostP2PMultiplexer(int localLanPort) {
        this.localLanPort = localLanPort;
    }

    public void setLocalLanPort(int localLanPort) {
        if (localLanPort < 1 || localLanPort > 65535) {
            throw new IllegalArgumentException("Invalid local Minecraft LAN port: " + localLanPort);
        }
        this.localLanPort = localLanPort;
    }

    public int localLanPort() { return localLanPort; }
    public int activeGuestCount() { return guests.size(); }
    public int totalPlayerCount() { return 1 + guests.size(); }
    public Set<String> activeGuestUids() { return Set.copyOf(guests.keySet()); }
    public boolean isClosed() { return closed.get(); }

    /**
     * Attaches an authenticated direct P2P guest transport and bridges it to the host's
     * local Minecraft LAN port (127.0.0.1:<lanPort>). Rejects a 5th guest (max 5 total players).
     */
    public synchronized GuestSlot attachGuest(
            String guestUid,
            DatagramSocket socket,
            InetSocketAddress remoteAddr,
            PeerIdentityVerifier.SessionKeys keys,
            int connectTimeoutMs
    ) throws IOException {
        if (socket == null || remoteAddr == null) {
            safeCleanup((UdpReliableStreamTransport.PacketChannel) null, keys);
            if (socket != null) try { socket.close(); } catch (RuntimeException ignored) {}
            throw new IllegalArgumentException("socket and remoteAddr are required.");
        }
        return attachGuest(
                guestUid,
                new UdpReliableStreamTransport.DirectUdpChannel(socket, remoteAddr),
                keys,
                connectTimeoutMs,
                ConnectionDiagnostics.Mode.DIRECT_P2P
        );
    }

    /**
     * Attaches an authenticated guest transport (Direct P2P UDP or Cloudflare TURN Relay)
     * and bridges it to the host's local Minecraft LAN port (127.0.0.1:<lanPort>).
     * Rejects a 5th guest (max 5 total players).
     */
    public synchronized GuestSlot attachGuest(
            String guestUid,
            UdpReliableStreamTransport.PacketChannel channel,
            PeerIdentityVerifier.SessionKeys keys,
            int connectTimeoutMs,
            ConnectionDiagnostics.Mode mode
    ) throws IOException {
        if (closed.get()) {
            safeCleanup(channel, keys);
            throw new IllegalStateException("Host P2P multiplexer is closed.");
        }
        if (guestUid == null || guestUid.isBlank()) {
            safeCleanup(channel, keys);
            throw new IllegalArgumentException("guestUid is required.");
        }
        if (channel == null) {
            safeCleanup(null, keys);
            throw new IllegalArgumentException("channel is required.");
        }
        if (localLanPort < 1 || localLanPort > 65535) {
            safeCleanup(channel, keys);
            throw new IllegalStateException("Local Minecraft LAN port is not ready.");
        }
        if (!guests.containsKey(guestUid) && guests.size() >= MAX_GUESTS) {
            safeCleanup(channel, keys);
            throw new IllegalStateException("World is full (max " + MAX_TOTAL_PLAYERS + " players).");
        }
        // Replace stale slot for the same guestUid cleanly on reconnect.
        kickGuest(guestUid);

        ConnectionDiagnostics diag = new ConnectionDiagnostics();
        diag.setMode(mode == null ? ConnectionDiagnostics.Mode.DIRECT_P2P : mode);
        if (mode == ConnectionDiagnostics.Mode.RELAY_CONNECTED) {
            diag.recordRelayFallback("cloudflare_turn_relay");
        }
        UdpReliableStreamTransport transport = null;
        MinecraftTcpBridge bridge = null;
        try {
            transport = new UdpReliableStreamTransport(channel, keys, true, diag);
            bridge = new MinecraftTcpBridge(transport, diag);
            bridge.startHostConnectorAsync(localLanPort, connectTimeoutMs);
        } catch (IOException | RuntimeException ex) {
            if (bridge != null) bridge.close();
            else if (transport != null) transport.close();
            else channel.close();
            if (keys != null) keys.wipe();
            throw ex;
        }
        GuestSlot slot = new GuestSlot(guestUid, channel, keys, transport, bridge, diag);
        guests.put(guestUid, slot);
        return slot;
    }

    /** Disconnects and wipes keys for a single guest without affecting other connected players. */
    public boolean kickGuest(String guestUid) {
        if (guestUid == null) return false;
        GuestSlot removed = guests.remove(guestUid);
        if (removed == null) return false;
        removed.close();
        return true;
    }

    public ConnectionDiagnostics.Snapshot diagnosticsFor(String guestUid) {
        GuestSlot slot = guestUid == null ? null : guests.get(guestUid);
        return slot == null ? null : slot.diagnostics.snapshot();
    }

    public List<ConnectionDiagnostics.Snapshot> allDiagnostics() {
        List<ConnectionDiagnostics.Snapshot> out = new ArrayList<>();
        for (GuestSlot slot : guests.values()) {
            out.add(slot.diagnostics.snapshot());
        }
        return out;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        for (String uid : new ArrayList<>(guests.keySet())) {
            kickGuest(uid);
        }
    }

    private static void safeCleanup(UdpReliableStreamTransport.PacketChannel channel, PeerIdentityVerifier.SessionKeys keys) {
        if (channel != null) {
            try { channel.close(); } catch (RuntimeException ignored) {}
        }
        if (keys != null) keys.wipe();
    }

    public static final class GuestSlot implements AutoCloseable {
        public final String guestUid;
        private final UdpReliableStreamTransport.PacketChannel channel;
        private final PeerIdentityVerifier.SessionKeys keys;
        public final UdpReliableStreamTransport transport;
        public final MinecraftTcpBridge bridge;
        public final ConnectionDiagnostics diagnostics;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        GuestSlot(String guestUid,
                  UdpReliableStreamTransport.PacketChannel channel,
                  PeerIdentityVerifier.SessionKeys keys,
                  UdpReliableStreamTransport transport,
                  MinecraftTcpBridge bridge,
                  ConnectionDiagnostics diagnostics) {
            this.guestUid = guestUid;
            this.channel = channel;
            this.keys = keys;
            this.transport = transport;
            this.bridge = bridge;
            this.diagnostics = diagnostics;
        }

        public boolean isOpen() { return !closed.get() && bridge.isRunning(); }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            try { bridge.close(); } catch (RuntimeException ignored) {}
            try { channel.close(); } catch (RuntimeException ignored) {}
            if (keys != null) keys.wipe();
        }
    }
}
