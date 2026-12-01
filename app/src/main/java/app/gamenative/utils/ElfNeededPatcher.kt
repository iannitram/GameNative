package app.gamenative.utils

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import timber.log.Timber

/**
 * The wrapper archives ship libadrenotools.so and libhook_impl.so linked against libandroid.so
 * without using any of its symbols. That dependency drags Android's framework libraries into the
 * game process, where libsqlite binds to imagefs's OpenSSL and the Vulkan loader finds no drivers.
 * I parse the ELF64 dynamic section and overwrite a DT_NEEDED name inside .dynstr with a library
 * the file already needs (libdl.so), padded with NULs to the same length. Only those bytes change.
 */
object ElfNeededPatcher {
    private const val TAG = "ElfNeededPatcher"

    const val FROM = "libandroid.so"
    const val TO = "libdl.so"

    private const val EM_AARCH64 = 183
    private const val SHT_DYNAMIC = 6
    private const val SHT_GNU_VERNEED = 0x6ffffffe
    private const val DT_NULL = 0L
    private const val DT_NEEDED = 1L
    private const val DT_SONAME = 14L
    private const val DT_RPATH = 15L
    private const val DT_RUNPATH = 29L

    /** Dynamic tags whose value is an offset into the string table. */
    private val STRING_TAGS = setOf(DT_NEEDED, DT_SONAME, DT_RPATH, DT_RUNPATH)

    sealed class Result {
        data class Patched(val count: Int) : Result()
        object Unchanged : Result()
        data class Skipped(val reason: String) : Result()
    }

    /** Patches the named libraries under [libDir]; missing files are skipped quietly. */
    fun patchWrapperLibs(libDir: File, names: List<String> = WRAPPER_LIBS): Map<String, Result> =
        names.mapNotNull { name ->
            val file = File(libDir, name)
            if (!file.isFile) null else name to patchFile(file)
        }.toMap()

    val WRAPPER_LIBS = listOf("libadrenotools.so", "libhook_impl.so")

    fun patchFile(file: File): Result {
        val result = try {
            RandomAccessFile(file, "rw").use { raf -> patch(raf) }
        } catch (e: Exception) {
            Result.Skipped("error: ${e.message}")
        }
        when (result) {
            is Result.Patched -> Timber.i("$TAG: ${file.name}: replaced $FROM with $TO (${result.count} NEEDED)")
            is Result.Unchanged -> Timber.d("$TAG: ${file.name}: no $FROM NEEDED entry")
            is Result.Skipped -> Timber.w("$TAG: ${file.name}: skipped, ${result.reason}")
        }
        return result
    }

    /** Patches a byte array copy; returns the new bytes and the result (bytes are the input when nothing changed). */
    fun patchBytes(data: ByteArray): Pair<ByteArray, Result> {
        val out = data.copyOf()
        val edits = mutableListOf<Int>()
        val result = scan(out, edits)
        for (off in edits) writeTo(out, off)
        return out to result
    }

    private fun patch(raf: RandomAccessFile): Result {
        val size = raf.length()
        if (size < 64 || size > Int.MAX_VALUE) return Result.Skipped("unexpected file size $size")
        val data = ByteArray(size.toInt())
        raf.seek(0)
        raf.readFully(data)
        val edits = mutableListOf<Int>()
        val result = scan(data, edits)
        if (result is Result.Patched) {
            val pad = replacement()
            for (off in edits) {
                raf.seek(off.toLong())
                raf.write(pad)
            }
        }
        return result
    }

    private fun replacement(): ByteArray = ByteArray(FROM.length).also { TO.toByteArray().copyInto(it) }

    private fun writeTo(data: ByteArray, off: Int) = replacement().copyInto(data, off)

