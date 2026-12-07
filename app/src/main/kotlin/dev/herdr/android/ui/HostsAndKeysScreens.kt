package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.ActiveSessionSummary
import dev.herdr.android.state.HostTestStatus
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.PivSmartCardManager
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TransportMode

/**
 * Real Hosts Manager mirroring `HostsScreen`:
 * - Clean empty state with `+ Add Host`
 * - Top action strip: Add Connection, Test All, Scan LAN
 * - Grouped into `Paired & Herdr Hosts` and `SSH-Only Hosts`
 * - Per-host live RTT test status, active session indicator, and Edit / Duplicate / Test / Delete menu
 */
@Composable
fun HostsScreen(
    hosts: List<HostProfile>,
    activeSessions: List<ActiveSessionSummary>,
    hostTestResults: Map<String, HostTestStatus>,
    onConnect: (HostProfile) -> Unit,
    onAddHost: () -> Unit,
    onEditHost: (HostProfile) -> Unit,
    onDuplicateHost: (HostProfile) -> Unit,
    onDeleteHost: (String) -> Unit,
    onTestHost: (HostProfile) -> Unit,
    onTestAllHosts: () -> Unit,
    onOpenLanScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var hostPendingDelete by remember { mutableStateOf<HostProfile?>(null) }

    val pairedHosts = remember(hosts) {
        hosts.filter { it.isPaired || it.transport == TransportMode.HERDR_CORE || it.transport == TransportMode.AUTO }
    }
    val sshOnlyHosts = remember(hosts) {
        hosts.filterNot { it.isPaired || it.transport == TransportMode.HERDR_CORE || it.transport == TransportMode.AUTO }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.appBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Quick action strip
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HostActionButton(
                    icon = HcIcons.Plus,
                    label = "Add Host",
                    tint = palette.accent,
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                    onClick = onAddHost,
                )
                HostActionButton(
                    icon = HcIcons.Activity,
                    label = "Test All",
                    tint = palette.sidebarGreen,
                    modifier = Modifier.weight(1f),
                    onClick = onTestAllHosts,
                )
                HostActionButton(
                    icon = HcIcons.Wifi,
                    label = "Scan LAN",
                    tint = palette.previewBlue,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenLanScan,
                )
            }
        }

        if (hosts.isEmpty()) {
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.Server, null, tint = palette.accent, modifier = Modifier.size(24.dp))
                        }
                        Text("No hosts yet", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                        Text(
                            "Pair a computer running Herdr with a QR code, or add any SSH / Mosh / tmux host manually.",
                            fontSize = 13.sp,
                            lineHeight = 18.5.sp,
                            color = palette.mutedFg,
                        )
                        Button(onClick = onAddHost, shape = RoundedCornerShape(12.dp)) {
                            Icon(HcIcons.Plus, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Host", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            if (pairedHosts.isNotEmpty()) {
                item { SectionLabel("Paired & Herdr Hosts (${pairedHosts.size})") }
                item {
                    InsetCard {
                        pairedHosts.forEachIndexed { idx, host ->
                            HostManagerRow(
                                host = host,
                                liveSessions = activeSessions.count { it.hostId == host.id },
                                testStatus = hostTestResults[host.id] ?: HostTestStatus.Idle,
                                onConnect = { onConnect(host) },
                                onTest = { onTestHost(host) },
                                onEdit = { onEditHost(host) },
                                onDuplicate = { onDuplicateHost(host) },
                                onDelete = { hostPendingDelete = host },
                            )
                            if (idx < pairedHosts.lastIndex) {
                                HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 56.dp))
                            }
                        }
                    }
                }
                item {
                    Text(
                        "Supports Herdr Core spaces, live coding agent status, git diff, SFTP, and automatic transport selection.",
                        fontSize = 11.5.sp,
                        color = palette.mutedFg,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            if (sshOnlyHosts.isNotEmpty()) {
                item { SectionLabel("SSH / Mosh / tmux Hosts (${sshOnlyHosts.size})") }
                item {
                    InsetCard {
                        sshOnlyHosts.forEachIndexed { idx, host ->
                            HostManagerRow(
                                host = host,
                                liveSessions = activeSessions.count { it.hostId == host.id },
                                testStatus = hostTestResults[host.id] ?: HostTestStatus.Idle,
                                onConnect = { onConnect(host) },
                                onTest = { onTestHost(host) },
                                onEdit = { onEditHost(host) },
                                onDuplicate = { onDuplicateHost(host) },
                                onDelete = { hostPendingDelete = host },
                            )
                            if (idx < sshOnlyHosts.lastIndex) {
                                HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 56.dp))
                            }
                        }
                    }
                }
                item {
                    Text(
                        "Direct terminal sessions with roaming Mosh UDP, tmux attach, SFTP file browser, and local port forwarding.",
                        fontSize = 11.5.sp,
                        color = palette.mutedFg,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }

    hostPendingDelete?.let { victim ->
        AlertDialog(
            onDismissRequest = { hostPendingDelete = null },
            containerColor = palette.surface,
            title = { Text("Delete ${victim.displayName}?", color = palette.fg) },
            text = { Text("Removes ${victim.targetLabel} and closes any open sessions for this host.", fontSize = 13.sp, color = palette.mutedFg) },
            confirmButton = {
                Button(
                    onClick = { hostPendingDelete = null; onDeleteHost(victim.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Blocked, contentColor = Color.White),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { hostPendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HostManagerRow(
    host: HostProfile,
    liveSessions: Int,
    testStatus: HostTestStatus,
    onConnect: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalHcPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onConnect)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(palette.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(HcIcons.forHostIcon(host.icon), null, tint = palette.accent, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = host.displayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CompactBadge(host.transport.badge.uppercase(), palette.accent)
                    if (liveSessions > 0) CompactBadge("LIVE", StatusColors.Done)
                }
                Text(
                    text = host.targetLabel,
                    fontSize = 11.5.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.mutedFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when (testStatus) {
                    HostTestStatus.Testing -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.6.dp, color = palette.accent)
                        Text("Testing reachability…", fontSize = 11.sp, color = palette.accent)
                    }
                    is HostTestStatus.Success -> {
                        val tools = buildList {
                            if (testStatus.capabilities.hasHerdr) add("herdr")
                            if (testStatus.capabilities.hasMosh) add("mosh")
                            if (testStatus.capabilities.hasTmux) add("tmux")
                            if (testStatus.capabilities.hasTailscaleSsh) add("tailscale-ssh")
                        }.joinToString(", ")
                        Text(
                            text = "OK · ${testStatus.rttMs}ms${if (tools.isNotEmpty()) " · $tools" else ""}",
                            fontSize = 11.sp,
                            color = StatusColors.Done,
                        )
                    }
                    is HostTestStatus.Failed -> Text(
                        text = "Failed: ${testStatus.message}",
                        fontSize = 11.sp,
                        color = StatusColors.Blocked,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HostTestStatus.Idle -> Unit
                }
            }
        }

        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(HcIcons.MoreVert, "Options", tint = palette.mutedFg, modifier = Modifier.size(17.dp))
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Connect") }, onClick = { menuOpen = false; onConnect() })
                DropdownMenuItem(text = { Text("Test Connection") }, onClick = { menuOpen = false; onTest() })
                DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onDuplicate() })
                DropdownMenuItem(text = { Text("Delete", color = StatusColors.Blocked) }, onClick = { menuOpen = false; onDelete() })
            }
        }
    }
}

@Composable
private fun HostActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (emphasized) tint.copy(alpha = 0.16f) else palette.surface,
        border = BorderStroke(0.85.dp, if (emphasized) tint.copy(alpha = 0.5f) else palette.border),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(17.dp))
            Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.fg, maxLines = 1)
        }
    }
}

