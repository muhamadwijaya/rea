package com.filatune.k2.ui.account

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.SectionTitle
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.OnSharxGreen
import com.filatune.k2.ui.theme.OnStopRed
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.StopRed
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val timeFormat = SimpleDateFormat("HH:mm", Locale("id", "ID"))

/** Kelola akun (ikon foto di kanan Panduan): profil & foto, sinkron riwayat, live dari HP lain, privasi, keluar. */
@Composable
fun AccountScreen(padding: PaddingValues, onGuide: (String) -> Unit) {
    val cloud = rememberCloud()
    val user by cloud.user.collectAsState()
    val signIn = rememberSignIn(cloud)
    val signedIn = cloud.configured && user != null
    LazyColumn(
        Modifier.fillMaxSize().testTag("list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle("Kelola akun", "Akun Google, foto profil, sinkron riwayat & live print") }
        item { ProfilePanel(cloud, signIn) }
        if (signedIn) {
            item { SyncPanel(cloud, signIn) }
            item { LivePanel(cloud) }
        }
        item { PrivacyPanel(onGuide) }
        if (signedIn) item { SignOutButton(cloud) }
    }
}

@Composable
private fun ProfilePanel(cloud: CloudAccount, signIn: SignIn) {
    val user by cloud.user.collectAsState()
    val photo by cloud.photo.photo.collectAsState()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            saving = true
            photoError = cloud.photo.setCustom(uri)
            saving = false
        }
    }
    val choosePhoto = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val u = user
    Panel(Modifier.testTag("account-profile"), accent = if (u != null) SharxGreen else null) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.BottomEnd) {
                AccountAvatar(
                    96.dp,
                    Modifier.border(2.dp, if (u != null) SharxGreen else TextLow, CircleShape)
                        .then(if (u != null) Modifier.clickable(onClick = choosePhoto) else Modifier),
                    cloud,
                )
                if (u != null) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(SharxGreen).clickable(onClick = choosePhoto),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Edit, contentDescription = "Ganti foto profil", tint = OnSharxGreen, modifier = Modifier.size(16.dp)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            when {
                !cloud.configured -> {
                    Text("Login Gmail belum aktif", color = TextHigh, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "APK ini dibangun tanpa konfigurasi Firebase pemilik aplikasi. Lihat Panduan → Akun Google & sinkron.",
                        color = TextMid, fontSize = 12.sp, textAlign = TextAlign.Center,
                    )
                }
                u == null -> {
                    Text("Belum masuk", color = TextHigh, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Masuk dengan Gmail agar riwayat cetak, model, G-code & parameter tampil di semua HP Anda, " +
                            "dan live print 3D bisa ditonton dari HP lain.",
                        color = TextMid, fontSize = 12.sp, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    GoogleButton(signIn)
                }
                else -> {
                    Text(u.name ?: "Akun Google", color = TextHigh, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Text(u.email, color = TextMid, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Pill("Masuk dengan Google", SharxGreen)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = choosePhoto, enabled = !saving) { Text(if (saving) "Menyimpan…" else "Ganti foto") }
                        if (photo?.custom == true) TextButton(onClick = { cloud.photo.clearCustom() }) { Text("Pakai foto Google", color = TextMid) }
                    }
                    Text(
                        if (photo?.custom == true) "Foto pilihan Anda, tersimpan di HP ini." else "Foto dari akun Google. Ketuk foto untuk memasang foto sendiri.",
                        color = TextLow, fontSize = 11.sp, textAlign = TextAlign.Center,
                    )
                    photoError?.let { Text(it, color = Amber, fontSize = 12.sp, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

@Composable
private fun SyncPanel(cloud: CloudAccount, signIn: SignIn) {
    val sync by cloud.sync.collectAsState()
    val consent by cloud.driveConsent.collectAsState()
    val version by cloud.historyVersion.collectAsState()
    val count by produceState<Int?>(null, version, sync) { value = cloud.historyCount() }
    Panel(Modifier.testTag("account-sync")) {
        Text("Sinkron riwayat · Google Drive", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        count?.let { Text("$it riwayat cetak di HP ini: model, parameter, gambar kecil & G-code.", color = TextMid, fontSize = 12.sp) }
        Spacer(Modifier.height(6.dp))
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
                    "Tersinkron · ${timeFormat.format(Date(s.at))}" + if (moved.isEmpty()) "" else " (${moved.joinToString(", ")})",
                    color = SharxGreen, fontSize = 12.sp,
                )
                if (r.failures.isNotEmpty()) Text("${r.failures.size} riwayat dicoba lagi nanti: ${r.failures.first()}", color = Amber, fontSize = 11.sp, maxLines = 2)
            }
            is SyncState.Failed -> Text(s.message, color = Amber, fontSize = 12.sp)
        }
        Text("Berjalan otomatis saat aplikasi dibuka dan setiap 10 menit.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        if (consent != null) {
            Button(onClick = signIn.allowDrive, modifier = Modifier.fillMaxWidth()) { Text("Izinkan Google Drive") }
        } else {
            OutlinedButton(onClick = { cloud.requestSync() }, enabled = sync !is SyncState.Running, modifier = Modifier.fillMaxWidth()) { Text("Sinkronkan sekarang") }
        }
    }
}

@Composable
private fun LivePanel(cloud: CloudAccount) {
    DisposableEffect(Unit) {
        cloud.watchFeeds()
        onDispose { cloud.unwatchFeeds() }
    }
    val feeds by cloud.feeds.collectAsState()
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(10_000); value = System.currentTimeMillis() }
    }
    val others = feeds.filter { it.device != cloud.installId && it.fresh(now) }
    Panel(Modifier.testTag("account-live")) {
        Text("Live print dari HP lain", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Text(
            "HP ini (${Build.MODEL}) otomatis menyiarkan cetakan ke akun saat tersambung ke printer di Wi-Fi yang sama.",
            color = TextMid, fontSize = 12.sp,
        )
        Spacer(Modifier.height(6.dp))
        if (others.isEmpty()) {
            Text("Belum ada siaran dari HP lain.", color = TextLow, fontSize = 12.sp)
        } else {
            others.forEach { f ->
                val state = if (f.status.state == PrintState.PRINTING) " · mencetak" else ""
                Text("● ${f.printerName} — ${f.deviceName}$state", color = TextHigh, fontSize = 12.sp)
            }
        }
        Text("Tonton di tab Printer → Live dari HP lain.", color = TextLow, fontSize = 11.sp)
    }
}

@Composable
private fun PrivacyPanel(onGuide: (String) -> Unit) {
    Panel(Modifier.testTag("account-privacy")) {
        Text("Data & privasi", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        listOf(
            "Riwayat disimpan di Google Drive Anda sendiri, di folder khusus aplikasi (tidak terlihat di daftar file Drive).",
            "Status live disimpan di akun Anda dan hanya bisa dibaca akun ini.",
            "Keluar tidak menghapus riwayat di HP ini.",
        ).forEach { Text("• $it", color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)) }
        TextButton(onClick = { onGuide("account") }) { Text("Panduan akun & cara menyiapkan", color = SharxGreen) }
    }
}

@Composable
private fun SignOutButton(cloud: CloudAccount) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { confirm = true },
        modifier = Modifier.fillMaxWidth().testTag("sign-out"),
        border = BorderStroke(1.dp, StopRed),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = StopRed),
    ) { Text("Keluar dari akun") }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Keluar dari akun?") },
            text = { Text("Riwayat cetak di HP ini tetap ada. Sinkron dan live dari HP lain berhenti sampai Anda masuk lagi.", color = TextMid) },
            confirmButton = {
                Button(
                    onClick = { confirm = false; cloud.signOut() },
                    colors = ButtonDefaults.buttonColors(containerColor = StopRed, contentColor = OnStopRed),
                ) { Text("Keluar") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal", color = TextMid) } },
        )
    }
}
