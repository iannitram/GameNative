package app.gamenative.utils

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfNeededPatcherTest {
    private fun fixture(name: String): ByteArray =
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("elf/$name")) { "missing fixture $name" }.use { it.readBytes() }

    private fun count(data: ByteArray, s: String): Int {
        val n = s.toByteArray()
        var c = 0
        var i = PackagePathPatcher.indexOf(data, n, 0)
        while (i >= 0) {
            c++
            i = PackagePathPatcher.indexOf(data, n, i + n.size)
        }
        return c
    }

    /** DT_NEEDED names of an ELF64 LE file, read through the section headers. */
    private fun needed(data: ByteArray): List<String> {
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val shoff = bb.getLong(40).toInt()
        val shentsize = bb.getShort(58).toInt()
        val shnum = bb.getShort(60).toInt()
        for (i in 0 until shnum) {
            val h = shoff + i * shentsize
            if (bb.getInt(h + 4) != 6) continue
            val off = bb.getLong(h + 24).toInt()
            val size = bb.getLong(h + 32).toInt()
            val s = shoff + bb.getInt(h + 40) * shentsize
            val strOff = bb.getLong(s + 24).toInt()
            val out = mutableListOf<String>()
            var p = off
            while (p + 16 <= off + size && bb.getLong(p) != 0L) {
                if (bb.getLong(p) == 1L) {
                    var e = strOff + bb.getLong(p + 8).toInt()
                    val st = e
                    while (data[e].toInt() != 0) e++
                    out.add(String(data, st, e - st))
                }
                p += 16
            }
            return out
        }
        error("no dynamic section")
    }

    @Test
    fun patchesLibhookImplNeededOnly() {
        val orig = fixture("libhook_impl.elf")
        assertTrue(needed(orig).contains("libandroid.so"))
        assertEquals(2, count(orig, "libandroid.so"))
        val (out, result) = ElfNeededPatcher.patchBytes(orig)
        assertEquals(ElfNeededPatcher.Result.Patched(1), result)
        assertEquals(orig.size, out.size)
        val n = needed(out)
        assertTrue(!n.contains("libandroid.so"))
        assertTrue(n.contains("libdl.so"))
        // The .rodata runtime string stays.
        assertEquals(1, count(out, "libandroid.so"))
        // Only the 13 bytes of the NEEDED string differ.
        assertTrue(orig.indices.count { orig[it] != out[it] } <= 13)
    }

    @Test
    fun patchesLibadrenotools() {
        val orig = fixture("libadrenotools.elf")
        val (out, result) = ElfNeededPatcher.patchBytes(orig)
        assertEquals(ElfNeededPatcher.Result.Patched(1), result)
        assertEquals(orig.size, out.size)
        assertTrue(!needed(out).contains("libandroid.so"))
        assertTrue(needed(out).contains("libdl.so"))
    }

    @Test
    fun secondRunIsNoOp() {
        val dir = Files.createTempDirectory("elf").toFile()
        val f = File(dir, "libhook_impl.so").apply { writeBytes(fixture("libhook_impl.elf")) }
        assertEquals(ElfNeededPatcher.Result.Patched(1), ElfNeededPatcher.patchFile(f))
        val after = f.readBytes()
        assertEquals(ElfNeededPatcher.Result.Unchanged, ElfNeededPatcher.patchFile(f))
        assertArrayEquals(after, f.readBytes())
        dir.deleteRecursively()
    }

    @Test
    fun libWithoutLibandroidIsUnchanged() {
        val (out, result) = ElfNeededPatcher.patchBytes(fixture("libhook_impl.elf").let { ElfNeededPatcher.patchBytes(it).first })
        assertEquals(ElfNeededPatcher.Result.Unchanged, result)
        assertTrue(!needed(out).contains("libandroid.so"))
    }

    @Test
    fun skipsNonElfAndWrongClass() {
        assertTrue(ElfNeededPatcher.patchBytes("hello".toByteArray().copyOf(100)).second is ElfNeededPatcher.Result.Skipped)
        val x86 = fixture("libadrenotools.elf").also { it[18] = 62 }
        assertTrue(ElfNeededPatcher.patchBytes(x86).second is ElfNeededPatcher.Result.Skipped)
        val be = fixture("libadrenotools.elf").also { it[5] = 2 }
        assertTrue(ElfNeededPatcher.patchBytes(be).second is ElfNeededPatcher.Result.Skipped)
    }

    @Test
    fun skipsWhenStringSharedWithSoname() {
        val orig = fixture("libadrenotools.elf")
        val bb = ByteBuffer.wrap(orig).order(ByteOrder.LITTLE_ENDIAN)
        // Find the libandroid NEEDED entry's string offset and turn the DT_NULL-adjacent slot... simpler: add a SONAME by rewriting an existing DT_NEEDED other than libandroid.
        val shoff = bb.getLong(40).toInt()
        val shentsize = bb.getShort(58).toInt()
        val shnum = bb.getShort(60).toInt()
        for (i in 0 until shnum) {
            val h = shoff + i * shentsize
            if (bb.getInt(h + 4) != 6) continue
            val off = bb.getLong(h + 24).toInt()
            val s = shoff + bb.getInt(h + 40) * shentsize
            val strOff = bb.getLong(s + 24).toInt()
            var p = off
            var androidVal = -1L
            var other = -1
            while (bb.getLong(p) != 0L) {
                if (bb.getLong(p) == 1L) {
                    val v = bb.getLong(p + 8)
                    val e = strOff + v.toInt()
                    if (String(orig, e, 13) == "libandroid.so") androidVal = v else other = p
                }
                p += 16
            }
            assertTrue(androidVal >= 0 && other >= 0)
            bb.putLong(other, 14L) // DT_SONAME
            bb.putLong(other + 8, androidVal)
        }
        val result = ElfNeededPatcher.patchBytes(orig).second
        assertTrue(result.toString(), result is ElfNeededPatcher.Result.Skipped)
    }
    @Test
    fun skipsWhenVersionNeedsNamesLibandroid() {
        val orig = fixture("libhook_impl.elf")
        val bb = ByteBuffer.wrap(orig).order(ByteOrder.LITTLE_ENDIAN)
        val shoff = bb.getLong(40).toInt()
        val shentsize = bb.getShort(58).toInt()
        val shnum = bb.getShort(60).toInt()
        val sec = (0 until shnum).map { shoff + it * shentsize }
        val dyn = sec.first { bb.getInt(it + 4) == 6 }
        val strOff = bb.getLong(shoff + bb.getInt(dyn + 40) * shentsize + 24).toInt()
        var p = bb.getLong(dyn + 24).toInt()
        var androidVal = -1L
        while (bb.getLong(p) != 0L) {
            if (bb.getLong(p) == 1L && String(orig, strOff + bb.getLong(p + 8).toInt(), 13) == "libandroid.so") androidVal = bb.getLong(p + 8)
            p += 16
        }
        assertTrue(androidVal >= 0)
        // Point the first version-needs entry's file name at the libandroid.so string.
        val verneed = sec.first { bb.getInt(it + 4) == 0x6ffffffe }
        bb.putInt(bb.getLong(verneed + 24).toInt() + 4, androidVal.toInt())
        val (out, result) = ElfNeededPatcher.patchBytes(orig)
        assertTrue(result.toString(), result is ElfNeededPatcher.Result.Skipped)
        assertArrayEquals(orig, out)
    }
}
