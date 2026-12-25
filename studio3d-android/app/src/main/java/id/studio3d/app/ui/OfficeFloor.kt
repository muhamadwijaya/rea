package id.studio3d.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Job
import id.studio3d.app.core.LogEntry
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working

private val Wood = Color(0xFFC98F5A)
private val WoodDark = Color(0xFF9A6638)
private val Floor = Color(0xFFE3D6C6)
private val FloorLine = Color(0xFFD3C3AF)
private const val PER_ROW = 3

/** Pandangan ke dalam ruang kerja satu tim: siapa di mejanya, siapa yang sedang bekerja, dan apa yang dikerjakan. */
fun LazyListScope.office(name: String, color: Color, staff: List<Employee>, working: Map<String, Working>, jobs: List<Job>, log: List<LogEntry>, state: AppState) {
    item { Room(name, color, staff, working, jobs) }
    item { Section("Aktivitas ruang ini") { if (log.isEmpty()) Panel { Body("Belum ada kegiatan. Setiap langkah tim akan tercatat di sini.", color = Muted) } } }
    items(log.take(40)) { LogRow(it, state) }
}

@Composable
private fun Room(name: String, color: Color, staff: List<Employee>, working: Map<String, Working>, jobs: List<Job>) {
    var picked by rememberSaveable(name) { mutableStateOf<String?>(null) }
    Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Floor)) {
        Wall(name, color, staff.count { it.id in working }, jobs)
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.matchParentSize()) {
                val board = 34.dp.toPx()
                var y = board
                while (y < size.height) { drawLine(FloorLine, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += board }
            }
            Column(Modifier.padding(horizontal = 6.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                for (row in staff.chunked(PER_ROW)) {
                    // Papan tugas satu baris meja penuh, supaya kalimatnya terbaca di layar sempit.
                    for (e in row.filter { it.id in working }) Bubble("${e.name}: ${working.getValue(e.id).task}")
                    Row(Modifier.fillMaxWidth()) {
                        for (e in row) Desk(e, color, e.id in working, picked == e.id, Modifier.weight(1f)) { picked = if (picked == e.id) null else e.id }
                        repeat(PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    row.firstOrNull { it.id == picked }?.let { e -> Bubble("${e.title}. ${e.jobDesk}", Color.White) }
                }
            }
        }
    }
}

@Composable
private fun Bubble(text: String, color: Color = Sun) = Text(
    text, Modifier.padding(horizontal = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color).padding(horizontal = 12.dp, vertical = 8.dp),
    color = Ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
)

@Composable
private fun Wall(name: String, color: Color, busy: Int, jobs: List<Job>) = Row(
    Modifier.fillMaxWidth().background(lerp(color, Color.White, 0.72f)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val next = jobs.filter { it.stage !in setOf(Stage.LIVE, Stage.FAILED, Stage.SHARE) }.minByOrNull { it.slotAt }
    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (busy == 0) "Ruang $name sedang santai" else "$busy orang bekerja di ruang $name", style = MaterialTheme.typography.titleMedium)
        if (next == null) Note("Papan produksi kosong")
        else {
            Note("${next.script?.title ?: next.idea?.title ?: "Video baru"}: ${next.stage.label}, tayang ${next.slotAt.at("EEE HH.mm")}")
            StageBar(next)
        }
    }
    // Jendela mengikuti jam di ponsel: terang saat siang, gelap berbintang saat malam.
    val hour = java.time.LocalTime.now().hour
    Canvas(Modifier.size(74.dp, 82.dp)) {
        val u = 1.dp.toPx()
        drawRoundRect(Color.White, cornerRadius = CornerRadius(8 * u))
        val sky = if (hour in 6..17) Color(0xFF8FD0F5) else Color(0xFF23294F)
        val w = (size.width - 15 * u) / 2; val h = (size.height - 15 * u) / 2
        for (c in 0..1) for (r in 0..1) drawRect(sky, Offset(5 * u + c * (w + 5 * u), 5 * u + r * (h + 5 * u)), Size(w, h))
        drawCircle(if (hour in 6..17) Sun else Color(0xFFF4F0D8), 7 * u, Offset(size.width * 0.72f, size.height * 0.26f))
    }
}

@Composable
private fun Desk(e: Employee, color: Color, busy: Boolean, picked: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(12.dp)).background(if (picked) Color.White.copy(alpha = 0.55f) else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(96.dp, 78.dp), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.padding(end = 26.dp)) { RobotFace(color, busy, 48.dp) }
        Canvas(Modifier.matchParentSize()) {
            val u = 1.dp.toPx()
            fun box(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) = drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
            box(55f, 16f, 34f, 25f, 3f, Ink)
            box(58f, 19f, 28f, 19f, 1f, if (busy) Color(0xFF9BE8C4) else Color(0xFF4A5468))
            if (busy) for (i in 0..2) box(61f, 22f + i * 5f, listOf(20f, 13f, 17f)[i], 2f, 1f, Ink)
            box(69f, 41f, 6f, 4f, 0f, Ink)
            box(2f, 45f, 92f, 9f, 3f, Wood)
            box(8f, 54f, 6f, 22f, 1f, WoodDark); box(82f, 54f, 6f, 22f, 1f, WoodDark)
            box(14f, 54f, 68f, 6f, 0f, WoodDark)
        }
    }
    Text(e.name, style = MaterialTheme.typography.titleMedium, fontSize = 14.sp, maxLines = 1)
    Text(e.title, Modifier.height(32.dp), color = Ink.copy(alpha = 0.75f), fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
