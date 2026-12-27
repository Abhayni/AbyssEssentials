package com.abysslauncher.essentials.sync;

import com.abysslauncher.essentials.cosmetics.CosmeticDefinition;
import com.abysslauncher.essentials.cosmetics.CosmeticRegistry;
import com.abysslauncher.essentials.emotes.EmoteManager;
import com.abysslauncher.essentials.pets.PetDefinition;
import com.abysslauncher.essentials.pets.PetManager;
import com.abysslauncher.essentials.pets.PetRegistry;
import com.abysslauncher.essentials.render.CosmeticRenderState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-JVM store for remote players' synced visual states (abyss_sync_v1).
 *
 * Security & memory guarantees:
 * - Monotonic seq replay protection per sender UID.
 * - TTL = 120s automatic expiry.
 * - Max 64 tracked peers (prioritizes friends when evicting).
 * - Enforces bidirectional blocklist and VisibilityPolicy inbound filters.
 */
public final class RemotePlayerStateStore {
    public static final long ENTRY_TTL_MS = 120_000L;
    public static final int MAX_PEERS = 64;

    private final Map<String, RemoteVisualState> states = new ConcurrentHashMap<>();
    private final Set<String> friendUids = ConcurrentHashMap.newKeySet();
    private final Set<String> blockedUids = ConcurrentHashMap.newKeySet();
    private final SyncRateLimiter inboundLimiter = new SyncRateLimiter();

    public void setFriends(Collection<String> uids) {
        friendUids.clear();
        if (uids != null) {
            for (String u : uids) {
                if (u != null && !u.isBlank()) friendUids.add(u);
            }
        }
    }

    public void setBlocked(Collection<String> uids) {
        blockedUids.clear();
        if (uids != null) {
            for (String u : uids) {
                if (u != null && !u.isBlank()) {
                    blockedUids.add(u);
                    states.remove(u);
                }
            }
        }
    }

    public boolean isBlocked(String uid) {
        return uid != null && blockedUids.contains(uid);
    }

    public boolean isFriend(String uid) {
        return uid != null && friendUids.contains(uid);
    }

    /** Applies a validated inbound envelope; returns true if accepted and state changed. */
    public synchronized boolean applyEnvelope(VisualSyncProtocol.Envelope env, long nowMs) {
        if (env == null || env.from().isEmpty()) return false;
        String uid = env.from();
        if (blockedUids.contains(uid)) return false;

        RemoteVisualState prev = states.get(uid);
        if (prev != null && env.seq() <= prev.lastSeq()) {
            return false; // Replay or out-of-order frame.
        }
        if (!inboundLimiter.tryAcquire(uid, env.t(), nowMs)) {
            return false;
        }

        return switch (env.t()) {
            case "state_patch" -> {
                Map<String, String> equipped = env.p().has("equipped")
                        ? VisualSyncProtocol.extractEquipped(env.p())
                        : (prev != null ? prev.equipped() : Map.of());
                VisualSyncProtocol.PetState pet = env.p().has("pet")
                        ? VisualSyncProtocol.extractPet(env.p())
                        : (prev != null ? prev.pet() : null);
                VisualSyncProtocol.AnimState anim = env.p().has("anim")
                        ? VisualSyncProtocol.extractAnim(env.p())
                        : (prev != null ? prev.anim() : null);
                ensureCapacityFor(uid, nowMs);
                states.put(uid, new RemoteVisualState(
                        uid, env.seq(), nowMs,
                        Collections.unmodifiableMap(new LinkedHashMap<>(equipped)),
                        pet, anim,
                        prev != null ? prev.activeEmoteId() : "",
                        prev != null ? prev.emoteStartedAtMs() : 0L,
                        prev != null && prev.emoteLoop()
                ));
                yield true;
            }
            case "emote_start" -> {
                String emoteId = VisualSyncProtocol.getString(env.p(), "emoteId", "");
                if (!VisualSyncProtocol.isValidCatalogId(emoteId)) yield false;
                long startedAt = Math.max(0L, VisualSyncProtocol.getLong(env.p(), "startedAt", nowMs));
                boolean loop = VisualSyncProtocol.getBoolean(env.p(), "loop", false);
                ensureCapacityFor(uid, nowMs);
                states.put(uid, new RemoteVisualState(
                        uid, env.seq(), nowMs,
                        prev != null ? prev.equipped() : Map.of(),
                        prev != null ? prev.pet() : null,
                        prev != null ? prev.anim() : null,
                        emoteId, startedAt, loop
                ));
                yield true;
            }
            case "emote_stop" -> {
                if (prev == null) yield false;
                states.put(uid, new RemoteVisualState(
                        uid, env.seq(), nowMs,
                        prev.equipped(), prev.pet(), prev.anim(),
                        "", 0L, false
                ));
                yield true;
            }
            default -> false;
        };
    }

