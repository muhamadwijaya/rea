package com.filatune.k2

import com.filatune.k2.ui.viewer.Shaders
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aturan GLSL ES 1.00 yang tidak terlihat di GL tiruan: uniform yang dideklarasikan di vertex DAN fragment shader
 * harus berpresisi sama. Vertex shader default highp, fragment shader kita mediump, jadi uniform bersama membuat
 * link gagal di GPU ponsel (Adreno/Mali) dan viewer jatuh ke renderer CPU yang lambat. Sumber shader juga ditulis
 * ke build/shaders untuk diperiksa dengan glslangValidator bila tersedia.
 */
class ShaderContractTest {
    private val programs = mapOf(
        "mesh" to (Shaders.MESH_VS to Shaders.MESH_FS),
        "path" to (Shaders.PATH_VS to Shaders.PATH_FS),
        "live" to (Shaders.LIVE_VS to Shaders.LIVE_FS),
        "flat" to (Shaders.FLAT_VS to Shaders.FLAT_FS),
    )

    private fun uniforms(src: String): Set<String> =
        Regex("""uniform\s+(?:(?:lowp|mediump|highp)\s+)?\w+\s+(\w+)""").findAll(src).map { it.groupValues[1] }.toSet()

    @Test
    fun noUniformIsSharedBetweenVertexAndFragmentShader() {
        val dir = File("build/shaders").apply { mkdirs() }
        for ((name, pair) in programs) {
            val (vs, fs) = pair
            File(dir, "$name.vert").writeText("#version 100\n" + vs)
            File(dir, "$name.frag").writeText("#version 100\n" + fs)
            val shared = uniforms(vs) intersect uniforms(fs)
            assertTrue("program $name: uniform $shared ada di kedua shader (presisi berbeda → link gagal di GPU)", shared.isEmpty())
            assertTrue("program $name: fragment shader tanpa presisi default", fs.contains("precision mediump float;"))
        }
    }
}
