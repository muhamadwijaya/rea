package id.studio3d.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import id.studio3d.app.core.Role
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Job
import id.studio3d.app.core.LogEntry
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Native
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Talk
import id.studio3d.app.core.args
import id.studio3d.app.media.Browser
import id.studio3d.app.media.Cinema
import id.studio3d.app.media.LiveOffice
import id.studio3d.app.media.Office3D
import id.studio3d.app.media.Screens
import id.studio3d.app.media.Sheet
import id.studio3d.app.media.Show
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

/** Lebih banyak dari ini ruangannya terlalu sesak untuk layar ponsel. */
private const val SEATS = 16
private const val BOARD = "papan"
private const val SCREEN = "tv"

/**
 * Orang-orang di satu ruangan. Hidup selama aplikasinya hidup, jadi setelah pindah tab mereka tetap di tempat terakhirnya
 * dan waktu yang terlewat disusulkan.
 */
@Stable
class Floor(val count: Int, seats: List<Employee>) {
    val sim = Native.officeOpen(count, System.nanoTime())
    var seats by mutableStateOf(seats)
    /** Percakapan yang sedang berlangsung menurut nomornya di simulasi. */
    val live = mutableMapOf<Int, Talk>()
    /** Pilihan pemilik untuk layar besar; null berarti tim yang memilih. */
    var wish by mutableStateOf<Show?>(null)
    private val waiting = ArrayDeque<Talk>()
    private var heard = System.currentTimeMillis() - 10 * 60_000
    private var left = System.nanoTime()

    fun leave() { left = System.nanoTime() }
    fun comeBack() { Native.officeStep(sim, ((System.nanoTime() - left) / 1e9f).coerceIn(0f, 180f), BooleanArray(count)) }

    /** Ucapan baru dari inti mengantre sampai kedua orangnya sempat bertemu. */
    fun hear(talks: List<Talk>) {
        val new = talks.filter { it.at > heard }.sortedBy { it.at }; if (new.isEmpty()) return
        heard = new.last().at
        waiting += new.filter { t -> seats.any { it.id == t.from } && seats.any { it.id == t.to } }
        while (waiting.size > 6) waiting.removeFirst()
    }

    /** Percakapan dan kalimat yang sedang diucapkan menurut angka dari simulasi. */
    fun talk(says: Int) = live[abs(says) / Office3D.LINES]
    fun line(says: Int) = talk(says)?.lines?.getOrNull(abs(says) % Office3D.LINES)

    fun start() {
        val it = waiting.iterator()
        while (it.hasNext()) {
            val t = it.next(); val from = seats.indexOfFirst { e -> e.id == t.from }; val to = seats.indexOfFirst { e -> e.id == t.to }
            if (from < 0 || to < 0) { it.remove(); continue }
            val id = Native.officeTalk(sim, from, to, t.lines.take(Office3D.LINES).map(::seconds).toFloatArray(), t.scold)
            if (id > 0) { live[id] = t; it.remove(); if (live.size > 20) live.remove(live.keys.min()) }
        }
    }
    private fun seconds(t: String) = (1.4f + t.split(' ').size * 0.36f).coerceIn(2.6f, 9f)

    companion object {
        private val all = mutableMapOf<String, Floor>()
        /** Ruangan dibuat ulang hanya bila jumlah mejanya berubah. */
        fun of(key: String, count: Int, seats: () -> List<Employee>) = all[key]?.takeIf { it.count == count } ?: Floor(count, seats()).also { f -> all.put(key, f)?.let { Native.officeClose(it.sim) } }
    }
}

/** Satu ruangan yang sedang dilihat. [scene] null bila ponsel tidak bisa membuka mesin 3D. */
@Stable
class Room(val key: String, val platform: Platform?, val floor: Floor, val scene: LiveOffice?, val browser: Browser?, val cinema: Cinema?) {
    /** Yang sedang tampil di layar besar. */
    var show by mutableStateOf(Show.INFO)
    var playing by mutableStateOf<String?>(null)
    var picked by mutableStateOf<String?>(null)
    /** Benda pemilik yang modelnya tidak bisa dibuka di ponsel ini. */
    var broken by mutableStateOf(emptyList<String>())
    /** Kantor menyala. Yang mati dibekukan: tidak ada simulasi, peramban, atau film yang berjalan. */
    var open by mutableStateOf(true)
    val seats get() = floor.seats
}

