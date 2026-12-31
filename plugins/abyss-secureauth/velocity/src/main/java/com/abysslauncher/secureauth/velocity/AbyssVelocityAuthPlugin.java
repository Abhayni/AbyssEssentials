package com.abysslauncher.secureauth.velocity;

import com.abysslauncher.secureauth.core.AuthSource;
import com.abysslauncher.secureauth.core.AuthState;
import com.abysslauncher.secureauth.core.DualSourceAuthCoordinator;
import com.abysslauncher.secureauth.core.SecureAuthApiClient;
import com.abysslauncher.secureauth.core.SecureAuthCredentialVerifier;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.slf4j.Logger;

/**
 * AbyssVelocityAuth — Universal Dual-Source Authentication Proxy Plugin.
 *
 * Supports:
 *   Route A: Official Microsoft accounts (online-mode preserved).
 *   Route B: Parallel Launcher + Mod verification (first valid wins, atomic admission)
 *            with Auth Limbo + Website Connection-Code fallback for OptiFine / Vanilla clients.
 */
@Plugin(
        id = "abyssvelocityauth",
        name = "AbyssVelocityAuth",
        version = "1.0.0",
        authors = {"Abhayni"},
        description = "Dual-source parallel authentication + Auth Limbo for Abyss Minecraft network."
)
public final class AbyssVelocityAuthPlugin {
    public static final MinecraftChannelIdentifier CH_LAUNCHER = MinecraftChannelIdentifier.create("abyss", "auth_launcher");
    public static final MinecraftChannelIdentifier CH_MOD = MinecraftChannelIdentifier.create("abyss", "auth_mod");
    private static final SecureRandom RNG = new SecureRandom();

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDir;

    private final ConcurrentHashMap<UUID, PendingSession> pending = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, DualSourceAuthCoordinator.AdmissionDecision> authenticated = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> onlineAccountToUuid = new ConcurrentHashMap<>();
    private final ExecutorService verifierPool = Executors.newFixedThreadPool(4);

    private SecureAuthCredentialVerifier verifier;
    private SecureAuthApiClient apiClient;

    private String serverId;
    private String serverName;
    private String apiBaseUrl;
    private String mainServerName;
    private String limboServerName;
    private boolean allowOfficialMicrosoft;
    private boolean failClosedOnApiOutage;
    private int dualTimeoutSeconds;
    private int limboTimeoutSeconds;

