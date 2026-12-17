package com.sharx.code.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.RunnerKind
import com.sharx.code.backend.runner.WebDocuments
import com.sharx.code.ui.screens.RunUiState
import com.sharx.code.ui.theme.Navy800
import com.sharx.code.ui.theme.Navy900
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight

/**
 * Panel hasil: tab "Visual" (tampilan hasil) dan "Output" (teks konsol).
 * - HTML/CSS/JS: Visual = halaman dirender langsung; Output = console.log.
 * - Bahasa lain: Visual = pratinjau UI (jika ada) + layar terminal; Output = teks mentah.
 */
@Composable
fun RunPanel(
    language: LanguageInfo,
    state: RunUiState,
    onConsole: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val result = state.result
    val live = language.runner != RunnerKind.CONSOLE

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Navy800)
                .padding(4.dp),
        ) {
            listOf("Visual", "Output").forEachIndexed { index, label ->
                val active = tab == index
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) YellowLight else Color.Transparent)
                        .clickable { tab = index }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (index == 1 && live && state.consoleLines.isNotEmpty()) "$label (${state.consoleLines.size})" else label,
                        fontWeight = FontWeight.Bold,
                        color = if (active) Navy900 else YellowLight,
                    )
                }
            }
        }

        if (state.running) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = RedLight, strokeWidth = 2.dp, modifier = Modifier.height(20.dp))
                Text("Menjalankan kode…", style = MaterialTheme.typography.bodyMedium)
            }
        }

        // WebView tetap tersusun (tidak dibuang) agar console tetap tertangkap saat tab Output dibuka.
        val webHtml = when {
            result == null -> ""
            live -> result.visualHtml
            result.visualHtml.isNotBlank() -> WebDocuments.wrapPreview(result.visualHtml)
            else -> ""
        }
        if (webHtml.isNotBlank()) {
            val height = if (tab == 0) 380.dp else 1.dp
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (tab == 0 && !live) Pill("Pratinjau UI", YellowLight)
                WebVisual(
                    html = webHtml,
                    runId = state.runId,
                    onConsole = onConsole,
                    modifier = Modifier.fillMaxWidth().height(height),
                )
            }
        }

        when {
            tab == 0 && !live -> TerminalPanel(result, "${language.name} — layar hasil", Modifier.fillMaxWidth())
            tab == 1 -> TerminalPanel(
                result = result,
                title = if (live) "Console" else "Output",
                modifier = Modifier.fillMaxWidth(),
                liveLines = if (live) state.consoleLines else emptyList(),
            )
        }
    }
}
