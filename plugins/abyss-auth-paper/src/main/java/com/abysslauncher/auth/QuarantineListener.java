package com.abysslauncher.auth;

import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;

/**
 * Enforces IP bans and duplicate-session protection in PreLogin, and locks unverified players
 * in full quarantine until their AbyssAuth Ed25519 challenge succeeds.
 */
public final class QuarantineListener implements Listener {
    private final AbyssAuthPlugin plugin;

    public QuarantineListener(AbyssAuthPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        String ip = event.getAddress() != null ? event.getAddress().getHostAddress() : "";
        String playerName = event.getName();
        long now = System.currentTimeMillis();

        StrikeManager.BanStatus ban = plugin.getStrikeManager().checkBan(ip, now);
        if (ban.banned()) {
            String dur = ban.permanent() ? "PERMANENTLY" : "for " + StrikeManager.formatDuration(ban.remainingMs());
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                    Component.text(plugin.kickPrefix() + "IP banned " + dur + ".\n§7Reason: §f" + ban.reason()
                            + "\n§7Ask a server admin to run §f/abyssauth unban <ip>§7 if this was a mistake."));
            plugin.getLogger().warning("Blocked banned IP " + ip + " attempting to join as " + playerName);
            return;
        }

        if (plugin.blockDuplicateOnlineSession() && plugin.isVerifiedUsernameOnline(playerName)) {
            StrikeManager.StrikeOutcome out = plugin.getStrikeManager().recordStrike(
                    ip, "Duplicate login attempt for online user " + playerName, now);
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text(plugin.formatStrikeKick(
                            "Player '" + playerName + "' is already verified and online.", out)));
            plugin.getLogger().warning("Blocked duplicate session spoof for '" + playerName
                    + "' from IP " + ip + " (strike " + out.strikes() + "/" + out.maxStrikes() + ")");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        event.joinMessage(null);
        plugin.beginVerification(player);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChannelRegister(PlayerRegisterChannelEvent event) {
        if (AbyssAuthPlugin.CHANNEL.equalsIgnoreCase(event.getChannel())) {
            plugin.sendChallengeIfPending(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        boolean wasVerified = plugin.isVerified(uuid);
        plugin.cleanupPlayer(event.getPlayer());
        if (!wasVerified) {
            event.quitMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onMove(PlayerMoveEvent event) {
        if (!plugin.isVerified(event.getPlayer().getUniqueId())) {
            if (event.getTo() != null && (event.getFrom().getX() != event.getTo().getX()
                    || event.getFrom().getY() != event.getTo().getY()
                    || event.getFrom().getZ() != event.getTo().getZ())) {
                event.setTo(event.getFrom());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onChat(AsyncPlayerChatEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onBlockBreak(BlockBreakEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onBlockPlace(BlockPlaceEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p) cancelIfUnverified(p, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p) cancelIfUnverified(p, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p) cancelIfUnverified(p, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onDrop(PlayerDropItemEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p) cancelIfUnverified(p, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p) cancelIfUnverified(p, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p) cancelIfUnverified(p, event);
        if (event.getEntity() instanceof Player p) cancelIfUnverified(p, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onConsume(PlayerItemConsumeEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onBook(PlayerEditBookEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onBed(PlayerBedEnterEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onSneak(PlayerToggleSneakEvent event) {
        cancelIfUnverified(event.getPlayer(), event);
    }

    private void cancelIfUnverified(Player player, Cancellable event) {
        if (!plugin.isVerified(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }
}
