package com.abysslauncher.secureauth.paperguard;

import com.abysslauncher.secureauth.core.SecureAuthApiClient;
import java.util.HashSet;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * AbyssPaperGuard — enforces trusted Velocity proxy-only backend access and blocks direct bypass.
 */
public final class AbyssPaperGuardPlugin extends JavaPlugin implements Listener {
    private final Set<String> allowedProxyIps = new HashSet<>();
    private boolean blockDirect;
    private boolean reportEvents;
    private SecureAuthApiClient apiClient;
    private String serverId;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("AbyssPaperGuard v1.0.0 enabled! trustedProxies=" + allowedProxyIps.size()
                + " blockDirect=" + blockDirect);
    }

    private void loadSettings() {
        reloadConfig();
        allowedProxyIps.clear();
        for (String ip : getConfig().getStringList("allowed_proxy_ips")) {
            if (ip != null && !ip.isBlank()) allowedProxyIps.add(normalizeIp(ip));
        }
        this.blockDirect = getConfig().getBoolean("block_direct_connections", true);
        this.reportEvents = getConfig().getBoolean("report_security_events", true);
        this.serverId = getConfig().getString("server_id", "abyss-paper-backend");
        String api = getConfig().getString("api_base_url",
                "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api");
        this.apiClient = new SecureAuthApiClient(api, serverId, 5);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!blockDirect) return;
        String rawIp = event.getRawAddress() != null ? event.getRawAddress().getHostAddress()
                : (event.getAddress() != null ? event.getAddress().getHostAddress() : "");
        String ip = normalizeIp(rawIp);

        if (!allowedProxyIps.contains(ip)) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("§8[§bAbyss SecureAuth§8] §cDirect backend connections are blocked.\n§7Please join through the official Abyss proxy."));
            getLogger().warning("BLOCKED direct backend bypass attempt from " + ip + " user=" + event.getName());
            if (reportEvents && apiClient != null) {
                apiClient.reportSecurityEventAsync(null, ip, event.getName(), null, "none",
                        "REJECTED", "Direct backend bypass blocked", 0L);
            }
        }
    }

    private static String normalizeIp(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("/")) s = s.substring(1);
        int z = s.indexOf('%');
        if (z > 0) s = s.substring(0, z);
        return s.toLowerCase();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("abyss.paperguard.admin")) {
            sender.sendMessage(Component.text("§cNo permission."));
            return true;
        }
        if (args.length > 0 && "reload".equalsIgnoreCase(args[0])) {
            loadSettings();
            sender.sendMessage(Component.text("§8[§bAbyssPaperGuard§8] §aReloaded! Trusted proxies: " + allowedProxyIps.size()));
            return true;
        }
        sender.sendMessage(Component.text("§8[§bAbyssPaperGuard§8] §fServer: §b" + serverId
                + " §7| Trusted Proxies: §a" + allowedProxyIps.size()
                + " §7| Block Direct: §e" + blockDirect));
        return true;
    }
}
