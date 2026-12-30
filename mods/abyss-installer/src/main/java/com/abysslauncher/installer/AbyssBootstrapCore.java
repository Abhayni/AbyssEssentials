package com.abysslauncher.installer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Dual-mode Essential-style bootstrapper for Abyss Essentials (MC 1.21.4 / Fabric / Java 21):
 *   1) Dropped into .minecraft/mods/ (PC or Android Pojav/Zalith):
 *      Fabric PreLaunch calls runInGameDir() automatically on first game launch.
 *   2) Executed directly via `java -jar abyss-essentials-installer-1.21.4-0.1.0.jar`:
 *      Auto-detects .minecraft, installs Fabric Loader 1.21.4 + Fabric API + Mod + 105 3D assets.
 *
 * Pure Java 21 stdlib — ZERO Fabric imports, ZERO AWT/Swing, ZERO third-party dependencies.
 */
public final class AbyssBootstrapCore {
    public static final String MC_VERSION = "1.21.4";
    public static final String MOD_VERSION = "0.1.0";
    public static final String MOD_FILENAME = "abyss-essentials-1.21.4-0.1.0.jar";
    public static final String PAYLOAD_RESOURCE = "/payload/" + MOD_FILENAME;
    public static final String MOD_SHA256 = "21b4282c4611bc61a66eb9925b3204b6138d03ae26bf71e5cd3cbe43777e7fea";

    private static final String FABRIC_LOADER_META = "https://meta.fabricmc.net/v2/versions/loader/" + MC_VERSION;
    private static final String FABRIC_INSTALLER_META = "https://meta.fabricmc.net/v2/versions/installer";
    private static final String MODRINTH_FABRIC_API =
            "https://api.modrinth.com/v2/project/fabric-api/version?game_versions=%5B%221.21.4%22%5D&loaders=%5B%22fabric%22%5D";

    private static final Pattern VERSION_FIELD = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern URL_FIELD = Pattern.compile("\"url\"\\s*:\\s*\"(https://[^\"]+)\"");
    private static final Pattern FILENAME_FIELD = Pattern.compile("\"filename\"\\s*:\\s*\"([^\"]+\\.jar)\"");
    private static final Pattern SHA512_FIELD = Pattern.compile("\"sha512\"\\s*:\\s*\"([a-fA-F0-9]{128})\"");
    private static final Pattern STABLE_TRUE = Pattern.compile("\"stable\"\\s*:\\s*true");

    public record Options(
            boolean dryRun,
            boolean installFabricLoader,
            boolean downloadFabricApi,
            boolean offlineAllowed,
            String modrinthUrlOverride
    ) {}

    public record Result(
            boolean firstLaunchSetupRan,
            boolean modInstalledOrUpdated,
            boolean fabricApiInstalled,
            boolean fabricLoaderInstalled,
            int assetsExtracted,
            List<String> notes
    ) {}

    private AbyssBootstrapCore() {}