@Composable
fun rememberRoom(key: String, platform: Platform?, staff: List<Employee>, working: Map<String, Working>, accent: Int, state: AppState): Room {
    val context = LocalContext.current
    val count = staff.size.coerceAtMost(SEATS)
    val room = remember(key, count) {
        val floor = Floor.of(key, count) { seat(emptyList(), staff, working, count) }.apply { comeBack() }
        // Tanpa mesin 3D halaman tetap berguna: daftar tugas dan aktivitas ada di bawahnya.
        val display = context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val scene = if (count == 0) null else LiveOffice(context, floor.sim, count, accent) { display?.refreshRate ?: 60f }
        // WebView bisa tidak ada atau sedang diperbarui sistem; kantornya tetap terbuka.
        val browser = if (scene == null || !state.company.liveScreens) null else runCatching { Browser(context) }.getOrNull()
        val cinema = if (scene == null || !state.company.liveScreens) null else Cinema(context)
        Room(key, platform, floor, scene, browser, cinema)
    }
    DisposableEffect(room) { onDispose { room.floor.leave(); room.scene?.close(); room.browser?.close(); room.cinema?.close() } }
    LaunchedEffect(room, staff, working, state.figures, room.scene?.ready) {
        room.floor.seats = seat(room.seats, staff, working, count)
        room.seats.forEachIndexed { i, e -> room.scene?.paint(i, e.platform?.accent ?: accent); room.scene?.character(i, e.character, state.figures[e.character]?.size ?: 1f) }
    }
    val things = state.things.filter { it.room == key }
    LaunchedEffect(room, things, room.scene?.ready) { room.broken = room.scene?.furnish(things).orEmpty() }
    LaunchedEffect(room, state.talks) { room.floor.hear(state.talks) }
    val owner = LocalLifecycleOwner.current
    val app = context.applicationContext as? StudioApp
    val resting by rememberUpdatedState(working.isEmpty())
    room.open = if (platform == null) state.channels.any { it.settings.enabled } else state.channel(platform).settings.enabled
    // Atasan berkeliling selama ruangannya dilihat. Pekerjaan yang ternyata bisa dilanjutkan langsung dijalankan.
    LaunchedEffect(room) {
        if (app == null) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var pushed = 0L
            delay(8_000)
            while (true) {
                // Kantor yang mati tidak punya atasan yang berkeliling.
                if (!room.open) { delay(5_000); continue }
                val go = runCatching { app.core.call("supervise", args("platform" to platform)).jsonPrimitive.content == "true" }.getOrDefault(false)
                val now = System.currentTimeMillis()
                if (go && resting && now - pushed > 5 * 60_000) { pushed = now; CompanyWorker.runNow(app) }
                delay(32_000)
            }
        }
    }
    return room
}

/** Yang sedang bekerja selalu punya meja; sisanya tetap di tempat semula supaya tidak berpindah-pindah. */
internal fun seat(old: List<Employee>, staff: List<Employee>, working: Map<String, Working>, count: Int): List<Employee> {
    val byId = staff.associateBy { it.id }
    val seats = old.map { byId[it.id] }.toMutableList<Employee?>()
    while (seats.size < count) seats += null
    val waiting = staff.filter { e -> seats.none { it?.id == e.id } }.sortedByDescending { it.id in working }.toMutableList()
    for (i in seats.indices) if (seats[i] == null && waiting.isNotEmpty()) seats[i] = waiting.removeAt(0)
    for (e in waiting.filter { it.id in working }) seats.indexOfLast { it != null && it.id !in working }.takeIf { it >= 0 }?.let { seats[it] = e }
    return seats.filterNotNull().take(count)
}

