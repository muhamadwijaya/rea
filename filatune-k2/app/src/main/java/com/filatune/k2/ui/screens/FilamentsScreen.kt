package com.filatune.k2.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.fmt
import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.SupportStatus
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.categoryColor

@Composable
fun FilamentsScreen(padding: PaddingValues, initialCategory: FilamentCategory?, onFilament: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(initialCategory) }
    val results = remember(query, category) { FilamentCatalog.search(query, category) }
    val listState = rememberLazyListState()
    // Kembali ke atas saat filter berubah, tetapi pertahankan posisi saat kembali dari detail.
    var lastFilter by rememberSaveable { mutableStateOf("$query|$category") }
    LaunchedEffect(query, category) {
        val now = "$query|$category"
        if (now != lastFilter) {
            lastFilter = now
            listState.scrollToItem(0)
        }
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            placeholder = { Text("Cari filamen, merek, atau polimer") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Hapus") }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Navy700),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = category == null,
                    onClick = { category = null },
                    label = { Text("Semua (${FilamentCatalog.all.size})") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.2f), selectedLabelColor = SharxGreen),
                )
            }
            items(FilamentCategory.entries) { c ->
                FilterChip(
                    selected = category == c,
                    onClick = { category = if (category == c) null else c },
                    label = { Text(c.short) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = categoryColor(c).copy(alpha = 0.2f),
                        selectedLabelColor = categoryColor(c),
                    ),
                )
            }
        }
        Text(
            "${results.size} filamen" + (category?.let { " · ${it.label}" } ?: ""),
            color = TextLow,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.testTag("list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(results, key = { it.id }) { f -> FilamentRow(f) { onFilament(f.id) } }
            if (results.isEmpty()) {
                item {
                    Text(
                        "Tidak ada filamen yang cocok. Coba kata lain, atau pilih \"Generic\" dari keluarga material yang sama.",
                        color = TextMid,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilamentRow(f: Filament, onClick: () -> Unit) {
    val color = categoryColor(f.category)
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Navy800,
        border = BorderStroke(1.dp, Navy700),
    ) {
        Row(Modifier.heightIn(min = 76.dp)) {
            Box(Modifier.width(5.dp).fillMaxHeight().heightIn(min = 76.dp).background(color))
            Column(Modifier.padding(12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(f.brand, color = TextLow, fontSize = 12.sp)
                }
                Text(f.traits.polymer, color = TextMid, fontSize = 12.sp, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                val b = f.base
                if (b != null && f.printable) {
                    Text(
                        "${b.nozzleTemp} °C · bed ${b.bedTemp} °C · chamber ${b.chamberTemp} °C · MVS ${fmt(b.maxVolumetricSpeed)}",
                        color = TextHigh,
                        fontSize = 12.sp,
                    )
                } else {
                    Text(
                        "Butuh nozzle ${f.traits.nozzleRange.first}–${f.traits.nozzleRange.last} °C · chamber ${f.traits.chamberRange.last} °C",
                        color = Coral,
                        fontSize = 12.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(f.source.label, if (f.source == DataSource.OFFICIAL) Mint else Amber)
                    when (f.status) {
                        SupportStatus.SUPPORTED -> Unit
                        SupportStatus.LIMITED -> Pill(f.status.label, Amber, filled = true)
                        SupportStatus.NOT_SUPPORTED -> Pill(f.status.label, Coral, filled = true)
                    }
                    Pill(f.cfs.label, SharxGreen)
                }
            }
        }
    }
}