/**
 * Hardware-backed SSH Key Vault, NFC YubiKey PIV Smart Card Reader & TOFU Known Host Pins.
 */
@Composable
fun SshKeysScreen(
    keys: List<SshKeyRecord>,
    hosts: List<HostProfile> = emptyList(),
    knownHosts: List<KnownHostPin>,
    pivAwaitingTap: Boolean = false,
    lastPivCard: PivSmartCardManager.PivCardInfo? = null,
    onTogglePivTap: (Boolean) -> Unit = {},
    onGenerateKey: (name: String, algorithm: String) -> Unit,
    onImportKey: (name: String, privPem: String, pubLine: String, hasPassphrase: Boolean) -> Unit,
    onDeleteKey: (String) -> Unit,
    onRemoveKnownHost: (String) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current
    var showGenerateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var keyPendingDelete by remember { mutableStateOf<SshKeyRecord?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.appBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HostActionButton(
                    icon = HcIcons.Key,
                    label = "Generate Key",
                    tint = palette.accent,
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                    onClick = { showGenerateDialog = true },
                )
                HostActionButton(
                    icon = HcIcons.Clipboard,
                    label = "Import PEM",
                    tint = palette.previewBlue,
                    modifier = Modifier.weight(1f),
                    onClick = { showImportDialog = true },
                )
            }
        }

        // NFC YubiKey PIV Hardware Security Key
        item { SectionLabel("Hardware Security Key") }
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
                                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(palette.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HcIcons.Lock, null, tint = palette.accent, modifier = Modifier.size(17.dp))
                            }
                            Column {
                                Text("NFC YubiKey PIV", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(
                                    text = if (pivAwaitingTap) "Hold security key to NFC antenna…" else "ISO-7816 APDU slot 9A certificate",
                                    fontSize = 11.5.sp,
                                    color = palette.mutedFg,
                                )
                            }
                        }
                        OutlinedButton(onClick = { onTogglePivTap(!pivAwaitingTap) }) {
                            Text(if (pivAwaitingTap) "Stop" else "Tap NFC", fontSize = 12.sp)
                        }
                    }
                    lastPivCard?.let { card ->
                        Text(
                            text = "Card: ${card.algorithm} · ${card.fingerprintSha256}",
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = StatusColors.Done,
                        )
                    }
                }
            }
        }

        // Encrypted Vault Keys
        item { SectionLabel("Encrypted Key Vault (${keys.size})") }
        if (keys.isEmpty()) {
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(HcIcons.Key, null, tint = palette.mutedFg, modifier = Modifier.size(24.dp))
                        Text("No SSH keys stored", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(
                            "Generate an Ed25519 keypair or import an existing OpenSSH private key. Keys are sealed with Android Keystore AES-256-GCM.",
                            fontSize = 12.sp,
                            color = palette.mutedFg,
                        )
                    }
                }
            }
        } else {
            item {
                InsetCard {
                    keys.forEachIndexed { idx, key ->
                        val usedBy = hosts.filter { it.keyId == key.id }.map { it.displayName }
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(key.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                    CompactBadge(key.algorithm, palette.minimizeYellow)
                                }
                                Text(
                                    text = if (usedBy.isEmpty()) "Unused" else "Used by ${usedBy.joinToString(", ")}",
                                    fontSize = 11.sp,
                                    color = if (usedBy.isEmpty()) palette.mutedFg else palette.sidebarGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = key.fingerprintSha256,
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(key.publicKeyOpenSsh))
                                        onToast("Copied public key")
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) { Text("Copy Public", fontSize = 11.5.sp) }
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(key.privateKeyPem))
                                        onToast("Copied private key")
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) { Text("Copy Private", fontSize = 11.5.sp) }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { keyPendingDelete = key }) {
                                    Text("Delete", fontSize = 11.5.sp, color = StatusColors.Blocked)
                                }
                            }
                        }
                        if (idx < keys.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }

        // Known Hosts (TOFU Pins)
        item { SectionLabel("Pinned Host Keys · TOFU (${knownHosts.size})") }
        if (knownHosts.isEmpty()) {
            item {
                InsetCard {
                    Text(
                        text = "Host SHA-256 fingerprints are pinned automatically on first verified SSH sign-in.",
                        fontSize = 12.sp,
                        color = palette.mutedFg,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else {
            item {
                InsetCard {
                    knownHosts.forEachIndexed { idx, pin ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(pin.hostPort, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                                Text(pin.fingerprintSha256, fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { onRemoveKnownHost(pin.hostPort) }) {
                                Text("Forget", fontSize = 12.sp, color = StatusColors.Blocked)
                            }
                        }
                        if (idx < knownHosts.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }
    }

    if (showGenerateDialog) {
        var keyName by remember { mutableStateOf("herdr-key-${keys.size + 1}") }
        var algo by remember { mutableStateOf("ED25519") }
        AlertDialog(
            onDismissRequest = { showGenerateDialog = false },
            containerColor = palette.surface,
            title = { Text("Generate SSH Keypair", color = palette.fg) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = keyName, onValueChange = { keyName = it }, label = { Text("Key Name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ED25519", "ECDSA", "RSA").forEach { a ->
                            val sel = algo == a
                            Surface(
                                onClick = { algo = a },
                                shape = RoundedCornerShape(9.dp),
                                color = if (sel) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(a, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (sel) palette.accent else palette.fg)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onGenerateKey(keyName, algo); showGenerateDialog = false }) { Text("Generate") }
            },
            dismissButton = { TextButton(onClick = { showGenerateDialog = false }) { Text("Cancel") } },
        )
    }

    if (showImportDialog) {
        var name by remember { mutableStateOf("") }
        var privPem by remember { mutableStateOf("") }
        var pubLine by remember { mutableStateOf("") }
        var hasPass by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = palette.surface,
            title = { Text("Import SSH Private Key", color = palette.fg) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(
                        value = privPem,
                        onValueChange = { privPem = it },
                        label = { Text("Private Key PEM") },
                        placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                        minLines = 3,
                        maxLines = 5,
                    )
                    OutlinedTextField(
                        value = pubLine,
                        onValueChange = { pubLine = it },
                        label = { Text("Public Key (optional)") },
                        singleLine = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { hasPass = !hasPass }) {
                        Checkbox(checked = hasPass, onCheckedChange = { hasPass = it })
                        Text("Key is encrypted with a passphrase", fontSize = 12.sp, color = palette.fg)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = privPem.contains("PRIVATE KEY"),
                    onClick = { onImportKey(name, privPem, pubLine, hasPass); showImportDialog = false },
                ) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false }) { Text("Cancel") } },
        )
    }

    keyPendingDelete?.let { victim ->
        val usedBy = hosts.filter { it.keyId == victim.id }
        AlertDialog(
            onDismissRequest = { keyPendingDelete = null },
            containerColor = palette.surface,
            title = { Text("Delete ${victim.name}?", color = palette.fg) },
            text = {
                Text(
                    text = if (usedBy.isNotEmpty()) {
                        "This key is used by ${usedBy.joinToString { it.displayName }}. Deleting it will unlink it from those hosts."
                    } else {
                        "Permanently remove this key from your encrypted vault?"
                    },
                    fontSize = 13.sp,
                    color = palette.mutedFg,
                )
            },
            confirmButton = {
                Button(
                    onClick = { keyPendingDelete = null; onDeleteKey(victim.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Blocked, contentColor = Color.White),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { keyPendingDelete = null }) { Text("Cancel") } },
        )
    }
}