/** Pandangan ke dalam ruang kerja satu tim: siapa di mejanya, siapa yang berjalan-jalan, dan apa yang dikerjakan. */
fun Cards.office(room: Room?, name: String, staff: List<Employee>, working: Map<String, Working>, jobs: List<Job>, log: List<LogEntry>, state: AppState, note: String, platform: Platform? = null, onOpen: (String) -> Unit = {}, onNote: (String) -> Unit) {
    val busy = staff.filter { it.id in working }
    card("ruang", "Kantor 3D", base = ROOM) { if (room != null) OfficeView(room, working, state, note, busy.size, "${staff.size} karyawan di tim $name.\n" + (jobs.filter { it.stage.going }.minByOrNull { it.slotAt }?.let { "Berikutnya tayang ${it.slotAt.at("EEE HH.mm")}." } ?: "Papan produksi kosong.")) }
    card("catatan", "Catatan untuk Direktur") { NoteBox(state, platform?.name.orEmpty(), note, state.employee(platform, if (platform == null) Role.DIRECTOR_GENERAL else Role.CHANNEL_HEAD), onNote) }
    card("kerja", "Sedang dikerjakan", busy.isNotEmpty()) { Desks(state, busy.associate { it.id to working.getValue(it.id) }, onOpen) }
    val talks = talks(state, staff); card("obrolan", "Obrolan tim", talks.isNotEmpty()) { Talks(state, talks) }
    card("aktivitas", "Aktivitas ruang ini") { Activity("Aktivitas ruang ini", log, state) }
}

/** Tinggi ruang 3D bila pemilik belum mengaturnya. */
internal val ROOM = 380.dp

/** Panjang catatan yang ditawarkan; catatan lama yang lebih panjang tidak dipotong. */
private const val LETTERS = 500

/** Papan tulis pemilik: catatannya dikerjakan direktur begitu selesai diketik, dan jawabannya tampil di sini. */
@Composable
fun NoteBox(state: AppState, key: String, note: String, boss: Employee?, onNote: (String) -> Unit) = Panel(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
    val context = LocalContext.current; val heed = state.notes[key]; val focus = remember { FocusRequester() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.StickyNote2, null, Modifier.size(20.dp), tint = Sun)
        Text("Catatan untuk Direktur", Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
        Icon(Icons.Filled.Edit, "Tulis catatan", Modifier.clip(CircleShape).clickable { focus.requestFocus() }.padding(4.dp).size(18.dp), tint = Color.White)
    }
    var text by remember(key) { mutableStateOf(note) }; val most = maxOf(LETTERS, note.length)
    Box {
        OutlinedTextField(
            text, { t -> text = t.take(most); onNote(text); CompanyWorker.noted(context) }, Modifier.fillMaxWidth().focusRequester(focus), minLines = 2, maxLines = 5, shape = RoundedCornerShape(12.dp),
            placeholder = { Text("Tulis yang kamu mau. Direktur mengerjakannya begitu kamu selesai mengetik", color = Muted, style = MaterialTheme.typography.bodyMedium) },
        )
        Note("${text.length}/$most", Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 6.dp), color = Ink)
    }
    val name = boss?.name ?: "Direktur"
    if (note.isNotBlank() && heed?.text != note.trim().take(1000)) {
        Body("$name belum membaca catatan ini.", color = Muted)
        OutlinedButton({ CompanyWorker.runNow(context) }) { Text("Kerjakan sekarang") }
    } else if (heed != null && note.isNotBlank()) Column(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Body("$name: ${heed.reply}")
        heed.done.forEach { Note("Dikerjakan: $it") }
        Note("Dijawab ${heed.at.at("d MMM HH.mm")}")
    }
}

