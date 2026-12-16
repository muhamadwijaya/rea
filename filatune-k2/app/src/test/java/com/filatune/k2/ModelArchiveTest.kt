package com.filatune.k2

import com.filatune.k2.backend.slicer.ModelArchive
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelArchiveTest {
    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, body) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(body.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun plainModelFilePassesThrough() {
        val stl = "solid a\nendsolid a\n".toByteArray()
        val r = ModelArchive.models("part.stl", stl)
        assertEquals(1, r.size)
        assertEquals("part.stl", r[0].name)
        assertArrayEquals(stl, r[0].bytes)
    }

    @Test
    fun zipOfModelsListsOnlyModelFiles() {
        val bytes = zip(
            "files/b_body.STL" to "solid b",
            "files/a_lid.3mf" to "x",
            "images/photo.jpg" to "jpg",
            "README.txt" to "hi",
            "__MACOSX/files/._b_body.STL" to "junk",
            "files/.hidden.stl" to "junk",
            "c.obj" to "v 0 0 0",
        )
        val r = ModelArchive.models("model_files.zip", bytes)
        assertEquals(listOf("a_lid.3mf", "b_body.STL", "c.obj"), r.map { it.name })
        assertEquals("solid b", String(r[1].bytes))
    }

    @Test
    fun threeMfPackageIsKeptWhole() {
        val bytes = zip("[Content_Types].xml" to "<Types/>", "3D/3dmodel.model" to "<model/>", "Metadata/plate_1.png" to "png")
        val r = ModelArchive.models("project.zip", bytes)
        assertEquals(1, r.size)
        assertEquals("project.3mf", r[0].name)
        assertArrayEquals(bytes, r[0].bytes)
    }

    @Test
    fun zipWithoutModelsIsEmpty() {
        assertEquals(0, ModelArchive.models("docs.zip", zip("a.pdf" to "pdf")).size)
    }
}
