# Abyss Essentials — Cross-Network Android Test Report

**Date:** 2026-12-28 (UTC)  
**Target Android Launchers:** `Abhayni/AbyssLauncher` (ZalithLauncher 2 engine), PojavLauncher, ZalithLauncher forks  
**Overall Classification:** **`IMPLEMENTED` (Platform Guards) · Physical Android Gameplay: `BLOCKED` (`BLK-07`)**

## What Is Ready & Verified Locally
- **Pure-JVM / Zero-AWT Design:** `ScreenshotStore`, `AccountStore`, `AddressValidator`, `WorldInviteInbox`, `RelayConnectionProvider`, and `AbyssConnectionManager` contain zero `java.awt` / Swing / desktop-only calls.
- **`PlatformSupport` Detection:** `ConnectionManagerTest.platformSupportReportsAndroidCaveatsHonestly()` **PASSED**.
- **TLS Validation Enabled:** Never uses trust-all `X509TrustManager`; validates against JVM/Android system trust store.
- **Confirmed `Abhayni/AbyssLauncher` Manifest Capabilities:** Already declares `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, and `foregroundServiceType="specialUse"` services.
- **JAR Footprint:** Only **`240 KB`** (`abyss-essentials-1.21.4-0.1.0.jar`).

## Real Android Gameplay Matrix (Honest Status)
| Scenario | Status | Notes |
| --- | --- | --- |
| Windows PC Host → Android Guest (different networks) | **BLOCKED** | No physical Android device in VM (`BLK-07`) + relay undeployed (`BLK-03`). |
| Android Host → Windows PC Guest | **BLOCKED** | Not tested; Android background/Doze limits integrated server hosting. |
| Android Host → Android Guest | **BLOCKED** | Not tested on real devices. |
| Wi-Fi ↔ Mobile Data handoff / background-foreground recovery | **NOT_RUN** | Requires physical Android phone test. |
| Memory / battery / thermal telemetry | **NOT_RUN** | Requires physical Android phone test. |

## Required Physical Device Checklist (Before Claiming Android Support)
1. Install Fabric `1.21.4` + `abyss-essentials-1.21.4-0.1.0.jar` in `AbyssLauncher` / ZalithLauncher on Android (4G/5G mobile data).
2. Join Windows PC host's relayed world via 1-click invite (`Y` / button) with zero manual IP/port.
3. Verify movement/chat sync for 10+ minutes, background app for 30s & resume, switch Wi-Fi ↔ mobile data, verify memory delta and clean disconnect on host stop.
