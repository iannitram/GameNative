package app.gamenative.utils

import android.content.Context
import java.io.File
import timber.log.Timber

/**
 * Some prebuilt native libraries in imagefs carry the store package name as a literal path
 * (for example `/data/data/app.gamenative/files/imagefs/...`). When I install under another
 * package name of the same length, I rewrite those bytes in place so the paths point at my
 * own data directory. A name of another length would shift offsets, so I leave the files alone.
 */
object PackagePathPatcher {
    private const val TAG = "PackagePathPatcher"
    const val STORE_PACKAGE = "app.gamenative"
    private const val INDEX_FILE = "package_path_patch.v2.idx"

    // libredirect-bionic-wx.so stores the package name XORed with this key (decode_new_pkg_ctor).
    internal const val REDIRECT_XOR_KEY = 0x5A

    internal fun xor(bytes: ByteArray, key: Int) = ByteArray(bytes.size) { (bytes[it].toInt() xor key).toByte() }

    /** Replaces both the plain and the XOR-encoded name. Returns null when nothing matched. */
    fun patchBytes(data: ByteArray, from: String, to: String): ByteArray? {
        val plain = replaceAll(data, from.toByteArray(), to.toByteArray())
        val base = plain ?: data
        val encoded = replaceAll(base, xor(from.toByteArray(), REDIRECT_XOR_KEY), xor(to.toByteArray(), REDIRECT_XOR_KEY))
        return encoded ?: plain
    }

    /** Returns a copy of [data] with every [from] replaced by [to], or null when nothing matched. */
    fun replaceAll(data: ByteArray, from: ByteArray, to: ByteArray): ByteArray? {
        require(from.size == to.size && from.isNotEmpty()) { "names must be the same length" }
        var out: ByteArray? = null
        var i = indexOf(data, from, 0)
        while (i >= 0) {
            if (out == null) out = data.copyOf()
            System.arraycopy(to, 0, out, i, to.size)
            i = indexOf(data, from, i + from.size)
        }
        return out
    }

    internal fun indexOf(data: ByteArray, needle: ByteArray, start: Int): Int {
        val first = needle[0]
        val last = data.size - needle.size
        var i = start
        outer@ while (i <= last) {
            if (data[i] != first) {
                i++
                continue
            }
            for (j in 1 until needle.size) {
                if (data[i + j] != needle[j]) {
                    i++
                    continue@outer
                }
            }
            return i
        }
        return -1
    }

    /** Patches the native libraries under imagefs and imagefs_shared. Safe to call on every launch. */
    fun patchImageFs(context: Context) = patchImageFs(context.filesDir, context.packageName)

    fun patchImageFs(filesDir: File, packageName: String): Int {
        if (packageName == STORE_PACKAGE) return 0
        if (packageName.length != STORE_PACKAGE.length) {
            Timber.tag(TAG).w("package %s is not %d characters; prebuilt paths stay unpatched", packageName, STORE_PACKAGE.length)
            return 0
        }
        val indexFile = File(filesDir, INDEX_FILE)
        val known = readIndex(indexFile)
        val clean = HashMap<String, String>()
        var patched = 0
        for (lib in candidates(filesDir)) {
            val stamp = "${lib.length()}:${lib.lastModified()}"
            val path = lib.absolutePath
            if (known[path] == stamp) {
                clean[path] = stamp
                continue
            }
            try {
                val result = patchBytes(lib.readBytes(), STORE_PACKAGE, packageName)
                if (result != null) {
                    writeReplacing(lib, result)
                    patched++
                    Timber.tag(TAG).i("patched %s", path)
                }
                clean[path] = "${lib.length()}:${lib.lastModified()}"
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "could not patch %s", path)
            }
        }
        writeIndex(indexFile, clean)
        return patched
    }

    // Native libraries under imagefs and imagefs_shared (Proton builds, components). Wine prefixes
    // under home/ hold Windows files only and are skipped.
    internal fun candidates(filesDir: File): Sequence<File> =
        listOf("imagefs", "imagefs_shared").asSequence()
            .map { File(filesDir, it) }
            .filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .onEnter { dir -> !(dir.name == "home" && dir.parentFile == root) }
                    .filter { it.isFile && isSharedObject(it.name) }
            }

    internal fun isSharedObject(name: String) = name.endsWith(".so") || name.contains(".so.")

    // Write to a sibling and rename, so a process that has the old file mapped keeps its copy.
    private fun writeReplacing(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, ".${target.name}.patch")
        tmp.writeBytes(bytes)
        tmp.setReadable(true, false)
        tmp.setExecutable(true, false)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            error("rename failed for $target")
        }
    }

    private fun readIndex(file: File): Map<String, String> =
        if (!file.isFile) {
            emptyMap()
        } else {
            file.readLines().mapNotNull { line ->
                val tab = line.lastIndexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1)
            }.toMap()
        }

    private fun writeIndex(file: File, entries: Map<String, String>) {
        runCatching { file.writeText(entries.entries.joinToString("\n") { "${it.key}\t${it.value}" }) }
    }
}
