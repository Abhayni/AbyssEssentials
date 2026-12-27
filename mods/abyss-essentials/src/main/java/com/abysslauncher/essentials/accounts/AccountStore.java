package com.abysslauncher.essentials.accounts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Pure-JVM local profile store for the Phase 6 In-Game Account Switcher.
 *
 * SECURITY RULE: Never stores Microsoft passwords, OAuth refresh tokens, or session tokens.
 * Only stores local/offline profile metadata (username, deterministic OfflinePlayer UUID,
 * account type label, and lastUsedMs). Microsoft accounts must be signed in through Abyss Launcher.
 */
public final class AccountStore {
    public static final int MIN_USERNAME_LEN = 3;
    public static final int MAX_USERNAME_LEN = 16;
    public static final int MAX_PROFILES = 24;
    public static final String TYPE_OFFLINE = "OFFLINE";

    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<AccountEntry>>() {}.getType();
    private static final DateTimeFormatter DISPLAY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private AccountStore() {}

    /** Computes Minecraft's standard deterministic offline player UUID. */
    public static UUID offlineUuid(String username) {
        String safe = username == null ? "" : username.trim();
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + safe).getBytes(StandardCharsets.UTF_8));
    }

    public static ValidationResult validateUsername(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ValidationResult(false, "", "Enter a Minecraft username (3–16 chars).");
        }
        String trimmed = raw.trim();
        if (trimmed.length() < MIN_USERNAME_LEN || trimmed.length() > MAX_USERNAME_LEN) {
            return new ValidationResult(false, "", "Username must be 3–16 characters.");
        }
        if (!VALID_USERNAME.matcher(trimmed).matches()) {
            return new ValidationResult(false, "", "Use only letters, numbers, and underscores (_).");
        }
        return new ValidationResult(true, trimmed, "");
    }

    public static List<AccountEntry> load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return new ArrayList<>();
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            List<AccountEntry> parsed = GSON.fromJson(raw, LIST_TYPE);
            if (parsed == null) return new ArrayList<>();
            List<AccountEntry> clean = new ArrayList<>();
            for (AccountEntry entry : parsed) {
                if (entry == null) continue;
                ValidationResult v = validateUsername(entry.username());
                if (!v.valid()) continue;
                UUID uuid = parseOrOfflineUuid(entry.uuid(), v.normalized());
                clean.add(new AccountEntry(
                        v.normalized(),
                        uuid.toString(),
                        TYPE_OFFLINE,
                        Math.max(0L, entry.lastUsedMs())
                ));
            }
            sort(clean);
            return clean;
        } catch (IOException | RuntimeException ignored) {
            return new ArrayList<>();
        }
    }

    public static boolean save(Path file, List<AccountEntry> entries) {
        if (file == null) return false;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            List<AccountEntry> copy = new ArrayList<>(entries == null ? List.of() : entries);
            sort(copy);
            Files.writeString(file, GSON.toJson(copy, LIST_TYPE), StandardCharsets.UTF_8);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    public static ActionResult addOffline(List<AccountEntry> entries, String rawUsername, long nowMs) {
        ValidationResult v = validateUsername(rawUsername);
        if (!v.valid()) {
            return new ActionResult(false, null, v.error());
        }
        if (entries.size() >= MAX_PROFILES) {
            return new ActionResult(false, null, "Maximum " + MAX_PROFILES + " saved profiles reached.");
        }
        for (AccountEntry existing : entries) {
            if (existing.username().equalsIgnoreCase(v.normalized())) {
                return new ActionResult(false, existing, "That username is already saved.");
            }
        }
        AccountEntry created = new AccountEntry(
                v.normalized(),
                offlineUuid(v.normalized()).toString(),
                TYPE_OFFLINE,
                nowMs
        );
        entries.add(created);
        sort(entries);
        return new ActionResult(true, created, "");
    }

    public static boolean removeByUsername(List<AccountEntry> entries, String username) {
        if (entries == null || username == null) return false;
        return entries.removeIf(e -> e.username().equalsIgnoreCase(username.trim()));
    }

    public static void markUsed(List<AccountEntry> entries, String username, long nowMs) {
        if (entries == null || username == null) return;
        for (int i = 0; i < entries.size(); i++) {
            AccountEntry e = entries.get(i);
            if (e.username().equalsIgnoreCase(username.trim())) {
                entries.set(i, new AccountEntry(e.username(), e.uuid(), e.accountType(), nowMs));
                break;
            }
        }
        sort(entries);
    }

    public static void sort(List<AccountEntry> entries) {
        entries.sort(Comparator.comparingLong(AccountEntry::lastUsedMs).reversed()
                .thenComparing(AccountEntry::username, String.CASE_INSENSITIVE_ORDER));
    }

    public static String shortUuid(String uuid) {
        if (uuid == null || uuid.isBlank()) return "unknown";
        String clean = uuid.trim();
        return clean.length() <= 13 ? clean : clean.substring(0, 8) + "…" + clean.substring(clean.length() - 4);
    }

    public static String formatLastUsed(long epochMs) {
        if (epochMs <= 0L) return "Never";
        return DISPLAY_TIME.format(Instant.ofEpochMilli(epochMs));
    }

    public static UUID parseOrOfflineUuid(String rawUuid, String username) {
        if (rawUuid != null && !rawUuid.isBlank()) {
            try {
                return UUID.fromString(rawUuid.trim());
            } catch (IllegalArgumentException ignored) {
                // Fall back to deterministic offline UUID.
            }
        }
        return offlineUuid(username);
    }

    public static String safeUsernameKey(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    public record AccountEntry(String username, String uuid, String accountType, long lastUsedMs) {}

    public record ValidationResult(boolean valid, String normalized, String error) {}

    public record ActionResult(boolean ok, AccountEntry entry, String error) {}
}
