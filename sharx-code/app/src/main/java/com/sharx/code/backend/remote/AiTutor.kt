package com.sharx.code.backend.remote

import com.sharx.code.backend.model.ExerciseFeedback
import com.sharx.code.backend.model.LanguageGroup
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.Lesson
import com.sharx.code.backend.model.LibraryItem
import com.sharx.code.backend.model.LibrarySnapshot
import com.sharx.code.backend.model.RunResult
import com.sharx.code.backend.model.RunSource
import com.sharx.code.backend.model.RunnerKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fitur AI berbasis Google AI Studio: jalankan kode, jelaskan, cek latihan, update library & materi. */
class AiTutor(private val client: GeminiClient) {

    suspend fun runCode(language: LanguageInfo, code: String): RunResult {
        val system = """
            Kamu adalah mesin eksekusi kode di aplikasi belajar SHARX CODE.
            Tiru runtime/compiler ${language.name} ${language.version} seakurat mungkin, baris demi baris.
            Jangan memperbaiki kode diam-diam. Jika ada error kompilasi atau runtime, tulis pesan error yang realistis
            di stderr dan exitCode bukan 0. Jika kode membaca input, anggap input kosong.
            Jika kode membuat antarmuka (UI) seperti Flutter, SwiftUI, Jetpack Compose, Android View, atau GUI lain,
            isi visualHtml dengan dokumen HTML+CSS mandiri (tanpa skrip/berkas eksternal) yang meniru tampilan hasilnya
            di layar ponsel. Selain itu visualHtml berupa string kosong.
            note: satu kalimat singkat Bahasa Indonesia tentang apa yang terjadi.
        """.trimIndent()
        val prompt = "Bahasa: ${language.name}\nJalankan kode berikut:\n```${language.ext}\n$code\n```"
        val schema = Schema.obj(
            "stdout" to Schema.str(),
            "stderr" to Schema.str(),
            "exitCode" to Schema.int(),
            "visualHtml" to Schema.str(),
            "note" to Schema.str(),
        )
        val obj = client.extractJson(client.generate(prompt, system, schema, temperature = 0.1).text)
        return RunResult(
            stdout = obj.str("stdout"),
            stderr = obj.str("stderr"),
            exitCode = obj.int("exitCode") ?: 0,
            visualHtml = obj.str("visualHtml"),
            note = obj.str("note"),
            source = RunSource.AI,
        )
    }

    suspend fun explain(language: LanguageInfo, code: String, question: String = ""): String {
        val system = """
            Kamu tutor pemrograman yang sabar untuk pemula di aplikasi SHARX CODE. Jawab dalam Bahasa Indonesia
            yang santai tapi tepat. Format: Markdown sederhana (judul ##, daftar -, **tebal**, `kode`, blok ```).
            Jelaskan baris penting, konsep yang dipakai, dan 1 tips praktik terbaik. Maksimal 250 kata.
        """.trimIndent()
        val ask = question.ifBlank { "Jelaskan kode ini langkah demi langkah." }
        val prompt = "Bahasa: ${language.name}\nPertanyaan: $ask\n```${language.ext}\n$code\n```"
        return client.generate(prompt, system, jsonMode = false, temperature = 0.5).text.trim()
    }

    suspend fun checkExercise(language: LanguageInfo, lesson: Lesson, code: String): ExerciseFeedback {
        val system = """
            Kamu penilai latihan coding untuk pemula. Nilai apakah kode memenuhi soal latihan.
            Toleran terhadap gaya penulisan; fokus pada kebenaran logika dan sintaks ${language.name}.
            feedback: Bahasa Indonesia, ramah, maksimal 80 kata. solution: contoh jawaban singkat yang benar.
        """.trimIndent()
        val prompt = """
            Materi: ${lesson.title}
            Soal latihan: ${lesson.exercise}
            Jawaban siswa (${language.name}):
            ```${language.ext}
            $code
            ```
        """.trimIndent()
        val schema = Schema.obj("correct" to Schema.bool(), "feedback" to Schema.str(), "solution" to Schema.str())
        val obj = client.extractJson(client.generate(prompt, system, schema, temperature = 0.2).text)
        return ExerciseFeedback(obj.bool("correct"), obj.str("feedback"), obj.str("solution"))
    }

