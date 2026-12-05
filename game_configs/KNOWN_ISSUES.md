# Known issues

Problems hit while getting games running in this fork (`app.gamenat.sd`) on the Galaxy Tab S12+ (Mali-G1-Ultra, Android 17), and what got past each one. Search this file for the error text or symptom you see.

Each entry has: the symptoms as they appear, the engines and components involved, why we think it happens, and the fix. "Confidence" says how well the cause is established: **confirmed** (changing that one thing fixed it, or the logs show it directly), **likely** (fits the evidence, not isolated), or **unknown**.

| # | Short name | Fix in one line |
|---|---|---|
| [1](#1-steam-could-not-start-the-game-headless-steam-host-refuses-the-fork) | "Steam could not start the game" | Use bionic Steam instead of real Steam |
| [2](#2-steamstub-drm-errors-with-no-steam-client) | SteamStub errors without a Steam client | Use bionic Steam; keep the original exe |
| [3](#3-game-files-are-corrupted-1001-after-unpacking) | "Game files are corrupted (1001)" | Restore the original exe; don't unpack |
| [4](#4-exit-code-53-relaunch-loop-with-valves-windows-steam-client) | Exit code 53 loop under Valve's Windows client | Use bionic Steam |
| [5](#5-black-screen-at-begin-monomanager-reloadassembly-fex-performance-preset) | Black screen at "Begin MonoManager ReloadAssembly" | FEX preset INTERMEDIATE (not PERFORMANCE) |
| [6](#6-very-slow-boot-from-the-card-minutes-in-loaded-all-assemblies) | Minutes-long boot from the card | Turn on "Faster loading from external storage" |
| [7](#7-bionic-steam-not-logged-on----aborting) | Bionic Steam "not logged on -- aborting" | Exit and launch again |
| [8](#8-black-screen-on-a-games-default-config-unity-idle) | Black screen on default config, Unity idle | Proton 11.0-2 (9) + DXVK async-1.10.3 |
| [9](#9-found-no-drivers-with-graphics-wrapper-20261127) | "Found no drivers" | Fixed in the fork build (ElfNeededPatcher) |
| [10](#10-no-gamepad-or-on-screen-controller-input) | No controller input | Fixed in the fork build (EVSHIM_BASE_PATH) |
| [11](#11-slow-or-hanging-boot-from-androiddata-on-the-card) | Slow boot from `Android/data` on the card | Install under the card's top-level `GameNative/` |
| [12](#12-intermittent-black-screen-after-the-publisher-logo) | Intermittent black screen after the logo | Relaunch |
| [13](#13-denuvo-game-dies-or-hangs-before-any-window-fex-arm64ec) | Denuvo game dies or hangs before any window | None yet |
| [14](#14-x86_64-proton-builds-dont-boot) | x86_64 Proton builds don't boot | Use an arm64ec Proton build |
| [15](#15-unity-game-stuck-on-a-black-screen-at-a-video-nv12-textures-on-mali) | Unity game black at a video (splash, cutscene) | `video-allow-hw-acceleration=0` in the game's `boot.config` |
| [16](#16-no-base-prefix-after-switching-back-to-the-bundled-proton-9) | Won't launch after switching back to Proton 9 | Re-create the `opt/proton-9.0-arm64ec` link |

---

## 1. "Steam could not start the game" (headless Steam host refuses the fork)

**Symptoms**
- Dialog about 10 s after Play: "Steam could not start the game. Try again, or turn on Steam Offline Mode in this game's settings."
- logcat: `onSteamHostFailed`, `Game launch error: ... (steamhost: failed setup)`.
- `drive_c/Program Files (x86)/Steam/steamhost.log` ends with `FATAL: client environment invalid`.
- Turning on Steam Offline Mode doesn't help.

**Engines / components:** any game whose config has "Launch real Steam" on with `steamType: headless` (the default for real Steam). GameNative's `steamhost32.exe` / `steamhost64.exe`.

**Why we think it happens (likely):** the headless host is a closed GameNative program that checks which app it is running inside. `steamhost32.exe` contains the store package name `app.gamenative` in encoded form, and the fork is `app.gamenat.sd`, so the host quits before it logs on. It works in the store app. Its licence forbids modifying it, so the fork doesn't touch it.

**Fix:** in the container, turn "Launch real Steam" off and "Launch bionic Steam" on. See DAVE THE DIVER.

**Seen in:** DAVE THE DIVER. Issue [#11](https://github.com/iannitram/GameNative/issues/11).

## 2. SteamStub DRM errors with no Steam client

**Symptoms** (with real Steam and bionic Steam both off)
- Windows dialog titled "Steam Error": `Application load error 3:0000065432`.
- Or: black screen, the game exe exits silently and only the launcher processes remain.

**Engines / components:** any engine. Games whose exe is wrapped in Steam's SteamStub DRM. GameNative's emulated Steam API.

**Why we think it happens (confirmed):** SteamStub needs a real Steam client to unlock the exe. The emulated Steam API can't answer it.

**Fix:** use bionic Steam (issue 1's fix). For games without their own integrity check, GameNative's Steamless unpacking (`needsUnpacking`) also works: BALL x PIT runs that way on its default config. If unpacking leads to issue 3, don't unpack.

**Seen in:** DAVE THE DIVER.

## 3. "Game files are corrupted (1001)" after unpacking

**Symptoms**
- Small Windows dialog: "Game files are corrupted. Please reinstall from Steam.(1001)".
- The game folder holds `<Game>.exe.original.exe` and `<Game>.exe.unpacked.exe`, and `<Game>.exe` is the smaller unpacked size.

**Engines / components:** games with their own anti-tamper check on top of SteamStub (DAVE THE DIVER, Unity). GameNative's Steamless step.

**Why we think it happens (confirmed):** Steamless strips SteamStub from the exe, and the game's own check notices the exe has changed. It happens with emulated Steam and with a real Steam client.

**Fix:** copy `<Game>.exe.original.exe` back over `<Game>.exe`, set `needsUnpacking` off, and run with bionic Steam. With real Steam or bionic Steam on, GameNative restores the original exe itself at launch.

**Seen in:** DAVE THE DIVER.

## 4. Exit code 53 relaunch loop with Valve's Windows Steam client

**Symptoms**
- Two small Steam windows alternate forever: "Preparing to launch <game>" and "Synchronizing Steam Cloud".
- `Steam/logs/content_log.txt`: `Game <appid> no longer tracking PID ..., exit code 53`, repeating every few seconds.
- Wine debug log: the game exe loads `gameoverlayrenderer64.dll`, loads and unloads `steamclient64.dll` twice, then ends. No Unity `Player.log` is written.

**Engines / components:** SteamStub games with "Launch real Steam" on and `steamType` set to `normal`, `light` or `ultralight` (Valve's Windows `steam.exe` under Wine).

**Why we think it happens (unknown):** Valve's client itself runs and logs on in the fork, but SteamStub's handshake with it fails under Wine. It is the same on Proton 10.0, 11.0-2 (9) and 11.0-3, so it isn't the Proton version. The bundled Windows client is an older build (1751405894); not tested whether that matters.

**Fix:** use bionic Steam instead.

**Seen in:** DAVE THE DIVER.

## 5. Black screen at "Begin MonoManager ReloadAssembly" (FEX PERFORMANCE preset)

**Symptoms**
- Black screen with the on-screen controls showing. No loop, no error dialog.
- The game exe stays alive with `UnityCrashHandler64.exe` attached, using almost no CPU; all its threads are waiting.
- `Player.log` (under `AppData/LocalLow/<publisher>/<game>/`) stops at the line `Begin MonoManager ReloadAssembly`.

**Engines / components:** Unity with the Mono backend. FEXCore. Container setting "FEXCore preset" = PERFORMANCE.

**Why we think it happens (confirmed for the preset, likely for the mechanism):** the PERFORMANCE preset sets `FEX_TSOENABLED=0`, which stops FEX from emulating x86 memory ordering. FEX's own option text says turning it off is "highly likely to break any multithreaded application", and FEX's notes say Unity games are likely to crash without it. Mono's threads then deadlock while loading the game's scripts.

**Fix:** set the FEXCore preset to INTERMEDIATE (TSO on, vector and memcpy TSO off, multiblock on). STABILITY also works but is slower. Don't use PERFORMANCE for Unity Mono games.

**Seen in:** DAVE THE DIVER (its community config sets PERFORMANCE).

## 6. Very slow boot from the card (minutes in "Loaded All Assemblies")

**Symptoms**
- Black screen for minutes before the first loading graphic, but the game does eventually boot.
- `Player.log`: `- Loaded All Assemblies, in 145.159 seconds` (normal is seconds).
- The game process uses very little CPU and reads very little data during the wait. Its main thread sits in the `getdents64` system call, waiting in `__fuse_simple_request`.

**Engines / components:** seen with Unity Mono (many script assemblies). Any game on the microSD card. Wine's file lookups, Android's FUSE storage layer.

**Why we think it happens (confirmed):** Wine looks up Windows file names case-insensitively by listing whole directories. On the card every listing goes through Android's FUSE layer, which is slow, and Mono probes a lot of paths per assembly.

**Fix:** in the container, turn on "Faster loading from external storage" (`fasterExternalLoading`). It preloads a path shim for games on `/storage/<card>`. DAVE THE DIVER went from about 235 s to about 100 s to the title, and assembly loading from 145 s to 17 s. The setting's own text warns it may cause issues in some games.

**Seen in:** DAVE THE DIVER. Not yet tried on the other card games, which are also slower from the card than from internal.

## 7. Bionic Steam "not logged on -- aborting"

**Symptoms**
- With bionic Steam on, the game never comes up (black screen), or the game tries to restart itself through Steam.
- logcat: `SteamHost: pipe=1 user=1` then `SteamHost: not logged on -- aborting` about 1 s later. A good run shows `SteamHost: logged on` then `prepared appid=...; serving SteamClientService IPC`.
- Wine debug log may end with `Forwarding "steam://run/<appid>//" to native steam failed`.
- Happens in roughly 1 launch in 3.

**Engines / components:** any game using bionic Steam. GameNative's `libsteambootstrap.so`.

**Why we think it happens (likely):** the shim picks its connection type at random on each attempt. UDP works; WebSockets (TLS) fail every time with "unable to load trusted SSL root certificates", because the shim looks for `cacert.pem` under the store app's folder (`/data/data/app.gamenative/...`), which the fork can't use. Two bad picks in a row and it gives up. The app launches the game anyway. The shim is closed-source, so the fork doesn't modify it.

**Fix:** exit the game (Quick Menu > Exit) and launch again until it logs on. A retry in the app's open code (`SteamBootstrap.prepareApp`) would make this automatic; not written yet.

**Seen in:** DAVE THE DIVER, A Short Hike (when bionic Steam is on).

## 8. Black screen on a game's default config, Unity idle

**Symptoms**
- Black screen with on-screen controls; the game window is mapped and the process is alive but idle.
- `Player.log` shows Direct3D 11 initialised on `Wrapper(Mali-G1-Ultra MC12)` and the first objects loading, then nothing.

**Engines / components:** Unity (32-bit, D3D11). Proton 11.0-1, DXVK `1.12.0-sarek`, bionic Steam on.

**Why we think it happens (unknown):** three things were changed together, so the cause isn't isolated. It is not bionic Steam alone: the game boots with bionic Steam on once the other two are changed.

**Fix:** Proton `proton-11.0-2-arm64ec-9` and DXVK `async-1.10.3` (DREDGE's values).

**Seen in:** A Short Hike.

## 9. "Found no drivers" with graphics wrapper 20261127

**Symptoms**
- Game fails to start rendering. logcat: `Found no drivers`, `Failed loading library`.

**Engines / components:** all games using the `wrapper-gamenative` graphics driver (archive 20261127) on this tablet.

**Why we think it happens (confirmed):** the wrapper's `libadrenotools.so` and `libhook_impl.so` declare an unneeded dependency on `libandroid.so`. That pulls in the container's OpenSSL 3 `libcrypto.so`, which breaks the Vulkan loader.

**Fix:** in the fork build since 5b988899c: `ElfNeededPatcher` renames that dependency when the driver is extracted. Nothing to set per game.

**Seen in:** DREDGE.

## 10. No gamepad or on-screen controller input

**Symptoms**
- The game reaches its menu, but neither a gamepad nor the on-screen controls do anything. logcat mentions "missing shm".

**Engines / components:** all games in the fork before build fd88d6a19.

**Why we think it happens (confirmed):** `libevshim` loaded before `EVSHIM_BASE_PATH` was set, so it looked in the store app's folder.

**Fix:** in the fork build: `EVSHIM_BASE_PATH` is set in `PluviaApp.onCreate`. Nothing to set per game.

**Seen in:** DREDGE.

## 11. Slow or hanging boot from `Android/data` on the card

**Symptoms**
- From the card, boot takes far longer than from internal storage or seems to hang (93 s to never, against 44 s internal for DREDGE).
- The game's Location shows `/storage/<card>/Android/data/app.gamenat.sd/files/...`.

**Engines / components:** any game installed to the card's `Android/data` folder.

**Why we think it happens (likely):** that folder is the slow path through Android's storage layer on this tablet.

**Fix:** grant All files access and turn on "Write to external storage", so games install to the card's top-level `GameNative/` folder. Move existing games with Storage Manager. See also issue 6.

**Seen in:** DREDGE.

## 12. Intermittent black screen after the publisher logo

**Symptoms**
- The publisher logo shows at about 10 s, then a black screen for minutes. The game process is idle, no errors in logcat, no `Player.log`.
- 1 launch in 5.

**Engines / components:** Unity (64-bit, Mono). Proton 9.0, DXVK async-1.10.3.

**Why we think it happens (unknown).**

**Fix:** force-stop and launch again.

**Seen in:** Crying Suns (internal storage). Neva (card): 1 launch in 7, process alive with 92 threads and no CPU use; the failing and working launches had identical command lines and environments.

## 13. Denuvo game dies or hangs before any window (FEX ARM64EC)

**Symptoms**
- Black screen with the on-screen controller, or the app drops back to the library a few seconds after Play. No error dialog.
- The Wine log shows `steam_api64.dll` and `steamclient64.dll` loading, then nothing. `d3d12.dll` is never loaded.
- With FEX preset STABILITY: `handle_syscall_fault code=c0000005` with `info[1]` inside the game's image, then repeated `EXCEPTION_ACCESS_VIOLATION` at one address in the game exe, then a stack overflow.
- With FEX preset DENUVO (`FEX_SMCCHECKS=full`): the process stays alive with every thread in a futex wait and no CPU use.
- With FEX presets INTERMEDIATE or COMPATIBILITY: the process dies silently about 4 s in.

**Engines / components:** Denuvo Anti-Tamper. FEXCore `2611-gn-7` to `2611-gn-11` stock upstream FEX 2605 and upstream main at `FEX-2611-149` (2026-12-02), Proton 10 and 11 arm64ec. Independent of Steam mode (bionic or ColdClient), ntsync, TSO and the other FEX DENUVO flags.

**Why it happens:** three separate causes; details and evidence are in Mafia: The Old Country's README.
1. (confirmed) `NtProtectVirtualMemory` writes its results from the Unix side of the call into Denuvo's own code section. FEX's default SMC tracking has made that page read-only, so the write fails and the call returns an access violation. Same class as the open FEX issues [#5874](https://github.com/FEX-Emu/FEX/issues/5874) and [#6023](https://github.com/FEX-Emu/FEX/issues/6023); upstream only works around it for Persona 5 Royal and `NtReadFile`.
2. (likely) When that call faults, FEX's `NotifyMemoryProtect` never gets its "after" notification and keeps `ThreadCreationMutex` locked. This is the hang.
3. (not fixed) Denuvo's watchdog thread asks for another thread's CPU context with a handle that has no suspend right. Wine goes ahead against the running thread and the process is killed. This is the silent death, and it is a race.

**Fix:** none yet. A locally patched FEX removes causes 1 and 2 and got one run through Denuvo; cause 3 still kills the rest. Upstream FEX main (2026-12-02) fixes none of them.

**Seen in:** Mafia: The Old Country.

## 14. x86_64 Proton builds don't boot

**Symptoms**
- `proton-11.0-3-x86_64-1`: the app drops to the home screen. Wine log: `run_wineboot failed to start wineboot`, `Application could not be started`. The run record's crash fingerprint says Box64 `DYNAREC_MISSING`.
- `proton-9.0-x86_64`: Wine boots, then `"dxgi.dll" failed to initialize, aborting`.

**Engines / components:** x86_64 Wine builds, which run through Box64 0.3.6 whatever the container's emulator setting says.

**Why we think it happens (unknown).** Not investigated.

**Fix:** set the container's Wine version to an arm64ec build.

**Seen in:** Mafia: The Old Country.

## 15. Unity game stuck on a black screen at a video (NV12 textures on Mali)

**Symptoms**
- Black screen with the game process alive, at the point where the game plays a video: a splash or logo video at boot, or a cutscene later.
- Unity `Player.log`: `WindowsVideoMedia error 0x80004004 while reading ...` with `Context: IMFSourceReader::WaitForSample in StepAllStreams`, repeating. The track list shows `Video Track [...], type: H264`.
- Wine log: `err:mfplat:output_sample Failed to initialize allocator, hr 0x80070057.` and `err:mfplat:transform_ProcessOutput Failed to output sample, hr 0x80070057.`
- With `DXVK_LOG_LEVEL=info` in the container's env vars, the Wine log also has `err:   D3D11: Cannot create texture:` / `Format:  103` just before those lines.
- On Proton 10 and 11 the same video fails earlier instead: `WindowsVideoMedia error 0xc00d36c4`, `Error details: Unsupported bytestream type.` Not investigated; the fix below was only tested on Proton 9.

**Engines / components:** Unity on D3D11 (seen on 2021.3) playing video through Media Foundation. DXVK (async-1.10.3 and 2.6.1-gplasync both), `wrapper-gamenative` on the Mali-G1-Ultra. Independent of the Wine version, FEX settings and Steam mode.

**Why we think it happens (confirmed):** Unity gives the H.264 decoder its D3D11 device so frames are decoded into GPU textures. Those textures are NV12 (DXGI format 103), and DXVK can't create NV12 textures on this GPU, so every frame fails and the video never ends. Not checked whether the Mali driver or the wrapper is what lacks the format.

**Fix:** add `video-allow-hw-acceleration=0` to `<Game>_Data/boot.config`. Unity then decodes into system memory. For a permanent fix add a gamefix for the game (a `KeyedIniFileFix` on `boot.config`; see `STEAM_1574310.kt`). A Steam "verify files" restores `boot.config` and removes a hand-added line.

Other engines that decode video into D3D11 textures will hit the same NV12 error and need their own way of turning hardware decode off. Issue 8's black screens were not checked for this error.

**Seen in:** OXENFREE II: Lost Signals.

## 16. "No base prefix" after switching back to the bundled Proton 9

**Symptoms**
- After changing a container's Wine version away from `proton-9.0-arm64ec` and back, Play shows a black screen and no Wine process starts.
- logcat: `BasePrefix: Wine content for proton-9.0-arm64ec is missing at .../files/imagefs/opt/proton-9.0-arm64ec`, then `IllegalStateException: No base prefix for proton-9.0-arm64ec, cannot switch thin container`.

**Engines / components:** the app's Wine-version switch for thin (overlay) containers. Seen when the version was changed by editing the `.container` file; not tested through the settings screen.

**Why we think it happens (likely):** launching on another Proton build removes the `files/imagefs/opt/proton-9.0-arm64ec` link, and the switch back looks for Wine there before anything re-creates it. The files themselves are still in `files/imagefs_shared/proton/proton-9.0-arm64ec`.

**Fix:** re-create the link, then launch:
```bash
adb shell "run-as app.gamenat.sd ln -s /data/user/0/app.gamenat.sd/files/imagefs_shared/proton/proton-9.0-arm64ec files/imagefs/opt/proton-9.0-arm64ec"
```

**Seen in:** OXENFREE II: Lost Signals.

---

## Testing notes

- **adb taps on the on-screen controller** often don't register. A 250 ms held press does: `adb shell input swipe X Y X Y 250`.
- **Where to look:** Unity's `Player.log` is at `<prefix>/drive_c/users/xuser/AppData/LocalLow/<publisher>/<game>/`. Steam client logs are at `<prefix>/drive_c/Program Files (x86)/Steam/logs/`. The Wine debug log (Settings > Debug) is written to `Android/data/app.gamenat.sd/files/wine_logs/wine_debug.log`.
- **What a stuck process is waiting on:** `run-as app.gamenat.sd cat /proc/<pid>/wchan` and `/proc/<pid>/syscall` (this is how issue 6 was found).
- **Launch by deep link:** `adb shell 'am start -a android.intent.action.VIEW -d "gamenative://run?appid=<id>&gamesource=STEAM" app.gamenat.sd'`. Without `gamesource` the app ignores it.
- **Wine trace per container:** a `WINEDEBUG=...` entry in the container's env vars overrides the app's own value. Wine debug logging must still be on in Settings for the log file to be written.
- **Native debugger:** the fork build is debuggable, so the NDK's `lldb-server` runs under `run-as app.gamenat.sd` and can attach to a game process. See Mafia: The Old Country.
- **DXVK errors:** add `DXVK_LOG_LEVEL=info` to the container's env vars and DXVK's messages go to the Wine debug log (this is how issue 15 was found).
- **Launch by intent:** `adb shell am start -a app.gamenative.LAUNCH_GAME --ei app_id <id> -n app.gamenat.sd/app.gamenative.MainActivity`. Its `container_config` extra does not change the Wine version or the DXVK version; edit the `.container` file for those.