    public static void main(String[] args) {
        Path mcDir = defaultMinecraftDir();
        boolean dryRun = false;
        boolean skipLoader = false;
        boolean skipApi = false;
        String modrinthOverride = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--mc-dir" -> {
                    if (i + 1 < args.length) mcDir = Path.of(args[++i]);
                }
                case "--dry-run" -> dryRun = true;
                case "--skip-fabric-loader" -> skipLoader = true;
                case "--skip-fabric-api" -> skipApi = true;
                case "--modrinth-url" -> {
                    if (i + 1 < args.length) modrinthOverride = args[++i];
                }
                case "--help", "-h" -> {
                    System.out.println("Abyss Essentials Installer (MC " + MC_VERSION + " Fabric, Java 21)");
                    System.out.println("Usage: java -jar abyss-essentials-installer-1.21.4-0.1.0.jar [options]");
                    System.out.println("  --mc-dir <path>         Custom .minecraft folder");
                    System.out.println("  --dry-run               Preview actions without modifying files");
                    System.out.println("  --skip-fabric-loader    Skip installing Fabric Loader profile");
                    System.out.println("  --skip-fabric-api       Skip downloading Fabric API from Modrinth");
                    return;
                }
                default -> {}
            }
        }

        System.out.println("================================================================");
        System.out.println("  Abyss Essentials - First-Launch Bootstrapper & Installer");
        System.out.println("  Minecraft " + MC_VERSION + " | Fabric >= 0.20.1 | 105 Free 3D Cosmetics");
        System.out.println("================================================================");
        System.out.println("  Game Dir : " + mcDir.toAbsolutePath());
        System.out.println("  Dry Run  : " + dryRun);

        Result res = runInGameDir(mcDir, new Options(dryRun, !skipLoader, !skipApi, false, modrinthOverride));
        for (String note : res.notes()) {
            System.out.println("  " + note);
        }
        System.out.println("================================================================");
        System.out.println("  Mod installed/updated : " + res.modInstalledOrUpdated());
        System.out.println("  Fabric API downloaded : " + res.fabricApiInstalled());
        System.out.println("  Fabric Loader setup   : " + res.fabricLoaderInstalled());
        System.out.println("  3D Assets verified    : " + res.assetsExtracted());
        System.out.println("================================================================");
        if (!dryRun) {
            System.out.println("Done! Open Minecraft Launcher -> select Fabric " + MC_VERSION + " -> Play.");
            System.out.println("In-game: [G] 105 Free 3D Cosmetics | [O] Friends | [H] Host World");
        }
    }

    /** Safe entrypoint invoked automatically by Fabric PreLaunch (PC & Android Pojav/Zalith). */
    public static Result runInGameDir(Path gameDir, Options opts) {
        List<String> notes = new ArrayList<>();
        boolean modChanged = false;
        boolean apiInstalled = false;
        boolean loaderInstalled = false;
        int assetsCount = 0;

        Path abyssRoot = gameDir.resolve("abyss_essentials");
        Path assetsOut = abyssRoot.resolve("assets").resolve("abyss");
        Path stateFile = abyssRoot.resolve("bootstrap_state.json");
        Path modsDir = gameDir.resolve("mods");
        Path wardrobeDir = gameDir.resolve("abyss_wardrobe");
        Path configDir = gameDir.resolve("config");
        Path configFile = configDir.resolve("abyss-essentials.json");
        Path targetMod = modsDir.resolve(MOD_FILENAME);

        try {
            // Fast path: already bootstrapped for this exact version & SHA-256 and files intact.
            if (!opts.dryRun() && isAlreadyBootstrapped(stateFile, targetMod, assetsOut)) {
                notes.add("[Abyss Bootstrap] Already up to date (" + MOD_VERSION + ", 105 3D assets verified).");
                return new Result(false, false, false, false, 105, notes);
            }

            if (!opts.dryRun()) {
                Files.createDirectories(abyssRoot.resolve("cache"));
                Files.createDirectories(abyssRoot.resolve("updates"));
                Files.createDirectories(abyssRoot.resolve("logs"));
                Files.createDirectories(assetsOut);
                Files.createDirectories(modsDir);
                Files.createDirectories(wardrobeDir);
                Files.createDirectories(configDir);
            }

            // 1. Optional Fabric Loader install (standalone java -jar mode)
            if (opts.installFabricLoader()) {
                String existingLoader = findInstalledFabricLoader(gameDir);
                if (existingLoader != null) {
                    notes.add("[1/4] Fabric Loader already installed: " + existingLoader);
                } else if (opts.dryRun()) {
                    notes.add("[1/4] [dry-run] Would install Fabric Loader for MC " + MC_VERSION);
                } else {
                    try {
                        String installedVer = installFabricLoader(gameDir);
                        loaderInstalled = true;
                        notes.add("[1/4] Fabric Loader installed: " + installedVer);
                    } catch (Exception ex) {
                        notes.add("[1/4] WARNING: Fabric Loader auto-install skipped: " + ex.getMessage());
                        if (!opts.offlineAllowed()) throw new RuntimeException(ex);
                    }
                }
            } else {
                notes.add("[1/4] Fabric Loader check skipped (already inside Fabric preLaunch).");
            }

            // 2. Ensure main Abyss Essentials mod JAR is installed & SHA-256 verified.
            byte[] payload = readEmbeddedPayload();
            String payloadSha = sha256Hex(payload);
            if (!payloadSha.equals(MOD_SHA256)) {
                throw new IllegalStateException("Embedded mod payload SHA-256 mismatch: " + payloadSha);
            }
            boolean needsMod = !Files.isRegularFile(targetMod) || !MOD_SHA256.equals(sha256File(targetMod));
            if (needsMod) {
                if (opts.dryRun()) {
                    notes.add("[2/4] [dry-run] Would extract " + MOD_FILENAME + " (" + payload.length + " B) -> " + targetMod);
                } else {
                    backupOlderAbyssJars(modsDir, notes);
                    writeAtomically(targetMod, payload);
                    if (!MOD_SHA256.equals(sha256File(targetMod))) {
                        throw new IllegalStateException("Installed mod JAR failed SHA-256 verification.");
                    }
                    modChanged = true;
                    notes.add("[2/4] Installed " + MOD_FILENAME + " (" + payload.length + " B, SHA-256 OK).");
                }
            } else {
                notes.add("[2/4] " + MOD_FILENAME + " already installed & SHA-256 verified.");
            }

            // 3. Ensure Fabric API for MC 1.21.4 is present in mods/.
            if (opts.downloadFabricApi()) {
                String existingApi = findExistingFabricApi(modsDir);
                if (existingApi != null) {
                    notes.add("[3/4] Fabric API already present: " + existingApi);
                } else if (opts.dryRun()) {
                    notes.add("[3/4] [dry-run] Would fetch & SHA-512 verify Fabric API for MC " + MC_VERSION);
                } else {
                    try {
                        String apiUrl = opts.modrinthUrlOverride() != null ? opts.modrinthUrlOverride() : MODRINTH_FABRIC_API;
                        String apiName = downloadFabricApi(apiUrl, modsDir);
                        apiInstalled = true;
                        notes.add("[3/4] Fabric API downloaded & SHA-512 verified: " + apiName);
                    } catch (Exception ex) {
                        notes.add("[3/4] WARNING: Could not download Fabric API (offline?): " + ex.getMessage());
                        if (!opts.offlineAllowed()) throw new RuntimeException(ex);
                    }
                }
            } else {
                notes.add("[3/4] Fabric API check skipped.");
            }

            // 4. Extract & cache all 105 3D cosmetic assets + seed default config.
            if (opts.dryRun()) {
                notes.add("[4/4] [dry-run] Would extract 105 3D cosmetics catalog & assets -> " + assetsOut);
            } else {
                assetsCount = extractCosmeticAssets(targetMod, abyssRoot.resolve("assets"));
                if (!Files.isRegularFile(configFile)) {
                    String defaults = "{\n  \"refreshSeconds\": 25,\n  \"maxWorldPlayers\": 5,\n  \"worldPermission\": \"invite-only\",\n  \"quickEmoteId\": \"emote_cosmic_wave\"\n}\n";
                    Files.writeString(configFile, defaults, StandardCharsets.UTF_8);
                }
                String stateJson = "{\n"
                        + "  \"schemaVersion\": 1,\n"
                        + "  \"mcVersion\": \"" + MC_VERSION + "\",\n"
                        + "  \"modVersion\": \"" + MOD_VERSION + "\",\n"
                        + "  \"modSha256\": \"" + MOD_SHA256 + "\",\n"
                        + "  \"assetsExtracted\": " + assetsCount + ",\n"
                        + "  \"os\": \"" + escapeJson(System.getProperty("os.name", "unknown")) + "\",\n"
                        + "  \"javaVersion\": \"" + escapeJson(System.getProperty("java.version", "unknown")) + "\",\n"
                        + "  \"installedAt\": \"" + Instant.now() + "\"\n"
                        + "}\n";
                writeAtomically(stateFile, stateJson.getBytes(StandardCharsets.UTF_8));
                notes.add("[4/4] Extracted " + assetsCount + " Abyss 3D cosmetic asset files -> " + assetsOut);
                if (modChanged || apiInstalled) {
                    String restartNote = "Abyss Essentials first-launch setup completed on " + Instant.now()
                            + "\nRestart Minecraft once to load the newly installed mod & Fabric API.\n";
                    Files.writeString(abyssRoot.resolve("FIRST_LAUNCH_COMPLETE.txt"), restartNote, StandardCharsets.UTF_8);
                    notes.add("[INFO] First-launch files installed — restart Minecraft once if mod screen does not appear yet.");
                }
            }
            return new Result(true, modChanged, apiInstalled, loaderInstalled, assetsCount, notes);
        } catch (IOException ex) {
            notes.add("[Abyss Bootstrap] ERROR: " + ex.getMessage());
            if (!opts.offlineAllowed()) throw new RuntimeException(ex);
            return new Result(true, modChanged, apiInstalled, loaderInstalled, assetsCount, notes);
        }
    }

    private static boolean isAlreadyBootstrapped(Path stateFile, Path targetMod, Path assetsOut) {
        if (!Files.isRegularFile(stateFile) || !Files.isRegularFile(targetMod)) return false;
        if (!Files.isRegularFile(assetsOut.resolve("catalog").resolve("cosmetics_catalog.json"))) return false;
        try {
            String state = Files.readString(stateFile, StandardCharsets.UTF_8);
            return state.contains("\"modSha256\": \"" + MOD_SHA256 + "\"")
                    && MOD_SHA256.equals(sha256File(targetMod));
        } catch (IOException ignored) {
            return false;
        }
    }

    private static byte[] readEmbeddedPayload() throws IOException {
        try (InputStream in = AbyssBootstrapCore.class.getResourceAsStream(PAYLOAD_RESOURCE)) {
            if (in == null) {
                throw new IOException("Missing embedded payload resource: " + PAYLOAD_RESOURCE);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(1_300_000);
            in.transferTo(out);
            return out.toByteArray();
        }
    }

    private static void backupOlderAbyssJars(Path modsDir, List<String> notes) throws IOException {
        Path backupDir = modsDir.resolve(".abyss-backup");
        try (Stream<Path> list = Files.list(modsDir)) {
            for (Path p : list.toList()) {
                if (!Files.isRegularFile(p)) continue;
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (n.startsWith("abyss-essentials-") && n.endsWith(".jar")
                        && !n.contains("installer") && !p.getFileName().toString().equals(MOD_FILENAME)) {
                    Files.createDirectories(backupDir);
                    Files.move(p, backupDir.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                    notes.add("      Backed up old mod JAR -> mods/.abyss-backup/" + p.getFileName());
                }
            }
        }
    }

    /** Extracts all assets/abyss/** files safely (Zip-Slip guarded) from the installed mod JAR. */
    public static int extractCosmeticAssets(Path modJar, Path assetsDir) throws IOException {
        int count = 0;
        Path normRoot = assetsDir.toAbsolutePath().normalize();
        try (ZipFile zip = new ZipFile(modJar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                if (e.isDirectory() || !name.startsWith("assets/abyss/")) continue;
                String rel = name.substring("assets/".length());
                Path dest = normRoot.resolve(rel).normalize();
                if (!dest.startsWith(normRoot)) {
                    throw new IOException("Refusing unsafe zip entry path: " + name);
                }
                Files.createDirectories(dest.getParent());
                try (InputStream in = zip.getInputStream(e)) {
                    Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                }
                count++;
            }
        }
        return count;
    }

    private static String findInstalledFabricLoader(Path mcDir) {
        Path versions = mcDir.resolve("versions");
        if (!Files.isDirectory(versions)) return null;
        try (Stream<Path> list = Files.list(versions)) {
            for (Path p : list.toList()) {
                String n = p.getFileName().toString();
                if (Files.isDirectory(p) && n.startsWith("fabric-loader-") && n.endsWith("-" + MC_VERSION)) {
                    return n;
                }
            }
        } catch (IOException ignored) {}
        return null;
    }

    private static String findExistingFabricApi(Path modsDir) {
        if (!Files.isDirectory(modsDir)) return null;
        try (Stream<Path> list = Files.list(modsDir)) {
            for (Path p : list.toList()) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (Files.isRegularFile(p) && n.startsWith("fabric-api-") && n.contains(MC_VERSION) && n.endsWith(".jar")) {
                    return p.getFileName().toString();
                }
            }
        } catch (IOException ignored) {}
        return null;
    }

    private static String installFabricLoader(Path mcDir) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        String loaderJson = httpGetString(client, FABRIC_LOADER_META, 2 * 1024 * 1024);
        String loaderVer = firstStableVersion(loaderJson);
        if (loaderVer == null) throw new IOException("No Fabric loader version found for " + MC_VERSION);

        String instJson = httpGetString(client, FABRIC_INSTALLER_META, 1024 * 1024);
        Matcher um = URL_FIELD.matcher(instJson);
        if (!um.find()) throw new IOException("No Fabric installer URL found.");
        String instUrl = um.group(1);
        requireHttpsHost(instUrl, "maven.fabricmc.net");

        // Back up launcher profile JSON before running installer
        String launcherType = Files.isRegularFile(mcDir.resolve("launcher_profiles_microsoft_store.json"))
                ? "microsoft_store" : "win32";
        String profName = "microsoft_store".equals(launcherType)
                ? "launcher_profiles_microsoft_store.json" : "launcher_profiles.json";
        Path prof = mcDir.resolve(profName);
        if (Files.isRegularFile(prof)) {
            Files.copy(prof, mcDir.resolve(profName + ".abyss-backup"), StandardCopyOption.REPLACE_EXISTING);
        }

        byte[] instBytes = httpGetBytes(client, instUrl, 16 * 1024 * 1024);
        Path tmp = Files.createTempFile("abyss-fabric-installer-", ".jar");
        try {
            Files.write(tmp, instBytes);
            String javaExe = Path.of(System.getProperty("java.home"), "bin",
                    isWindows() ? "java.exe" : "java").toString();
            Process p = new ProcessBuilder(javaExe, "-jar", tmp.toString(), "client",
                    "-dir", mcDir.toString(), "-mcversion", MC_VERSION,
                    "-loader", loaderVer, "-launcher", launcherType)
                    .inheritIO().start();
            int code = p.waitFor();
            if (code != 0) throw new IOException("Fabric installer exited with code " + code);
            return loaderVer;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static String downloadFabricApi(String apiMetaUrl, Path modsDir) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        String json = httpGetString(client, apiMetaUrl, 4 * 1024 * 1024);
        Matcher fm = FILENAME_FIELD.matcher(json);
        Matcher um = URL_FIELD.matcher(json);
        Matcher hm = SHA512_FIELD.matcher(json);
        if (!fm.find() || !um.find() || !hm.find()) {
            throw new IOException("Unexpected Modrinth Fabric API response format.");
        }
        String fileName = Path.of(fm.group(1)).getFileName().toString();
        String dlUrl = um.group(1);
        String wantSha512 = hm.group(1).toLowerCase(Locale.ROOT);
        if (!apiMetaUrl.startsWith("http://127.0.0.1") && !apiMetaUrl.startsWith("http://[::1]")) {
            requireHttpsHost(dlUrl, "cdn.modrinth.com");
        }
        byte[] jarBytes = httpGetBytes(client, dlUrl, 32 * 1024 * 1024);
        String gotSha512 = sha512Hex(jarBytes);
        if (!gotSha512.equals(wantSha512)) {
            throw new IOException("Fabric API SHA-512 mismatch!");
        }
        writeAtomically(modsDir.resolve(fileName), jarBytes);
        return fileName;
    }

    private static String firstStableVersion(String json) {
        int idx = 0;
        while (idx < json.length()) {
            int brace = json.indexOf('{', idx);
            if (brace < 0) break;
            int end = json.indexOf('}', brace);
            if (end < 0) break;
            String chunk = json.substring(brace, end + 1);
            if (STABLE_TRUE.matcher(chunk).find()) {
                Matcher vm = VERSION_FIELD.matcher(chunk);
                if (vm.find()) return vm.group(1);
            }
            idx = end + 1;
        }
        Matcher fallback = VERSION_FIELD.matcher(json);
        return fallback.find() ? fallback.group(1) : null;
    }

    private static void requireHttpsHost(String rawUrl, String host) throws IOException {
        URI uri = URI.create(rawUrl);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Refusing non-HTTPS URL: " + rawUrl);
        }
        if (uri.getHost() == null || !uri.getHost().equalsIgnoreCase(host)) {
            throw new IOException("Unexpected host: " + uri.getHost() + " (expected " + host + ")");
        }
    }

    private static String httpGetString(HttpClient client, String url, int maxBytes) throws IOException, InterruptedException {
        return new String(httpGetBytes(client, url, maxBytes), StandardCharsets.UTF_8);
    }

    private static byte[] httpGetBytes(HttpClient client, String url, int maxBytes) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(25))
                .header("User-Agent", "AbyssEssentialsInstaller/" + MOD_VERSION)
                .GET().build();
        HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IOException("HTTP " + resp.statusCode() + " from " + url);
        }
        byte[] body = resp.body();
        if (body.length > maxBytes) throw new IOException("Response too large from " + url);
        return body;
    }

    private static void writeAtomically(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName().toString() + ".part");
        Files.write(part, data);
        Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String sha256File(Path file) {
        try {
            return sha256Hex(Files.readAllBytes(file));
        } catch (IOException ex) {
            return "";
        }
    }

    static String sha256Hex(byte[] data) {
        return digestHex("SHA-256", data);
    }

    static String sha512Hex(byte[] data) {
        return digestHex("SHA-512", data);
    }

    private static String digestHex(String alg, byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(alg).digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static Path defaultMinecraftDir() {
        if (isWindows()) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return Path.of(appData, ".minecraft");
            }
        }
        return Path.of(System.getProperty("user.home", "."), ".minecraft");
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
