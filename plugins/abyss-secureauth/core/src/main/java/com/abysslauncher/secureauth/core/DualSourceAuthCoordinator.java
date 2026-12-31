package com.abysslauncher.secureauth.core;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Atomic Dual-Source Authentication State Machine for a single Minecraft connection.
 *
 * State machine:
 *   PENDING -> VERIFYING -> AUTHENTICATED
 *   Alternative terminal states: REJECTED, EXPIRED, REVOKED, DISCONNECTED
 *
 * Guarantees:
 * - Parallel verification of LAUNCHER and MOD sources when both are available.
 * - First valid credential wins immediately without waiting for the slower source.
 * - A fast invalid credential NEVER overrides a pending valid credential from the other source.
 * - Account mismatch across concurrent valid credentials rejects the ambiguous identity.
 * - Exactly ONE admission decision can ever be committed per connection (race-safe).
 */
public final class DualSourceAuthCoordinator {
    private final String connectionId;
    private final String mcUsername;
    private final long expiresAtMs;

    private final Object lock = new Object();
    private AuthState state = AuthState.PENDING;
    private final AtomicBoolean admitted = new AtomicBoolean(false);
    private final Map<AuthSource, SourceStatus> expectedSources = new EnumMap<>(AuthSource.class);
    private final Map<AuthSource, String> failureReasons = new EnumMap<>(AuthSource.class);
    private final Map<AuthSource, CompletableFuture<?>> pendingFutures = new EnumMap<>(AuthSource.class);

    private VerifiedCredential winningCredential;
    private AuthSource winningSource = AuthSource.NONE;
    private String terminalReason = "";
    private final CompletableFuture<AdmissionDecision> decisionFuture = new CompletableFuture<>();
    private final long startedAtMs;
    private final boolean dualAvailable;

    public DualSourceAuthCoordinator(
            String connectionId,
            String mcUsername,
            long expiresAtMs,
            boolean expectLauncher,
            boolean expectMod
    ) {
        this.connectionId = connectionId;
        this.mcUsername = mcUsername;
        this.expiresAtMs = expiresAtMs;
        this.startedAtMs = System.currentTimeMillis();
        this.dualAvailable = expectLauncher && expectMod;
        if (expectLauncher) expectedSources.put(AuthSource.LAUNCHER, SourceStatus.WAITING);
        if (expectMod) expectedSources.put(AuthSource.MOD, SourceStatus.WAITING);
    }

    public String connectionId() { return connectionId; }
    public String mcUsername() { return mcUsername; }
    public boolean dualAvailable() { return dualAvailable; }
    public CompletableFuture<AdmissionDecision> decision() { return decisionFuture; }

    public AuthState state() {
        synchronized (lock) { return state; }
    }

    public boolean wasAdmittedOnce() {
        return admitted.get();
    }

    /** Submits an async verification task for LAUNCHER or MOD, running concurrently. */
    public void submitAsync(AuthSource source, Executor executor, Supplier<SecureAuthCredentialVerifier.VerificationResult> task) {
        synchronized (lock) {
            if (state.isTerminal()) return;
            state = AuthState.VERIFYING;
            expectedSources.put(source, SourceStatus.VERIFYING);
        }
        CompletableFuture<Void> fut = CompletableFuture.runAsync(() -> {
            if (Thread.currentThread().isInterrupted()) return;
            SecureAuthCredentialVerifier.VerificationResult res;
            try {
                res = task.get();
            } catch (Exception ex) {
                res = SecureAuthCredentialVerifier.VerificationResult.fail("EXCEPTION", "Verification error");
            }
            recordResult(source, res);
        }, executor);
        synchronized (lock) {
            if (state.isTerminal()) {
                fut.cancel(true);
            } else {
                pendingFutures.put(source, fut);
            }
        }
    }

    /** Records an official Microsoft identity admission immediately (Route A). */
    public AdmissionDecision admitOfficialMicrosoft(String mcUuid) {
        synchronized (lock) {
            if (state.isTerminal()) return decisionFuture.getNow(null);
            if (!admitted.compareAndSet(false, true)) return decisionFuture.getNow(null);
            state = AuthState.AUTHENTICATED;
            winningSource = AuthSource.OFFICIAL_MICROSOFT;
            winningCredential = new VerifiedCredential(
                    "mojang-online", "*", connectionId, "official-" + connectionId,
                    mcUuid == null ? "" : mcUuid, mcUsername, mcUsername,
                    mcUuid == null ? "" : mcUuid, "", "", AuthSource.OFFICIAL_MICROSOFT,
                    System.currentTimeMillis(), expiresAtMs
            );
            cancelPendingLocked(null);
            AdmissionDecision d = new AdmissionDecision(
                    true, AuthState.AUTHENTICATED, AuthSource.OFFICIAL_MICROSOFT,
                    false, winningCredential, "OK", "Verified via official Microsoft account",
                    System.currentTimeMillis() - startedAtMs
            );
            decisionFuture.complete(d);
            return d;
        }
    }

