package dev.herdr.android.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.ActiveSessionSummary
import dev.herdr.android.state.AuthPromptRequest
import dev.herdr.android.state.SessionConnectionState
import dev.herdr.core.transport.HostMetricsSnapshot
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.KnownHostPin

/**
 * Inline Terminal status/restore overlay for Connecting, Reconnecting countdown, and Disconnected states.
 */
@Composable
fun TerminalRestoreOverlay(
    hostName: String,
    state: SessionConnectionState,
    onReconnectNow: () -> Unit,
    onEditHost: () -> Unit,
    onCloseSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    when (state) {
        is SessionConnectionState.Connecting, is SessionConnectionState.Authenticating -> {
            val detail = when (state) {
                is SessionConnectionState.Connecting -> state.stage
                is SessionConnectionState.Authenticating -> state.reason
            }
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(palette.terminalBg.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center,
            ) {
                InsetCard(
                    modifier = Modifier.padding(24.dp).fillMaxWidth(),
                    borderColor = palette.accent.copy(alpha = 0.35f),
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(30.dp),
                            strokeWidth = 2.6.dp,
                            color = palette.accent,
                        )
                        Text(hostName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(detail, fontSize = 12.5.sp, color = palette.mutedFg)
                        TextButton(onClick = onCloseSession) {
                            Text("Cancel", color = palette.mutedFg, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        is SessionConnectionState.Reconnecting -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(14.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    onClick = onReconnectNow,
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, StatusColors.Working.copy(alpha = 0.6f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = StatusColors.Working,
                            )
                            Column {
                                Text(
                                    text = "Tap to reconnect now · ${state.countdownSec}s",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.fg,
                                )
                                Text(
                                    text = state.lastError,
                                    fontSize = 11.sp,
                                    color = palette.mutedFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        TextButton(onClick = onCloseSession) {
                            Text("Close", fontSize = 12.sp, color = StatusColors.Blocked)
                        }
                    }
                }
            }
        }

        is SessionConnectionState.Disconnected -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(palette.terminalBg.copy(alpha = 0.86f)),
                contentAlignment = Alignment.Center,
            ) {
                InsetCard(
                    modifier = Modifier.padding(24.dp).fillMaxWidth(),
                    borderColor = StatusColors.Blocked.copy(alpha = 0.45f),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(StatusColors.Blocked.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HcIcons.Server, null, tint = StatusColors.Blocked, modifier = Modifier.size(18.dp))
                            }
                            Column {
                                Text("Disconnected from $hostName", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(state.message, fontSize = 12.sp, color = StatusColors.Blocked)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onReconnectNow,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(HcIcons.Refresh, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reconnect")
                            }
                            OutlinedButton(
                                onClick = onEditHost,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) { Text("Edit Host") }
                        }
                        TextButton(
                            onClick = onCloseSession,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) { Text("Close Session", color = palette.mutedFg, fontSize = 12.5.sp) }
                    }
                }
            }
        }

        else -> Unit
    }
}

/**
 * Interactive Authentication & TOFU Host Key Verification Overlay.
 */
@Composable
fun SessionAuthenticationOverlay(
    request: AuthPromptRequest,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f)),
        contentAlignment = Alignment.Center,
    ) {
        InsetCard(
            modifier = Modifier.padding(22.dp).fillMaxWidth(),
            borderColor = if (request is AuthPromptRequest.HostKeyVerification) StatusColors.Blocked.copy(alpha = 0.6f) else palette.accent.copy(alpha = 0.45f),
        ) {
            when (request) {
                is AuthPromptRequest.Password -> {
                    var pwd by remember(request) { mutableStateOf("") }
                    var save by remember(request) { mutableStateOf(false) }
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HcIcons.Lock, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                            Column {
                                Text("Password Required", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text("${request.username}@${request.hostName}", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                            }
                        }
                        OutlinedTextField(
                            value = pwd,
                            onValueChange = { pwd = it },
                            label = { Text("SSH Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (request.allowSave) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { save = !save },
                            ) {
                                Checkbox(checked = save, onCheckedChange = { save = it })
                                Text("Save encrypted in Android Keystore vault", fontSize = 12.sp, color = palette.fg)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { request.onSubmit(null, false) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Cancel") }
                            Button(
                                onClick = { request.onSubmit(pwd, save) },
                                enabled = pwd.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                            ) { Text("Sign In") }
                        }
                    }
                }

                is AuthPromptRequest.KeyPassphrase -> {
                    var pass by remember(request) { mutableStateOf("") }
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HcIcons.Key, null, tint = palette.minimizeYellow, modifier = Modifier.size(20.dp))
                            Column {
                                Text("Unlock SSH Key", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text("${request.keyName} · ${request.hostName}", fontSize = 12.sp, color = palette.mutedFg)
                            }
                        }
                        OutlinedTextField(
                            value = pass,
                            onValueChange = { pass = it },
                            label = { Text("Key Passphrase") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { request.onSubmit(null) }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                            Button(onClick = { request.onSubmit(pass) }, enabled = pass.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Unlock") }
                        }
                    }
                }

                is AuthPromptRequest.KeyboardInteractive -> {
                    var answer by remember(request) { mutableStateOf("") }
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Verification Challenge · ${request.hostName}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(request.prompt, fontSize = 13.sp, color = palette.mutedFg)
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it },
                            label = { Text("Response / OTP Code") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { request.onSubmit(null) }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                            Button(onClick = { request.onSubmit(answer) }, modifier = Modifier.weight(1f)) { Text("Continue") }
                        }
                    }
                }

                is AuthPromptRequest.HostKeyVerification -> {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HcIcons.Shield, null, tint = StatusColors.Blocked, modifier = Modifier.size(22.dp))
                            Column {
                                Text(
                                    text = if (request.existingPin != null) "Host Key Changed!" else "Verify Host Key",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusColors.Blocked,
                                )
                                Text(request.hostPort, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                            }
                        }
                        Text(
                            text = if (request.existingPin != null) {
                                "WARNING: The SSH host key for ${request.hostName} does not match the previously pinned fingerprint. This can happen after a server reinstall or indicate a man-in-the-middle attack."
                            } else {
                                "Confirm the server fingerprint before signing in:"
                            },
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = palette.fg,
                        )
                        request.existingPin?.let { old ->
                            Surface(shape = RoundedCornerShape(9.dp), color = palette.appBg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("PREVIOUSLY PINNED", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = palette.mutedFg)
                                    Text(old.fingerprintSha256, fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                                }
                            }
                        }
                        Surface(shape = RoundedCornerShape(9.dp), color = StatusColors.Blocked.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("NEW SERVER FINGERPRINT (${request.algorithm})", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = StatusColors.Blocked)
                                Text(request.newFingerprintSha256, fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { request.onDecision(false, false) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.appBg, contentColor = palette.fg),
                            ) { Text("Reject") }
                            Button(
                                onClick = { request.onDecision(true, true) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Blocked, contentColor = Color.White),
                            ) { Text("Trust & Pin") }
                        }
                    }
                }

                is AuthPromptRequest.TailscaleCheck -> {
                    val context = LocalContext.current
                    val clipboard = LocalClipboardManager.current
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HcIcons.Shield, null, tint = Color(0xFF0EA5E9), modifier = Modifier.size(22.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Tailscale SSH Check", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(request.hostName, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                            }
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF0EA5E9))
                        }
                        Text(
                            text = "This Tailscale SSH server requires an additional authentication check before opening your session.",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = palette.fg,
                        )
                        if (request.checkUrl != null) {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = palette.appBg,
                                border = BorderStroke(0.8.dp, palette.border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = request.checkUrl,
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = Color(0xFF0EA5E9),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        } else if (request.message.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = palette.appBg,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = request.message,
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = palette.mutedFg,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                        if (request.checkUrl != null) {
                            Button(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(request.checkUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(HcIcons.Globe, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Authorize in Browser", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (request.checkUrl != null) {
                                OutlinedButton(
                                    onClick = { clipboard.setText(AnnotatedString(request.checkUrl)) },
                                    modifier = Modifier.weight(1f),
                                ) { Text("Copy URL") }
                            }
                            OutlinedButton(
                                onClick = request.onCancel,
                                modifier = Modifier.weight(1f),
                            ) { Text("Cancel") }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Session Switcher & Connection Details bottom sheet (opened from Terminal top center pill).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailsSheet(
    activeSessionKey: String?,
    sessions: List<ActiveSessionSummary>,
    activeHost: HostProfile?,
    knownPin: KnownHostPin?,
    onSwitchSession: (String) -> Unit,
    onReconnect: () -> Unit,
    onOpenMetrics: () -> Unit,
    onOpenMultiplexers: () -> Unit,
    onEditHost: () -> Unit,
    onCloseSession: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val current = sessions.firstOrNull { it.sessionKey == activeSessionKey }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (current != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.forHostIcon(current.hostIcon), null, tint = palette.accent, modifier = Modifier.size(19.dp))
                        }
                        Column {
                            Text(current.hostName, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                            Text(current.targetLabel, fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                        }
                    }
                    CompactBadge(
                        label = current.resolvedTransport.badge.uppercase(),
                        tint = if (current.isConnected) palette.sidebarGreen else StatusColors.Blocked,
                    )
                }

                // Connection Details metadata card
                InsetCard {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DetailMetaRow("Status", when (val st = current.connectionState) {
                            is SessionConnectionState.Connected -> st.detail
                            is SessionConnectionState.Connecting -> st.stage
                            is SessionConnectionState.Reconnecting -> "Reconnecting (${st.countdownSec}s)"
                            is SessionConnectionState.Disconnected -> st.message
                            else -> "Idle"
                        })
                        current.rttMs?.let { DetailMetaRow("Round-Trip", "${it}ms") }
                        current.multiplexerKind?.let { DetailMetaRow("Multiplexer", "$it (${current.multiplexerLabel ?: "default"})") }
                        knownPin?.let { DetailMetaRow("Host Key", it.fingerprintSha256.take(28) + "…") }
                    }
                }

                // Quick actions
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onOpenMetrics, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Icon(HcIcons.Activity, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Metrics", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onOpenMultiplexers, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Icon(HcIcons.Layers, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Sessions", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onReconnect, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Icon(HcIcons.Refresh, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Retry", fontSize = 12.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (activeHost != null) {
                        OutlinedButton(onClick = onEditHost, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                            Text("Edit Connection", fontSize = 12.5.sp)
                        }
                    }
                    Button(
                        onClick = { onCloseSession(current.sessionKey) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Blocked.copy(alpha = 0.16f), contentColor = StatusColors.Blocked),
                    ) { Text("Disconnect", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }
                }
            }

            if (sessions.size > 1) {
                SectionLabel("Switch Active Session (${sessions.size})")
                InsetCard {
                    sessions.forEachIndexed { idx, s ->
                        val isCur = s.sessionKey == activeSessionKey
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSwitchSession(s.sessionKey) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(8.dp).clip(CircleShape)
                                        .background(if (s.isConnected) StatusColors.Done else StatusColors.Blocked)
                                )
                                Column {
                                    Text(s.hostName, fontSize = 13.sp, fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium, color = palette.fg)
                                    Text(s.terminalTitle, fontSize = 11.sp, color = palette.mutedFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (isCur) {
                                CompactBadge("ACTIVE", palette.accent)
                            } else {
                                TextButton(onClick = { onSwitchSession(s.sessionKey) }) { Text("Switch", fontSize = 12.sp) }
                            }
                        }
                        if (idx < sessions.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String) {
    val palette = LocalHcPalette.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = palette.mutedFg)
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = JetBrainsMonoFamily,
            color = palette.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Live Host Metrics Sheet (CPU, Load, RAM, Disk, OS, Uptime queried over SSH).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostMetricsSheet(
    metrics: HostMetricsSnapshot?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Host Metrics", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                TextButton(onClick = onRefresh) { Text("Refresh", fontSize = 12.5.sp) }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                }
            } else if (metrics == null) {
                Text("Connect an SSH or Herdr host to inspect live system metrics.", fontSize = 13.sp, color = palette.mutedFg)
            } else {
                InsetCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(metrics.hostname, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                        Text(metrics.osInfo, fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                        Text("Uptime: ${metrics.uptime}", fontSize = 12.sp, color = palette.fg)
                    }
                }

                // CPU & Load
                InsetCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("CPU (${metrics.cpuCores} cores)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            Text("Load ${metrics.loadAvg}", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.accent)
                        }
                    }
                }

                // Memory
                val memFrac = if (metrics.memTotalMb > 0) (metrics.memUsedMb.toFloat() / metrics.memTotalMb.toFloat()).coerceIn(0f, 1f) else 0f
                InsetCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Memory", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            Text(
                                text = if (metrics.memTotalMb > 0) "${metrics.memUsedMb} / ${metrics.memTotalMb} MB" else "—",
                                fontSize = 12.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { memFrac },
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                            color = palette.previewBlue,
                            trackColor = palette.border,
                        )
                    }
                }

                // Disk
                InsetCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Disk (/)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            Text("${metrics.diskUsedPercent}% · ${metrics.diskSummary}", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                        }
                        LinearProgressIndicator(
                            progress = { (metrics.diskUsedPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                            color = if (metrics.diskUsedPercent >= 85) StatusColors.Blocked else StatusColors.Done,
                            trackColor = palette.border,
                        )
                    }
                }
            }
        }
    }
}
