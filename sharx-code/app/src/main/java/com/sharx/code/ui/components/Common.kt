package com.sharx.code.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sharx.code.R
import com.sharx.code.backend.model.LanguageGroup
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.ui.theme.Navy700
import com.sharx.code.ui.theme.Navy800
import com.sharx.code.ui.theme.Navy900
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.accent
import com.sharx.code.ui.theme.parseHex

@Composable
fun SharxLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.sharx_logo),
        contentDescription = "SHARX CODE",
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

@Composable
fun SharxFin(modifier: Modifier = Modifier) {
    Image(painter = painterResource(R.drawable.sharx_fin), contentDescription = null, modifier = modifier)
}

/** Lencana bahasa: singkatan dengan warna khas bahasa. */
@Composable
fun LanguageBadge(language: LanguageInfo, size: Dp = 48.dp) {
    val color = parseHex(language.color)
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size / 3.2f))
            .background(color.copy(alpha = 0.16f))
            .border(1.5.dp, color.copy(alpha = 0.7f), RoundedCornerShape(size / 3.2f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            language.icon,
            color = color,
            fontWeight = FontWeight.ExtraBold,
            fontSize = (size.value * 0.32f).sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** Tombol utama (kuning muda di atas navy). */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = YellowLight,
            contentColor = Navy900,
            disabledContainerColor = YellowLight.copy(alpha = 0.35f),
            disabledContentColor = Navy900.copy(alpha = 0.7f),
        ),
    ) { ButtonContent(text, icon, loading, Navy900) }
}

/** Tombol sekunder (merah muda). */
@Composable
fun AccentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = RedLight,
            contentColor = Navy900,
            disabledContainerColor = RedLight.copy(alpha = 0.35f),
            disabledContentColor = Navy900.copy(alpha = 0.7f),
        ),
    ) { ButtonContent(text, icon, loading, Navy900) }
}

/** Tombol garis (navy dengan tepi kuning). */
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    color: Color = YellowLight,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, color.copy(alpha = if (enabled) 0.8f else 0.3f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
    ) { ButtonContent(text, icon, loading, color) }
}

@Composable
private fun RowScope.ButtonContent(text: String, icon: ImageVector?, loading: Boolean, color: Color) {
    if (loading) {
        CircularProgressIndicator(Modifier.size(18.dp), color = color, strokeWidth = 2.dp)
        Box(Modifier.size(8.dp))
    } else if (icon != null) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Box(Modifier.size(8.dp))
    }
    Text(text, maxLines = 1)
}

/** Pemilih kelompok UI / Backend. */
@Composable
fun GroupSelector(selected: LanguageGroup, counts: Map<LanguageGroup, Int>, onSelect: (LanguageGroup) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Navy800)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LanguageGroup.entries.forEach { group ->
            val active = group == selected
            val accent = group.accent()
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) accent else Color.Transparent)
                    .clickable { onSelect(group) }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${group.label} (${counts[group] ?: 0})",
                    fontWeight = FontWeight.Bold,
                    color = if (active) Navy900 else accent,
                )
                Text(
                    group.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) Navy900.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** "3.13" → "v3.13"; label yang sudah bernama ("Bash 5.2", "C17") ditampilkan apa adanya. */
fun versionLabel(version: String): String {
    val v = version.trim()
    return if (v.firstOrNull()?.isDigit() == true) "v$v" else v
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Text(
        text = text,
        color = if (filled) Navy900 else color,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color else color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun SharxProgress(progress: Float, color: Color = YellowLight, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        color = color,
        trackColor = Navy700,
        strokeCap = StrokeCap.Round,
        modifier = modifier.fillMaxWidth().height(6.dp),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun SharxCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(Navy800)
            .then(if (borderColor != null) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
    ) { content() }
}