    public RemoteVisualState get(String uid, long nowMs) {
        if (uid == null || blockedUids.contains(uid)) return null;
        RemoteVisualState state = states.get(uid);
        if (state == null) return null;
        if (nowMs - state.updatedAtMs() > ENTRY_TTL_MS) {
            states.remove(uid);
            return null;
        }
        return state;
    }

    public synchronized int pruneExpired(long nowMs) {
        int removed = 0;
        var it = states.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (nowMs - entry.getValue().updatedAtMs() > ENTRY_TTL_MS || blockedUids.contains(entry.getKey())) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    /**
     * Pushes visible remote states into CosmeticRenderState, PetManager, and EmoteManager.
     * Any hidden/blocked/expired peer has its remote visuals cleared.
     */
    public void applyToRenderState(Map<String, Integer> uidToEntityId,
                                   VisibilityPolicy.Mode inboundMode,
                                   boolean showOtherPets,
                                   long nowMs,
                                   long serverOffsetMs) {
        pruneExpired(nowMs);
        if (uidToEntityId == null || uidToEntityId.isEmpty()) return;
        for (Map.Entry<String, Integer> entry : uidToEntityId.entrySet()) {
            String uid = entry.getKey();
            int entityId = entry.getValue();
            if (entityId < 0) continue;

            boolean allowed = VisibilityPolicy.shouldRenderRemote(
                    inboundMode, friendUids.contains(uid), blockedUids.contains(uid));
            RemoteVisualState st = allowed ? states.get(uid) : null;
            if (st == null) {
                CosmeticRenderState.putEntityCosmetics(entityId, List.of());
                PetManager.shared().setPetForOwner(entityId, null);
                continue;
            }

            List<CosmeticDefinition> defs = new ArrayList<>();
            for (Map.Entry<String, String> eq : st.equipped().entrySet()) {
                CosmeticDefinition def = CosmeticRegistry.resolveOrFallback(eq.getKey(), eq.getValue());
                if (def != null) defs.add(def);
            }
            CosmeticRenderState.putEntityCosmetics(entityId, defs);

            if (showOtherPets && st.pet() != null && !"HIDDEN".equals(st.pet().state())) {
                PetDefinition petDef = PetRegistry.resolveOrFallback("floating_pet", st.pet().id());
                PetManager.shared().setPetForOwner(entityId, petDef);
            } else {
                PetManager.shared().setPetForOwner(entityId, null);
            }

            if (!st.activeEmoteId().isEmpty()) {
                long adjustedStart = st.emoteStartedAtMs() - serverOffsetMs;
                EmoteManager.ActiveEmote current = EmoteManager.shared().activeFor(entityId, nowMs);
                if (current == null || !current.definition().id().equals(st.activeEmoteId())) {
                    EmoteManager.shared().start(entityId, st.activeEmoteId(), adjustedStart > 0 ? adjustedStart : nowMs, true);
                }
            }
        }
    }

    public synchronized void clear() {
        states.clear();
        inboundLimiter.clear();
    }

    public int size() {
        return states.size();
    }

    private void ensureCapacityFor(String incomingUid, long nowMs) {
        if (states.containsKey(incomingUid) || states.size() < MAX_PEERS) return;
        pruneExpired(nowMs);
        if (states.size() < MAX_PEERS) return;
        // Prefer evicting the oldest non-friend peer first.
        String victim = null;
        long oldestTs = Long.MAX_VALUE;
        for (RemoteVisualState candidate : states.values()) {
            boolean isFriend = friendUids.contains(candidate.uid());
            if (!isFriend && candidate.updatedAtMs() < oldestTs) {
                oldestTs = candidate.updatedAtMs();
                victim = candidate.uid();
            }
        }
        if (victim == null) {
            for (RemoteVisualState candidate : states.values()) {
                if (candidate.updatedAtMs() < oldestTs) {
                    oldestTs = candidate.updatedAtMs();
                    victim = candidate.uid();
                }
            }
        }
        if (victim != null) states.remove(victim);
    }

    public record RemoteVisualState(
            String uid,
            long lastSeq,
            long updatedAtMs,
            Map<String, String> equipped,
            VisualSyncProtocol.PetState pet,
            VisualSyncProtocol.AnimState anim,
            String activeEmoteId,
            long emoteStartedAtMs,
            boolean emoteLoop
    ) {}
}
