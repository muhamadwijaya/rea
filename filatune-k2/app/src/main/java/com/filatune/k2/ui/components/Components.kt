package com.filatune.k2.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import com.filatune.k2.R
import com.filatune.k2.backend.engine.SheetRow
import com.filatune.k2.ui.visual.SettingVisual
import com.filatune.k2.backend.model.Advice
import com.filatune.k2.backend.model.Origin
import com.filatune.k2.backend.model.Severity
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy850
import com.filatune.k2.ui.theme.OnStopRed
import com.filatune.k2.ui.theme.StopRed
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.originColor
import com.filatune.k2.ui.theme.severityColor

/** Logo SHARX 3D Printing (vektor hasil tracing dari logo pemilik). */
@Composable
fun SharxLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.sharx_logo),
        contentDescription = "SHARX 3D Printing",
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

/** Warna chip pilihan dengan aksen [accent] (dipakai panel slicer & support). */
@Composable
fun chipColors(accent: Color) = FilterChipDefaults.filterChipColors(
    selectedContainerColor = accent.copy(alpha = 0.22f),
    selectedLabelColor = accent,
    labelColor = TextHigh,
)

/** Tombol batal/stop: merah menyala supaya aksi menghentikan tidak tertukar dengan tombol hijau. */
@Composable
fun StopButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = StopRed, contentColor = OnStopRed),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontWeight = FontWeight.Bold)
    }
}

/** Varian teks dari [StopButton], untuk tombol batal di dialog. */
@Composable
fun StopTextButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, color = StopRed, fontWeight = FontWeight.Bold) }
}

@Composable
fun Panel(modifier: Modifier = Modifier, accent: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Navy850,
        border = BorderStroke(1.dp, accent?.copy(alpha = 0.55f) ?: Navy700),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** [Panel] untuk tata letak desktop: mengisi tinggi yang diberikan (mis. `weight`), isi memakai `weight` sendiri. */
@Composable
fun FillPanel(modifier: Modifier = Modifier, accent: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Navy850,
        border = BorderStroke(1.dp, accent?.copy(alpha = 0.55f) ?: Navy700),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), content = content)
    }
}

@Composable
fun SectionTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = TextHigh)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextLow)
    }
}

@Composable
fun Pill(text: String, color: Color, filled: Boolean = false) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color else color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = if (filled) 1f else 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text,
            color = if (filled) Color(0xFF0B0F14) else color,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun StatTile(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = Navy800, border = BorderStroke(1.dp, color.copy(alpha = 0.35f))) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = TextAlign.Center, maxLines = 1)
            Text(label, color = TextMid, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 13.sp)
        }
    }
}

@Composable
fun Rating(label: String, value: Int, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMid, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
        repeat(5) { i ->
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .height(8.dp)
                    .width(26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (i < value) color else Navy700),
            )
        }
    }
}

@Composable
fun KeyValue(label: String, value: String, valueColor: Color = TextHigh) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, color = TextMid, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp).padding(end = 10.dp))
        Text(value, color = valueColor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
fun AdviceBox(advice: Advice) {
    val color = severityColor(advice.severity)
    val label = when (advice.severity) {
        Severity.INFO -> "INFO"
        Severity.CAUTION -> "PERHATIAN"
        Severity.DANGER -> "PENTING"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(74.dp).padding(top = 2.dp))
        Text(advice.text, color = TextHigh, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
fun OriginDot(origin: Origin) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(originColor(origin)))
}

/**
 * Satu baris setting: nama & nilai (bahasa Inggris seperti di slicer), catatan Indonesia di bawah nama.
 * Ketuk untuk membuka animasi dan penjelasan fungsi setting.
 */
@Composable
fun SettingRow(
    row: SheetRow,
    expanded: Boolean,
    last: Boolean,
    onToggle: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(if (expanded) SharxGreen.copy(alpha = 0.07f) else Color.Transparent)
                .clickable(onClickLabel = "Lihat animasi & penjelasan", onClick = onToggle)
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1.2f)) {
                Text(row.name, color = if (row.active) TextHigh else TextLow, style = MaterialTheme.typography.bodyMedium)
                if (row.note.isNotEmpty()) Text(row.note, color = TextLow, fontSize = 11.sp, lineHeight = 13.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(0.8f), horizontalAlignment = Alignment.End) {
                Text(
                    row.value,
                    color = when {
                        !row.active -> TextLow
                        row.origin == Origin.DEFAULT -> TextMid
                        else -> SharxGreen
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OriginDot(row.origin)
                    Text(
                        " " + if (row.active) row.origin.label else "tidak aktif",
                        color = if (row.active) originColor(row.origin) else TextLow,
                        fontSize = 10.sp,
                    )
                }
            }
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = if (expanded) SharxGreen else TextLow,
                modifier = Modifier.padding(start = 2.dp).size(20.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp)) {
                SettingVisual(row.visual, "Animasi ${row.name}")
                Spacer(Modifier.height(8.dp))
                Text("Fungsi", color = Amber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(row.desc, color = TextHigh, style = MaterialTheme.typography.bodySmall)
                if (!row.active) {
                    Spacer(Modifier.height(4.dp))
                    Text("Tidak aktif: nilai ini baru berpengaruh bila fitur induknya dinyalakan.", color = TextLow, fontSize = 11.sp)
                }
                extra?.invoke()
            }
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(Navy700))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OriginLegend() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Origin.entries.forEach { o ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OriginDot(o)
                Text(" " + o.legend, color = TextMid, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun Bullet(text: String, index: Int? = null, color: Color = SharxGreen) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Box(Modifier.width(26.dp)) {
            if (index != null) {
                Text("$index.", color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            } else {
                Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(color))
            }
        }
        Text(text, color = TextHigh, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
fun Divider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(Navy600.copy(alpha = 0.6f)))
}
