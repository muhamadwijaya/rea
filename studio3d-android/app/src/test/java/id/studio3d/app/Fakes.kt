package id.studio3d.app

import id.studio3d.app.agents.Brain
import id.studio3d.app.core.Secrets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.KSerializer

class MemorySecrets(vararg initial: Pair<String, String>) : Secrets {
    override val values = MutableStateFlow(initial.toMap())
    override fun put(vararg pairs: Pair<String, String?>) {
        values.value = values.value.toMutableMap().apply { for ((k, v) in pairs) if (v == null) remove(k) else put(k, v) }
    }
}

/** Menjawab menurut bentuk keluaran yang diminta; [answers] boleh berbeda tiap panggilan. */
class FakeBrain(private val answers: (String, String) -> Any) : Brain {
    override val ready = true
    override val available = true
    val prompts = mutableListOf<String>()
    override suspend fun research(system: String, prompt: String): String { synchronized(prompts) { prompts += prompt }; return "catatan riset" }
    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> decide(system: String, prompt: String, out: KSerializer<T>, check: (T) -> Unit): T {
        synchronized(prompts) { prompts += prompt }
        return answers(out.descriptor.serialName.substringAfterLast('.'), prompt).let { (it as T).also(check) }
    }
}

class FakeClips(private val words: List<id.studio3d.app.agents.SpokenWord>) : id.studio3d.app.clip.ClipTools {
    val forgotten = mutableListOf<String>()
    override suspend fun download(source: id.studio3d.app.core.ClipSource) = "file:///lokal.mp4"
    override suspend fun transcribe(source: id.studio3d.app.core.ClipSource) = words
    override fun forget(id: String) { forgotten += id }
}
