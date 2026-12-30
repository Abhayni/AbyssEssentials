package com.abysslauncher.essentials.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Pure-Java reader, validator, and change-detector for the launcher wardrobe handoff directory:
 *   <gameDir>/abyss_wardrobe/
 *     active_skin.png   (64x64 or 64x32, or scaled HD skin up to 1024x1024)
 *     active_cape.png   (64x32 or 2:1 HD cape up to 1024x512)
 *     config.json       { autoSyncLauncher, skinEnabled, capeEnabled, skinModel }
 *
 * Shared 1:1 with BOTH Abyss Launcher (Android) and Abyss Launcher PC (Electron).
 * SECURITY: Validates PNG magic + IHDR dimensions + 4 MB cap before any texture decode.
 */
public final class LauncherWardrobeState {
    public static final int MAX_PNG_BYTES = 4 * 1024 * 1024;
    public static final int MAX_CONFIG_BYTES = 64 * 1024;
    public static final int MAX_SKIN_DIM = 1024;
    public static final int MAX_CAPE_WIDTH = 1024;
    public static final int MAX_CAPE_HEIGHT = 512;
    private static final byte[] PNG_MAGIC = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private LauncherWardrobeState() {}

    public enum SkinModel { AUTO, WIDE, SLIM }

    public record WardrobeConfig(boolean autoSyncLauncher, boolean skinEnabled,
                                 boolean capeEnabled, SkinModel skinModel) {
        public static final WardrobeConfig DEFAULT = new WardrobeConfig(true, true, true, SkinModel.AUTO);
    }

    public record FileFingerprint(boolean exists, long size, long lastModifiedMs) {
        public static final FileFingerprint MISSING = new FileFingerprint(false, -1L, -1L);
    }

    public record SnapshotFingerprint(FileFingerprint config, FileFingerprint skin, FileFingerprint cape) {
        public static final SnapshotFingerprint EMPTY =
                new SnapshotFingerprint(FileFingerprint.MISSING, FileFingerprint.MISSING, FileFingerprint.MISSING);
    }

    public record PngInfo(int width, int height) {}

    public static Path wardrobeDir(Path gameDir) {
        return gameDir.resolve("abyss_wardrobe");
    }

    public static Path configFile(Path gameDir) {
        return wardrobeDir(gameDir).resolve("config.json");
    }

    public static Path skinFile(Path gameDir) {
        return wardrobeDir(gameDir).resolve("active_skin.png");
    }

    public static Path capeFile(Path gameDir) {
        return wardrobeDir(gameDir).resolve("active_cape.png");
    }

    public static SnapshotFingerprint fingerprint(Path gameDir) {
        if (gameDir == null) return SnapshotFingerprint.EMPTY;
        return new SnapshotFingerprint(
                stat(configFile(gameDir)),
                stat(skinFile(gameDir)),
                stat(capeFile(gameDir))
        );
    }

    private static FileFingerprint stat(Path p) {
        try {
            if (p == null || !Files.isRegularFile(p)) return FileFingerprint.MISSING;
            return new FileFingerprint(true, Files.size(p), Files.getLastModifiedTime(p).toMillis());
        } catch (IOException ex) {
            return FileFingerprint.MISSING;
        }
    }

    public static WardrobeConfig readConfig(Path file) {
        if (file == null || !Files.isRegularFile(file)) return WardrobeConfig.DEFAULT;
        try {
            if (Files.size(file) > MAX_CONFIG_BYTES) return WardrobeConfig.DEFAULT;
            JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (el == null || !el.isJsonObject()) return WardrobeConfig.DEFAULT;
            JsonObject obj = el.getAsJsonObject();
            boolean autoSync = getBool(obj, "autoSyncLauncher", true);
            boolean skinEnabled = getBool(obj, "skinEnabled", true);
            boolean capeEnabled = getBool(obj, "capeEnabled", true);
            SkinModel model = parseSkinModel(getString(obj, "skinModel", "auto"));
            return new WardrobeConfig(autoSync, skinEnabled, capeEnabled, model);
        } catch (IOException | RuntimeException ex) {
            return WardrobeConfig.DEFAULT;
        }
    }

    public static SkinModel parseSkinModel(String raw) {
        if (raw == null) return SkinModel.AUTO;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "slim", "alex" -> SkinModel.SLIM;
            case "wide", "classic", "steve", "default" -> SkinModel.WIDE;
            default -> SkinModel.AUTO;
        };
    }

    /** Safely reads PNG bytes only if regular file <= 4 MB with valid PNG header and expected dimensions. */
    public static byte[] readValidatedSkinBytes(Path file) {
        byte[] bytes = readLimitedPngBytes(file);
        if (bytes == null) return null;
        PngInfo info = parsePngDimensions(bytes);
        if (!isValidSkinDimensions(info)) return null;
        return bytes;
    }

    /** Safely reads cape PNG bytes only if regular file <= 4 MB with valid PNG header and 2:1 cape aspect ratio. */
    public static byte[] readValidatedCapeBytes(Path file) {
        byte[] bytes = readLimitedPngBytes(file);
        if (bytes == null) return null;
        PngInfo info = parsePngDimensions(bytes);
        if (!isValidCapeDimensions(info)) return null;
        return bytes;
    }

    public static boolean isValidSkinDimensions(PngInfo info) {
        if (info == null || info.width() < 32 || info.height() < 32) return false;
        if (info.width() > MAX_SKIN_DIM || info.height() > MAX_SKIN_DIM) return false;
        return info.width() == info.height() || info.width() == info.height() * 2;
    }

    public static boolean isValidCapeDimensions(PngInfo info) {
        if (info == null || info.width() < 32 || info.height() < 16) return false;
        if (info.width() > MAX_CAPE_WIDTH || info.height() > MAX_CAPE_HEIGHT) return false;
        return info.width() == info.height() * 2 || (info.width() == 64 && info.height() == 32);
    }

    public static PngInfo parsePngDimensions(byte[] data) {
        if (data == null || data.length < 24) return null;
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (data[i] != PNG_MAGIC[i]) return null;
        }
        // First chunk must be IHDR (bytes 12..15)
        if (data[12] != 'I' || data[13] != 'H' || data[14] != 'D' || data[15] != 'R') return null;
        int w = readIntBE(data, 16);
        int h = readIntBE(data, 20);
        if (w <= 0 || h <= 0) return null;
        return new PngInfo(w, h);
    }

    public static String sha256Hex(byte[] data) {
        if (data == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static byte[] readLimitedPngBytes(Path file) {
        if (file == null || !Files.isRegularFile(file)) return null;
        try {
            long size = Files.size(file);
            if (size < 24 || size > MAX_PNG_BYTES) return null;
            return Files.readAllBytes(file);
        } catch (IOException ex) {
            return null;
        }
    }

    private static int readIntBE(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24)
                | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8)
                | (b[off + 3] & 0xFF);
    }

    private static boolean getBool(JsonObject obj, String key, boolean fallback) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsBoolean() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        try {
            return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
