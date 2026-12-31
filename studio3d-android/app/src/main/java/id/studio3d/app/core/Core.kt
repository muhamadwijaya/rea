package id.studio3d.app.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

@Serializable private class Snap(val state: AppState, val working: Map<String, Working>, val shop: Shop)

fun args(vararg pairs: Pair<String, Any?>) = JsonObject(pairs.associate { (k, v) ->
    k to when (v) { null -> JsonNull; is JsonElement -> v; is Boolean -> JsonPrimitive(v); is Number -> JsonPrimitive(v); is Enum<*> -> JsonPrimitive(v.name); is List<*> -> kotlinx.serialization.json.JsonArray(v.map { JsonPrimitive(it.toString()) }); else -> JsonPrimitive(v.toString()) }
})

/** Cermin baca-saja dari state di inti Rust, ditambah perintah untuk mengubahnya. */
class Core(setup: JsonObject, private val host: (String, JsonElement) -> JsonElement) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private class Order(val cmd: String, val arg: JsonElement, val guess: ((AppState) -> AppState)?) { @Volatile var done = false }
    private val orders = Channel<Order>(Channel.UNLIMITED)
    /** Perubahan yang sudah tampil tetapi belum pasti ada di salinan dari inti. */
    private val pending = MutableStateFlow(emptyList<Order>())
    private val stale = Channel<Unit>(Channel.CONFLATED)
    private val id = Native.open(setup.toString(), this)

    private val first = pull()
    private val _state = MutableStateFlow(first.state)
    private val _working = MutableStateFlow(first.working)
    private val _shop = MutableStateFlow(first.shop)
    val state: StateFlow<AppState> = _state.asStateFlow()
    val working: StateFlow<Map<String, Working>> = _working.asStateFlow()
    val shop: StateFlow<Shop> = _shop.asStateFlow()

    init {
        scope.launch {
            for (x in stale) {
                // Salinan ini pasti memuat perubahan yang selesai sebelum diambil. Sisanya dipasang lagi, sebab perubahan berikutnya disusun dari setelan yang tampil dan akan menghapusnya.
                val kept = pending.value.filter { it.done }.toSet(); val snap = pull()
                _state.update { old -> pending.value.filter { it !in kept }.fold(snap.state) { s, o -> o.guess?.invoke(s) ?: s }.keep(old) }
                pending.update { it.filter { o -> o !in kept } }
                _working.value = snap.working; _shop.value = snap.shop
                // Perubahan yang beruntun digabung, supaya tampilan tidak menyusun ulang puluhan kali per detik.
                delay(100)
            }
        }
        // Satu antrean, supaya perubahan pengaturan tersimpan sesuai urutan mengetik.
        scope.launch(Dispatchers.IO) { for (o in orders) { runCatching { now(o.cmd, o.arg) }; o.done = true; if (o.guess != null) stale.trySend(Unit) } }
    }

    /** Dipanggil dari Rust, di thread mana pun. */
    @Suppress("unused")
    fun on(cmd: String, arg: String): String = try {
        if (cmd == "changed") { stale.trySend(Unit); OK } else JsonObject(mapOf("ok" to host(cmd, AppJson.parseToJsonElement(arg)))).toString()
    } catch (e: Throwable) {
        JsonObject(mapOf("error" to JsonPrimitive(e.message ?: e.javaClass.simpleName))).toString()
    }

    private fun pull(): Snap = AppJson.decodeFromJsonElement(now("state"))

    private fun now(cmd: String, arg: JsonElement = JsonNull): JsonElement {
        val r = AppJson.parseToJsonElement(Native.call(id, cmd, arg.toString())).jsonObject
        r["error"]?.let { throw IOException(it.jsonPrimitive.content) }
        return r.getValue("ok")
    }

    /** Mengirim perintah tanpa menunggu. [guess] langsung ditampilkan selagi inti memprosesnya. */
    fun send(cmd: String, arg: JsonElement = JsonNull, guess: ((AppState) -> AppState)? = null) {
        val order = Order(cmd, arg, guess)
        if (guess != null) { pending.update { it + order }; _state.update(guess) }
        orders.trySend(order)
    }

    /** Menjalankan perintah sampai selesai. Bila pemanggilnya dibatalkan, [stop] menghentikan pekerjaannya di inti. */
    suspend fun call(cmd: String, arg: JsonElement = JsonNull, stop: String? = null): JsonElement = coroutineScope {
        val work = async(Dispatchers.IO) { runCatching { now(cmd, arg) } }
        try {
            work.await().getOrThrow()
        } catch (e: CancellationException) {
            if (stop != null) now(stop)
            throw e
        }
    }

    /** false berarti putaran lain masih berjalan. */
    suspend fun tick(): Boolean = call("tick", stop = "halt").jsonPrimitive.content == "true"

    fun company(f: (CompanySettings) -> CompanySettings) {
        val next = f(state.value.company)
        send("company", AppJson.encodeToJsonElement(next)) { it.copy(company = next) }
    }

    fun channel(p: Platform, f: (ChannelSettings) -> ChannelSettings) {
        val next = f(state.value.channel(p).settings)
        send("channel", args("platform" to p, "settings" to AppJson.encodeToJsonElement(next))) { it.withChannel(p) { c -> c.copy(settings = next) } }
    }

    private companion object { const val OK = "{\"ok\":null}" }
}
