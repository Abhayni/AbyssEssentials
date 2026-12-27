package com.abysslauncher.essentials.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public final class EssentialsConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("abyss-essentials.json");
    private static Settings settings = new Settings();

    private EssentialsConfig() {}

    public static synchronized Settings get() { return settings; }

    public static synchronized void load() {
        if (!Files.isRegularFile(FILE)) return;
        try (var reader = Files.newBufferedReader(FILE)) {
            Settings parsed = GSON.fromJson(reader, Settings.class);
            if (parsed != null) settings = parsed;
        } catch (IOException | RuntimeException ignored) {
            settings = new Settings();
        }
    }

    public static synchronized void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(settings));
        } catch (IOException ignored) {
            // A failed local preference write must not interrupt the game shutdown.
        }
    }

    public static final class Settings {
        public boolean doNotDisturb;
        public boolean muteFriendOnline;
        public boolean muteFriendRequest;
        public boolean muteMessage;
        public boolean mutePartyInvite;
        public boolean muteWorldInvite;
        public int refreshSeconds = 25;
        public int maxWorldPlayers = 8;
        public String savedTunnelAddress = "";
        public String worldPermission = "invite-only";
        public String quickEmoteId = "emote_cosmic_wave";
        public String themeId = "obsidian_magma";
        public String performanceProfile = "auto";
        public boolean touchFriendlyUi;
        public String visualVisibility = "ALL"; // ALL | FRIENDS_ONLY | SELF_ONLY
        public boolean showOtherPets = true;
        public boolean showOtherParticles = true;
        public String syncEndpoint = ""; // Optional wss:// abyss_sync_v1 endpoint (blank = offline local-only mode)
        public java.util.List<String> favoriteScreenshots = new java.util.ArrayList<>();
        // Keybindings are managed and persisted by Minecraft's Controls > Key Binds (options.txt).
    }
}
