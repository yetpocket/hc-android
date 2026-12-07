package dev.herdr.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.herdr.core.transport.PivSmartCardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.core.transport.AuthMethod
import dev.herdr.core.transport.DiscoveredSshServer
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TransportMode

/**
 * Multi-transport Hosts Manager (Herdr Core / SSH / tmux / Mosh / Eternal Terminal / Demo)
 * with Bonjour `_ssh._tcp.` LAN scanner and URI/QR quick-import.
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
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        onImportUri(contents)
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Hosts & Machines", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                OutlinedButton(onClick = onToggleLanScan) {
                    Text(if (isScanningLan) "Stop" else "LAN", fontSize = 11.sp)
                }
                OutlinedButton(onClick = {
                    qrScanner.launch(
                        ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("Scan Herdr / SSH Host QR Code")
                            setBeepEnabled(false)
                            setOrientationLocked(false)
                        }
                    )
                }) {
                    Text("Scan QR", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { showImportDialog = true }) {
                    Text("URI", fontSize = 11.sp)
                }
                Button(onClick = {
                    editingHost = HostProfile(name = "", host = "", username = "root")
                }) {
                    Text("+ Add", fontSize = 11.sp)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isScanningLan || bonjourServers.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Bonjour _ssh._tcp. LAN Discovery (${bonjourServers.size} found)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (bonjourServers.isEmpty()) {
                                Text("Scanning local network for SSH/Herdr servers…", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

            items(hosts, key = { it.id }) { host ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onConnect(host) }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(host.name.ifBlank { host.host }, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                ) {
                                    Text(
                                        text = host.transport.badge.uppercase(),
                                        fontSize = 9.sp,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = host.targetLabel,
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (host.transport != TransportMode.DEMO_LOCAL) {
                                TextButton(onClick = { editingHost = host }) { Text("Edit", fontSize = 11.sp) }
                                TextButton(onClick = { onDeleteHost(host.id) }) { Text("×", color = StatusColors.Blocked) }
                            }
                            Button(onClick = { onConnect(host) }) { Text("Connect", fontSize = 11.sp) }
                        }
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
            title = { Text("Import Host from URI / QR Payload") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Paste hc://pair?..., herdr://..., ssh://user@host:port, user@host, or JSON:",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun HostEditorDialog(
    initial: HostProfile,
    allHosts: List<HostProfile>,
    sshKeys: List<SshKeyRecord>,
    onDismiss: () -> Unit,
    onSave: (HostProfile) -> Unit,
) {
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
        title = { Text(if (initial.host.isBlank()) "Add Host" else "Edit Host") },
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

                Text("Transport", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        TransportMode.HERDR_CORE,
                        TransportMode.TMUX,
                        TransportMode.SSH_SHELL,
                        TransportMode.MOSH,
                        TransportMode.ETERNAL_TERMINAL,
                    ).forEach { mode ->
                        val selected = transport == mode
                        Surface(
                            onClick = { transport = mode },
                            shape = RoundedCornerShape(6.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        ) {
                            Text(mode.badge.uppercase(), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                        }
                    }
                }

                if (transport == TransportMode.HERDR_CORE) {
                    OutlinedTextField(value = sessionName, onValueChange = { sessionName = it }, label = { Text("Herdr Session (optional)") }, singleLine = true)
                }
                if (transport == TransportMode.TMUX) {
                    OutlinedTextField(value = tmuxSession, onValueChange = { tmuxSession = it }, label = { Text("tmux Session Name") }, singleLine = true)
                }

                Text("Authentication", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AuthMethod.entries.forEach { method ->
                        val sel = auth == method
                        Surface(
                            onClick = { auth = method },
                            shape = RoundedCornerShape(6.dp),
                            color = if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        ) {
                            Text(method.displayName, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp))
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
                    Text("SSH Key", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        sshKeys.forEach { k ->
                            val sel = keyId == k.id
                            Surface(
                                onClick = { keyId = k.id },
                                shape = RoundedCornerShape(6.dp),
                                color = if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                            ) {
                                Text("${k.name} (${k.algorithm})", fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                            }
                        }
                    }
                }

                if (allHosts.isNotEmpty()) {
                    Text("Jump Host / ProxyJump (optional)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            onClick = { jumpHostId = null },
                            shape = RoundedCornerShape(6.dp),
                            color = if (jumpHostId == null) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) { Text("Direct", fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) }
                        allHosts.forEach { jh ->
                            Surface(
                                onClick = { jumpHostId = jh.id },
                                shape = RoundedCornerShape(6.dp),
                                color = if (jumpHostId == jh.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            ) { Text(jh.name.ifBlank { jh.host }, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) }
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
 * Hardware-backed SSH Key & Known Hosts Manager.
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
    val clipboard = LocalClipboardManager.current
    var showImport by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("SSH Keys & Host Pins", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showImport = true }) { Text("Import", fontSize = 11.sp) }
                Button(onClick = { onGenerateKey("hc-ed25519-${keys.size + 1}", "ED25519") }) {
                    Text("+ Ed25519", fontSize = 11.sp)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // NFC YubiKey PIV Hardware Smart Card Section
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("NFC YubiKey PIV Smart Card", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = if (pivAwaitingTap) "Hold YubiKey / PIV card against NFC antenna…" else "Read hardware slot 9A certificate via ISO-7816 APDU",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(onClick = { onTogglePivTap(!pivAwaitingTap) }) {
                                Text(if (pivAwaitingTap) "Cancel" else "Scan NFC", fontSize = 11.sp)
                            }
                        }
                        lastPivCard?.let { card ->
                            Text("${card.slot.label} · ${card.algorithm}", fontSize = 11.sp, fontFamily = JetBrainsMonoFamily)
                            Text(card.fingerprintSha256, fontSize = 10.sp, fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(card.openSshPublicKey))
                                onToast("Copied PIV OpenSSH public key")
                            }) { Text("Copy PIV Public Key", fontSize = 11.sp) }
                        }
                    }
                }
            }

            if (keys.isEmpty()) {
                item {
                    Text(
                        text = "No SSH keys yet. Generate a hardware-encrypted Ed25519 keypair or import an existing OpenSSH key.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(keys, key = { it.id }) { key ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${key.name} · ${key.algorithm}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Row {
                                TextButton(onClick = {
                                    clipboard.setText(AnnotatedString(key.publicKeyOpenSsh))
                                    onToast("Copied public key")
                                }) { Text("Copy Pub", fontSize = 11.sp) }
                                TextButton(onClick = { onDeleteKey(key.id) }) { Text("×", color = StatusColors.Blocked) }
                            }
                        }
                        Text(
                            text = key.fingerprintSha256,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (knownHosts.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Pinned Known Hosts (TOFU)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                items(knownHosts, key = { it.hostPort }) { pin ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pin.hostPort} (${pin.algorithm})", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily)
                                Text(pin.fingerprintSha256, fontSize = 10.sp, fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { onRemoveKnownHost(pin.hostPort) }) { Text("Unpin", color = StatusColors.Blocked, fontSize = 11.sp) }
                        }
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
            title = { Text("Import SSH Key") },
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
