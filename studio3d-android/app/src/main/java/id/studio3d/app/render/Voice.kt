package id.studio3d.app.render

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import id.studio3d.app.agents.Gemini
import id.studio3d.app.core.ChannelSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Narator: suara AI Gemini, lalu suara bawaan ponsel bila Gemini tidak tersedia. */
class Voice(private val context: Context, private val gemini: Gemini, private val log: (String) -> Unit) {
    suspend fun speak(lines: List<String>, language: String, settings: ChannelSettings): List<VoiceClip> {
        if (gemini.ready) {
            try {
                // Satu permintaan untuk seluruh naskah: hemat jatah gratis dan nadanya menyambung antarbaris.
                val wav = gemini.speak(
                    lines.joinToString(" <long pause> "), settings.voice,
                    "$language, seperti kreator video pendek: ${settings.tone.ifBlank { "ceria dan energik" }}, tempo agak cepat",
                )
                return Audio.split(Audio.readWav(wav), lines).map { VoiceClip(it, true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("${e.message}. Video ini memakai suara bawaan ponsel.")
            }
        }
        val clips = phone(lines, language, settings.voicePitch)
        if (clips.none { it.voiced }) log("Tidak ada suara: isi kunci Google AI Studio di Pengaturan, atau pasang suara $language lewat Setelan > Text-to-speech.")
        return clips
    }

    private suspend fun phone(lines: List<String>, language: String, pitch: Float): List<VoiceClip> {
        val ready = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        try {
            val ok = withTimeoutOrNull(20_000) { ready.await() } == true &&
                tts.setLanguage(localeOf(language)) >= TextToSpeech.LANG_AVAILABLE
            if (!ok) return lines.map(::silent)
            tts.setPitch(pitch)
            tts.setSpeechRate(1.12f)
            val waits = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit
                override fun onDone(id: String) { waits[id]?.complete(true) }
                @Suppress("OVERRIDE_DEPRECATION") override fun onError(id: String) { waits[id]?.complete(false) }
                override fun onError(id: String, code: Int) { waits[id]?.complete(false) }
            })
            return lines.mapIndexed { i, line ->
                val file = File.createTempFile("suara", ".wav", context.cacheDir)
                try {
                    val done = CompletableDeferred<Boolean>().also { waits["$i"] = it }
                    val started = tts.synthesizeToFile(line, null, file, "$i") == TextToSpeech.SUCCESS
                    if (started && withTimeoutOrNull(60_000) { done.await() } == true) {
                        runCatching { VoiceClip(Audio.readWav(file), true) }.getOrElse { silent(line) }
                    } else silent(line)
                } finally {
                    file.delete()
                }
            }
        } finally {
            tts.shutdown()
        }
    }

    companion object {
        fun localeOf(language: String): Locale = when {
            language.contains("Inggris") -> Locale.US
            language.contains("Melayu") -> Locale("ms", "MY")
            else -> Locale("id", "ID")
        }

        fun silent(line: String) = VoiceClip(FloatArray((line.split(" ").size / 2.6f * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)), false)
    }
}
