package com.filatune.k2.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet

/** Panel suhu yang bisa diubah pengguna di atas preset filamen (disimpan per filamen). */
@Composable
fun TemperaturePanel(v: ProfileValues, modifier: Modifier = Modifier) {
    Panel(modifier, accent = Coral) {
        TemperatureEditor(v)
    }
}

/** Isi panel suhu tanpa bingkai (dipakai juga di dalam panel slicer). */
@Composable
fun TemperatureEditor(v: ProfileValues) {
    val id = v.filament.id
    val o = UserTemps.of(id)
    val p = v.presetTemps
    val t = v.filament.traits
    fun save(n: TempOverride) = UserTemps.set(id, n)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Suhu (bisa diatur sendiri)", color = Coral, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (!o.isEmpty) Pill("Kustom", Amber)
    }
    Text(
        "Nilai awal = preset ${v.filament.name} untuk opsi & nozzle ini. Ubah bila filamen atau ruangan Anda butuh suhu lain; " +
            "tersimpan untuk ${v.filament.name} dan dipakai di semua opsi, slicer & cetak lewat LAN.",
        color = TextLow,
        fontSize = 11.sp,
    )
    Spacer(Modifier.height(4.dp))
    val firstNozzleFollow = o.nozzle?.let { it + p.nozzleFirst - p.nozzle } ?: p.nozzleFirst
    val firstBedFollow = o.bed?.let { it + p.bedFirst - p.bed } ?: p.bedFirst
    TempRow(
        "Nozzle", v.nozzleTemp, p.nozzle, o.nozzle != null, TempOverride.NOZZLE_RANGE, "anjuran ${t.nozzleRange.first}–${t.nozzleRange.last}", Coral,
    ) { save(o.copy(nozzle = it.takeIf { x -> x != p.nozzle })) }
    TempRow(
        "Nozzle layer awal", v.nozzleTempFirstLayer, p.nozzleFirst, o.nozzleFirst != null, TempOverride.NOZZLE_RANGE,
        if (o.nozzleFirst == null) "ikut nozzle" else "diatur sendiri", Coral,
    ) { save(o.copy(nozzleFirst = it.takeIf { x -> x != firstNozzleFollow })) }
    TempRow(
        "Bed", v.bedTemp, p.bed, o.bed != null, TempOverride.BED_RANGE, "anjuran ${t.bedRange.first}–${t.bedRange.last}", Amber,
    ) { save(o.copy(bed = it.takeIf { x -> x != p.bed })) }
    TempRow(
        "Bed layer awal", v.bedTempFirstLayer, p.bedFirst, o.bedFirst != null, TempOverride.BED_RANGE,
        if (o.bedFirst == null) "ikut bed" else "diatur sendiri", Amber,
    ) { save(o.copy(bedFirst = it.takeIf { x -> x != firstBedFollow })) }
    TempRow(
        "Chamber", v.chamberTemp, p.chamber, o.chamber != null, TempOverride.CHAMBER_RANGE,
        "anjuran ${t.chamberRange.first}–${t.chamberRange.last} · >40 pemanas aktif", Violet,
    ) { save(o.copy(chamber = it.takeIf { x -> x != p.chamber })) }
    if (!o.isEmpty) {
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = { save(TempOverride.NONE) }, modifier = Modifier.fillMaxWidth()) {
            Text("Kembalikan semua suhu ke preset")
        }
    }
}

@Composable
private fun TempRow(
    label: String,
    value: Int,
    preset: Int,
    custom: Boolean,
    range: IntRange,
    hint: String,
    color: Color,
    onSet: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                (if (custom || value != preset) "preset $preset · " else "") + hint + " °C",
                color = TextLow,
                fontSize = 10.sp,
                maxLines = 2,
            )
        }
        Step(label, -5, value, range, color, onSet)
        Step(label, -1, value, range, color, onSet)
        Text(
            "$value°",
            color = if (custom) Amber else TextHigh,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(52.dp).padding(horizontal = 2.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Step(label, 1, value, range, color, onSet)
        Step(label, 5, value, range, color, onSet)
    }
}

@Composable
private fun Step(label: String, delta: Int, value: Int, range: IntRange, color: Color, onSet: (Int) -> Unit) {
    val next = (value + delta).coerceIn(range)
    val enabled = next != value
    val text = (if (delta > 0) "+" else "−") + kotlin.math.abs(delta)
    Box(
        Modifier
            .padding(start = 3.dp)
            .size(width = 36.dp, height = 30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = if (enabled) 0.16f else 0.05f))
            .clickable(enabled = enabled, role = Role.Button) { onSet(next) }
            .semantics { contentDescription = "$label $text °C" },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) color else TextMid.copy(alpha = 0.4f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
