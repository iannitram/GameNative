# DREDGE

**Status: working-card** (2026-12-01)

| | |
|---|---|
| Steam app id | 1562430 (container `STEAM_1562430`) |
| Game | Unity, 32-bit, Mono, version 1.5.3 (build 2879) |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/DREDGE` (401 files, about 799 MB) |
| App | fork `app.gamenat.sd`, modernDebug build 5b988899c |
| Last verified | 2026-12-01: menu about 75 s after Play, no crashes. The owner checked on-screen controls and gamepad by hand. |

## Container settings

The full file is in [container.json](container.json). The settings that matter:

| Setting | Value |
|---|---|
| Container variant | bionic |
| Wine | `proton-11.0-2-arm64ec-9` |
| Emulator (32 and 64 bit) | FEXCore `2611-gn-9`, preset INTERMEDIATE, WoW64 mode on |
| Box64 | 0.4.2, COMPATIBILITY (unused under FEXCore) |
| Graphics driver | `wrapper-gamenative` (archive 20261127), version System, Vulkan 1.3, present mode mailbox |
| DX wrapper | DXVK `async-1.10.3`, async on |
| Renderer | Vulkan, X11, renderer present mode fifo |
| Audio | PulseAudio |
| Win components | direct3d, directsound, vcrun2010, wmdecoder on; the rest off |
| Executable | `DREDGE.exe`, no args |
| Input | SDL controller API, shooter mode on |
| Faster loading from external storage | OFF |
| Env vars | the defaults only (see container.json). No debug vars. |

## What it took

Steps are in order. The numbers refer to the investigation log in `gamenat-sd-notes/test-log.md`.

1. **Install folder.** This was the cause of the slow loads. From `Android/data/app.gamenat.sd/files/...` on the card, boot crawled or seemed to hang. From the card's top-level `GameNative/` folder it boots in about 70 s (#73, #78, #79). Turning on "Write to external storage" with All files access granted makes the fork use `GameNative/`.
2. **Package-path patch.** Prebuilt libraries had `/data/data/app.gamenative` paths compiled in, so the fork patches them for its own package (`PackagePathPatcher`, commit b9f76e817).
3. **Graphics wrapper 20261127.** As shipped, it fails on this tablet with "Found no drivers". Its `libadrenotools.so` and `libhook_impl.so` declare an unneeded dependency on `libandroid.so`, and through that the imagefs OpenSSL 3 `libcrypto.so` gets loaded and breaks the Vulkan loader. The fork's `ElfNeededPatcher` renames that dependency to `libdl.so` when it extracts the driver (#7, test #87, #88). It used to need a manual archive swap; that is no longer needed.
4. **Input.** No controller input at first. libevshim loaded before `EVSHIM_BASE_PATH` was set, so it looked in the store app's folder. The fork now sets it in `PluviaApp.onCreate` (#3). The owner confirmed on-screen and gamepad input (#86, #89, #94).
5. **Clean-up.** The debug env vars used during the investigation were removed (`VK_LOADER_DEBUG`, `DXVK_LOG_LEVEL`, `DXVK_LOG_PATH`, `WRAPPER_DEBUG`), and Wine and Box64 debug logs were turned off (#91).

## Results

| Run | Menu after Play | Notes |
|---|---|---|
| Internal storage (fork, older build) | about 44 s | in-game 29-38 fps (#7-#11) |
| Card, `Android/data/...` | 93 s to never | the slow path, avoid it |
| Card, `GameNative/` (older builds) | about 70-71 s | menu 56-60 fps (#79, #88) |
| Card, `GameNative/` (5b988899c, clean) | about 75 s | debug logs off (#92) |

## Pitfalls

- **Driver check:** with debug vars off, the `Using "Wrapper(...)"` driver line doesn't print. To check driver loading, look for the absence of "Found no drivers" and "Failed loading library" in logcat instead.
- **Moving to the card:** Storage Manager's "Move to external" refuses to merge into an existing destination folder (#39). Drive `A:` in the container is re-bound at every launch, so a stale path saved in `.container` is harmless.
- **Raw mount:** the fork's direct raw-mount path (`/mnt/media_rw/<uuid>`) is refused at runtime on this tablet, so reads go through `/storage/<uuid>` (#5, #19). It is fast enough from `GameNative/`.
