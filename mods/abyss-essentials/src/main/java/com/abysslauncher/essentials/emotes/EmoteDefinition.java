package com.abysslauncher.essentials.emotes;

/**
 * Pure-JVM definition for an Abyss Essentials player emote.
 * All Abyss emotes are 100% free.
 */
public record EmoteDefinition(
        String id,
        String name,
        String clipId,
        String particleKind,
        boolean swingHand,
        boolean loop,
        float durationSec,
        boolean allowMovement,
        int accentColor
) {}
