package com.filatune.k2.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.printer.CfsSlot
import com.filatune.k2.backend.printer.FeedPlan
import com.filatune.k2.backend.printer.FeedTarget
import com.filatune.k2.backend.printer.FilamentRouting
import com.filatune.k2.backend.printer.FilamentSource
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.SpoolIcon
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Graphite600
import com.filatune.k2.ui.theme.Graphite800
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet

/** Panel sumber filamen: isi CFS (bila terdeteksi), pilihan Otomatis / Spool holder / slot, dan rencana untuk [filament]. */
@Composable
fun FilamentSourcePanel(vm: PrinterViewModel, filament: Filament?) {
    Panel(accent = Violet) {
        FilamentSourcePicker(vm, filament)
    }
}

@Composable
fun FilamentSourcePicker(vm: PrinterViewModel, filament: Filament?) {
    val status by vm.status.collectAsState()
    val info by vm.cfs.collectAsState()
    FilamentSourceContent(
        connected = status.connected,
        moonraker = vm.link?.protocol == PrinterProtocol.MOONRAKER,
        info = info,
        refreshing = vm.cfsRefreshing,
        source = vm.source,
        plan = vm.plan(filament),
        filament = filament,
        onChoose = vm::chooseSource,
        onRefresh = vm::refreshCfs,
    )
}

