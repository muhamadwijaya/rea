package com.sharx.code

import com.sharx.code.backend.model.Curriculum
import com.sharx.code.backend.model.CurriculumIndex
import com.sharx.code.backend.model.RunnerKind
import com.sharx.code.backend.runner.WebDocuments
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Menulis setiap dokumen panel Visual (HTML/CSS/JavaScript dan pratinjau UI) persis seperti
 * yang dibuat aplikasi, ke app/build/webdocs, agar bisa diperiksa di browser sungguhan.
 */
class WebDocumentsExportTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val assets = File("src/main/assets/curriculum")
    private val outDir = File("build/webdocs")

    @Test
    fun exportVisualDocuments() {
        outDir.deleteRecursively()
        outDir.mkdirs()
        val index = json.decodeFromString<CurriculumIndex>(File(assets, "index.json").readText())
        var written = 0
        for (language in index.languages) {
            val curriculum = json.decodeFromString<Curriculum>(File(assets, "${language.id}.json").readText())
            for (lesson in curriculum.lessons) {
                val document = when {
                    language.runner != RunnerKind.CONSOLE -> WebDocuments.build(language.runner, lesson.code, lesson.html)
                    lesson.preview.isNotBlank() -> WebDocuments.wrapPreview(lesson.preview)
                    else -> continue
                }
                File(outDir, "${language.id}--${lesson.id}.html").writeText(document)
                written++
            }
        }
        assertTrue("tidak ada dokumen visual", written > 0)
    }
}
