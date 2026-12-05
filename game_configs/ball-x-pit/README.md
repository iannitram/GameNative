# BALL x PIT

**Status: working-card** (2026-12-01)

| | |
|---|---|
| Steam app id | 2062430 (container `STEAM_2062430`) |
| Game | Unity 6000.0.62f1, 64-bit, IL2CPP, D3D11 (DRM-unpacked by GameNative on first launch) |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/BALLxPIT` (89 files including the unpacked and original exes, about 607 MB); was `/data/user/0/app.gamenat.sd/Steam/steamapps/common/BALLxPIT` |
| App | fork `app.gamenat.sd`, modernDebug build 5b988899c |
| Last verified | 2026-12-01, card: main menu 30-40 s after Play; the on-screen D-pad moves the menu selection. |

## Container settings

The full file is in [container.json](container.json). It runs on the container's defaults; nothing was changed.

| Setting | Value |
|---|---|
| Container variant | bionic |
| Wine | `proton-11.0-2-arm64ec-9` |
| Emulator | FEXCore `2611-gn-9`, preset INTERMEDIATE, WoW64 mode on |
| Box64 | 0.3.6 (unused under FEXCore) |
| Graphics driver | `wrapper-gamenative`, version System, Vulkan 1.3, present mode mailbox |
| DX wrapper | DXVK `2.6.1-gplasync`, async on, async cache on |
| Launch bionic Steam | OFF |
| Audio | PulseAudio |
| Win components | direct3d, directsound, vcrun2010, wmdecoder on; the rest off |
| Executable | `Balls.exe`, no args |
| Input | SDL controller API, shooter mode on |
| Env vars | the defaults, plus `ZINK_DEBUG=compact,deck_emu` and `VKD3D_SHADER_MODEL=6_0` from the default config |

## What it took

Nothing. First launch showed "Handling DRM..." (GameNative unpacks `Balls.exe`, keeping `Balls.exe.original.exe`), then booted.

## Results

| Run | Time to menu after Play | Notes |
|---|---|---|
| Internal, first launch | under 40 s | includes DRM unpack |
| Internal | about 30 s | Devolver splash at 20 s, logo at 25 s, menu at 30 s, 0 SIGSEGV/SIGILL |
| Card, `GameNative/` | 30-40 s | health notice at 20 s, menu between 30 and 40 s, D-pad input works, 0 SIGSEGV/SIGILL |

## Pitfalls

- On every launch a "Thank you for purchasing the Risen Ballbylon DLC" dialog sits over the menu until dismissed.
