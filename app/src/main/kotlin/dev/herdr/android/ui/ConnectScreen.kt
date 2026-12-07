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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.herdr.android.state.HostTestStatus
import dev.herdr.core.transport.AgentApprovalPolicy
import dev.herdr.core.transport.AgentKeyScope
import dev.herdr.core.transport.AuthMethod
import dev.herdr.core.transport.DiscoveredSshServer
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.HostUriParser
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TailscaleSsh
import dev.herdr.core.transport.TransportMode

/**
 * Bottom sheet shown when tapping `+` on Home or Hosts:
 * 1. Easy Pair with QR / URI
 * 2. Manual SSH / Mosh / Herdr Host Form
 * 3. Discover Nearby SSH Servers via Bonjour (`_ssh._tcp.`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectChooserSheet(
    onPickPair: () -> Unit,
    onPickManualSsh: () -> Unit,
    onPickLanScan: () -> Unit,
    onPickTailscaleSsh: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Add Connection", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.fg)
            Text(
                "Pair a host running Herdr or configure any SSH, Tailscale SSH, Mosh, or tmux server.",
                fontSize = 13.sp,
                color = palette.mutedFg,
            )

            ChooserOptionCard(
                icon = HcIcons.QrCode,
                tint = palette.sidebarGreen,
                badge = "FASTEST",
                title = "Easy Pair with QR",
                subtitle = "Scan a QR code or paste a herdr:// / ssh:// / tailscale:// URI to add and configure automatically.",
                onClick = onPickPair,
            )

            ChooserOptionCard(
                icon = HcIcons.Shield,
                tint = Color(0xFF0EA5E9),
                badge = "TAILNET",
                title = "Tailscale SSH",
                subtitle = "Connect to *.ts.net or 100.x Tailnet peers with Tailscale SSH identity or Check Mode.",
                onClick = onPickTailscaleSsh,
            )

            ChooserOptionCard(
                icon = HcIcons.Server,
                tint = palette.previewBlue,
                badge = "FULL CONFIG",
                title = "Manual SSH / Herdr Host",
                subtitle = "Set host, port, username, SSH key, password, Mosh, Jump Host & Agent Forwarding.",
                onClick = onPickManualSsh,
            )

            ChooserOptionCard(
                icon = HcIcons.Wifi,
                tint = palette.accent,
                badge = "BONJOUR",
                title = "Local SSH Servers",
                subtitle = "Discover Macs & Linux workstations broadcasting _ssh._tcp. on your Wi-Fi network.",
                onClick = onPickLanScan,
            )
        }
    }
}

@Composable
private fun ChooserOptionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    badge: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = palette.appBg,
        border = BorderStroke(0.85.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    CompactBadge(label = badge, tint = tint)
                }
                Text(subtitle, fontSize = 12.sp, lineHeight = 16.5.sp, color = palette.mutedFg)
            }
            Icon(HcIcons.ChevronRight, null, tint = palette.mutedFg, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * Full-screen Connection Editor (`ConnectScreen` / `ConnectForm`) for both creating and editing hosts.
 */
