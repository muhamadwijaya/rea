package id.studio3d.app.ui

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Age
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Hero
import id.studio3d.app.core.Job
import id.studio3d.app.core.LongPlan
import id.studio3d.app.core.Looks
import id.studio3d.app.core.Manner
import id.studio3d.app.core.Narrator
import id.studio3d.app.core.Sex
import id.studio3d.app.core.Songs
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Tale
import id.studio3d.app.core.TaleMode
import id.studio3d.app.core.VoiceEngine
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/** Sama dengan Theme di core/src/tone.rs. */
private val THEMES = listOf("Edukasi", "Sejarah", "Petualangan", "Drama", "Komedi", "Keluarga", "Motivasi", "Fantasi", "Fiksi ilmiah", "Aksi", "Romansa", "Kriminal", "Misteri", "Horor")
private val Bezel = RoundedCornerShape(22.dp)

/** Semua pengaturan video panjang YouTube, terpisah dari video pendek dan berbingkai sendiri. */
@Composable
fun LongVideo(app: StudioApp, ch: Channel, looks: Looks? = null, songs: Songs? = null, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    val plan = ch.settings.long; val context = LocalContext.current; val scope = rememberCoroutineScope()
    fun set(f: (LongPlan) -> LongPlan) { edit { it.copy(long = f(it.long)) } }
    var said by remember(ch.platform) { mutableStateOf<String?>(null) }
    Section("Video panjang YouTube") {
        Column(Modifier.fillMaxWidth().border(2.dp, if (plan.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, Bezel).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel {
                Toggle("Buat video panjang", "Layar lebar untuk unggahan YouTube biasa, bukan Shorts", plan.enabled) { v -> set { it.copy(enabled = v) } }
                if (!plan.enabled) return@Panel
                Body("Durasi sekitar ${plan.minutes} menit")
                Slider(plan.minutes.toFloat(), { v -> set { it.copy(minutes = v.roundToInt().coerceIn(5, 20)) } }, valueRange = 5f..20f, steps = 14)
                Body(if (plan.perWeek == 0) "Hanya saat kamu pesan" else "${plan.perWeek} video per minggu")
                Slider(plan.perWeek.toFloat(), { v -> set { it.copy(perWeek = v.roundToInt().coerceIn(0, 7)) } }, valueRange = 0f..7f, steps = 6)
            }
            if (!plan.enabled) return@Column
            Panel {
                Text("Jenis konten: cerita", style = MaterialTheme.typography.titleMedium)
                Choices(TaleMode.entries, plan.mode, { it.label }) { m -> set { it.copy(mode = m) } }
                Note(if (plan.mode == TaleMode.FILM) "Produksi cerita buatan sendiri berhenti selama ini dipilih." else "Produksi cerita film berhenti selama ini dipilih.")
                Body("Tema"); Choices(listOf("") + THEMES, plan.theme, { it.ifEmpty { "Ikut ceritanya" } }) { t -> set { it.copy(theme = t) } }
                Note(if (plan.theme.isEmpty()) "Tim menentukan temanya dari cerita atau filmnya sendiri. Nada naskah, suara, musik, dan bunyinya lalu mengikuti tema itu." else "Nada naskah, suara, musik, dan bunyinya dibuat ${plan.theme.lowercase()}.")
                if (plan.mode == TaleMode.FILM) FilmSource(plan, ::set) else StoryWish(plan, ::set)
            }
            if (plan.mode == TaleMode.CERITA) Panel { Heroes(app, ch, plan, ::set) }
            Panel { Narrators(app, ch, plan, ::set) }
            Panel {
                Text("Musik dan bunyi film", style = MaterialTheme.typography.titleMedium)
                MusicSettings(app, plan.tune, true, songs) { f -> set { it.copy(tune = f(it.tune)) } }
            }
            if (plan.mode == TaleMode.FILM) Panel {
                Text("Editing cerita film", style = MaterialTheme.typography.titleMedium)
                Note("Tim memotong adegan asli filmnya apa adanya, tanpa zoom, lalu memasangnya di kalimat naskah yang sedang menjelaskan adegan itu, urut dari awal sampai akhir. Teksnya kecil bergaya manga di kiri tengah. Adegan berdarah dijadikan abu-abu, dan adegan telanjang tidak dipakai.")
                Toggle("Halaman panel di bagian seru", "Sesekali 3 sampai 5 wajah dari filmnya digabung menjadi satu halaman bergaya pilihanmu", plan.comic) { v -> set { it.copy(comic = v) } }
            }
            Panel {
                val list = looks ?: rememberLooks(app); val film = plan.mode == TaleMode.FILM
                Text(if (film) "Gaya Opuscar untuk teks dan halaman panel" else "Gaya Opuscar video panjang", style = MaterialTheme.typography.titleMedium)
                val names = list.all.filter { it.slug in plan.looks }.joinToString { it.name }
                Body(if (names.isNotEmpty()) "Dipakai: $names." else if (film) "Bergantian tiap film: kartun, lukisan, dan cetakan." else "Ikut gaya channel.")
                if (film) Note("Warna gayanya dipakai di kotak teks, dan wajah di halaman panel digambar ulang oleh ponsel dengan sentuhan gaya itu, tanpa token AI. Adegan filmnya tetap asli.")
                if (!film) Depth(plan.solid) { v -> set { it.copy(solid = v) } }
                StylePicker(list, plan.looks, { slug -> app.core.call("stylePicture", args("slug" to slug)).jsonPrimitive.content }) { next -> set { it.copy(looks = next) } }
            }
            Panel {
                Button({ scope.launch {
                    said = try { app.core.call("orderLong", args("platform" to ch.platform)); CompanyWorker.runNow(context); "Dipesan. Lihat kemajuannya di tab Konten, bagian Film panjang." } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message }
                } }, enabled = ch.settings.enabled) { Text(if (ch.settings.enabled) "Buat satu sekarang" else "Kantor mati") }
                said?.let { Body(it) }
                Note(if (plan.mode == TaleMode.FILM) "Perkiraan: filmnya ditonton lewat jatah gratis Gemini, dan videonya memakai ratusan MB ruang ponsel." else "Perkiraan: sampai 60 ribu token Claude atau ChatGPT per 2 menit video, jadi sekitar ${plan.minutes * 30} ribu untuk ${plan.minutes} menit. Bila jatahnya habis, dilanjutkan dari bab terakhir.")
                if (plan.minutes >= 15) Note("Di atas 15 menit, YouTube mewajibkan channel yang sudah diverifikasi nomor telepon.")
            }
        }
    }
}

