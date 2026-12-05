# GameNative fork (`app.gamenat.sd`)

## Getting a game running, or fixing one that won't boot

Read [game_configs/README.md](game_configs/README.md) first. That folder is this fork's record of per-game work on the Galaxy Tab S12+:

- [game_configs/KNOWN_ISSUES.md](game_configs/KNOWN_ISSUES.md): symptoms, causes and fixes, searchable by error text. Search it for the error you see before changing settings. Its "Testing notes" say where the logs are and how to launch over adb.
- `game_configs/<game>/`: one folder per game with a `README.md` (status, what was tried, results) and the container's `container.json`.

When a game is tested, add or update its folder and its row in the README table. When a fix could apply to other games, add a KNOWN_ISSUES entry.

A fix the app should apply by itself goes in a gamefix class, `app/src/main/java/app/gamenative/gamefixes/<SOURCE>_<id>.kt`, registered in `GameFixesRegistry.kt`.

## Building

Java is not on PATH on the dev machine: `source ~/dev/gamenat-sd-notes/buildenv.sh` before running Gradle. Gamefix tests: `./gradlew :app:testModernDebugUnitTest --tests "app.gamenative.gamefixes.*"`.

Upstream and peer projects are listed in [PEERS.md](PEERS.md).
