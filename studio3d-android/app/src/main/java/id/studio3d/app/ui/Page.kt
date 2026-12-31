package id.studio3d.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sign

/** Tinggi pilihan pemilik untuk kartu ini; bingkai dan grafik di dalamnya ikut membesar. */
val LocalTall = compositionLocalOf<Dp?> { null }
/** Tinggi yang diisi panel pertama kartu, supaya kartu yang dibesarkan tidak menyisakan lubang. */
val LocalFill = compositionLocalOf<Dp?> { null }
/** Kartu sedang setengah lebar, jadi tombolnya cukup gambar. */
val LocalNarrow = compositionLocalOf { false }
/** Judul yang ditekan lama membuka mode tata. */
val LocalArrange = compositionLocalOf<(() -> Unit)?> { null }

/** Ruang untuk judul bagian di atas isinya. */
private val TITLE = 62.dp
private val BAR = 54.dp
/** Kartu setengah lebar dikecilkan isinya, supaya tidak berdesakan. */
private const val ZOOM = 0.7f

/** Kartu yang sedang digeser. Geserannya dipegang halaman, sebab kartunya sendiri berpindah tempat dan jendela. */
private class Drag {
    var key by mutableStateOf<String?>(null); var at by mutableStateOf(Offset.Zero); var order by mutableStateOf<List<Spot>>(emptyList())
    var over by mutableIntStateOf(-1); var lead by mutableFloatStateOf(0f); var roof by mutableFloatStateOf(0f)
}

