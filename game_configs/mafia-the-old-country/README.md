# Mafia: The Old Country

**Status: boots to title screen & shader compilation; blocked at ~60% shader compile (`vm.max_map_count = 65530`) + logo/title flickering** (updated 2026-12-06; tracked in [iannitram/GameNative#14](https://github.com/iannitram/GameNative/issues/14)).

All **3 Denuvo ARM64EC startup blockers** and both **UE 5.4.4 Mali DX12 startup blockers** (`minStorageBufferOffsetAlignment = 64 > 16` and `TiledResourcesTier` forced on `FL >= 12_0`) are now **solved locally on the Galaxy Tab S12+**. The game reliably passes Denuvo (~4 s reusing the cached activation token), renders the **2K / Hangar 13 burning logos**, reaches **"MAFIA: THE OLD COUNTRY — PRESS ANY BUTTON"**, and enters **"GENERATING SHADERS" (`14,845` PSOs)**.

We have not yet reached the Main Menu or tested in-game framerate because of **two remaining blockers** detailed below.

| | |
|---|---|
| Steam app id | 1941540 (container `STEAM_1941540`) |
| Game | Unreal Engine 5.4.4 (`5.4.4-1312267+++Nero+manoh`), 64-bit Shipping, DX12-only, Denuvo Anti-Tamper (5 activations / 24h) |
| Install path | `/storage/0015-1044/GameNative/Steam/steamapps/common/Mafia The Old Country` (~49 GB) |
| Executable | `MafiaTheOldCountry/Binaries/Win64/MafiaTheOldCountry.exe` |
| Device / App | Galaxy Tab S12+ (`SM-X840`, MediaTek `MT6993` / Dimensity 9500, ARM `Mali-G1-Ultra MC12` `r54p1`, 12 GB RAM, Android 17 / SDK 37, non-root), fork `app.gamenat.sd` 1.4.1 |
| Last tested | 2026-12-06 (21 live test runs on S12+; **1 / 5** Denuvo activations used & cached on `proton-11.0-3-arm64ec-1`) |

---

## Where we're stuck (2026-12-06)

### Blocker 1 — Crash at ~60% of `GENERATING SHADERS` (~9,000 / 14,845): **confirmed `vm.max_map_count = 65530`, NOT physical RAM OOM**

- **Symptoms:** Every run that reaches `GENERATING SHADERS` (Tests 14, 17, 18, 21) compiles steadily to ~60% (~9,000–9,322 / 14,845 PSOs), then exits cleanly to the Android launcher (no `CrashReportClient.exe`) with:
  ```text
  err:virtual:try_map_free_area mmap() error Out of memory, range 0x704aea0000-0x704b6a0000, unix_prot 0x3.
  ... (repeats across dozens of free virtual address ranges down to 0xb77c0000)
  err:virtual:allocate_virtual_memory out of memory for allocation, base 0x0 size 00800000
  mmap failed: Out of memory
  ```
- **Live `/proc/<pid>/maps` proof (Test 21, `PID=29010`, `Name: GameThread`):**
  - Snapshot 1: **`VmRSS = 4.95 GB`** (**>6.7 GB physical RAM still free** on the 12 GB tablet), `Threads = 94`, **`VMAs = 55,183`** (out of Android's stock `vm.max_map_count = 65530`):
    - **`40,021` anonymous VMAs (`0`)** — **73% of all VMAs!**
    - **`10,969` `/dev/mali0` VMAs** (Mali Vulkan pipeline/memory mappings)
    - **`1,699` `[anon:scudo:secondary]`**
    - `524` `compat]`, `157` `[anon:.bss]`, `94` `stack]`
  - Snapshot 2 (+22 s): **`VMAs = 56,559`**
  - +40 s: Hit `65,530` VMAs → kernel `mmap()` returned `ENOMEM` across all free VA ranges → process died.
- **Root cause:** Exact same Android `vm.max_map_count = 65530` ceiling documented in `utkarshdalal/GameNative` PR #2525 (Phantom Blade Zero, UE5 DX12, died at 65,531 VMAs with 10.9 GB RAM free). That PR relied on an OEM root-privileged `pservice` present only on Odin/Retroid handhelds (not non-root Samsung tablets).
- **Why cached shaders alone didn't bypass it:** `vkd3d-proton.cache` *does* persist and merge across launches (259 MB saved in `MafiaTheOldCountry/Binaries/Win64/vkd3d-proton.cache.write`), **but** UE5's `GENERATING SHADERS` loop still instantiates all 14,845 PSOs in one startup pass (`CreateGraphicsPipelineState` / `CreateComputePipelineState`), accumulating >65,530 live VMAs.
- **Key clue from Test 21:** Even with `VK_EXT_graphics_pipeline_library,VK_KHR_pipeline_library` disabled, `/dev/mali0` was only `10,969` VMAs while **anonymous VMAs (`0`) were `40,021`**. Identifying *what* creates those 40k anonymous VMAs is the #1 non-root breakthrough path.

### Blocker 2 — Whole-frame / Logo & Title Screen Flickering

- **Symptoms:** Observed live on the tablet across Tests 14, 15, 17, and 18: all developer/publisher logos (2K, Hangar 13) and the `"MAFIA: THE OLD COUNTRY — PRESS ANY BUTTON"` title screen flicker rapidly (screenshots catch clean rendered frames alternating with solid black frames).
- **Ruled out so far:** `displayRendererMode="vulkan"` vs `"gl"`, `presentMode=mailbox` vs `fifo`, `syncFrame=0` vs `1` (`MESA_VK_WSI_DEBUG=forcesync`), `linear`, `disablePresentWait=1`, `VKD3D_DISABLE_EXTENSIONS=VK_KHR_present_id,VK_KHR_present_wait`, `WRAPPER_AHB_OWNERSHIP_RELEASE=1`, and `VKD3D_CONFIG=single_queue`.
- **Related log observations:**
  - `vkd3d-proton` logs `Required WaveSize range [32, 32]` (and `[64, 64]`, `[128, 128]`, `[8, 8]`, `[4, 4]`), `but supported range is [16, 16]` on several compute PSOs (Mali-G1-Ultra fixed subgroup size = 16).
  - Spoofing `Radeon RX 6800/6800 XT / 6900 XT` loads `amd_fidelityfx_upscaler_dx12.dll` (FSR3) and `amdxc64.dll`.
  - Samsung's LTPO display HAL bounces `24 Hz <-> 120 Hz` in logcat (`PowerHalWrapper: updateFps()`).

---

## Solved blockers (5/5 cleared on S12+)

### A. Denuvo on FEX + Wine ARM64EC (3 causes — all solved locally)

1. **Cause 1 — Syscall writes to SMC-trapped `SEC_IMAGE` PE pages (`NtProtectVirtualMemory` fault, confirmed):**
   - `NtProtectVirtualMemory` writes out-parameters from the Unix side into Denuvo's RWX PE section, which FEX `mtrack` write-protected. `GameNative/proton-wine`'s `emulated_code_write.patch` checks `is_view_valloc(view)` (`MEM_PRIVATE`) and skips `VPROT_IMAGE` (`SEC_IMAGE`).
   - **Local fix:** `FEX_EXP_UNPROTECT_ON_PROTECT=1` in patched FEX `2611-gnp-3` (lockless untrap before protect).
   - **Permanent upstream fix:** Extend `emulated_code_write.patch` in `GameNative/proton-wine` to allow `VPROT_IMAGE`.
2. **Cause 2 — FEX `NotifyMemoryProtect` leaks `ThreadCreationMutex` on syscall fault (confirmed):**
   - When `NtProtectVirtualMemory` faults on the Unix side, Wine returns via the syscall fault path and FEX's `After=TRUE` notification never runs, permanently holding `ThreadCreationMutex` (the `DENUVO` preset futex hang).
   - **Local & upstream fix:** Do not hold `ThreadCreationMutex` across the syscall (included in `v2` / `v3` patches).
3. **Cause 3 — Empty-flag `NtGetContextThread` (`CONTEXT_AMD64_DEBUG_REGISTERS`) kills the process via `SIGUSR1` (confirmed):**
   - Denuvo's watchdog opens threads with access `0x68` (no `THREAD_SUSPEND_RESUME`) and requests `CONTEXT_AMD64_DEBUG_REGISTERS` (`0x100010`). Wine's `ctx_flags_x64_to_arm()` drops debug-register flags to bare `CONTEXT_ARM64` (`0x400000`, zero register flags), yet still issues `get_thread_context` → `SIGUSR1` → both threads killed (exacerbated by two superseded hunks of `test-bylaws/dlls_ntdll_unix_signal_arm64_c.patch` in `GameNative/proton-wine`).
   - **Local fix:** `patches/fex-skip-empty-getcontext-v3.patch` (deployed as `files/contents/FEXCore/2611-gnp-3/`), which intercepts empty-flag `NtGetContextThread` queries on ARM64EC (`[getctx-fastpath]`) and returns cleanly without triggering cross-thread `SIGUSR1`.
   - **Verified:** On `proton-11.0-3-arm64ec-1` + `2611-gnp-3` + `FEX_EXP_UNPROTECT_ON_PROTECT=1`, Mafia passed Denuvo **100% reliably across 15+ launches** (1 online activation in Test 4, cached token reused in ~4 s on Tests 5 and 7–21).

### B. UE 5.4.4 DX12 on ARM Mali-G1-Ultra (2 causes — both solved locally)

4. **Cause 4 — `"DirectX 12 is not supported on your system"` due to `minStorageBufferOffsetAlignment = 64 > 16` (confirmed):**
   - `d3d12_probe.exe` + `d3d12_probe2.exe` proved `D3D12CreateDevice` succeeded with `MaxFL=12_2`, `SM 6_6`, `ResBindTier=3`, `WaveOps=1`, `Int64=1`, `DedVRAM=8160 MB`, and Mali natively exposes `shaderInt64=1`, `shaderBufferInt64Atomics=1`, `shaderSharedInt64Atomics=1`, `shaderImageInt64Atomics=1`, and `VK_FORMAT_R64_UINT` `STORAGE_IMAGE_ATOMIC_BIT`.
   - However, ARM's Mali blob reports **`minStorageBufferOffsetAlignment = 64`**, while `vkd3d-proton/libs/vkd3d/device.c` (`9236`, `9455`, `9483`) gates `OPTIONS4.Native16Bit`, `OPTIONS9.AtomicInt64OnTypedResourceSupported`, and `OPTIONS11.AtomicInt64OnDescriptorHeapResourceSupported` on `minStorageBufferOffsetAlignment <= 16`. Without `AtomicInt64OnTypedResourceSupported=1`, UE 5.4.4 `FindAdapter()` rejects the GPU.
   - **Local fix:** NDK ARM64 Vulkan implicit layer `libvk_mali_ssbo_align.so` (`files/imagefs/usr/lib/libvk_mali_ssbo_align.so` + `files/imagefs/usr/share/vulkan/implicit_layer.d/vk_mali_ssbo_align.json`, opt-in via `ENABLE_MALI_SSBO_ALIGN=1`) clamps `minStorageBufferOffsetAlignment` `64 -> 16`. Verified with `d3d12_probe.exe`: all three caps flip `0 -> 1`, and Mafia passes `FindAdapter()`.
   - **Upstream fix:** Clamp `minStorageBufferOffsetAlignment` in `GameNative/mesa` (`wrapper_physical_device.c`) or `GameNative/vkd3d-proton` (`device_workarounds.c`, matching the existing NVIDIA override).

5. **Cause 5 — `CreateReservedResource` crash (`Failed to get VA for sparse resource`) from forced `TiledResourcesTier` (confirmed):**
   - Mali-G1-Ultra lacks `sparseBinding` / `sparseResidencyBuffer` (native `TiledResourcesTier = 0`, native `MaxFL = 11_0`).
   - UE 5.4.4 rejects `MaxFL = 11_0` (`VKD3D_FEATURE_LEVEL=none`, Test 11), requiring `FL >= 12_0`. But `vkd3d-proton`'s `d3d12_device_caps_override` (`device.c:9986-9988`) forces `TiledResourcesTier = max(tier, TIER_2)` on `FL >= 12_0` (and `TIER_3` on `FL 12_2`), causing UE 5.4.4 to call `CreateReservedResource` → `vkGetBufferDeviceAddress` returns `0` → `E_FAIL` at `D3D12Allocation.cpp:1513` (Tests 10 & 12).
   - **Local fix:** Patched `vkd3d-proton 3.1-gn1-0` (`files/contents/VKD3D/3.1-gnp-1/system32/d3d12core.dll`, sha256 `94f93eb1caa67548`) NOPing the two `TiledResourcesTier` stores in `d3d12_device_caps_override` (`0x1525e` 7 bytes, `0x1531c` 6 bytes). With `VKD3D_FEATURE_LEVEL=12_0`, `MaxFL=12_0` while `TiledResourcesTier` stays `0`, so UE 5.4.4 cleanly uses committed/placed buffers and boots to logos, title screen, and shader compilation.

---

## Complete test log (2026-12-06, Galaxy Tab S12+)

*(Earlier 2026-12-02 Denuvo triage — 45 launches on `proton-11.0-1-arm64ec-1` + `2611-gn-11` / stock `2605` / upstream `FEX-2611-149` / patches `v1` & `v2` — established Causes 1–3 and is preserved in git history & `logs/`.)*

All 2026-12-06 launches below used deep link `gamenative://run?appid=1941540&gamesource=STEAM` with `launchBionicSteam=true`. Stayed on `proton-11.0-3-arm64ec-1` from Test 2 onward (**1 / 5 Denuvo activations used today**, cached on Test 4).

| Test | Key config / changes | Result |
|---|---|---|
| T1 | `proton-11.0-1-arm64ec-1`, FEX `2611-gn-13`, `STABILITY` | Same Cause 3 silent death on `NtGetContextThread` ~6 s in. |
| T2 | `proton-11.0-3-arm64ec-1`, FEX `2611-gn-13`, `STABILITY`, `dxwrapper=vkd3d` (2.14.1) | Same Cause 3 silent death 6 ms after `NtGetContextThread`; prefix switched cleanly to `11.0-3`. |
| T3 | `proton-11.0-3-arm64ec-1`, FEX **`2611-gnp-3`** (`v3`), `INTERMEDIATE`, unprotect OFF | **Cause 3 fixed** (`[getctx-fastpath]` skipped empty debug-reg queries); hit Cause 1 `+0x1483B3E0` AV loop. |
| **T4** | `proton-11.0-3-arm64ec-1`, **`2611-gnp-3` + `FEX_EXP_UNPROTECT_ON_PROTECT=1`**, VKD3D 2.14.1, `FL 12_1`, `SM 6_6`, `nodxr`, `bcnEmulationType=software` | **PASSED DENUVO (1/5 activation cached)!** UE 5.4.4 booted → popped `"DirectX 12 is not supported on your system"`. |
| T5 | Same + `VKD3D_DEBUG=trace`, `WRAPPER_LOG_LEVEL=info`, `-log` | Cached Denuvo token reused (~4 s); `vkCreateDevice` succeeded; same DX12 dialog; `Saved/Logs` empty (Shipping strips logs). |
| T6 | FEX **`2611-gnp-4`** (`fex-denuvo-clean-v4.patch`, unprotect OFF) + VKD3D `3.1-gn1-0` | Hit Cause 1 `+0x1483B3E0` AV loop (`NtProtectVirtualMemoryHooked` missed fault). |
| T7 | `2611-gnp-3` + `FEX_EXP_UNPROTECT_ON_PROTECT=1`, **`vkd3d-3.1-gn1-0`**, `FL 12_2`, `SM 6_6`, `Radeon RX 6800/6800 XT / 6900 XT` spoof (8 GB), `VKD3D_CONFIG=nodxr,no_upload_hvv` | `vkd3d-proton 3.1.0` detected UE 5.4.4 + SteamAppID 1941540; same DX12 dialog. |
| T8 | Same + `VKD3D_DEBUG=warn` + `VKD3D_DISABLE_EXTENSIONS=VK_EXT_descriptor_buffer` | Same dialog. `WRAPPER_DIAG=1` log revealed `D3D12CreateDevice` succeeded 100%, then UE5 unloaded `amdxc64.dll` 19 ms later. |
| T9 | Same as T7 + `r.Nanite=0`, removed `nodxr` & `WRAPPER_DIAG` | Same dialog. Ran `d3d12_probe.exe` + `d3d12_probe2.exe` inside live container → proved `minStorageBufferOffsetAlignment = 64` gated `Native16Bit=0`, `AtomicInt64Typed=0`, `AtomicInt64DescHeap=0`. |
| **T10** | Deployed **`libvk_mali_ssbo_align.so`** (`ENABLE_MALI_SSBO_ALIGN=1`, clamps `minSSBO 64 -> 16`) | **PASSED DX12 ADAPTER CHECK!** All 3 caps flipped `0 -> 1`. Hit `d3d12_resource_create_reserved: Failed to get VA for sparse resource` (`D3D12Allocation.cpp:1513`, `E_FAIL`). |
| T11 | `VKD3D_FEATURE_LEVEL=none` + `SM 6_6` + `ENABLE_MALI_SSBO_ALIGN=1` | Probe confirmed native `TiledTier=0`, `MaxFL=11_0`; UE 5.4.4 rejected `MaxFL=11_0` with DX12 dialog. |
| T12 | `VKD3D_FEATURE_LEVEL=12_0` + `Engine.ini` (`r.GPUScene.UseReservedResources=0`, `r.Nanite.Streaming.ReservedResources=0`, `r.VirtualTextures=0`) | `FL 12_0` still forced `TiledTier=2`; Shipping ignored `Engine.ini` CVars → same `CreateReservedResource` crash. |
| **T13** | Deployed **`VKD3D/3.1-gnp-1`** (`d3d12core.dll` preserves native `TiledTier=0` under `FL 12_0`), `SM 6_6`, `ENABLE_MALI_SSBO_ALIGN=1`, `nodxr,no_upload_hvv` | **BOOTED & RENDERED D3D12!** Swapchain (1280×800), Wwise audio, FSR3 resources, >2,000 PSOs flushed, Mafia loading dots (`t=75 s`), Bink 2 intro starting (`t=125 s`). |
| **T14** | Same as T13, extended live run | Rendered **2K/Hangar 13 logos (`t=105 s`)**, **"MAFIA: THE OLD COUNTRY — PRESS ANY BUTTON" (`t=195 s`)**, **"GENERATING SHADERS" (`9,322 / 14,841` at `t=340 s`)**. User reported logo/title flickering. Crashed ~63% (`mmap() Out of memory`; 215 MB `vkd3d-proton.cache.write` saved). |
| T15 | Flicker fix #1: `presentMode=fifo`, `syncFrame=1` (`forcesync`), `disablePresentWait=1`, `WRAPPER_AHB_OWNERSHIP_RELEASE=1`, `VKD3D_CONFIG=nodxr,no_upload_hvv,single_queue`, `VKD3D_DISABLE_EXTENSIONS=VK_KHR_present_id,VK_KHR_present_wait` | **Still flickering** on logos/title (confirmed env vars reached guest). Reached `GENERATING SHADERS` at `t=150 s`. |
| T16 | `VKD3D/3.1-gnp-2` (patched the 3 `minSSBO <= 16` checks to `<= 64`, removed `ENABLE_MALI_SSBO_ALIGN=1`) + `displayRendererMode="gl"` + `MESA_VK_WSI_DEBUG=forcesync,linear` + `WRAPPER_CMDBUF_ENTRY_BARRIER=1` + `WRAPPER_BYPASS_SWAPCHAIN_PLACED=1` | Crashed at `t~110 s` with `0xc0000005` inside `amd_fidelityfx_upscaler_dx12.dll + 0x37AD3` (`CrashReportClient`). |
| T17 | Reverted to `3.1-gnp-1` + `ENABLE_MALI_SSBO_ALIGN=1`; kept `displayRendererMode="gl"` + `forcesync,linear` + `r.FidelityFX.FSR3/FI/FSR4.Enabled=0` | Booted to logos & `GENERATING SHADERS`, **still flickering**, crashed again ~60% (`mmap() Out of memory`). |
| T18 | Added `r.ShaderPipelineCache.Enabled=0`, `r.ShaderPipelineCache.StartupMode=0`, `r.PSOPrecaching=0` to `Engine.ini` + `DISABLE_VK_LAYER_VALVE_steam_fossilize_1=1` | Shipping ignored `Engine.ini` PSO-skip CVars; GameNative Fossilize stayed active (`FossilizeManager.kt` uses `DISABLE_FOSSILIZE=1` / app preference). **Still flickering**; crashed ~60% (`mmap() Out of memory`, 259 MB `vkd3d-proton.cache.write`). |
| T19 | Added `VK_EXT_graphics_pipeline_library,VK_KHR_pipeline_library,VK_EXT_descriptor_buffer` to `VKD3D_DISABLE_EXTENSIONS` + `VKD3D_THREAD_COUNT=2` + `execArgs="-NoPSO -NoPSOPrecaching"` | Fast crash at D3D12 init: `vkCreateComputePipelines Exception 0xc0000005` + `FORTIFY: pthread_mutex_lock called on a destroyed mutex` (Mali has `maxBoundDescriptorSets=7` and requires `VK_EXT_descriptor_buffer`). |
| T20 | Kept `VK_EXT_descriptor_buffer` ON; disabled GPL + `VKD3D_THREAD_COUNT=2`, `maxDeviceMemory=6144`, `WRAPPER_CMDBUF_ENTRY_BARRIER=1`, `execArgs="-NoPSO -NoPSOPrecaching"` | Startup Wine heap critical-section deadlock (`RtlpWaitForCriticalSection` between `01a4` & `0140`). |
| T21 | Clean proven T15 base + **only** `VK_EXT_graphics_pipeline_library,VK_KHR_pipeline_library` disabled | Booted cleanly into Bink logos & shader compile; **live `/proc/29010/maps` proved `vm.max_map_count = 65530`**: `VmRSS=4.95 GB`, `VMAs=55,183 -> 56,559 -> exited` (`40,021` anon VMAs, `10,969` `/dev/mali0`, `1,699` `scudo:secondary`). |

---

## Other avenues to try next

### 1. Breaking the 65,530 VMA wall (`GENERATING SHADERS` ~60% crash) without root
- **Profile the `40,021` anonymous VMAs first (highest leverage):** Dump `/proc/<pid>/maps` around ~40,000 VMAs and group anonymous VMAs by `(address range, permissions, size)`:
  - If they are **FEX `mtrack` page splits**, test `FEX_SMCCHECKS=none` (now safe to re-evaluate with Cause 3 fixed) or coalesce adjacent `mprotect` intervals in FEX.
  - If they are **Wine `NtAllocateVirtualMemory` / guard-page (`---p`) fragments** or **Fossilize recording allocations**, disable GameNative's **Shared Shader Cache** in app settings (so `FossilizeManager.kt` stops injecting `FOSSILIZE=1`, which currently overrides container `DISABLE_FOSSILIZE=1` and records 164 MB `.foz` archives), and test lowering `r.D3D12.GlobalViewHeapSize` / `d3d12.MaxDescriptorHeaps`.
  - If they are **`vkd3d-proton` per-PSO allocations** kept alive during precompile, test `VKD3D_SHADER_CACHE_PATH=0` or a `vkd3d-proton` patch that avoids retaining SPIR-V/library blobs or evicts idle `VkPipeline` handles after caching to disk during a precompile burst.
- **Skip UE5's upfront 14,845-PSO precompile:**
  - Test `-NoPSOPrecaching` / `-NoPSO` alone (without T20's extra flags that triggered the Wine heap deadlock).
  - Check whether Mafia checks a completion flag in `GameUserSettings.ini` / `Saved/` or uses a `.upipelinecache` inside its `.pak`/`.ucas` archives, or whether a UE4SS / Shipping-CVar-unlocker mod allows `r.ShaderPipelineCache.Enabled=0` / `r.PSOPrecaching=0` to take effect so shaders compile on demand (~500–1,500 PSOs instead of 14,845).
- **Root / OEM path (if ever testing on a rooted device):** `sysctl -w vm.max_map_count=1048576` immediately removes the 65,530 cap (confirmed on Phantom Blade Zero in `utkarshdalal/GameNative` PR #2525).

### 2. Fixing the logo / title flickering
- **`useDRI3=false`** (`MESA_VK_WSI_DEBUG=sw`) or **`displayServer="gamescope"`**: 1-shot test to completely separate X11 DRI3/AHB presentation from Mali Vulkan rendering.
- **Swapchain / VSync knobs:** `WRAPPER_MAX_IMAGE_COUNT=2` (currently `0`), `bUseVSync=True` + `FullscreenMode=0` or `2` in `GameUserSettings.ini` (currently `bUseVSync=False`, `FullscreenMode=1`), and locking tablet refresh rate (Samsung LTPO bounces `24 Hz <-> 120 Hz` in logcat).
- **Mali Vulkan barrier / extension isolation:** `WRAPPER_CMDBUF_ENTRY_BARRIER=1` alone, `VKD3D_CONFIG=...,force_initial_transition`, and blacklisting `VK_EXT_extended_dynamic_state3` / `VK_EXT_extended_dynamic_state2` (keep `VK_EXT_descriptor_buffer` ON).
- **Non-AMD GPU spoof & real `minSSBO=64`:** Spoofing `Radeon RX 6800 XT` triggers `amd_fidelityfx_upscaler_dx12.dll` (FSR3) and Wave32/Wave64 compute PSOs that fail on Mali Wave16 (`hr 0x80070057`). Also re-test `VKD3D/3.1-gnp-2` (real native `minSSBO=64` with the 3 `<= 16` checks patched to `<= 64`) isolated from `WRAPPER_BYPASS_SWAPCHAIN_PLACED=1` to confirm whether `minSSBO=16` vs `64` affects rendering stability.

---

## Local patches & tablet artifacts

| Artifact | Location | Purpose |
|---|---|---|
| FEX `2611-gnp-3` | Tablet `files/contents/FEXCore/2611-gnp-3/` (source patch: [patches/fex-skip-empty-getcontext-v3.patch](patches/fex-skip-empty-getcontext-v3.patch)) | Fixes Denuvo Causes 1 (`FEX_EXP_UNPROTECT_ON_PROTECT=1`), 2 (lockless untrap), and 3 (`[getctx-fastpath]`). |
| FEX `2611-gnp-4` | Tablet `files/contents/FEXCore/2611-gnp-4/` (source patch: [patches/fex-denuvo-clean-v4.patch](patches/fex-denuvo-clean-v4.patch)) | Experimental clean Cause 1 attempt (missed fault without `FEX_EXP_UNPROTECT_ON_PROTECT=1`; kept for reference). |
| `libvk_mali_ssbo_align.so` | Tablet `files/imagefs/usr/lib/libvk_mali_ssbo_align.so` + `files/imagefs/usr/share/vulkan/implicit_layer.d/vk_mali_ssbo_align.json` | Opt-in (`ENABLE_MALI_SSBO_ALIGN=1`) NDK ARM64 Vulkan implicit layer clamping `minStorageBufferOffsetAlignment` `64 -> 16`. |
| VKD3D `3.1-gnp-1` | Tablet `files/contents/VKD3D/3.1-gnp-1/` (`d3d12core.dll` sha256 `94f93eb1caa67548`) | `vkd3d-proton 3.1-gn1` with `TiledResourcesTier` overwrites NOPed at `0x1525e` & `0x1531c` so `FL 12_0` preserves native `TiledTier=0`. |
| VKD3D `3.1-gnp-2` | Tablet `files/contents/VKD3D/3.1-gnp-2/` (`d3d12core.dll` sha256 `15cabbda78b362c0`) | `3.1-gnp-1` + the 3 `minSSBO <= 16` checks (`0x148b2`, `0x14c3f`, `0x14d35`) patched to `<= 64` (needs isolated re-test without `WRAPPER_BYPASS_SWAPCHAIN_PLACED=1`). |
| Container backup | Tablet `files/imagefs/home/xuser-STEAM_1941540/.container.bak-s12tester` & `.container.bak-claude` | Pre-test backups of `.container`. |

### Container settings as left

The full container config as left on the S12+ (Test 21 state, `sessionMetadata` removed) is saved in [container.json](container.json); the original pre-investigation config is in [container.as-found.json](container.as-found.json).

- **Wine:** `proton-11.0-3-arm64ec-1` (do not change without reason — keeps cached Denuvo token)
- **FEXCore:** `2611-gnp-3`, preset `INTERMEDIATE`, `FEX_EXP_UNPROTECT_ON_PROTECT=1`, `FEX_HIDEHYPERVISORBIT=1`
- **DX wrapper:** `vkd3d`, `vkd3dVersion=3.1-gnp-1`, `vkd3dFeatureLevel=12_0`, `VKD3D_FEATURE_LEVEL=12_0`, `VKD3D_SHADER_MODEL=6_6`, `VKD3D_CONFIG=nodxr,no_upload_hvv,single_queue`, `VKD3D_DISABLE_EXTENSIONS=VK_EXT_graphics_pipeline_library,VK_KHR_pipeline_library,VK_KHR_present_id,VK_KHR_present_wait`
- **Graphics driver:** `wrapper-gamenative` (`version=System`, `vulkanVersion=1.3`, `gpuName=Radeon RX 6800/6800 XT / 6900 XT`, `maxDeviceMemory=8192`, `bcnEmulation=auto`, `bcnEmulationType=software`, `bcnEmulationCache=1`, `presentMode=fifo`, `syncFrame=1`, `disablePresentWait=1`) + `ENABLE_MALI_SSBO_ALIGN=1` + `WRAPPER_AHB_OWNERSHIP_RELEASE=1`
- **Steam:** `launchBionicSteam=true`, `launchRealSteam=false`, `fasterExternalLoading=true`
- **Device state:** `app.gamenat.sd` force-stopped cleanly after Test 21; 259 MB `vkd3d-proton.cache` / `.write` persisted in the game's `Binaries/Win64/` folder.

---

## Diagnostic tips (S12+ / UE5)

- **Finding the Mafia process:** UE5 renames its main thread `comm` to `GameThread` (and `ps -A -o PID,RSS,COMM` shows `linker64`); sort by RSS (`ps -A -o PID,RSS,COMM | sort -k2 -rn | head -5`) and check `/proc/<pid>/status` (`Name: GameThread`) and `wc -l /proc/<pid>/maps`.
- **`WRAPPER_DIAG=1` redirects stderr:** Setting `WRAPPER_DIAG=1` routes `vkd3d-proton` stderr out of `wine_debug.log` into `files/imagefs/usr/tmp/wrapper_diag_<exe>.txt`. Omit it when reading `wine_debug.log` directly.
- **Denuvo 5 activations / 24h:** Keep `wineVersion` on `proton-11.0-3-arm64ec-1` (matching `extraData.appliedWineVersion`) so the cached Denuvo token is reused with 0 new activations.
- **Deep-link launch:** `adb shell 'am start -a android.intent.action.VIEW -d "gamenative://run?appid=1941540&gamesource=STEAM" app.gamenat.sd'`.
