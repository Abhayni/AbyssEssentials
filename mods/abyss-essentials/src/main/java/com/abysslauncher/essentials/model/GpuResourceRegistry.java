package com.abysslauncher.essentials.model;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;

/**
 * Central tracker for dynamically registered Abyss Essentials GPU textures.
 * Ensures clean disposal on screen exit, disconnect, account switch, and client shutdown.
 */
public final class GpuResourceRegistry {
    public static final String SCOPE_COSMETICS = "cosmetics";
    public static final String SCOPE_PETS = "pets";
    public static final String SCOPE_HEADS = "heads";
    public static final String SCOPE_SCREENSHOTS = "screenshots";

    private static final Map<String, Set<Identifier>> BY_SCOPE = new HashMap<>();

    private GpuResourceRegistry() {}

    public static synchronized void register(String scope, Identifier id) {
        if (scope == null || scope.isBlank() || id == null) return;
        BY_SCOPE.computeIfAbsent(scope, k -> new HashSet<>()).add(id);
    }

    public static synchronized void unregister(String scope, Identifier id) {
        if (scope == null || id == null) return;
        Set<Identifier> set = BY_SCOPE.get(scope);
        if (set != null) {
            set.remove(id);
            if (set.isEmpty()) BY_SCOPE.remove(scope);
        }
    }

    public static void destroyScope(String scope, MinecraftClient client) {
        Set<Identifier> toDestroy;
        synchronized (GpuResourceRegistry.class) {
            Set<Identifier> removed = BY_SCOPE.remove(scope);
            if (removed == null || removed.isEmpty()) return;
            toDestroy = new HashSet<>(removed);
        }
        destroySet(client, toDestroy);
    }

    public static void destroyAll(MinecraftClient client) {
        Set<Identifier> toDestroy = new HashSet<>();
        synchronized (GpuResourceRegistry.class) {
            for (Set<Identifier> set : BY_SCOPE.values()) {
                toDestroy.addAll(set);
            }
            BY_SCOPE.clear();
        }
        destroySet(client, toDestroy);
    }

    public static synchronized int totalTracked() {
        int sum = 0;
        for (Set<Identifier> set : BY_SCOPE.values()) {
            sum += set.size();
        }
        return sum;
    }

    private static void destroySet(MinecraftClient client, Set<Identifier> ids) {
        if (client == null || ids.isEmpty()) return;
        Runnable action = () -> {
            for (Identifier id : ids) {
                try {
                    client.getTextureManager().destroyTexture(id);
                } catch (RuntimeException ignored) {
                    // Texture may already be torn down during client stop.
                }
            }
        };
        if (client.isOnThread()) {
            action.run();
        } else {
            client.execute(action);
        }
    }
}
