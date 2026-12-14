# OXENFREE II: Lost Signals

**Status: working-card** (2026-12-05)

| | |
|---|---|
| Steam app id | 1574310 (container `STEAM_1574310`) |
| Game | Unity 2021.3.18f1, IL2CPP, 64-bit, D3D11 |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Oxenfree II Lost Signals` (about 4.7 GB) |
| App | fork `app.gamenat.sd` 1.4.1 (version code 28), installed 2026-12-01 |
| Last verified | 2026-12-05, card: splash video plays, main menu loads, gameplay works (checked by hand). |

## The one change

Add this line to `Oxenfree2_Data/boot.config` in the game folder:

```
video-allow-hw-acceleration=0
```

Nothing in the container needs changing. Without the line the game sits on a black screen forever (KNOWN_ISSUES #15).

The gamefix `STEAM_1574310` (`app/src/main/java/app/gamenative/gamefixes/STEAM_1574310.kt`) writes this line at launch. Until a build with that gamefix is installed, the line has to be added by hand, and a Steam "verify files" will remove it.

## Container settings

The full file is in [container.json](container.json). It is the config the app applied by itself (`configSource: known`); nothing was changed.

| Setting | Value |
|---|---|
| Container variant | bionic |
| Wine | `proton-9.0-arm64ec` |
| Emulator | FEXCore `2611-gn-13`, preset INTERMEDIATE, WoW64 mode on |
| Box64 | 0.3.6 (unused under FEXCore) |
| Graphics driver | `wrapper-gamenative`, version System, Vulkan 1.3, present mode mailbox |
| DX wrapper | DXVK `async-1.10.3`, async on |
| Steam | headless; real Steam and bionic Steam both off; exe unpacked by Steamless |
| Audio | PulseAudio |
| Win components | direct3d, directsound, vcrun2010, wmdecoder on; the rest off |
| Executable | `Oxenfree2.exe`, no args |
| Env vars | the defaults only |

## What it took

1. **Default config: black screen.** Unity's `Player.log` showed D3D11 up, Steam logged in, then "Splash screen playing." followed by `WindowsVideoMedia error 0x80004004 ... IMFSourceReader::WaitForSample` repeating. The game process stayed alive.
2. **Wine and DXVK versions made no difference.** Proton 10.0-4 and 11.0-2 (13) failed the same video earlier (`0xc00d36c4`, "Unsupported bytestream type"). Proton 11.0-3 crashed in `GameAssembly.dll` before the splash. DXVK 2.6.1-gplasync gave the same error as async-1.10.3.
3. **The Wine log named the cause.** `err:mfplat:output_sample Failed to initialize allocator, hr 0x80070057`, and with `DXVK_LOG_LEVEL=info`, `D3D11: Cannot create texture: Format: 103, Extent: 1920x1088x1` just before it. Format 103 is NV12.
4. **`video-allow-hw-acceleration=0` fixed it.** The string is in `UnityPlayer.dll`. With it in `boot.config` the splash played and the main menu loaded on the original container settings.

## Results

| Run | Result | Notes |
|---|---|---|
| Card, default config | never | black screen at the splash video |
| Card, Proton 10.0-4 / 11.0-2 (13) | never | splash video fails earlier |
| Card, Proton 11.0-3 | crash | access violation in `GameAssembly.dll` |
| Card, DXVK 2.6.1-gplasync | never | same NV12 error |
| Card, default config + boot.config line | main menu, gameplay | menu within about 100 s of Play (not timed more closely) |

Internal storage was not tested; the game was installed straight to the card.

## Pitfalls

- The "Disconnected from Steam" banner over the game is unrelated. It shows when the game is launched right after a cold app start.
- The log has `Amazon.DynamoDBv2.AmazonDynamoDBException` and `Curl error 60` lines from the game's analytics. They are harmless.
- Changing this container's Wine version and then back to `proton-9.0-arm64ec` stops it launching (KNOWN_ISSUES #16).
