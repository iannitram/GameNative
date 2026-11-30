package app.gamenative.utils

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackagePathPatcherTest {
    private val from = "app.gamenative".toByteArray()
    private val to = "app.gamenat.sd".toByteArray()

    @Test
    fun replacesEveryOccurrence() {
        val input = "x/data/data/app.gamenative/files\u0000app.gamenative\u0000".toByteArray()
        val out = PackagePathPatcher.replaceAll(input, from, to)
        assertArrayEquals("x/data/data/app.gamenat.sd/files\u0000app.gamenat.sd\u0000".toByteArray(), out)
    }

    @Test
    fun patchesXorEncodedName() {
        val enc = PackagePathPatcher.xor(from, PackagePathPatcher.REDIRECT_XOR_KEY)
        val input = "/data/data/app.gamenative/x\u0000".toByteArray() + enc
        val out = PackagePathPatcher.patchBytes(input, "app.gamenative", "app.gamenat.sd")!!
        val expected = "/data/data/app.gamenat.sd/x\u0000".toByteArray() + PackagePathPatcher.xor(to, PackagePathPatcher.REDIRECT_XOR_KEY)
        assertArrayEquals(expected, out)
        assertArrayEquals("app.gamenat.sd".toByteArray(), PackagePathPatcher.xor(out.copyOfRange(out.size - 14, out.size), 0x5A))
    }

    @Test
    fun returnsNullWhenNothingMatches() {
        assertNull(PackagePathPatcher.replaceAll("app.gamenativ".toByteArray(), from, to))
    }

    @Test
    fun handlesMatchAtEnd() {
        val out = PackagePathPatcher.replaceAll("aaapp.gamenative".toByteArray(), from, to)
        assertArrayEquals("aaapp.gamenat.sd".toByteArray(), out)
    }

    @Test
    fun patchesImageFsLibrariesOnceAndKeepsSize() {
        val dir = Files.createTempDirectory("ppp").toFile()
        val lib = File(dir, "imagefs/usr/lib/libredirect.so").apply { parentFile!!.mkdirs() }
        lib.writeBytes("\u007fELF/data/data/app.gamenative/cache".toByteArray())
        val other = File(dir, "imagefs/usr/lib/libplain.so").apply { writeBytes("nothing".toByteArray()) }
        val size = lib.length()

        assertEquals(1, PackagePathPatcher.patchImageFs(dir, "app.gamenat.sd"))
        assertEquals("\u007fELF/data/data/app.gamenat.sd/cache", lib.readText())
        assertEquals(size, lib.length())
        assertEquals("nothing", other.readText())
        assertEquals(0, PackagePathPatcher.patchImageFs(dir, "app.gamenat.sd"))
        dir.deleteRecursively()
    }

    @Test
    fun leavesFilesAloneForStoreOrOtherLengthNames() {
        val dir = Files.createTempDirectory("ppp").toFile()
        val lib = File(dir, "imagefs/usr/lib/libredirect.so").apply { parentFile!!.mkdirs() }
        lib.writeBytes("app.gamenative".toByteArray())
        assertEquals(0, PackagePathPatcher.patchImageFs(dir, "app.gamenative"))
        assertEquals(0, PackagePathPatcher.patchImageFs(dir, "app.gamenative.sdfast"))
        assertEquals("app.gamenative", lib.readText())
        dir.deleteRecursively()
    }

    @Test
    fun coversSharedProtonLibsAndSkipsPrefixes() {
        val dir = Files.createTempDirectory("ppp").toFile()
        val ntdll = File(dir, "imagefs_shared/proton/p/lib/wine/aarch64-unix/ntdll.so").apply { parentFile!!.mkdirs() }
        ntdll.writeBytes("/data/data/app.gamenative/files/imagefs/".toByteArray())
        val versioned = File(dir, "imagefs/usr/lib/libfoo.so.1").apply { parentFile!!.mkdirs() }
        versioned.writeBytes("app.gamenative".toByteArray())
        val prefix = File(dir, "imagefs/home/xuser/.wine/x.so").apply { parentFile!!.mkdirs() }
        prefix.writeBytes("app.gamenative".toByteArray())

        assertEquals(2, PackagePathPatcher.patchImageFs(dir, "app.gamenat.sd"))
        assertEquals("/data/data/app.gamenat.sd/files/imagefs/", ntdll.readText())
        assertEquals("app.gamenat.sd", versioned.readText())
        assertEquals("app.gamenative", prefix.readText())
        dir.deleteRecursively()
    }
}
