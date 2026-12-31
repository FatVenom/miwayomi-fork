package com.miwayomi.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miwayomi.app.data.model.SourcePrefDto
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

@Composable
fun SourcePrefsDialog(
    viewModel: MainViewModel,
    sourceId: String,
    sourceName: String,
    onDismiss: () -> Unit,
    onSaved: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var prefs by remember { mutableStateOf<List<SourcePrefDto>>(emptyList()) }
    var configurable by remember { mutableStateOf(true) }
    val draft = remember { mutableStateMapOf<String, String>() }
    var editingListPref by remember { mutableStateOf<SourcePrefDto?>(null) }

    LaunchedEffect(sourceId) {
        loading = true
        error = null
        runCatching { viewModel.api.sourcePrefs(sourceId) }
            .onSuccess { res ->
                configurable = res.configurable
                error = res.error
                prefs = res.prefs
                draft.clear()
                res.prefs.forEach { p ->
                    val k = p.key
                    if (!k.isNullOrBlank()) {
                        draft[k] = p.value.orEmpty()
                    }
                }
            }
            .onFailure { error = it.message ?: "Failed to load source settings" }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MiwayomiColors.Panel,
        title = {
            Column {
                Text(sourceName, color = MiwayomiColors.Text, style = MaterialTheme.typography.titleLarge)
                Text("Source Settings", color = MiwayomiColors.Muted, style = MaterialTheme.typography.labelMedium)
            }
        },
        text = {
            when {
                loading -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = MiwayomiColors.Accent)
                }
                !configurable -> Text(
                    "This source has no configurable settings.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                error != null && prefs.isEmpty() -> Text(
                    error!!,
                    color = MiwayomiColors.Danger,
                    style = MaterialTheme.typography.bodyMedium,
                )
                prefs.isEmpty() -> Text(
                    "No preferences exposed by this source.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(prefs.filter { !it.key.isNullOrBlank() }, key = { it.key!! }) { pref ->
                        val key = pref.key!!
                        val current = draft[key].orEmpty()
                        val title = pref.title?.takeIf { it.isNotBlank() } ?: key
                        when (pref.type) {
                            "switch" -> Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MiwayomiColors.Panel2)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.bodyLarge)
                                    pref.summary?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = current.equals("true", ignoreCase = true),
                                    onCheckedChange = { draft[key] = it.toString() },
                                    colors = SwitchDefaults.colors(checkedTrackColor = MiwayomiColors.Accent),
                                )
                            }
                            "list" -> {
                                val values = pref.values.orEmpty()
                                val labels = pref.labels.orEmpty()
                                val selectedLabel = values.indexOf(current).let { idx ->
                                    if (idx in labels.indices) labels[idx] else current.ifBlank { "Default" }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MiwayomiColors.Panel2)
                                        .clickable { editingListPref = pref }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Text(title, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        selectedLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MiwayomiColors.AccentHi,
                                    )
                                }
                            }
                            "text" -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MiwayomiColors.Panel2)
                                    .padding(10.dp),
                            ) {
                                Text(title, style = MaterialTheme.typography.bodyLarge)
                                OutlinedTextField(
                                    value = current,
                                    onValueChange = { draft[key] = it },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                )
                            }
                            else -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MiwayomiColors.Panel2)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(title, style = MaterialTheme.typography.bodyLarge)
                                Text(current.ifBlank { "(unsupported type: ${pref.type})" }, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (configurable && prefs.isNotEmpty()) {
                Button(
                    enabled = !saving,
                    onClick = {
                        scope.launch {
                            saving = true
                            val payload = buildMap<String, JsonPrimitive> {
                                prefs.forEach { p ->
                                    val k = p.key ?: return@forEach
                                    val v = draft[k] ?: return@forEach
                                    if (p.type == "switch") {
                                        put(k, JsonPrimitive(v.equals("true", ignoreCase = true)))
                                    } else {
                                        put(k, JsonPrimitive(v))
                                    }
                                }
                            }
                            runCatching { viewModel.api.saveSourcePrefs(sourceId, payload) }
                                .onSuccess {
                                    onSaved?.invoke()
                                    onDismiss()
                                }
                                .onFailure { error = it.message ?: "Save failed" }
                            saving = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                ) {
                    Text(if (saving) "Saving…" else "Save", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                ) { Text("OK") }
            }
        },
        dismissButton = {
            if (configurable && prefs.isNotEmpty()) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = MiwayomiColors.Muted)
                }
            }
        },
    )

    editingListPref?.let { pref ->
        val key = pref.key ?: return@let
        val values = pref.values.orEmpty()
        val labels = pref.labels.orEmpty()
        val current = draft[key].orEmpty()
        AlertDialog(
            onDismissRequest = { editingListPref = null },
            containerColor = MiwayomiColors.Panel,
            title = { Text(pref.title ?: key, color = MiwayomiColors.Text) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(values.indices.toList()) { idx ->
                        val v = values[idx]
                        val lbl = labels.getOrElse(idx) { v }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    draft[key] = v
                                    editingListPref = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = v == current,
                                onClick = {
                                    draft[key] = v
                                    editingListPref = null
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = MiwayomiColors.Accent),
                            )
                            Text(lbl, color = MiwayomiColors.Text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingListPref = null }) {
                    Text("Close", color = MiwayomiColors.Muted)
                }
            },
        )
    }
}
