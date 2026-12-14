# DAVE THE DIVER

**Status: working-card** (2026-12-01). Boots to the title menu from the card in about 100 s. Input and gameplay checked by the owner, not by the agent.

| | |
|---|---|
| Steam app id | 1868140 (container `STEAM_1868140`) |
| Game | Unity 6000.0.83f1, 64-bit, Mono, D3D11, version 1.0.6.2144. Wrapped in SteamStub DRM, with its own file-integrity check |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Dave the Diver` (about 6.2 GB) |
| App | fork `app.gamenat.sd`, modernDebug build 5b988899c |
| Last verified | 2026-12-01, card: first loading graphic at about 50 s, title menu at about 100 s after Play. Internal storage not timed with this config. |

## Container settings

The full file is in [container.json](container.json). The settings that matter:

| Setting | Value |
|---|---|
| **Launch bionic Steam** | **ON** (changed from OFF) |
| **Launch real Steam** | **OFF** (changed from ON; `steamType` is then unused) |
| **FEXCore preset** | **INTERMEDIATE** (changed from PERFORMANCE) |
| **Faster loading from external storage** | **ON** (changed from OFF) |
| Wine | `proton-11.0-2-arm64ec-9` (changed from `proton-10.0-arm64ec-2`) |
| Emulator | FEXCore `2611-gn-9`, WoW64 mode on |
| DX wrapper | DXVK `async-1.10.3`, async on (changed from `1.11.1-sarek`) |
| Legacy DRM | OFF |
| Unpack files (Steamless) | OFF. The exe must be the original SteamStub exe. |
| Graphics driver | `wrapper-gamenative`, version System, Vulkan 1.3 |
| Executable | `DaveTheDiver.exe` |

## What it took

Full run-by-run list: [issue #11](https://github.com/iannitram/GameNative/issues/11).

1. **The default config can't work in the fork.** It uses GameNative's headless Steam host (`steamType: headless`). That host is proprietary and refuses the fork's package (`steamhost.log`: `FATAL: client environment invalid`).
2. **No Steam client: blocked by DRM.** With the emulated Steam API the SteamStub wrapper stops the game ("Application load error 3:0000065432"). With the wrapper stripped by Steamless, the game's own check reports "Game files are corrupted (1001)".
3. **Valve's Windows client (`steamType: light`): exit loop.** The client logs on and launches the game, but the exe exits with code 53 after about 3 s and Steam relaunches it forever. Same on Proton 10.0, 11.0-2 (9) and 11.0-3.
4. **Bionic Steam gets past SteamStub.** The native host logs on and serves the game, and Unity starts. With the PERFORMANCE FEX preset it then stalled on a black screen at `Begin MonoManager ReloadAssembly` (same with either DXVK, and with the DualSense plugin removed).
5. **FEXCore preset STABILITY fixed the stall.** PERFORMANCE turns off FEX's TSO (x86 memory-ordering) emulation; STABILITY turns all of it on and disables multiblock. With STABILITY the game loads its scripts and reaches the menu.

6. **INTERMEDIATE is enough.** It keeps scalar TSO on (the part that matters) and multiblock on. Boot time was about the same as STABILITY (235 s against 270 s), so the preset wasn't the slow part.
7. **The slow part was the card.** `Player.log` showed `Loaded All Assemblies, in 145.159 seconds`, and the main thread was stuck listing directories through Android's FUSE layer. Turning on "Faster loading from external storage" cut that step to 17 s and the whole boot to about 100 s.

Proton 11.0-2 (9) and DXVK async-1.10.3 were already set when the FEX preset was changed, so it isn't known whether they are needed. Each problem is written up in [KNOWN_ISSUES.md](../KNOWN_ISSUES.md) (issues 1 to 7).

## Results

| Run | Time to title after Play | Notes |
|---|---|---|
| Headless host (default) | never | `steamhost: failed setup` |
| Emulated Steam | never | SteamStub error, or "files are corrupted" when unpacked |
| Valve Windows client | never | exit code 53 loop |
| Bionic Steam, FEX PERFORMANCE | never | black screen at `Begin MonoManager ReloadAssembly` |
| Card, bionic Steam, FEX STABILITY | about 270 s | loading graphic at about 215 s; menu shows Continue/Load, so cloud saves arrived |
| Card, bionic Steam, FEX INTERMEDIATE | 237 s, 235 s | two runs; assemblies took 145 s |
| Card, bionic Steam, FEX INTERMEDIATE, faster external loading | about 100 s | loading graphic at 51 s, title at 101 s; assemblies took 17 s |
| Card, FEX COMPATIBILITY | not measured | both attempts hit the Steam logon failure |
| Internal | not timed with this config | |

## Pitfalls

- **Steam logon is intermittent** (about 1 launch in 3 logs `not logged on -- aborting`; the timed run above needed 3 tries). If the game doesn't come up, exit and launch again. See KNOWN_ISSUES.md issue 7.
- **"Pending Upload" dialog** can appear before launch after a session that didn't sync; "Play anyway" continues.
- **Don't unpack.** If `needsUnpacking`/Steamless runs, the exe is replaced and the game reports corrupted files. Restore `DaveTheDiver.exe` from `DaveTheDiver.exe.original.exe`.
