package com.filatune.k2.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy900

/** Jarak isi ke tepi [WideFrame] dan jarak antar bingkai di tata letak landscape. */
val WideFrameInner = PaddingValues(10.dp)
val WideFrameGap = 8.dp
private val FrameRadius = 18.dp

/**
 * Bingkai kolom tata letak landscape (desktop): ukurannya tetap mengikuti layar sehingga tepi dan keempat sudutnya
 * selalu terlihat utuh; isi digulir di dalamnya dan terpotong rapi di tepi bingkai. Garis tepi digambar di atas isi
 * agar kartu yang sedang digulir tidak menutupinya.
 */
@Composable
fun WideFrame(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(FrameRadius)
    Box(
        modifier
            .clip(shape)
            .background(Navy900)
            .drawWithContent {
                drawContent()
                val w = 1.dp.toPx()
                val r = FrameRadius.toPx()
                drawRoundRect(
                    color = Navy600,
                    topLeft = Offset(w / 2, w / 2),
                    size = Size(size.width - w, size.height - w),
                    cornerRadius = CornerRadius(r - w / 2),
                    style = Stroke(w),
                )
            },
        content = content,
    )
}
