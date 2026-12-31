package id.studio3d.app.ui

import android.os.Build
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Platform
import id.studio3d.app.core.PrayerStage
import id.studio3d.app.core.Stage

/** Langit gelap dengan seberkas cahaya merah di kanan atas. Digambar sekali dan tidak bergerak. */
fun Modifier.night() = drawWithCache {
    val sky = Brush.verticalGradient(listOf(Color(0xFF041235), Color(0xFF020A1E), Color(0xFF01060F)))
    val w = size.width; val h = 150.dp.toPx()
    val streak = Path().apply { moveTo(w * 0.5f, h); quadraticTo(w * 0.68f, h * 0.62f, w * 0.76f, 0f); lineTo(w * 0.735f, 0f); quadraticTo(w * 0.65f, h * 0.5f, w * 0.5f, h); close() }
    val glow = Brush.radialGradient(listOf(Color(0x59FF1F3D), Color.Transparent), Offset(w * 0.68f, h * 0.35f), h)
    val red = Brush.verticalGradient(listOf(Color(0x66FF1F3D), Color(0xFFFF5268), Color(0x00FF1F3D)), 0f, h)
    onDrawBehind { drawRect(sky); drawRect(glow, size = Size(w, h * 1.5f)); drawPath(streak, red) }
}

val RedBlue = Brush.linearGradient(listOf(Color(0xFFFF1F3D), Color(0xFF7A3BD0), Color(0xFF2F8CFF)))
/** Garis tepi menyala: beberapa garis tembus pandang yang ditumpuk, jauh lebih ringan daripada blur. */
fun Modifier.glow(radius: Dp, brush: Brush = RedBlue) = drawWithContent {
    drawContent(); val r = CornerRadius(radius.toPx())
    for ((w, a) in listOf(9f to 0.10f, 5f to 0.22f, 1.6f to 1f)) { val p = w.dp.toPx(); drawRoundRect(brush, Offset(p / 2, p / 2), Size(size.width - p, size.height - p), r, a, Stroke(p)) }
}

@Composable
private fun Logo() = Canvas(Modifier.size(44.dp)) {
    val p = Path().apply { moveTo(size.width * 0.16f, size.height * 0.12f); lineTo(size.width * 0.9f, size.height * 0.5f); lineTo(size.width * 0.16f, size.height * 0.88f); close() }
    for ((w, a) in listOf(9f to 0.14f, 5f to 0.3f, 2.4f to 1f)) drawPath(p, Neon, a, Stroke(w.dp.toPx(), join = StrokeJoin.Round))
    val q = Path().apply { moveTo(size.width * 0.32f, size.height * 0.34f); lineTo(size.width * 0.64f, size.height * 0.5f); lineTo(size.width * 0.32f, size.height * 0.66f); close() }
    drawPath(q, Neon, 0.9f, Stroke(1.4.dp.toPx(), join = StrokeJoin.Round))
}

