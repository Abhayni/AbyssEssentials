# Abyss Essentials — Android Integration Assessment & Plan

**Target Companion Repository:** `Abhayni/AbyssLauncher` (separate repo; **not** attached to this workspace)  
**Mod Compatibility Status:** Code-ready outbound TLS/TCP architecture; **not physically tested on Android**.

## 1. What Works in the Fabric Mod Today
- [`PlatformSupport.java`](../mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/PlatformSupport.java) detects Android Java runtimes (`ANDROID_ROOT`, `ANDROID_DATA`, `dalvik`, `art`, `android` vendor/spec) and returns `Platform.ANDROID_JAVA`.
- `PlatformSupport.supportsBackgroundHosting(ANDROID_JAVA)` returns `false` honestly.
- `WorldHostingScreen` displays the honest advisory: *"Android Java: keep app in foreground; OS battery limits may pause hosting when switching networks or sleeping."*
- Zero extra Android permissions, silent app installs, or root requirements are requested by the mod.

## 2. What Must Be Implemented Inside `Abhayni/AbyssLauncher` (Android App)
1. **Guest Mode (Priority 1 — Reliable):**
   - Outbound TLS sockets on `:25570` + local `127.0.0.1:<ephemeral>` loopback proxy work on Android Java 21 without special permissions.
   - Verify `INTERNET` permission and TLS CA trust store compatibility in Pojav/compatible launchers.
2. **Host Mode Foreground Service (Priority 2 — Required for Reliable Hosting):**
   - Add a `ForegroundService` (`foregroundServiceType="dataSync"` or `"connectedDevice"`) started **only** when the player explicitly confirms `Host World`, showing a persistent notification (`Hosting Abyss World — Tap to stop`).
   - Acquire a partial wake lock / Wi-Fi lock only while actively hosting; release immediately on `Stop` or world close.
3. **Network Handoff Hook (`ConnectivityManager.NetworkCallback`):**
   - On `onAvailable` / `onLost` (Wi-Fi ↔ mobile data switch), expose a local signal/property or intent that triggers `WorldHostingHelper.attemptHostRelayRecovery(...)` immediately instead of waiting for the 15s polling cycle.
4. **Battery Optimization Guidance (No Silent Bypass):**
   - Show an informational prompt linking to system battery settings **only** if a host experiences OS-killed sessions. Never request unnecessary background permissions.

## 3. Verification Checklist (Requires Physical Android Device)
- [ ] Windows host → Android guest on same Wi-Fi
- [ ] Windows host → Android guest on mobile data (via deployed Abyss Relay)
- [ ] Android host (screen ON) → Windows guest
- [ ] Android host (screen OFF for 60s) with foreground service active
- [ ] Android Wi-Fi → mobile data switch recovery during active session