@Composable
private fun rememberLooks(app: StudioApp): Looks {
    var list by remember { mutableStateOf(Looks()) }
    LaunchedEffect(Unit) { try { list = AppJson.decodeFromJsonElement(app.core.call("styles", args("fresh" to false))) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
    return list
}

@Composable
private fun StoryWish(plan: LongPlan, set: ((LongPlan) -> LongPlan) -> Unit) {
    Field("Judul atau permintaan cerita", plan.wish, "Kosongkan supaya tim memilih dari hasil riset. Tautan berita boleh ikut ditulis", lines = 3) { v -> set { it.copy(wish = v) } }
    Toggle("Berdasarkan kisah nyata", "Tim mencari berita atau sumbernya. Bila tidak ada, ceritanya ditulis sebagai rekaan", plan.truth) { v -> set { it.copy(truth = v) } }
}

@Composable
private fun FilmSource(plan: LongPlan, set: ((LongPlan) -> LongPlan) -> Unit) {
    val context = LocalContext.current; val phone = plan.filmUri.startsWith("content:"); val free = "archive.org/details/" in plan.filmUri
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            // Izin permanen supaya tim masih bisa membaca filmnya setelah ponsel dinyalakan ulang.
            context.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val name = context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0).substringBeforeLast('.') else null } ?: "Film"
            set { it.copy(filmUri = u.toString(), filmTitle = name, filmMine = false) }
        }
    }
    Body("Film mana?")
    if (!phone) {
        Field("Judul film", plan.filmTitle, "Dicari di koleksi film bebas pakai Internet Archive. Kosongkan supaya tim memilih dari hasil riset") { v -> set { it.copy(filmTitle = v) } }
        Field("Atau tautan film", plan.filmUri, "Halaman archive.org, atau tautan langsung ke berkas .mp4") { v -> set { it.copy(filmUri = v.trim(), filmMine = false) } }
        OutlinedButton({ pick.launch(arrayOf("video/*")) }) { Text("Pilih film dari ponsel") }
    } else {
        Body("Dari ponsel: ${plan.filmTitle}")
        TextButton({ set { it.copy(filmUri = "", filmTitle = "", filmMine = false) } }) { Text("Lepas film ini") }
    }
    if (plan.filmUri.isNotEmpty() && !free) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(plan.filmMine, { v -> set { it.copy(filmMine = v) } }); Body("Film ini milikku, atau aku punya izin memakai dan mengunggah adegannya") }
    Note("Film bioskop dan situs seperti LK21 tidak bisa dipakai: hak ciptanya milik orang lain dan channelmu bisa kena teguran.")
}