    /**
     * Sinkron versi & library terbaru untuk satu kelompok (UI/Backend).
     * Pertama mencoba grounding Google Search agar datanya terkini; jika tidak didukung, pakai JSON mode.
     */
    suspend fun fetchLibraries(group: LanguageGroup, languages: List<LanguageInfo>): List<LibrarySnapshot> {
        if (languages.isEmpty()) return emptyList()
        val today = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("id-ID")).format(Date())
        val list = languages.joinToString("\n") { "- id=${it.id}; nama=${it.name}; fokus=${it.tag}" }
        val system = """
            Kamu kurator ekosistem pemrograman untuk aplikasi belajar SHARX CODE (kelompok ${group.label}).
            Untuk setiap bahasa, berikan versi stabil terbaru, ringkasan perubahan penting (1 kalimat Bahasa Indonesia),
            dan 6 library/framework/tool paling populer & relevan saat ini beserta versi stabil terbarunya,
            deskripsi singkat Bahasa Indonesia, dan perintah instalasi.
            Jawab HANYA dengan JSON: {"languages":[{"id":"","latestVersion":"","releaseNote":"",
            "libraries":[{"name":"","version":"","description":"","install":""}]}]}
        """.trimIndent()
        val prompt = "Hari ini $today. Periksa data terbaru untuk bahasa berikut:\n$list"
        val schema = Schema.obj(
            "languages" to Schema.arr(
                Schema.obj(
                    "id" to Schema.str(),
                    "latestVersion" to Schema.str(),
                    "releaseNote" to Schema.str(),
                    "libraries" to Schema.arr(
                        Schema.obj(
                            "name" to Schema.str(),
                            "version" to Schema.str(),
                            "description" to Schema.str(),
                            "install" to Schema.str(),
                        ),
                    ),
                ),
            ),
        )
        val answer = runCatching { client.generate(prompt, system, useSearch = true, temperature = 0.2) }
            .recoverCatching { error ->
                if (error is GeminiException && error.code in listOf(401, 403, 429)) throw error
                client.generate(prompt, system, schema, temperature = 0.2)
            }.getOrThrow()
        val root = client.extractJson(answer.text)
        val now = System.currentTimeMillis()
        val ids = languages.map { it.id }.toSet()
        return root["languages"]?.jsonArray.orEmpty().mapNotNull { element ->
            val obj = element.jsonObject
            val id = obj.str("id").lowercase()
            if (id !in ids) return@mapNotNull null
            LibrarySnapshot(
                languageId = id,
                latestVersion = obj.str("latestVersion"),
                releaseNote = obj.str("releaseNote"),
                libraries = obj["libraries"]?.jsonArray.orEmpty().map { it.jsonObject.toLibrary() }
                    .filter { it.name.isNotBlank() },
                updatedAt = now,
                grounded = answer.grounded,
            )
        }
    }

    /** Membuat satu pelajaran baru yang melanjutkan kurikulum. */
    suspend fun generateLesson(language: LanguageInfo, existingTitles: List<String>, topic: String = ""): Lesson {
        val codeRule = when (language.runner) {
            RunnerKind.HTML -> "code berisi dokumen HTML lengkap yang bisa dirender langsung."
            RunnerKind.CSS -> "code berisi CSS saja; html berisi isi <body> yang memakai CSS tersebut."
            RunnerKind.JAVASCRIPT -> "code berisi JavaScript yang berjalan di browser (boleh memakai elemen <div id=\"app\">)."
            RunnerKind.CONSOLE -> "code berisi program lengkap yang bisa dijalankan; output = keluaran konsol persis."
        }
        val previewRule = if (language.group == LanguageGroup.UI && language.runner == RunnerKind.CONSOLE) {
            "Jika materi tentang UI, isi preview dengan HTML+CSS mandiri yang meniru tampilan UI di ponsel."
        } else {
            "preview boleh kosong."
        }
        val system = """
            Kamu penulis kurikulum pemrograman SHARX CODE. Tulis materi Bahasa Indonesia yang jelas untuk pelajar,
            dengan contoh kode yang benar, ringkas (maks 40 baris), dan memakai versi ${language.name} terbaru.
            level salah satu: Dasar, Menengah, Lanjut, Proyek. explanation: Markdown sederhana 80-180 kata.
            $codeRule $previewRule exercise: 1 soal latihan singkat.
        """.trimIndent()
        val prompt = buildString {
            append("Bahasa: ${language.name} (${language.tag}).\n")
            append("Materi yang sudah ada:\n")
            existingTitles.forEach { append("- ").append(it).append('\n') }
            if (topic.isNotBlank()) {
                append("Buat pelajaran baru dengan topik: $topic\n")
            } else {
                append("Buat 1 pelajaran baru yang belum ada di daftar: topik lanjutan, praktik industri, atau fitur/library terbaru.\n")
            }
        }
        val schema = Schema.obj(
            "title" to Schema.str(),
            "level" to Schema.str(),
            "summary" to Schema.str(),
            "explanation" to Schema.str(),
            "code" to Schema.str(),
            "output" to Schema.str(),
            "html" to Schema.str(),
            "preview" to Schema.str(),
            "exercise" to Schema.str(),
        )
        val obj = client.extractJson(client.generate(prompt, system, schema, temperature = 0.7).text)
        val now = System.currentTimeMillis()
        return Lesson(
            id = "ai-$now",
            title = obj.str("title").ifBlank { "Materi AI" },
            level = obj.str("level").ifBlank { "Lanjut" },
            summary = obj.str("summary"),
            explanation = obj.str("explanation"),
            code = obj.str("code"),
            output = obj.str("output"),
            html = obj.str("html"),
            preview = obj.str("preview"),
            exercise = obj.str("exercise"),
            source = "ai",
            createdAt = now,
        )
    }

    private fun JsonObject.toLibrary() = LibraryItem(
        name = str("name"),
        version = str("version"),
        description = str("description"),
        install = str("install"),
    )
}
