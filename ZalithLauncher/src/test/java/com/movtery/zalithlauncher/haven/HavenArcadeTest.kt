package com.movtery.zalithlauncher.haven

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HavenArcadeTest {
    private fun zip(vararg names: String): File {
        val f = File.createTempFile("map", ".zip")
        ZipOutputStream(f.outputStream()).use { z -> names.forEach { z.putNextEntry(ZipEntry(it)); z.write(1); z.closeEntry() } }
        return f
    }

    @Test
    fun newestReleaseSkipsSnapshots() {
        assertEquals("1.21.11", HavenArcade.newestRelease(listOf("1.20.1", "1.21.11", "1.21.2", "26.4-snapshot-1", "Forge")))
        assertEquals(null, HavenArcade.newestRelease(listOf("Fabric")))
        assertEquals("1.21.11", HavenArcade.phoneVersion(listOf("26.3", "1.21.11", "1.20.1")))
        assertEquals("26.3", HavenArcade.phoneVersion(listOf("26.3", "26.2")))
    }

    @Test
    fun unpacksTheWorldRootAndBlocksZipSlip() {
        val saves = Files.createTempDirectory("saves").toFile()
        val z = zip("__MACOSX/Lucky/level.dat", "Lucky Race/level.dat", "Lucky Race/region/r.0.0.mca", "Lucky Race/backup/level.dat", "Lucky Race/../../evil.txt", "readme.txt")
        assertEquals("Lucky Race", HavenArcade.unpackWorld(z, saves, "x"))
        assertTrue(File(saves, "Lucky Race/region/r.0.0.mca").exists())
        assertTrue(File(saves, "Lucky Race/backup/level.dat").exists())
        assertFalse(File(saves.parentFile, "evil.txt").exists())
        // a second copy gets a free name; a world at the zip root is named after the map
        assertEquals("Lucky Race (2)", HavenArcade.unpackWorld(z, saves, "x"))
        assertEquals("Parkur_ Pro", HavenArcade.unpackWorld(zip("level.dat"), saves, "§aParkur: Pro"))
        saves.deleteRecursively()
    }
}
