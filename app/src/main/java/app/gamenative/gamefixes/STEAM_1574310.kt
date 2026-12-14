package app.gamenative.gamefixes

import app.gamenative.data.GameSource

/**
 * OXENFREE II: Lost Signals (Steam)
 *
 * Unity decodes the splash video into D3D11 NV12 textures, which DXVK cannot create on GPUs without
 * multi-planar format support (Mali), so the game hangs on a black splash screen. Turning off Unity's
 * hardware video path makes Media Foundation decode into system memory instead.
 */
val STEAM_Fix_1574310: KeyedGameFix = KeyedIniFileFix(
    gameSource = GameSource.STEAM,
    gameId = "1574310",
    relativePath = "Oxenfree2_Data/boot.config",
    defaultValues = mapOf(
        "video-allow-hw-acceleration" to "0",
    ),
)
