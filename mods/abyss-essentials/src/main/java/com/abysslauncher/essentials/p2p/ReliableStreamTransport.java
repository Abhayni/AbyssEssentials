package com.abysslauncher.essentials.p2p;

import java.io.Closeable;
import java.io.IOException;

/**
 * Abstraction for an encrypted, reliable, ordered byte-stream transport used by MinecraftTcpBridge.
 * Decouples Abyss from any single library so UdpReliableStreamTransport (pure Java AES-256-GCM ARQ)
 * or an optional future QUIC (Kwik) adapter can plug in seamlessly on Windows and Android ARM64.
 */
public interface ReliableStreamTransport extends Closeable {
    String transportName();

    boolean isEncrypted();

    boolean isOpen();

    /** Sends raw bytes preserving exact ordering and applying backpressure when the window is full. */
    void send(byte[] data, int offset, int length) throws IOException;

    /** Blocks until the next ordered chunk arrives, or returns null on clean EOF/FIN. */
    byte[] receive() throws IOException;

    /** Signals half-close (no more outbound data) while still permitting inbound bytes until remote FIN. */
    void closeSend() throws IOException;

    @Override
    void close();
}
