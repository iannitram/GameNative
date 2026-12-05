# Crying Suns

**Status: working-card** (2026-12-01). Input not yet confirmed by hand; one internal launch hung (see Results).

| | |
|---|---|
| Steam app id | 873940 (container `STEAM_873940`) |
| Game | Unity, 64-bit, Mono, version 3.0.1 (`3.0.1.RC.NORMAL.WIN64.STEAM.304`) |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Crying Suns` (352 files, about 1.0 GB); was `/data/user/0/app.gamenat.sd/Steam/steamapps/common/Crying Suns` |
| App | fork `app.gamenat.sd`, modernDebug build 5b988899c |
| Last verified | 2026-12-01, card: main menu 30-40 s after Play (2 of 2 launches). |

## Container settings

The full file is in [container.json](container.json). It runs on the container's defaults; nothing was changed.

| Setting | Value |
|---|---|
| Container variant | bionic |
| Wine | `proton-9.0-arm64ec` |
| Emulator | FEXCore `2611-gn-9`, preset INTERMEDIATE, WoW64 mode on |
| Box64 | 0.3.6 (unused under FEXCore) |
| Graphics driver | `wrapper-gamenative`, version System, Vulkan 1.3, present mode mailbox, max device memory 4096 |
| DX wrapper | DXVK `async-1.10.3`, async on |
| Launch bionic Steam | OFF |
| Audio | PulseAudio |
| Win components | direct3d, directsound, vcrun2010, wmdecoder on; the rest off |
| Executable | `cs.exe`, no args |
| Input | SDL controller API, shooter mode on, touchscreen mode off |
| Env vars | the defaults only |

## What it took

Nothing yet. On the first launch the game showed a "Data processing" consent dialog (Humble/Alt Shift analytics). It was answered by a touch on the tablet, not by the agent, and hasn't appeared since.

## Results

| Run | Time to menu after Play | Notes |
|---|---|---|
| Internal, first launch | under 60 s | consent dialog at 40 s |
| Internal, launch 2 | never | Humble logo at 10 s, then black for over 2 minutes; `cs.exe` idle, no errors in logcat, no Player.log written |
| Internal, launch 3 | about 20 s | Humble logo at 10 s, menu at 20 s, 0 SIGSEGV/SIGILL |
| Card, launch 1 | 30-40 s | menu fading in at 30 s, full at 40 s |
| Card, launch 2 | about 30 s | 0 SIGSEGV/SIGILL |

## Pitfalls

- **Intermittent black screen** after the Humble logo (1 of 5 launches, internal). Force-stop and launch again.
- **Input:** the menu is mouse-driven. adb taps (with and without "Enable Mouse") didn't move the cursor, and a held on-screen A did nothing on the menu. Needs a hand check; touchscreen mode may suit it better.
