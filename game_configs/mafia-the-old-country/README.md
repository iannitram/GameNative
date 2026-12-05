# Mafia: The Old Country

**Status: broken** (2026-12-02). The game has never booted on this tablet. It fails inside Denuvo's startup code, before D3D12 is loaded, so nothing about graphics or the Mali driver has been tested yet. Three separate causes are now identified (see "Why it happens"); a locally patched FEX fixes two of them and got one run through Denuvo, but the third makes every other run die.

| | |
|---|---|
| Steam app id | 1941540 (container `STEAM_1941540`) |
| Game | Unreal Engine 5, 64-bit, DX12 only, Denuvo Anti-Tamper (5 activations per 24 hours) |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Mafia The Old Country` (about 49 GB) |
| Executable | `MafiaTheOldCountry/Binaries/Win64/MafiaTheOldCountry.exe`, arg `-dx12` |
| App | fork `app.gamenat.sd` 1.4.1 (version code 28) |
| Last tested | 2026-12-02, about 45 launches |

## Where it breaks

The game process starts, loads `steam_api64.dll`, logs on to Steam, and then Denuvo's startup code runs. It never gets further. `d3d12.dll` and vkd3d are never loaded and no game window is created. What the user sees is a black screen with the on-screen controller, or the app dropping back to the library.

The sequence, from a Wine trace (`+steamclient,+thread,+process,+server`):

1. `SteamAPI_Init` succeeds: `CreateSteamPipe`, `ConnectToGlobalUser`, `SteamUtils::GetAppID`, `SteamUser::GetSteamID`.
2. Denuvo's anti-debug probes: `NtQueryInformationProcess` classes 7, 0x1f and 0x1e (debug port, debug flags, debug object), an attempt to open `\??\TitanHide`, then a `NtGetNextThread` loop that sets `ThreadHideFromDebugger` on each thread.
3. Denuvo opens `steam_api64.dll` from disk.
4. It starts a second thread, which repeats step 2.
5. Failure. How it fails depends on FEX's self-modifying-code (SMC) mode:

| FEX SMC mode | Result |
|---|---|
| Default (`mtrack`), Multiblock off (preset STABILITY) | Wine logs `handle_syscall_fault code=c0000005 ... info[0]=1 info[1]=0x15857919e`. A Wine system call tried to write its result to an address inside the game's own image (base `0x140000000`) and got an access violation. The game then raises `EXCEPTION_ACCESS_VIOLATION` at `MafiaTheOldCountry.exe+0x1483B3E0` about 10 times a second, each nested in the last, until the stack overflows and the process dies. |
| Default (`mtrack`), Multiblock on (presets INTERMEDIATE, COMPATIBILITY) | The process dies silently at step 4, about 4 seconds after it starts. Nothing is logged. |
| `FEX_SMCCHECKS=full` (preset DENUVO) | No faults. The main thread blocks forever at step 3 and the second thread is never created. All five threads sit in a futex wait, CPU idle, about 970 MB resident. Black screen until force-stopped. |
| `FEX_SMCCHECKS=none` | Same silent death as Multiblock on. |

The faulting instruction at `+0x1483B3E0` is `mov r9d,[r11]`, an ordinary read through a pointer that Denuvo's obfuscated code computed. It was read from a live process with lldb.

## Why it happens

Three separate problems, found in this order. The first two are in FEX and a local patch gets past them. The third is not fixed.

### 1. A system call can't write into a page FEX has write-protected (confirmed)

The call that faults is `NtProtectVirtualMemory`, identified by matching the fault's `pc` and `lr` to Wine's `ntdll.so` symbols (`NtProtectVirtualMemory+0x51c`). It writes its results (base, size, old protection) from the Unix side of the call. Denuvo keeps those variables inside its own code section.

FEX's default SMC tracking makes each page it has translated read-only, and it does that through Wine's own `NtProtectVirtualMemory`. A `+virtual` trace shows the game image as a patchwork of `rWx` and `r-x` pages and 5,487 protect calls in under two minutes. A write from the guest to such a page is caught and handled. A write from the Unix side of a system call is not: Wine returns `STATUS_ACCESS_VIOLATION` and Denuvo carries on with a bad value. That is the access-violation loop under preset STABILITY.

Evidence: [logs/ntprotect-syscall-fault.seh-trace.txt](logs/ntprotect-syscall-fault.seh-trace.txt). With the patch below there are no access violations at all.

This is the same class as these open FEX issues:

- [FEX #5874](https://github.com/FEX-Emu/FEX/issues/5874): under `mtrack`, a kernel write into a write-protected code page returns EFAULT instead of trapping. The fix in [PR #5876](https://github.com/FEX-Emu/FEX/pull/5876) was rejected; the maintainer said the win32 side is also not correct yet.
- FEX's ARM64EC module has a comment in `BTCpu64NotifyReadFile` saying a read into a FEX-protected region faults and needs coordination between Wine and FEX. Only `P5R.exe` (Persona 5 Royal) gets a hard-coded workaround, and only for `NtReadFile`.
- [FEX #6023](https://github.com/FEX-Emu/FEX/issues/6023): the SMC trap is visible to the guest through `NtQueryVirtualMemory`. Its author also reports a game stopping at start-up with `SMCChecks=full`.

### 2. FEX leaks a lock when that call faults (likely; the patch removes the hang)

FEX's `NotifyMemoryProtect` hook takes `ThreadCreationMutex` before the game's protect call and releases it in the "after" notification. When the call faults, Wine returns to the game through its system-call fault path and the "after" notification never comes. The lock stays held, and the next thing that needs it waits forever. That is the hang under preset DENUVO: the main thread parked in a futex wait in Wine's `ntdll.so`, and Denuvo's second thread never created.

Evidence: patch v2 holds no lock across the call. With it, preset DENUVO no longer hangs and the second thread starts, 3 runs out of 3.

### 3. Denuvo reads another thread's context and the process is killed (not fixed)

Denuvo's second thread is a watchdog. For each thread it sets `ThreadHideFromDebugger`, queries it, and then asks for its CPU context, which is how it checks the debug registers. Its thread handle has access `0x68` (query, set information, get context) and no suspend right.

The Wine server trace shows what follows: `suspend_thread` returns `ACCESS_DENIED`, `get_thread_context` goes ahead anyway against the running thread, the server sends it `SIGUSR1`, and then both threads are killed and the process ends. Nothing is logged by the game. This is the "silent death", and it is a race: the watchdog survived about ten of these in one run and died on the first in all the others.

FEX's only suspend-then-get-context code is in `ThreadTerm`, which checks for a terminate right the handle doesn't have, so this sequence comes from Wine's ARM64EC `NtGetContextThread` path. We have not read that Wine code. [FEX #2841](https://github.com/FEX-Emu/FEX/issues/2841), the Denuvo tracking issue, has a recent comment about a game needing x86 debug registers on ARM64EC, which FEX-2611 doesn't emulate.

Evidence: [logs/get-context-kill.server-trace.txt](logs/get-context-kill.server-trace.txt).

## What was tried

All launches were by deep link (`gamenative://run?appid=1941540&gamesource=STEAM`). "Hang" and "exit" refer to the table above.

