package app.gamenative.utils

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Cases ported from DroidDeck SecondaryLibraryTest (GPL-3.0),
// https://github.com/Droid-Deck/DroidDeck/pull/757
class RawStoragePathTest {
    private fun tempDir(): File = Files.createTempDirectory("raw-storage").toFile().also { it.deleteOnExit() }

    @Test
    fun symlinkAliasIsSelected() {
        val real = tempDir()
        val library = File(tempDir(), "library")
        Files.createSymbolicLink(library.toPath(), real.toPath())

        val result = RawStoragePath.verifiedAlias(library, real)

        assertEquals(real, result)
        assertTrue("probe file must be removed", real.listFiles()!!.isEmpty())
    }

    @Test
    fun deniedAliasFallsBackBeforeAnyProbeFileExists() {
        val real = tempDir()
        val library = File(tempDir(), "library")
        Files.createSymbolicLink(library.toPath(), real.toPath())
        var asked: File? = null

        val result = RawStoragePath.verifiedAlias(library, real) {
            asked = it
            false
        }

        assertEquals(library, result)
        assertEquals(real, asked)
        assertTrue("no probe file may be created when access is denied", real.listFiles()!!.isEmpty())
    }

    @Test
    fun unrelatedDirectoryIsRejected() {
        val library = tempDir()
        val unrelated = tempDir()

        val result = RawStoragePath.verifiedAlias(library, unrelated)

        assertEquals(library, result)
        assertTrue(unrelated.listFiles()!!.isEmpty())
        assertTrue(library.listFiles()!!.isEmpty())
    }

    @Test
    fun missingCandidateFallsBack() {
        val library = tempDir()
        assertEquals(library, RawStoragePath.verifiedAlias(library, File(library, "nope")))
    }

    @Test
    fun sdCardPathMapsToRawMount() {
        assertEquals("/mnt/media_rw/0015-1044", RawStoragePath.candidateFor("/storage/0015-1044"))
        assertEquals("/mnt/media_rw/0015-1044", RawStoragePath.candidateFor("/storage/0015-1044/"))
        assertEquals(
            "/mnt/media_rw/0015-1044/Games/Steam/steamapps/common/DREDGE",
            RawStoragePath.candidateFor("/storage/0015-1044/Games/Steam/steamapps/common/DREDGE"),
        )
        assertEquals("0015-1044", RawStoragePath.volumeUuid("/storage/0015-1044/Games"))
    }

    @Test
    fun otherPathsAreNeverMapped() {
        assertNull(RawStoragePath.candidateFor("/storage/emulated/0/Download"))
        assertNull(RawStoragePath.candidateFor("/storage/emulated"))
        assertNull(RawStoragePath.candidateFor("/storage/self/primary"))
        assertNull(RawStoragePath.candidateFor("/storage/"))
        assertNull(RawStoragePath.candidateFor("/storage"))
        assertNull(RawStoragePath.candidateFor("/storage/../data"))
        assertNull(RawStoragePath.candidateFor("/storage/0015-1044/../emulated/0"))
        assertNull(RawStoragePath.candidateFor("/data/data/app.gamenative/Steam"))
        assertNull(RawStoragePath.candidateFor("/mnt/media_rw/0015-1044/Games"))
        assertNull(RawStoragePath.candidateFor("storage/0015-1044"))
    }

    @Test
    fun rawPathsAreRecognisedAndLeftAlone() {
        assertTrue(RawStoragePath.isRawPath("/mnt/media_rw/0015-1044/Games"))
        assertEquals("/mnt/media_rw/0015-1044/Games", RawStoragePath.rawPathFor("/mnt/media_rw/0015-1044/Games"))
        assertEquals("/storage/emulated/0/Download", RawStoragePath.rawPathFor("/storage/emulated/0/Download"))
    }
}