/**
 * Kerangka halaman bertab: kepalanya ikut tergulir, bilah tabnya tetap menempel di atas.
 * Dalam mode tata, pemilik menggeser, memindah ke jendela lain, mengubah ukuran, dan menyembunyikan kartunya. [kin]: halaman lain yang kartunya sama.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Page(plan: Plan, tabs: List<Pair<String, ImageVector>>, at: Int, go: (Int) -> Unit, head: @Composable () -> Unit, kin: List<String> = emptyList(), body: Cards.() -> Unit) {
    val all = Cards().apply(body).all; val by = all.associateBy { it.key }
    val list = rememberLazyListState(); val tidy = Tidy.page == plan.page
    val whole = arrange(plan.spots, all.map { it.key to it.tab }, tabs.size)
    val drag = remember(plan) { Drag() }; var landing by remember { mutableStateOf<String?>(null) }
    val spots = if (drag.key != null) drag.order else whole
    val mine = spots.filter { it.tab == at && !it.off && by[it.key]?.let { w -> w.here || tidy } == true }
    val grips = remember(plan) { mutableMapOf<String, Rect>() }; val doors = remember(plan) { mutableMapOf<Int, Rect>() }; var cover by remember { mutableStateOf(Rect.Zero) }; var origin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current; val touch = LocalHapticFeedback.current; val focus = LocalFocusManager.current
    val nowGo by rememberUpdatedState(go); val nowAt by rememberUpdatedState(at); val nowWhole by rememberUpdatedState(whole)
    val nowMine by rememberUpdatedState(mine); val seen = { s: Spot -> !s.off && by.containsKey(s.key) }; val nowSeen by rememberUpdatedState(seen)

    LaunchedEffect(at) { if (drag.key == null && landing == null && list.firstVisibleItemIndex > 1) list.scrollToItem(1) }
    DisposableEffect(plan) { onDispose { if (Tidy.page == plan.page) Tidy.page = null } }
    LaunchedEffect(tidy) { if (tidy) { focus.clearFocus(); plan.forget() } }
    BackHandler(tidy) { Tidy.page = null }
    LaunchedEffect(landing) {
        val key = landing ?: return@LaunchedEffect
        val row = rows(mine).indexOfFirst { r -> r.any { it.key == key } }; val fixed = if (tabs.isEmpty()) 1 else 2
        if (row >= 0) list.scrollToItem(fixed + row, if (tabs.isEmpty()) 0 else -with(density) { 66.dp.roundToPx() })
        landing = null
    }

    /** Kartu yang digeser menempati urutan baris di bawah jari. */
    fun follow() {
        val key = drag.key ?: return; if (drag.over >= 0) return
        val bars = list.layoutInfo.visibleItemsInfo.filter { (it.key as? String)?.startsWith("w:") == true }; if (bars.isEmpty()) return
        val under = bars.firstOrNull { drag.at.y < it.offset + it.size } ?: bars.last(); val target = (under.key as String).removePrefix("w:")
        if (target == key) return
        val index = drag.order.filter { it.tab == nowAt && nowSeen(it) }.indexOfFirst { it.key == target }
        if (index >= 0) drag.order = move(drag.order, key, nowAt, index, nowSeen)
    }
    /** Letak bilah tab sekarang. Selama menggeser ia tidak boleh melompat, sebab jarinya sedang menuju ke sana. */
    fun roof() = (list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "tab" }?.offset ?: 0).coerceAtLeast(0).toFloat()
    val door = with(density) { (if (tabs.isEmpty()) 0.dp else 66.dp).toPx() }
    fun lift(key: String, y: Float) {
        val index = nowWhole.filter { it.tab == nowAt && nowSeen(it) }.indexOfFirst { it.key == key }; if (index < 0) return
        // Barisnya mengecil saat digeser. Ruang kosong di atas atau gulirannya diatur supaya kartu ini tetap di bawah jari.
        drag.roof = roof(); val gap = y - drag.roof - door - with(density) { BAR.toPx() } * (index + 0.5f)
        drag.order = nowWhole; drag.lead = gap.coerceAtLeast(0f); drag.over = -1; drag.key = key; list.requestScrollToItem(0, (-gap).coerceAtLeast(0f).roundToInt())
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    fun drop(keep: Boolean) {
        val key = drag.key ?: return; follow(); val over = drag.over
        val next = if (over >= 0) move(drag.order, key, over, 0, nowSeen) else drag.order
        drag.key = null; drag.over = -1
        if (keep) { landing = key; plan.change(next); if (over >= 0 && over != nowAt) nowGo(over) }
    }

    // Menahan kartu di atas nama tab membuka jendela itu, supaya letaknya bisa dipilih.
    LaunchedEffect(drag.over) {
        val to = drag.over; val key = drag.key; if (to < 0 || key == null || to == at) return@LaunchedEffect
        delay(450); drag.order = move(drag.order, key, to, 0, seen); drag.lead = 0f; drag.roof = roof(); list.requestScrollToItem(0); go(to); touch.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    // Jari di dekat tepi menggulirkan daftarnya; selain itu tidak ada yang berjalan.
    val edge = with(density) { 90.dp.toPx() }
    fun pull(): Float { val y = drag.at.y; val top = roof() + door; val end = list.layoutInfo.viewportSize.height.toFloat(); return if (drag.key == null || drag.over >= 0) 0f else if (y < top + edge) (y - top - edge) / edge else if (y > end - edge) (y - end + edge) / edge else 0f }
    val pulling by remember(door, edge) { derivedStateOf { sign(pull()) } }
    LaunchedEffect(pulling) {
        val step = with(density) { 9.dp.toPx() }
        while (pulling < 0 && list.canScrollBackward || pulling > 0 && last(list, nowMine)) { withFrameNanos { }; list.scrollBy(pull().coerceIn(-1f, 1f) * step); follow() }
    }

    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(plan, tidy) {
            if (!tidy) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial); val spot = origin + down.position
                if (cover.contains(spot) || doors.values.any { spot.y < it.bottom + 10 }) return@awaitEachGesture
                val key = grips.entries.firstOrNull { it.value.contains(spot) }?.key ?: return@awaitEachGesture
                down.consume(); var done = false
                try {
                    while (true) {
                        val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        c.consume(); if (!c.pressed) { done = true; break }
                        drag.at = c.position
                        if (drag.key == null && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) lift(key, down.position.y)
                        if (drag.key != null) { drag.over = doors.entries.firstOrNull { it.value.contains(origin + c.position) }?.key ?: -1; follow() }
                    }
                } finally { drop(done) }
            }
        },
    ) {
        LazyColumn(Modifier.fillMaxSize().testTag("halaman"), list, contentPadding = PaddingValues(bottom = if (tidy) 110.dp else 28.dp)) {
            item(key = "kepala") { if (!tidy) head() else if (drag.key == null) Guide(plan, tabs.isNotEmpty(), kin) else Spacer(Modifier.height(with(density) { drag.roof.toDp() })) }
            if (tabs.isNotEmpty()) stickyHeader(key = "tab") { Tabs(tabs, at, go, drag.over, if (tidy) ({ i, r -> doors[i] = r }) else null) }
            if (drag.key != null) {
                item(key = "ruang-atas") { Spacer(Modifier.height(with(density) { drag.lead.toDp() })) }
                items(mine, key = { "w:${it.key}" }) { s -> Bar(by.getValue(s.key).title, s.key == drag.key, Modifier.animateItem()) }
                item(key = "ruang-bawah") { Spacer(Modifier.height(500.dp)) }
            } else {
                items(rows(mine), key = { r -> "w:" + r.joinToString("+") { it.key } }) { row ->
                    Row(Modifier.fillMaxWidth()) {
                        for (s in row) key(s.key) {
                            Slot(by.getValue(s.key), s, tidy, Modifier.weight(1f), { plan.change(whole.map { if (it.key == s.key) it(s) else it }) }, tabs, grips, { Tidy.page = plan.page }) { tab, step ->
                                val order = whole.filter { it.tab == s.tab && seen(it) }.indexOfFirst { it.key == s.key }
                                plan.change(move(whole, s.key, tab, if (tab != s.tab) 0 else order + step, seen)); landing = s.key; if (tab != at) go(tab)
                            }
                        }
                        if (row.size == 1 && row[0].half) Spacer(Modifier.weight(1f))
                    }
                }
                if (!tidy) item(key = "tata") {
                    Box(Modifier.fillMaxWidth().padding(top = 18.dp), Alignment.Center) { TextButton({ Tidy.page = plan.page }) { Icon(Icons.Filled.Dashboard, null, Modifier.size(17.dp)); Text("Tata tampilan", Modifier.padding(start = 8.dp)) } }
                } else {
                    val gone = whole.filter { it.off && by.containsKey(it.key) }
                    if (gone.isNotEmpty()) item(key = "tersembunyi") {
                        Section("Disembunyikan (${gone.size})") {
                            for (s in gone) Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF0B1F45)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(by.getValue(s.key).title, Modifier.weight(1f), color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton({ plan.change(move(whole.map { if (it.key == s.key) it.copy(off = false) else it }, s.key, at, Int.MAX_VALUE, seen)); landing = s.key }) { Text("Tampilkan di sini") }
                            }
                        }
                    }
                }
            }
        }
        drag.key?.let { k -> Bar(by[k]?.title.orEmpty(), true, Modifier.offset { IntOffset(0, (drag.at.y - BAR.toPx() / 2).roundToInt()) }.testTag("digeser"), lifted = true) }
        if (tidy && drag.key == null) Finish(plan, Modifier.align(Alignment.BottomCenter).onGloballyPositioned { cover = it.boundsInRoot() }) else cover = Rect.Zero
    }
}