@Composable
fun ConnectScreen(
    initial: HostProfile?,
    allHosts: List<HostProfile>,
    sshKeys: List<SshKeyRecord>,
    knownHosts: List<KnownHostPin>,
    bonjourServers: List<DiscoveredSshServer>,
    isScanningLan: Boolean,
    testStatus: HostTestStatus,
    onBack: () -> Unit,
    onSave: (HostProfile) -> Unit,
    onSaveAndConnect: (HostProfile) -> Unit,
    onTestHost: (HostProfile) -> Unit,
    onGenerateKey: (name: String, algorithm: String) -> SshKeyRecord,
    onOpenSshKeys: () -> Unit,
    onForgetHostKey: (hostPort: String) -> Unit,
    onToggleLanScan: () -> Unit,
    tailscaleLocalStatus: TailscaleSsh.LocalStatus = TailscaleSsh.LocalStatus(),
    tailnetPeers: List<TailscaleSsh.TailscalePeer> = emptyList(),
    tailnetPeersLoading: Boolean = false,
    onRefreshTailnetPeers: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val context = LocalContext.current
    val isEditing = initial != null && allHosts.any { it.id == initial.id }
    val base = initial ?: HostProfile(name = "", host = "", username = "root", transport = TransportMode.AUTO)

    var name by remember(base.id) { mutableStateOf(base.name) }
    var icon by remember(base.id) { mutableStateOf("server") }
    var host by remember(base.id) { mutableStateOf(base.host) }
    var port by remember(base.id) { mutableStateOf(base.port.toString()) }
    var username by remember(base.id) { mutableStateOf(base.username) }
    var transport by remember(base.id) { mutableStateOf(base.transport) }
    var authMethod by remember(base.id) { mutableStateOf(base.authMethod) }
    var keyId by remember(base.id) { mutableStateOf(base.keyId ?: sshKeys.firstOrNull()?.id) }
    var password by remember(base.id) { mutableStateOf(base.password) }
    var revealPassword by remember { mutableStateOf(false) }
    var herdrSession by remember(base.id) { mutableStateOf(base.herdrSession) }
    var hcPath by remember(base.id) { mutableStateOf(base.hcPath) }
    var tmuxSession by remember(base.id) { mutableStateOf(base.tmuxSession) }
    var jumpHostId by remember(base.id) { mutableStateOf(base.jumpHostId) }
    var agentForwarding by remember(base.id) { mutableStateOf(base.agentForwarding) }
    var agentKeyScope by remember(base.id) { mutableStateOf(base.agentKeyScope) }
    var agentApproval by remember(base.id) { mutableStateOf(base.agentApprovalPolicy) }
    var moshPortRange by remember(base.id) { mutableStateOf(base.moshPortRange) }
    var moshPath by remember(base.id) { mutableStateOf(base.moshPath) }
    var moshUseRemoteIp by remember(base.id) { mutableStateOf(base.moshUseRemoteIp) }
    var etPort by remember(base.id) { mutableStateOf(base.etPort.toString()) }
    var hookPort by remember(base.id) { mutableStateOf(if (base.hookPort > 0) base.hookPort.toString() else "") }
    var showAdvanced by remember { mutableStateOf(base.jumpHostId != null || base.agentForwarding || base.moshPortRange.isNotBlank()) }
    var showLanPicker by remember { mutableStateOf(false) }
    var showTailnetPicker by remember { mutableStateOf(false) }
    var showKeyChooser by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun buildProfileOrError(): HostProfile? {
        val cleanHost = host.trim()
        val cleanUser = username.trim()
        val parsedPort = port.toIntOrNull()
        val parsedEtPort = etPort.toIntOrNull() ?: 2022
        val parsedHookPort = hookPort.toIntOrNull() ?: 0
        when {
            cleanHost.isEmpty() -> { validationError = "Hostname or IP is required."; return null }
            cleanUser.isEmpty() -> { validationError = "Username is required."; return null }
            parsedPort == null || parsedPort !in 1..65535 -> { validationError = "Port must be 1–65535."; return null }
            parsedEtPort !in 1..65535 -> { validationError = "ET port must be 1–65535."; return null }
            parsedHookPort != 0 && parsedHookPort !in 1..65535 -> { validationError = "Hook port must be 1–65535."; return null }
        }
        validationError = null
        return base.copy(
            name = name.trim().ifBlank { cleanHost },
            icon = icon,
            host = cleanHost,
            port = parsedPort,
            username = cleanUser,
            transport = transport,
            authMethod = authMethod,
            keyId = if (authMethod == AuthMethod.SSH_KEY) keyId else null,
            password = if (authMethod == AuthMethod.PASSWORD) password else "",
            herdrSession = herdrSession.trim(),
            hcPath = hcPath.trim(),
            tmuxSession = tmuxSession.trim(),
            jumpHostId = jumpHostId,
            agentForwarding = agentForwarding,
            agentKeyScope = agentKeyScope,
            agentApprovalPolicy = agentApproval,
            moshPortRange = moshPortRange.trim(),
            moshPath = moshPath.trim(),
            moshUseRemoteIp = moshUseRemoteIp,
            etPort = parsedEtPort,
            hookPort = parsedHookPort,
        )
    }

    val otherHosts = remember(allHosts, base.id) { allHosts.filter { it.id != base.id } }
    val selectedKey = sshKeys.firstOrNull { it.id == keyId }
    val currentPin = knownHosts.firstOrNull { it.hostPort == "${host.trim()}:${port.toIntOrNull() ?: 22}" }

    Column(modifier = modifier.fillMaxSize().background(palette.appBg)) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("Cancel", color = palette.mutedFg) }
            Text(
                text = if (isEditing) "Edit Connection" else "New Connection",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.fg,
            )
            TextButton(onClick = { buildProfileOrError()?.let(onSave) }) {
                Text("Save", fontWeight = FontWeight.SemiBold, color = palette.accent)
            }
        }
        HorizontalDivider(color = palette.border)

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Discover Local SSH Servers strip
            item {
                Surface(
                    onClick = {
                        showLanPicker = true
                        if (!isScanningLan) onToggleLanScan()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = palette.previewBlue.copy(alpha = 0.1f),
                    border = BorderStroke(0.85.dp, palette.previewBlue.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HcIcons.Wifi, null, tint = palette.previewBlue, modifier = Modifier.size(16.dp))
                            Text("Find local SSH servers on Wi-Fi", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.previewBlue)
                        }
                        Icon(HcIcons.ChevronRight, null, tint = palette.previewBlue, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Icon & Identity
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Server")
                    InsetCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Icon row
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HcIcons.hostIconOptions.forEach { (id, label) ->
                                    val sel = icon == id
                                    Surface(
                                        onClick = { icon = id },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (sel) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                        border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(HcIcons.forHostIcon(id), null, tint = if (sel) palette.accent else palette.mutedFg, modifier = Modifier.size(15.dp))
                                            Text(label, fontSize = 11.5.sp, color = if (sel) palette.accent else palette.fg)
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("Name (optional)") },
                                placeholder = { Text("e.g. prod-gpu, mac-studio") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = host,
                                    onValueChange = { host = it; validationError = null },
                                    label = { Text("Host / IP") },
                                    placeholder = { Text("100.64.0.14 or my-server.local") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.5f),
                                )
                                OutlinedTextField(
                                    value = port,
                                    onValueChange = { port = it.filter(Char::isDigit) },
                                    label = { Text("Port") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.6f),
                                )
                            }
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it; validationError = null },
                                label = { Text("Username") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "Works with LAN IPs, public domains, and Tailscale / WireGuard addresses.",
                                fontSize = 11.sp,
                                color = palette.mutedFg,
                            )
                        }
                    }
                }
            }

            // Authentication (SSH Key / Password only)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Authentication")
                    InsetCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(AuthMethod.SSH_KEY, AuthMethod.PASSWORD).forEach { method ->
                                    val sel = authMethod == method
                                    Surface(
                                        onClick = { authMethod = method },
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (sel) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                        border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = method.displayName,
                                                fontSize = 12.5.sp,
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (sel) palette.accent else palette.fg,
                                            )
                                        }
                                    }
                                }
                            }

                            if (transport == TransportMode.TAILSCALE_SSH) {
                                Text(
                                    "Tailscale SSH authenticates via your Tailnet node identity first; SSH Key or Password is used only as fallback.",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF0EA5E9),
                                )
                            }

                            when (authMethod) {
                                AuthMethod.SSH_KEY -> {
                                    Surface(
                                        onClick = { showKeyChooser = true },
                                        shape = RoundedCornerShape(10.dp),
                                        color = palette.appBg,
                                        border = BorderStroke(0.85.dp, palette.border),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(HcIcons.Key, null, tint = palette.minimizeYellow, modifier = Modifier.size(18.dp))
                                                Column {
                                                    Text(
                                                        text = selectedKey?.name ?: "Select or Generate SSH Key",
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = palette.fg,
                                                    )
                                                    Text(
                                                        text = selectedKey?.let { "${it.algorithm} · ${it.fingerprintSha256.take(22)}…" }
                                                            ?: "Encrypted in Android Keystore vault",
                                                        fontSize = 11.sp,
                                                        fontFamily = JetBrainsMonoFamily,
                                                        color = palette.mutedFg,
                                                    )
                                                }
                                            }
                                            Icon(HcIcons.ChevronRight, null, tint = palette.mutedFg, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                AuthMethod.PASSWORD -> {
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("Password (optional — prompts on connect if blank)") },
                                        singleLine = true,
                                        visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            TextButton(onClick = { revealPassword = !revealPassword }) {
                                                Text(if (revealPassword) "Hide" else "Show", fontSize = 11.5.sp)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Connection Type / Transport
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Connection Type")
                    InsetCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TransportMode.entries.forEach { mode ->
                                    val sel = transport == mode
                                    Surface(
                                        onClick = { transport = mode },
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (sel) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                        border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                                    ) {
                                        Text(
                                            text = mode.badge.uppercase(),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = JetBrainsMonoFamily,
                                            color = if (sel) palette.accent else palette.fg,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                            Text(transport.displayName, fontSize = 12.sp, color = palette.mutedFg)

                            if (transport == TransportMode.HERDR_CORE || transport == TransportMode.AUTO) {
                                OutlinedTextField(
                                    value = herdrSession,
                                    onValueChange = { herdrSession = it },
                                    label = { Text("Herdr Session (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = hcPath,
                                    onValueChange = { hcPath = it },
                                    label = { Text("Custom hc path (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (transport == TransportMode.TMUX) {
                                OutlinedTextField(
                                    value = tmuxSession,
                                    onValueChange = { tmuxSession = it },
                                    label = { Text("tmux session name") },
                                    placeholder = { Text("main") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (transport == TransportMode.TAILSCALE_SSH || TailscaleSsh.isTailscaleAddressOrHost(host)) {
                                val tsBlue = Color(0xFF0EA5E9)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = tsBlue.copy(alpha = 0.09f),
                                    border = BorderStroke(0.8.dp, tsBlue.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(if (tailscaleLocalStatus.isTailscaleDetected) StatusColors.Done else StatusColors.Working)
                                                )
                                                Text(
                                                    text = when {
                                                        tailscaleLocalStatus.isTailscaleDetected ->
                                                            "Tailscale active · ${tailscaleLocalStatus.primaryIp ?: "VPN"}"
                                                        tailscaleLocalStatus.isVpnActive ->
                                                            "VPN active (verify Tailscale is running)"
                                                        else ->
                                                            "Tailscale VPN not detected"
                                                    },
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.fg,
                                                )
                                            }
                                            CompactBadge("TAILSCALE SSH", tsBlue)
                                        }
                                        Text(
                                            text = "Connect directly to *.ts.net MagicDNS names or 100.64.0.0/10 Tailscale IPs. Supports passwordless Tailnet auth and browser Check Mode.",
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp,
                                            color = palette.mutedFg,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = {
                                                    showTailnetPicker = true
                                                    onRefreshTailnetPeers()
                                                },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text("Browse Tailnet Peers", fontSize = 11.5.sp)
                                            }
                                            if (!tailscaleLocalStatus.isTailscaleDetected && tailscaleLocalStatus.isTailscaleAppInstalled) {
                                                OutlinedButton(
                                                    onClick = {
                                                        runCatching {
                                                            context.packageManager
                                                                .getLaunchIntentForPackage(TailscaleSsh.TAILSCALE_ANDROID_PACKAGE)
                                                                ?.let { context.startActivity(it) }
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                ) {
                                                    Text("Open Tailscale", fontSize = 11.5.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Expandable Advanced Options
            item {
                InsetCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAdvanced = !showAdvanced }
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Advanced Options (Jump Host, Agent, Mosh, ET)", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            Text(if (showAdvanced) "Hide" else "Show", fontSize = 12.sp, color = palette.accent)
                        }

                        if (showAdvanced) {
                            HorizontalDivider(color = palette.border)
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                // Jump Host
                                if (otherHosts.isNotEmpty()) {
                                    Text("Jump Host (ProxyJump)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Surface(
                                            onClick = { jumpHostId = null },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (jumpHostId == null) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                            border = BorderStroke(0.8.dp, if (jumpHostId == null) palette.accent else palette.border),
                                        ) {
                                            Text("None", fontSize = 12.sp, color = palette.fg, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                                        }
                                        otherHosts.forEach { jh ->
                                            val sel = jumpHostId == jh.id
                                            Surface(
                                                onClick = { jumpHostId = jh.id },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (sel) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                                border = BorderStroke(0.8.dp, if (sel) palette.accent else palette.border),
                                            ) {
                                                Text(jh.displayName, fontSize = 12.sp, color = if (sel) palette.accent else palette.fg, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                                            }
                                        }
                                    }
                                }

                                // Agent Forwarding
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("SSH Agent Forwarding", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                                        Text("Forward signing requests back to your phone vault.", fontSize = 11.5.sp, color = palette.mutedFg)
                                    }
                                    Switch(checked = agentForwarding, onCheckedChange = { agentForwarding = it })
                                }

                                if (agentForwarding) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AgentApprovalPolicy.entries.forEach { pol ->
                                            val sel = agentApproval == pol
                                            Surface(
                                                onClick = { agentApproval = pol },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (sel) palette.accent.copy(alpha = 0.15f) else palette.appBg,
                                                border = BorderStroke(0.8.dp, if (sel) palette.accent else palette.border),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Box(Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                                    Text(pol.name.lowercase().replaceFirstChar(Char::uppercase), fontSize = 11.5.sp, color = if (sel) palette.accent else palette.fg)
                                                }
                                            }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AgentKeyScope.entries.forEach { scope ->
                                            val sel = agentKeyScope == scope
                                            Surface(
                                                onClick = { agentKeyScope = scope },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (sel) palette.accent.copy(alpha = 0.15f) else palette.appBg,
                                                border = BorderStroke(0.8.dp, if (sel) palette.accent else palette.border),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Box(Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                                    Text(scope.displayName, fontSize = 11.sp, color = if (sel) palette.accent else palette.fg)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Mosh / ET / Hook tuning
                                HorizontalDivider(color = palette.border)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = moshPortRange,
                                        onValueChange = { moshPortRange = it },
                                        label = { Text("Mosh UDP Range") },
                                        placeholder = { Text("60000:61000") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = etPort,
                                        onValueChange = { etPort = it.filter(Char::isDigit) },
                                        label = { Text("ET Port") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.6f),
                                    )
                                }
                                OutlinedTextField(
                                    value = moshPath,
                                    onValueChange = { moshPath = it },
                                    label = { Text("mosh-server path (optional)") },
                                    placeholder = { Text("/opt/homebrew/bin/mosh-server") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Mosh bind remote IP (-i 0.0.0.0)", fontSize = 12.5.sp, color = palette.fg)
                                    Switch(checked = moshUseRemoteIp, onCheckedChange = { moshUseRemoteIp = it })
                                }
                                OutlinedTextField(
                                    value = hookPort,
                                    onValueChange = { hookPort = it.filter(Char::isDigit) },
                                    label = { Text("Gateway / Hook Port (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            // Pinned TOFU Host Key row (when editing an already-pinned host)
            if (currentPin != null) {
                item {
                    InsetCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Pinned Host Key (${currentPin.algorithm})", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(
                                    currentPin.fingerprintSha256,
                                    fontSize = 10.5.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = palette.mutedFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { onForgetHostKey(currentPin.hostPort) }) {
                                Text("Forget", color = StatusColors.Blocked, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Inline validation or live test status feedback
            if (validationError != null || testStatus != HostTestStatus.Idle) {
                item {
                    val (bg, tint, msg) = when {
                        validationError != null -> Triple(StatusColors.Blocked.copy(alpha = 0.12f), StatusColors.Blocked, validationError!!)
                        testStatus is HostTestStatus.Testing -> Triple(palette.accent.copy(alpha = 0.12f), palette.accent, "Testing SSH connection…")
                        testStatus is HostTestStatus.Success -> Triple(StatusColors.Done.copy(alpha = 0.12f), StatusColors.Done, "Connected in ${testStatus.rttMs}ms · Ready")
                        testStatus is HostTestStatus.Failed -> Triple(StatusColors.Blocked.copy(alpha = 0.12f), StatusColors.Blocked, "Test failed: ${testStatus.message}")
                        else -> Triple(palette.surface, palette.fg, "")
                    }
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = bg,
                        border = BorderStroke(0.8.dp, tint.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (testStatus is HostTestStatus.Testing) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = tint)
                            }
                            Text(msg, fontSize = 12.5.sp, color = tint)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(10.dp)) }
        }

        // Bottom Sticky Submit Bar
        Surface(color = palette.surface, border = BorderStroke(0.75.dp, palette.border)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { buildProfileOrError()?.let(onTestHost) },
                    modifier = Modifier.weight(0.85f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Test", fontSize = 14.sp, color = palette.fg)
                }
                Button(
                    onClick = { buildProfileOrError()?.let(onSaveAndConnect) },
                    modifier = Modifier.weight(1.45f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Save & Connect", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showLanPicker) {
        LocalSshServersSheet(
            servers = bonjourServers,
            isScanning = isScanningLan,
            onSelect = { srv ->
                if (name.isBlank()) name = srv.serviceName
                host = srv.hostAddress
                port = srv.port.toString()
                showLanPicker = false
                if (isScanningLan) onToggleLanScan()
            },
            onDismiss = {
                showLanPicker = false
                if (isScanningLan) onToggleLanScan()
            },
        )
    }

    if (showTailnetPicker) {
        TailnetPeersSheet(
            localStatus = tailscaleLocalStatus,
            peers = tailnetPeers,
            loading = tailnetPeersLoading,
            onRefresh = onRefreshTailnetPeers,
            onSelectPeer = { peer ->
                if (name.isBlank()) name = peer.displayName
                host = peer.sshTargetHost
                port = "22"
                transport = TransportMode.TAILSCALE_SSH
                showTailnetPicker = false
            },
            onOpenManualTailscale = {
                transport = TransportMode.TAILSCALE_SSH
                showTailnetPicker = false
            },
            onDismiss = { showTailnetPicker = false },
        )
    }

    if (showKeyChooser) {
        SshKeyChooserDialog(
            keys = sshKeys,
            selectedKeyId = keyId,
            onSelect = { keyId = it; showKeyChooser = false },
            onGenerateNew = {
                val created = onGenerateKey("herdr-ed25519-${sshKeys.size + 1}", "ED25519")
                keyId = created.id
                showKeyChooser = false
            },
            onManageKeys = { showKeyChooser = false; onOpenSshKeys() },
            onDismiss = { showKeyChooser = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalSshServersSheet(
    servers: List<DiscoveredSshServer>,
    isScanning: Boolean,
    onSelect: (DiscoveredSshServer) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Local SSH Servers", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                if (isScanning) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.previewBlue)
                        Text("Scanning…", fontSize = 12.sp, color = palette.previewBlue)
                    }
                }
            }
            Text("Broadcasting _ssh._tcp. on your current Wi-Fi network.", fontSize = 12.5.sp, color = palette.mutedFg)

            if (servers.isEmpty()) {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(HcIcons.Wifi, null, tint = palette.mutedFg, modifier = Modifier.size(26.dp))
                        Text("No local SSH servers found yet", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                        Text("Make sure Remote Login / sshd is enabled on your computer.", fontSize = 12.sp, color = palette.mutedFg)
                    }
                }
            } else {
                InsetCard {
                    servers.forEachIndexed { idx, srv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(srv) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(HcIcons.Server, null, tint = palette.previewBlue, modifier = Modifier.size(18.dp))
                                Column {
                                    Text(srv.serviceName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                    Text("${srv.hostAddress}:${srv.port}", fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                                }
                            }
                            Text("Select", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                        }
                        if (idx < servers.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TailnetPeersSheet(
    localStatus: TailscaleSsh.LocalStatus,
    peers: List<TailscaleSsh.TailscalePeer>,
    loading: Boolean,
    onRefresh: () -> Unit,
    onSelectPeer: (TailscaleSsh.TailscalePeer) -> Unit,
    onOpenManualTailscale: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val context = LocalContext.current
    val tsBlue = Color(0xFF0EA5E9)

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Tailscale SSH", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                if (loading) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = tsBlue)
                        Text("Discovering…", fontSize = 12.sp, color = tsBlue)
                    }
                } else {
                    TextButton(onClick = onRefresh) {
                        Text("Refresh", fontSize = 12.sp, color = tsBlue)
                    }
                }
            }

            // Local Android Tailscale VPN status summary
            InsetCard(borderColor = tsBlue.copy(alpha = 0.35f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (localStatus.isTailscaleDetected) StatusColors.Done else StatusColors.Working)
                        )
                        Column {
                            Text(
                                text = if (localStatus.isTailscaleDetected) "Tailscale VPN Connected" else "Tailscale VPN Inactive",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.fg,
                            )
                            Text(
                                text = localStatus.primaryIp
                                    ?: if (localStatus.isTailscaleAppInstalled) "Start Tailscale on Android to reach your tailnet."
                                    else "Install Tailscale for Android to connect over 100.x / *.ts.net.",
                                fontSize = 11.5.sp,
                                fontFamily = if (localStatus.primaryIp != null) JetBrainsMonoFamily else null,
                                color = palette.mutedFg,
                            )
                        }
                    }
                    if (!localStatus.isTailscaleDetected && localStatus.isTailscaleAppInstalled) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.packageManager
                                        .getLaunchIntentForPackage(TailscaleSsh.TAILSCALE_ANDROID_PACKAGE)
                                        ?.let { context.startActivity(it) }
                                }
                            }
                        ) { Text("Open", fontSize = 12.sp) }
                    }
                }
            }

            if (peers.isEmpty()) {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(HcIcons.Shield, null, tint = tsBlue, modifier = Modifier.size(24.dp))
                        Text("Enter any Tailnet host or MagicDNS name", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(
                            "Connect directly to a host running `tailscale up --ssh` using its MagicDNS name (e.g. devbox.tailnet.ts.net) or 100.x Tailscale IP. Once connected, online tailnet peers appear here automatically.",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = palette.mutedFg,
                        )
                    }
                }
            } else {
                InsetCard {
                    peers.take(12).forEachIndexed { idx, peer ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPeer(peer) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (peer.online) StatusColors.Done else palette.subtleFg)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = peer.displayName,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.fg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        peer.os?.let { os -> CompactBadge(os.uppercase(), tsBlue) }
                                    }
                                    Text(
                                        text = peer.sshTargetHost,
                                        fontSize = 11.5.sp,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = palette.mutedFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text("Select", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = tsBlue)
                        }
                        if (idx < peers.take(12).lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }

            Button(
                onClick = onOpenManualTailscale,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Configure Tailscale SSH Host", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SshKeyChooserDialog(
    keys: List<SshKeyRecord>,
    selectedKeyId: String?,
    onSelect: (String) -> Unit,
    onGenerateNew: () -> Unit,
    onManageKeys: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Choose SSH Key", color = palette.fg) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (keys.isEmpty()) {
                    Text("No SSH keys in your encrypted vault yet.", fontSize = 13.sp, color = palette.mutedFg)
                } else {
                    keys.forEach { k ->
                        val sel = k.id == selectedKeyId
                        Surface(
                            onClick = { onSelect(k.id) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) palette.accent.copy(alpha = 0.14f) else palette.appBg,
                            border = BorderStroke(0.8.dp, if (sel) palette.accent else palette.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(k.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                    Text("${k.algorithm} · ${k.fingerprintSha256.take(20)}…", fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                                }
                                if (sel) Icon(HcIcons.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                OutlinedButton(onClick = onGenerateNew, modifier = Modifier.fillMaxWidth()) {
                    Text("Generate New Ed25519 Key", fontSize = 12.5.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onManageKeys) { Text("Manage Vault") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Dedicated Easy Pair / QR Scan screen reachable from `+` Chooser or Hosts.
 */
@Composable
fun HostPairScreen(
    sshKeys: List<SshKeyRecord>,
    onGenerateKey: (String, String) -> SshKeyRecord,
    onPairedAndConnect: (HostProfile) -> Unit,
    onOpenManualConnect: () -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current
    var rawUri by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var showWhatHappens by remember { mutableStateOf(false) }

    val primaryKey = sshKeys.firstOrNull()
    val installCmd = primaryKey?.let {
        "mkdir -p ~/.ssh && echo '${it.publicKeyOpenSsh}' >> ~/.ssh/authorized_keys"
    }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        val parsed = HostUriParser.parse(contents)
        if (parsed != null) {
            val host = if (parsed.keyId == null && primaryKey != null) {
                parsed.copy(keyId = primaryKey.id, authMethod = AuthMethod.SSH_KEY, isPaired = true)
            } else parsed.copy(isPaired = true)
            onPairedAndConnect(host)
        } else {
            error = "Unrecognized QR code format."
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.appBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Easy Pair a Host", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                Text(
                    "Scan a pairing QR code or paste a herdr://pair, hc://pair, ssh://, or JSON host configuration.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = palette.mutedFg,
                )
            }
        }

        item {
            Button(
                onClick = {
                    qrScanner.launch(
                        ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("Scan Herdr / SSH Host QR Code")
                            setBeepEnabled(false)
                            setOrientationLocked(false)
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(13.dp),
            ) {
                Icon(HcIcons.QrCode, null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scan QR Code", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        item {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Authorize this phone's SSH key on your host", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    if (installCmd == null) {
                        OutlinedButton(
                            onClick = { onGenerateKey("herdr-android-ed25519", "ED25519") },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(HcIcons.Key, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Generate Device Ed25519 Key")
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = palette.terminalBg,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = installCmd,
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.fg,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(installCmd))
                                onToast("Copied ssh authorized_keys command")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(HcIcons.Copy, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Authorize Command")
                        }
                    }
                }
            }
        }

        item {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Paste Pairing URI or user@host", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    OutlinedTextField(
                        value = rawUri,
                        onValueChange = { rawUri = it; error = null },
                        placeholder = { Text("herdr://pair?host=10.0.0.5&user=dev", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let { Text(it, fontSize = 12.sp, color = StatusColors.Blocked) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenManualConnect, modifier = Modifier.weight(1f)) {
                            Text("Manual Form")
                        }
                        Button(
                            onClick = {
                                val parsed = HostUriParser.parse(rawUri)
                                if (parsed != null) {
                                    val host = if (parsed.keyId == null && primaryKey != null) {
                                        parsed.copy(keyId = primaryKey.id, authMethod = AuthMethod.SSH_KEY, isPaired = true)
                                    } else parsed.copy(isPaired = true)
                                    onPairedAndConnect(host)
                                } else {
                                    error = "Invalid URI, JSON, or user@host."
                                }
                            },
                            enabled = rawUri.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Pair & Connect")
                        }
                    }
                }
            }
        }

        item {
            TextButton(onClick = { showWhatHappens = true }) {
                Text("What happens during pairing?", fontSize = 12.5.sp, color = palette.accent)
            }
        }
    }

    if (showWhatHappens) {
        AlertDialog(
            onDismissRequest = { showWhatHappens = false },
            containerColor = palette.surface,
            title = { Text("How Pairing Works", color = palette.fg) },
            text = {
                Text(
                    "Herdr stores your SSH private key locally inside the Android Keystore hardware-encrypted vault. On first sign-in, your server's SSH host key SHA-256 fingerprint is pinned (TOFU) so any future host key change is blocked before credentials are sent.",
                    fontSize = 13.sp,
                    color = palette.mutedFg,
                )
            },
            confirmButton = { TextButton(onClick = { showWhatHappens = false }) { Text("Got it") } },
        )
    }
}
