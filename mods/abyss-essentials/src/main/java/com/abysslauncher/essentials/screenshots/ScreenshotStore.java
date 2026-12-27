package com.abysslauncher.essentials.screenshots;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-JVM local screenshot manager for .minecraft/screenshots (no AWT/OpenGL dependency).
 * Provides safe path-traversal guards, PNG IHDR dimension parsing, search/sort/favorites,
 * Windows-safe rename validation, overwrite protection, and safe delete.
 */
public final class ScreenshotStore {
    public enum SortMode {
        NEWEST("Newest"),
        OLDEST("Oldest"),
        LARGEST("Largest"),
        NAME("Name");

        public final String label;

        SortMode(String label) {
            this.label = label;
        }

        public SortMode next() {
            SortMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    private static final byte[] PNG_SIG = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };
    private static final Pattern INVALID_NAME_CHARS = Pattern.compile("[<>:\"/\\\\|?*\\x00-\\x1F]");
    private static final Set<String> RESERVED_WIN_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );
    private static final DateTimeFormatter DISPLAY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    public static final int MAX_NAME_LENGTH = 80;

    private ScreenshotStore() {}

    /** Scans a screenshots directory and returns valid PNG entries sorted by the requested mode. */
    public static List<ScreenshotEntry> list(Path screenshotsDir, Set<String> favorites,
                                             String query, boolean favoritesOnly, SortMode sort) {
        if (screenshotsDir == null || !Files.isDirectory(screenshotsDir)) {
            return List.of();
        }
        Path root = screenshotsDir.toAbsolutePath().normalize();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<String> favs = favorites == null ? Set.of() : favorites;

        List<ScreenshotEntry> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
            for (Path candidate : stream) {
                if (!Files.isRegularFile(candidate) || Files.isSymbolicLink(candidate)) continue;
                Path normalized = candidate.toAbsolutePath().normalize();
                if (!normalized.startsWith(root)) continue;
                String name = normalized.getFileName().toString();
                if (name.startsWith(".") || !name.toLowerCase(Locale.ROOT).endsWith(".png")) continue;
                boolean fav = favs.contains(name);
                if (favoritesOnly && !fav) continue;
                if (!needle.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(needle)) continue;
                try {
                    long size = Files.size(normalized);
                    long mtime = Files.getLastModifiedTime(normalized).toMillis();
                    int[] dims = readPngDimensions(normalized);
                    entries.add(new ScreenshotEntry(name, normalized, size, mtime, dims[0], dims[1], fav));
                } catch (IOException ignored) {
                    // Skip files deleted or locked mid-scan.
                }
            }
        } catch (IOException ignored) {
            return List.of();
        }

