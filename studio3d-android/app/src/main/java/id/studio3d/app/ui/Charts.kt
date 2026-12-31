package id.studio3d.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import id.studio3d.app.core.Reach
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.studio3d.app.core.HourScore
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Snapshot
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ChannelBars(values: List<Pair<Platform, Long>>) {
    val max = values.maxOf { it.second }.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((p, v) in values) Row(verticalAlignment = Alignment.CenterVertically) {
            Body(p.label, Modifier.width(84.dp))
            Box(Modifier.weight(1f)) {
                Box(
                    Modifier.fillMaxWidth((v.toFloat() / max).coerceAtLeast(0.006f)).height(18.dp)
                        .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(p.color),
                )
            }
            Text(v.compact(), Modifier.width(70.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Total tayangan per hari. Ketuk grafik untuk membaca satu titik. */
@Composable
fun ViewsLine(data: List<Snapshot>, color: Color) {
    var picked by remember(data.size) { mutableStateOf(data.lastIndex) }
    val fmt = DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID"))
    fun day(s: Snapshot) = LocalDate.parse(s.day).format(fmt)
    val p = data[picked]
    Body("${day(p)}: ${p.views.compact()} tayangan, ${p.followers.compact()} pengikut")
    val top = data.maxOf { it.views }.coerceAtLeast(1)
    Canvas(
        Modifier.fillMaxWidth().height(LocalTall.current?.let { (it - 180.dp).coerceAtLeast(110.dp) } ?: 150.dp).semantics { contentDescription = data.joinToString { "${day(it)} ${it.views}" } }
            .pointerInput(data) { detectTapGestures { o -> picked = (o.x / size.width * (data.size - 1) + 0.5f).toInt().coerceIn(data.indices) } },
    ) {
        val pad = 8.dp.toPx()
        fun at(i: Int) = Offset(
            pad + (size.width - 2 * pad) * if (data.size == 1) 0.5f else i / (data.size - 1f),
            size.height - pad - (size.height - 2 * pad) * data[i].views / top,
        )
        for (g in 0..2) { val y = pad + (size.height - 2 * pad) * g / 2; drawLine(Line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
        val path = Path().apply { data.indices.forEach { i -> at(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
        drawLine(Color(0xFF8A93A3), Offset(at(picked).x, 0f), Offset(at(picked).x, size.height), 1.dp.toPx())
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Paper, 6.dp.toPx(), at(picked)); drawCircle(color, 4.dp.toPx(), at(picked))
    }
    Row { Note(day(data.first()), Modifier.weight(1f)); Note("puncak ${top.compact()}"); Text(day(data.last()), Modifier.weight(1f), color = Muted, textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall) }
}

val dayNames = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")

/** Peta jam x hari sepanjang seminggu; makin terang makin besar peluangnya. Ketuk satu kotak untuk membacanya. */
@Composable
fun HourMap(scores: List<HourScore>, color: Color) {
    val best = remember(scores) { scores.sortedByDescending { it.score } }
    var picked by remember(scores) { mutableStateOf(best.first()) }
    val grid = remember(scores) { scores.associateBy { it.day to it.hour } }
    val top = remember(scores) { (1..7).mapNotNull { d -> best.firstOrNull { it.day == d } } }
    fun name(s: HourScore) = "${dayNames[s.day - 1]} ${"%02d.00".format(s.hour)}"
    Text("Paling bagus ${name(best.first())}", style = MaterialTheme.typography.titleLarge)
    Note("Lalu ${best.drop(1).take(3).joinToString { name(it) }}")
    fun tint(s: HourScore?) = if (s == null) Color(0xFF0A1C3E) else lerp(Color(0xFF12305F), color, (s.score / 100f).let { it * it })
    Row {
        Column(Modifier.width(30.dp)) { for (d in dayNames) Box(Modifier.height(24.dp), Alignment.CenterStart) { Note(d) } }
        Canvas(
            Modifier.weight(1f).height(168.dp).semantics { contentDescription = "Jam terbaik tiap hari: " + top.joinToString { name(it) } }
                .pointerInput(scores) { detectTapGestures { o -> grid[(o.y / size.height * 7).toInt().coerceIn(0, 6) + 1 to (o.x / size.width * 24).toInt().coerceIn(0, 23)]?.let { picked = it } } },
        ) {
            val w = size.width / 24; val h = size.height / 7; val gap = 1.dp.toPx(); val round = CornerRadius(2.5.dp.toPx())
            for (d in 1..7) for (hour in 0..23) drawRoundRect(tint(grid[d to hour]), Offset(hour * w + gap / 2, (d - 1) * h + gap), Size(w - gap, h - gap * 2), round)
            for (s in top) drawCircle(Color.White, 2.2.dp.toPx(), Offset((s.hour + 0.5f) * w, (s.day - 0.5f) * h))
            drawRoundRect(Color.White, Offset(picked.hour * w, (picked.day - 1) * h), Size(w, h), round, style = Stroke(1.6.dp.toPx()))
        }
    }
    Row(Modifier.padding(start = 30.dp)) { for (h in listOf(0, 6, 12, 18)) Note("%02d".format(h), Modifier.weight(1f)) }
    Body("${name(picked)}: skor ${picked.score} dari 100" + if (picked == best.first()) ", tertinggi minggu ini" else "")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Note("Sepi"); for (i in 0..4) Box(Modifier.width(18.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(tint(HourScore(1, 0, i * 25)))); Note("Ramai. Titik putih: jam terbaik hari itu")
    }
}

/** Seberapa jauh video disebarkan platformnya, dan apa yang bisa dilakukan bila tertahan. */
@Composable
fun Spread(name: String, r: Reach) = Section(if (name.isEmpty()) "Penyebaran video" else "Penyebaran video $name") {
    Panel {
        Body(r.verdict, color = if (r.blocked) Danger else Ink)
        if (r.ways.isNotEmpty()) { Note("Tayangan tengah menurut cara terbit"); for (w in r.ways) Row { Column(Modifier.weight(1f)) { Body(w.name); Note("${w.videos} video") }; Text(w.views.compact(), style = MaterialTheme.typography.titleMedium) } }
        r.steps.forEachIndexed { i, x -> Body("${i + 1}. $x") }
    }
}
