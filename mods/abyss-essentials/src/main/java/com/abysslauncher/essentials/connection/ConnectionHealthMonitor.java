package com.abysslauncher.essentials.connection;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Monitors active connection health, detects local network interface switches
 * (e.g. Wi-Fi <-> mobile data), and computes safe exponential retry delays.
 */
public final class ConnectionHealthMonitor {
    private static final long MIN_RETRY_MS = 2_000L;
    private static final long MAX_RETRY_MS = 30_000L;

    private ScheduledExecutorService scheduler;
    private volatile String lastNetworkSignature = "";
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);

    public synchronized void start(long intervalSeconds, Runnable onTick, Runnable onNetworkChange) {
        stop();
        lastNetworkSignature = computeNetworkSignature();
        consecutiveFailures.set(0);
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "abyss-conn-health");
            t.setDaemon(true);
            return t;
        });
        long safeInterval = Math.max(5L, intervalSeconds);
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                String current = computeNetworkSignature();
                if (!current.equals(lastNetworkSignature)) {
                    lastNetworkSignature = current;
                    if (onNetworkChange != null) onNetworkChange.run();
                }
                if (onTick != null) onTick.run();
            } catch (RuntimeException ignored) {
                // Health monitor must never terminate its scheduled loop.
            }
        }, safeInterval, safeInterval, TimeUnit.SECONDS);
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        consecutiveFailures.set(0);
    }

    public long recordFailureAndBackoffMs() {
        int n = consecutiveFailures.incrementAndGet();
        long delay = MIN_RETRY_MS * (1L << Math.min(n - 1, 4));
        return Math.min(MAX_RETRY_MS, delay);
    }

    public void recordSuccess() {
        consecutiveFailures.set(0);
    }

    public int consecutiveFailures() {
        return consecutiveFailures.get();
    }

    public static String computeNetworkSignature() {
        try {
            List<String> addrs = new ArrayList<>();
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return "";
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> inet = ni.getInetAddresses();
                while (inet.hasMoreElements()) {
                    addrs.add(ni.getName() + "=" + inet.nextElement().getHostAddress());
                }
            }
            Collections.sort(addrs);
            return String.join(",", addrs);
        } catch (SocketException ex) {
            return "";
        }
    }
}
