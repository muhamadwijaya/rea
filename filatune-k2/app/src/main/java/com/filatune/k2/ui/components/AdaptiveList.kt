package com.filatune.k2.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** true = layar mendatar & cukup lebar (HP dimiringkan / tablet): tab memakai tata letak desktop dua kolom. */
val LocalWide = staticCompositionLocalOf { false }

/** Isi [AdaptiveList]: seperti `LazyColumn`, dengan [side] = kolom kiri (visual/live) saat layar lebar. */
class AdaptiveListScope internal constructor() {
    internal class Entry(val key: Any?, val side: Boolean, val content: @Composable LazyItemScope.() -> Unit)

    internal val entries = ArrayList<Entry>()

    fun item(key: Any? = null, side: Boolean = false, content: @Composable LazyItemScope.() -> Unit) {
        entries += Entry(key, side, content)
    }

    fun <T> items(items: List<T>, key: ((T) -> Any)? = null, side: Boolean = false, content: @Composable LazyItemScope.(T) -> Unit) {
        for (t in items) entries += Entry(key?.invoke(t), side) { content(t) }
    }

    /** Daftar panjang dibagi rata: paruh pertama di kolom kiri, sisanya di kanan (urutan tegak tetap). */
    fun <T> itemsSplit(items: List<T>, key: ((T) -> Any)? = null, content: @Composable LazyItemScope.(T) -> Unit) {
        val half = (items.size + 1) / 2
        items.forEachIndexed { i, t -> entries += Entry(key?.invoke(t), i < half) { content(t) } }
    }
}

/**
 * Daftar layar yang mengikuti orientasi. Tegak: satu daftar dengan urutan seperti ditulis. Mendatar ([LocalWide]):
 * dua kolom yang digulir sendiri-sendiri, kolom kiri berisi item `side` (visual, live, ringkasan) dan kolom kanan
 * sisanya (pengaturan & daftar), seperti tampilan desktop.
 */
@Composable
fun AdaptiveList(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    spacing: Dp = 10.dp,
    sideWeight: Float = 0.5f,
    content: AdaptiveListScope.() -> Unit,
) {
    val entries = AdaptiveListScope().apply(content).entries
    val arrangement = Arrangement.spacedBy(spacing)
    if (!LocalWide.current || entries.none { it.side } || entries.all { it.side }) {
        LazyColumn(modifier.fillMaxSize().testTag("list"), state = state, contentPadding = contentPadding, verticalArrangement = arrangement) {
            for (e in entries) item(e.key) { e.content(this) }
        }
        return
    }
    val dir = LocalLayoutDirection.current
    val top = contentPadding.calculateTopPadding()
    val bottom = contentPadding.calculateBottomPadding()
    val gap = 6.dp
    Row(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(sideWeight).fillMaxHeight().testTag("side"),
            contentPadding = PaddingValues(start = contentPadding.calculateStartPadding(dir), end = gap, top = top, bottom = bottom),
            verticalArrangement = arrangement,
        ) {
            for (e in entries) if (e.side) item(e.key) { e.content(this) }
        }
        LazyColumn(
            Modifier.weight(1f - sideWeight).fillMaxHeight().testTag("list"),
            state = state,
            contentPadding = PaddingValues(start = gap, end = contentPadding.calculateEndPadding(dir), top = top, bottom = bottom),
            verticalArrangement = arrangement,
        ) {
            for (e in entries) if (!e.side) item(e.key) { e.content(this) }
        }
    }
}