/** Astronaut perusahaan, pintu ke pengaturan. */
@Composable
private fun Astronaut(size: Dp) = Canvas(Modifier.size(size).clip(CircleShape).background(Color(0xFF0B2350)).semantics { contentDescription = "Pengaturan" }) {
    val u = this.size.width / 40
    drawRoundRect(Color(0xFFC9D3E6), Offset(7 * u, 29 * u), Size(26 * u, 18 * u), CornerRadius(8 * u)); drawCircle(Color(0xFFE9EEF8), 13 * u, Offset(20 * u, 18 * u))
    drawRoundRect(Coal, Offset(10 * u, 11 * u), Size(20 * u, 15 * u), CornerRadius(7 * u)); drawRoundRect(Color(0xFF2F8CFF), Offset(12.5f * u, 13 * u), Size(9 * u, 3 * u), CornerRadius(2 * u))
    drawRect(Neon, Offset(17 * u, 33 * u), Size(6 * u, 2 * u)); drawCircle(Neon, this.size.width / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
}

@Composable
private fun Crown() = Canvas(Modifier.size(20.dp)) {
    val w = size.width; val h = size.height
    drawPath(Path().apply { moveTo(w * 0.08f, h * 0.3f); lineTo(w * 0.3f, h * 0.52f); lineTo(w * 0.5f, h * 0.16f); lineTo(w * 0.7f, h * 0.52f); lineTo(w * 0.92f, h * 0.3f); lineTo(w * 0.82f, h * 0.72f); lineTo(w * 0.18f, h * 0.72f); close() }, Sun)
    drawRoundRect(Sun, Offset(w * 0.18f, h * 0.78f), Size(w * 0.64f, h * 0.1f), CornerRadius(2f)); for (x in listOf(0.08f, 0.5f, 0.92f)) drawCircle(Sun, w * 0.07f, Offset(w * x, h * if (x == 0.5f) 0.14f else 0.28f))
}

@Composable
private fun Coins() = Canvas(Modifier.size(18.dp)) { for (i in 0..3) drawRoundRect(Sun, Offset(size.width * 0.1f, size.height * (0.06f + i * 0.24f)), Size(size.width * 0.8f, size.height * 0.17f), CornerRadius(size.height * 0.08f)) }

/** Hal yang menunggu pemilik, terbaru lebih dulu: judul, keterangan, dan halaman tempat menyelesaikannya. */
fun alerts(state: AppState, only: Platform?): List<Triple<String, String, String>> = buildList {
    for (x in state.prayers) if (x.stage == PrayerStage.ASKED && (only == null || x.platform == only)) add(Triple("Direktur butuh ${x.title}", x.why, "${x.platform?.name ?: "kantor"}#1"))
    for (j in state.jobs.sortedByDescending { it.slotAt }) if (only == null || j.platform == only) {
        val name = j.script?.title ?: j.idea?.title ?: "Video baru"; val to = "${j.platform.name}#1"
        when { j.stage == Stage.APPROVAL -> add(Triple("Menunggu izin tayang", name, to)); j.stage == Stage.SHARE -> add(Triple("Tinggal kamu terbitkan", name, to)); j.stage == Stage.FAILED -> add(Triple(j.error ?: "Gagal", name, to)) }
    }
}

/**
 * Kepala setiap halaman: nama, lonceng, bilah direktur dan target, lalu sakelar kerja. [name] kosong untuk kantor pusat.
 */
@Composable
fun Masthead(state: AppState, name: String, team: String, boss: Employee?, goal: Long, active: Boolean?, only: Platform? = null, onActive: (Boolean) -> Unit = {}, onOpen: (String) -> Unit) = Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var bell by rememberSaveable { mutableStateOf(false) }
    val news = alerts(state, only)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo()
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(buildAnnotatedString { append(name); withStyle(SpanStyle(color = Neon)) { append(" Studio+") } }, color = Color.White, fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(team, color = Color(0xFFC6D2EA), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF081B40)).border(1.dp, Rim, CircleShape).clickable { bell = !bell }, Alignment.Center) {
            Icon(Icons.Outlined.NotificationsNone, if (news.isEmpty()) "Pemberitahuan" else "${news.size} pemberitahuan", Modifier.size(22.dp), tint = Color.White)
            if (news.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 8.dp).size(9.dp).background(Neon, CircleShape))
        }
        Box(Modifier.padding(start = 10.dp).clip(CircleShape).clickable { onOpen("kantor#4") }) { Astronaut(42.dp) }
    }
    if (bell) Column(Modifier.padding(horizontal = 16.dp)) {
        Frame(240.dp) {
            if (news.isEmpty()) Body("Tidak ada yang menunggu kamu.", Modifier.padding(8.dp), color = Muted)
            for ((title, why, to) in news) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { bell = false; onOpen(to) }.padding(8.dp)) { Text(title, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium); Note(why) }
        }
    }
    val pill = RoundedCornerShape(24.dp)
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(48.dp).clip(pill).background(Brush.verticalGradient(listOf(Color(0xFF0C2654), Color(0xFF051634)))).border(1.dp, Rim, pill).padding(start = 12.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Crown()
        Column(Modifier.weight(0.8f).padding(start = 8.dp)) { Tiny("Direktur"); Text(boss?.name ?: "Belum ada", color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(20.dp).background(Color(0xFF6E86B5)))
        Coins()
        Column(Modifier.weight(1.25f).padding(start = 7.dp).clickable { onOpen("kantor#2") }) {
            Tiny("Target ${state.company.godPeriod.adjective}")
            Text(if (goal > 0) rupiah(goal) else "Belum diisi", color = Sun, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        if (active != null) Row(
            Modifier.height(38.dp).clip(pill).background(if (active) Color(0xFF4A0A1C) else Color(0xFF13213F)).border(1.5.dp, if (active) Neon else Rim, pill).padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (active) "Mode Aktif" else "Mode Mati", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Switch(active, onActive, Modifier.scale(0.72f).height(30.dp), colors = SwitchDefaults.colors(checkedTrackColor = Neon, checkedThumbColor = Color.White, uncheckedTrackColor = Color(0xFF22365F), uncheckedThumbColor = Color.White, uncheckedBorderColor = Rim))
        }
    }
}
@Composable private fun Tiny(t: String) = Text(t, color = Color(0xFFD5DFF3), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)

val officeTabs = listOf("Kantor" to Icons.Filled.Home, "Konten" to Icons.Outlined.VideoLibrary, "Analitik" to Icons.Filled.BarChart, "Tim" to Icons.Outlined.Groups, "Atur" to Icons.Outlined.Settings)

/** Bilah tab; yang terpilih menyala merah. */
@Composable
fun Tabs(all: List<Pair<String, ImageVector>>, at: Int, go: (Int) -> Unit) {
    val pill = RoundedCornerShape(25.dp)
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color(0xF2020A1E), 0.85f to Color(0xF2020A1E), 1f to Color.Transparent)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(46.dp).clip(pill).background(Color(0xFF061736)).border(1.dp, Rim, pill), verticalAlignment = Alignment.CenterVertically) {
            all.forEachIndexed { i, (label, icon) ->
                val on = i == at
                Row(
                    Modifier.weight(if (on) 1.15f else 1f).height(46.dp).clip(pill).then(if (on) Modifier.background(Brush.verticalGradient(listOf(Color(0xFFFF3A55), Color(0xFFD90A2C)))).border(1.dp, Color(0xFFFF7F92), pill) else Modifier).clickable { go(i) },
                    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
                ) {
                    Icon(icon, null, Modifier.size(16.dp), tint = Color.White)
                    Text(label, color = Color.White, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

class NavItem(val key: String, val label: String, val icon: ImageVector)

/** Bilah bawah dengan tombol tambah yang menonjol di tengah. */
@Composable
fun BottomBar(items: List<NavItem>, at: String, onAdd: () -> Unit, go: (String) -> Unit) = Box(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 4.dp)) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.padding(top = 20.dp).fillMaxWidth().height(62.dp).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF0A2250), Color(0xFF041029)))).glow(20.dp).padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { i, x ->
            val on = x.key == at; val middle = i == items.size / 2
            Column(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(16.dp)).then(if (on) Modifier.background(Brush.radialGradient(listOf(Color(0x99FF1F3D), Color(0x00FF1F3D)))) else Modifier).clickable { go(x.key) }.padding(bottom = 6.dp),
                Arrangement.Bottom, Alignment.CenterHorizontally,
            ) {
                Icon(x.icon, null, Modifier.size(if (middle) 17.dp else 23.dp), tint = if (on) Color(0xFFFFE3E7) else Color.White)
                Text(x.label, Modifier.padding(top = 2.dp), color = Color.White, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
            }
        }
    }
    Plus(onAdd)
}
@Composable
private fun BoxScope.Plus(onAdd: () -> Unit) = Box(Modifier.align(Alignment.TopCenter).offset(y = 1.dp).size(40.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xFFFFE04A), Color(0xFFFFC300)))).border(2.dp, Color(0xFF041029), CircleShape).clickable(onClick = onAdd), Alignment.Center) {
    Icon(Icons.Filled.Add, "Buat baru", Modifier.size(26.dp), tint = Coal)
}

