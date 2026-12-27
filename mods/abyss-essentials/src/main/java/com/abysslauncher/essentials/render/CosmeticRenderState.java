package com.abysslauncher.essentials.render;

import com.abysslauncher.essentials.cosmetics.CosmeticDefinition;
import com.abysslauncher.essentials.cosmetics.CosmeticRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe render-state snapshot store decoupled from entity references (MC 1.21.4 EntityRenderState safe).
 * Maps entityId -> resolved CosmeticDefinition list for local (and future Phase 6 synced remote) players.
 */
public final class CosmeticRenderState {
    private static final Map<Integer, List<CosmeticDefinition>> BY_ENTITY_ID = new ConcurrentHashMap<>();
    private static volatile List<CosmeticDefinition> localPlayerCosmetics = List.of();
    private static volatile int localPlayerEntityId = -1;

    private CosmeticRenderState() {}

    public static void updateLocalPlayerEquipped(Map<String, String> equippedBySlot) {
        if (equippedBySlot == null || equippedBySlot.isEmpty()) {
            localPlayerCosmetics = List.of();
            return;
        }
        List<CosmeticDefinition> resolved = new ArrayList<>();
        for (Map.Entry<String, String> entry : equippedBySlot.entrySet()) {
            CosmeticDefinition def = CosmeticRegistry.resolveOrFallback(entry.getKey(), entry.getValue());
            if (def != null) {
                resolved.add(def);
            }
        }
        localPlayerCosmetics = Collections.unmodifiableList(resolved);
    }

    public static void setLocalPlayerEntityId(int entityId) {
        localPlayerEntityId = entityId;
    }

    public static void putEntityCosmetics(int entityId, List<CosmeticDefinition> cosmetics) {
        if (cosmetics == null || cosmetics.isEmpty()) {
            BY_ENTITY_ID.remove(entityId);
        } else {
            BY_ENTITY_ID.put(entityId, List.copyOf(cosmetics));
        }
    }

    public static List<CosmeticDefinition> forEntity(int entityId) {
        if (entityId == localPlayerEntityId && entityId >= 0) {
            return localPlayerCosmetics;
        }
        return BY_ENTITY_ID.getOrDefault(entityId, List.of());
    }

    public static void clearAll() {
        BY_ENTITY_ID.clear();
        localPlayerEntityId = -1;
    }

    public static void clearRemote() {
        BY_ENTITY_ID.clear();
    }
}
