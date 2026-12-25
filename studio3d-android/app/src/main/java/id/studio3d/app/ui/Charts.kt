package id.studio3d.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
        Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = data.joinToString { "${day(it)} ${it.views}" } }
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
        drawCircle(Color.White, 6.dp.toPx(), at(picked)); drawCircle(color, 4.dp.toPx(), at(picked))
    }
    Row { Note(day(data.first()), Modifier.weight(1f)); Note("puncak ${top.compact()}"); Text(day(data.last()), Modifier.weight(1f), color = Muted, textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall) }
}

val dayNames = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")

/** Peta jam × hari; warna makin pekat berarti skor makin tinggi. */
@Composable
fun HourMap(scores: List<HourScore>, color: Color) {
    val hours = scores.map { it.hour }.distinct().sorted()
    var picked by remember(scores) { mutableStateOf(scores.maxBy { it.score }) }
    Body("${dayNames[picked.day - 1]} pukul ${"%02d.00".format(picked.hour)}: skor ${picked.score} dari 100")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (h in hours) Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            Note("%02d".format(h), Modifier.width(24.dp))
            for (d in 1..7) {
                val s = scores.firstOrNull { it.day == d && it.hour == h }
                Box(
                    Modifier.weight(1f).height(26.dp).clip(RoundedCornerShape(4.dp))
                        .background(s?.let { lerp(lerp(Color.White, color, 0.2f), color, it.score / 100f) } ?: Paper)
                        .clickable(enabled = s != null) { s?.let { picked = it } },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Note("", Modifier.width(24.dp))
            for (d in dayNames) Text(d, Modifier.weight(1f), color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
        }
    }
}
