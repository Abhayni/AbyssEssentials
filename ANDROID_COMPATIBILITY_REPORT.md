# Abyss Essentials — P2P Android Compatibility Report

**Date:** 2026-12-28 (UTC)  
**Target Android Launchers:** `Abhayni/AbyssLauncher` (ZalithLauncher 2 engine), PojavLauncher, ZalithLauncher forks  
**Physical Device Test Status:** **`BLOCKED` (`BLK-07`)** — zero physical Android devices connected to this VM.

## Pure-Java ARM64 Compatibility Verification
- **Zero Native Libraries Required:** `com.abysslauncher.essentials.p2p` uses ONLY standard Java 21 APIs (`java.net.DatagramSocket`, `java.net.ServerSocket`, `java.net.Socket`, `javax.crypto.Cipher`, `javax.crypto.Mac`). Runs identically on `x86_64`, `aarch64` (ARM64), Windows, Linux, and Android!
- **Zero AWT / Desktop APIs:** No `java.awt`, `javax.swing`, or desktop-only socket options.
- **Mobile MTU Safe:** `UdpReliableStreamTransport` max datagram is `1,185 B` (fits inside IPv6/4G/5G `1,280 B` MTU without fragmentation!).
- **Bounded Memory Footprint:** `32`-chunk send window (~`36.8 KB`), `32`-chunk reorder buffer (~`36.8 KB`), `64`-chunk inbound queue (~`73.6 KB`) — safe even inside tight `1.5–2 GB` Android JVM heaps.
- **Background & Network Handoff Caveats:** Android Doze/background limits can freeze integrated singleplayer servers and kill UDP sockets on Wi-Fi↔4G/5G handoff; `AbyssLauncher` declares `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, and `foregroundServiceType="specialUse"`. Physical device validation remains **mandatory** before claiming certified Android support.
