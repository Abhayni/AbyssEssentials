package com.abysslauncher.essentials.net;

import java.util.Locale;

/**
 * Pure-JVM address validator and free-tunnel classifier shared by ServerJoinHelper,
 * WorldHostingScreen, and automated security unit tests.
 */
public final class AddressValidator {
    public static final int MAX_ADDRESS_LENGTH = 253;

    public enum AddressKind {
        INVALID,
        LOCALHOST,
        LAN,
        TAILSCALE,
        PLAYIT,
        ZEROTIER,
        PUBLIC
    }

    public record AddressInfo(boolean valid, String normalized, AddressKind kind, String label, String error) {
        static AddressInfo invalid(String reason) {
            return new AddressInfo(false, "", AddressKind.INVALID, "Invalid", reason);
        }
    }

    private AddressValidator() {}

    public static boolean isValid(String raw) {
        return analyze(raw).valid();
    }

    public static AddressInfo analyze(String raw) {
        if (raw == null || raw.isBlank()) {
            return AddressInfo.invalid("Enter a host or host:port address.");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_ADDRESS_LENGTH) {
            return AddressInfo.invalid("Address exceeds 253 characters.");
        }
        if (trimmed.contains("://") || trimmed.contains("/") || trimmed.contains("\\")
                || trimmed.contains("@") || trimmed.contains("?") || trimmed.contains("#")
                || trimmed.contains(";") || trimmed.contains("\"") || trimmed.contains("'")
                || trimmed.contains("`") || trimmed.contains("|") || trimmed.contains("$")
                || trimmed.contains("<") || trimmed.contains(">") || trimmed.contains("—")) {
            return AddressInfo.invalid("Address contains forbidden characters.");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || c < 0x21 || c > 0x7E) {
                return AddressInfo.invalid("Address contains whitespace or control characters.");
            }
        }

        String host;
        int port = 25565;
        boolean hasExplicitPort = false;
        if (trimmed.startsWith("[")) {
            int close = trimmed.indexOf(']');
            if (close <= 1) {
                return AddressInfo.invalid("Malformed IPv6 bracket notation.");
            }
            host = trimmed.substring(1, close);
            if (close + 1 < trimmed.length()) {
                if (trimmed.charAt(close + 1) != ':') {
                    return AddressInfo.invalid("Invalid trailing characters after IPv6 address.");
                }
                String portStr = trimmed.substring(close + 2);
                int parsedPort = parsePort(portStr);
                if (parsedPort < 0) return AddressInfo.invalid("Port must be between 1 and 65535.");
                port = parsedPort;
                hasExplicitPort = true;
            }
            if (!isValidIpv6Chars(host)) {
                return AddressInfo.invalid("Malformed IPv6 address.");
            }
        } else {
            int firstColon = trimmed.indexOf(':');
            int lastColon = trimmed.lastIndexOf(':');
            if (firstColon != -1) {
                if (firstColon != lastColon) {
                    return AddressInfo.invalid("Wrap IPv6 addresses in [brackets].");
                }
                host = trimmed.substring(0, firstColon);
                String portStr = trimmed.substring(firstColon + 1);
                int parsedPort = parsePort(portStr);
                if (parsedPort < 0) return AddressInfo.invalid("Port must be between 1 and 65535.");
                port = parsedPort;
                hasExplicitPort = true;
            } else {
                host = trimmed;
            }
            if (!isValidHost(host)) {
                return AddressInfo.invalid("Invalid hostname or IPv4 address.");
            }
        }

        String normalized = hasExplicitPort
                ? (trimmed.startsWith("[") ? "[" + host.toLowerCase(Locale.ROOT) + "]:" + port : host.toLowerCase(Locale.ROOT) + ":" + port)
                : (trimmed.startsWith("[") ? "[" + host.toLowerCase(Locale.ROOT) + "]" : host.toLowerCase(Locale.ROOT));

        AddressKind kind = classifyHost(host.toLowerCase(Locale.ROOT));
        String label = switch (kind) {
            case PLAYIT -> "Playit.gg Tunnel";
            case TAILSCALE -> "Tailscale VPN";
            case ZEROTIER -> "ZeroTier VPN";
            case LAN -> "Local LAN";
            case LOCALHOST -> "Localhost Only";
            case PUBLIC -> "Direct / Tunnel";
            case INVALID -> "Invalid";
        };
        return new AddressInfo(true, normalized, kind, label, null);
    }

    private static int parsePort(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 5) return -1;
        int val = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') return -1;
            val = val * 10 + (c - '0');
        }
        return (val >= 1 && val <= 65535) ? val : -1;
    }

    private static boolean isValidHost(String host) {
        if (host == null || host.isEmpty() || host.length() > 253) return false;
        if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) return false;
        String[] labels = host.split("\\.");
        boolean allNumeric = true;
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (label.startsWith("-") || label.endsWith("-")) return false;
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                boolean alnum = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
                if (!alnum && c != '-') return false;
                if (c < '0' || c > '9') allNumeric = false;
            }
        }
        if (allNumeric) {
            if (labels.length != 4) return false;
            for (String octet : labels) {
                int v = Integer.parseInt(octet);
                if (v < 0 || v > 255) return false;
            }
        }
        return true;
    }

    private static boolean isValidIpv6Chars(String host) {
        if (host == null || host.isEmpty() || !host.contains(":")) return false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F') || c == ':';
            if (!ok) return false;
        }
        return true;
    }

    private static AddressKind classifyHost(String host) {
        if (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.startsWith("127.")) {
            return AddressKind.LOCALHOST;
        }
        if (host.endsWith(".joinmc.link") || host.endsWith(".playit.gg") || host.equals("playit.gg")) {
            return AddressKind.PLAYIT;
        }
        if (host.endsWith(".ts.net") || isTailscaleIpv4(host)) {
            return AddressKind.TAILSCALE;
        }
        if (host.contains(".zerotier.") || host.endsWith(".zt")) {
            return AddressKind.ZEROTIER;
        }
        if (isPrivateIpv4(host) || host.endsWith(".local") || host.endsWith(".lan")) {
            return AddressKind.LAN;
        }
        return AddressKind.PUBLIC;
    }

    private static boolean isPrivateIpv4(String host) {
        int[] o = parseIpv4(host);
        if (o == null) return false;
        return o[0] == 10 || (o[0] == 172 && o[1] >= 16 && o[1] <= 31) || (o[0] == 192 && o[1] == 168);
    }

    private static boolean isTailscaleIpv4(String host) {
        int[] o = parseIpv4(host);
        return o != null && o[0] == 100 && o[1] >= 64 && o[1] <= 127;
    }

    private static int[] parseIpv4(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) return null;
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                int v = Integer.parseInt(parts[i]);
                if (v < 0 || v > 255) return null;
                out[i] = v;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return out;
    }
}