@Composable
fun OfficeView(room: Room, working: Map<String, Working>, state: AppState, note: String, busy: Int, about: String) = Column(Modifier.padding(horizontal = 10.dp).fillMaxWidth()) {
    Box(
        Modifier.fillMaxWidth().height((LocalTall.current ?: ROOM).coerceAtLeast(200.dp)).clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF05070F), Color(0xFF0B1A45)))).glow(22.dp)
            .semantics { contentDescription = "Kantor 3D, ${room.seats.count { it.id in working }} dari ${room.seats.size} karyawan sedang bekerja" },
    ) {
        val scene = room.scene
        if (scene == null || scene.failed) Body("Kantor 3D tidak bisa dibuka di ponsel ini.", Modifier.align(Alignment.Center), color = Color.White)
        // Tab media sosial memakai tempat yang sama di layar; tanpa kunci ini ruangan baru mewarisi permukaan gambar milik ruangan lama.
        else key(room) { Scene(room, scene, working, state, note) }
        if (!room.open) Column(Modifier.matchParentSize().background(Color(0xCC05070F)), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("Kantor sedang mati", color = Color.White, style = MaterialTheme.typography.titleLarge)
            Text("Tidak ada yang bekerja dan tidak ada token AI yang terpakai.", Modifier.padding(horizontal = 24.dp, vertical = 6.dp), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        } else if (room.picked == null) {
            Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Color(0xD9030A1C), Color.Transparent))))
            Column(Modifier.padding(start = 18.dp, top = 16.dp, end = 90.dp)) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(4.dp).fillMaxHeight().background(Neon, RoundedCornerShape(2.dp)))
                    Text(if (busy == 0) "Kantor\nSedang Tenang" else "$busy Orang\nSedang Bekerja", Modifier.padding(start = 9.dp), color = Color.White, fontSize = 20.sp, lineHeight = 23.sp, fontWeight = FontWeight.Black)
                }
                Text(about, Modifier.padding(top = 7.dp), color = Color.White, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
        if (room.open && scene != null && scene.ready && scene.fps > 0) Row(Modifier.align(Alignment.TopEnd).padding(14.dp).background(Color(0xB3091630), RoundedCornerShape(16.dp)).border(1.dp, Rim, RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(Neon, CircleShape)); Text("${scene.fps} fps", Modifier.padding(start = 6.dp), color = Color.White, fontSize = 11.sp, lineHeight = 14.sp)
        }
        if (scene != null && room.open) Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val narrow = LocalNarrow.current; val far = scene.zoom >= Office3D.OUT; val pill = RoundedCornerShape(18.dp)
            @Composable fun look(label: String, icon: ImageVector, on: Boolean, go: () -> Unit) = Row(
                Modifier.weight(1f).height(34.dp).clip(pill).background(if (on) Sun else Color(0xE6071A3C)).border(1.dp, if (on) Color(0xFFFFE98A) else Rim, pill).clickable(onClick = go), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) { Icon(icon, label.takeIf { narrow }, Modifier.size(15.dp), tint = if (on) Coal else Color.White); if (!narrow) Text(label, color = if (on) Coal else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
            look("Ruangan", Icons.Outlined.ViewInAr, room.picked == null && !far) { room.picked = null; scene.zoom = Office3D.HOME }
            look("TV Besar", Icons.Outlined.DesktopWindows, room.picked == SCREEN) { room.picked = SCREEN }
            look("Dari Luar", Icons.Outlined.PhotoCamera, room.picked == null && far) { room.picked = null; scene.zoom = Office3D.AFAR }
            look("Papan", Icons.Outlined.Layers, room.picked == BOARD) { room.picked = BOARD }
        }
    }
    Things(room.key, state, room.broken)
    if (room.picked == SCREEN) Panel(Modifier.padding(top = 10.dp)) {
        Text("Layar besar: ${room.show.label}", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (x in listOf(null) + Show.entries) FilterChip(room.floor.wish == x, { room.floor.wish = x }, { Text(x?.label ?: "Terserah tim") })
        }
        Note(room.playing?.let { "Sedang diputar: $it" } ?: when {
            room.floor.wish == Show.FILM && room.show != Show.FILM -> "Belum ada tontonan: butuh Wi-Fi untuk film, atau video tim yang sudah jadi."
            room.floor.wish == null -> "Saat ada yang bekerja, layar ini menayangkan pekerjaannya langsung. Saat luang, tim bergantian membuka info terbaru dan menonton."
            else -> "Pilih Terserah tim supaya mereka menentukan sendiri lagi."
        })
    }
    room.seats.firstOrNull { it.id == room.picked }?.let { e ->
        Panel(Modifier.padding(top = 10.dp)) {
            Text("${e.name}, ${e.title}", style = MaterialTheme.typography.titleMedium)
            working[e.id]?.let { Body("Sekarang: ${it.task}") }
            val desk = state.desks[e.id]
            if (desk == null) Body(e.jobDesk, color = Muted) else { Note("Hasil kerja terakhir, ${desk.at.at("d MMM HH.mm")}: ${desk.task}"); Body(desk.text.take(700)) }
        }
    } ?: if (room.scene != null && room.picked != SCREEN) Note("Geser ke samping untuk memutar 360 derajat, dua jari ke atas atau bawah untuk mengubah tinggi pandangan, cubit untuk mendekat atau keluar ke angkasa. Ketuk karyawan untuk melihat layar kerjanya.", Modifier.padding(horizontal = 6.dp), color = Color(0xFFC6D2EA)) else Unit
}

