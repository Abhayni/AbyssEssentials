# Abyss Essentials — Cross-Network PC Test Report

**Date:** 2026-12-28 (UTC)  
**Environment:** Headless Ubuntu 24.04 Linux VM (no GPU / no Windows PCs / single NAT network)  
**Overall Classification:** **`LOCALLY_TESTED` (Multi-Client TCP Relay) · Real Cross-Network Windows Gameplay: `BLOCKED` (`BLK-03`, `BLK-07`)**

## Executed Local Multi-Client Evidence
- **`ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary()`:** **PASSED** (real Java host + multiple Java guests forwarding TCP streams through compiled Go `/tmp/abyss-relay` binary).
- **`backend-world-share` → Go relay integration test:** **PASSED** (real HTTP backend minting signed tokens → Go relay forwarding → backend `/kick` dropping single guest socket → `/stop` clearing session count to `0`).
- **Address/Security Tests:** `28/28` `AddressValidatorTest` PASS, `9/9` `WorldInviteInboxTest` PASS, `3/3` `PortalApiAndStateTest` PASS.

## Real Cross-Network Windows Matrix (Honest Status)
| Scenario | Status | Why / Requirement |
| --- | --- | --- |
| Windows PC Host → Windows PC Guest (different Wi-Fi) | **BLOCKED** | Requires public relay (`BLK-03`/`BLK-04`) + 2 Windows devices (`BLK-07`). |
| Windows PC Host → Windows PC Guest (broadband ↔ mobile hotspot) | **BLOCKED** | Requires public relay + 2 independent networks. |
| No manual IP / port / tunnel / Playit / Tailscale | **IMPLEMENTED** | Automatic relay flow coded in `AbyssConnectionManager` + `RelayConnectionProvider`. |
| Disconnect, reconnect, host shutdown revokes guest | **LOCALLY_TESTED** | Verified in Go & Node & Java tests; live MC 1.21.4 movement sync NOT RUN. |

## Manual Verification Procedure (Run Once `BLK-01`–`BLK-05` Live)
1. Sign into two verified friend accounts (`Alice`, `Bob`) on two separate Windows PCs (PC1 home broadband, PC2 mobile hotspot).
2. PC1: Open singleplayer world (`1.21.4`) → press `H` → **Host World** (Relay mode, no IP entry) → **Invite Friends** → select Bob.
3. PC2: Verify invite toast popup appears → press `Y` (**Join Game**) with zero manual IP/port/tunnel input.
4. Measure & record: connection time, in-game ping (RTT), movement/chunk sync, Bob disconnect & rejoin, PC1 kick Bob, PC1 close world (confirm Bob disconnects & invite revoked).
