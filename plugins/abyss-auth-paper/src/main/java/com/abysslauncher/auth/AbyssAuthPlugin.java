package com.abysslauncher.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitTask;

/**
 * AbyssAuth — Paper/Purpur/Spigot plugin that requires a verified Abyss Launcher login
 * (cryptographic Ed25519 challenge-response over abyss:auth) and enforces 3-strike IP bans.
 */
public final class AbyssAuthPlugin extends JavaPlugin implements PluginMessageListener {
    public static final String CHANNEL = "abyss:auth";
    private static final SecureRandom RNG = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    private final ConcurrentHashMap<UUID, PendingChallenge> pending = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, VerifiedSession> verified = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> verifiedByName = new ConcurrentHashMap<>();

    private TicketVerifier verifier;
    private StrikeManager strikeManager;

    private String serverId;
    private String apiBaseUrl;
    private int authTimeoutSeconds;
    private boolean blockDuplicateOnlineSession;
    private String kickPrefix;
    private String verifiedMessage;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();

        strikeManager = new StrikeManager(
                getDataFolder().toPath().resolve("bans.json"),
                getConfig().getInt("max_strikes", 3),
                getConfig().getLong("strike_window_minutes", 10L),
                getConfig().getString("ban_mode", "escalating"),
                getConfig().getIntegerList("escalating_minutes"),
                getConfig().getBoolean("allow_localhost_ban", false));

        verifier = new TicketVerifier(
                getConfig().getString("public_key", ""),
                getConfig().getLong("clock_skew_seconds", 15L),
                getConfig().getLong("max_ticket_age_seconds", 120L),
                getConfig().getBoolean("enforce_exact_name_match", true));

        if (!verifier.hasPublicKey()) {
            fetchPublicKeyAsync();
        }

        getServer().getMessenger().registerOutgoingPluginChannel(this, CHANNEL);
        getServer().getMessenger().registerIncomingPluginChannel(this, CHANNEL, this);
        getServer().getPluginManager().registerEvents(new QuarantineListener(this), this);

        // If reloaded while players are online, require them to re-verify immediately.
        for (Player online : Bukkit.getOnlinePlayers()) {
            beginVerification(online);
        }

