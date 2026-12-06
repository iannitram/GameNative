# game_configs

Configs for games that work, or are being tested, in this fork (`app.gamenat.sd`) on the Galaxy Tab S12+ (SM-X840, Mali-G1-Ultra, Android 17). Each game gets its own folder.

## Games

Times are from tapping Play to the title or main menu (warm app, not the first launch).

| Game | Status | Internal | Card | Config changes |
|---|---|---|---|---|
| [DREDGE](dredge/README.md) | working-card | about 44 s | about 75 s | several (see its README) |
| [A Short Hike](a-short-hike/README.md) | working-card | about 25 s | about 60 s | DREDGE's Proton, DXVK and Box64, bionic Steam off |
| [BALL x PIT](ball-x-pit/README.md) | working-card | about 30 s | 30-40 s | none |
| [Citizen Sleeper 2](citizen-sleeper-2/README.md) | working-card | about 25 s | about 50 s | none |
| [Crying Suns](crying-suns/README.md) | working-card (input not hand-checked) | about 20 s | 30-40 s | none; one internal launch hung |
| [DAVE THE DIVER](dave-the-diver/README.md) | working-card | not timed | about 100 s | bionic Steam on, real Steam off, FEX preset INTERMEDIATE, faster external loading on, Proton 11.0-2 (9), DXVK async-1.10.3 |
| [Mafia: The Old Country](mafia-the-old-country/README.md) | in-testing | not tested | title ~195 s (crashes at ~60% shader compile) | Denuvo (3 causes) & UE 5.4.4 Mali DX12 (2 causes) cleared locally (`proton-11.0-3-arm64ec-1`, FEX `2611-gnp-3`, `libvk_mali_ssbo_align.so`, VKD3D `3.1-gnp-1`); blocked by Android `vm.max_map_count = 65530` + logo/title flickering (see its README & [#14](https://github.com/iannitram/GameNative/issues/14)) |
| [Neva](neva/README.md) | in-testing | not tested | 60-90 s | none; about 1 launch in 7 is a black screen (KNOWN_ISSUES #12) |
| [OXENFREE II: Lost Signals](oxenfree-2/README.md) | working-card | not tested | under 100 s | none in the container; one line in the game's `boot.config` (KNOWN_ISSUES #15) |

Problems and their fixes are catalogued in [KNOWN_ISSUES.md](KNOWN_ISSUES.md). Add an entry there whenever a game needs a fix that could apply to others.

## Layout

```
game_configs/
  <game>/
    README.md        status, app build, container settings, what it took, results
    container.json   the container's .container file as pulled from the device (session data removed)
  KNOWN_ISSUES.md    symptoms, causes and fixes, searchable by error text
```

## Status values

- **working-card:** boots and plays from the microSD card. This is the end goal.
- **working-internal:** boots and plays from internal storage; the card hasn't been tested yet.
- **in-testing:** being configured; not confirmed working.
- **broken:** doesn't work yet. Its README says what was tried.

## Workflow for a new game

1. Install it to internal storage.
2. Configure the container until the game reaches its menu and input works. Record each change in the game's README.
3. Pull the container file:
   ```bash
   adb shell "run-as app.gamenat.sd cat files/imagefs/home/xuser-<CONTAINER_ID>/.container"
   ```
   Save it as `container.json` without the `sessionMetadata` block.
4. Move the game to the card with Storage Manager > "Move to external". The install root must be `/storage/<card>/GameNative`, not `Android/data/...` (see DREDGE).
5. Launch it from the card and check that it still works. Note the time to menu for both internal and card.
6. Set the status.

## App-wide prerequisites (all games)

These are set up once, for every game:

- **Build:** fork build `feat/sd-direct-path-v1.4.1` at 5b988899c or later. It includes the evshim input fix (#2) and the wrapper 20261127 patcher (#4).
- **All files access:** granted (`MANAGE_EXTERNAL_STORAGE`).
- **Write to external storage:** ON. The install root must be the card's top-level `GameNative/` folder.
- **Debug logs:** Wine and Box86/64 debug logs OFF unless a game is being debugged.
- **Real Steam:** the default "Launch real Steam" mode (headless host) fails in this fork (`steamhost: failed setup`). For games that need a Steam client (SteamStub DRM), turn it off and turn on "Launch bionic Steam" instead; see DAVE THE DIVER.
- **No store app:** the Play Store GameNative (`app.gamenative`) must NOT be installed alongside. When it opens, it takes over the card's `GameNative/` folder, and its Storage Manager can act on the fork's files.
