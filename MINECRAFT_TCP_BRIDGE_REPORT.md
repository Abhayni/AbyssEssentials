# Abyss Essentials — Minecraft TCP Bridge Report

**Date:** 2026-12-28 (UTC)  
**Class:** [MinecraftTcpBridge.java](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/MinecraftTcpBridge.java)

## Design
- **Guest side:** Binds strictly to loopback `127.0.0.1:0` (ephemeral port, backlog `1`), passes `127.0.0.1:<port>` to Minecraft's `ConnectScreen` unmodified.
- **Host side:** Connects strictly to loopback `127.0.0.1:<lanPort>` (integrated singleplayer LAN server).
- **Stream Fidelity:** `BRIDGE_CHUNK_BYTES = 1100`, `setTcpNoDelay(true)`, exact byte ordering preserved, zero duplicate/dropped bytes, zero Minecraft protocol mutation.
- **Half-Close & Cleanup:** Local EOF calls `transport.closeSend()` (`FIN`); remote `FIN` calls `sock.shutdownOutput()`. `close()` closes sockets, transport, and shuts down the 2-thread daemon executor cleanly.
- **Test Verification:** `P2PNetworkingTest.minecraftTcpBridgePreservesExact128KiBStreamOverEncryptedUdp()` streams **128 KiB of random bytes** `TCP Client → Guest Bridge → AES-256-GCM UDP → Host Bridge → Echo TCP Server → back` and asserts **exact SHA-256 digest match**.
