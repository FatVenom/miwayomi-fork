package com.miwayomi.app.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.storage.LibraryDisplayMode
import com.miwayomi.app.data.storage.LibraryGroupMode
import com.miwayomi.app.data.storage.LibrarySortMode
import com.miwayomi.app.data.storage.LibraryViewPrefs
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlin.math.roundToInt

data class LibraryFilterState(
    val favoritedOnly: Boolean = false,
    val startedOnly: Boolean = false,
    val animeOnly: Boolean = false,
    val mangaOnly: Boolean = false,
) {
    val isActive: Boolean
        get() = favoritedOnly || startedOnly || animeOnly || mangaOnly
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibrarySettingsSheet(
    filters: LibraryFilterState,
    viewPrefs: LibraryViewPrefs,
    onFiltersChange: (LibraryFilterState) -> Unit,
    onViewPrefsChange: (LibraryViewPrefs) -> Unit,
    onShuffleRandom: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tabIdx by remember { mutableIntStateOf(0) }
    val tabs = listOf("Filter", "Sort", "Display", "Group")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MiwayomiColors.Panel,
        contentColor = MiwayomiColors.Text,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            TabRow(
                selectedTabIndex = tabIdx,
                containerColor = MiwayomiColors.Panel,
                contentColor = MiwayomiColors.AccentHi,
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        Modifier.tabIndicatorOffset(positions[tabIdx]),
                        color = MiwayomiColors.Accent,
                    )
                },
            ) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = tabIdx == idx,
                        onClick = { tabIdx = idx },
                        text = {
                            Text(
                                label,
                                fontWeight = if (tabIdx == idx) FontWeight.Bold else FontWeight.Medium,
                                color = if (tabIdx == idx) MiwayomiColors.AccentHi else MiwayomiColors.Muted,
                            )
                        },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 440.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when (tabIdx) {
                    0 -> {
                        SheetCheckRow(
                            label = "Favorited",
                            checked = filters.favoritedOnly,
                            onChange = { onFiltersChange(filters.copy(favoritedOnly = it)) },
                        )
                        SheetCheckRow(
                            label = "Started",
                            checked = filters.startedOnly,
                            onChange = { onFiltersChange(filters.copy(startedOnly = it)) },
                        )
                        SheetCheckRow(
                            label = "Anime only",
                            checked = filters.animeOnly,
                            onChange = {
                                onFiltersChange(filters.copy(animeOnly = it, mangaOnly = if (it) false else filters.mangaOnly))
                            },
                        )
                        SheetCheckRow(
                            label = "Manga only",
                            checked = filters.mangaOnly,
                            onChange = {
                                onFiltersChange(filters.copy(mangaOnly = it, animeOnly = if (it) false else filters.animeOnly))
                            },
                        )
                    }
                    1 -> {
                        LibrarySortMode.entries.forEach { mode ->
                            val selected = viewPrefs.sortMode == mode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) MiwayomiColors.AccentDim else Color.Transparent)
                                    .clickable {
                                        if (mode == LibrarySortMode.RANDOM) {
                                            onShuffleRandom()
                                            onViewPrefsChange(viewPrefs.copy(sortMode = mode))
                                        } else if (selected) {
                                            onViewPrefsChange(viewPrefs.copy(sortAscending = !viewPrefs.sortAscending))
                                        } else {
                                            val defaultAsc = (mode == LibrarySortMode.ALPHABETICAL || mode == LibrarySortMode.SOURCE)
                                            onViewPrefsChange(viewPrefs.copy(sortMode = mode, sortAscending = defaultAsc))
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (selected && mode != LibrarySortMode.RANDOM) {
                                    Icon(
                                        imageVector = if (viewPrefs.sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                        contentDescription = null,
                                        tint = MiwayomiColors.AccentHi,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                } else {
                                    Spacer(Modifier.width(30.dp))
                                }
                                Text(
                                    mode.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                    2 -> {
                        Text(
                            "Display mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = MiwayomiColors.Muted,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            LibraryDisplayMode.entries.forEach { mode ->
                                val selected = viewPrefs.displayMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = { onViewPrefsChange(viewPrefs.copy(displayMode = mode)) },
                                    label = { Text(mode.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MiwayomiColors.Accent,
                                        selectedLabelColor = Color(0xFF140900),
                                        containerColor = MiwayomiColors.Panel2,
                                        labelColor = MiwayomiColors.Text,
                                    ),
                                )
                            }
                        }

                        if (viewPrefs.displayMode != LibraryDisplayMode.LIST) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Items per row", style = MaterialTheme.typography.labelLarge, color = MiwayomiColors.Muted)
                                Text(
                                    "${viewPrefs.itemsPerRow}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MiwayomiColors.AccentHi,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Slider(
                                value = viewPrefs.itemsPerRow.toFloat(),
                                onValueChange = {
                                    onViewPrefsChange(viewPrefs.copy(itemsPerRow = it.roundToInt().coerceIn(2, 6)))
                                },
                                valueRange = 2f..6f,
                                steps = 3,
                                colors = SliderDefaults.colors(
                                    thumbColor = MiwayomiColors.Accent,
                                    activeTrackColor = MiwayomiColors.Accent,
                                    inactiveTrackColor = MiwayomiColors.Panel3,
                                ),
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Overlay",
                            style = MaterialTheme.typography.labelLarge,
                            color = MiwayomiColors.Muted,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                        )
                        SheetCheckRow("Type badge (Anime/Manga)", viewPrefs.showTypeBadge) {
                            onViewPrefsChange(viewPrefs.copy(showTypeBadge = it))
                        }
                        SheetCheckRow("Favorite heart", viewPrefs.showFavoriteHeart) {
                            onViewPrefsChange(viewPrefs.copy(showFavoriteHeart = it))
                        }
                        SheetCheckRow("Source language", viewPrefs.showLanguage) {
                            onViewPrefsChange(viewPrefs.copy(showLanguage = it))
                        }
                        SheetCheckRow("Last watched / read", viewPrefs.showSubtitle) {
                            onViewPrefsChange(viewPrefs.copy(showSubtitle = it))
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Tabs",
                            style = MaterialTheme.typography.labelLarge,
                            color = MiwayomiColors.Muted,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                        )
                        SheetCheckRow("Show category tabs", viewPrefs.showCategoryTabs) {
                            onViewPrefsChange(viewPrefs.copy(showCategoryTabs = it))
                        }
                        SheetCheckRow("Show number of items", viewPrefs.showItemCount) {
                            onViewPrefsChange(viewPrefs.copy(showItemCount = it))
                        }
                    }
                    3 -> {
                        val groupItems: List<Triple<LibraryGroupMode, String, ImageVector>> = listOf(
                            Triple(LibraryGroupMode.CATEGORIES, "Categories", Icons.AutoMirrored.Outlined.Label),
                            Triple(LibraryGroupMode.TYPE, "Anime / Manga", Icons.Rounded.Category),
                            Triple(LibraryGroupMode.SOURCES, "Sources", Icons.Rounded.Explore),
                            Triple(LibraryGroupMode.UNGROUPED, "Ungrouped", Icons.Rounded.LayersClear),
                        )
                        groupItems.forEach { (mode, label, icon) ->
                            val selected = viewPrefs.groupMode == mode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) MiwayomiColors.AccentDim else Color.Transparent)
                                    .clickable { onViewPrefsChange(viewPrefs.copy(groupMode = mode)) }
                                    .padding(horizontal = 12.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (selected) MiwayomiColors.AccentHi else MiwayomiColors.Muted,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetCheckRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(
                checkedColor = MiwayomiColors.Accent,
                checkmarkColor = Color(0xFF140900),
                uncheckedColor = MiwayomiColors.Muted,
            ),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MiwayomiColors.Text)
    }
}