/** Tampilan tanpa status sendiri (dipakai juga oleh tes screenshot). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilamentSourceContent(
    connected: Boolean,
    moonraker: Boolean,
    info: CfsInfo?,
    refreshing: Boolean,
    source: FilamentSource,
    plan: FeedPlan,
    filament: Filament?,
    onChoose: (FilamentSource) -> Unit,
    onRefresh: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(SpoolIcon, contentDescription = null, tint = Violet, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sumber filamen · CFS", color = Violet, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Violet)
            } else if (connected && !moonraker) {
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Baca ulang isi CFS", tint = Violet)
                }
            }
        }
        Text(statusLine(connected, moonraker, info, refreshing), color = TextMid, fontSize = 12.sp)
        if (info != null && info.detected) {
            Spacer(Modifier.height(8.dp))
            (1..info.boxCount).forEach { box ->
                Text("CFS $box", color = TextLow, fontSize = 11.sp)
                val target = (plan as? FeedPlan.Ready)?.target as? FeedTarget.Cfs
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0..3) {
                        val s = info.slot(box, i) ?: CfsSlot(box, i, false, null, "", "", "", null, null)
                        val chosen = source == FilamentSource.Slot(box, i)
                        val used = target != null && target.box == box && target.slot == i
                        SlotCard(s, chosen, used, filament, Modifier.weight(1f).fillMaxHeight()) { onChoose(FilamentSource.Slot(box, i)) }
                    }
                }
            }
            info.external?.let {
                Text("Spool holder luar: ${it.content}", color = TextLow, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("Pilihan", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Violet.copy(alpha = 0.22f), selectedLabelColor = Violet, labelColor = TextHigh)
            FilterChip(selected = source == FilamentSource.Auto, onClick = { onChoose(FilamentSource.Auto) }, label = { Text("Otomatis") }, colors = colors)
            FilterChip(selected = source == FilamentSource.SpoolHolder, onClick = { onChoose(FilamentSource.SpoolHolder) }, label = { Text("Spool holder") }, colors = colors)
            // Slot yang dipilih sebelumnya tetap terlihat walau CFS belum terbaca.
            if (source is FilamentSource.Slot && (info == null || !info.detected)) {
                FilterChip(selected = true, onClick = {}, label = { Text("Slot ${source.label}") }, colors = colors)
            }
        }
        Text(
            when (source) {
                FilamentSource.Auto -> "Otomatis: pakai slot CFS yang berisi bahan sesuai profil; bila CFS tidak terdeteksi, pakai spool holder."
                FilamentSource.SpoolHolder -> "Filamen diumpankan dari spool holder di belakang printer; CFS tidak dipakai."
                is FilamentSource.Slot -> "Selalu pakai slot yang dipilih. Ketuk kartu slot lain untuk mengganti."
            },
            color = TextLow,
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(6.dp))
        PlanLine(plan, filament, pending = !connected && !moonraker && source == FilamentSource.Auto)
    }
}

/** [pending] = printer belum tersambung dan pilihan Otomatis: keputusan baru diambil saat mengirim. */
@Composable
fun PlanLine(plan: FeedPlan, filament: Filament?, pending: Boolean = false) {
    val title = filament?.let { "${it.name} → " } ?: ""
    if (pending) {
        Text(
            title + "ditentukan saat mengirim: slot CFS berisi bahan yang sama bila CFS terdeteksi, jika tidak spool holder.",
            color = TextHigh,
            fontSize = 12.sp,
        )
        return
    }
    when (plan) {
        is FeedPlan.Ready -> {
            Text(title + plan.summary, color = Mint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            plan.warning?.let { Text(it, color = Amber, fontSize = 12.sp) }
        }
        is FeedPlan.Blocked -> Text(title + plan.summary, color = Coral, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun statusLine(connected: Boolean, moonraker: Boolean, info: CfsInfo?, refreshing: Boolean): String = when {
    !connected -> "Printer belum tersambung. Isi CFS dibaca saat menghubungkan dan dibaca ulang tepat sebelum mencetak."
    moonraker -> "Mode Moonraker tidak membaca CFS; filamen mengikuti pengaturan di printer."
    info == null && refreshing -> "Membaca isi CFS…"
    info == null -> "CFS tidak terdeteksi → memakai spool holder."
    !info.detected -> "Printer melaporkan tidak ada CFS aktif → memakai spool holder."
    else -> "CFS terdeteksi: ${info.boxCount} unit, ${info.loaded.size} dari ${info.slots.size} slot terisi. Ketuk slot untuk memilih."
}

@Composable
private fun SlotCard(s: CfsSlot, chosen: Boolean, used: Boolean, filament: Filament?, modifier: Modifier, onClick: () -> Unit) {
    val match = filament != null && s.loaded && FilamentRouting.score(s, filament) > 0
    val border = when {
        chosen -> Violet
        match -> Mint.copy(alpha = 0.7f)
        else -> Graphite600
    }
    val desc = "Slot ${s.label}, ${s.content}" + (if (match) ", cocok dengan profil" else "") +
        (if (used) ", akan dipakai" else "") + (if (s.selected == true) ", sedang aktif di printer" else "")
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (chosen) Violet.copy(alpha = 0.16f) else Graphite800)
            .border(if (chosen) 2.dp else 1.dp, border, RoundedCornerShape(10.dp))
            .clickable(enabled = s.loaded, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = desc
                selected = chosen
            }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (s.loaded) parseColor(s.color) ?: Color(0xFF9CA3AF) else Color.Transparent)
                .border(1.dp, if (s.loaded) Color.White.copy(alpha = 0.35f) else Graphite600, CircleShape),
        )
        Spacer(Modifier.height(3.dp))
        Text(s.label, color = if (s.loaded) TextHigh else TextLow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            if (s.loaded) s.type.ifBlank { s.content } else "kosong",
            color = if (match) Mint else if (s.loaded) TextMid else TextLow,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        s.percent?.let { Text("$it%", color = TextLow, fontSize = 10.sp) }
        if (s.selected == true) Text("aktif", color = Cyan, fontSize = 10.sp)
        if (used) {
            Spacer(Modifier.height(2.dp))
            Text("dipakai", color = Color(0xFF0B0F14), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Mint).padding(horizontal = 5.dp))
        }
    }
}

private fun parseColor(hex: String?): Color? {
    if (hex == null || hex.length != 7) return null
    val v = hex.substring(1).toLongOrNull(16) ?: return null
    return Color(0xFF000000 or v)
}
