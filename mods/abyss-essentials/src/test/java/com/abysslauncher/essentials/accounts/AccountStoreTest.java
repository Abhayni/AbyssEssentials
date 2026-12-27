package com.abysslauncher.essentials.accounts;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AccountStoreTest {

    @Test
    void validatesMinecraftUsernamesAndRejectsInvalidInput() {
        assertFalse(AccountStore.validateUsername("").valid());
        assertFalse(AccountStore.validateUsername("ab").valid());
        assertFalse(AccountStore.validateUsername("this_name_is_way_too_long").valid());
        assertFalse(AccountStore.validateUsername("bad name").valid());
        assertFalse(AccountStore.validateUsername("evil;id").valid());
        assertFalse(AccountStore.validateUsername("user-dash").valid());

        var ok = AccountStore.validateUsername("  Abyss_Player1 ");
        assertTrue(ok.valid());
        assertEquals("Abyss_Player1", ok.normalized());
    }

    @Test
    void computesDeterministicOfflineUuidMatchingVanilla() {
        UUID expected = UUID.nameUUIDFromBytes("OfflinePlayer:Alex".getBytes(StandardCharsets.UTF_8));
        assertEquals(expected, AccountStore.offlineUuid("Alex"));
        assertEquals(expected, AccountStore.parseOrOfflineUuid("not-a-uuid", "Alex"));
    }

    @Test
    void enforcesDuplicatesCapSortAndPersistenceWithoutSecrets(@TempDir Path dir) throws Exception {
        List<AccountStore.AccountEntry> list = new ArrayList<>();
        assertTrue(AccountStore.addOffline(list, "Alpha", 1000L).ok());
        assertTrue(AccountStore.addOffline(list, "Bravo", 2000L).ok());
        assertFalse(AccountStore.addOffline(list, "alpha", 3000L).ok()); // case-insensitive dup

        assertEquals("Bravo", list.get(0).username());
        AccountStore.markUsed(list, "Alpha", 5000L);
        assertEquals("Alpha", list.get(0).username());

        Path file = dir.resolve("accounts.json");
        assertTrue(AccountStore.save(file, list));
        String json = Files.readString(file);
        assertFalse(json.toLowerCase().contains("password"));
        assertFalse(json.toLowerCase().contains("token"));

        var loaded = AccountStore.load(file);
        assertEquals(2, loaded.size());
        assertEquals("Alpha", loaded.get(0).username());

        assertTrue(AccountStore.removeByUsername(loaded, "alpha"));
        assertEquals(1, loaded.size());

        // Enforce MAX_PROFILES cap
        List<AccountStore.AccountEntry> capped = new ArrayList<>();
        for (int i = 0; i < AccountStore.MAX_PROFILES; i++) {
            assertTrue(AccountStore.addOffline(capped, "User_" + i, i).ok());
        }
        assertFalse(AccountStore.addOffline(capped, "OverflowUser", 999L).ok());
    }
}