@Composable
private fun Scene(room: Room, scene: LiveOffice, working: Map<String, Working>, state: AppState, note: String) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    // Larik baru di tiap susunan akan memicu susunan berikutnya tanpa henti, jadi yang dibandingkan isinya.
    val at = room.seats.map { it.id in working }
    val jobs by rememberUpdatedState(working)
    val data by rememberUpdatedState(state)
    val words by rememberUpdatedState(note)
    val app = context.applicationContext as? StudioApp
    /** Layar besar sudah memakai lembar film, jadi gambarnya boleh ditimpa. */
    var onFilm by remember(room) { mutableStateOf(false) }
    val screens = remember(room) { Screens { long -> app?.phone?.let { if (long) it.longProgress else it.progress }?.value ?: 0 } }
    // Kantor pusat memantau semua tim; ruang tim hanya orangnya sendiri.
    val watched by rememberUpdatedState(if (room.key == "kantor") state.staff else room.seats)
    LaunchedEffect(room.picked, room.seats) { scene.focus = when (room.picked) { null -> null; BOARD -> Office3D.BOARD; SCREEN -> Office3D.TV; else -> room.seats.indexOfFirst { it.id == room.picked }.takeIf { it >= 0 } } }
    // Halaman web dibuka satu per satu; yang sedang dilihat pemilik didahulukan.
    val browser = room.browser
    if (browser != null && room.open) {
        AndroidView({ browser.view }, Modifier.requiredSize(412.dp, 1100.dp))
        LaunchedEffect(room) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(1_500)
                var read = 0L
                while (true) {
                    val staff = room.seats.sortedByDescending { it.id == room.picked }.mapNotNull { screens.address(it, data) }
                    val news = screens.news(room.platform, data); val tv = news.map { it.second }
                    // Saat tim bekerja, halaman merekalah yang ditunggu layar besar.
                    val live = watched.filter { it.id in jobs }.mapNotNull { screens.address(it, data) }
                    runCatching { browser.visit((if (room.picked == null || room.picked == SCREEN) live + tv + staff else staff + live + tv).distinct()) }
                    // Yang tampil di layar besar juga dibaca Periset Tren tim itu saat mencari ide, bukan tim lain.
                    news.firstNotNullOfOrNull { (team, url) -> browser.page(url)?.takeIf { it.text.length > 200 && it.at > read }?.let { team to it } }?.let { (team, page) ->
                        read = page.at; app?.core?.send("seen", args("platform" to team, "text" to page.text))
                    }
                    delay(3_000)
                }
            }
        }
    }
    val cinema = room.cinema
    if (cinema != null && room.open) {
        AndroidView({ cinema.view }, Modifier.requiredSize(with(LocalDensity.current) { Cinema.WIDE.toDp() }, with(LocalDensity.current) { Cinema.HIGH.toDp() }))
        LaunchedEffect(room) {
            try { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    var reels = cinema.reels(room.platform, data); var checked = 0
                    while (true) {
                        if (++checked % 150 == 0) reels = cinema.reels(room.platform, data)
                        val show = screens.show(watched.any { it.id in jobs }, reels.isNotEmpty(), room.floor.wish)
                        if (show != room.show) { room.show = show; Native.officeFilm(room.floor.sim, show == Show.FILM) }
                        if (show == Show.FILM && !scene.outside) { cinema.play(reels, room.picked == SCREEN); if (onFilm) cinema.frame()?.let { scene.film(it) } } else cinema.pause()
                        room.playing = cinema.now?.takeIf { show == Show.FILM }?.let { "${it.title}, ${it.credit}" }
                        delay(66)
                    }
                } finally { cinema.pause() }
            } } finally { Native.officeFilm(room.floor.sim, false) }
        }
    }
    // Satu layar digambar ulang tiap kali giliran, supaya tidak ada gambar yang tersendat.
    LaunchedEffect(room, scene.ready) {
        if (!scene.ready) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var turn = 0
            val sheets = arrayOfNulls<Sheet>(room.seats.size + 2)
            while (true) {
                val web = { url: String -> browser?.page(url) }
                val n = room.seats.size + 2; val near = scene.focus?.let { if (it < 0) -it - 1 else it + 2 }
                val i = if (near != null && turn % 2 == 0) near else (if (near == null) turn else turn / 2) % n
                val old = sheets[i]; val here = i < 2 || scene.atDesk(i - 2)
                // Digambar di latar belakang dan dikirim sekali saja; setelah itu GPU yang menggulirnya.
                val sheet = withContext(Dispatchers.Default) { when (i) {
                    0 -> screens.board(room.platform, if (room.key == "clipper") "Papan Clipper" else "Papan Produksi ${room.platform?.label ?: "Kantor"}", words, data, old)
                    1 -> screens.tv(room.show, room.platform, watched, jobs, cinema?.now, data, web, old)
                    else -> room.seats.getOrNull(i - 2)?.let { screens.monitor(it, jobs[it.id], data, here, web, old) }
                } }
                if (sheet != null && sheet !== old && scene.picture(i, sheet)) sheets[i] = sheet
                if (i == 1) onFilm = sheets[1]?.key?.startsWith("film") == true
                turn++
                delay(if (room.open) 60 else 1_000)
            }
        }
    }
    LaunchedEffect(scene, at) { scene.busy = at.toBooleanArray() }
    LaunchedEffect(scene, room.open) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            scene.start()
            try {
                // Kantor mati cukup digambar sebentar sebagai latar, lalu berhenti total.
                if (!room.open) { delay(3_000); return@repeatOnLifecycle }
                while (true) { room.floor.start(); feel(room, scene); delay(250) }
            } finally { scene.stop() }
        }
    }
    val measure = rememberTextMeasurer()
    val names = remember(room.seats, working) {
        val style = TextStyle(color = Coal, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
        room.seats.map { e -> measure.measure(working[e.id]?.let { "${e.name}: ${it.task}" } ?: e.name, style, TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = 380)) }
    }
    val density = LocalDensity.current
    val said = remember(room) { mutableMapOf<String, TextLayoutResult>() }
    fun bubble(text: String) = said.getOrPut(text) {
        if (said.size > 40) said.clear()
        measure.measure(text, TextStyle(color = Coal, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium), TextOverflow.Ellipsis, maxLines = 6, constraints = Constraints(maxWidth = with(density) { 196.dp.roundToPx() }))
    }
    AndroidView(
        modifier = Modifier.fillMaxSize()
            .drawWithContent { drawContent(); scene.frame; labels(scene, names, room, working, ::bubble) }
            .pointerInput(scene) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero; var mine = false; var fingers = 1
                    while (true) {
                        val e = awaitPointerEvent()
                        fingers = maxOf(fingers, e.changes.count { it.pressed })
                        if (e.changes.none { it.pressed }) break
                        if (e.changes.any { it.isConsumed }) return@awaitEachGesture
                        moved += e.changes[0].positionChange()
                        // Geseran tegak tetap menggulir halaman.
                        if (!mine && fingers == 1 && abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x)) return@awaitEachGesture
                        if (fingers > 1 || abs(moved.x) > viewConfiguration.touchSlop) mine = true
                        if (!mine) continue
                        room.picked = null
                        if (fingers > 1) { scene.zoom /= e.calculateZoom(); val pan = e.calculatePan(); scene.turn -= pan.x / size.width * 120; scene.tilt += pan.y / size.height * 90 } else scene.turn -= e.changes[0].positionChange().x / size.width * 120
                        e.changes.forEach { it.consume() }
                    }
                    if (!mine && !scene.outside) {
                        val p = FloatArray(3)
                        fun far(up: Float = 0f) = (Offset(p[0] * size.width, p[1] * size.height + up) - down.position).getDistance()
                        val people = room.seats.indices.map { i -> scene.head(i, p); room.seats[i].id to far(22.dp.toPx()) }
                        val panes = listOf(BOARD to Office3D.BOARD, SCREEN to Office3D.TV).map { (k, w) -> scene.pane(w, p); k to far() * 1.2f }
                        val near = (people + panes).minByOrNull { it.second }?.takeIf { it.second < 48.dp.toPx() }?.first
                        room.picked = near?.takeIf { it != room.picked }
                    }
                }
            },
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(t: android.graphics.SurfaceTexture, w: Int, h: Int) { scene.surface(Surface(t)); scene.resize(w, h) }
                    override fun onSurfaceTextureSizeChanged(t: android.graphics.SurfaceTexture, w: Int, h: Int) = scene.resize(w, h)
                    override fun onSurfaceTextureDestroyed(t: android.graphics.SurfaceTexture): Boolean { scene.surface(null); return true }
                    override fun onSurfaceTextureUpdated(t: android.graphics.SurfaceTexture) = Unit
                }
            }
        },
    )
}