@Composable
private fun Heroes(app: StudioApp, ch: Channel, plan: LongPlan, set: ((LongPlan) -> LongPlan) -> Unit) {
    Text("Tokoh cerita", style = MaterialTheme.typography.titleMedium)
    if (plan.people.isEmpty()) Body("Kosong: tim membuat tokohnya sendiri.")
    Note("Tiap tokoh mendapat suara sendiri yang sesuai jenis kelamin dan umurnya, dan suaranya tetap sama dari awal sampai akhir.")
    val (status, hear) = rememberHear(app, ch.platform)
    fun change(i: Int, f: (Hero) -> Hero) = set { it.copy(people = it.people.mapIndexed { k, h -> if (k == i) f(h) else h }) }
    plan.people.forEachIndexed { i, h ->
        Field("Nama tokoh ${i + 1}", h.name) { v -> change(i) { it.copy(name = v) } }
        Field("Ciri tokoh ${i + 1}", h.look, "Umur, rambut, pakaian, sifat", lines = 2) { v -> change(i) { it.copy(look = v) } }
        // Suara yang tidak cocok dengan jenis kelamin barunya dilepas.
        fun turn(sex: Sex, age: Age) = change(i) { it.copy(sex = sex, age = age, voice = it.voice.takeIf { x -> suits(x, sex, age) }.orEmpty()) }
        Choices(Sex.entries, h.sex, { it.label }) { turn(it, h.age) }
        Choices(Age.entries, h.age, { it.label }) { turn(h.sex, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            VoicePick(h.voice, h.sex, h.age, "Suara otomatis") { v -> change(i) { it.copy(voice = v) } }
            if (h.voice.isNotEmpty()) TextButton({ hear(h.voice, asHero(h)) }) { Text("Dengar ${h.voice}") }
        }
    }
    status?.let { Note(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (plan.people.size < 12) OutlinedButton({ set { it.copy(people = it.people + Hero()) } }) { Text("Tambah tokoh") }
        if (plan.people.isNotEmpty()) TextButton({ set { it.copy(people = it.people.dropLast(1)) } }) { Text("Hapus tokoh terakhir") }
    }
}

@Composable
private fun Narrators(app: StudioApp, ch: Channel, plan: LongPlan, set: ((LongPlan) -> LongPlan) -> Unit) {
    val film = plan.mode == TaleMode.FILM
    Text(if (film) "Pencerita" else "Empat suara cerita", style = MaterialTheme.typography.titleMedium)
    Note(if (film) "Satu suara dari awal sampai akhir, dibacakan Gemini Live." else "Dua pertama untuk pencerita. Dua terakhir dipakai tokoh perempuan dan laki-laki pertama; tokoh berikutnya otomatis mendapat suara lain yang belum terpakai.")
    val (status, hear) = rememberHear(app, ch.platform)
    // Suara bawaannya mengikuti tema; begitu satu diubah, keempatnya menjadi pilihan pemilik.
    val preset by produceState(emptyList<Narrator>(), plan.theme) { value = try { AppJson.decodeFromJsonElement(app.core.call("voicesFor", args("theme" to plan.theme))) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } }
    val shown = plan.narrators.ifEmpty { preset }; var round by remember { mutableIntStateOf(0) }
    Body(if (plan.narrators.isNotEmpty()) "Memakai suara yang kamu atur sendiri." else if (plan.theme.isEmpty()) "Otomatis: suaranya diganti menurut tema ceritanya. Di bawah ini suara netralnya." else "Suara untuk tema ${plan.theme.lowercase()}.")
    if (plan.narrators.isNotEmpty()) TextButton({ round++; set { it.copy(narrators = emptyList()) } }) { Text("Ikuti tema lagi") }
    fun change(i: Int, f: (Narrator) -> Narrator) = set { it.copy(narrators = it.narrators.ifEmpty { preset }.mapIndexed { k, n -> if (k == i) f(n) else n }) }
    Body("Cara bercerita"); Choices(Manner.entries, plan.manner, { it.label }) { v -> set { it.copy(manner = v) } }; Note(plan.manner.about)
    var tempo by remember(plan.tempo) { mutableIntStateOf(plan.tempo) }
    Body("Tempo bicara $tempo%"); Slider(tempo.toFloat(), { tempo = (it / 5).roundToInt() * 5 }, valueRange = 80f..125f, steps = 8, onValueChangeFinished = { set { it.copy(tempo = tempo) } })
    Note("Nadanya naik turun mengikuti isi kalimat: memburu saat seru, melambat saat rahasia, dan berhenti sejenak sebelum kejutan. Naskahnya juga ditulis menurut cara bercerita ini.")
    shown.take(if (film) 1 else 4).forEachIndexed { i, n -> key(i, round, preset) {
        var styled by rememberSaveable(i) { mutableStateOf(false) }; val led = i < 2 && plan.manner != Manner.OTOMATIS
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Body(n.name); Note(if (led) plan.manner.label else n.style) }
            VoicePick(n.voice) { v -> change(i) { it.copy(voice = v) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ hear(n.voice, if (i < 2) "teller" to AppJson.encodeToJsonElement(plan.copy(narrators = listOf(n), tempo = tempo)) else asHero(Hero(voice = n.voice))) }) { Text("Dengar ${n.voice}") }
            if (!film) TextButton({ styled = !styled }) { Text(if (styled) "Tutup" else "Ubah") }
        }
        if (styled || film) {
            if (!film) Field("Peran suara ${i + 1}", n.name) { v -> change(i) { it.copy(name = v) } }
            if (!led) Field("Gaya suara ${i + 1}", n.style, "Contoh: ceria seperti guru favorit") { v -> change(i) { it.copy(style = v) } }
        }
    } }
    status?.let { Note(it) }
}