        SortMode mode = sort == null ? SortMode.NEWEST : sort;
        Comparator<ScreenshotEntry> cmp = switch (mode) {
            case NEWEST -> Comparator.comparingLong(ScreenshotEntry::lastModifiedMs).reversed()
                    .thenComparing(ScreenshotEntry::fileName, String.CASE_INSENSITIVE_ORDER);
            case OLDEST -> Comparator.comparingLong(ScreenshotEntry::lastModifiedMs)
                    .thenComparing(ScreenshotEntry::fileName, String.CASE_INSENSITIVE_ORDER);
            case LARGEST -> Comparator.comparingLong(ScreenshotEntry::sizeBytes).reversed()
                    .thenComparing(ScreenshotEntry::fileName, String.CASE_INSENSITIVE_ORDER);
            case NAME -> Comparator.comparing(ScreenshotEntry::fileName, String.CASE_INSENSITIVE_ORDER);
        };
        entries.sort(cmp);
        return entries;
    }

    /** Safely resolves a single filename strictly inside screenshotsDir (rejects traversal). */
    public static Path resolveSafe(Path screenshotsDir, String fileName) {
        if (screenshotsDir == null || fileName == null || fileName.isBlank()) return null;
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")
                || fileName.indexOf('\0') >= 0) {
            return null;
        }
        Path root = screenshotsDir.toAbsolutePath().normalize();
        Path resolved = root.resolve(fileName).normalize();
        if (!resolved.startsWith(root) || resolved.equals(root)) return null;
        return resolved;
    }

    /** Validates and normalizes a user-entered rename target (auto-appends .png). */
    public static NameValidation validateRename(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return new NameValidation(false, "", "Enter a file name.");
        }
        String trimmed = rawName.trim();
        if (trimmed.contains("..") || INVALID_NAME_CHARS.matcher(trimmed).find()) {
            return new NameValidation(false, "", "Name cannot contain path separators or special characters.");
        }
        String base = trimmed.toLowerCase(Locale.ROOT).endsWith(".png")
                ? trimmed.substring(0, trimmed.length() - 4).trim()
                : trimmed;
        while (base.endsWith(".")) {
            base = base.substring(0, base.length() - 1).trim();
        }
        if (base.isEmpty()) {
            return new NameValidation(false, "", "Enter a valid name before .png.");
        }
        if (base.length() > MAX_NAME_LENGTH - 4) {
            return new NameValidation(false, "", "Name is too long (max " + (MAX_NAME_LENGTH - 4) + " chars).");
        }
        if (RESERVED_WIN_NAMES.contains(base.toUpperCase(Locale.ROOT))) {
            return new NameValidation(false, "", "That name is reserved by Windows.");
        }
        return new NameValidation(true, base + ".png", "");
    }

    /** Renames a screenshot safely without allowing traversal or overwriting an existing file. */
    public static ActionResult rename(Path screenshotsDir, String currentName, String requestedNewName) {
        Path source = resolveSafe(screenshotsDir, currentName);
        if (source == null || !Files.isRegularFile(source)) {
            return new ActionResult(false, currentName, "Screenshot file not found.");
        }
        NameValidation validation = validateRename(requestedNewName);
        if (!validation.valid()) {
            return new ActionResult(false, currentName, validation.error());
        }
        if (validation.normalizedName().equals(currentName)) {
            return new ActionResult(true, currentName, "");
        }
        Path target = resolveSafe(screenshotsDir, validation.normalizedName());
        if (target == null) {
            return new ActionResult(false, currentName, "Target file name is invalid.");
        }
        if (Files.exists(target)) {
            return new ActionResult(false, currentName, "A screenshot with that name already exists.");
        }
        try {
            Files.move(source, target);
            return new ActionResult(true, validation.normalizedName(), "");
        } catch (IOException ex) {
            return new ActionResult(false, currentName, "Could not rename file: " + ex.getMessage());
        }
    }

    /** Deletes a screenshot strictly inside screenshotsDir. */
    public static ActionResult delete(Path screenshotsDir, String fileName) {
        Path target = resolveSafe(screenshotsDir, fileName);
        if (target == null || !Files.isRegularFile(target) || Files.isSymbolicLink(target)) {
            return new ActionResult(false, fileName, "Screenshot file not found.");
        }
        try {
            Files.delete(target);
            return new ActionResult(true, fileName, "");
        } catch (IOException ex) {
            return new ActionResult(false, fileName, "Could not delete file: " + ex.getMessage());
        }
    }

    public static final int MAX_SCREENSHOT_DIMENSION = 8192;

    /** Reads width/height directly from the 24-byte PNG IHDR header without decoding pixels. */
    public static int[] readPngDimensions(Path file) {
        byte[] header = new byte[24];
        try (InputStream in = Files.newInputStream(file)) {
            int offset = 0;
            while (offset < header.length) {
                int n = in.read(header, offset, header.length - offset);
                if (n <= 0) return new int[]{0, 0};
                offset += n;
            }
        } catch (IOException ex) {
            return new int[]{0, 0};
        }
        return readPngDimensionsFromBytes(header);
    }

    /** Reads width/height directly from a PNG byte buffer's IHDR header without decoding pixels. */
    public static int[] readPngDimensionsFromBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 24) return new int[]{0, 0};
        if (!Arrays.equals(Arrays.copyOf(bytes, 8), PNG_SIG)) {
            return new int[]{0, 0};
        }
        if (bytes[12] != 'I' || bytes[13] != 'H' || bytes[14] != 'D' || bytes[15] != 'R') {
            return new int[]{0, 0};
        }
        int width = ((bytes[16] & 0xFF) << 24) | ((bytes[17] & 0xFF) << 16)
                | ((bytes[18] & 0xFF) << 8) | (bytes[19] & 0xFF);
        int height = ((bytes[20] & 0xFF) << 24) | ((bytes[21] & 0xFF) << 16)
                | ((bytes[22] & 0xFF) << 8) | (bytes[23] & 0xFF);
        if (width <= 0 || height <= 0 || width > 32768 || height > 32768) {
            return new int[]{0, 0};
        }
        return new int[]{width, height};
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024L) return Math.max(0L, bytes) + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    public static String formatDate(long epochMs) {
        if (epochMs <= 0L) return "Unknown";
        return DISPLAY_TIME.format(Instant.ofEpochMilli(epochMs));
    }

    public static String baseName(String fileName) {
        if (fileName == null) return "";
        return fileName.toLowerCase(Locale.ROOT).endsWith(".png")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
    }

    public record ScreenshotEntry(
            String fileName,
            Path path,
            long sizeBytes,
            long lastModifiedMs,
            int width,
            int height,
            boolean favorite
    ) {
        public String resolutionLabel() {
            return width > 0 && height > 0 ? (width + "×" + height) : "PNG";
        }
    }

    public record NameValidation(boolean valid, String normalizedName, String error) {}

    public record ActionResult(boolean ok, String fileName, String error) {}
}
