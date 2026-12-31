package com.miwayomi.app.ui.screens.connect

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.miwayomi.app.R
import com.miwayomi.app.data.model.AuthStatusDto
import com.miwayomi.app.data.model.HealthDto
import com.miwayomi.app.data.storage.SessionStore
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.launch

@Composable
fun ConnectScreen(
    viewModel: MainViewModel,
) {
    val prefs by viewModel.prefs.collectAsState()
    val scope = rememberCoroutineScope()

    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    var checkedUrl by remember { mutableStateOf<String?>(null) }
    var health by remember { mutableStateOf<HealthDto?>(null) }
    var authStatus by remember { mutableStateOf<AuthStatusDto?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(prefs.serverUrl, prefs.username) {
        if (serverUrl.isBlank() && prefs.serverUrl.isNotBlank()) serverUrl = prefs.serverUrl
        if (username.isBlank() && prefs.username.isNotBlank()) username = prefs.username
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MiwayomiColors.Accent,
        unfocusedBorderColor = MiwayomiColors.Border,
        focusedTextColor = MiwayomiColors.Text,
        unfocusedTextColor = MiwayomiColors.Text,
        focusedLabelColor = MiwayomiColors.AccentHi,
        unfocusedLabelColor = MiwayomiColors.Muted,
        cursorColor = MiwayomiColors.Accent,
    )

    fun probeServer() {
        val normalized = SessionStore.normalizeServerUrl(serverUrl)
        if (normalized.isBlank()) {
            error = "Enter your miwayomi server URL (e.g. http://192.168.1.10:4567)"
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                viewModel.api.setServerUrl(normalized)
                val h = viewModel.api.health(normalized)
                val st = viewModel.api.authStatus(normalized)
                health = h
                authStatus = st
                checkedUrl = normalized
                if (!st.enabled || st.authenticated) {
                    viewModel.onConnected(normalized, st, h)
                }
            } catch (e: Exception) {
                health = null
                authStatus = null
                checkedUrl = null
                error = "Could not connect: ${e.message ?: "unknown error"}"
            } finally {
                busy = false
            }
        }
    }

    fun submitAuth() {
        val target = checkedUrl ?: SessionStore.normalizeServerUrl(serverUrl)
        val st = authStatus ?: return
        if (username.isBlank() || password.isBlank()) {
            error = "Enter username and password"
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                val res = if (st.configured) {
                    viewModel.api.login(username.trim(), password, rememberMe = true, overrideBase = target)
                } else {
                    viewModel.api.setup(username.trim(), password, rememberMe = true, overrideBase = target)
                }
                if (!res.ok) {
                    error = res.error ?: "Authentication failed"
                    return@launch
                }
                val refreshed = viewModel.api.authStatus(target)
                viewModel.onConnected(target, refreshed, health)
            } catch (e: Exception) {
                error = e.message ?: "Sign in failed"
            } finally {
                busy = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MiwayomiColors.Bg)
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_miwayomi_logo),
                contentDescription = "miwayomi logo",
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(20.dp)),
            )
            Spacer(Modifier.height(14.dp))
            Text("miwayomi", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Connect to your self-hosted miwayomi server",
                style = MaterialTheme.typography.bodyMedium,
            )

            Spacer(Modifier.height(28.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = MiwayomiColors.Panel),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = {
                            serverUrl = it
                            if (checkedUrl != null) {
                                checkedUrl = null
                                authStatus = null
                                health = null
                            }
                        },
                        label = { Text("Server URL") },
                        placeholder = { Text("http://192.168.1.10:4567", color = MiwayomiColors.Muted) },
                        leadingIcon = { Icon(Icons.Rounded.Dns, contentDescription = null, tint = MiwayomiColors.AccentHi) },
                        singleLine = true,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { probeServer() }),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (health != null && checkedUrl != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiwayomiColors.Panel2)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MiwayomiColors.Success,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Online · ${health!!.animeSources} anime, ${health!!.mangaSources} manga sources",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MiwayomiColors.Text,
                            )
                        }
                    }

                    val st = authStatus
                    if (st != null && st.enabled && !st.authenticated) {
                        Text(
                            text = if (st.configured) "Sign in to your account" else "First-run setup: create an admin account",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username") },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, tint = MiwayomiColors.Muted) },
                            singleLine = true,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = MiwayomiColors.Muted) },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle password",
                                        tint = MiwayomiColors.Muted,
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submitAuth() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (!error.isNullOrBlank()) {
                        Text(
                            text = error!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MiwayomiColors.Danger,
                        )
                    }

                    if (st != null && st.enabled && !st.authenticated) {
                        Button(
                            onClick = { submitAuth() },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(color = Color(0xFF140900), strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            } else {
                                Text(
                                    if (st.configured) "Sign In" else "Create Account & Continue",
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                checkedUrl = null
                                authStatus = null
                                health = null
                                error = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Change Server", color = MiwayomiColors.Muted)
                        }
                    } else {
                        Button(
                            onClick = { probeServer() },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(color = Color(0xFF140900), strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            } else {
                                Text("Connect", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "Tip: Use your PC's LAN IP (e.g. http://192.168.1.10:4567) or Tailscale/VPS address. On Android emulator, use http://10.0.2.2:4567.",
                style = MaterialTheme.typography.labelMedium,
                color = MiwayomiColors.Muted,
            )
        }
    }
}
