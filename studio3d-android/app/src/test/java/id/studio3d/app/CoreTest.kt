package id.studio3d.app

import id.studio3d.app.agents.jsonSchemaOf
import id.studio3d.app.core.*
import id.studio3d.app.render.Audio
import id.studio3d.app.render.SAMPLE_RATE
import id.studio3d.app.render.PropFactory
import id.studio3d.app.render.timeWords
import id.studio3d.app.social.TikTokApi
import id.studio3d.app.trend.TrendSources
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZoneId
import java.time.ZonedDateTime

class CoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun ms(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun `slot berikutnya mengikuti jam terbaik dan melewati yang sudah dipakai`() {
        val scores = listOf(HourScore(5, 20, 90), HourScore(5, 9, 80), HourScore(5, 13, 10), HourScore(6, 8, 99))
        // 25 Desember 2026 adalah Jumat (5).
        assertEquals(ms(25, 20), Schedule.nextSlot(ms(25, 10), scores, 2, emptySet(), zone))
        assertEquals(ms(26, 8), Schedule.nextSlot(ms(25, 10), scores, 2, setOf(ms(25, 20)), zone))
        assertEquals(ms(25, 19), Schedule.nextSlot(ms(25, 10), emptyList(), 1, emptySet(), zone))
    }

    @Test fun `data nyata menggeser skor jam`() {
        fun live(h: Int, v: Long) = Job("$h$v", Platform.TIKTOK, 0, 0, Stage.LIVE, publishedAt = ms(25, h), metrics = Metrics(views = v, at = 1))
        val research = listOf(HourScore(5, 12, 80), HourScore(5, 20, 60))
        val out = Schedule.blend(research, List(10) { live(20, 1000) } + List(10) { live(12, 10) }, zone)
        assertTrue(out.first { it.hour == 20 }.score > out.first { it.hour == 12 }.score)
        assertEquals(research, Schedule.blend(research, emptyList(), zone))
    }

    @Test fun `skema structured output menutup properti tambahan`() {
        val s = jsonSchemaOf(Storyboard.serializer().descriptor)
        assertEquals(false, s["additionalProperties"])
        assertEquals(listOf("music", "shots"), s["required"])
        @Suppress("UNCHECKED_CAST") val shot = ((s["properties"] as Map<String, Map<String, Any>>)["shots"]!!["items"] as Map<String, Map<String, Any>>)["properties"]!!
        assertTrue((shot["setting"] as Map<*, *>)["enum"].toString().contains("LUAR_ANGKASA"))
    }

    @Test fun `state bertahan setelah dibuka ulang dan berkas rusak tidak dibuang`() {
        val f = tmp.newFile().also { it.delete() }
        Store(f).update { it.withChannel(Platform.TIKTOK) { c -> c.copy(accountName = "robo") } }
        assertEquals("robo", Store(f).state.value.channel(Platform.TIKTOK).accountName)
        f.writeText("{rusak")
        assertEquals(37, Store(f).state.value.staff.size)
        assertEquals("{rusak", java.io.File(f.path + ".rusak").readText())
    }

    @Test fun `wav stereo 24 kHz dibaca dan diubah ke 48 kHz`() {
        val n = 2400
        val b = ByteBuffer.allocate(44 + n * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x46464952).putInt(0).putInt(0x45564157).putInt(0x20746D66).putInt(16).putShort(1).putShort(2).putInt(24000).putInt(96000).putShort(4).putShort(16)
        b.putInt(0x61746164).putInt(-1)
        repeat(n) { b.putShort(16384).putShort(0) }
        val x = Audio.readWav(tmp.newFile().apply { writeBytes(b.array()) })
        assertEquals(4800, x.size)
        assertEquals(0.25f, x[100], 0.001f)
    }

    @Test fun `musik dan campuran tidak pecah`() {
        for (m in MusicMood.entries) {
            val music = Audio.music(m, SAMPLE_RATE * 5, 1)
            assertTrue(music.maxOf { kotlin.math.abs(it) } in 0.1f..1.2f)
            assertTrue(Audio.mix(FloatArray(music.size), music).all { it in -1f..1f })
        }
    }

    @Test fun `waktu kata menutup seluruh durasi`() {
        val w = timeWords("Halo dunia, ini uji", 2f)
        assertEquals(4, w.size); assertEquals(0f, w[0].start); assertEquals(2f, w.last().end, 0.001f)
    }

    @Test fun `semua properti menghasilkan GLB sah dengan titik terbatas`() {
        for (p in Prop.entries) {
            val b = ByteBuffer.wrap(PropFactory.build(p)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x46546C67, b.getInt(0)); assertEquals(b.limit(), b.getInt(8))
            val json = String(b.array(), 20, b.getInt(12))
            AppJson.parseToJsonElement(json)
            assertFalse(p.name, json.contains("NaN") || json.contains("Infinity"))
        }
    }

    @Test fun `rss google trends dibaca`() {
        val rss = "<rss><channel><title>x</title><item><title>Timnas &amp; Piala</title><ht:approx_traffic>2000+</ht:approx_traffic></item><item><title>Gerhana</title></item></channel></rss>"
        assertEquals(listOf("Timnas & Piala (2000+ pencarian)", "Gerhana"), TrendSources.parseTrends(rss))
    }

    @Test fun `pkce tiktok memakai hex`() = assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TikTokApi.hexSha256("abc"))
}
