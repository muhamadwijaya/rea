package com.filatune.k2.ui.account

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.cloud.LiveFeed
import com.filatune.k2.backend.printer.MotionSample
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.printer.LivePrintController
import com.filatune.k2.ui.printer.LivePrintPanel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.OnSharxGreen
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@Composable
fun rememberCloud(): CloudAccount {
    val context = LocalContext.current
    return remember { CloudAccount.get(context) }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Tombol login: popup akun Google, lalu (sekali) layar izin Google Drive untuk sinkron riwayat. */
class SignIn(val busy: Boolean, val error: String?, val start: () -> Unit, val allowDrive: () -> Unit)

@Composable
fun rememberSignIn(cloud: CloudAccount = rememberCloud()): SignIn {
    val activity = LocalContext.current.activity()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var askDrive by remember { mutableStateOf(false) }
    val consent by cloud.driveConsent.collectAsState()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> cloud.onDriveConsent(r.data) }
    // Tepat setelah login: izin Drive langsung ditanyakan (bukan saat aplikasi dibuka berikutnya).
    LaunchedEffect(askDrive, consent) {
        val pi = consent
        if (askDrive && pi != null) {
            askDrive = false
            launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        }
    }
    LaunchedEffect(askDrive) {
        if (askDrive) { delay(30_000); askDrive = false }
    }
    return SignIn(
        busy = busy,
        error = error,
        start = {
            if (!busy && activity != null) scope.launch {
                busy = true
                error = null
                error = cloud.signIn(activity)
                busy = false
                if (error == null && cloud.user.value != null) askDrive = true
            }
        },
        allowDrive = {
            val pi = consent
            if (pi != null) launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build()) else cloud.requestSync()
        },
    )
}

private val timeFormat = SimpleDateFormat("HH:mm", Locale("id", "ID"))

