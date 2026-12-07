package dev.herdr.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.HostTestStatus
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.transport.AuthMethod
import dev.herdr.core.transport.DiscoveredSshServer
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.HostUriParser
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TransportMode

enum class OnboardingStep {
    INTENT,
    CONNECT_FORK,
    EASY_PAIR,
    SSH_SETUP,
    VERIFY,
    NOTIFY,
}

/**
 * First-launch & re-runnable Setup Guide mirroring the full native onboarding flow:
 * 1. Intent (Terminal-focused vs Agent-focused home style + Dark/Light theme toggle)
 * 2. Connect Fork (Easy Pair with QR vs Manual SSH / Herdr Host, or Skip to Home)
 * 3. Easy Pair (copy command, scan QR, or paste URI) OR Manual SSH form (+ Bonjour LAN scan)
 * 4. Verify & Secure (real live SSH reachability, TOFU host key pin, Herdr/Mosh/tmux detection)
 * 5. Notifications & Finish (grant Android notification permission, open terminal or Home)
 */
@Composable
fun OnboardingScreen(
    settings: AppSettings,
    sshKeys: List<SshKeyRecord>,
    bonjourServers: List<DiscoveredSshServer>,
    isScanningLan: Boolean,
    hostTestResults: Map<String, HostTestStatus>,
    initialStep: OnboardingStep = OnboardingStep.INTENT,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onSaveHost: (HostProfile) -> Unit,
    onTestHost: (HostProfile) -> Unit,
    onGenerateKey: (name: String, algorithm: String) -> SshKeyRecord,
    onToggleLanScan: () -> Unit,
    onComplete: (connectHost: HostProfile?) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var step by remember(initialStep) { mutableStateOf(initialStep) }
    var configuredHost by remember { mutableStateOf<HostProfile?>(null) }
    var notificationsRequested by remember { mutableStateOf(false) }

    val stepBack: () -> Unit = {
        step = when (step) {
            OnboardingStep.CONNECT_FORK -> OnboardingStep.INTENT
            OnboardingStep.EASY_PAIR, OnboardingStep.SSH_SETUP -> OnboardingStep.CONNECT_FORK
            OnboardingStep.VERIFY -> OnboardingStep.SSH_SETUP
            OnboardingStep.NOTIFY -> if (configuredHost != null) OnboardingStep.VERIFY else OnboardingStep.CONNECT_FORK
            OnboardingStep.INTENT -> OnboardingStep.INTENT
        }
    }

    BackHandler(enabled = step != OnboardingStep.INTENT, onBack = stepBack)

    val stepIndex = when (step) {
        OnboardingStep.INTENT -> 0
        OnboardingStep.CONNECT_FORK -> 1
        OnboardingStep.EASY_PAIR, OnboardingStep.SSH_SETUP -> 2
        OnboardingStep.VERIFY -> 3
        OnboardingStep.NOTIFY -> 4
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsRequested = true
        onToast(if (granted) "Notifications enabled" else "Notifications skipped")
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.appBg),
    ) {
        // Top chrome: Back / Progress indicator / Dark-Light toggle + Skip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step != OnboardingStep.INTENT) {
                Surface(
                    onClick = stepBack,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    border = BorderStroke(0.8.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(HcIcons.ChevronLeft, null, tint = palette.fg, modifier = Modifier.size(16.dp))
                        Text("Back", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                    }
                }
            } else {
                // Quick Light/Dark preview switch
                Surface(
                    onClick = {
                        val isLight = palette.isLight
                        onUpdateSettings {
                            it.copy(
                                followSystemTheme = false,
                                themeId = if (isLight) TerminalThemes.HerdrDark.id else TerminalThemes.HerdrPaperLight.id,
                            )
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    border = BorderStroke(0.8.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(HcIcons.Sun, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (!palette.isLight) "Dark" else "Light",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.fg,
                        )
                    }
                }
            }

            // Progress pills
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0..4) {
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (i == stepIndex) 20.dp else 7.dp)
                            .clip(CircleShape)
                            .background(if (i <= stepIndex) palette.accent else palette.border),
                    )
                }
            }

            TextButton(onClick = { onComplete(null) }) {
                Text("Skip", fontSize = 13.sp, color = palette.mutedFg)
            }
        }

        // Step Body
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (step) {
                OnboardingStep.INTENT -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(palette.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HcIcons.Terminal, null, tint = palette.accent, modifier = Modifier.size(28.dp))
                            }
                            Text(
                                text = "Welcome to Herdr",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.6).sp,
                                color = palette.fg,
                            )
                            Text(
                                text = "Choose your home layout. You can switch between Terminals and Agents anytime from Home or Settings.",
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                color = palette.mutedFg,
                            )
                        }
                    }

                    item {
                        HomeStyleChoiceCard(
                            title = "Terminal-focused",
                            subtitle = "Active session preview cards, saved SSH / Mosh / Herdr connections, and one-tap reconnect.",
                            icon = HcIcons.Terminal,
                            accentColor = palette.previewBlue,
                            selected = settings.homeMode == HomeMode.TERMINAL_FOCUSED,
                            isAgentStyle = false,
                            onClick = { onUpdateSettings { it.copy(homeMode = HomeMode.TERMINAL_FOCUSED) } },
                        )
                    }

                    item {
                        HomeStyleChoiceCard(
                            title = "Agent-focused",
                            subtitle = "Coding agents inbox, one-tap permission approvals, spaces across hosts, and live context status.",
                            icon = HcIcons.Sparkles,
                            accentColor = palette.accent,
                            selected = settings.homeMode == HomeMode.AGENT_FOCUSED,
                            isAgentStyle = true,
                            onClick = { onUpdateSettings { it.copy(homeMode = HomeMode.AGENT_FOCUSED) } },
                        )
                    }
                }

                OnboardingStep.CONNECT_FORK -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("STEP 2 · CONNECT", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, color = palette.accent)
                            Text(
                                text = "Connect your first machine",
                                fontSize = 25.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                                color = palette.fg,
                            )
                            Text(
                                text = "Pair a computer running Herdr with a QR code, or add any Linux / macOS server over SSH, Mosh, or tmux.",
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp,
                                color = palette.mutedFg,
                            )
                        }
                    }

                    item {
                        OnboardingForkCard(
                            badge = "FASTEST",
                            title = "Easy Pair with QR",
                            body = "Scan a pairing QR code or paste a pairing URI from your Mac or Linux host.",
                            meta = "Supports herdr://pair · hc://pair · ssh:// · JSON",
                            icon = HcIcons.QrCode,
                            tint = palette.sidebarGreen,
                            onClick = { step = OnboardingStep.EASY_PAIR },
                        )
                    }

                    item {
                        OnboardingForkCard(
                            badge = "SSH / MOSH / TMUX",
                            title = "Manual SSH Connection",
                            body = "Enter hostname, port, username, SSH key or password, or scan your local Wi-Fi network.",
                            meta = "Works with Tailscale, LAN IPs, VPS & Jump Hosts",
                            icon = HcIcons.Server,
                            tint = palette.previewBlue,
                            onClick = { step = OnboardingStep.SSH_SETUP },
                        )
                    }
                }

                OnboardingStep.EASY_PAIR -> {
                    item {
                        EasyPairInlineBody(
                            sshKeys = sshKeys,
                            onGenerateKey = onGenerateKey,
                            onPairedHost = { host ->
                                onSaveHost(host)
                                configuredHost = host
                                onTestHost(host)
                                step = OnboardingStep.VERIFY
                            },
                            onSwitchManual = { step = OnboardingStep.SSH_SETUP },
                            onToast = onToast,
                        )
                    }
                }

                OnboardingStep.SSH_SETUP -> {
                    item {
                        OnboardingSshSetupBody(
                            sshKeys = sshKeys,
                            bonjourServers = bonjourServers,
                            isScanningLan = isScanningLan,
                            onToggleLanScan = onToggleLanScan,
                            onGenerateKey = onGenerateKey,
                            onContinue = { host ->
                                onSaveHost(host)
                                configuredHost = host
                                onTestHost(host)
                                step = OnboardingStep.VERIFY
                            },
                        )
                    }
                }

                OnboardingStep.VERIFY -> {
                    val host = configuredHost
                    val testState = host?.let { hostTestResults[it.id] } ?: HostTestStatus.Idle
                    item {
                        OnboardingVerifyBody(
                            host = host,
                            testState = testState,
                            onRetry = { host?.let(onTestHost) },
                            onEdit = { step = OnboardingStep.SSH_SETUP },
                        )
                    }
                }

                OnboardingStep.NOTIFY -> {
                    item {
                        OnboardingNotifyBody(
                            host = configuredHost,
                            notificationsRequested = notificationsRequested,
                            onEnableNotifications = {
                                if (Build.VERSION.SDK_INT >= 33) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    notificationsRequested = true
                                    onToast("Notifications enabled")
                                }
                            },
                        )
                    }
                }
            }
        }

        // Sticky bottom CTA bar
        Surface(
            color = palette.surface,
            border = BorderStroke(0.75.dp, palette.border),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (step) {
                    OnboardingStep.INTENT -> {
                        Button(
                            onClick = { step = OnboardingStep.CONNECT_FORK },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(13.dp),
                        ) {
                            Text("Continue", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    OnboardingStep.CONNECT_FORK -> {
                        OutlinedButton(
                            onClick = { onComplete(null) },
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(13.dp),
                        ) {
                            Text("I'll add a host later", fontSize = 14.sp, color = palette.fg)
                        }
                    }
                    OnboardingStep.EASY_PAIR, OnboardingStep.SSH_SETUP -> {
                        OutlinedButton(
                            onClick = { onComplete(null) },
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Skip to Home", fontSize = 13.5.sp, color = palette.mutedFg)
                        }
                    }
                    OnboardingStep.VERIFY -> {
                        OutlinedButton(
                            onClick = { step = OnboardingStep.NOTIFY },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Continue Anyway", fontSize = 13.sp, color = palette.fg)
                        }
                        Button(
                            onClick = { step = OnboardingStep.NOTIFY },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Next", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    OnboardingStep.NOTIFY -> {
                        if (configuredHost != null) {
                            OutlinedButton(
                                onClick = { onComplete(null) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) {
                                Text("Go to Home", fontSize = 13.5.sp, color = palette.fg)
                            }
                            Button(
                                onClick = { onComplete(configuredHost) },
                                modifier = Modifier.weight(1.25f).height(48.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) {
                                Text("Open Terminal", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Button(
                                onClick = { onComplete(null) },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) {
                                Text("Enter Herdr", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HomeStyleChoiceCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    selected: Boolean,
    isAgentStyle: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accentColor.copy(alpha = 0.08f) else palette.surface,
        border = BorderStroke(if (selected) 1.6.dp else 0.85.dp, if (selected) accentColor else palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, tint = accentColor, modifier = Modifier.size(18.dp))
                    }
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) accentColor else Color.Transparent)
                        .then(
                            if (!selected) Modifier.background(palette.appBg) else Modifier
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(HcIcons.Check, null, tint = palette.onAccent, modifier = Modifier.size(13.dp))
                }
            }

            // Mini schematic sketch preview
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.terminalBg,
                border = BorderStroke(0.75.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (!isAgentStyle) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(2) { idx ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = palette.surface,
                                border = BorderStroke(0.6.dp, palette.border),
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (idx == 0) "prod-box" else "dev-mac", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                        Text(if (idx == 0) "MOSH" else "HERDR", fontSize = 8.5.sp, fontFamily = JetBrainsMonoFamily, color = accentColor)
                                    }
                                    Text("$ git status", fontSize = 9.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                                    Text("On branch main", fontSize = 9.sp, fontFamily = JetBrainsMonoFamily, color = StatusColors.Done)
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(StatusColors.Blocked))
                                Text("Needs you · Run test suite", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                CompactBadge("Allow", StatusColors.Done)
                                CompactBadge("Deny", StatusColors.Blocked)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(StatusColors.Working))
                            Text("Working · Refactoring transport layer", fontSize = 10.sp, color = palette.mutedFg)
                        }
                    }
                }
            }

            Text(subtitle, fontSize = 12.5.sp, lineHeight = 17.5.sp, color = palette.mutedFg)
        }
    }
}

@Composable
private fun OnboardingForkCard(
    badge: String,
    title: String,
    body: String,
    meta: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(0.9.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
                }
                CompactBadge(label = badge, tint = tint)
            }
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
            Text(body, fontSize = 13.sp, lineHeight = 18.sp, color = palette.mutedFg)
            Text(meta, fontSize = 11.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
        }
    }
}

@Composable
private fun EasyPairInlineBody(
    sshKeys: List<SshKeyRecord>,
    onGenerateKey: (String, String) -> SshKeyRecord,
    onPairedHost: (HostProfile) -> Unit,
    onSwitchManual: () -> Unit,
    onToast: (String) -> Unit,
) {
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current
    var rawUri by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf<String?>(null) }

    val activeKey = sshKeys.firstOrNull()
    val setupCommand = remember(activeKey) {
        if (activeKey != null) {
            "mkdir -p ~/.ssh && echo '${activeKey.publicKeyOpenSsh}' >> ~/.ssh/authorized_keys && hc status"
        } else {
            "hc status || ssh -V"
        }
    }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        val parsed = HostUriParser.parse(contents)
        if (parsed != null) {
            val attached = if (parsed.keyId == null && activeKey != null) {
                parsed.copy(keyId = activeKey.id, authMethod = AuthMethod.SSH_KEY, isPaired = true)
            } else parsed.copy(isPaired = true)
            onPairedHost(attached)
        } else {
            parseError = "That QR code is not a valid Herdr or SSH pairing payload."
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("STEP 3 · EASY PAIR", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, color = palette.sidebarGreen)
        Text("Pair with QR or URI", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = palette.fg)
        Text(
            "Install your phone's SSH key on your computer or scan a Herdr pairing QR code.",
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = palette.mutedFg,
        )

        // Generate phone SSH key prompt if none exists yet
        if (activeKey == null) {
            InsetCard(borderColor = palette.accent.copy(alpha = 0.4f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Create a device SSH key", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text("Ed25519 key stored in hardware-backed Android Keystore.", fontSize = 11.5.sp, color = palette.mutedFg)
                    }
                    Button(
                        onClick = { onGenerateKey("herdr-android-ed25519", "ED25519") },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Generate", fontSize = 12.sp) }
                }
            }
        } else {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Run on your computer", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(setupCommand))
                            onToast("Copied setup command")
                        }) { Text("Copy", fontSize = 12.sp) }
                    }
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = palette.terminalBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = setupCommand,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = palette.fg,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                qrScanner.launch(
                    ScanOptions().apply {
                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        setPrompt("Scan Herdr / SSH Pairing QR Code")
                        setBeepEnabled(false)
                        setOrientationLocked(false)
                    }
                )
            },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(13.dp),
        ) {
            Icon(HcIcons.QrCode, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Scan QR Code", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        }

        InsetCard {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Or paste pairing URI / user@host", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                OutlinedTextField(
                    value = rawUri,
                    onValueChange = { rawUri = it; parseError = null },
                    placeholder = { Text("herdr://pair?host=10.0.0.5&user=dev or dev@host", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                parseError?.let { Text(it, fontSize = 11.5.sp, color = StatusColors.Blocked) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onSwitchManual, modifier = Modifier.weight(1f)) {
                        Text("Manual SSH", fontSize = 12.5.sp)
                    }
                    Button(
                        onClick = {
                            val parsed = HostUriParser.parse(rawUri)
                            if (parsed != null) {
                                val attached = if (parsed.keyId == null && activeKey != null) {
                                    parsed.copy(keyId = activeKey.id, authMethod = AuthMethod.SSH_KEY, isPaired = true)
                                } else parsed.copy(isPaired = true)
                                onPairedHost(attached)
                            } else {
                                parseError = "Invalid host URI or user@host format."
                            }
                        },
                        enabled = rawUri.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Pair & Verify", fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingSshSetupBody(
    sshKeys: List<SshKeyRecord>,
    bonjourServers: List<DiscoveredSshServer>,
    isScanningLan: Boolean,
    onToggleLanScan: () -> Unit,
    onGenerateKey: (String, String) -> SshKeyRecord,
    onContinue: (HostProfile) -> Unit,
) {
    val palette = LocalHcPalette.current
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("root") }
    var authMethod by remember { mutableStateOf(if (sshKeys.isNotEmpty()) AuthMethod.SSH_KEY else AuthMethod.PASSWORD) }
    var selectedKeyId by remember { mutableStateOf(sshKeys.firstOrNull()?.id) }
    var password by remember { mutableStateOf("") }
    var transport by remember { mutableStateOf(TransportMode.AUTO) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("STEP 3 · SSH CONNECTION", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, color = palette.previewBlue)
        Text("Add your server", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = palette.fg)

        // Bonjour discovery pill
        Surface(
            onClick = onToggleLanScan,
            shape = RoundedCornerShape(12.dp),
            color = palette.previewBlue.copy(alpha = 0.12f),
            border = BorderStroke(0.85.dp, palette.previewBlue.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(HcIcons.Wifi, null, tint = palette.previewBlue, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (isScanningLan) "Scanning local Wi-Fi for SSH servers…" else "Discover local SSH servers (Bonjour)",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.previewBlue,
                    )
                }
                if (isScanningLan) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.previewBlue)
                }
            }
        }

        if (bonjourServers.isNotEmpty()) {
            InsetCard {
                bonjourServers.forEachIndexed { idx, srv ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                name = srv.serviceName
                                host = srv.hostAddress
                                port = srv.port.toString()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(srv.serviceName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            Text("${srv.hostAddress}:${srv.port}", fontSize = 11.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                        }
                        Text("Use", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    }
                    if (idx < bonjourServers.lastIndex) HorizontalDivider(color = palette.border)
                }
            }
        }

        InsetCard {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; error = null },
                    label = { Text("Hostname or IP (LAN / Tailscale / VPS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f),
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nickname (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Authentication", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(AuthMethod.SSH_KEY to "SSH Key", AuthMethod.PASSWORD to "Password").forEach { (m, lbl) ->
                        val active = authMethod == m
                        Surface(
                            onClick = { authMethod = m },
                            shape = RoundedCornerShape(9.dp),
                            color = if (active) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                            border = BorderStroke(0.85.dp, if (active) palette.accent else palette.border),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                Text(lbl, fontSize = 12.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.accent else palette.fg)
                            }
                        }
                    }
                }

                if (authMethod == AuthMethod.PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (optional — can prompt on connect)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    if (sshKeys.isEmpty()) {
                        OutlinedButton(
                            onClick = {
                                val created = onGenerateKey("herdr-ed25519", "ED25519")
                                selectedKeyId = created.id
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(HcIcons.Key, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Generate Ed25519 SSH Key", fontSize = 12.5.sp)
                        }
                    } else {
                        sshKeys.forEach { k ->
                            val sel = selectedKeyId == k.id
                            Surface(
                                onClick = { selectedKeyId = k.id },
                                shape = RoundedCornerShape(9.dp),
                                color = if (sel) palette.accent.copy(alpha = 0.12f) else palette.appBg,
                                border = BorderStroke(0.8.dp, if (sel) palette.accent else palette.border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("${k.name} (${k.algorithm})", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                                    if (sel) Icon(HcIcons.Check, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }

                error?.let { Text(it, fontSize = 11.5.sp, color = StatusColors.Blocked) }

                Button(
                    onClick = {
                        val cleanHost = host.trim()
                        val cleanUser = username.trim()
                        val parsedPort = port.toIntOrNull() ?: 22
                        if (cleanHost.isEmpty()) {
                            error = "Hostname or IP is required."
                            return@Button
                        }
                        if (cleanUser.isEmpty()) {
                            error = "Username is required."
                            return@Button
                        }
                        if (parsedPort !in 1..65535) {
                            error = "Port must be between 1 and 65535."
                            return@Button
                        }
                        onContinue(
                            HostProfile(
                                name = name.trim().ifBlank { cleanHost },
                                host = cleanHost,
                                port = parsedPort,
                                username = cleanUser,
                                transport = transport,
                                authMethod = authMethod,
                                keyId = if (authMethod == AuthMethod.SSH_KEY) selectedKeyId else null,
                                password = if (authMethod == AuthMethod.PASSWORD) password else "",
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Save & Verify Connection", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun OnboardingVerifyBody(
    host: HostProfile?,
    testState: HostTestStatus,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("STEP 4 · VERIFY & SECURE", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, color = palette.accent)
        Text(
            text = when (testState) {
                is HostTestStatus.Success -> "Ready to connect"
                is HostTestStatus.Failed -> "Could not verify yet"
                else -> "Checking ${host?.displayName ?: "host"}…"
            },
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = palette.fg,
        )

        InsetCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                VerifyCheckRow(
                    title = "SSH Sign-in & Host Key Pin",
                    subtitle = when (testState) {
                        is HostTestStatus.Testing -> "Connecting to ${host?.targetLabel ?: ""}…"
                        is HostTestStatus.Success -> "Authenticated · ${testState.rttMs}ms RTT · TOFU fingerprint pinned"
                        is HostTestStatus.Failed -> testState.message
                        HostTestStatus.Idle -> "Waiting to start probe"
                    },
                    state = testState,
                )
                HorizontalDivider(color = palette.border)
                val caps = (testState as? HostTestStatus.Success)?.capabilities
                VerifyCheckRow(
                    title = "Herdr Core & Multiplexers",
                    subtitle = when {
                        testState is HostTestStatus.Testing -> "Probing hc, mosh-server, and tmux…"
                        caps != null -> buildList {
                            if (caps.hasHerdr) add("herdr-core")
                            if (caps.hasMosh) add("mosh-server")
                            if (caps.hasTmux) add("tmux")
                            if (caps.hasTailscaleSsh) add("tailscale-ssh")
                            if (caps.hasEt) add("etterminal")
                        }.ifEmpty { listOf("Standard SSH PTY") }.joinToString(" · ")
                        else -> "Will fall back automatically to SSH PTY"
                    },
                    state = testState,
                )
            }
        }

        if (testState is HostTestStatus.Failed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Edit Host") }
                Button(onClick = onRetry, modifier = Modifier.weight(1f)) { Text("Retry Check") }
            }
        }
    }
}

@Composable
private fun VerifyCheckRow(
    title: String,
    subtitle: String,
    state: HostTestStatus,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (state) {
            HostTestStatus.Testing -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent)
            is HostTestStatus.Success -> Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(StatusColors.Done.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { Icon(HcIcons.Check, null, tint = StatusColors.Done, modifier = Modifier.size(13.dp)) }
            is HostTestStatus.Failed -> Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(StatusColors.Blocked.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { Icon(HcIcons.Close, null, tint = StatusColors.Blocked, modifier = Modifier.size(13.dp)) }
            HostTestStatus.Idle -> Box(Modifier.size(20.dp).clip(CircleShape).background(palette.border))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
            Text(subtitle, fontSize = 12.sp, color = palette.mutedFg)
        }
    }
}

@Composable
private fun OnboardingNotifyBody(
    host: HostProfile?,
    notificationsRequested: Boolean,
    onEnableNotifications: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("STEP 5 · NOTIFICATIONS", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, color = palette.accent)
        Text("Know when agents need you", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = palette.fg)
        Text(
            "Get notified when an agent asks for approval or finishes a long run — even while your phone is locked.",
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = palette.mutedFg,
        )

        // Notification preview card
        InsetCard(borderColor = palette.accent.copy(alpha = 0.4f)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(palette.accent),
                            contentAlignment = Alignment.Center,
                        ) { Icon(HcIcons.Bell, null, tint = palette.onAccent, modifier = Modifier.size(13.dp)) }
                        Text("Herdr · ${host?.displayName ?: "workstation"}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    }
                    Text("now", fontSize = 11.sp, color = palette.mutedFg)
                }
                Text("Agent needs approval", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Text("Waiting to run tests and commit changes on main.", fontSize = 12.5.sp, color = palette.mutedFg)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactBadge("Approve", StatusColors.Done)
                    CompactBadge("Deny", StatusColors.Blocked)
                }
            }
        }

        Button(
            onClick = onEnableNotifications,
            enabled = !notificationsRequested,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent.copy(alpha = 0.18f), contentColor = palette.accent),
        ) {
            Icon(HcIcons.Bell, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (notificationsRequested) "Notifications Configured" else "Turn On Notifications",
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
