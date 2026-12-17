package com.sharx.code.backend.model

import kotlinx.serialization.Serializable

/** Kelompok besar bahasa: UI (frontend & mobile) atau Backend (server, sistem, data). */
@Serializable
enum class LanguageGroup(val label: String, val subtitle: String) {
    UI("UI", "Frontend, Web & Mobile"),
    BACKEND("Backend", "Server, Sistem, Data & Scripting"),
}

/** Cara hasil kode ditampilkan di panel Visual. */
@Serializable
enum class RunnerKind {
    /** Kode adalah dokumen HTML lengkap, dirender langsung. */
    HTML,

    /** Kode adalah CSS, dirender bersama kerangka HTML pelajaran. */
    CSS,

    /** Kode JavaScript dijalankan sungguhan di WebView (console + DOM). */
    JAVASCRIPT,

    /** Output konsol terverifikasi; kode yang diubah dijalankan oleh AI (Gemini). */
    CONSOLE,
}

@Serializable
data class LibraryItem(
    val name: String,
    val version: String = "",
    val description: String = "",
    val install: String = "",
)

@Serializable
data class LanguageInfo(
    val id: String,
    val name: String,
    val group: LanguageGroup,
    val tag: String,
    val icon: String,
    val color: String,
    val version: String,
    val runner: RunnerKind,
    val ext: String,
    val description: String,
    val libraries: List<LibraryItem> = emptyList(),
    val lessonCount: Int = 0,
)

@Serializable
data class Lesson(
    val id: String,
    val title: String,
    val level: String,
    val summary: String = "",
    val explanation: String,
    val code: String,
    val output: String = "",
    /** Kerangka HTML untuk pelajaran CSS. */
    val html: String = "",
    /** Pratinjau visual HTML (mis. tampilan widget Flutter/SwiftUI/Compose). */
    val preview: String = "",
    val exercise: String = "",
    /** "builtin" untuk materi bawaan, "ai" untuk materi hasil Google AI Studio. */
    val source: String = "builtin",
    val createdAt: Long = 0,
)

@Serializable
data class CurriculumIndex(
    val version: Int,
    val generated: String,
    val languages: List<LanguageInfo>,
)

@Serializable
data class Curriculum(
    val language: String,
    val lessons: List<Lesson>,
)

/** Info library terbaru suatu bahasa, hasil sinkronisasi Gemini. */
@Serializable
data class LibrarySnapshot(
    val languageId: String,
    val latestVersion: String = "",
    val releaseNote: String = "",
    val libraries: List<LibraryItem> = emptyList(),
    val updatedAt: Long = 0,
    val grounded: Boolean = false,
)

/** Semua pembaruan AI yang disimpan lokal di perangkat. */
@Serializable
data class UpdateState(
    val libraries: Map<String, LibrarySnapshot> = emptyMap(),
    val aiLessons: Map<String, List<Lesson>> = emptyMap(),
    val lastSync: Long = 0,
    val lastError: String? = null,
    val rotation: Int = 0,
)

/** Hasil menjalankan kode (asli di WebView, terverifikasi, atau disimulasikan AI). */
data class RunResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = 0,
    val visualHtml: String = "",
    val note: String = "",
    val source: RunSource = RunSource.VERIFIED,
)

enum class RunSource(val label: String) {
    VERIFIED("Output terverifikasi"),
    LIVE("Dijalankan langsung di perangkat"),
    AI("Disimulasikan Gemini AI"),
    INFO("Info"),
}

data class ExerciseFeedback(
    val correct: Boolean,
    val feedback: String,
    val solution: String,
)
