# PHASE 9 — ANDROID COMPATIBILITY REPORT

**Status:** `IMPLEMENTED_NOT_FULLY_VERIFIED` (code paths designed for Android Java launchers; **NO physical Android device test has been executed** in this headless Linux VM).

---

## 1. Compatibility Matrix (Code-Level vs. Real-Device)

| Area | PC (Windows / Linux) | Android Java Launchers (e.g., Pojav/Zalith/FoldCraft) | Verification Status |
| :--- | :--- | :--- | :--- |
| Java 21 Runtime & Pure-JVM Codec | Supported | Requires Java 21 runtime in launcher | `IMPLEMENTED_AND_TESTED` (JVM only) |
| Outbound TLS to Portal & Relay | Supported | Uses standard `java.net.http` / `SSLSocket` (TLS 1.2/1.3) | `IMPLEMENTED_NOT_FULLY_VERIFIED` |
| Guest Joining via Relay | Supported | Outbound-only TCP; no listening port required | `IMPLEMENTED_NOT_FULLY_VERIFIED` |
| Host Mode (Integrated Server + Relay) | Supported | Integrated server + loopback TCP proxy works conceptually, but mobile OS background kills & thermal/RAM throttling make long sessions unreliable | `IMPLEMENTED_NOT_FULLY_VERIFIED` (`PlatformSupport.hostingAdvisory` displays honest warning in UI) |
| App Pause / Resume / Reconnect | N/A | `WorldShareStateMachine` enforces bounded exponential backoff with jitter (max 5 retries) and cleans up resources on stop | `IMPLEMENTED_AND_TESTED` (unit tests only) |
| Memory / Battery Impact | Low | Bounded send queues (`64` chunks), non-blocking I/O, no polling bursts, 4096B max control frames | `IMPLEMENTED_NOT_FULLY_VERIFIED` |
| Touchscreen UI & Resizing | Mouse/KB | `WorldHostingScreen` uses dynamic `width/2` centering, concise pills (`Inv Party`, `Revoke All`, `Copy`, `Stop`), and readable contrast via `ThemeRegistry` | `IMPLEMENTED_NOT_FULLY_VERIFIED` |

---

## 2. Explicit Android Limitations & Honest Capability Reporting

- **Do NOT assume PC pass = Android pass.**
- Android background process limits can kill the integrated Minecraft server when the user switches apps or locks the screen. `WorldHostingScreen` shows `PlatformSupport.hostingAdvisory(Platform.ANDROID_JAVA)` honestly instead of promising uninterrupted mobile hosting.
- **Guest joining** is the recommended primary Android mode.
- **Real-device testing matrix (all currently `NOT VERIFIED`):**
  1. PC host ↔ Android guest (Wi-Fi & mobile data).
  2. Android host ↔ PC guest.
  3. Android host ↔ Android guest.
  4. Screen-off / app-switch recovery on Android 12–15.
