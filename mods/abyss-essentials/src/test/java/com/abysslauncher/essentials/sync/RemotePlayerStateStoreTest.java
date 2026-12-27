package com.abysslauncher.essentials.sync;

import com.abysslauncher.essentials.emotes.EmoteManager;
import com.abysslauncher.essentials.pets.PetManager;
import com.abysslauncher.essentials.render.CosmeticRenderState;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class RemotePlayerStateStoreTest {
    @AfterEach
    void cleanup() {
        CosmeticRenderState.clearAll();
        PetManager.shared().clearAll();
        EmoteManager.shared().clearAll();
    }

    @Test
    void enforcesReplayProtectionTtlExpiryAndBlocklist() {
        RemotePlayerStateStore store = new RemotePlayerStateStore();
        long t0 = 1_000_000L;
        JsonObject patch = new JsonObject();
        JsonObject eq = new JsonObject();
        eq.addProperty("wings", "abyss_void_wings");
        patch.add("equipped", eq);

        var env1 = new VisualSyncProtocol.Envelope(1, "state_patch", 5L, t0, "peer_a", "0123456789abcdef", patch);
        assertTrue(store.applyEnvelope(env1, t0));
        // Replay with same or lower seq must be dropped
        var replay = new VisualSyncProtocol.Envelope(1, "state_patch", 5L, t0, "peer_a", "0123456789abcdef", patch);
        var older = new VisualSyncProtocol.Envelope(1, "state_patch", 4L, t0, "peer_a", "0123456789abcdef", patch);
        assertFalse(store.applyEnvelope(replay, t0 + 100));
        assertFalse(store.applyEnvelope(older, t0 + 100));

        assertNotNull(store.get("peer_a", t0 + 10_000));
        // TTL expiration
        assertNull(store.get("peer_a", t0 + RemotePlayerStateStore.ENTRY_TTL_MS + 1));

        // Blocklist immediately drops and rejects new updates
        assertTrue(store.applyEnvelope(new VisualSyncProtocol.Envelope(1, "state_patch", 6L, t0, "peer_b", "0123456789abcdef", patch), t0));
        store.setBlocked(List.of("peer_b"));
        assertNull(store.get("peer_b", t0));
        assertFalse(store.applyEnvelope(new VisualSyncProtocol.Envelope(1, "state_patch", 7L, t0, "peer_b", "0123456789abcdef", patch), t0));
    }

    @Test
    void capsPeersAt64PrioritizingFriends() {
        RemotePlayerStateStore store = new RemotePlayerStateStore();
        store.setFriends(List.of("friend_0"));
        long t0 = 5_000_000L;

        assertTrue(store.applyEnvelope(new VisualSyncProtocol.Envelope(1, "state_patch", 1L, t0, "friend_0", "0123456789abcdef", new JsonObject()), t0));
        for (int i = 0; i < RemotePlayerStateStore.MAX_PEERS + 5; i++) {
            String uid = "stranger_" + i;
            store.applyEnvelope(new VisualSyncProtocol.Envelope(1, "state_patch", 1L, t0 + i + 1, uid, "0123456789abcdef", new JsonObject()), t0 + i + 1);
        }
        assertEquals(RemotePlayerStateStore.MAX_PEERS, store.size());
        assertNotNull(store.get("friend_0", t0 + 100));
    }

    @Test
    void appliesVisibilityPolicyAndPushesToRenderState() {
        RemotePlayerStateStore store = new RemotePlayerStateStore();
        store.setFriends(List.of("friend_1"));
        long t0 = 2_000_000L;

        JsonObject p = new JsonObject();
        JsonObject eq = new JsonObject();
        eq.addProperty("wings", "abyss_void_wings");
        p.add("equipped", eq);
        JsonObject pet = new JsonObject();
        pet.addProperty("id", "pet_phoenix");
        pet.addProperty("state", "FLY");
        pet.addProperty("scale", 1.0f);
        p.add("pet", pet);

        assertTrue(store.applyEnvelope(new VisualSyncProtocol.Envelope(1, "state_patch", 1L, t0, "friend_1", "0123456789abcdef", p), t0));
        assertTrue(store.applyEnvelope(new VisualSyncProtocol.Envelope(1, "state_patch", 1L, t0, "other_2", "0123456789abcdef", p), t0));

        Map<String, Integer> map = Map.of("friend_1", 101, "other_2", 102);
        store.applyToRenderState(map, VisibilityPolicy.Mode.FRIENDS_ONLY, true, t0, 0L);

        assertFalse(CosmeticRenderState.forEntity(101).isEmpty());
        assertNotNull(PetManager.shared().petForOwner(101));
        assertTrue(CosmeticRenderState.forEntity(102).isEmpty());
        assertNull(PetManager.shared().petForOwner(102));

        // Switching to SELF_ONLY clears remote visuals cleanly.
        store.applyToRenderState(map, VisibilityPolicy.Mode.SELF_ONLY, false, t0, 0L);
        assertTrue(CosmeticRenderState.forEntity(101).isEmpty());
        assertNull(PetManager.shared().petForOwner(101));
    }

    @Test
    void visibilityPolicyMatrixCoversAllModes() {
        assertTrue(VisibilityPolicy.canShareWith(VisibilityPolicy.Mode.SELF_ONLY, false, true, true));
        assertFalse(VisibilityPolicy.canShareWith(VisibilityPolicy.Mode.ALL, true, true, false));
        assertTrue(VisibilityPolicy.canShareWith(VisibilityPolicy.Mode.FRIENDS_ONLY, true, false, false));
        assertFalse(VisibilityPolicy.canShareWith(VisibilityPolicy.Mode.FRIENDS_ONLY, false, false, false));
        assertFalse(VisibilityPolicy.canShareWith(VisibilityPolicy.Mode.SELF_ONLY, true, false, false));
        assertEquals("FRIENDS", VisibilityPolicy.Mode.FRIENDS_ONLY.protocolWireValue());
    }
}
