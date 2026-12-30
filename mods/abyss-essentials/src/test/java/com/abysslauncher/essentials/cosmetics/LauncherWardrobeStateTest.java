package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LauncherWardrobeStateTest {
    private static byte[] fakePng(int w, int h) {
        ByteBuffer buf = ByteBuffer.allocate(33);
        buf.put(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        buf.putInt(13); // IHDR length
        buf.put(new byte[]{'I', 'H', 'D', 'R'});
        buf.putInt(w);
        buf.putInt(h);
        buf.put(new byte[]{8, 6, 0, 0, 0}); // 8-bit RGBA
        buf.putInt(0); // CRC placeholder (header check only)
        return buf.array();
    }

    @Test
    void readsConfigDefaultsAndRespectsLauncherFlags(@TempDir Path dir) throws IOException {
        Path cfg = LauncherWardrobeState.configFile(dir);
        assertEquals(LauncherWardrobeState.WardrobeConfig.DEFAULT, LauncherWardrobeState.readConfig(cfg));

        Files.createDirectories(cfg.getParent());
        Files.writeString(cfg, """
                {
                  "autoSyncLauncher": true,
                  "skinEnabled": true,
                  "capeEnabled": false,
                  "skinModel": "slim"
                }
                """, StandardCharsets.UTF_8);
        var parsed = LauncherWardrobeState.readConfig(cfg);
        assertTrue(parsed.autoSyncLauncher());
        assertTrue(parsed.skinEnabled());
        assertFalse(parsed.capeEnabled());
        assertEquals(LauncherWardrobeState.SkinModel.SLIM, parsed.skinModel());
    }

    @Test
    void validatesSkinAndCapePngHeadersAndRejectsBadData(@TempDir Path dir) throws IOException {
        Path wdir = Files.createDirectories(LauncherWardrobeState.wardrobeDir(dir));
        Path skin = wdir.resolve("active_skin.png");
        Path cape = wdir.resolve("active_cape.png");

        Files.write(skin, fakePng(64, 64));
        assertNotNull(LauncherWardrobeState.readValidatedSkinBytes(skin));

        Files.write(skin, fakePng(64, 32));
        assertNotNull(LauncherWardrobeState.readValidatedSkinBytes(skin));

        Files.write(skin, fakePng(256, 256));
        assertNotNull(LauncherWardrobeState.readValidatedSkinBytes(skin));

        // Invalid aspect / non-PNG / oversized dims rejected cleanly
        Files.write(skin, fakePng(200, 300));
        assertNull(LauncherWardrobeState.readValidatedSkinBytes(skin));
        Files.write(skin, fakePng(2048, 2048));
        assertNull(LauncherWardrobeState.readValidatedSkinBytes(skin));
        Files.writeString(skin, "not a png at all", StandardCharsets.UTF_8);
        assertNull(LauncherWardrobeState.readValidatedSkinBytes(skin));

        Files.write(cape, fakePng(64, 32));
        assertNotNull(LauncherWardrobeState.readValidatedCapeBytes(cape));
        Files.write(cape, fakePng(256, 128));
        assertNotNull(LauncherWardrobeState.readValidatedCapeBytes(cape));
        Files.write(cape, fakePng(64, 64));
        assertNull(LauncherWardrobeState.readValidatedCapeBytes(cape));
    }

    @Test
    void detectsLiveFileUpdatesViaFingerprint(@TempDir Path dir) throws IOException {
        var f0 = LauncherWardrobeState.fingerprint(dir);
        assertFalse(f0.skin().exists());
        assertFalse(f0.cape().exists());

        Path wdir = Files.createDirectories(LauncherWardrobeState.wardrobeDir(dir));
        Files.write(wdir.resolve("active_skin.png"), fakePng(64, 64));
        var f1 = LauncherWardrobeState.fingerprint(dir);
        assertNotEquals(f0, f1);
        assertTrue(f1.skin().exists());

        Files.write(wdir.resolve("active_cape.png"), fakePng(64, 32));
        var f2 = LauncherWardrobeState.fingerprint(dir);
        assertNotEquals(f1, f2);
        assertTrue(f2.cape().exists());

        // Identical files yield identical fingerprints (zero-cost idle polling)
        assertEquals(f2, LauncherWardrobeState.fingerprint(dir));
    }
}