/** Masih ada baris di bawah layar; ruang kosong di ujung tidak ikut digulirkan. */
private fun last(list: LazyListState, mine: List<Spot>): Boolean {
    val end = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "w:${mine.lastOrNull()?.key}" } ?: return true
    return end.offset + end.size > list.layoutInfo.viewportSize.height
}

@Composable
private fun Guide(plan: Plan, tabs: Boolean, kin: List<String>) = Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    var told by remember { mutableStateOf(false) }
    Text("Tata tampilan", style = MaterialTheme.typography.titleLarge)
    Body("Tahan titik-titik di kiri kartu lalu geser untuk memindah." + (if (tabs) " Bawa ke nama tab untuk pindah jendela." else "") + " Tarik garis kuning di bawah kartu untuk mengubah tingginya.", color = Muted)
    if (kin.isNotEmpty() && plan.own) TextButton({ plan.share(kin); told = true }) { Text(if (told) "Sudah dipakai di semua channel" else "Pakai susunan ini di semua channel") }
}

@Composable
private fun Finish(plan: Plan, modifier: Modifier) {
    val pill = RoundedCornerShape(26.dp)
    Row(modifier.padding(12.dp).fillMaxWidth().clip(pill).background(Color(0xFF0A2250)).border(1.dp, Rim, pill).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(plan::undo, enabled = plan.undoable) { Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(17.dp)); Text("Urungkan", Modifier.padding(start = 6.dp)) }
        TextButton(plan::reset, enabled = plan.own) { Text("Susunan awal") }
        Spacer(Modifier.weight(1f))
        Button({ Tidy.page = null }) { Text("Selesai") }
    }
}

