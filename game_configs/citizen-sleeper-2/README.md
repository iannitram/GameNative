# Citizen Sleeper 2: Starward Vector

**Status: working-card** (2026-12-01)

| | |
|---|---|
| Steam app id | 2442460 (container `STEAM_2442460`) |
| Game | Unity 6000.3.5f2, 64-bit, Mono, D3D11, version 1.2.26 |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Citizen Sleeper 2 Starward Vector` (356 files, about 1.5 GB); was `/data/user/0/app.gamenat.sd/Steam/steamapps/common/Citizen Sleeper 2 Starward Vector` |
| App | fork `app.gamenat.sd`, modernDebug build 5b988899c |
| Last verified | 2026-12-01, card: title ("CLICK TO START") about 50 s after Play; a held on-screen A press opens the main menu. |

## Container settings

The full file is in [container.json](container.json). It runs on the container's defaults; nothing was changed.

| Setting | Value |
|---|---|
| Container variant | bionic |
| Wine | `proton-9.0-arm64ec` |
| Emulator | FEXCore `2611-gn-9`, preset INTERMEDIATE, WoW64 mode on |
| Box64 | 0.3.6 (unused under FEXCore) |
| Graphics driver | `wrapper-gamenative`, version System, Vulkan 1.3, present mode mailbox |
| DX wrapper | DXVK `1.12.0-sarek-0`, async off |
| Launch bionic Steam | OFF |
| Audio | PulseAudio |
| Win components | direct3d, directsound, vcrun2010, wmdecoder on; the rest off |
| Executable | `Citizen Sleeper 2.exe`, no args |
| Input | SDL controller API, shooter mode on |
| Env vars | the defaults only |

## What it took

Nothing. The first launch downloaded Proton 9.0 ARM64ec (about 1 minute) and showed "Handling DRM...", then booted.

## Results

| Run | Time to title after Play | Notes |
|---|---|---|
| Internal, first launch | under 90 s | includes the Proton 9.0 download |
| Internal | about 25 s | Unity/FMOD splash at 20 s, title at 25 s, 0 SIGSEGV/SIGILL |
| Card, `GameNative/` | about 50 s | Unity/FMOD splash at 45 s, title at 50 s, input works, 0 SIGSEGV/SIGILL |
| Card, right after a session | about 70 s | the launch first spent about 20 s uploading the previous session's cloud save (`Player.prefs`) |
