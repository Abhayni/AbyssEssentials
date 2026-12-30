package com.abysslauncher.essentials.p2p;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-Java 21 AES-256-GCM encrypted, reliable, ordered stream transport over UDP.
 * Zero native dependencies — runs identically on Windows PC and Android ARM64 launchers.
 *
 * Security:
 *   - Distinct 256-bit keys per direction (derived via PeerIdentityVerifier HKDF-SHA256).
 *   - 96-bit monotonic nonce per packet ([4B dirTag][8B counter]) + 64-slot anti-replay window.
 *   - GCM auth tag rejects any tampered or forged datagram before parsing.
 * Reliability:
 *   - Bounded sliding window (32 chunks, <= 1150 B each), cumulative ACK, retransmit backoff,
 *     bounded inbound queue (64 chunks) with backpressure, half-close FIN, and PING/PONG RTT.
 */
public final class UdpReliableStreamTransport implements ReliableStreamTransport {
    public static final int MAX_PAYLOAD = 1150;
    public static final int WINDOW_SIZE = 32;
    public static final int MAX_INBOUND_QUEUE = 64;
    private static final int GCM_TAG_BITS = 128;
    private static final int INNER_HEADER = 11; // 1B type + 4B seq + 4B ack + 2B len
    private static final int OUTER_HEADER = 8;  // 8B pktCounter
    private static final int MAX_DATAGRAM = OUTER_HEADER + INNER_HEADER + MAX_PAYLOAD + 16;

    private static final byte TYPE_DATA = 1;
    private static final byte TYPE_ACK  = 2;
    private static final byte TYPE_FIN  = 3;
    private static final byte TYPE_PING = 4;
    private static final byte TYPE_PONG = 5;

    private static final byte[] EOF_SENTINEL = new byte[0];

    /**
     * Minimal datagram packet transport abstraction allowing the exact same AES-256-GCM
     * reliable stream to run over Direct UDP OR Cloudflare Realtime TURN ChannelData.
     */
    public interface PacketChannel extends AutoCloseable {
        void send(byte[] data, int offset, int length) throws IOException;
        /** Returns next received datagram bytes, or null on poll timeout. */
        byte[] receive(int timeoutMs) throws IOException;
        @Override
        void close();
    }

    static final class DirectUdpChannel implements PacketChannel {
        private final DatagramSocket socket;
        private final InetSocketAddress peerAddr;
        private final byte[] recvBuf = new byte[MAX_DATAGRAM];
        private final DatagramPacket recvPacket = new DatagramPacket(recvBuf, recvBuf.length);

        DirectUdpChannel(DatagramSocket socket, InetSocketAddress peerAddr) throws IOException {
            this.socket = socket;
            this.peerAddr = peerAddr;
            this.socket.setSoTimeout(250);
        }

        @Override
        public void send(byte[] data, int offset, int length) throws IOException {
            socket.send(new DatagramPacket(data, offset, length, peerAddr));
        }

        @Override
        public byte[] receive(int timeoutMs) throws IOException {
            recvPacket.setLength(recvBuf.length);
            try {
                socket.receive(recvPacket);
                return Arrays.copyOfRange(recvBuf, recvPacket.getOffset(), recvPacket.getOffset() + recvPacket.getLength());
            } catch (SocketTimeoutException ignored) {
                return null;
            }
        }

        @Override
        public void close() {
            socket.close();
        }
    }

    private final PacketChannel channel;
    private final SecretKeySpec sendKey;
    private final SecretKeySpec recvKey;
    private final int sendDirTag;
    private final int recvDirTag;
    private final ConnectionDiagnostics diagnostics;

    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicBoolean sendClosed = new AtomicBoolean(false);
    private final AtomicLong sendPktCounter = new AtomicLong(1);
    private final AtomicInteger nextSendSeq = new AtomicInteger(1);
    private final AtomicInteger lastAckedSeq = new AtomicInteger(0);
    private final AtomicInteger expectedRecvSeq = new AtomicInteger(1);
    private final AtomicBoolean remoteFin = new AtomicBoolean(false);

    // Anti-replay state for inbound AES-GCM packet counters
    private final Object replayLock = new Object();
    private long highestRecvCounter = 0;
    private long replayBitmap = 0L;

