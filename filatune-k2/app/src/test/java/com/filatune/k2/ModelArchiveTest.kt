package com.filatune.k2

import com.filatune.k2.backend.slicer.MeshFormatException
import com.filatune.k2.backend.slicer.ModelArchive
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class ModelArchiveTest {
    private val dir: File = Files.createTempDirectory("archive").toFile()

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun zip(name: String, vararg files: Pair<String, String>, stored: Boolean = false): File {
        val f = File(dir, name)
        ZipOutputStream(FileOutputStream(f)).use { z ->
            for ((entry, body) in files) {
                val bytes = body.toByteArray()
                val e = ZipEntry(entry)
                if (stored) {
                    e.method = ZipEntry.STORED
                    e.size = bytes.size.toLong()
                    e.crc = CRC32().also { it.update(bytes) }.value
                }
                z.putNextEntry(e)
                z.write(bytes)
                z.closeEntry()
            }
        }
        return f
    }

    @Test
    fun plainModelFilePassesThrough() {
        val stl = File(dir, "x.tmp").apply { writeText("solid a\nendsolid a\n") }
        val r = ModelArchive.models(stl, "part.stl")
        assertEquals(1, r.size)
        assertEquals("part.stl", r[0].name)
        assertNull(r[0].zipName)
        assertSame(stl, ModelArchive.extract(stl, r[0], File(dir, "unused")))
    }

    @Test
    fun zipOfModelsListsOnlyModelFilesAndExtractsOne() {
        val archive = zip(
            "model_files.zip",
            "files/b_body.STL" to "solid b",
            "files/a_lid.3mf" to "x",
            "images/photo.jpg" to "jpg",
            "README.txt" to "hi",
            "__MACOSX/files/._b_body.STL" to "junk",
            "files/.hidden.stl" to "junk",
            "c.obj" to "v 0 0 0",
        )
        val r = ModelArchive.models(archive, "model_files.zip")
        assertEquals(listOf("a_lid.3mf", "b_body.STL", "c.obj"), r.map { it.name })
        assertEquals(7L, r[1].size)
        val out = ModelArchive.extract(archive, r[1], File(dir, "out/b.stl"))
        assertEquals("solid b", out.readText())
    }

    @Test
    fun threeMfPackageIsKeptWhole() {
        val archive = zip("project.zip", "[Content_Types].xml" to "<Types/>", "3D/3dmodel.model" to "<model/>", "Metadata/plate_1.png" to "png")
        val r = ModelArchive.models(archive, "project.zip")
        assertEquals(1, r.size)
        assertEquals("project.3mf", r[0].name)
        assertNull(r[0].zipName)
        assertArrayEquals(archive.readBytes(), ModelArchive.extract(archive, r[0], File(dir, "unused")).readBytes())
    }

    @Test
    fun storedEntriesAndEmptyOrBrokenArchives() {
        val stored = zip("s.zip", "a.stl" to "solid a", "b.obj" to "v 1 2 3", stored = true)
        val r = ModelArchive.models(stored, "s.zip")
        assertEquals("v 1 2 3", ModelArchive.extract(stored, r[1], File(dir, "b.obj")).readText())

        assertEquals(0, ModelArchive.models(zip("docs.zip", "a.pdf" to "pdf"), "docs.zip").size)

        val broken = File(dir, "rusak.zip").apply { writeBytes(byteArrayOf(0x50, 0x4B, 3, 4, 1, 2, 3)) }
        try {
            ModelArchive.models(broken, "rusak.zip")
            fail("arsip rusak harus ditolak")
        } catch (_: MeshFormatException) {
        }
    }
}
