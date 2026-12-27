package com.abysslauncher.essentials.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TextureVaultTest {
    @Test
    void enforcesStrictHttpsAllowlist() {
        assertTrue(TextureVault.isAllowedTextureUrl("https://textures.minecraft.net/texture/abc", null));
        assertTrue(TextureVault.isAllowedTextureUrl("https://abyss-launcher.cloud.run/assets/wings.png", null));
        assertTrue(TextureVault.isAllowedTextureUrl("https://cdn.example.com/tex.png", "cdn.example.com"));

        assertFalse(TextureVault.isAllowedTextureUrl("http://textures.minecraft.net/texture/abc", null));
        assertFalse(TextureVault.isAllowedTextureUrl("https://evil.example.com/tex.png", "cdn.example.com"));
        assertFalse(TextureVault.isAllowedTextureUrl("https://user:pass@textures.minecraft.net/t.png", null));
        assertFalse(TextureVault.isAllowedTextureUrl("https://textures.minecraft.net:8443/t.png", null));
    }

    @Test
    void verifiesSha256DigestsSafely() {
        byte[] sample = "abyss-texture-bytes".getBytes(StandardCharsets.UTF_8);
        String digest = TextureVault.sha256Hex(sample);
        assertEquals(64, digest.length());
        assertTrue(TextureVault.matchesSha256(sample, digest));
        assertTrue(TextureVault.matchesSha256(sample, digest.toUpperCase()));
        assertFalse(TextureVault.matchesSha256("tampered".getBytes(StandardCharsets.UTF_8), digest));
        assertFalse(TextureVault.matchesSha256(sample, ""));
    }
}