    private final Map<Integer, PendingPacket> inFlight = new ConcurrentHashMap<>();
    private final TreeMap<Integer, byte[]> reorderBuf = new TreeMap<>();
    private final BlockingQueue<byte[]> inboundQueue = new LinkedBlockingQueue<>(MAX_INBOUND_QUEUE);
    private final Object windowLock = new Object();

    private final Thread recvThread;
    private final ScheduledExecutorService timer;

    public UdpReliableStreamTransport(DatagramSocket socket,
                                      InetSocketAddress peerAddr,
                                      PeerIdentityVerifier.SessionKeys keys,
                                      boolean isHost,
                                      ConnectionDiagnostics diagnostics) throws IOException {
        this(new DirectUdpChannel(socket, peerAddr), keys, isHost, diagnostics);
    }

    public UdpReliableStreamTransport(PacketChannel channel,
                                      PeerIdentityVerifier.SessionKeys keys,
                                      boolean isHost,
                                      ConnectionDiagnostics diagnostics) {
        this.channel = channel;
        this.sendKey = new SecretKeySpec(isHost ? keys.hostToGuestKey() : keys.guestToHostKey(), "AES");
        this.recvKey = new SecretKeySpec(isHost ? keys.guestToHostKey() : keys.hostToGuestKey(), "AES");
        this.sendDirTag = isHost ? 0x48324731 : 0x47324831; // "H2G1" / "G2H1"
        this.recvDirTag = isHost ? 0x47324831 : 0x48324731;
        this.diagnostics = diagnostics == null ? new ConnectionDiagnostics() : diagnostics;

        this.recvThread = new Thread(this::receiveLoop, "Abyss-P2P-Recv");
        this.recvThread.setDaemon(true);
        this.recvThread.start();

        this.timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Abyss-P2P-Timer");
            t.setDaemon(true);
            return t;
        });
        this.timer.scheduleAtFixedRate(this::retransmitTick, 50, 50, TimeUnit.MILLISECONDS);
        this.timer.scheduleAtFixedRate(this::sendPingSafe, 2000, 3000, TimeUnit.MILLISECONDS);
    }

    @Override
    public String transportName() { return "AbyssUdpAesGcm"; }

    @Override
    public boolean isEncrypted() { return true; }

    @Override
    public boolean isOpen() { return open.get(); }

    @Override
    public void send(byte[] data, int offset, int length) throws IOException {
        if (!open.get() || sendClosed.get()) throw new IOException("Transport closed");
        int pos = offset;
        int end = offset + length;
        while (pos < end) {
            if (!open.get() || sendClosed.get()) throw new IOException("Transport closed");
            int chunkLen = Math.min(MAX_PAYLOAD, end - pos);
            byte[] slice = Arrays.copyOfRange(data, pos, pos + chunkLen);
            waitForWindowSlot();
            int seq = nextSendSeq.getAndIncrement();
            long now = System.currentTimeMillis();
            PendingPacket pending = new PendingPacket(TYPE_DATA, seq, slice, now, 70);
            inFlight.put(seq, pending);
            sendEncrypted(TYPE_DATA, seq, expectedRecvSeq.get() - 1, slice);
            pos += chunkLen;
        }
    }

    private void waitForWindowSlot() throws IOException {
        synchronized (windowLock) {
            while (open.get() && inFlight.size() >= WINDOW_SIZE) {
                try {
                    windowLock.wait(50);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted waiting for send window", ex);
                }
            }
        }
    }

    @Override
    public byte[] receive() throws IOException {
        while (open.get() || !inboundQueue.isEmpty()) {
            try {
                byte[] item = inboundQueue.poll(100, TimeUnit.MILLISECONDS);
                if (item != null) {
                    return item == EOF_SENTINEL ? null : item;
                }
                if (remoteFin.get() && inboundQueue.isEmpty() && reorderBuf.isEmpty()) {
                    return null;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted waiting for receive", ex);
            }
        }
        return null;
    }

    @Override
    public void closeSend() throws IOException {
        if (!sendClosed.compareAndSet(false, true)) return;
        int seq = nextSendSeq.getAndIncrement();
        PendingPacket fin = new PendingPacket(TYPE_FIN, seq, new byte[0], System.currentTimeMillis(), 70);
        inFlight.put(seq, fin);
        sendEncrypted(TYPE_FIN, seq, expectedRecvSeq.get() - 1, new byte[0]);
    }

    public int inFlightCount() { return inFlight.size(); }

    private void sendPingSafe() {
        if (!open.get()) return;
        try {
            byte[] ts = ByteBuffer.allocate(8).putLong(System.nanoTime()).array();
            sendEncrypted(TYPE_PING, 0, expectedRecvSeq.get() - 1, ts);
        } catch (IOException ignored) {}
    }

    private void sendEncrypted(byte type, int seq, int ack, byte[] payload) throws IOException {
        long counter = sendPktCounter.getAndIncrement();
        ByteBuffer inner = ByteBuffer.allocate(INNER_HEADER + payload.length);
        inner.put(type).putInt(seq).putInt(ack).putShort((short) payload.length).put(payload);
        byte[] plaintext = inner.array();

        byte[] iv = buildIv(sendDirTag, counter);
        byte[] ciphertext;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, sendKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            ciphertext = cipher.doFinal(plaintext);
        } catch (GeneralSecurityException ex) {
            throw new IOException("AES-GCM encrypt failed", ex);
        }

        ByteBuffer wire = ByteBuffer.allocate(OUTER_HEADER + ciphertext.length);
        wire.putLong(counter).put(ciphertext);
        byte[] bytes = wire.array();
        channel.send(bytes, 0, bytes.length);
    }

    private void receiveLoop() {
        while (open.get()) {
            try {
                byte[] pktBytes = channel.receive(250);
                if (pktBytes == null || pktBytes.length < OUTER_HEADER + INNER_HEADER + 16) continue;
                ByteBuffer wire = ByteBuffer.wrap(pktBytes);
                long counter = wire.getLong();
                if (!checkAndCheckReplayWindow(counter)) continue;

                byte[] ct = new byte[wire.remaining()];
                wire.get(ct);
                byte[] plaintext;
                try {
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE, recvKey, new GCMParameterSpec(GCM_TAG_BITS, buildIv(recvDirTag, counter)));
                    plaintext = cipher.doFinal(ct);
                } catch (GeneralSecurityException ex) {
                    continue; // Drop forged/tampered datagram silently
                }
                if (plaintext.length < INNER_HEADER) continue;
                recordAcceptedCounter(counter);

                ByteBuffer inner = ByteBuffer.wrap(plaintext);
                byte type = inner.get();
                int seq = inner.getInt();
                int ack = inner.getInt();
                int len = inner.getShort() & 0xFFFF;
                if (len != inner.remaining() || len > MAX_PAYLOAD) continue;
                byte[] payload = new byte[len];
                if (len > 0) inner.get(payload);

                handleAck(ack);
                switch (type) {
                    case TYPE_DATA -> handleData(seq, payload);
                    case TYPE_FIN  -> handleFin(seq);
                    case TYPE_PING -> sendEncrypted(TYPE_PONG, 0, expectedRecvSeq.get() - 1, payload);
                    case TYPE_PONG -> {
                        if (payload.length == 8) {
                            long sentNs = ByteBuffer.wrap(payload).getLong();
                            long rttMicros = Math.max(0L, (System.nanoTime() - sentNs) / 1000L);
                            diagnostics.recordRttMicros(rttMicros);
                        }
                    }
                    case TYPE_ACK -> { /* Handled above */ }
                    default -> { /* Ignore unknown */ }
                }
            } catch (IOException ex) {
                if (!open.get()) break;
            }
        }
    }

    private boolean checkAndCheckReplayWindow(long counter) {
        if (counter <= 0) return false;
        synchronized (replayLock) {
            if (counter > highestRecvCounter) return true;
            long diff = highestRecvCounter - counter;
            if (diff >= 64) return false;
            return (replayBitmap & (1L << diff)) == 0;
        }
    }

    private void recordAcceptedCounter(long counter) {
        synchronized (replayLock) {
            if (counter > highestRecvCounter) {
                long shift = counter - highestRecvCounter;
                replayBitmap = shift >= 64 ? 1L : ((replayBitmap << shift) | 1L);
                highestRecvCounter = counter;
            } else {
                long diff = highestRecvCounter - counter;
                if (diff < 64) replayBitmap |= (1L << diff);
            }
        }
    }

    private void handleAck(int ack) {
        if (ack <= lastAckedSeq.get()) return;
        lastAckedSeq.set(ack);
        boolean freed = false;
        for (Integer seq : inFlight.keySet()) {
            if (seq <= ack) {
                inFlight.remove(seq);
                freed = true;
            }
        }
        if (freed) {
            synchronized (windowLock) {
                windowLock.notifyAll();
            }
        }
    }

    private void handleData(int seq, byte[] payload) throws IOException {
        synchronized (reorderBuf) {
            int expected = expectedRecvSeq.get();
            if (seq == expected) {
                if (!enqueueInbound(payload)) return; // Backpressure: skip ACK so sender retries
                expectedRecvSeq.incrementAndGet();
                while (reorderBuf.containsKey(expectedRecvSeq.get())) {
                    byte[] buffered = reorderBuf.get(expectedRecvSeq.get());
                    if (buffered == EOF_SENTINEL) {
                        reorderBuf.remove(expectedRecvSeq.get());
                        expectedRecvSeq.incrementAndGet();
                        remoteFin.set(true);
                        inboundQueue.offer(EOF_SENTINEL);
                        break;
                    }
                    if (!enqueueInbound(buffered)) break;
                    reorderBuf.remove(expectedRecvSeq.get());
                    expectedRecvSeq.incrementAndGet();
                }
            } else if (seq > expected && seq < expected + WINDOW_SIZE && reorderBuf.size() < WINDOW_SIZE) {
                reorderBuf.putIfAbsent(seq, payload);
            }
        }
        sendEncrypted(TYPE_ACK, 0, expectedRecvSeq.get() - 1, new byte[0]);
    }

    private void handleFin(int seq) throws IOException {
        synchronized (reorderBuf) {
            int expected = expectedRecvSeq.get();
            if (seq == expected) {
                expectedRecvSeq.incrementAndGet();
                remoteFin.set(true);
                inboundQueue.offer(EOF_SENTINEL);
            } else if (seq > expected && seq < expected + WINDOW_SIZE) {
                reorderBuf.putIfAbsent(seq, EOF_SENTINEL);
            }
        }
        sendEncrypted(TYPE_ACK, 0, expectedRecvSeq.get() - 1, new byte[0]);
    }

    private boolean enqueueInbound(byte[] data) {
        try {
            return inboundQueue.offer(data, 50, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void retransmitTick() {
        try {
            if (!open.get() || inFlight.isEmpty()) return;
            long now = System.currentTimeMillis();
            for (PendingPacket pkt : inFlight.values()) {
                if (now - pkt.lastSentMs >= pkt.rtoMs) {
                    try {
                        sendEncrypted(pkt.type, pkt.seq, expectedRecvSeq.get() - 1, pkt.payload);
                        pkt.lastSentMs = now;
                        pkt.rtoMs = Math.min(400L, pkt.rtoMs * 2L);
                        diagnostics.recordRetransmit();
                    } catch (IOException ignored) {
                        if (!open.get()) return;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Keep scheduler alive on transient socket errors.
        }
    }

    private static byte[] buildIv(int dirTag, long counter) {
        return ByteBuffer.allocate(12).putInt(dirTag).putLong(counter).array();
    }

    @Override
    public void close() {
        if (!open.compareAndSet(true, false)) return;
        timer.shutdownNow();
        channel.close();
        inboundQueue.offer(EOF_SENTINEL);
        synchronized (windowLock) {
            windowLock.notifyAll();
        }
    }

    private static final class PendingPacket {
        final byte type;
        final int seq;
        final byte[] payload;
        volatile long lastSentMs;
        volatile long rtoMs;

        PendingPacket(byte type, int seq, byte[] payload, long lastSentMs, long rtoMs) {
            this.type = type;
            this.seq = seq;
            this.payload = payload;
            this.lastSentMs = lastSentMs;
            this.rtoMs = rtoMs;
        }
    }
}
