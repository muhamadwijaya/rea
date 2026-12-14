package com.sharx.code.ui.components

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sharx.code.backend.model.RunResult
import com.sharx.code.backend.model.RunSource
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.EditorBg
import com.sharx.code.ui.theme.InkMuted
import com.sharx.code.ui.theme.MonoStyle
import com.sharx.code.ui.theme.Navy400
import com.sharx.code.ui.theme.Navy800
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight

/**
 * Panel Visual berbasis WebView. Dokumen dimuat ulang setiap [runId] berubah.
 * Pesan console dari halaman diteruskan ke [onConsole] (untuk tab Output).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebVisual(
    html: String,
    runId: Int,
    modifier: Modifier = Modifier,
    onConsole: (String) -> Unit = {},
) {
    val consoleCallback by rememberUpdatedState(onConsole)
    AndroidView(
        modifier = modifier.clip(RoundedCornerShape(16.dp)),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                setBackgroundColor(android.graphics.Color.WHITE)
                webViewClient = object : WebViewClient() {
                    // Kode belajar tidak boleh membawa pengguna keluar halaman.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.url?.fragment == null
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                        consoleCallback(message.message())
                        return true
                    }
                }
            }
        },
        update = { view ->
            if (view.tag != runId) {
                view.tag = runId
                view.loadDataWithBaseURL("https://sharx.local/", html, "text/html", "utf-8", null)
            }
        },
    )
}

/** Tampilan terminal untuk output konsol (hasil visual bahasa backend). */
@Composable
fun TerminalPanel(result: RunResult?, title: String, modifier: Modifier = Modifier, liveLines: List<String> = emptyList()) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(EditorBg),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Navy800)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Dot(RedLight); Dot(YellowLight); Dot(BlueLight)
            Spacer(Modifier.size(6.dp))
            Text(title, style = MonoStyle.copy(color = InkMuted, fontSize = 12.sp))
        }
        Box(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp).heightIn(min = 60.dp)) {
            SelectionContainer {
                Column {
                    val stdout = buildString {
                        if (liveLines.isNotEmpty()) append(liveLines.joinToString("\n"))
                        else append(result?.stdout.orEmpty())
                    }
                    when {
                        result == null && liveLines.isEmpty() ->
                            Text("Tekan ▶ Jalankan untuk melihat hasil.", style = MonoStyle.copy(color = Navy400))
                        stdout.isBlank() && result?.stderr.isNullOrBlank() ->
                            Text("(tidak ada output)", style = MonoStyle.copy(color = Navy400))
                        else -> {
                            if (stdout.isNotBlank()) Text(stdout.trimEnd('\n'), style = MonoStyle)
                            result?.stderr?.takeIf { it.isNotBlank() }?.let {
                                Text(it.trimEnd('\n'), style = MonoStyle.copy(color = RedLight))
                            }
                        }
                    }
                    if (result != null && result.source == RunSource.AI && result.stderr.isNotBlank()) {
                        Text("exit code ${result.exitCode}", style = MonoStyle.copy(color = Navy400, fontSize = 11.sp))
                    }
                }
            }
        }
        if (result != null && (result.note.isNotBlank() || result.source != RunSource.LIVE)) {
            Text(
                text = listOf(result.source.label, result.note).filter { it.isNotBlank() }.joinToString(" • "),
                style = MonoStyle.copy(
                    color = if (result.source == RunSource.INFO) YellowLight else Navy400,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            )
        }
    }
}

@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}
