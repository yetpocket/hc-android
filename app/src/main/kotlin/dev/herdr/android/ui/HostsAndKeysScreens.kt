package dev.herdr.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.herdr.core.transport.AuthMethod
import dev.herdr.core.transport.DiscoveredSshServer
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.PivSmartCardManager
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TransportMode

/**
 * Multi-transport Hosts Manager (Herdr Core / Mosh / SSH / tmux / Eternal Terminal / Demo)
 * with Bonjour `_ssh._tcp.` LAN scanner, Camera QR scan, and URI quick-import.
 */
@Composable
fun HostsScreen(
    hosts: List<HostProfile>,
    sshKeys: List<SshKeyRecord>,
    bonjourServers: List<DiscoveredSshServer>,
    isScanningLan: Boolean,
    onConnect: (HostProfile) -> Unit,
    onSaveHost: (HostProfile) -> Unit,
    onDeleteHost: (String) -> Unit,
    onImportUri: (String) -> Boolean,
    onToggleLanScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        onImportUri(contents)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.appBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Quick discovery & add actions strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HostActionButton(
                    icon = HcIcons.Plus,
                    label = "Add",
                    tint = palette.accent,
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                ) { editingHost = HostProfile(name = "", host = "", username = "root") }

                HostActionButton(
                    icon = HcIcons.QrCode,
                    label = "Scan QR",
                    tint = palette.sidebarGreen,
                    modifier = Modifier.weight(1f),
                ) {
                    qrScanner.launch(
                        ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("Scan Herdr / SSH Host QR Code")
                            setBeepEnabled(false)
                            setOrientationLocked(false)
                        }
                    )
                }

                HostActionButton(
                    icon = HcIcons.Wifi,
                    label = if (isScanningLan) "Stop" else "LAN",
                    tint = palette.previewBlue,
                    emphasized = isScanningLan,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleLanScan,
                )

                HostActionButton(
                    icon = HcIcons.Clipboard,
                    label = "URI",
                    tint = palette.mutedFg,
                    modifier = Modifier.weight(1f),
                ) { showImportDialog = true }
            }
        }

        if (isScanningLan || bonjourServers.isNotEmpty()) {
            item {
                InsetCard(
                    borderColor = palette.previewBlue.copy(alpha = 0.45f),
                    containerColor = palette.previewBlue.copy(alpha = 0.08f),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(HcIcons.Wifi, null, tint = palette.previewBlue, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Bonjour LAN Discovery (${bonjourServers.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.previewBlue,
                            )
                        }
                        if (bonjourServers.isEmpty()) {
                            Text("Scanning local network for _ssh._tcp. servers…", fontSize = 11.5.sp, color = palette.mutedFg)
                        }
                        bonjourServers.forEach { srv ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${srv.serviceName} (${srv.hostAddress}:${srv.port})",
                                    fontSize = 12.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = palette.fg,
                                )
                                TextButton(onClick = {
                                    editingHost = HostProfile(
                                        name = srv.serviceName,
                                        host = srv.hostAddress,
                                        port = srv.port,
                                        username = "root",
                                        transport = TransportMode.HERDR_CORE,
                                    )
                                }) { Text("Use") }
                            }
                        }
                    }
                }
            }
        }

        item { SectionLabel("Saved Connections (${hosts.size})") }

        item {
            InsetCard {
                hosts.forEachIndexed { idx, host ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onConnect(host) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HcIcons.Server, null, tint = palette.accent, modifier = Modifier.size(17.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Text(
                                        text = host.name.ifBlank { host.host },
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = palette.fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    CompactBadge(label = host.transport.badge.uppercase(), tint = palette.accent)
                                }
                                Text(
                                    text = host.targetLabel,
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = palette.mutedFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (host.transport != TransportMode.DEMO_LOCAL) {
                                Surface(
                                    onClick = { editingHost = host },
                                    shape = RoundedCornerShape(8.dp),
                                    color = palette.appBg,
                                    border = BorderStroke(0.75.dp, palette.border),
                                ) {
                                    Text("Edit", fontSize = 11.sp, color = palette.fg, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                }
                                Surface(
                                    onClick = { onDeleteHost(host.id) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = StatusColors.Blocked.copy(alpha = 0.12f),
                                ) {
                                    Icon(
                                        HcIcons.Close, "Delete",
                                        tint = StatusColors.Blocked,
                                        modifier = Modifier.padding(6.dp).size(13.dp),
                                    )
                                }
                            }
                            Surface(
                                onClick = { onConnect(host) },
                                shape = RoundedCornerShape(8.dp),
                                color = palette.accent,
                            ) {
                                Text(
                                    text = "Open",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.onAccent,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                    if (idx < hosts.lastIndex) {
                        HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 58.dp))
                    }
                }
            }
        }
    }

    editingHost?.let { initial ->
        HostEditorDialog(
            initial = initial,
            allHosts = hosts.filter { it.transport != TransportMode.DEMO_LOCAL && it.id != initial.id },
            sshKeys = sshKeys,
            onDismiss = { editingHost = null },
            onSave = { onSaveHost(it); editingHost = null },
        )
    }

    if (showImportDialog) {
        var raw by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = palette.surface,
            title = { Text("Import Host from URI / QR", color = palette.fg) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Paste hc://pair?..., herdr://..., ssh://user@host:port, user@host, or JSON:",
                        fontSize = 12.sp,
                        color = palette.mutedFg,
                    )
                    OutlinedTextField(
                        value = raw,
                        onValueChange = { raw = it; error = null },
                        placeholder = { Text("hc://pair?host=10.0.0.7&user=dev&name=box") },
                        minLines = 2,
                    )
                    error?.let { Text(it, color = StatusColors.Blocked, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (onImportUri(raw)) showImportDialog = false
                    else error = "Could not parse host URI or JSON"
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HostActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (emphasized) tint.copy(alpha = 0.18f) else palette.surface,
        border = BorderStroke(0.85.dp, if (emphasized) tint.copy(alpha = 0.55f) else palette.border),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(17.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.fg, maxLines = 1)
        }
    }
}

@Composable
private fun HostEditorDialog(
    initial: HostProfile,
    allHosts: List<HostProfile>,
    sshKeys: List<SshKeyRecord>,
    onDismiss: () -> Unit,
    onSave: (HostProfile) -> Unit,
) {
    val palette = LocalHcPalette.current
    var name by remember { mutableStateOf(initial.name) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var username by remember { mutableStateOf(initial.username) }
    var transport by remember { mutableStateOf(initial.transport) }
    var auth by remember { mutableStateOf(initial.authMethod) }
    var password by remember { mutableStateOf(initial.password) }
    var keyId by remember { mutableStateOf(initial.keyId ?: sshKeys.firstOrNull()?.id) }
    var jumpHostId by remember { mutableStateOf(initial.jumpHostId) }
    var sessionName by remember { mutableStateOf(initial.herdrSession) }
    var tmuxSession by remember { mutableStateOf(initial.tmuxSession) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(if (initial.host.isBlank()) "Add Host" else "Edit Host", color = palette.fg) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host / IP") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = port, onValueChange = { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(0.6f))
                }

                Text("Transport", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        TransportMode.HERDR_CORE,
                        TransportMode.MOSH,
                        TransportMode.SSH_SHELL,
                        TransportMode.TMUX,
                        TransportMode.ETERNAL_TERMINAL,
                    ).forEach { mode ->
                        val selected = transport == mode
                        Surface(
                            onClick = { transport = mode },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                            border = BorderStroke(0.85.dp, if (selected) palette.accent else palette.border),
                        ) {
                            Text(mode.badge.uppercase(), fontSize = 11.sp, color = if (selected) palette.accent else palette.fg, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp))
                        }
                    }
                }

                if (transport == TransportMode.HERDR_CORE) {
                    OutlinedTextField(value = sessionName, onValueChange = { sessionName = it }, label = { Text("Herdr Session (optional)") }, singleLine = true)
                }
                if (transport == TransportMode.TMUX) {
                    OutlinedTextField(value = tmuxSession, onValueChange = { tmuxSession = it }, label = { Text("tmux Session Name") }, singleLine = true)
                }

                Text("Authentication", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AuthMethod.entries.forEach { method ->
                        val sel = auth == method
                        Surface(
                            onClick = { auth = method },
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                            border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                        ) {
                            Text(method.displayName, fontSize = 10.5.sp, color = if (sel) palette.accent else palette.fg, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                        }
                    }
                }

                if (auth == AuthMethod.PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (encrypted in vault)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                } else if (auth == AuthMethod.SSH_KEY && sshKeys.isNotEmpty()) {
                    Text("SSH Key", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        sshKeys.forEach { k ->
                            val sel = keyId == k.id
                            Surface(
                                onClick = { keyId = k.id },
                                shape = RoundedCornerShape(8.dp),
                                color = if (sel) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                                border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                            ) {
                                Text("${k.name} (${k.algorithm})", fontSize = 10.sp, color = palette.fg, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                            }
                        }
                    }
                }

                if (allHosts.isNotEmpty()) {
                    Text("Jump Host / ProxyJump", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            onClick = { jumpHostId = null },
                            shape = RoundedCornerShape(8.dp),
                            color = if (jumpHostId == null) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                            border = BorderStroke(0.8.dp, palette.border),
                        ) { Text("Direct", fontSize = 10.5.sp, color = palette.fg, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) }
                        allHosts.forEach { jh ->
                            Surface(
                                onClick = { jumpHostId = jh.id },
                                shape = RoundedCornerShape(8.dp),
                                color = if (jumpHostId == jh.id) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                                border = BorderStroke(0.8.dp, palette.border),
                            ) { Text(jh.name.ifBlank { jh.host }, fontSize = 10.5.sp, color = palette.fg, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = host.isNotBlank(),
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.ifBlank { host },
                            host = host.trim(),
                            port = port.toIntOrNull() ?: 22,
                            username = username.ifBlank { "root" }.trim(),
                            transport = transport,
                            authMethod = auth,
                            password = password,
                            keyId = keyId,
                            jumpHostId = jumpHostId,
                            herdrSession = sessionName.trim(),
                            tmuxSession = tmuxSession.trim(),
                        )
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Hardware-backed SSH Key Vault, NFC YubiKey PIV Smart Card Reader & TOFU Known Host Pins.
 */
@Composable
fun SshKeysScreen(
    keys: List<SshKeyRecord>,
    knownHosts: List<KnownHostPin>,
    pivAwaitingTap: Boolean = false,
    lastPivCard: PivSmartCardManager.PivCardInfo? = null,
    onTogglePivTap: (Boolean) -> Unit = {},
    onGenerateKey: (name: String, algorithm: String) -> Unit,
    onImportKey: (name: String, privPem: String, pubLine: String) -> Unit,
    onDeleteKey: (String) -> Unit,
    onRemoveKnownHost: (String) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current
    var showImport by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.appBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HostActionButton(
                    icon = HcIcons.Key,
                    label = "+ Ed25519 Key",
                    tint = palette.accent,
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                ) { onGenerateKey("hc-ed25519-${keys.size + 1}", "ED25519") }

                HostActionButton(
                    icon = HcIcons.Clipboard,
                    label = "Import Key",
                    tint = palette.mutedFg,
                    modifier = Modifier.weight(1f),
                ) { showImport = true }
            }
        }

        // NFC YubiKey PIV Hardware Smart Card Section
        item {
            SectionLabel("Hardware Security Key")
        }
        item {
            InsetCard(
                borderColor = palette.accent.copy(alpha = 0.4f),
                containerColor = palette.accent.copy(alpha = 0.08f),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HcIcons.Lock, null, tint = palette.accent, modifier = Modifier.size(17.dp))
                            }
                            Column {
                                Text("NFC YubiKey PIV", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(
                                    text = if (pivAwaitingTap) "Hold card against NFC antenna…" else "ISO-7816 APDU slot 9A certificate",
                                    fontSize = 11.5.sp,
                                    color = palette.mutedFg,
                                )
                            }
                        }
                        OutlinedButton(onClick = { onTogglePivTap(!pivAwaitingTap) }) {
                            Text(if (pivAwaitingTap) "Cancel" else "Scan NFC", fontSize = 11.5.sp)
                        }
                    }
                    lastPivCard?.let { card ->
                        Text("${card.slot.label} · ${card.algorithm}", fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                        Text(card.fingerprintSha256, fontSize = 10.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(card.openSshPublicKey))
                            onToast("Copied PIV OpenSSH public key")
                        }) { Text("Copy PIV Public Key", fontSize = 11.5.sp) }
                    }
                }
            }
        }

        item { SectionLabel("Encrypted Vault Keys (${keys.size})") }

        if (keys.isEmpty()) {
            item {
                InsetCard {
                    Text(
                        text = "No SSH keys stored yet. Generate a hardware-encrypted Ed25519 keypair or import an existing OpenSSH key.",
                        fontSize = 12.5.sp,
                        color = palette.mutedFg,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            item {
                InsetCard {
                    keys.forEachIndexed { idx, key ->
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(key.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.fg)
                                    CompactBadge(key.algorithm, palette.accent)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(key.publicKeyOpenSsh))
                                            onToast("Copied public key")
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.appBg,
                                        border = BorderStroke(0.75.dp, palette.border),
                                    ) {
                                        Text("Copy Pub", fontSize = 11.sp, color = palette.accent, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                    }
                                    Surface(
                                        onClick = { onDeleteKey(key.id) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = StatusColors.Blocked.copy(alpha = 0.12f),
                                    ) {
                                        Icon(HcIcons.Close, "Delete", tint = StatusColors.Blocked, modifier = Modifier.padding(5.dp).size(13.dp))
                                    }
                                }
                            }
                            Text(
                                text = key.fingerprintSha256,
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (idx < keys.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }

        if (knownHosts.isNotEmpty()) {
            item { SectionLabel("Pinned Known Hosts (TOFU · ${knownHosts.size})") }
            item {
                InsetCard {
                    knownHosts.forEachIndexed { idx, pin ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pin.hostPort} (${pin.algorithm})", fontSize = 12.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                                Text(pin.fingerprintSha256, fontSize = 10.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { onRemoveKnownHost(pin.hostPort) }) {
                                Text("Unpin", color = StatusColors.Blocked, fontSize = 11.5.sp)
                            }
                        }
                        if (idx < knownHosts.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }
    }

    if (showImport) {
        var name by remember { mutableStateOf("") }
        var priv by remember { mutableStateOf("") }
        var pub by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImport = false },
            containerColor = palette.surface,
            title = { Text("Import SSH Key", color = palette.fg) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Key Name") }, singleLine = true)
                    OutlinedTextField(value = priv, onValueChange = { priv = it }, label = { Text("Private Key PEM / OpenSSH") }, minLines = 3)
                    OutlinedTextField(value = pub, onValueChange = { pub = it }, label = { Text("Public Key (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = priv.isNotBlank(), onClick = {
                    onImportKey(name, priv, pub)
                    showImport = false
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("Cancel") } },
        )
    }
}
