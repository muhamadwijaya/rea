package id.studio3d.app.agents

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaUserLocation
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318
import com.anthropic.models.beta.messages.MessageCreateParams
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import id.studio3d.app.core.Spend
import id.studio3d.app.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import java.time.LocalDate
import java.time.Duration

class AgentException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Pagu biaya harian tercapai; pekerjaan ditunda sampai besok, bukan gagal. */
class BudgetException(message: String) : Exception(message)

interface Brain {
    val ready: Boolean
    val withinBudget: Boolean

    /** Riset bebas dengan pencarian web; hasilnya teks. */
    suspend fun research(system: String, prompt: String): String

    /** Satu keputusan agen dengan bentuk keluaran yang dijamin [out]. */
    suspend fun <T> decide(system: String, prompt: String, out: KSerializer<T>): T
}

class ClaudeBrain(
    private val secrets: Secrets,
    private val store: Store,
    private val baseUrl: String? = null,
) : Brain {
    private var cached: Pair<String, AnthropicClient>? = null

    override val ready get() = secrets[SecretKeys.CLAUDE] != null

    override val withinBudget get() = store.state.value.let { (if (it.spend.day == today()) it.spend.usd else 0.0) < it.company.dailyBudgetUsd }

    @Synchronized
    private fun client(): AnthropicClient {
        val key = secrets[SecretKeys.CLAUDE] ?: throw AgentException("Kunci API Claude belum diisi di Pengaturan")
        cached?.let { (k, c) -> if (k == key) return c }
        val client = AnthropicOkHttpClient.builder().apiKey(key).timeout(Duration.ofMinutes(8))
            .apply { baseUrl?.let { baseUrl(it) } }.build()
        cached = key to client
        return client
    }

    private fun base(system: String, prompt: String): MessageCreateParams.Builder {
        val model = store.state.value.company.model
        return MessageCreateParams.builder().model(model).maxTokens(16_000L).system(system).addUserMessage(prompt).apply {
            // Haiku tidak punya fallback sisi server.
            if (!model.contains("haiku")) {
                addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                fallbacksDefault()
            }
        }
    }

    override suspend fun research(system: String, prompt: String): String = call {
        val country = store.state.value.company.country
        val params = base(system, prompt)
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
            .addTool(
                BetaWebSearchTool20260318.builder().maxUses(5)
                    .userLocation(BetaUserLocation.builder().country(country).build()).build(),
            )
        var reply = send(params)
        var resumes = 0
        while (reply.stopReason().orElse(null) == BetaStopReason.PAUSE_TURN) {
            if (++resumes > 4) throw AgentException("Riset web tidak selesai setelah beberapa kali dilanjutkan")
            params.addMessage(reply)
            reply.container().ifPresent { params.container(it.id()) }
            reply = send(params)
        }
        finalText(reply)
    }

    override suspend fun <T> decide(system: String, prompt: String, out: KSerializer<T>): T = call {
        val schema = BetaJsonOutputFormat.Schema.builder().apply {
            jsonSchemaOf(out.descriptor).forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) }
        }.build()
        val params = base(system, prompt).outputConfig(
            BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM)
                .format(BetaJsonOutputFormat.builder().schema(schema).build()).build(),
        )
        val reply = send(params)
        AppJson.decodeFromString(out, finalText(reply))
    }

    private fun send(params: MessageCreateParams.Builder): BetaMessage {
        val company = store.state.value.company
        if (!withinBudget) {
            throw BudgetException("Pagu biaya Claude hari ini (\$%.2f) sudah tercapai".format(company.dailyBudgetUsd))
        }
        val reply = client().beta().messages().create(params.build())
        record(company.model, reply)
        return reply
    }

    private fun finalText(reply: BetaMessage): String {
        val stop = reply.stopReason().orElse(null)
        if (stop != BetaStopReason.END_TURN) {
            throw AgentException(
                when (stop) {
                    BetaStopReason.REFUSAL -> "Claude menolak permintaan ini karena alasan keamanan"
                    BetaStopReason.MAX_TOKENS -> "Jawaban Claude terpotong"
                    else -> "Claude berhenti tanpa hasil (${stop?.asString()})"
                },
            )
        }
        // Dengan pencarian web, jawaban akhir terbagi ke beberapa blok teks.
        return reply.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            .ifBlank { throw AgentException("Jawaban Claude kosong") }
    }

    private fun record(model: String, reply: BetaMessage) {
        val (inPrice, outPrice) = PRICES[model] ?: PRICES.getValue("claude-opus-5-6")
        val u = reply.usage()
        val searches = u.serverToolUse().map { it.webSearchRequests() }.orElse(0L)
        val cost = (u.inputTokens() + u.cacheCreationInputTokens().orElse(0L) * 1.25) * inPrice / 1e6 +
            u.outputTokens() * outPrice / 1e6 + searches * 0.01
        store.update { s ->
            val day = today()
            val today = if (s.spend.day == day) s.spend else s.spend.copy(day = day, usd = 0.0, calls = 0)
            s.copy(spend = today.copy(usd = today.usd + cost, totalUsd = today.totalUsd + cost, calls = today.calls + 1))
        }
    }

    private fun today() = LocalDate.now().toString()

    private suspend fun <T> call(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: UnauthorizedException) {
            throw AgentException("Kunci API Claude ditolak. Periksa kembali di Pengaturan", e)
        } catch (e: PermissionDeniedException) {
            throw AgentException("Kunci API Claude tidak punya izin untuk model ini", e)
        } catch (e: RateLimitException) {
            throw AgentException("Batas pemakaian API Claude tercapai, akan dicoba lagi nanti", e)
        } catch (e: AnthropicServiceException) {
            throw AgentException("API Claude mengembalikan galat ${e.statusCode()}: ${e.message}", e)
        } catch (e: AnthropicIoException) {
            throw AgentException("Tidak bisa menghubungi API Claude. Periksa koneksi internet", e)
        } catch (e: kotlinx.serialization.SerializationException) {
            throw AgentException("Jawaban Claude tidak sesuai format", e)
        }
    }

    companion object {
        /** USD per satu juta token (input, output). Hanya untuk perkiraan biaya di dashboard. */
        val PRICES = linkedMapOf(
            "claude-opus-5-6" to (4.0 to 20.0),
            "claude-sonnet-5-6" to (2.0 to 10.0),
            "claude-haiku-5-5" to (0.10 to 0.50),
        )
    }
}
