package com.abysslauncher.essentials.connection;

import java.util.Locale;

/**
 * Detects host runtime platform and exposes honest capability notes for Windows PC,
 * Linux/macOS desktop, and compatible Android Java launchers (e.g. Pojav-based launchers).
 */
public final class PlatformSupport {
    public enum Platform { WINDOWS, LINUX, MACOS, ANDROID_JAVA, UNKNOWN }

    private PlatformSupport() {}

    public static Platform detect() {
        String vm = prop("java.vm.name").toLowerCase(Locale.ROOT);
        String os = prop("os.name").toLowerCase(Locale.ROOT);
        String vendor = prop("java.vendor").toLowerCase(Locale.ROOT);
        String androidProp = prop("java.specification.vendor").toLowerCase(Locale.ROOT);
        if (System.getenv("ANDROID_ROOT") != null || System.getenv("ANDROID_DATA") != null
                || vm.contains("dalvik") || vm.contains("art") || vendor.contains("android")
                || androidProp.contains("android")) {
            return Platform.ANDROID_JAVA;
        }
        if (os.contains("win")) return Platform.WINDOWS;
        if (os.contains("mac") || os.contains("darwin")) return Platform.MACOS;
        if (os.contains("nix") || os.contains("nux") || os.contains("linux")) return Platform.LINUX;
        return Platform.UNKNOWN;
    }

    public static boolean supportsBackgroundHosting(Platform platform) {
        return platform != Platform.ANDROID_JAVA;
    }

    public static String hostingAdvisory(Platform platform) {
        return switch (platform) {
            case WINDOWS -> "Windows PC: automatic direct/relay hosting supported.";
            case LINUX, MACOS -> "Desktop Java: automatic direct/relay hosting supported.";
            case ANDROID_JAVA -> "Android Java: keep app in foreground; OS battery limits may pause hosting when switching networks or sleeping.";
            case UNKNOWN -> "Unknown platform: relay hosting requires outbound TCP/TLS access.";
        };
    }

    private static String prop(String key) {
        String v = System.getProperty(key);
        return v == null ? "" : v;
    }
}
