package com.abysslauncher.essentials.emotes;

/**
 * Pluggable player-body emote playback bridge.
 * Default implementation uses zero external dependencies (hand swing + particle keyframes).
 * Optional playerAnimator 2.0.5+1.21.4 integration can implement this interface later without changing callers.
 */
public interface EmotePlayerBridge {
    boolean isExternalBackendAvailable();

    void onEmoteStart(int playerEntityId, EmoteDefinition emote, long startedAtEpochMs);

    void onEmoteStop(int playerEntityId, String reason);

    /** Zero-dependency default bridge used when no external skeletal player animator is installed. */
    final class VanillaFallbackBridge implements EmotePlayerBridge {
        @Override
        public boolean isExternalBackendAvailable() {
            return false;
        }

        @Override
        public void onEmoteStart(int playerEntityId, EmoteDefinition emote, long startedAtEpochMs) {
            // Handled via EmoteManager particle bursts & swingHand.
        }

        @Override
        public void onEmoteStop(int playerEntityId, String reason) {
            // No external pose layers to clear.
        }
    }
}