/** Kemajuan satu video panjang dan bahan yang dipakainya. */
@Composable
fun TaleProgress(job: Job, tale: Tale, stopped: Boolean) {
    val all = tale.chapters.size
    Note(tale.mode.label + ", ${tale.minutes} menit" + (tale.movie?.let { ": ${it.title}" } ?: ""))
    if (all > 0 && job.stage.going && job.stage != Stage.READY) {
        val (what, done) = when (job.stage) { Stage.SCRIPT -> "ditulis" to tale.chapters.count { it.lines.isNotEmpty() }; Stage.MODEL -> "digambar" to tale.chapters.count { it.reel.isNotEmpty() }; else -> "dirender" to tale.chapters.count { it.video.isNotEmpty() } }
        Note("$done dari $all bab sudah $what"); LinearProgressIndicator({ done.toFloat() / all }, Modifier.fillMaxWidth(), trackColor = Line, drawStopIndicator = {})
    }
    if (stopped) Note("Berhenti, karena jenis cerita ini sedang tidak dipilih di menu Atur.")
    tale.movie?.takeIf { !it.mine && it.license.isNotEmpty() }?.let { Note("Lisensi menurut Internet Archive: ${it.license}. Pastikan sendiri sebelum tayang: ${it.page}") }
    if (tale.links.isNotEmpty()) Note("Sumber cerita: " + tale.links.joinToString { it.title })
}

private fun asHero(h: Hero) = "hero" to AppJson.encodeToJsonElement(h)
@Composable
private fun AgePick(now: Age, pick: (Age) -> Unit) {
    var open by remember { mutableStateOf(false) }; OutlinedButton({ open = true }) { Text(now.label) }
    DropdownMenu(open, { open = false }) { for (a in Age.entries.drop(1)) DropdownMenuItem({ Text(a.label) }, { open = false; pick(a) }) }
}

