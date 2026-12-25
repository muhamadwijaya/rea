package id.studio3d.app.ui

import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import id.studio3d.app.media.Office3D
import kotlin.math.abs

/** Lebih banyak dari ini ruangannya terlalu sesak untuk layar ponsel. */
private const val SEATS = 16

/** Satu ruangan beserta siapa yang menempati tiap mejanya. [scene] null bila ponsel tidak bisa membuka mesin 3D. */
@Stable
class Room(val scene: Office3D?, seats: List<Employee>) {
    var seats by mutableStateOf(seats)
    var picked by mutableStateOf<String?>(null)
    var frame by mutableLongStateOf(0L)
}

/** Ruangan dipertahankan selama halamannya terbuka, jadi menggulir layar tidak mengulang simulasinya. */
@Composable
fun rememberRoom(staff: List<Employee>, working: Map<String, Working>, accent: Int): Room {
    val context = LocalContext.current
    val count = staff.size.coerceAtMost(SEATS)
    val room = remember(count) {
        val hour = java.time.LocalTime.now().hour
        // Tanpa mesin 3D halaman tetap berguna: daftar tugas dan aktivitas ada di bawahnya.
        val scene = if (count == 0) null else try { Office3D(context, count, accent, hour !in 6..17) } catch (e: Throwable) { android.util.Log.w("Kantor", "Mesin 3D tidak tersedia", e); null }
        Room(scene, seat(emptyList(), staff, working, count))
    }
    DisposableEffect(room) { onDispose { room.scene?.close() } }
    LaunchedEffect(room, staff, working) {
        room.seats = seat(room.seats, staff, working, count)
        room.seats.forEachIndexed { i, e -> room.scene?.paint(i, e.platform?.accent ?: accent) }
    }
    return room
}

/** Yang sedang bekerja selalu punya meja; sisanya tetap di tempat semula supaya tidak berpindah-pindah. */
internal fun seat(old: List<Employee>, staff: List<Employee>, working: Map<String, Working>, count: Int): List<Employee> {
    val byId = staff.associateBy { it.id }
    val seats = old.map { byId[it.id] }.toMutableList<Employee?>()
    while (seats.size < count) seats += null
    // Tamu dari tiap tim bergiliran, bukan satu tim penuh lebih dulu.
    val waiting = staff.groupBy { it.platform }.values.let { teams -> (0 until (teams.maxOfOrNull { it.size } ?: 0)).flatMap { i -> teams.mapNotNull { it.getOrNull(i) } } }
        .filter { e -> seats.none { it?.id == e.id } }.sortedByDescending { it.id in working }.toMutableList()
    for (i in seats.indices) if (seats[i] == null && waiting.isNotEmpty()) seats[i] = waiting.removeAt(0)
    for (e in waiting.filter { it.id in working }) seats.indexOfLast { it != null && it.id !in working }.takeIf { it >= 0 }?.let { seats[it] = e }
    return seats.filterNotNull().take(count)
}

/** Pandangan ke dalam ruang kerja satu tim: siapa di mejanya, siapa yang berjalan-jalan, dan apa yang dikerjakan. */
fun LazyListScope.office(room: Room?, name: String, staff: List<Employee>, working: Map<String, Working>, jobs: List<Job>, log: List<LogEntry>, state: AppState) {
    if (room != null) item { OfficeView(room, working) }
    item { Panel(Modifier.padding(horizontal = 16.dp)) { Production(name, staff.count { it.id in working }, jobs) } }
    item { Section("Aktivitas ruang ini") { if (log.isEmpty()) Panel { Body("Belum ada kegiatan. Setiap langkah tim akan tercatat di sini.", color = Muted) } } }
    items(log.take(40)) { LogRow(it, state) }
}

@Composable
private fun Production(name: String, busy: Int, jobs: List<Job>) {
    val next = jobs.filter { it.stage !in setOf(Stage.LIVE, Stage.FAILED, Stage.SHARE) }.minByOrNull { it.slotAt }
    Text(if (busy == 0) "Ruang $name sedang santai" else "$busy orang bekerja di ruang $name", style = MaterialTheme.typography.titleMedium)
    if (next == null) Note("Papan produksi kosong")
    else {
        Note("${next.script?.title ?: next.idea?.title ?: "Video baru"}: ${next.stage.label}, tayang ${next.slotAt.at("EEE HH.mm")}")
        StageBar(next)
    }
}

