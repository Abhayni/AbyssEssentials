# Abyss Essentials — P2P Library Evaluation Report

**Date:** 2026-12-28 (UTC)  
**Target Requirements:** Windows PC + Android ARM64 Java launchers · Java `21` · Fabric `1.21.4` · No AWT · Zero native-loading crashes · Small JAR size · Clean license · Active security posture.

---

## 1. Candidate Comparison (Verified Live Data — Dec 2026)

| Option | Latest Version | License | Android ARM64 | Java 21 / Fabric | Native Deps | Size / Transitive Risk | Security Notes | Verdict |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **`org.jitsi:ice4j`** | `3.2-33-g1f5aa35` | Apache-2.0 | Pure Java (yes) | Yes | None (uses JNA optional) | Heavy transitive deps (`guava 31.0.1`, `kotlin-stdlib`, `jitsi-utils`) | **Reported transitive CVEs** (`CVE-2026-102554`, `CVE-2023-2976`, `CVE-2022-24329`, etc.); no built-in encrypted stream layer | **Deferred** (heavy + CVEs) |
| **`tech.kwik:kwik`** (QUIC) | `0.12.5` (Dec 5, 2026) | LGPL-3.0 | Pure Java (yes) | Yes | None | ~1–2 MB; LGPL-3.0 compatible with GPL-3.0 | **0 direct advisories**; TLS 1.3 + reliable ordered UDP streams built in. **Still needs separate ICE/STUN hole-punching** | **Best future optional adapter** behind `ReliableStreamTransport` |
| **`dev.onvoid.webrtc:webrtc-java`** | Desktop-focused | Apache-2.0 | **NO verified Android ARM64 Maven artifact** | Desktop only | Heavy libwebrtc JNI binaries | Tens of MB per platform | Native library maintenance overhead | **Rejected** (breaks Android ARM64) |
| **Pure-Java 21 Abyss P2P Stack** (`com.abysslauncher.essentials.p2p`) | Built-in | GPL-3.0-or-later | **Yes (100% pure JVM)** | **Yes (native)** | **ZERO** | **~30 KB** added to mod JAR | Zero external CVEs; standard JDK `AES/GCM/NoPadding` + `HmacSHA256` | **SELECTED (Primary)** |
| **Existing Go TLS Relay** (`relay-server/`) | Built-in (`go1.24.3`) | GPL-3.0-or-later | Client is pure Java | Yes | Zero in mod | `6.1 MB` server binary | TLS 1.2+, single-use HMAC `jti`, private admin split | **KEPT (Automatic Fallback)** |

## 2. Final Architectural Choice
1. **Primary (Implemented Now):** Pure-Java 21 `com.abysslauncher.essentials.p2p` (RFC 5389 STUN + ICE-lite + mutual HMAC-SHA256 identity + HKDF-SHA256 + `AES-256-GCM` reliable ordered UDP transport + `MinecraftTcpBridge`).
2. **Fallback (Preserved):** Existing `RelayConnectionProvider` → Go TLS TCP mux relay (`relay-server/`).
3. **Future Optional Upgrade:** `tech.kwik:kwik` `0.12.5` can drop in directly behind the `ReliableStreamTransport` interface if QUIC congestion control (BBR/CUBIC) is later needed for high-loss mobile links.