/** Meja editor: pemilik menyuruh AI, atau mengubah barisnya sendiri. Hanya bab yang berubah dikerjakan ulang. */
@Composable
fun TaleEditor(app: StudioApp, job: Job, tale: Tale) {
    val scope = rememberCoroutineScope(); val context = LocalContext.current
    var want by remember(job.id) { mutableStateOf("") }; var said by remember(job.id) { mutableStateOf<String?>(null) }; var busy by remember(job.id) { mutableStateOf(false) }
    var at by rememberSaveable(job.id) { mutableIntStateOf(0) }; var line by remember(job.id, at) { mutableStateOf<Int?>(null) }
    fun work(cmd: String, vararg a: Pair<String, Any?>) = scope.launch {
        busy = true; said = null
        said = try { ((app.core.call(cmd, args("id" to job.id, *a)) as? JsonPrimitive)?.contentOrNull ?: "Tersimpan. Bab itu dikerjakan ulang.").also { line = null; CompanyWorker.runNow(context) } } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message } finally { busy = false }
    }
    Field("Minta ubahan ke AI", want, "Contoh: bab 2 dibuat lebih tegang, baris terakhir dihapus", lines = 2) { want = it }
    Button({ work("askEdit", "want" to want) }, enabled = !busy && want.isNotBlank()) { Text(if (busy) "Mengerjakan" else "Kerjakan") }
    said?.let { Body(it) }
    Choices(tale.chapters.indices.toList(), at, { "Bab ${it + 1}" }) { at = it }
    val c = tale.chapters.getOrNull(at) ?: return
    val story = tale.mode == TaleMode.CERITA; val cast = tale.people.filter { it.voice.isNotEmpty() }
    if (story && cast.isNotEmpty()) {
        val (heard, hear) = rememberHear(app, job.platform)
        Text("Suara tokoh", style = MaterialTheme.typography.titleMedium); Note("Mengganti suara tidak menggambar ulang; hanya bab tempat tokoh itu bicara yang dirender lagi.")
        Frame(260.dp) { for (h in cast) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) { Body(h.name); Note("${h.sex.label}, ${h.age.label.lowercase()}"); TextButton({ hear(h.voice, asHero(h)) }) { Text("Dengar") } }
            Column(horizontalAlignment = Alignment.End) {
                TextButton({ work("recast", "name" to h.name, "sex" to (if (h.sex == Sex.PRIA) Sex.WANITA else Sex.PRIA), "age" to h.age, "voice" to "") }, enabled = !busy) { Text(if (h.sex == Sex.PRIA) "Jadikan perempuan" else "Jadikan laki-laki") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgePick(h.age) { v -> if (!busy && v != h.age) work("recast", "name" to h.name, "sex" to h.sex, "age" to v, "voice" to h.voice.takeIf { suits(it, h.sex, v) }.orEmpty()) }
                    VoicePick(h.voice, h.sex, h.age) { v -> if (!busy && v != h.voice) work("recast", "name" to h.name, "sex" to h.sex, "age" to h.age, "voice" to v) }
                }
            }
        } }
        heard?.let { Note(it) }
    }
    Text(c.title, style = MaterialTheme.typography.titleMedium)
    Frame(300.dp) {
        c.lines.forEachIndexed { i, l ->
            if (line == i) {
                var text by remember(job.id, at, i) { mutableStateOf(l.text) }; var by by remember(job.id, at, i) { mutableStateOf(l.name.ifEmpty { "${l.who}" }) }
                Field("Bab ${at + 1} baris ${i + 1}", text, lines = 3) { text = it }
                if (story) { Note("Yang mengucapkan"); Choices((listOf(if (l.name.isEmpty()) "${l.who}" else "1") + tale.people.map { it.name }).distinct(), by, { if (it.toIntOrNull() != null) "Pencerita" else it }) { by = it } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ work("editLine", "chapter" to at, "line" to i, "text" to text, *(if (by != l.name.ifEmpty { "${l.who}" }) arrayOf<Pair<String, Any?>>("speaker" to by) else emptyArray())) }, enabled = !busy && text.isNotBlank()) { Text("Simpan") }
                    TextButton({ work("editLine", "chapter" to at, "line" to i, "text" to "") }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus baris") }
                    TextButton({ line = null }) { Text("Batal") }
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    if (story) Note(l.name.ifEmpty { tale.narrators.getOrNull(l.who - 1)?.name ?: "Pencerita" })
                    Body(l.text); if (l.comic) Note("Halaman manga"); if (l.grey) Note("Disensor abu-abu")
                }
                TextButton({ line = i }) { Text("Ubah") }
            }
        }
    }
    OutlinedButton({ work("redoChapter", "chapter" to at) }, enabled = !busy) { Text(if (tale.mode == TaleMode.FILM) "Potong ulang bab ini" else "Gambar ulang bab ini") }
}
