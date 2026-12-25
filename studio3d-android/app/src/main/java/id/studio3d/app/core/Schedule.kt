package id.studio3d.app.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

object Schedule {
    /** Dipakai sebelum riset jam pertama selesai. */
    private val fallbackHours = listOf(19, 12, 17, 21, 7)

    /**
     * Menggabungkan perkiraan agen dengan performa nyata. Bobot data nyata naik bersama jumlah video
     * (penuh pada 20 video), sehingga jadwal makin mengikuti penonton channel itu sendiri.
     */
    fun blend(research: List<HourScore>, jobs: List<Job>, zone: ZoneId): List<HourScore> {
        val live = jobs.filter { it.stage == Stage.LIVE && it.metrics.at > 0 }
        if (live.isEmpty()) return research
        val mean = live.map { it.metrics.views }.average().coerceAtLeast(1.0)
        val byHour = live.groupBy { Instant.ofEpochMilli(it.publishedAt).atZone(zone).hour }
            .mapValues { (_, js) -> (js.map { it.metrics.views }.average() / mean * 50).coerceIn(0.0, 100.0) }
        val weight = (live.size / 20.0).coerceAtMost(1.0) * 0.7
        return research.map { h ->
            val own = byHour[h.hour] ?: return@map h
            h.copy(score = (h.score * (1 - weight) + own * weight).roundToInt())
        }
    }

    fun hoursFor(day: DayOfWeek, scores: List<HourScore>, count: Int): List<Int> {
        val ranked = scores.filter { it.day == day.value }.sortedByDescending { it.score }.map { it.hour } + fallbackHours
        return ranked.distinct().take(count).sorted()
    }

    /** Slot berikutnya setelah [now] yang belum dipakai pekerjaan lain. */
    fun nextSlot(now: Long, scores: List<HourScore>, perDay: Int, taken: Set<Long>, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        for (offset in 0L..14L) {
            val date: LocalDate = today.plusDays(offset)
            for (hour in hoursFor(date.dayOfWeek, scores, perDay)) {
                val at = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
                if (at > now && at !in taken) return at
            }
        }
        error("Tidak ada slot tayang tersedia")
    }
}
