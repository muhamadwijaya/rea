package com.filatune.k2.ui.account

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.cloud.LiveFeed
import com.filatune.k2.backend.printer.MotionSample
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.printer.LivePrintController
import com.filatune.k2.ui.printer.LivePrintPanel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.OnSharxGreen
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/**
 * Foto profil bulat: foto pilihan pengguna atau foto akun Google, huruf awal nama bila belum ada foto, dan ikon
 * akun (mengikuti warna konten, mis. warna tab terpilih) bila belum masuk.
 */
@Composable
fun AccountAvatar(size: Dp, modifier: Modifier = Modifier, cloud: CloudAccount = rememberCloud()) {
    val user by cloud.user.collectAsState()
    val photo by cloud.photo.photo.collectAsState()
    val img by produceState<ImageBitmap?>(null, photo?.file?.path, photo?.stamp) {
        value = photo?.let { p -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(p.file.path)?.asImageBitmap() }.getOrNull() } }
    }
    val u = user
    val b = img
    when {
        u != null && b != null ->
            Image(b, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(size).clip(CircleShape))
        u != null -> Box(modifier.size(size).clip(CircleShape).background(SharxGreen), contentAlignment = Alignment.Center) {
            Text((u.name ?: u.email).take(1).uppercase(), color = OnSharxGreen, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp)
        }
        else -> Icon(Icons.Filled.AccountCircle, contentDescription = null, modifier = modifier.size(size))
    }
}

@Composable
internal fun GoogleButton(signIn: SignIn) {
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
