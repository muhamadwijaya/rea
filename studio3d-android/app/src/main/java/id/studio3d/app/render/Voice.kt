package id.studio3d.app.render

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Narator memakai mesin Text-to-Speech bawaan ponsel: gratis dan tanpa kunci API. */
class Voice(private val context: Context) {
    suspend fun speak(lines: List<String>, language: String, pitch: Float): List<VoiceClip> {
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