@Composable
fun OfficeView(room: Room, working: Map<String, Working>) = Column(Modifier.padding(16.dp).fillMaxWidth()) {
    val night = java.time.LocalTime.now().hour !in 6..17
    Box(
        Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(if (night) listOf(Color(0xFF1D2447), Color(0xFF4A3F75)) else listOf(Color(0xFFA9DAF7), Color(0xFFEAF6FD))))
            .semantics { contentDescription = "Kantor 3D, ${room.seats.count { it.id in working }} dari ${room.seats.size} karyawan sedang bekerja" },
    ) {
        val scene = room.scene
        if (scene == null) Body("Kantor 3D tidak bisa dibuka di ponsel ini.", Modifier.align(Alignment.Center), color = if (night) Color.White else Ink)
        else Scene(room, scene, working)
    }
    room.seats.firstOrNull { it.id == room.picked }?.let { e ->
        Panel(Modifier.padding(top = 10.dp)) {
            Text("${e.name}, ${e.title}", style = MaterialTheme.typography.titleMedium)
            working[e.id]?.let { Body("Sekarang: ${it.task}") }
            Body(e.jobDesk, color = Muted)
        }
    } ?: if (room.scene != null) Note("Geser ke samping untuk memutar, cubit untuk mendekat, ketuk karyawan untuk melihat tugasnya.", Modifier.padding(top = 8.dp)) else Unit
}

@Composable
private fun Scene(room: Room, scene: Office3D, working: Map<String, Working>) {
    val owner = LocalLifecycleOwner.current
    val busy by androidx.compose.runtime.rememberUpdatedState(BooleanArray(room.seats.size) { room.seats[it].id in working })
    LaunchedEffect(scene) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) withFrameNanos { now ->
                // 30 gambar per detik cukup halus dan hemat baterai.
                if (now - last < 31_000_000) return@withFrameNanos
                val dt = if (last == 0L) 0.033f else ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                scene.step(dt, busy)
                scene.render(now)
                room.frame = now
            }
        }
    }
    val measure = rememberTextMeasurer()
    val names = remember(room.seats, working) {
        val style = TextStyle(color = Ink, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
        room.seats.map { e -> measure.measure(working[e.id]?.let { "${e.name}: ${it.task}" } ?: e.name, style, TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = 380)) }
    }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(380.dp)
            .drawWithContent { drawContent(); room.frame; labels(scene, names, room.seats, working, room.picked) }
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
                        if (fingers > 1) scene.zoom /= e.calculateZoom() else scene.turn -= e.changes[0].positionChange().x / size.width * 120
                        e.changes.forEach { it.consume() }
                    }
                    if (!mine) {
                        val p = FloatArray(3)
                        val near = room.seats.indices.map { i -> scene.head(i, p); i to (Offset(p[0] * size.width, p[1] * size.height + 22.dp.toPx()) - down.position).getDistance() }.minByOrNull { it.second }
                        room.picked = near?.takeIf { it.second < 44.dp.toPx() }?.let { room.seats[it.first].id }?.takeIf { it != room.picked }
                    }
                }
            },
        factory = { context ->
            TextureView(context).apply {
                isOpaque = false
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

/** Papan nama di atas kepala. Yang bertugas digambar lebih dulu dan papannya menggeser ke atas bila bertumpuk. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.labels(scene: Office3D, texts: List<TextLayoutResult>, seats: List<Employee>, working: Map<String, Working>, picked: String?) {
    val at = Array(seats.size) { FloatArray(3).also { p -> scene.head(it, p) } }
    val placed = mutableListOf<Rect>()
    val padX = 7.dp.toPx(); val padY = 3.dp.toPx()
    for (i in seats.indices.sortedWith(compareBy({ seats[it].id !in working }, { at[it][2] }))) {
        val text = texts.getOrNull(i) ?: continue
        val busy = seats[i].id in working
        // Di ruangan ramai, nama yang luang baru muncul setelah didekati supaya orangnya tetap kelihatan.
        if (!busy && seats[i].id != picked && seats.size > 12 && scene.zoom > 0.8f) continue
        val w = text.size.width + padX * 2; val h = text.size.height + padY * 2
        val x = (at[i][0] * size.width - w / 2).coerceIn(4f, (size.width - w - 4f).coerceAtLeast(4f))
        var box = Rect(Offset(x, at[i][1] * size.height - h), Size(w, h))
        repeat(8) { placed.firstOrNull { it.overlaps(box) }?.let { box = box.translate(0f, it.top - box.bottom - 2f) } }
        // Nama yang tidak kebagian tempat lebih baik hilang daripada menutupi tugas orang lain.
        if (!busy && at[i][1] * size.height - box.bottom > h * 1.5f) continue
        placed += box
        drawRoundRect(if (busy) Sun else Color.White.copy(alpha = if (seats[i].id == picked) 1f else 0.86f), box.topLeft, box.size, CornerRadius(h.coerceAtMost(22.dp.toPx()) / 2))
        drawText(text, topLeft = box.topLeft + Offset(padX, padY))
    }
}
