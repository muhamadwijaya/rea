package com.filatune.k2.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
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
    var showRaw by remember { mutableStateOf(false) }
    // Belum tersambung + Otomatis: keputusan baru diambil saat mengirim, jadi belum ada yang "dipakai".
    val pending = !connected && !moonraker && source == FilamentSource.Auto
    val target = (plan as? FeedPlan.Ready)?.target?.takeIf { !pending }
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
        Spacer(Modifier.height(8.dp))
        Text("Pilih sumber filamen", color = TextMid, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))

        OptionCard(
            title = "Otomatis",
            subtitle = "Slot CFS berisi bahan sesuai profil; bila CFS tidak ada → spool holder.",
            selected = source == FilamentSource.Auto,
            leading = { Text("A", color = Violet, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            onClick = { onChoose(FilamentSource.Auto) },
        )
        val ext = info?.external
        OptionCard(
            title = "Spool holder",
            subtitle = when {
                ext != null && ext.loaded -> "Dudukan spool di belakang printer · terbaca: ${ext.content}"
                else -> "Dudukan spool di belakang printer (tanpa CFS)."
            },
            selected = source == FilamentSource.SpoolHolder,
            badge = if (target == FeedTarget.SpoolHolder && source != FilamentSource.SpoolHolder) "dipakai" else null,
            leading = { SpoolDot(ext?.takeIf { it.loaded }?.color) },
            onClick = { onChoose(FilamentSource.SpoolHolder) },
        )

        if (!moonraker) {
            val cfsTarget = target as? FeedTarget.Cfs
            when {
                info != null && info.detected -> (1..info.boxCount).forEach { box ->
                    SlotRow("CFS $box", source, cfsTarget, filament, box, onChoose) { i -> info.slot(box, i) ?: CfsSlot(box, i, false, null, "", "", "", null, null) }
                }
                info == null -> {
                    // Belum terbaca: slot tetap bisa dipilih manual, isinya dicek saat mengirim.
                    val maxBox = (source as? FilamentSource.Slot)?.box ?: 1
                    (1..maxBox).forEach { box ->
                        SlotRow(
                            if (connected) "CFS $box · isi belum terbaca" else "CFS $box · isi dibaca saat printer tersambung",
                            source, cfsTarget, filament, box, onChoose, unknown = true,
                        ) { i -> CfsSlot(box, i, false, null, "", "", "", null, null) }
                    }
                }
                else -> {
                    Text("CFS: printer tidak melaporkan unit CFS aktif, slot tidak bisa dipilih.", color = TextLow, fontSize = 11.sp)
                    if (source is FilamentSource.Slot) {
                        Text("Pilihan tersimpan: slot ${source.label} (tidak tersedia).", color = Amber, fontSize = 11.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        PlanLine(plan, filament, pending = pending)
        val raw = info?.raw
        if (connected && raw != null) {
            TextButton(onClick = { showRaw = !showRaw }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                Text(if (showRaw) "Sembunyikan data CFS dari printer" else "Lihat data CFS dari printer", color = TextLow, fontSize = 11.sp)
            }
            if (showRaw) {
                Text(
                    raw,
                    color = TextMid,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Graphite800).padding(6.dp),
                )
            }
        }
    }
}

@Composable
private fun SlotRow(
    title: String,
    source: FilamentSource,
    target: FeedTarget.Cfs?,
    filament: Filament?,
    box: Int,
    onChoose: (FilamentSource) -> Unit,
    unknown: Boolean = false,
    slotAt: (Int) -> CfsSlot,
) {
    Text(title, color = TextLow, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0..3) {
            val s = slotAt(i)
            val chosen = source == FilamentSource.Slot(box, i)
            val used = target != null && target.box == box && target.slot == i
            SlotCard(s, chosen, used, filament, unknown, Modifier.weight(1f).fillMaxHeight()) { onChoose(FilamentSource.Slot(box, i)) }
        }
    }
}

/** Kartu pilihan berbentuk tombol radio, mudah diketuk. */
@Composable
private fun OptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    leading: @Composable () -> Unit,
    badge: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Violet.copy(alpha = 0.16f) else Graphite800)
            .border(if (selected) 2.dp else 1.dp, if (selected) Violet else Graphite600, RoundedCornerShape(10.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Graphite600.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = TextHigh, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                badge?.let {
                    Spacer(Modifier.width(6.dp))
                    UsedBadge(it)
                }
            }
            Text(subtitle, color = TextLow, fontSize = 11.sp)
        }
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Violet, unselectedColor = TextLow))
    }
}

@Composable
private fun SpoolDot(color: String?) {
    Box(
        Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(parseColor(color) ?: Color.Transparent)
            .border(2.dp, if (color != null) Color.White.copy(alpha = 0.4f) else Violet, CircleShape),
    )
}

@Composable
private fun UsedBadge(text: String) {
    Text(text, color = Color(0xFF0B0F14), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Mint).padding(horizontal = 5.dp))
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
    info == null -> "Printer belum menjawab permintaan isi CFS (boxsInfo). Ketuk ↻ untuk membaca ulang; Otomatis memakai spool holder."
    info.disconnectedFlag -> "Printer melaporkan CFS tidak tersambung (cfsConnect = 0) → Otomatis memakai spool holder."
    !info.detected -> "Printer menjawab (${info.reportedBoxes} kotak), tetapi tidak ada unit CFS aktif → Otomatis memakai spool holder."
    else -> "CFS terdeteksi: ${info.boxCount} unit, ${info.loaded.size} dari ${info.slots.size} slot terisi. Ketuk slot untuk memilih."
}

@Composable
private fun SlotCard(s: CfsSlot, chosen: Boolean, used: Boolean, filament: Filament?, unknown: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val match = filament != null && s.loaded && FilamentRouting.score(s, filament) > 0
    val border = when {
        chosen -> Violet
        match -> Mint.copy(alpha = 0.7f)
        else -> Graphite600
    }
    val desc = "Slot ${s.label}, ${if (unknown) "isi belum terbaca" else s.content}" + (if (match) ", cocok dengan profil" else "") +
        (if (used) ", akan dipakai" else "") + (if (s.selected == true) ", sedang aktif di printer" else "")
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (chosen) Violet.copy(alpha = 0.16f) else Graphite800)
            .border(if (chosen) 2.dp else 1.dp, border, RoundedCornerShape(10.dp))
            .clickable(enabled = s.loaded || unknown, role = Role.RadioButton, onClick = onClick)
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
                .border(1.dp, if (s.loaded) Color.White.copy(alpha = 0.35f) else if (unknown) Violet.copy(alpha = 0.6f) else Graphite600, CircleShape),
        )
        Spacer(Modifier.height(3.dp))
        Text(s.label, color = if (s.loaded || unknown) TextHigh else TextLow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            when {
                unknown -> "?"
                s.loaded -> s.type.ifBlank { s.content }
                else -> "kosong"
            },
            color = if (match) Mint else if (s.loaded) TextMid else TextLow,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        s.percent?.let { Text("$it%", color = TextLow, fontSize = 10.sp) }
        if (s.selected == true) Text("aktif", color = Cyan, fontSize = 10.sp)
        if (used) {
            Spacer(Modifier.height(2.dp))
            UsedBadge("dipakai")
        }
    }
}

private fun parseColor(hex: String?): Color? {
    if (hex == null || hex.length != 7) return null
    val v = hex.substring(1).toLongOrNull(16) ?: return null
    return Color(0xFF000000 or v)
}
