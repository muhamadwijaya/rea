package id.studio3d.app.media

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** tones: nada tiap baris, 1 berarti nada asli suara ponselnya. */
@Serializable class Speech(val lines: List<String>, val language: String, val dir: String, val tones: List<Float> = emptyList())

/** Suara bawaan ponsel, cadangan ketika suara AI Gemini tidak tersedia. */
class Narrator(private val context: Context) {
    /** Berkas WAV per baris, null bila barisnya gagal disuarakan. */
    fun speak(s: Speech): List<String?> = runBlocking {
        val ready = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        try {
            val ok = withTimeoutOrNull(20_000) { ready.await() } == true &&
                tts.setLanguage(localeOf(s.language)) >= TextToSpeech.LANG_AVAILABLE
            if (!ok) return@runBlocking s.lines.map { null }
            // Mesin sering memilih suara paling ringan sebagai bawaan; ambil yang mutunya tertinggi dan sudah terpasang.
            runCatching {
                tts.voices?.filter { it.locale.language == tts.voice?.locale?.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                    ?.maxByOrNull { it.quality * 10 + if (it.isNetworkConnectionRequired) 0 else 1 }?.let { tts.voice = it }
            }
            tts.setSpeechRate(1.05f)
            val waits = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit
                override fun onDone(id: String) { waits[id]?.complete(true) }
                @Suppress("OVERRIDE_DEPRECATION") override fun onError(id: String) { waits[id]?.complete(false) }
                override fun onError(id: String, code: Int) { waits[id]?.complete(false) }
            })
            s.lines.mapIndexed { i, line ->
                val file = File(s.dir, "$i.wav")
                val done = CompletableDeferred<Boolean>().also { waits["$i"] = it }
                tts.setPitch(s.tones.getOrElse(i) { 1f })
                val started = tts.synthesizeToFile(line, null, file, "$i") == TextToSpeech.SUCCESS
                if (started && withTimeoutOrNull(60_000) { done.await() } == true) file.path else null
            }
        } finally {
            tts.shutdown()
        }
    }

    private fun localeOf(language: String): Locale = when {
        language.contains("Inggris") -> Locale.US
        language.contains("Melayu") -> Locale("ms", "MY")
        else -> Locale("id", "ID")
    }
}