/** Kartu akun di Beranda: masuk/keluar, status sinkron riwayat. */
@Composable
fun AccountCard(modifier: Modifier = Modifier) {
    val cloud = rememberCloud()
    val user by cloud.user.collectAsState()
    val sync by cloud.sync.collectAsState()
    val consent by cloud.driveConsent.collectAsState()
    val signIn = rememberSignIn(cloud)
    Panel(modifier.testTag("account"), accent = if (user != null) SharxGreen else null) {
        val u = user
        if (!cloud.configured) {
            Text("Akun Google", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
            Text(
                "Login Gmail belum aktif di APK ini: konfigurasi Firebase pemilik aplikasi belum dipasang. " +
                    "Lihat Panduan → Akun Google & sinkron.",
                color = TextMid, fontSize = 12.sp,
            )
            return@Panel
        }
        if (u == null) {
            Text("Masuk dengan akun Google", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
            Text(
                "Riwayat cetak, file model & G-code, dan parameter tersimpan di akun Anda, jadi langsung tampil di HP lain " +
                    "yang masuk dengan Gmail yang sama. Live print 3D juga bisa ditonton dari HP lain.",
                color = TextMid, fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            GoogleButton(signIn)
            return@Panel
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(SharxGreen), contentAlignment = Alignment.Center) {
                Text((u.name ?: u.email).take(1).uppercase(), color = OnSharxGreen, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(u.name ?: "Akun Google", color = TextHigh, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(u.email, color = TextMid, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Pill("Masuk", SharxGreen)
        }
        Spacer(Modifier.height(8.dp))
        when (val s = sync) {
            SyncState.Idle -> Text("Riwayat akan disinkronkan.", color = TextMid, fontSize = 12.sp)
            is SyncState.Running -> {
                val p = s.progress
                Text(p?.let { "${it.label} · ${(it.fraction * 100).toInt()}%" } ?: "Menyinkronkan riwayat…", color = TextHigh, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                if (p != null && p.total > 0) {
                    LinearProgressIndicator(progress = { (p.done + p.fraction) / p.total }, modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy900)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = SharxGreen, trackColor = Navy900)
                }
            }
            is SyncState.Done -> {
                val r = s.report
                val moved = listOfNotNull(
                    r.uploaded.takeIf { it > 0 }?.let { "$it diunggah" },
                    r.downloaded.takeIf { it > 0 }?.let { "$it diunduh" },
                    (r.deletedHere + r.deletedInCloud).takeIf { it > 0 }?.let { "$it dihapus" },
                )
                Text(
                    "Riwayat tersinkron · ${timeFormat.format(Date(s.at))}" + if (moved.isEmpty()) "" else " (${moved.joinToString(", ")})",
                    color = SharxGreen, fontSize = 12.sp,
                )
                if (r.failures.isNotEmpty()) Text("${r.failures.size} riwayat dicoba lagi nanti: ${r.failures.first()}", color = Amber, fontSize = 11.sp, maxLines = 2)
            }
            is SyncState.Failed -> Text(s.message, color = Amber, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (consent != null) {
                Button(onClick = signIn.allowDrive, modifier = Modifier.weight(1f)) { Text("Izinkan Google Drive") }
            } else {
                OutlinedButton(onClick = { cloud.requestSync() }, enabled = sync !is SyncState.Running, modifier = Modifier.weight(1f)) { Text("Sinkronkan sekarang") }
            }
            TextButton(onClick = { cloud.signOut() }) { Text("Keluar", color = TextMid) }
        }
    }
}

@Composable
private fun GoogleButton(signIn: SignIn) {
    Button(
        onClick = signIn.start,
        enabled = !signIn.busy,
        modifier = Modifier.fillMaxWidth().testTag("google-sign-in"),
        colors = ButtonDefaults.buttonColors(containerColor = SharxGreen, contentColor = OnSharxGreen),
    ) {
        Text("G", fontWeight = FontWeight.Black, fontSize = 18.sp)
        Spacer(Modifier.width(10.dp))
        Text(if (signIn.busy) "Membuka akun Google…" else "Masuk dengan Google", fontWeight = FontWeight.SemiBold)
    }
    signIn.error?.let { Text(it, color = Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
}

/** Popup ajakan masuk saat aplikasi dibuka (sampai pengguna masuk atau memilih "Nanti saja"). */
@Composable
fun SignInPrompt() {
    val cloud = rememberCloud()
    if (!cloud.configured) return
    val user by cloud.user.collectAsState()
    var open by rememberSaveable { mutableStateOf(!cloud.promptDismissed) }
    val signIn = rememberSignIn(cloud)
    if (!open || user != null) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Masuk dengan akun Google?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dengan akun Gmail, di HP mana pun Anda masuk:", color = TextHigh)
                Text("• Riwayat cetak, model, G-code & parameter langsung tampil", color = TextMid, fontSize = 13.sp)
                Text("• Live print 3D bisa ditonton dari HP lain, walau beda jaringan", color = TextMid, fontSize = 13.sp)
                Text("File disimpan di Google Drive Anda sendiri (folder khusus aplikasi).", color = TextLow, fontSize = 12.sp)
                signIn.error?.let { Text(it, color = Amber, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                onClick = signIn.start,
                enabled = !signIn.busy,
                colors = ButtonDefaults.buttonColors(containerColor = SharxGreen, contentColor = OnSharxGreen),
            ) { Text(if (signIn.busy) "Membuka…" else "Masuk dengan Google") }
        },
        dismissButton = {
            TextButton(onClick = { cloud.promptDismissed = true; open = false }) { Text("Nanti saja", color = TextMid) }
        },
    )
}

/** Live print 3D dari HP lain yang masuk dengan akun sama (printer tersambung ke HP itu, bukan ke HP ini). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloudLivePanel() {
    val cloud = rememberCloud()
    val user by cloud.user.collectAsState()
    if (!cloud.configured || user == null) return
    DisposableEffect(Unit) {
        cloud.watchFeeds()
        onDispose { cloud.unwatchFeeds() }
    }
    val feeds by cloud.feeds.collectAsState()
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(10_000); value = System.currentTimeMillis() }
    }
    val others = feeds.filter { it.device != cloud.installId && it.fresh(now) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val feed = others.firstOrNull { it.key == chosen } ?: others.firstOrNull { it.status.active } ?: others.firstOrNull()
    if (feed == null) {
        Panel(Modifier.testTag("cloud-live")) {
            Text("Live dari HP lain", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
            Text(
                "Belum ada printer yang disiarkan. HP yang tersambung ke printer dan masuk dengan akun yang sama " +
                    "otomatis menyiarkan cetakannya ke sini.",
                color = TextMid, fontSize = 12.sp,
            )
        }
        return
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val remote = remember(feed.key, feed.device) { RemoteLive(scope, cloud, File(context.cacheDir, "cloud-live")) }
    LaunchedEffect(remote, feed) { remote.update(feed) }
    DisposableEffect(remote) { onDispose { remote.close() } }
    LivePrintPanel("${feed.printerName} (${feed.deviceName})", remote.live, remote.status, remote = true) {
        if (others.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                others.forEach { f ->
                    FilterChip(
                        selected = f.key == feed.key,
                        onClick = { chosen = f.key },
                        label = { Text(if (f.status.state == PrintState.PRINTING) "● ${f.printerName}" else f.printerName, maxLines = 1) },
                        colors = chipColors(SharxGreen),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** Satu siaran yang sedang ditonton: status dari akun disuapkan ke [LivePrintController] seperti printer lokal. */
private class RemoteLive(parent: CoroutineScope, private val cloud: CloudAccount, dir: File) {
    private val job = kotlinx.coroutines.SupervisorJob(parent.coroutineContext[kotlinx.coroutines.Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)
    val status = MutableStateFlow(PrinterStatus())
    private val motion = MutableStateFlow<MotionSample?>(null)
    @Volatile private var feed: LiveFeed? = null

    val live = LivePrintController(
        scope, dir, status, motion,
        link = { null },
        local = { name -> feed?.let { cloud.gcodeFor(it, name) } },
    )

    fun update(f: LiveFeed) {
        feed = f
        status.value = f.status
        motion.value = f.motion(System.nanoTime())
    }

    fun close() = job.cancel()
}