    /** Records the verification outcome from a single source (thread-safe, atomic commit). */
    public void recordResult(AuthSource source, SecureAuthCredentialVerifier.VerificationResult result) {
        AdmissionDecision toComplete = null;
        synchronized (lock) {
            if (state.isTerminal()) {
                // Late response after terminal decision: ignore safely (never double-admit!).
                return;
            }
            if (System.currentTimeMillis() > expiresAtMs) {
                toComplete = terminateLocked(AuthState.EXPIRED, "EXPIRED", "Authentication challenge expired.");
            } else if (result != null && result.ok() && result.credential() != null) {
                expectedSources.put(source, SourceStatus.VALID);
                if (winningCredential != null) {
                    // Two valid credentials raced into the same lock window — check identity consistency!
                    if (!winningCredential.accountId().equals(result.credential().accountId())) {
                        toComplete = terminateLocked(AuthState.REJECTED, "ACCOUNT_MISMATCH",
                                "Credentials belong to different Abyss accounts.");
                    } else {
                        return;
                    }
                } else {
                    winningCredential = result.credential();
                    winningSource = source;
                    if (!admitted.compareAndSet(false, true)) {
                        return;
                    }
                    state = AuthState.AUTHENTICATED;
                    cancelPendingLocked(source);
                    toComplete = new AdmissionDecision(
                            true, AuthState.AUTHENTICATED, source, dualAvailable,
                            winningCredential, "OK", "Authenticated via " + source.wireName(),
                            System.currentTimeMillis() - startedAtMs
                    );
                }
            } else {
                String code = result != null ? result.code() : "INVALID";
                String msg = result != null ? result.message() : "Invalid credential";
                expectedSources.put(source, SourceStatus.INVALID);
                failureReasons.put(source, code + ":" + msg);

                // Critical rule: NEVER reject if another expected source is still pending/verifying!
                boolean anyPending = expectedSources.values().stream()
                        .anyMatch(s -> s == SourceStatus.WAITING || s == SourceStatus.VERIFYING);
                if (!anyPending) {
                    AuthState finalState = "REVOKED".equals(code) ? AuthState.REVOKED
                            : "EXPIRED".equals(code) ? AuthState.EXPIRED : AuthState.REJECTED;
                    toComplete = terminateLocked(finalState, code, msg);
                }
            }
        }
        if (toComplete != null) decisionFuture.complete(toComplete);
    }

    /** Atomically commits dual-source check when both credentials are available before commit. */
    public void recordDualResultsSimultaneous(
            SecureAuthCredentialVerifier.VerificationResult launcherRes,
            SecureAuthCredentialVerifier.VerificationResult modRes
    ) {
        boolean lOk = launcherRes != null && launcherRes.ok() && launcherRes.credential() != null;
        boolean mOk = modRes != null && modRes.ok() && modRes.credential() != null;
        if (lOk && mOk && !launcherRes.credential().accountId().equals(modRes.credential().accountId())) {
            AdmissionDecision d;
            synchronized (lock) {
                d = terminateLocked(AuthState.REJECTED, "ACCOUNT_MISMATCH",
                        "Launcher and Mod credentials belong to different Abyss accounts.");
            }
            if (d != null) decisionFuture.complete(d);
            return;
        }
        recordResult(AuthSource.LAUNCHER, launcherRes);
        recordResult(AuthSource.MOD, modRes);
    }

    /** Triggers website verification success (Flow D — Auth Limbo release). */
    public void completeFromWebsite(VerifiedCredential cred) {
        recordResult(AuthSource.WEBSITE, SecureAuthCredentialVerifier.VerificationResult.ok(cred));
    }

    public void markExpired() {
        AdmissionDecision d;
        synchronized (lock) { d = terminateLocked(AuthState.EXPIRED, "EXPIRED", "Verification timed out."); }
        if (d != null) decisionFuture.complete(d);
    }

    public void markDisconnected() {
        AdmissionDecision d;
        synchronized (lock) { d = terminateLocked(AuthState.DISCONNECTED, "DISCONNECTED", "Player disconnected during verification."); }
        if (d != null) decisionFuture.complete(d);
    }

    public void markRevoked(String reason) {
        AdmissionDecision d;
        synchronized (lock) { d = terminateLocked(AuthState.REVOKED, "REVOKED", reason == null ? "Session revoked." : reason); }
        if (d != null) decisionFuture.complete(d);
    }

    public void markRejected(String code, String reason) {
        AdmissionDecision d;
        synchronized (lock) { d = terminateLocked(AuthState.REJECTED, code, reason); }
        if (d != null) decisionFuture.complete(d);
    }

    private AdmissionDecision terminateLocked(AuthState terminal, String code, String reason) {
        if (state.isTerminal()) return null;
        state = terminal;
        terminalReason = reason;
        cancelPendingLocked(null);
        return new AdmissionDecision(
                false, terminal, AuthSource.NONE, dualAvailable, null, code, reason,
                System.currentTimeMillis() - startedAtMs
        );
    }

    private void cancelPendingLocked(AuthSource keep) {
        for (Map.Entry<AuthSource, CompletableFuture<?>> e : pendingFutures.entrySet()) {
            if (e.getKey() != keep) {
                e.getValue().cancel(true);
            }
        }
        pendingFutures.clear();
    }

    private enum SourceStatus { WAITING, VERIFYING, VALID, INVALID }

    public record AdmissionDecision(
            boolean admitted,
            AuthState finalState,
            AuthSource source,
            boolean dualAvailable,
            VerifiedCredential credential,
            String code,
            String message,
            long latencyMs
    ) {}
}
