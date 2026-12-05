# Neva

**Status: in-testing** (2026-12-02). Reaches the main menu from the card on its default config, but about one launch in seven sits on a black screen. Gameplay and input have not been checked by hand.

| | |
|---|---|
| Steam app id | 2420660 (container `STEAM_2420660`) |
| Game | Unity, 64-bit, Mono |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Neva` (about 21 GB) |
| App | fork `app.gamenat.sd` 1.4.1 (version code 28) |
| Last tested | 2026-12-02 |

## Container settings

The full file is in [container.json](container.json). Nothing was changed from the config the app applied (matched on GPU family, Mali-G615).

| Setting | Value |
|---|---|
| Wine | `proton-9.0-arm64ec` |
| Emulator | FEXCore `2611-gn-11`, preset INTERMEDIATE |
| DX wrapper | DXVK `async-1.10.3`, async on |
| Graphics driver | `wrapper-gamenative`, version System |
| Steam | bionic Steam off, real Steam off (ColdClient loader) |
| Executable | `Neva.exe` (launched as `A:/Neva.exe`) |

## Results

| Launch | Result |
|---|---|
| Library tile, first try | Black screen for 2 minutes. `Neva.exe` alive (1.7 GB resident, 92 threads), no CPU use, game window mapped. |
| Library tile, 2 more tries | Menu in under 90 s both times. |
| Deep link, 4 tries | Menu in under 60 to 90 s every time. |

The earlier session recorded by the app (224 s, 19 frames) was the same black screen.

## What was ruled out

The tile and the deep link launch the game the same way. The process command lines and the full environment of `Neva.exe` were compared between a failing tile launch and a working deep-link launch: identical apart from a session id. The app's launch log lines are the same too. The install location shown on the game page is correct.

So this is not a path problem. It is the intermittent black screen in KNOWN_ISSUES #12 (Unity 64-bit, Proton 9.0, DXVK async-1.10.3). Force-stop and launch again.

## Not tried

Proton `proton-11.0-2-arm64ec-9` (DREDGE's value, already installed). It fixed the always-black case in KNOWN_ISSUES #8, but whether it helps an intermittent one would take a few dozen launches to tell.
