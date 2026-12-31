package com.miwayomi.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.miwayomi.app.data.model.CategoryDto
import com.miwayomi.app.ui.theme.MiwayomiColors

@Composable
fun ProxiedCover(
    proxiedUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    if (proxiedUrl.isNullOrBlank()) {
        Box(
            modifier = modifier.background(MiwayomiColors.Panel2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.BrokenImage,
                contentDescription = contentDescription,
                tint = MiwayomiColors.Muted.copy(alpha = 0.5f),
                modifier = Modifier.size(28.dp),
            )
        }
        return
    }
    SubcomposeAsyncImage(
        model = proxiedUrl,
        contentDescription = contentDescription,
        modifier = modifier.background(MiwayomiColors.Panel2),
        contentScale = contentScale,
        loading = {
            Box(
                modifier = Modifier.fillMaxSize().background(MiwayomiColors.Panel2),
            )
        },
        error = {
            Box(
                modifier = Modifier.fillMaxSize().background(MiwayomiColors.Panel2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.BrokenImage,
                    contentDescription = null,
                    tint = MiwayomiColors.Muted.copy(alpha = 0.45f),
                    modifier = Modifier.size(24.dp),
                )
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(
    title: String,
    proxiedThumb: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    langBadge: String? = null,
    isFavorite: Boolean = false,
    compactTitleOverlay: Boolean = false,
    coverOnly: Boolean = false,
    cardWidth: Dp? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val sized = if (cardWidth != null) modifier.width(cardWidth) else modifier.fillMaxWidth()
    Column(
        modifier = sized
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
        ) {
            ProxiedCover(
                proxiedUrl = proxiedThumb,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compactTitleOverlay) 78.dp else 56.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = if (compactTitleOverlay) 0.88f else 0.68f)),
                        ),
                    ),
            )
            if (!langBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = langBadge.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (!badge.isNullOrBlank() || isFavorite) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isFavorite) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Favorite",
                                tint = MiwayomiColors.Fav,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                    if (!badge.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MiwayomiColors.Accent)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF140900),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            if (compactTitleOverlay && !coverOnly) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                )
            }
        }
        if (!compactTitleOverlay && !coverOnly) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaListRow(
    title: String,
    proxiedThumb: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    langBadge: String? = null,
    isFavorite: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MiwayomiColors.Panel)
            .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProxiedCover(
            proxiedUrl = proxiedThumb,
            contentDescription = title,
            modifier = Modifier
                .width(44.dp)
                .height(64.dp)
                .clip(RoundedCornerShape(7.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (isFavorite) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = "Favorite",
                    tint = MiwayomiColors.Fav,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (!langBadge.isNullOrBlank()) {
                Text(
                    text = langBadge.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MiwayomiColors.Text,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(MiwayomiColors.Panel3)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF140900),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(MiwayomiColors.Accent)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = MiwayomiColors.AccentHi)
            }
        }
    }
}

@Composable
fun FullScreenLoading(label: String? = null) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = MiwayomiColors.Accent)
            if (!label.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MiwayomiColors.Danger,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MiwayomiColors.Text,
        )
        if (message.contains("cloudflare", ignoreCase = true)) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Configure FlareSolverr on your miwayomi server to solve Cloudflare challenges.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Retry")
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAction) {
                Text(actionLabel, color = MiwayomiColors.AccentHi)
            }
        }
    }
}

@Composable
fun CategoryPickerDialog(
    title: String,
    categories: List<CategoryDto>,
    selectedIds: List<Long>,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
) {
    val picked = remember(selectedIds) { mutableStateListOf<Long>().apply { addAll(selectedIds) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MiwayomiColors.Panel,
        title = { Text(title, color = MiwayomiColors.Text) },
        text = {
            if (categories.isEmpty()) {
                Text(
                    "No categories yet. You can create categories in the Library tab.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(categories, key = { it.id }) { cat ->
                        val checked = cat.id in picked
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    if (checked) picked.remove(cat.id) else picked.add(cat.id)
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    if (on && cat.id !in picked) picked.add(cat.id)
                                    else if (!on) picked.remove(cat.id)
                                },
                                colors = CheckboxDefaults.colors(checkedColor = MiwayomiColors.Accent),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(cat.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(picked.toList()) },
                colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MiwayomiColors.Muted)
            }
        },
    )
}

@Composable
fun ExtensionIcon(
    iconUrl: String?,
    name: String,
    modifier: Modifier = Modifier,
) {
    val fallback: @Composable () -> Unit = {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MiwayomiColors.AccentDim)
                .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name.take(2).uppercase().ifBlank { "EX" },
                style = MaterialTheme.typography.labelLarge,
                color = MiwayomiColors.AccentHi,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    if (iconUrl.isNullOrBlank()) {
        fallback()
        return
    }

    SubcomposeAsyncImage(
        model = iconUrl,
        contentDescription = name,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MiwayomiColors.Panel2),
        loading = { fallback() },
        error = { fallback() },
    )
}

fun formatDuration(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val diff = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
    val mins = diff / 60_000L
    val hours = mins / 60L
    val days = hours / 24L
    return when {
        mins < 1 -> "Just now"
        mins < 60 -> "${mins}m ago"
        hours < 24 -> "${hours}h ago"
        days < 30 -> "${days}d ago"
        else -> "${days / 30}mo ago"
    }
}
