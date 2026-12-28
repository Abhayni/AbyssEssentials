package com.abysslauncher.essentials.p2p;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Localhost-only Minecraft TCP bridge translating an unmodified Minecraft Java Edition
 * TCP stream <-> encrypted ReliableStreamTransport with exact byte-stream preservation,
 * ordering, bounded chunks, backpressure, half-close handling, and deterministic cleanup.
 */
public final class MinecraftTcpBridge implements AutoCloseable {
    public static final int BRIDGE_CHUNK_BYTES = 1100; // Fits cleanly inside UDP MTU after GCM + header overhead
    private final ReliableStreamTransport transport;
    private final ConnectionDiagnostics diagnostics;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Abyss-TcpBridge");
        t.setDaemon(true);
        return t;
    });

    private volatile ServerSocket loopbackServer;
    private volatile Socket localSocket;
    private volatile int loopbackPort = -1;

    public MinecraftTcpBridge(ReliableStreamTransport transport, ConnectionDiagnostics diagnostics) {
        this.transport = transport;
        this.diagnostics = diagnostics == null ? new ConnectionDiagnostics() : diagnostics;
    }

    public int loopbackPort() { return loopbackPort; }
    public String localConnectAddress() { return "127.0.0.1:" + loopbackPort; }
    public boolean isRunning() { return !closed.get() && transport.isOpen(); }

    /** Guest side: opens 127.0.0.1:0 for Minecraft's ConnectScreen and bridges the accepted socket. */
    public String startGuestListener(int acceptTimeoutMs) throws IOException {
        ServerSocket ss = new ServerSocket();
        ss.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1);
        ss.setSoTimeout(Math.max(1000, acceptTimeoutMs));
        this.loopbackServer = ss;
        this.loopbackPort = ss.getLocalPort();
        executor.submit(() -> {
            try {
                Socket accepted = ss.accept();
                accepted.setTcpNoDelay(true);
                this.localSocket = accepted;
                runBidirectionalPump(accepted);
            } catch (IOException ex) {
                if (!closed.get()) close();
            }
        });
        return localConnectAddress();
    }

    /** Host side: connects to the local singleplayer LAN port (127.0.0.1:<lanPort>) and pumps traffic. */
    public void startHostConnector(int localLanPort, int connectTimeoutMs) throws IOException {
        if (localLanPort < 1 || localLanPort > 65535) {
            throw new IllegalArgumentException("Invalid local Minecraft LAN port: " + localLanPort);
        }
        Socket sock = new Socket();
        sock.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), localLanPort), Math.max(1000, connectTimeoutMs));
        sock.setTcpNoDelay(true);
        this.localSocket = sock;
        runBidirectionalPump(sock);
    }

    /**
     * Non-blocking host side connector: establishes the loopback TCP connection synchronously
     * (failing fast on connection errors), then runs the bidirectional pump on the bridge executor.
     */
    public void startHostConnectorAsync(int localLanPort, int connectTimeoutMs) throws IOException {
        if (localLanPort < 1 || localLanPort > 65535) {
            throw new IllegalArgumentException("Invalid local Minecraft LAN port: " + localLanPort);
        }
        Socket sock = new Socket();
        sock.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), localLanPort), Math.max(1000, connectTimeoutMs));
        sock.setTcpNoDelay(true);
        this.localSocket = sock;
        executor.submit(() -> runBidirectionalPump(sock));
    }

    private void runBidirectionalPump(Socket sock) {
        java.util.concurrent.atomic.AtomicInteger remainingPumps = new java.util.concurrent.atomic.AtomicInteger(2);
        Runnable onPumpDone = () -> {
            if (remainingPumps.decrementAndGet() == 0) {
                close();
            }
        };

        // Inbound: P2P transport -> Minecraft local TCP socket
        executor.submit(() -> {
            try {
                OutputStream out = sock.getOutputStream();
                while (!closed.get()) {
                    byte[] chunk = transport.receive();
                    if (chunk == null) {
                        try { sock.shutdownOutput(); } catch (IOException ignored) {}
                        break;
                    }
                    if (chunk.length > 0) {
                        out.write(chunk);
                        out.flush();
                        diagnostics.addBytesReceived(chunk.length);
                    }
                }
            } catch (IOException ignored) {
                // Socket closed or transport interrupted.
            } finally {
                onPumpDone.run();
            }
        });

        // Outbound: Minecraft local TCP socket -> P2P transport
        try {
            InputStream in = sock.getInputStream();
            byte[] buf = new byte[BRIDGE_CHUNK_BYTES];
            int n;
            while (!closed.get() && (n = in.read(buf)) != -1) {
                if (n > 0) {
                    transport.send(buf, 0, n);
                    diagnostics.addBytesSent(n);
                }
            }
            if (!closed.get()) {
                transport.closeSend();
            }
        } catch (IOException ignored) {
            // Peer closed or local disconnect.
        } finally {
            onPumpDone.run();
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { if (loopbackServer != null) loopbackServer.close(); } catch (IOException ignored) {}
        try { if (localSocket != null) localSocket.close(); } catch (IOException ignored) {}
        transport.close();
        executor.shutdownNow();
    }
}