/** Wajah mengikuti suasana: penegur tampak tegas, yang ditegur menunduk. */
private fun feel(room: Room, scene: LiveOffice) {
    val angry = mutableSetOf<String>(); val sad = mutableSetOf<String>()
    for (i in room.seats.indices) room.floor.talk(scene.says(i))?.takeIf { it.scold }?.let { angry += it.from; sad += it.to }
    room.seats.forEachIndexed { i, e -> scene.mood(i, e.id in angry, e.id in sad) }
}

/** Balon ucapan lebih dulu, lalu papan nama. Yang bertugas digambar lebih dulu dan papannya menggeser ke atas bila bertumpuk. */
private fun DrawScope.labels(scene: LiveOffice, texts: List<TextLayoutResult>, room: Room, working: Map<String, Working>, bubble: (String) -> TextLayoutResult) {
    if (scene.outside || !room.open || scene.look == null) return
    val seats = room.seats; val picked = room.picked
    val at = Array(seats.size) { FloatArray(3).also { p -> scene.head(it, p) } }
    val placed = mutableListOf<Rect>()
    val padX = 7.dp.toPx(); val padY = 3.dp.toPx()
    for (i in seats.indices) {
        val says = scene.says(i); if (says == 0) continue
        val talk = room.floor.talk(says) ?: continue; val line = room.floor.line(says) ?: continue
        // Yang bicara di luar pandangan tidak diberi balon supaya papan dan layar tetap terbaca.
        if (at[i][2] <= 0f || at[i][0] !in 0f..1f || at[i][1] !in 0f..0.95f) continue
        val text = bubble(line); val pad = 9.dp.toPx(); val tail = 9.dp.toPx()
        val w = text.size.width + pad * 2; val h = text.size.height + pad * 1.5f
        val tip = Offset((at[i][0] * size.width).coerceIn(24f, size.width - 24f), (at[i][1] * size.height).coerceIn(h + tail + 4f, size.height - 4f))
        var box = Rect(Offset((tip.x - w / 2).coerceIn(4f, (size.width - w - 4f).coerceAtLeast(4f)), tip.y - tail - h), Size(w, h))
        repeat(4) { placed.firstOrNull { it.overlaps(box) }?.let { box = box.translate(0f, it.top - box.bottom - 6f) } }
        placed += box
        val color = if (talk.scold && says > 0) Color(0xFFFFE1DC) else Color.White; val r = CornerRadius(13.dp.toPx())
        drawRoundRect(Color(0x33000000), box.topLeft + Offset(0f, 5f), box.size, r)
        drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo((tip.x - tail).coerceAtLeast(box.left + 14f), box.bottom - 2f); lineTo((tip.x + tail).coerceAtMost(box.right - 14f), box.bottom - 2f); close() }, color)
        drawRoundRect(color, box.topLeft, box.size, r)
        drawText(text, topLeft = box.topLeft + Offset(pad, pad * 0.75f))
    }
    if (picked != null) return
    for (i in seats.indices.sortedWith(compareBy({ seats[it].id !in working }, { at[it][2] }))) {
        val text = texts.getOrNull(i) ?: continue
        val busy = seats[i].id in working
        if (scene.says(i) != 0) continue
        // Papan nama orang di luar pandangan dulu menumpuk di tepi dan menutupi ruangan.
        if (at[i][2] <= 0f || at[i][0] !in 0.02f..0.98f || at[i][1] !in 0f..1f) continue
        // Di ruangan ramai, nama yang luang baru muncul setelah didekati supaya orangnya tetap kelihatan.
        if (!busy && seats.size > 12 && scene.zoom > 0.8f) continue
        val w = text.size.width + padX * 2; val h = text.size.height + padY * 2
        val x = (at[i][0] * size.width - w / 2).coerceIn(4f, (size.width - w - 4f).coerceAtLeast(4f))
        var box = Rect(Offset(x, at[i][1] * size.height - h), Size(w, h))
        repeat(8) { placed.firstOrNull { it.overlaps(box) }?.let { box = box.translate(0f, it.top - box.bottom - 2f) } }
        // Nama yang tidak kebagian tempat lebih baik hilang daripada menutupi tugas orang lain.
        if (!busy && at[i][1] * size.height - box.bottom > h * 1.5f) continue
        placed += box
        drawRoundRect(if (busy) Sun else Color.White.copy(alpha = 0.86f), box.topLeft, box.size, CornerRadius(h.coerceAtMost(22.dp.toPx()) / 2))
        drawText(text, topLeft = box.topLeft + Offset(padX, padY))
    }
}

private fun talks(state: AppState, staff: List<Employee>): List<Talk> { val ids = staff.map { it.id }.toSet(); return state.talks.filter { it.from in ids && it.to in ids }.take(30) }

/** Percakapan terakhir di ruangan ini, supaya yang terlewat di balon tetap bisa dibaca. */
@Composable
private fun Talks(state: AppState, mine: List<Talk>) {
    fun name(id: String) = state.staff.firstOrNull { it.id == id }?.name ?: "Mantan karyawan"
    Section("Obrolan tim", frame = 300.dp) {
        for (t in mine) Column(Modifier.padding(horizontal = 8.dp)) {
            Note("${t.at.at("HH.mm")}  ${name(t.from)} ${if (t.scold) "menegur" else "kepada"} ${name(t.to)}", color = if (t.scold) Danger else Muted)
            Body(t.text)
            t.lines.drop(1).forEachIndexed { i, x -> Body("${name(if (i % 2 == 0) t.to else t.from)}: $x", color = if (i % 2 == 0) Muted else Ink) }
            if (t.agreed.isNotEmpty()) Note("Disepakati: ${t.agreed}")
        }
    }
}
