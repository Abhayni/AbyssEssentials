# Abyss Essentials — Phase 7 PC & Android QA Checklist

**Target:** Minecraft Fabric `1.21.4` | Java `21` | `abyss-essentials-1.21.4-0.1.0.jar`  
**Status:** **NOT YET EXECUTED ON LIVE HARDWARE.** All items below must be verified on real Windows PC and Android Java launcher devices before marking any release as production-ready.

---

## 1. Windows PC Verification Matrix (`1280×720` & `1920×1080`)

### A. Launch, Auth & Core Social
- [ ] Game boots cleanly with Fabric Loader `>=0.20.1`, Fabric API, and Java `21` (zero mixin failures in `latest.log`).
- [ ] Pause menu displays `Friends`, `World`, and `Studio` cleanly without overlapping vanilla buttons.
- [ ] Multiplayer screen shows `Accounts` and `Friend Worlds` buttons.
- [ ] Signed-out state: clicking `Studio` opens `CustomizationStudioScreen` offline with zero crashes; clicking `Friends`/`World` prompts politely.
- [ ] Signed-in state: `AbyssFriendsScreen` loads Friends, Requests, Party, Chat; search & DMs work; `AccountSwitcherScreen` restores boot session cleanly (zero `PortalSession.read()` disk lag while idle).
- [ ] `NotificationService` HUD toast renders cleanly via `HudLayerRegistrationCallback` (no overlap with subtitles/hotbar).

### B. 3D Cosmetics, Pets, Emotes & Studio
- [ ] `CustomizationStudioScreen` renders `PreviewViewport3D` clipped cleanly inside its scissor box on both `1280×720` and resized narrow window (`640×480`).
- [ ] Dragging viewport orbits yaw/pitch (clamped `±45°`), scrolling zooms (`0.6x–2.0x`), `Anim:` cycles `IDLE → WALK → RUN → FLY → SIT → SLEEP → DANCE`, `Reset Cam` restores default view.
- [ ] All 6 built-in themes apply immediately across **Studio**, **Cosmetics**, **Friends**, **World Host**, **Screenshots**, and **Account Switcher** with legible text contrast.
- [ ] Equipping cosmetics (wings, halo, horns, crown, mask, backpack) renders properly on player model in 3rd-person (`F5`) with flapping/rotating animations.
- [ ] Shoulder pet and floating follower pet spawn, follow smoothly, transition states (`IDLE/WALK/RUN/FLY/SIT/SLEEP/DANCE`), and disappear cleanly when dismissed.
- [ ] Pressing Quick Emote (`B`) plays particle burst + starts emote, enforces `1.5s` cooldown, and cancels on hurt/movement.
- [ ] Saving/loading/deleting outfit loadouts in **Loadouts** tab persists across restarts (`config/abyss-essentials-loadouts.json`).
- [ ] Switching servers / disconnecting clears remote cosmetics, pets, emotes, and GPU resources (no leaks over 5+ world joins).

### C. Screenshot Manager & World Hosting
- [ ] `ScreenshotManagerScreen` displays 3×2 paginated thumbnails, preview mode, favorite star, rename, copy path, open file/folder, and 2-click delete; closing disposes GPU textures cleanly.
- [ ] `WorldHostingScreen` opens local LAN world, steps max players (`2–16`), toggles Pause/Resume Joins, validates Free Tunnel addresses, and cleans up on disconnect.
- [ ] Relay hosting & 1-click friend invites work when backend is deployed (`wss://` / TLS hostname verification active).

---

## 2. Android Java Launcher Matrix (PojavLauncher / Zalith / MojoLauncher)

> Test at least **one device per tier**: Low-End (`3–4 GB RAM`), Mid-Range (`6 GB RAM`), High-End (`8+ GB RAM`), across available renderers (**GL4ES**, **ANGLE**, **Zink**, **MobileGlues**).

### A. Renderer & Visual Stability
- [ ] No OpenGL crashes, black/corrupted textures, or missing geometry under `BALANCED` (auto-selected on Android) and `LOW_END`.
- [ ] `PreviewViewport3D` scissor clipping and depth ordering render cleanly without flickering over UI buttons.
- [ ] Alpha-blended textures/emissive tints render without white boxes or driver artifacts.
- [ ] `ScreenshotManagerScreen` handles large PNGs safely without OOM (IHDR pre-decode guard active).

### B. Performance & Memory Soak Test (15 Minutes)
- [ ] Record average FPS and 1% low FPS in idle world, moving with wings + pet, and with multiple players visible:
  - **Low-End (`LOW_END`):** target stable playable FPS, max `2` pets, reduced particles, `15 FPS` studio cap.
  - **Mid-Range (`BALANCED`):** target stable FPS, max `6` pets, `30 FPS` studio cap.
  - **High-End (`HIGH`):** target `60 FPS`, max `16` pets, `60 FPS` studio cap.
- [ ] Heap / native RAM remains bounded over 15 min with repeated opening/closing of Studio and Screenshot Manager (no continuous growth).
- [ ] No thermal throttling freeze or GC stutter spikes during animation updates.

### C. Touchscreen UI & Network Resilience
- [ ] Enable `Touch Friendly UI` in Studio `Perf` tab: tabs and pills resize to `>= 24` scaled height and remain comfortably tappable.
- [ ] Compact mobile aspect ratio switches Studio to stacked vertical layout without clipped text or off-screen buttons.
- [ ] Wi-Fi ↔ 4G/5G handoff triggers clean reconnect (no stuck socket / no game freeze).
- [ ] Offline play (airplane mode): player still sees own cosmetics, pets, themes, loadouts, and screenshots with zero crashes or spammy error popups.

---

## 3. Multiplayer Visual Sync (`abyss_sync_v1`) Live QA *(Once Sync Backend Is Deployed)*
- [ ] Configure `syncEndpoint` (`wss://...`) in `config/abyss-essentials.json`.
- [ ] Two clients on a **vanilla** server see each other's cosmetics, pets, and synchronized emote start phase (zero custom plugin-channel kicks).
- [ ] Two clients on an **Abyss-hosted** world sync cleanly under the same `worldScopeHash`.
- [ ] Switching visibility to `FRIENDS_ONLY` hides visuals from non-friends; `SELF_ONLY` hides from all others; blocked users never exchange visuals.
- [ ] Turning off `Show Other Pets` / `Show Other Particles` hides remote pets/particles immediately.
- [ ] Verify bandwidth stays `< 0.5 KB/s` idle steady state with `16` peers.