    /** Finds the offsets of NEEDED strings to rewrite. Pure: never modifies [data]. */
    private fun scan(data: ByteArray, edits: MutableList<Int>): Result {
        if (data.size < 64 || data[0] != 0x7f.toByte() || data[1] != 'E'.code.toByte() ||
            data[2] != 'L'.code.toByte() || data[3] != 'F'.code.toByte()
        ) return Result.Skipped("not an ELF file")
        if (data[4].toInt() != 2) return Result.Skipped("not ELF64")
        if (data[5].toInt() != 1) return Result.Skipped("not little-endian")
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if ((bb.getShort(18).toInt() and 0xffff) != EM_AARCH64) return Result.Skipped("not AArch64")

        // Locate the dynamic section and its string table.
        var dynOff = -1L
        var dynSize = 0L
        var strOff = -1L
        var strSize = 0L
        var strIdx = -1

        val shoff = bb.getLong(40)
        val shentsize = bb.getShort(58).toInt() and 0xffff
        val shnum = bb.getShort(60).toInt() and 0xffff
        if (shoff > 0 && shoff < data.size && shnum > 0 && shentsize >= 64 && shoff + shnum.toLong() * shentsize <= data.size) {
            for (i in 0 until shnum) {
                val h = (shoff + i.toLong() * shentsize).toInt()
                if (bb.getInt(h + 4) == SHT_DYNAMIC) {
                    dynOff = bb.getLong(h + 24)
                    dynSize = bb.getLong(h + 32)
                    val link = bb.getInt(h + 40)
                    if (link in 1 until shnum) {
                        strIdx = link
                        val s = (shoff + link.toLong() * shentsize).toInt()
                        strOff = bb.getLong(s + 24)
                        strSize = bb.getLong(s + 32)
                    }
                    break
                }
            }
        }
        if (dynOff < 0 || strOff < 0) {
            return Result.Skipped("no SHT_DYNAMIC section with a linked string table")
        }
        if (dynOff <= 0 || dynSize <= 0 || dynOff > data.size || dynSize > data.size - dynOff) return Result.Skipped("dynamic section out of range")
        if (strOff <= 0 || strSize <= 0 || strOff > data.size || strSize > data.size - strOff) return Result.Skipped("string table out of range")

        val needed = FROM.toByteArray()
        val candidates = mutableListOf<Long>() // string offsets of NEEDED entries naming FROM
        val otherUses = mutableSetOf<Long>() // string offsets used by any non-candidate entry
        val allNeeded = mutableListOf<Long>()
        var p = dynOff
        val end = dynOff + dynSize
        while (p + 16 <= end) {
            val tag = bb.getLong(p.toInt())
            val value = bb.getLong(p.toInt() + 8)
            if (tag == DT_NULL) break
            if (tag in STRING_TAGS) {
                if (tag == DT_NEEDED) allNeeded.add(value) else otherUses.add(value)
            }
            p += 16
        }
        // A version-needs entry for the library names it through the same string; rewriting it would ask libdl.so for its versions.
        for (i in 0 until shnum) {
            val h = (shoff + i.toLong() * shentsize).toInt()
            if (bb.getInt(h + 4) != SHT_GNU_VERNEED || bb.getInt(h + 40) != strIdx) continue
            var vn = bb.getLong(h + 24)
            var n = bb.getInt(h + 44)
            while (n-- > 0) {
                if (vn <= 0 || vn > data.size - 16L) return Result.Skipped("version needs out of range")
                otherUses.add(bb.getInt(vn.toInt() + 4).toLong() and 0xffffffffL)
                val next = bb.getInt(vn.toInt() + 12).toLong() and 0xffffffffL
                if (next == 0L) break
                vn += next
            }
        }
        for (v in allNeeded) {
            if (v < 0 || v + needed.size + 1 > strSize) continue
            if (matches(data, (strOff + v).toInt(), needed)) candidates.add(v)
        }
        if (candidates.isEmpty()) return Result.Unchanged
        // The string must be used by NEEDED entries only, and exactly once each.
        for (v in candidates.distinct()) {
            if (v in otherUses) return Result.Skipped("$FROM string at .dynstr+$v is shared with another dynamic entry")
        }
        // A longer name ending in the same bytes (tail-merged string) would be a different offset, so
        // offsets are exact; also refuse if another NEEDED entry points inside this string.
        for (v in candidates.distinct()) {
            if (allNeeded.any { it != v && it > v && it < v + needed.size }) {
                return Result.Skipped("another NEEDED entry points inside the $FROM string")
            }
        }
        for (v in candidates.distinct()) edits.add((strOff + v).toInt())
        return Result.Patched(edits.size)
    }

    private fun matches(data: ByteArray, off: Int, needle: ByteArray): Boolean {
        if (off < 0 || off + needle.size >= data.size) return false
        for (i in needle.indices) if (data[off + i] != needle[i]) return false
        return data[off + needle.size].toInt() == 0
    }
}
