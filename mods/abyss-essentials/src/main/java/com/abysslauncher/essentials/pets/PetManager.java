package com.abysslauncher.essentials.pets;

import com.abysslauncher.essentials.config.PerformanceProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-JVM manager tracking local and remote visual pets with PerformanceProfile caps.
 */
public final class PetManager {
    private static final PetManager SHARED = new PetManager();

    private final Map<Integer, PetInstance> byOwnerEntityId = new ConcurrentHashMap<>();
    private volatile PetDefinition localPetDef;
    private volatile int localOwnerEntityId = -1;

    public static PetManager shared() {
        return SHARED;
    }

    public void updateLocalEquipped(Map<String, String> equippedBySlot) {
        PetDefinition found = null;
        if (equippedBySlot != null) {
            for (String slot : new String[]{"shoulder_pet", "floating_pet", "pet"}) {
                String id = equippedBySlot.get(slot);
                if (id != null && !id.isBlank()) {
                    found = PetRegistry.resolveOrFallback(slot, id);
                    if (found != null) break;
                }
            }
        }
        this.localPetDef = found;
        if (localOwnerEntityId >= 0) {
            setPetForOwner(localOwnerEntityId, found);
        }
    }

    public void setLocalOwnerEntityId(int entityId) {
        if (this.localOwnerEntityId != entityId) {
            if (this.localOwnerEntityId >= 0) {
                byOwnerEntityId.remove(this.localOwnerEntityId);
            }
            this.localOwnerEntityId = entityId;
            if (entityId >= 0 && localPetDef != null) {
                setPetForOwner(entityId, localPetDef);
            }
        }
    }

    public void setPetForOwner(int ownerEntityId, PetDefinition def) {
        if (ownerEntityId < 0) return;
        if (def == null) {
            byOwnerEntityId.remove(ownerEntityId);
            return;
        }
        PetInstance existing = byOwnerEntityId.get(ownerEntityId);
        if (existing != null && existing.definition().id().equals(def.id())) {
            return;
        }
        byOwnerEntityId.put(ownerEntityId, new PetInstance(ownerEntityId, def));
    }

    public PetInstance petForOwner(int ownerEntityId) {
        return byOwnerEntityId.get(ownerEntityId);
    }

    public List<PetInstance> visiblePets(PerformanceProfile profile, boolean showOtherPets) {
        int cap = profile != null ? profile.maxVisiblePets : 16;
        List<PetInstance> out = new ArrayList<>(Math.min(cap, byOwnerEntityId.size()));
        // Prioritize local player's pet first.
        if (localOwnerEntityId >= 0) {
            PetInstance self = byOwnerEntityId.get(localOwnerEntityId);
            if (self != null && out.size() < cap) {
                out.add(self);
            }
        }
        if (showOtherPets) {
            for (PetInstance inst : byOwnerEntityId.values()) {
                if (out.size() >= cap) break;
                if (inst.ownerEntityId() != localOwnerEntityId) {
                    out.add(inst);
                }
            }
        }
        return out;
    }

    public void clearRemote() {
        byOwnerEntityId.keySet().removeIf(id -> id != localOwnerEntityId);
    }

    public void clearAll() {
        byOwnerEntityId.clear();
        localOwnerEntityId = -1;
    }

    public int count() {
        return byOwnerEntityId.size();
    }
}
