package app.gamenative.utils

import android.os.Build
import android.os.Environment
import app.gamenative.PrefManager
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import timber.log.Timber

// Based on DroidDeck SecondaryLibrary.contentPath/verifiedAlias (GPL-3.0),
// https://github.com/Droid-Deck/DroidDeck/pull/757
//
// Android shows an SD card to apps through a FUSE view at /storage/<UUID>, which is slow for the
// many small reads a game does. An app holding All files access (MANAGE_EXTERNAL_STORAGE) also
// gets group 1077 and can read the raw mount at /mnt/media_rw/<UUID> directly. This maps the first
// form to the second, only when a write probe proves both name the same directory. The result is
// for runtime access by Wine; anything stored (prefs, database, container drives) keeps the
// /storage form.

/**
 * Maps `/storage/<UUID>/...` to the raw `/mnt/media_rw/<UUID>/...` when that is proven safe.
 * Every method is static for Java callers.
 */
object RawStoragePath {
    private const val TAG = "DirectSdPath"
    private const val STORAGE_PREFIX = "/storage/"
    private const val RAW_PREFIX = "/mnt/media_rw/"

    /** Per-volume verdicts for this launch, kept for positive and negative results. */
    private val verdicts = ConcurrentHashMap<String, Boolean>()

    /** Forget every verdict. Called at the start of each game launch so a revoked grant or an ejected card is noticed. */
    @JvmStatic
    fun resetCache() {
        verdicts.clear()
        Timber.tag(TAG).d("verdict cache cleared")
    }

    /**
     * The UUID of the removable volume a path lives on, or null when the path is not under a
     * `/storage/<UUID>` volume (internal storage `emulated`, the `self` alias and anything else
     * are never mapped).
     */
    @JvmStatic
    fun volumeUuid(path: String): String? {
        if (!path.startsWith(STORAGE_PREFIX)) return null
        val segments = path.substring(STORAGE_PREFIX.length).split('/')
        val uuid = segments.firstOrNull().orEmpty()
        if (uuid.isEmpty() || uuid == "emulated" || uuid == "self" || uuid == "." || uuid == "..") return null
        if (segments.any { it == ".." }) return null
        return uuid
    }

    /** Pure string rule: the raw candidate for a `/storage/<UUID>/rest` path, or null when the path is not eligible. */
    @JvmStatic
    fun candidateFor(path: String): String? {
        val uuid = volumeUuid(path) ?: return null
        val rest = path.substring(STORAGE_PREFIX.length + uuid.length).trimEnd('/')
        return RAW_PREFIX + uuid + rest
    }

    /** True when the path is already on the raw mount. */
    @JvmStatic
    fun isRawPath(path: String): Boolean = path.startsWith(RAW_PREFIX)

    /**
     * Returns [candidate] only when it is the same directory as [library]: it must be a readable and
     * writable directory, and a probe file written there must read back with the same token through
     * [library], then delete cleanly. Any doubt or exception returns [library].
     */
    @JvmStatic
    @JvmOverloads
    fun verifiedAlias(
        library: File,
        candidate: File,
        readableAndWritable: (File) -> Boolean = { it.canRead() && it.canWrite() },
    ): File {
        if (!candidate.isDirectory) return rejected(library, candidate, "not a directory")
        if (!readableAndWritable(candidate)) return rejected(library, candidate, "not readable and writable")
        var created: File? = null
        return try {
            val token = UUID.randomUUID().toString()
            val probe = File.createTempFile(".gn-path-", ".probe", candidate)
            created = probe
            probe.writeText(token)
            val visible = File(library, probe.name)
            if (visible.readText() != token) return rejected(library, candidate, "token mismatch")
            if (!visible.delete()) return rejected(library, candidate, "delete through library failed")
            if (probe.exists()) return rejected(library, candidate, "probe still visible after delete")
            candidate
        } catch (e: Exception) {
            Timber.tag(TAG).i(e, "probe failed in %s", candidate)
            library
        } finally {
            try {
                created?.delete()
            } catch (e: Exception) {
                Timber.tag(TAG).d(e, "could not remove probe file")
            }
        }
    }

    private fun rejected(library: File, candidate: File, reason: String): File {
        Timber.tag(TAG).i("%s rejected for %s: %s", candidate, library, reason)
        return library
    }

    /**
     * The path Wine should use at runtime for [path]. Unchanged unless the feature is on, All files
     * access is held, the path is on a removable volume, the volume's raw mount is proven to be the
     * same directory, and the mapped path exists.
     */
    @JvmStatic
    fun rawPathFor(path: String): String {
        val candidate = candidateFor(path) ?: return path
        if (!PrefManager.useDirectSdPath) return path
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !Environment.isExternalStorageManager()) return path
        val uuid = volumeUuid(path) ?: return path
        val verified = verdicts.getOrPut(uuid) { probeVolume(uuid, path) }
        if (!verified) return path
        if (!File(candidate).exists()) {
            Timber.tag(TAG).d("%s: mapped path missing, keeping %s", uuid, path)
            return path
        }
        Timber.tag(TAG).d("%s -> %s", path, candidate)
        return candidate
    }

    private fun probeVolume(uuid: String, path: String): Boolean {
        val rootLibrary = File(STORAGE_PREFIX + uuid)
        val rootCandidate = File(RAW_PREFIX + uuid)
        var ok = verifiedAlias(rootLibrary, rootCandidate) === rootCandidate
        var probedAt = "volume root"
        if (!ok) {
            // The card root may be read-only for apps; try the deepest directory of the path that exists.
            var dir: File? = File(path)
            while (dir != null && !dir.isDirectory) dir = dir.parentFile
            val candidateDir = dir?.let { candidateFor(it.path) }
            if (dir != null && candidateDir != null && dir != rootLibrary) {
                val alias = File(candidateDir)
                ok = verifiedAlias(dir, alias) === alias
                probedAt = dir.path
            }
        }
        Timber.tag(TAG).i("%s: raw mount %s (probed at %s)", uuid, if (ok) "verified" else "not usable, using /storage", probedAt)
        return ok
    }
}
