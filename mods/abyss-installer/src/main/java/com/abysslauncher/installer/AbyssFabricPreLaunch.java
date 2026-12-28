package com.abysslauncher.installer;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Fabric PreLaunch adapter — runs automatically when a player drops
 * abyss-essentials-installer-1.21.4-0.1.0.jar into mods/ and launches Minecraft.
 * Zero AWT/Swing dependencies — works on both Windows PC and Android Java launchers.
 */
public final class AbyssFabricPreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        var result = AbyssBootstrapCore.runInGameDir(
                FabricLoader.getInstance().getGameDir(),
                new AbyssBootstrapCore.Options(
                        false,  // real setup
                        false,  // Fabric Loader is already running!
                        true,   // auto-download Fabric API if missing
                        true,   // never crash offline launch
                        null
                )
        );
        for (String line : result.notes()) {
            System.out.println(line);
        }
    }
}
