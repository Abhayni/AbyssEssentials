package com.abysslauncher.essentials.connection;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Dedicated Abyss TCP Relay client speaking the exact 9-byte binary mux protocol
 * implemented in relay-server/framing.go:
 *   [1B type][4B big-endian streamId][4B big-endian payloadLen <= 32768][payload]
 *
 * Host mode opens an outbound tunnel to relayHost:hostPort and forwards streams to 127.0.0.1:<lanPort>.
 * Guest mode authenticates to relayHost:guestPort (consuming the single-use guestToken once) and exposes
 * a local loopback proxy on 127.0.0.1:<ephemeral> for Minecraft's ConnectScreen to join unmodified.
 */
public final class RelayConnectionProvider implements ConnectionProvider {
    public static final byte FRAME_OPEN  = 0x01;
    public static final byte FRAME_DATA  = 0x02;
    public static final byte FRAME_CLOSE = 0x03;
    public static final byte FRAME_PING  = 0x04;
    public static final byte FRAME_PONG  = 0x05;
    public static final byte FRAME_KICK  = 0x06;
    public static final int MAX_FRAME_SIZE = 32 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;

    private final Object writeLock = new Object();
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean intentionalStop = new AtomicBoolean(false);
    private final Map<Integer, Socket> hostStreams = new ConcurrentHashMap<>();

    private volatile Runnable onUnexpectedDisconnect;
    private volatile String status = "Idle";
    private volatile Socket controlSocket;
    private volatile DataOutputStream controlOut;
    private volatile ServerSocket guestLoopback;
    private volatile Socket guestUpstream;

    public void setOnUnexpectedDisconnect(Runnable callback) {
        this.onUnexpectedDisconnect = callback;
    }

    @Override
    public String name() { return "AbyssRelay"; }

    @Override
    public boolean isActive() { return active.get(); }

    @Override
    public String statusMessage() { return status; }

    @Override
    public HostEndpoint startHost(int localLanPort, RelayCredentials credentials) throws IOException {
        if (credentials == null || !credentials.isUsableForHost()) {
            throw new IOException("Relay host credentials are missing or invalid.");
        }
        if (localLanPort <= 0 || localLanPort > 65535) {
            throw new IOException("Invalid local Minecraft LAN port.");
        }
        stop();
        intentionalStop.set(false);

        Socket sock = openTransport(credentials.relayHost(), credentials.hostPort(), credentials.useTls());
        try {
            sock.setTcpNoDelay(true);
            sock.setSoTimeout(CONNECT_TIMEOUT_MS);
            OutputStream rawOut = sock.getOutputStream();
            rawOut.write(("HOST_HELLO " + credentials.token() + "\n").getBytes(StandardCharsets.UTF_8));
            rawOut.flush();

            BufferedInputStream bin = new BufferedInputStream(sock.getInputStream());
            String line = readAsciiLine(bin, 1024);
            if (!line.startsWith("OK ")) {
                throw new IOException(humanError(line));
            }
            String assignedId = line.substring(3).trim();
            sock.setSoTimeout(0);

            this.controlSocket = sock;
            this.controlOut = new DataOutputStream(rawOut);
            this.active.set(true);
            this.status = "Relay Active (" + assignedId + ")";

            Thread reader = new Thread(() -> runHostMuxLoop(new DataInputStream(bin), localLanPort), "abyss-relay-host");
            reader.setDaemon(true);
            reader.start();

            String publicLabel = credentials.relayHost() + ":" + credentials.guestPort();
            return new HostEndpoint(name(), "relay", publicLabel, true);
        } catch (IOException ex) {
            safeClose(sock);
            throw ex;
        }
    }