        getLogger().info("AbyssAuth v" + getDescription().getVersion() + " enabled! server_id=" + serverId
                + " key=" + verifier.keyFingerprint()
                + " ban_mode=" + getConfig().getString("ban_mode", "escalating")
                + " max_strikes=" + getConfig().getInt("max_strikes", 3));
    }

    @Override
    public void onDisable() {
        for (PendingChallenge pc : pending.values()) {
            pc.cancelTasks();
        }
        pending.clear();
        verified.clear();
        verifiedByName.clear();
        getServer().getMessenger().unregisterIncomingPluginChannel(this, CHANNEL);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this, CHANNEL);
    }

    private void loadSettings() {
        reloadConfig();
        String cfgServerId = getConfig().getString("server_id", "auto").trim();
        if (cfgServerId.isEmpty() || "auto".equalsIgnoreCase(cfgServerId) || "default-server".equalsIgnoreCase(cfgServerId)) {
            byte[] raw = new byte[8];
            RNG.nextBytes(raw);
            cfgServerId = "abyss-srv-" + bytesToHex(raw);
            getConfig().set("server_id", cfgServerId);
            saveConfig();
        }
        this.serverId = cfgServerId;
        this.apiBaseUrl = getConfig().getString("api_base_url",
                "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api").replaceAll("/+$", "");
        this.authTimeoutSeconds = Math.max(5, Math.min(60, getConfig().getInt("auth_timeout_seconds", 10)));
        this.blockDuplicateOnlineSession = getConfig().getBoolean("block_duplicate_online_session", true);
        this.kickPrefix = getConfig().getString("kick_prefix", "§8[§bAbyssAuth§8] §c");
        this.verifiedMessage = getConfig().getString("verified_message", "§8[§bAbyssAuth§8] §aVerified as §f%abyss_user%§a! Welcome.");
    }

    private void fetchPublicKeyAsync() {
        String url = apiBaseUrl + "/api/server-auth/public-key";
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(8))
                        .GET()
                        .build();
                HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() != 200) {
                    getLogger().warning("Could not fetch AbyssAuth public key (HTTP " + res.statusCode() + ").");
                    return;
                }
                JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
                String pubKey = obj.has("publicKey") ? obj.get("publicKey").getAsString().trim() : "";
                if (!pubKey.isEmpty()) {
                    verifier.setPublicKey(pubKey);
                    getServer().getScheduler().runTask(this, () -> {
                        getConfig().set("public_key", pubKey);
                        saveConfig();
                        getLogger().info("Pinned AbyssAuth Ed25519 public key: " + verifier.keyFingerprint());
                    });
                }
            } catch (Exception ex) {
                getLogger().warning("Failed to fetch AbyssAuth public key: " + ex.getMessage());
            }
        });
    }

    public void beginVerification(Player player) {
        UUID uuid = player.getUniqueId();
        String lowerName = player.getName().toLowerCase();

        // Double-check duplicate session race between PreLogin and Join.
        if (blockDuplicateOnlineSession) {
            UUID existing = verifiedByName.get(lowerName);
            if (existing != null && !existing.equals(uuid) && Bukkit.getPlayer(existing) != null) {
                failWithStrike(player, "Duplicate login attempt for online user " + player.getName(),
                        "Player '" + player.getName() + "' is already verified and online.");
                return;
            }
        }

        cleanupPlayer(player);

        // Hide unverified player from everyone else (and hide everyone from them).
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.getUniqueId().equals(uuid)) {
                other.hidePlayer(this, player);
                player.hidePlayer(this, other);
            }
        }

        byte[] nonceRaw = new byte[24];
        RNG.nextBytes(nonceRaw);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceRaw);
        long expiresAtMs = System.currentTimeMillis() + (authTimeoutSeconds * 1000L);
        String ip = extractIp(player);

        PendingChallenge challenge = new PendingChallenge(uuid, player.getName(), ip, nonce, expiresAtMs);
        pending.put(uuid, challenge);

        player.sendMessage(Component.text("§8[§bAbyssAuth§8] §7Verifying your Abyss Launcher identity..."));

        // Send early & retry periodically until client registers abyss:auth channel or responds.
        long[] retryTicks = {5L, 25L, 55L, 95L, 145L};
        for (long delay : retryTicks) {
            if (delay < authTimeoutSeconds * 20L) {
                challenge.addTask(getServer().getScheduler().runTaskLater(this, () -> sendChallengeIfPending(player), delay));
            }
        }

        // Timeout task.
        challenge.addTask(getServer().getScheduler().runTaskLater(this, () -> {
            PendingChallenge current = pending.remove(uuid);
            if (current != null && player.isOnline()) {
                current.cancelTasks();
                failWithStrike(player, "No AbyssAuth response (missing mod or unverified client)",
                        "Verification timed out. Launch with Abyss Launcher + Abyss Essentials mod.");
            }
        }, authTimeoutSeconds * 20L));
    }

    public void sendChallengeIfPending(Player player) {
        if (player == null || !player.isOnline()) return;
        PendingChallenge ch = pending.get(player.getUniqueId());
        if (ch == null) return;
        if (!player.getListeningPluginChannels().contains(CHANNEL)) return;
        byte[] payload = TicketVerifier.encodeChallenge(serverId, ch.nonce, ch.expiresAtMs);
        player.sendPluginMessage(this, CHANNEL, payload);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!CHANNEL.equalsIgnoreCase(channel) || player == null) return;
        UUID uuid = player.getUniqueId();
        PendingChallenge ch = pending.remove(uuid);
        if (ch == null) return;
        ch.cancelTasks();

        String expectedName = player.getName();
        long nowMs = System.currentTimeMillis();

        // Verify signature & replay check off the main thread.
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            TicketVerifier.VerificationResult result =
                    verifier.verifyResponse(message, serverId, ch.nonce, expectedName, nowMs);

            getServer().getScheduler().runTask(this, () -> {
                if (!player.isOnline()) return;
                if (!result.ok()) {
                    getLogger().warning("AbyssAuth REJECTED " + expectedName + " (" + ch.ip + "): "
                            + result.code() + " - " + result.message());
                    failWithStrike(player, result.code() + ": " + result.message(), result.message());
                    return;
                }

                TicketVerifier.VerifiedIdentity id = result.identity();
                if (blockDuplicateOnlineSession) {
                    UUID existing = verifiedByName.get(expectedName.toLowerCase());
                    if (existing != null && !existing.equals(uuid) && Bukkit.getPlayer(existing) != null) {
                        failWithStrike(player, "Duplicate verified session race for " + expectedName,
                                "Player '" + expectedName + "' is already verified and online.");
                        return;
                    }
                }

                verified.put(uuid, new VerifiedSession(uuid, expectedName, id.abyssUid(), id.abyssUsername(), ch.ip));
                verifiedByName.put(expectedName.toLowerCase(), uuid);

                // Reveal player symmetrically now that identity is cryptographically verified.
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (!other.getUniqueId().equals(uuid) && isVerified(other.getUniqueId())) {
                        other.showPlayer(this, player);
                        player.showPlayer(this, other);
                    }
                }

                player.sendMessage(Component.text(verifiedMessage.replace("%abyss_user%", id.abyssUsername())));
                Bukkit.broadcast(Component.text("§e" + expectedName + " joined the game §8[§bAbyss Verified§8]"));
                getLogger().info("AbyssAuth VERIFIED " + expectedName + " -> abyss=" + id.abyssUsername()
                        + " (" + id.abyssUid() + ") ip=" + ch.ip);
            });
        });
    }

    private void failWithStrike(Player player, String auditReason, String displayReason) {
        String ip = extractIp(player);
        StrikeManager.StrikeOutcome out = strikeManager.recordStrike(ip, auditReason, System.currentTimeMillis());
        if (out.bannedNow()) {
            getLogger().warning("AbyssAuth IP BANNED " + ip + " (" + player.getName() + ") "
                    + (out.permanent() ? "PERMANENTLY" : "for " + StrikeManager.formatDuration(out.banDurationMs()))
                    + " after " + out.strikes() + "/" + out.maxStrikes() + " strikes.");
        }
        player.kick(Component.text(formatStrikeKick(displayReason, out)));
    }

    public String formatStrikeKick(String displayReason, StrikeManager.StrikeOutcome out) {
        if (out.bannedNow()) {
            String dur = out.permanent() ? "PERMANENTLY" : "for " + StrikeManager.formatDuration(out.banDurationMs());
            return kickPrefix + displayReason + "\n§cToo many failed attempts (" + out.strikes() + "/" + out.maxStrikes()
                    + ").\n§4Your IP has been banned " + dur + ".";
        }
        return kickPrefix + displayReason + "\n§7Security strike: §e" + out.strikes() + "/" + out.maxStrikes()
                + " §7(3 failed attempts = IP ban).";
    }

    public boolean isVerified(UUID uuid) {
        return verified.containsKey(uuid);
    }

    public boolean isVerifiedUsernameOnline(String username) {
        if (username == null) return false;
        UUID uid = verifiedByName.get(username.toLowerCase());
        if (uid == null) return false;
        Player p = Bukkit.getPlayer(uid);
        if (p == null || !p.isOnline()) {
            verifiedByName.remove(username.toLowerCase(), uid);
            verified.remove(uid);
            return false;
        }
        return true;
    }

    public void cleanupPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        PendingChallenge pc = pending.remove(uuid);
        if (pc != null) pc.cancelTasks();
        VerifiedSession vs = verified.remove(uuid);
        if (vs != null) {
            verifiedByName.remove(vs.mcUsername.toLowerCase(), uuid);
        }
    }

    public StrikeManager getStrikeManager() {
        return strikeManager;
    }

    public String kickPrefix() {
        return kickPrefix;
    }

    public boolean blockDuplicateOnlineSession() {
        return blockDuplicateOnlineSession;
    }

    private static String extractIp(Player player) {
        InetSocketAddress addr = player.getAddress();
        if (addr == null || addr.getAddress() == null) return "";
        return StrikeManager.normalizeIp(addr.getAddress().getHostAddress());
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("abyssauth.admin")) {
            sender.sendMessage(Component.text("§cYou do not have permission to use /abyssauth."));
            return true;
        }
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            long now = System.currentTimeMillis();
            List<StrikeManager.BanEntry> bans = strikeManager.listActiveBans(now);
            sender.sendMessage(Component.text("§8[§bAbyssAuth§8] §fServer ID: §b" + serverId
                    + "\n§7Key Fingerprint: §a" + verifier.keyFingerprint()
                    + "\n§7Verified Online: §a" + verified.size() + " §7| Pending: §e" + pending.size()
                    + "\n§7Active IP Bans: §c" + bans.size()
                    + " §7| Mode: §f" + getConfig().getString("ban_mode", "escalating")
                    + " §7(max " + getConfig().getInt("max_strikes", 3) + " strikes)"));
            return true;
        }
        String sub = args[0].toLowerCase();
        if ("bans".equals(sub)) {
            long now = System.currentTimeMillis();
            List<StrikeManager.BanEntry> bans = strikeManager.listActiveBans(now);
            if (bans.isEmpty()) {
                sender.sendMessage(Component.text("§8[§bAbyssAuth§8] §aNo active IP bans."));
                return true;
            }
            sender.sendMessage(Component.text("§8[§bAbyssAuth§8] §cActive IP Bans (" + bans.size() + "):"));
            for (StrikeManager.BanEntry b : bans) {
                String rem = b.banUntilMs() == -1L ? "PERMANENT" : StrikeManager.formatDuration(b.banUntilMs() - now);
                sender.sendMessage(Component.text("§7- §f" + b.ip() + " §8| §e" + rem + " §8| §7" + b.reason()));
            }
            return true;
        }
        if ("strikes".equals(sub)) {
            if (args.length < 2) {
                sender.sendMessage(Component.text("§cUsage: /abyssauth strikes <ip>"));
                return true;
            }
            String ip = StrikeManager.normalizeIp(args[1]);
            long now = System.currentTimeMillis();
            int strikes = strikeManager.getStrikeCount(ip, now);
            StrikeManager.BanStatus ban = strikeManager.checkBan(ip, now);
            String state = ban.banned()
                    ? "§cBANNED (" + (ban.permanent() ? "PERMANENT" : StrikeManager.formatDuration(ban.remainingMs())) + ")"
                    : "§aNOT BANNED";
            sender.sendMessage(Component.text("§8[§bAbyssAuth§8] §f" + ip + " §7-> strikes=§e" + strikes + " §7| " + state));
            return true;
        }
        if ("unban".equals(sub)) {
            if (args.length < 2) {
                sender.sendMessage(Component.text("§cUsage: /abyssauth unban <ip>"));
                return true;
            }
            String ip = StrikeManager.normalizeIp(args[1]);
            boolean removed = strikeManager.unban(ip);
            sender.sendMessage(Component.text(removed
                    ? "§8[§bAbyssAuth§8] §aUnbanned §f" + ip + " §aand cleared strikes."
                    : "§8[§bAbyssAuth§8] §eNo active ban found for §f" + ip + "§e (strikes cleared if any)."));
            return true;
        }
        if ("reload".equals(sub)) {
            loadSettings();
            strikeManager.updateConfig(
                    getConfig().getInt("max_strikes", 3),
                    getConfig().getLong("strike_window_minutes", 10L),
                    getConfig().getString("ban_mode", "escalating"),
                    getConfig().getIntegerList("escalating_minutes"),
                    getConfig().getBoolean("allow_localhost_ban", false));
            verifier.setPublicKey(getConfig().getString("public_key", ""));
            if (!verifier.hasPublicKey()) fetchPublicKeyAsync();
            sender.sendMessage(Component.text("§8[§bAbyssAuth§8] §aConfiguration reloaded! Key: §f" + verifier.keyFingerprint()));
            return true;
        }
        sender.sendMessage(Component.text("§cUsage: /abyssauth <status|bans|strikes <ip>|unban <ip>|reload>"));
        return true;
    }

    private static final class PendingChallenge {
        final UUID uuid;
        final String mcUsername;
        final String ip;
        final String nonce;
        final long expiresAtMs;
        final java.util.List<BukkitTask> tasks = new java.util.ArrayList<>();

        PendingChallenge(UUID uuid, String mcUsername, String ip, String nonce, long expiresAtMs) {
            this.uuid = uuid;
            this.mcUsername = mcUsername;
            this.ip = ip;
            this.nonce = nonce;
            this.expiresAtMs = expiresAtMs;
        }

        synchronized void addTask(BukkitTask t) {
            if (t != null) tasks.add(t);
        }

        synchronized void cancelTasks() {
            for (BukkitTask t : tasks) {
                try { t.cancel(); } catch (Exception ignored) {}
            }
            tasks.clear();
        }
    }

    private record VerifiedSession(UUID uuid, String mcUsername, String abyssUid, String abyssUsername, String ip) {}
}