/** Kartu yang diringkas menjadi satu baris selama ada yang digeser. */
@Composable
private fun Bar(title: String, on: Boolean, modifier: Modifier, lifted: Boolean = false) = Box(modifier.fillMaxWidth().height(BAR).padding(horizontal = 16.dp, vertical = 4.dp)) {
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxSize().clip(shape).background(if (lifted) Color(0xFF1C4FB8) else if (on) Color(0x33FFD21F) else Color(0xFF0B1F45)).border(1.dp, if (on) Sun else Rim, shape).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.DragIndicator, null, Modifier.size(20.dp), tint = if (on) Sun else Muted)
        Text(title, Modifier.padding(start = 8.dp), color = if (on && !lifted) Color.Transparent else Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Satu kartu dengan ukuran pilihan pemilik; dalam mode tata isinya tidak bisa ditekan dan gagang pengaturnya tampil. */
@Composable
private fun Slot(
    w: Widget, s: Spot, tidy: Boolean, modifier: Modifier, set: ((Spot) -> Spot) -> Unit, tabs: List<Pair<String, ImageVector>>, grips: MutableMap<String, Rect>, open: () -> Unit, shift: (tab: Int, step: Int) -> Unit,
) {
    val real = LocalDensity.current; val zoom = if (s.half) ZOOM else 1f; val shape = RoundedCornerShape(18.dp)
    var live by remember(s.key) { mutableStateOf<Float?>(null) }; var shown by remember(s.key) { mutableIntStateOf(0) }
    val tall = live?.roundToInt() ?: s.tall
    fun size(to: Float) = to.coerceIn(LOWEST.toFloat(), HIGHEST.toFloat())
    /** Kartu yang mengatur tingginya sendiri membawa isi lain di bawahnya; yang dihitung hanya bagian utamanya. */
    val now = { if (w.base != null) (if (s.tall > 0) s.tall.toFloat() else w.base.value * zoom) else shown / real.density }
    Column(modifier.then(if (tidy) Modifier.padding(horizontal = 5.dp, vertical = 5.dp).clip(shape).background(Color(0x400B1F45)).border(1.dp, Color(0x99FFD21F), shape) else Modifier)) {
        if (tidy) Handle(w, s, set, tabs, grips, shift) { d -> set { it.copy(tall = size(now() + d).roundToInt()) } }
        Box {
            val scroll = rememberScrollState()
            CompositionLocalProvider(
                LocalDensity provides if (s.half) Density(real.density * zoom, real.fontScale) else real, LocalNarrow provides s.half, LocalArrange provides if (tidy) null else open,
                LocalTall provides if (tall > 0) (tall / zoom).dp else null, LocalFill provides if (tall > 0 && w.base == null) (tall / zoom).dp - TITLE else null,
            ) {
                val fixed = tall > 0 && w.base == null && w.here
                Column(Modifier.fillMaxWidth().onSizeChanged { shown = it.height }.then(if (fixed) Modifier.height((tall / zoom).dp).bar(scroll).verticalScroll(scroll) else Modifier)) { if (w.here) w.content() }
            }
            // Isi kartu ditutup supaya jari yang menata tidak menekan tombolnya.
            if (tidy) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
        }
        if (tidy && !w.here) Note("Tampil saat ada isinya", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        else if (tidy) Box(
            Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "Ubah tinggi ${w.title}" }
                .draggable(rememberDraggableState { d -> live = size((live ?: now()) + d / real.density) }, Orientation.Vertical, startDragImmediately = true, onDragStarted = { live = size(now()) }, onDragStopped = { live?.let { l -> set { it.copy(tall = l.roundToInt()) } }; live = null }),
            Alignment.Center,
        ) { Box(Modifier.width(if (live != null) 96.dp else 60.dp).height(6.dp).background(Sun, CircleShape)) }
    }
}

@Composable
private fun Handle(w: Widget, s: Spot, set: ((Spot) -> Spot) -> Unit, tabs: List<Pair<String, ImageVector>>, grips: MutableMap<String, Rect>, shift: (Int, Int) -> Unit, grow: (Float) -> Unit) = Row(Modifier.fillMaxWidth().height(44.dp).background(Color(0xE60F2C63)), verticalAlignment = Alignment.CenterVertically) {
    var menu by remember { mutableStateOf(false) }
    DisposableEffect(s.key) { onDispose { grips.remove(s.key) } }
    Row(Modifier.weight(1f).height(44.dp).onGloballyPositioned { grips[s.key] = it.boundsInRoot() }.semantics { contentDescription = "Geser ${w.title}" }, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.DragIndicator, null, Modifier.padding(start = 8.dp).size(22.dp), tint = Sun)
        Text(w.title, Modifier.padding(start = 6.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    @Composable fun tool(icon: ImageVector, label: String, go: () -> Unit) = Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = go), Alignment.Center) { Icon(icon, label, Modifier.size(20.dp), tint = Color.White) }
    if (!s.half) {
        Text("1/2", Modifier.clip(CircleShape).clickable { set { it.copy(half = true) } }.semantics { contentDescription = "Setengah lebar ${w.title}" }.padding(horizontal = 11.dp, vertical = 10.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        tool(Icons.Filled.VisibilityOff, "Sembunyikan ${w.title}") { set { it.copy(off = true) } }
    }
    Box {
        tool(Icons.Filled.MoreVert, "Pilihan ${w.title}") { menu = true }
        DropdownMenu(menu, { menu = false }, containerColor = Color(0xFF0B1D42)) {
            @Composable fun pick(label: String, icon: ImageVector? = null, go: () -> Unit) = DropdownMenuItem({ Text(label, color = Ink) }, { menu = false; go() }, leadingIcon = icon?.let { { Icon(it, null, Modifier.size(18.dp), tint = Sky) } })
            tabs.forEachIndexed { i, (name, icon) -> if (i != s.tab) pick("Pindah ke $name", icon) { shift(i, 0) } }
            if (tabs.isNotEmpty()) HorizontalDivider(color = Line)
            pick("Naikkan") { shift(s.tab, -1) }; pick("Turunkan") { shift(s.tab, 1) }
            HorizontalDivider(color = Line)
            pick(if (s.half) "Lebar penuh" else "Setengah lebar") { set { it.copy(half = !it.half) } }
            if (w.here) { pick("Lebih tinggi") { grow(80f) }; pick("Lebih pendek") { grow(-80f) } }
            if (s.tall > 0) pick("Tinggi mengikuti isi") { set { it.copy(tall = 0) } }
            pick("Sembunyikan", Icons.Filled.VisibilityOff) { set { it.copy(off = true) } }
        }
    }
}
