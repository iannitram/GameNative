# A Short Hike

**Status: working-card** (2026-12-01)

| | |
|---|---|
| Steam app id | 1055540 (container `STEAM_1055540`) |
| Game | Unity 2021.3.27f1, 32-bit, D3D11 |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/A Short Hike` (232 files, about 317 MB); was `/data/user/0/app.gamenat.sd/Steam/steamapps/common/A Short Hike` |
| App | fork `app.gamenat.sd`, modernDebug build 5b988899c |
| Last verified | 2026-12-01, card: title screen about 60 s after Play; a held on-screen A press opens the main menu. |

## Container settings

The full file is in [container.json](container.json). The settings that matter:

| Setting | Value |
|---|---|
| Container variant | bionic |
| Wine | `proton-11.0-2-arm64ec-9` (changed from `proton-11.0-1-arm64ec-1`) |
| Emulator | FEXCore `2611-gn-9`, preset INTERMEDIATE, WoW64 mode on |
| Box64 | 0.4.2 (unused under FEXCore) |
| Graphics driver | `wrapper-gamenative`, version System, Vulkan 1.3, present mode mailbox |
| DX wrapper | DXVK `async-1.10.3`, async on (changed from `1.12.0-sarek-0`, async off) |
| Launch bionic Steam | OFF (changed from ON) |
| Audio | PulseAudio |
| Win components | direct3d, directsound, vcrun2010, wmdecoder on; the rest off |
| Executable | `AShortHike.exe`, no args |
| Env vars | the defaults only |

## What it took

1. **First launch** downloaded Proton 11.0-1 ARM64ec, steamclient-dlls and the bionic Steam client (about 4 minutes in all).
2. **Default config: black screen.** With the container's defaults (Proton 11.0-1, DXVK 1.12.0-sarek, bionic Steam on), the game window mapped and Unity's `Player.log` showed D3D11 up on `Wrapper(Mali-G1-Ultra MC12)` and the first scene loading, but the screen stayed black and the game process sat idle for over 3 minutes.
3. **DREDGE's stack fixed it.** Switching Wine, DXVK and Box64 to DREDGE's values and turning bionic Steam off brought up the title screen. These were changed together, so it isn't known which one was the fix.

## Results

| Run | Time to title after Play | Notes |
|---|---|---|
| Internal, default config | never | black screen, game idle |
| Internal, DREDGE stack | about 25 s | studio splash at 15-20 s, title at 25 s, 0 SIGSEGV/SIGILL |
| Card, `GameNative/` | about 60 s | studio splash at 40 s, title at 60 s, input works, 0 SIGSEGV/SIGILL |

## Pitfalls

- adb `input tap` on the on-screen A button didn't register; a 250 ms held press (`input swipe x y x y 250`) did. Real touches work.
