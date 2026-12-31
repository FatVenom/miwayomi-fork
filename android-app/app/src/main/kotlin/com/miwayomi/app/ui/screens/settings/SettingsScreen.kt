package com.miwayomi.app.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.annotation.ExperimentalCoilApi
import com.miwayomi.app.data.model.UpdateInfoDto
import com.miwayomi.app.data.storage.ReaderMode
import com.miwayomi.app.ui.ConnectionState
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onOpenExtensions: () -> Unit = {},
) {
    val prefs by viewModel.prefs.collectAsState()
    val conn by viewModel.connectionState.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var updateInfo by remember { mutableStateOf<UpdateInfoDto?>(null) }
    var cacheSizeLabel by remember { mutableStateOf("…") }
    var showChangePass by remember { mutableStateOf(false) }

    fun refreshCacheSize() {
        val bytes = viewModel.container.imageLoader.diskCache?.size ?: 0L
        cacheSizeLabel = if (bytes > 0L) "%.1f MB".format(bytes / (1024.0 * 1024.0)) else "Empty"
    }

    LaunchedEffect(Unit) {
        runCatching { viewModel.api.updateInfo() }.onSuccess { updateInfo = it }
        refreshCacheSize()
    }

    val ready = conn as? ConnectionState.Ready

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MiwayomiColors.Bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MiwayomiColors.Panel),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, tint = MiwayomiColors.AccentHi)
                        Text("  Server", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(ready?.serverUrl ?: prefs.serverUrl, style = MaterialTheme.typography.bodyLarge)
                    if (ready?.authStatus?.username != null) {
                        Text("Signed in as ${ready.authStatus.username}", style = MaterialTheme.typography.bodyMedium)
                    } else if (ready?.authStatus?.enabled == false) {
                        Text("Authentication disabled on server", style = MaterialTheme.typography.bodyMedium)
                    }
                    updateInfo?.let { info ->
                        Text(
                            text = buildString {
                                append("Server v${info.currentVersion.ifBlank { "unknown" }}")
                                if (info.available && !info.latestVersion.isNullOrBlank()) {
                                    append(" · Update ")
                                    append(if (info.downloaded) "ready: " else "available: ")
                                    append("v${info.latestVersion}")
                                }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (info.available) MiwayomiColors.AccentHi else MiwayomiColors.Muted,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.switchServer() }) {
                            Text("Switch Server", color = MiwayomiColors.Text)
                        }
                        if (ready?.authStatus?.enabled == true && !ready.authStatus.lockedByEnv) {
                            OutlinedButton(onClick = { showChangePass = true }) {
                                Icon(Icons.Rounded.Lock, contentDescription = null)
                                Text("  Password", color = MiwayomiColors.Text)
                            }
                        }
                    }
                    if (ready?.authStatus?.enabled == true) {
                        OutlinedButton(
                            onClick = { viewModel.signOut() },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MiwayomiColors.Danger),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                            Text("  Sign Out")
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MiwayomiColors.Panel),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenExtensions),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Extension, contentDescription = null, tint = MiwayomiColors.AccentHi)
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Extensions & Repositories", style = MaterialTheme.typography.titleMedium)
                        Text("Install, uninstall, toggle visibility, and configure sources", style = MaterialTheme.typography.labelMedium)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MiwayomiColors.Muted)
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MiwayomiColors.Panel),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null, tint = MiwayomiColors.AccentHi)
                        Text("  Manga Reader", style = MaterialTheme.typography.titleMedium)
                    }
                    ReaderMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { viewModel.sessionStore.setReaderMode(mode) } }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = prefs.readerMode == mode,
                                onClick = { scope.launch { viewModel.sessionStore.setReaderMode(mode) } },
                                colors = RadioButtonDefaults.colors(selectedColor = MiwayomiColors.Accent),
                            )
                            Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MiwayomiColors.Panel),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = MiwayomiColors.AccentHi)
                        Text("  Anime Player", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-play next episode", style = MaterialTheme.typography.bodyLarge)
                            Text("Automatically advances when an episode ends", style = MaterialTheme.typography.labelMedium)
                        }
                        Switch(
                            checked = prefs.autoPlayNext,
                            onCheckedChange = { scope.launch { viewModel.sessionStore.setAutoPlayNext(it) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = MiwayomiColors.Accent),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Prefer highest quality", style = MaterialTheme.typography.bodyLarge)
                            Text("Pick the highest-resolution stream when multiple exist", style = MaterialTheme.typography.labelMedium)
                        }
                        Switch(
                            checked = prefs.preferHighestQuality,
                            onCheckedChange = { scope.launch { viewModel.sessionStore.setPreferHighestQuality(it) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = MiwayomiColors.Accent),
                        )
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MiwayomiColors.Panel),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MiwayomiColors.Border.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.container.imageLoader.memoryCache?.clear()
                            viewModel.container.imageLoader.diskCache?.clear()
                            refreshCacheSize()
                            Toast.makeText(context, "Image cache cleared", Toast.LENGTH_SHORT).show()
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = MiwayomiColors.Muted)
                        Text("  Clear image cache", style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(cacheSizeLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        item {
            Text(
                "miwayomi Android Client v1.1.0",
                style = MaterialTheme.typography.labelMedium,
                color = MiwayomiColors.Muted,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            )
        }
    }

    if (showChangePass) {
        var cur by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangePass = false },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Change Password", color = MiwayomiColors.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cur,
                        onValueChange = { cur = it },
                        label = { Text("Current password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = next,
                        onValueChange = { next = it },
                        label = { Text("New password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    err?.let { Text(it, color = MiwayomiColors.Danger, style = MaterialTheme.typography.labelMedium) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            runCatching { viewModel.api.changePassword(cur, next) }
                                .onSuccess { res ->
                                    if (res.ok) {
                                        showChangePass = false
                                        Toast.makeText(context, "Password updated", Toast.LENGTH_SHORT).show()
                                    } else {
                                        err = res.error ?: "Update failed"
                                    }
                                }
                                .onFailure { err = it.message ?: "Update failed" }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                ) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePass = false }) { Text("Cancel", color = MiwayomiColors.Muted) }
            },
        )
    }
}