/** Kerangka halaman bertab: kepalanya ikut tergulir, bilah tabnya tetap menempel di atas. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Page(tabs: List<Pair<String, ImageVector>>, at: Int, go: (Int) -> Unit, head: @Composable () -> Unit, body: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(at) { if (list.firstVisibleItemIndex > 1) list.scrollToItem(1) }
    LazyColumn(Modifier.fillMaxSize().testTag("halaman"), list, contentPadding = PaddingValues(bottom = 28.dp)) {
        item(key = "kepala") { head() }
        if (tabs.isNotEmpty()) stickyHeader(key = "tab") { Tabs(tabs, at, go) }
        body()
    }
}

private val frames = LruCache<String, ImageBitmap>(24)
/** Cuplikan videonya sendiri; [empty] tampil sampai videonya ada. */
@Composable
fun Thumb(path: String?, modifier: Modifier, empty: @Composable () -> Unit) {
    val image by produceState(path?.let(frames::get), path) {
        if (path != null && value == null) value = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            runCatching { r.setDataSource(path); (if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(2_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 360) else r.getFrameAtTime(2_000_000))?.asImageBitmap()?.also { frames.put(path, it) } }.also { runCatching { r.release() } }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(Color(0xFF14346E), Color(0xFF081A3C)))).border(1.dp, Rim, RoundedCornerShape(12.dp)), Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: empty()
    }
}

/** Tombol putar bundar bercincin merah. */
@Composable
fun PlayRing(label: String, onClick: () -> Unit) = Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF2A0714)).border(2.dp, Neon, CircleShape).clickable(onClick = onClick), Alignment.Center) {
    Icon(Icons.Filled.PlayArrow, label, Modifier.size(20.dp), tint = Color.White)
}