| # | Change | Result |
|---|---|---|
| 1 | As found: Wine `proton-11.0-3-x86_64-1` (runs through Box64 0.3.6), bionic Steam on | Wine never boots: `run_wineboot failed to start wineboot`, app drops to the home screen. The app's crash fingerprint says Box64 `DYNAREC_MISSING`. |
| 2 | Wine `proton-11.0-1-arm64ec-1`, bionic Steam on, FEX INTERMEDIATE | Wine boots. Game exits about 4 s in (silent death). |
| 3 | Same, bionic Steam off (ColdClient loader) | `virtual_setup_exception stack overflow` inside the game exe. |
| 4 | Bionic Steam on, `VKD3D_SHADER_MODEL` 6_0 to 6_6 | No change. The game never reaches the renderer, so this is untested. |
| 5 | FEX preset DENUVO | Hang. |
| 6 | FEX COMPATIBILITY plus the four DENUVO flags as env vars | Hang. Rules out TSO as the cause. |
| 7 | "Launch real Steam" on | Same hang. No `steam.exe` started (see KNOWN_ISSUES #1). |
| 8 | `PROTON_NO_NTSYNC=1` (the one ProtonDB lead) | Hang. Wine was already using esync. |
| 9 | Wine `proton-10.0-4-arm64ec-1` | Hang. |
| 10 | FEXCore `2611-gn-7` instead of `2611-gn-11` | Hang. |
| 11 | Bionic Steam off with FEX DENUVO | Hang at the same point. |
| 12 | INTERMEDIATE plus one DENUVO flag at a time | `FEX_SMCCHECKS=full` gives the hang. `FEX_HIDEHYPERVISORBIT=1`, `FEX_SMALLTSCSCALE=1` and `FEX_VOLATILEMETADATA=1` each change nothing (exit). |
| 13 | FEX STABILITY | Access-violation loop, then death (16 faults logged). |
| 14 | STABILITY plus `FEX_HIDEHYPERVISORBIT=1` | Same loop, ran longer (657 faults) before dying. |
| 15 | STABILITY plus `FEX_SMCCHECKS=none` | Silent death. |
| 16 | Wine `proton-9.0-x86_64` (Box64) | Wine boots, then `"dxgi.dll" failed to initialize, aborting`. A different dead end; not pursued. |
| 17 | Stock upstream FEX 2605 (bundled in the app, no GameNative patches), preset STABILITY | Same access-violation loop (653 faults in 80 s), at a different address: `MafiaTheOldCountry.exe+0x10DC6460`. Confirmed the stock `libarm64ecfex.dll` was the one loaded. |
| 18 | Stock FEX 2605, preset DENUVO | Silent death after the second thread starts. No hang, unlike 2611-gn. |
| 19 | Upstream FEX main, `FEX-2611-149-gefe2bb7` (2026-12-02, the official `wine_dll_artifacts` CI build, DLLs only), preset STABILITY | Silent death after the second thread starts. No faults logged. Confirmed by checksum that the upstream `libarm64ecfex.dll` was loaded. |
| 20 | Upstream FEX main, preset DENUVO | Same silent death. No hang. |
| 21 | `+virtual,+seh` trace on 2611-gn-11, preset STABILITY | No fix intended. Showed FEX write-protecting translated pages one by one through `NtProtectVirtualMemory`. The trace is so slow that the fault was not reached in 110 s. |
| 22 | FEX 2611-gn-11 rebuilt locally with patch v1 (see "Patched FEX"), preset STABILITY | **Got through Denuvo once.** No access violations. Denuvo fetched the encrypted app ticket, did its online activation over HTTPS, and the engine started: DXVK environment probes, `winevulkan.dll` loaded. The process died about 3 s later when the watchdog reached a newly created thread (cause 3). [Trace](logs/patched-v1-run-that-passed-denuvo.trace.txt). |
| 23 | Same build and preset, second run | Died at the watchdog's first check (cause 3). |
| 24 | Patch v2, preset DENUVO, 3 runs | No hang any more; the second thread starts. All 3 died at the watchdog's first check. |
| 25 | Patch v2, preset STABILITY, 4 runs | All 4 died at the watchdog's first check. No access violations. |

The one earlier session that looked like it ran (15 minutes, recorded as 10 fps) drew 12 frames in total. It was the same hang.

## Research

Two web searches on 2026-12-02. Neither found a report of this game on GameNative, Winlator, GameHub, Windows on ARM or any Mali device.

About the game:

- Denuvo Anti-Tamper with a limit of five machine activations per 24 hours (PCGamingWiki, Steam page). Changing Wine version may count as a new machine, so keep relaunches down.
- Proton issue [#8959](https://github.com/ValveSoftware/Proton/issues/8959) logs the game running the privileged instructions SMSW and SGDT. FEX says it has handled these for Denuvo since FEX-2212 and claims full Denuvo support since [FEX-2501](https://fex-emu.com/FEX-2501/). That claim is about Linux x86 Wine, not ARM64EC.
- [ProtonDB](https://www.protondb.com/app/1941540) rates it gold on desktop Linux. One report needed `PROTON_NO_NTSYNC=1` (no effect here, #8).
- On a Mac (CrossOver with Rosetta) it exits on an illegal instruction after 13 seconds ([Bridgeplay #956](https://github.com/raymondchins/Bridgeplay/issues/956)). So this Denuvo build is hard on emulators in general.
- Minimum GPU is RX 5700 XT / RTX 2070, so hardware ray tracing is not required.
- Bannerlator's README says UE5 games refuse DX12 unless `VKD3D_SHADER_MODEL=6_6`, and that Mali DX12 is experimental. This is why #4 was left in place.

About Denuvo on FEX ARM64EC:

- The FEX issues listed under "Why it happens".
- GameNative's v0.7.0 notes say Persona 5 Royal, Metal Gear Solid V, Dragon Quest, Sonic Forces and Mortal Kombat 1 work, without saying whether through FEXCore or Box64.
- The DENUVO FEXCore preset came in [GameNative PR #492](https://github.com/utkarshdalal/GameNative/pull/492). It names no games it fixes.
- FEX's own notes say Denuvo "isn't guaranteed" and depends on the version.

Leads not tried:

- `FEX_JITFEATURES=enablex87fip`, new in FEX-2611 for anti-tamper (documented for SecuROM). A container env var, so cheap to test, but it doesn't address the system-call fault.
- The [tarikbc FEX patches](https://github.com/tarikbc/ageofempires-android/tree/main/patches/fex) 0004, 0006 and 0017, written for another anti-tamper. They need a FEXCore rebuild.

## Container settings as left

The full file is in [container.json](container.json). [container.as-found.json](container.as-found.json) is the container before any of this, and the same file is on the tablet as `.container.bak-claude` in the container's home folder.

| Setting | As found | As left |
|---|---|---|
| Wine | `proton-11.0-3-x86_64-1` | `proton-11.0-1-arm64ec-1` |
| FEX preset | INTERMEDIATE | DENUVO |
| Launch bionic Steam | on | on |
| `VKD3D_SHADER_MODEL` | 6_0 | 6_6 |

Everything else is unchanged: FEXCore `2611-gn-11`, DXVK 2.7.1, VKD3D 2.14.1 at feature level 12_1, `wrapper-gamenative` (System), faster external loading on.

"As left" is not a working config. It is the hang variant, chosen because it leaves the process alive for inspection.

## Patched FEX

GameNative's FEX is a 19-patch series over upstream `FEX-2611.1` ([GameNative/FEX](https://github.com/GameNative/FEX), tag `gn-11`). It builds locally in about 20 seconds with `llvm-mingw` 20261117, using the same CMake flags as the fork's CI.

Two experimental patches against that tree are in [patches/](patches/). Both change only `NotifyMemoryProtect` in `Source/Windows/ARM64EC/Module.cpp`, and only for `MafiaTheOldCountry.exe` (or when `FEX_EXP_UNPROTECT_ON_PROTECT=1`):

- **v1** copies the `P5R.exe` approach: before the game's protect call, lift FEX's write-protection from every tracked interval in the main image, and hold FEX's invalidation and thread-creation locks until the "after" notification. It still leaks those locks if the call faults.
- **v2** does the same untrap but holds no lock across the call, which also removes the lock leak (cause 2).

Neither is fit to ship. They invalidate all translated code in the image on every protect call the game makes, and the untrap is racy: another thread can get a page protected again before the system call writes to it.

The build tree is at `/home/deck/dev/_tools/fex-upstream/fex-gn-src` (v2 applied), with the toolchain, the fork's patch series and upstream main beside it (about 1.5 GB in all). To rebuild: put the toolchain's `bin` on `PATH` and run `cmake --build build_arm64ec`. The patched package was removed from the tablet afterwards.

## What would unblock it

- **Cause 3 first.** Nothing else matters until the watchdog's context read stops killing the process. The next step is to read the ARM64EC `NtGetContextThread` path in [GameNative/proton-wine](https://github.com/GameNative/proton-wine) and find why a context request against a thread that could not be suspended ends with both threads dead.
- **Causes 1 and 2 need a proper fix in FEX**, not the patches here: either Wine's system-call fault path asks the emulator to untrap the page and retries the write, or FEX stops write-protecting pages that hold both code and data. Cause 2 on its own is a small fix: don't hold a lock from the "before" notification to the "after" one.
- Upstream FEX main as of 2026-12-02 fixes none of this (#19, #20), so waiting for the next GameNative FEXCore is unlikely to be enough.
- **To report upstream:** cause 1 belongs on FEX #5874 (or a new issue linking #6023 and #2841), with the `NtProtectVirtualMemory` finding, the trace and the SMC-mode table. Cause 2 is a separate, small FEX issue. Cause 3 goes to GameNative's Wine fork or to FEX #2841, with the server trace.
- **After Denuvo**, the one run that got through reached `winevulkan` but never loaded `d3d12.dll`, so vkd3d on the Mali wrapper and UE5's shader model requirement are still untested.

## How this was diagnosed

- **Deep-link launch:** `adb shell 'am start -a android.intent.action.VIEW -d "gamenative://run?appid=1941540&gamesource=STEAM" app.gamenat.sd'`. The `gamesource` parameter is required.
- **Wine trace without the app's debug toggle:** container env vars are applied after the app's own `WINEDEBUG`, so adding `WINEDEBUG=+steamclient,+thread,+process,warn+seh,+loaddll,+pid,+timestamp` to the container's env vars overrides it. The log goes to `Android/data/app.gamenat.sd/files/wine_logs/wine_debug.log` only if Wine debug logging is on in Settings.
- **Finding the game process:** all Wine processes are named `wine`. Match on `/proc/<pid>/comm` (`MafiaTheOldCoun`) under `run-as app.gamenat.sd`.
- **Native debugger:** the fork build is debuggable, so the NDK's `lldb-server` runs under `run-as` and attaches to the game: copy it into the app's data folder, `./lldb-server gdbserver --attach <pid> 127.0.0.1:5039`, `adb forward tcp:5039 tcp:5039`, then `lldb.sh` from the NDK with `gdb-remote 5039`. `debuggerd` needs root and doesn't work.
- **Editing the container:** force-stop the app, pull `.container` with `run-as ... cat`, edit the JSON, and write it back. If `wineVersion` differs from `extraData.appliedWineVersion`, the app rebuilds the prefix on the next launch.

## Testing another FEX build

FEXCore packages live in `files/contents/FEXCore/<name>-<code>/` in the app's data: a `profile.json` (`versionName`, `versionCode`, and a `files` list mapping `system32/*.dll` to `${system32}/...`) plus the DLLs. A folder made by hand is picked up, and the container selects it with `fexcoreVersion` set to `<versionName>-<versionCode>`. The bundled stock builds are selected by number alone (`2605`).

Upstream publishes ARM64EC and WoW64 DLLs for every commit on main: `gh run download <run id> -R FEX-Emu/FEX -n wine_dll_artifacts`, from the "Wine DLL artifacts" workflow. The `.so` files in that artifact are for glibc and are optional; they were left out. The source for the tested commit is cloned at `/home/deck/dev/_tools/fex-upstream/FEX`, with the artifact beside it. The test package was removed from the tablet afterwards.