    @Override
    public GuestEndpoint startGuest(RelayCredentials credentials) throws IOException {
        if (credentials == null || !credentials.isUsableForGuest()) {
            throw new IOException("Relay guest credentials are missing or invalid.");
        }
        stop();
        intentionalStop.set(false);

        Socket upstream = openTransport(credentials.relayHost(), credentials.guestPort(), credentials.useTls());
        ServerSocket loopback = null;
        try {
            upstream.setTcpNoDelay(true);
            upstream.setSoTimeout(CONNECT_TIMEOUT_MS);
            OutputStream out = upstream.getOutputStream();
            out.write(("GUEST_HELLO " + credentials.token() + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();

            BufferedInputStream bin = new BufferedInputStream(upstream.getInputStream());
            String line = readAsciiLine(bin, 1024);
            if (!"OK".equals(line)) {
                throw new IOException(humanError(line));
            }
            upstream.setSoTimeout(0);

            loopback = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
            int proxyPort = loopback.getLocalPort();

            this.guestUpstream = upstream;
            this.guestLoopback = loopback;
            this.active.set(true);
            this.status = "Relay proxy ready on 127.0.0.1:" + proxyPort;

            final ServerSocket server = loopback;
            Thread proxyThread = new Thread(() -> runGuestProxy(server, upstream, bin), "abyss-relay-guest");
            proxyThread.setDaemon(true);
            proxyThread.start();

            return new GuestEndpoint(name(), "127.0.0.1:" + proxyPort, proxyPort, true);
        } catch (IOException ex) {
            safeClose(upstream);
            safeClose(loopback);
            throw ex;
        }
    }

    @Override
    public void kickStream(int streamId) {
        Socket local = hostStreams.remove(streamId);
        safeClose(local);
        try {
            writeFrame(FRAME_KICK, streamId, null, 0);
        } catch (IOException ignored) {
            // Stream already gone or relay closing.
        }
    }

    @Override
    public void stop() {
        intentionalStop.set(true);
        closeResources();
        status = "Stopped";
    }

    private void closeResources() {
        active.set(false);
        for (Socket s : hostStreams.values()) {
            safeClose(s);
        }
        hostStreams.clear();
        safeClose(controlSocket);
        controlSocket = null;
        controlOut = null;
        safeClose(guestLoopback);
        guestLoopback = null;
        safeClose(guestUpstream);
        guestUpstream = null;
    }

    private void runHostMuxLoop(DataInputStream in, int localLanPort) {
        boolean unexpected = false;
        try {
            while (active.get()) {
                byte type = in.readByte();
                int streamId = in.readInt();
                int length = in.readInt();
                if (length < 0 || length > MAX_FRAME_SIZE) {
                    throw new IOException("Relay sent invalid frame length: " + length);
                }
                byte[] payload = length > 0 ? new byte[length] : null;
                if (payload != null) {
                    in.readFully(payload);
                }
                switch (type) {
                    case FRAME_PING -> writeFrame(FRAME_PONG, 0, null, 0);
                    case FRAME_PONG -> {}
                    case FRAME_OPEN -> openLocalStream(streamId, localLanPort);
                    case FRAME_DATA -> {
                        Socket local = hostStreams.get(streamId);
                        if (local != null && payload != null) {
                            try {
                                OutputStream out = local.getOutputStream();
                                out.write(payload);
                                out.flush();
                            } catch (IOException ex) {
                                hostStreams.remove(streamId);
                                safeClose(local);
                                writeFrame(FRAME_CLOSE, streamId, null, 0);
                            }
                        }
                    }
                    case FRAME_CLOSE, FRAME_KICK -> {
                        Socket local = hostStreams.remove(streamId);
                        safeClose(local);
                    }
                    default -> throw new IOException("Unknown relay frame type: " + type);
                }
            }
        } catch (IOException ignored) {
            unexpected = !intentionalStop.get();
        } finally {
            closeResources();
            if (unexpected) {
                status = "Disconnected (reconnecting...)";
                Runnable cb = this.onUnexpectedDisconnect;
                if (cb != null) {
                    Thread t = new Thread(cb, "abyss-relay-recover");
                    t.setDaemon(true);
                    t.start();
                }
            }
        }
    }

    private void openLocalStream(int streamId, int localLanPort) {
        Thread t = new Thread(() -> {
            Socket local = null;
            try {
                local = new Socket();
                local.setTcpNoDelay(true);
                local.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), localLanPort), 4_000);
                hostStreams.put(streamId, local);

                InputStream in = local.getInputStream();
                byte[] buf = new byte[MAX_FRAME_SIZE];
                int read;
                while (active.get() && (read = in.read(buf)) != -1) {
                    writeFrame(FRAME_DATA, streamId, buf, read);
                }
            } catch (IOException ignored) {
                // Local server closed or refused connection.
            } finally {
                hostStreams.remove(streamId);
                safeClose(local);
                if (active.get()) {
                    try { writeFrame(FRAME_CLOSE, streamId, null, 0); } catch (IOException ignored) {}
                }
            }
        }, "abyss-relay-stream-" + streamId);
        t.setDaemon(true);
        t.start();
    }

    private void runGuestProxy(ServerSocket loopback, Socket upstream, BufferedInputStream upstreamIn) {
        Socket clientSock = null;
        try {
            long deadline = System.currentTimeMillis() + 30_000L;
            byte[] firstChunk = new byte[MAX_FRAME_SIZE];
            int firstRead = -1;
            // Skip zero-byte readiness probes so the single-use upstream relay stream stays intact
            // until Minecraft's actual ConnectScreen handshake writes bytes.
            while (active.get()) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) return;
                loopback.setSoTimeout((int) Math.min(remaining, 30_000L));
                Socket candidate = loopback.accept();
                candidate.setTcpNoDelay(true);
                candidate.setSoTimeout(10_000);
                int n;
                try {
                    n = candidate.getInputStream().read(firstChunk);
                } catch (IOException probeErr) {
                    safeClose(candidate);
                    continue;
                }
                if (n <= 0) {
                    safeClose(candidate);
                    continue;
                }
                candidate.setSoTimeout(0);
                clientSock = candidate;
                firstRead = n;
                break;
            }
            if (clientSock == null || firstRead <= 0) return;
            final Socket local = clientSock;

            Thread downstream = new Thread(() -> {
                try {
                    pipe(upstreamIn, local.getOutputStream());
                } catch (IOException ignored) {
                } finally {
                    safeClose(local);
                    safeClose(upstream);
                }
            }, "abyss-relay-guest-down");
            downstream.setDaemon(true);
            downstream.start();

            OutputStream upOut = upstream.getOutputStream();
            upOut.write(firstChunk, 0, firstRead);
            upOut.flush();
            pipe(local.getInputStream(), upOut);
        } catch (IOException ignored) {
            // Timed out waiting for Minecraft ConnectScreen or stream ended.
        } finally {
            safeClose(clientSock);
            closeResources();
        }
    }

    private void writeFrame(byte type, int streamId, byte[] payload, int len) throws IOException {
        synchronized (writeLock) {
            DataOutputStream out = this.controlOut;
            if (out == null) throw new IOException("Relay control tunnel closed.");
            if (len < 0 || len > MAX_FRAME_SIZE) throw new IOException("Frame payload too large.");
            out.writeByte(type);
            out.writeInt(streamId);
            out.writeInt(len);
            if (len > 0 && payload != null) {
                out.write(payload, 0, len);
            }
            out.flush();
        }
    }

    private static Socket openTransport(String host, int port, boolean useTls) throws IOException {
        if (!useTls) {
            InetAddress addr = InetAddress.getByName(host);
            if (!addr.isLoopbackAddress()) {
                throw new IOException("Refusing unencrypted relay connection to non-loopback host: " + host);
            }
            Socket plain = new Socket();
            plain.connect(new InetSocketAddress(addr, port), CONNECT_TIMEOUT_MS);
            return plain;
        }
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket tls = (SSLSocket) factory.createSocket();
        configureTlsParameters(tls);
        tls.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        tls.startHandshake();
        return tls;
    }

    /** Enables RFC 2818 / HTTPS hostname verification so valid certs for other hosts are rejected. */
    static void configureTlsParameters(SSLSocket socket) {
        javax.net.ssl.SSLParameters params = socket.getSSLParameters();
        if (params == null) {
            params = new javax.net.ssl.SSLParameters();
        }
        params.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(params);
    }

    private static void pipe(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[MAX_FRAME_SIZE];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
            out.flush();
        }
    }

    private static String readAsciiLine(InputStream in, int maxLen) throws IOException {
        StringBuilder sb = new StringBuilder();
        while (sb.length() < maxLen) {
            int b = in.read();
            if (b == -1) throw new EOFException("Relay closed connection during handshake.");
            if (b == '\n') return sb.toString().trim();
            if (b != '\r') sb.append((char) b);
        }
        throw new IOException("Relay handshake line too long.");
    }

    private static String humanError(String line) {
        return switch (line) {
            case "ERR unauthorized" -> "Relay authorization failed or token expired.";
            case "ERR session_offline", "ERR session_closed" -> "Host's world session is offline.";
            case "ERR session_full" -> "Host's world is full.";
            case "ERR relay_full" -> "Relay server is temporarily at capacity.";
            case "ERR host_unreachable" -> "Could not reach the host's world.";
            default -> "Relay rejected connection (" + line + ").";
        };
    }

    private static void safeClose(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (IOException ignored) {}
    }
}
