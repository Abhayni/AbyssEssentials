package com.abysslauncher.secureauth.core;

/** Atomic authentication state machine states for Abyss SecureAuth. */
public enum AuthState {
    PENDING(false),
    VERIFYING(false),
    AUTHENTICATED(true),
    REJECTED(true),
    EXPIRED(true),
    REVOKED(true),
    DISCONNECTED(true);

    private final boolean terminal;

    AuthState(boolean terminal) {
        this.terminal = terminal;
    }

    public boolean isTerminal() {
        return terminal;
    }
}
