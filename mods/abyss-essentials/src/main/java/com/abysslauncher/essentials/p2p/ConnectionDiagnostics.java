package com.abysslauncher.essentials.p2p;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe diagnostics snapshot for P2P-first + Go Relay fallback connections.
 * Reports honest transport mode and bounded rolling latency samples (never leaks tokens or home IPs).
 */
public final class ConnectionDiagnostics {
    public enum Mode {
        CONNECTING,
        DIRECT_P2P,
        RELAY_CONNECTED,
        RECONNECTING,
        FAILED
    }

    public enum FailureReason {
        NONE,
        SYMMETRIC_NAT,
        NO_CANDIDATES,
        PROBE_TIMEOUT,
        TICKET_INVALID,
        RELAY_NOT_CONFIGURED
    }

    private static final int MAX_RTT_SAMPLES = 128;

    private volatile Mode mode = Mode.CONNECTING;
    private volatile FailureReason failureReason = FailureReason.NONE;
    private volatile String fallbackReason = "";
    private volatile String lastError = "";
    private volatile long connectTimeMs = -1L;

    private final AtomicLong bytesSent = new AtomicLong();
    private final AtomicLong bytesReceived = new AtomicLong();
    private final AtomicLong retransmits = new AtomicLong();
    private final AtomicInteger directAttempts = new AtomicInteger();
    private final AtomicInteger relayFallbacks = new AtomicInteger();

    private final long[] rttSamplesMicros = new long[MAX_RTT_SAMPLES];
    private int rttIndex = 0;
    private int rttCount = 0;

    public void setMode(Mode mode) { this.mode = mode == null ? Mode.CONNECTING : mode; }
    public Mode mode() { return mode; }

    public void setFailureReason(FailureReason reason) {
        this.failureReason = reason == null ? FailureReason.NONE : reason;
    }
    public FailureReason failureReason() { return failureReason; }

    public void setConnectTimeMs(long ms) { this.connectTimeMs = ms; }
    public long connectTimeMs() { return connectTimeMs; }

    public void recordDirectAttempt() { directAttempts.incrementAndGet(); }
    public void recordRelayFallback(String reason) {
        relayFallbacks.incrementAndGet();
        this.fallbackReason = reason == null ? "" : reason;
    }

    public void setLastError(String error) { this.lastError = error == null ? "" : error; }
    public void addBytesSent(long n) { if (n > 0) bytesSent.addAndGet(n); }
    public void addBytesReceived(long n) { if (n > 0) bytesReceived.addAndGet(n); }
    public void recordRetransmit() { retransmits.incrementAndGet(); }

    public synchronized void recordRttMicros(long micros) {
        if (micros < 0) return;
        rttSamplesMicros[rttIndex] = micros;
        rttIndex = (rttIndex + 1) % MAX_RTT_SAMPLES;
        if (rttCount < MAX_RTT_SAMPLES) rttCount++;
    }

    public synchronized Snapshot snapshot() {
        double medMs = -1.0;
        double p95Ms = -1.0;
        if (rttCount > 0) {
            long[] copy = Arrays.copyOf(rttSamplesMicros, rttCount);
            Arrays.sort(copy);
            medMs = copy[rttCount / 2] / 1000.0;
            int p95Idx = Math.min(rttCount - 1, (int) Math.ceil(rttCount * 0.95) - 1);
            p95Ms = copy[Math.max(0, p95Idx)] / 1000.0;
        }
        return new Snapshot(
                mode,
                failureReason,
                connectTimeMs,
                medMs,
                p95Ms,
                bytesSent.get(),
                bytesReceived.get(),
                retransmits.get(),
                directAttempts.get(),
                relayFallbacks.get(),
                fallbackReason,
                lastError
        );
    }

    public synchronized void reset() {
        mode = Mode.CONNECTING;
        failureReason = FailureReason.NONE;
        fallbackReason = "";
        lastError = "";
        connectTimeMs = -1L;
        bytesSent.set(0);
        bytesReceived.set(0);
        retransmits.set(0);
        rttIndex = 0;
        rttCount = 0;
    }

    public record Snapshot(
            Mode mode,
            FailureReason failureReason,
            long connectTimeMs,
            double rttMedianMs,
            double rttP95Ms,
            long bytesSent,
            long bytesReceived,
            long retransmits,
            int directAttempts,
            int relayFallbacks,
            String fallbackReason,
            String lastError
    ) {}
}