    @Inject
    public AbyssVelocityAuthPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDir) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDir = dataDir;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        loadConfig();
        verifier = new SecureAuthCredentialVerifier(15, 120);
        apiClient = new SecureAuthApiClient(apiBaseUrl, serverId, 6);

        // Fetch JWKS public keys immediately and refresh periodically for zero-downtime key rotation.
        refreshKeys();
        proxy.getScheduler().buildTask(this, this::refreshKeys)
                .repeat(Duration.ofMinutes(10))
                .schedule();

        proxy.getChannelRegistrar().register(CH_LAUNCHER, CH_MOD);
        proxy.getCommandManager().register(
                proxy.getCommandManager().metaBuilder("abyssvelocity").aliases("avauth").build(),
                new AdminCommand()
        );

        logger.info("AbyssVelocityAuth v1.0.0 ready! serverId={} main={} limbo={} officialMicrosoft={}",
                serverId, mainServerName, limboServerName, allowOfficialMicrosoft);
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        for (PendingSession ps : pending.values()) {
            ps.cleanup();
        }
        pending.clear();
        authenticated.clear();
        onlineAccountToUuid.clear();
        verifierPool.shutdownNow();
    }

    private void refreshKeys() {
        apiClient.refreshJwks(verifier).thenAccept(ok -> {
            if (ok) logger.info("Loaded {} Ed25519 key(s) from Abyss SecureAuth JWKS.", verifier.keyCount());
            else logger.warn("Failed to refresh JWKS from {} (fail-closed={})", apiBaseUrl, failClosedOnApiOutage);
        });
    }

    private void loadConfig() {
        try {
            Files.createDirectories(dataDir);
            Path cfg = dataDir.resolve("config.properties");
            Properties p = new Properties();
            if (Files.isRegularFile(cfg)) {
                try (InputStream in = Files.newInputStream(cfg)) {
                    p.load(in);
                }
            } else {
                p.setProperty("api_base_url", "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api");
                p.setProperty("server_id", "abyss-proxy-main");
                p.setProperty("server_name", "Abyss Network");
                p.setProperty("main_server", "lobby");
                p.setProperty("limbo_server", "limbo");
                p.setProperty("allow_official_microsoft", "true");
                p.setProperty("fail_closed_on_api_outage", "true");
                p.setProperty("dual_auth_timeout_seconds", "4");
                p.setProperty("limbo_timeout_seconds", "180");
                try (OutputStream out = Files.newOutputStream(cfg)) {
                    p.store(out, "AbyssVelocityAuth Configuration (zero private secrets stored here)");
                }
            }
            this.apiBaseUrl = p.getProperty("api_base_url", "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api").trim();
            this.serverId = p.getProperty("server_id", "abyss-proxy-main").trim();
            this.serverName = p.getProperty("server_name", "Abyss Network").trim();
            this.mainServerName = p.getProperty("main_server", "lobby").trim();
            this.limboServerName = p.getProperty("limbo_server", "limbo").trim();
            this.allowOfficialMicrosoft = Boolean.parseBoolean(p.getProperty("allow_official_microsoft", "true"));
            this.failClosedOnApiOutage = Boolean.parseBoolean(p.getProperty("fail_closed_on_api_outage", "true"));
            this.dualTimeoutSeconds = Math.max(2, Math.min(15, Integer.parseInt(p.getProperty("dual_auth_timeout_seconds", "4"))));
            this.limboTimeoutSeconds = Math.max(30, Math.min(300, Integer.parseInt(p.getProperty("limbo_timeout_seconds", "180"))));
        } catch (IOException ex) {
            logger.error("Could not load config.properties", ex);
        }
    }

    @Subscribe(order = PostOrder.FIRST)
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String connId = "conn_" + randomToken(16);
        long expiresAt = System.currentTimeMillis() + (limboTimeoutSeconds * 1000L);

        // Route A: Preserve legitimate Microsoft online authentication.
        if (allowOfficialMicrosoft && player.isOnlineMode()) {
            DualSourceAuthCoordinator coord = new DualSourceAuthCoordinator(connId, player.getUsername(), expiresAt, false, false);
            DualSourceAuthCoordinator.AdmissionDecision decision = coord.admitOfficialMicrosoft(uuid.toString());
            authenticated.put(uuid, decision);
            apiClient.reportSecurityEventAsync(connId, peerIp(player), player.getUsername(), uuid.toString(),
                    AuthSource.OFFICIAL_MICROSOFT.wireName(), "AUTHENTICATED", "Official Microsoft identity", decision.latencyMs());
            return;
        }

        // Route B: Dual-source parallel verification (Launcher + Mod) with Auth Limbo fallback.
        DualSourceAuthCoordinator coord = new DualSourceAuthCoordinator(connId, player.getUsername(), expiresAt, true, true);
        PendingSession ps = new PendingSession(player, connId, coord);
        pending.put(uuid, ps);

        coord.decision().thenAccept(decision -> onDecision(ps, decision));

        // Send dual-source challenge payloads on both channels (1s later so plugin channels are registered).
        ps.challengeTask = proxy.getScheduler().buildTask(this, () -> sendDualChallenges(ps))
                .delay(Duration.ofMillis(600))
                .schedule();

        // After short dual window, enter Auth Limbo Website flow if still unauthenticated.
        ps.limboFallbackTask = proxy.getScheduler().buildTask(this, () -> enterAuthLimbo(ps))
                .delay(Duration.ofSeconds(dualTimeoutSeconds))
                .schedule();
    }

    @Subscribe(order = PostOrder.FIRST)
    public void onServerPreConnect(ServerPreConnectEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (authenticated.containsKey(uuid)) return;

        // Block direct access to main backend before authentication completes!
        Optional<RegisteredServer> targetOpt = event.getResult().getServer();
        if (targetOpt.isPresent()) {
            String targetName = targetOpt.get().getServerInfo().getName();
            if (!targetName.equalsIgnoreCase(limboServerName)) {
                Optional<RegisteredServer> limboOpt = proxy.getServer(limboServerName);
                if (limboOpt.isPresent()) {
                    event.setResult(ServerPreConnectEvent.ServerResult.allowed(limboOpt.get()));
                } else if (failClosedOnApiOutage) {
                    event.setResult(ServerPreConnectEvent.ServerResult.denied());
                }
            }
        }
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!(event.getSource() instanceof Player player)) return;
        com.velocitypowered.api.proxy.messages.ChannelIdentifier id = event.getIdentifier();
        AuthSource source;
        if (id.equals(CH_LAUNCHER)) source = AuthSource.LAUNCHER;
        else if (id.equals(CH_MOD)) source = AuthSource.MOD;
        else return;

        event.setResult(PluginMessageEvent.ForwardResult.handled());
        PendingSession ps = pending.get(player.getUniqueId());
        if (ps == null) return;

        byte[] data = event.getData();
        if (data == null || data.length == 0 || data.length > SecureAuthCredentialVerifier.MAX_PAYLOAD_BYTES) {
            ps.coordinator.recordResult(source, SecureAuthCredentialVerifier.VerificationResult.fail("INVALID_SIZE", "Bad packet size"));
            return;
        }

        // Submit to parallel verifier pool — first valid credential wins immediately!
        ps.coordinator.submitAsync(source, verifierPool, () -> verifyIncomingPayload(data, source, ps));
    }

    private SecureAuthCredentialVerifier.VerificationResult verifyIncomingPayload(byte[] data, AuthSource source, PendingSession ps) {
        if (failClosedOnApiOutage && verifier.keyCount() == 0) {
            return SecureAuthCredentialVerifier.VerificationResult.fail("API_UNAVAILABLE", "Authentication service unavailable.");
        }
        try {
            JsonObject root = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("error")) {
                return SecureAuthCredentialVerifier.VerificationResult.fail("CLIENT_ERROR", root.get("error").getAsString());
            }
            JsonObject cred = root.has("credential") && root.get("credential").isJsonObject()
                    ? root.getAsJsonObject("credential") : root.getAsJsonObject("ticket");
            if (cred == null) {
                return SecureAuthCredentialVerifier.VerificationResult.fail("MISSING_CREDENTIAL", "No credential in response.");
            }
            return verifier.verify(cred, serverId, ps.connectionId, ps.player.getUsername(), System.currentTimeMillis());
        } catch (Exception ex) {
            return SecureAuthCredentialVerifier.VerificationResult.fail("INVALID_JSON", "Malformed authentication payload.");
        }
    }

    private void sendDualChallenges(PendingSession ps) {
        if (ps.coordinator.state().isTerminal() || !ps.player.isActive()) return;
        JsonObject ch = new JsonObject();
        ch.addProperty("v", 2);
        ch.addProperty("serverId", serverId);
        ch.addProperty("connectionId", ps.connectionId);
        ch.addProperty("expiresAtMs", System.currentTimeMillis() + (dualTimeoutSeconds * 1000L));
        byte[] bytes = ch.toString().getBytes(StandardCharsets.UTF_8);
        ps.player.sendPluginMessage(CH_LAUNCHER, bytes);
        ps.player.sendPluginMessage(CH_MOD, bytes);
    }

    private void enterAuthLimbo(PendingSession ps) {
        if (ps.coordinator.state().isTerminal() || !ps.player.isActive()) return;

        // Fail closed if backend challenge API is unavailable!
        apiClient.createChallenge(serverName, ps.connectionId, ps.player.getUsername(),
                ps.player.getUniqueId().toString(), limboTimeoutSeconds)
                .thenAccept(info -> {
                    if (ps.coordinator.state().isTerminal() || !ps.player.isActive()) return;
                    if (info == null) {
                        ps.coordinator.markRejected("API_UNAVAILABLE", "Abyss Auth service is temporarily unavailable. Try again shortly.");
                        return;
                    }
                    ps.challengeInfo = info;
                    showLimboPrompt(ps, info, limboTimeoutSeconds);

                    // Countdown boss bar + action bar every second + poll website verification every 2s.
                    ps.pollCounter.set(0);
                    ps.limboTickTask = proxy.getScheduler().buildTask(this, () -> tickLimbo(ps, info))
                            .repeat(Duration.ofSeconds(1))
                            .schedule();
                });
    }

    private void showLimboPrompt(PendingSession ps, SecureAuthApiClient.ChallengeInfo info, int remainingSec) {
        Player p = ps.player;
        p.showTitle(Title.title(
                Component.text("ABYSS SECUREAUTH", NamedTextColor.AQUA),
                Component.text("Code: " + info.code(), NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(5), Duration.ofMillis(300))
        ));
        p.sendMessage(Component.text("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n", NamedTextColor.DARK_GRAY)
                .append(Component.text("  Abyss Account Verification Required\n", NamedTextColor.AQUA))
                .append(Component.text("  Code: ", NamedTextColor.GRAY))
                .append(Component.text(info.code() + "\n", NamedTextColor.YELLOW))
                .append(Component.text("  Open website: ", NamedTextColor.GRAY))
                .append(Component.text(info.verifyUrl(), NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.openUrl(info.verifyUrl())))
                .append(Component.text("\n  (Expires in " + remainingSec + "s — you will join automatically!)\n", NamedTextColor.GRAY))
                .append(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n", NamedTextColor.DARK_GRAY)));

        BossBar bar = BossBar.bossBar(
                Component.text("Abyss Auth Code: " + info.code() + " (" + remainingSec + "s)", NamedTextColor.AQUA),
                1.0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS
        );
        ps.bossBar = bar;
        p.showBossBar(bar);
    }

    private void tickLimbo(PendingSession ps, SecureAuthApiClient.ChallengeInfo info) {
        if (ps.coordinator.state().isTerminal() || !ps.player.isActive()) {
            ps.cleanup();
            return;
        }
        int elapsed = ps.pollCounter.incrementAndGet();
        int remaining = limboTimeoutSeconds - elapsed;
        if (remaining <= 0) {
            ps.coordinator.markExpired();
            return;
        }
        if (ps.bossBar != null) {
            ps.bossBar.progress(Math.max(0f, Math.min(1f, (float) remaining / limboTimeoutSeconds)));
            ps.bossBar.name(Component.text("Abyss Auth Code: " + info.code() + " (" + remaining + "s)", NamedTextColor.AQUA));
        }
        ps.player.sendActionBar(Component.text("Open website & enter code: " + info.code() + "  [" + remaining + "s]", NamedTextColor.YELLOW));

        if (elapsed % 2 == 0) {
            apiClient.pollChallenge(info.code(), info.pollToken()).thenAccept(res -> {
                if (!res.ok()) {
                    if ("EXPIRED".equals(res.state())) ps.coordinator.markExpired();
                    return;
                }
                if (res.ready() && res.ticket() != null) {
                    SecureAuthCredentialVerifier.VerificationResult vRes =
                            verifier.verify(res.ticket(), serverId, ps.connectionId, ps.player.getUsername(), System.currentTimeMillis());
                    ps.coordinator.recordResult(AuthSource.WEBSITE, vRes);
                }
            });
        }
    }

    private void onDecision(PendingSession ps, DualSourceAuthCoordinator.AdmissionDecision decision) {
        pending.remove(ps.player.getUniqueId());
        ps.cleanup();
        if (!ps.player.isActive()) return;

        if (decision.admitted() && decision.credential() != null) {
            // Prevent duplicate concurrent login on same Abyss account
            String acctId = decision.credential().accountId();
            UUID prev = onlineAccountToUuid.putIfAbsent(acctId, ps.player.getUniqueId());
            if (prev != null && !prev.equals(ps.player.getUniqueId()) && proxy.getPlayer(prev).isPresent()) {
                ps.player.disconnect(Component.text("[Abyss SecureAuth] This Abyss account is already online.", NamedTextColor.RED));
                apiClient.reportSecurityEventAsync(ps.connectionId, peerIp(ps.player), ps.player.getUsername(), acctId,
                        decision.source().wireName(), "MISMATCH", "Duplicate concurrent account session", decision.latencyMs());
                return;
            }
            authenticated.put(ps.player.getUniqueId(), decision);
            ps.player.sendMessage(Component.text("[Abyss SecureAuth] Verified via " + decision.source().wireName()
                    + " (" + decision.latencyMs() + "ms)!", NamedTextColor.GREEN));

            // Transfer automatically to main server!
            proxy.getServer(mainServerName).ifPresent(main ->
                    ps.player.createConnectionRequest(main).fireAndForget());

            apiClient.reportSecurityEventAsync(ps.connectionId, peerIp(ps.player), ps.player.getUsername(), acctId,
                    decision.dualAvailable() ? "dual" : decision.source().wireName(),
                    "AUTHENTICATED", "Verified via " + decision.source().wireName(), decision.latencyMs());
            logger.info("AUTHENTICATED {} via {} ({}ms) acct={}",
                    ps.player.getUsername(), decision.source().wireName(), decision.latencyMs(), acctId);
        } else {
            apiClient.reportSecurityEventAsync(ps.connectionId, peerIp(ps.player), ps.player.getUsername(), null,
                    AuthSource.NONE.wireName(), decision.finalState().name(), decision.message(), decision.latencyMs());
            if (decision.finalState() != AuthState.DISCONNECTED) {
                ps.player.disconnect(Component.text("[Abyss SecureAuth] " + decision.message(), NamedTextColor.RED));
            }
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        PendingSession ps = pending.remove(uuid);
        if (ps != null) {
            ps.coordinator.markDisconnected();
            ps.cleanup();
        }
        DualSourceAuthCoordinator.AdmissionDecision prev = authenticated.remove(uuid);
        if (prev != null && prev.credential() != null) {
            onlineAccountToUuid.remove(prev.credential().accountId(), uuid);
        }
    }

    private static String peerIp(Player player) {
        return player.getRemoteAddress() != null && player.getRemoteAddress().getAddress() != null
                ? player.getRemoteAddress().getAddress().getHostAddress() : "";
    }

    private static String randomToken(int bytes) {
        byte[] arr = new byte[bytes];
        RNG.nextBytes(arr);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(arr);
    }

    private final class PendingSession {
        final Player player;
        final String connectionId;
        final DualSourceAuthCoordinator coordinator;
        final java.util.concurrent.atomic.AtomicInteger pollCounter = new java.util.concurrent.atomic.AtomicInteger(0);
        volatile SecureAuthApiClient.ChallengeInfo challengeInfo;
        volatile BossBar bossBar;
        volatile com.velocitypowered.api.scheduler.ScheduledTask challengeTask;
        volatile com.velocitypowered.api.scheduler.ScheduledTask limboFallbackTask;
        volatile com.velocitypowered.api.scheduler.ScheduledTask limboTickTask;

        PendingSession(Player player, String connectionId, DualSourceAuthCoordinator coordinator) {
            this.player = player;
            this.connectionId = connectionId;
            this.coordinator = coordinator;
        }

        void cleanup() {
            if (challengeTask != null) challengeTask.cancel();
            if (limboFallbackTask != null) limboFallbackTask.cancel();
            if (limboTickTask != null) limboTickTask.cancel();
            if (bossBar != null) {
                try { player.hideBossBar(bossBar); } catch (Exception ignored) {}
                bossBar = null;
            }
        }
    }

    private final class AdminCommand implements SimpleCommand {
        @Override
        public boolean hasPermission(Invocation invocation) {
            return invocation.source().hasPermission("abyss.secureauth.admin");
        }

        @Override
        public void execute(Invocation invocation) {
            String[] args = invocation.arguments();
            if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
                invocation.source().sendMessage(Component.text(
                        "[AbyssVelocityAuth] serverId=" + serverId
                                + " | keys=" + verifier.keyCount()
                                + " | verified=" + authenticated.size()
                                + " | pendingLimbo=" + pending.size()
                                + " | failClosed=" + failClosedOnApiOutage,
                        NamedTextColor.AQUA));
                return;
            }
            if ("reload".equalsIgnoreCase(args[0])) {
                loadConfig();
                refreshKeys();
                invocation.source().sendMessage(Component.text("[AbyssVelocityAuth] Reloaded config & JWKS.", NamedTextColor.GREEN));
                return;
            }
            if ("limbo".equalsIgnoreCase(args[0])) {
                invocation.source().sendMessage(Component.text("Pending Auth Limbo count: " + pending.size(), NamedTextColor.YELLOW));
            }
        }
    }
}
