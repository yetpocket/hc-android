package dev.herdr.android.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import dev.herdr.android.state.HostGatewayState
import dev.herdr.core.herdr.DiffParser
import dev.herdr.core.transport.RemoteFileEntry

/**
 * Integrated Code Review & Files viewer:
 * - Segmented `Changes` (Git Diff with per-file Stage `+` and Discard `↺`) | `Files` (SFTP browser)
 */
@Composable
fun DiffViewerScreen(
    gateway: HostGatewayState,
    onRefresh: () -> Unit,
    onStageFile: (String) -> Unit = {},
    onDiscardFile: (String) -> Unit = {},
    onNavigatePath: (String) -> Unit = {},
    onOpenEntry: (RemoteFileEntry) -> Unit = {},
    onClosePreview: () -> Unit = {},
    onUploadFile: () -> Unit = {},
    initialTab: Int = 0,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var expandedPaths by remember { mutableStateOf(setOf<String>()) }

    val totalAdditions = gateway.diffFiles.sumOf { it.additions }
    val totalDeletions = gateway.diffFiles.sumOf { it.deletions }

    Column(modifier = modifier.fillMaxSize().background(palette.appBg)) {
        // Segmented Changes | Files top strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.appBg,
                border = BorderStroke(0.8.dp, palette.border),
            ) {
                Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    ReviewTabPill("Changes (${gateway.diffFiles.size})", activeTab == 0) { activeTab = 0 }
                    ReviewTabPill("Files", activeTab == 1) { activeTab = 1 }
                }
            }

            if (activeTab == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (gateway.diffFiles.isNotEmpty()) {
                        Text(
                            text = "+$totalAdditions -$totalDeletions",
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = StatusColors.Done,
                        )
                    }
                    Surface(
                        onClick = onRefresh,
                        shape = CircleShape,
                        color = palette.appBg,
                        border = BorderStroke(0.8.dp, palette.border),
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(HcIcons.Refresh, "Refresh", tint = palette.fg, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            } else {
                Surface(
                    onClick = onUploadFile,
                    shape = RoundedCornerShape(9.dp),
                    color = palette.accent.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, palette.accent.copy(alpha = 0.4f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(HcIcons.Upload, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text("Upload", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    }
                }
            }
        }
        HorizontalDivider(color = palette.border)

        if (activeTab == 1) {
            FileBrowserBody(
                gateway = gateway,
                onNavigatePath = onNavigatePath,
                onOpenEntry = onOpenEntry,
                onClosePreview = onClosePreview,
                onUploadFile = onUploadFile,
            )
            return
        }

        gateway.diffError?.let { err ->
            Text(err, color = StatusColors.Blocked, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
        }

        if (gateway.diffFiles.isEmpty() && !gateway.diffLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(HcIcons.Check, null, tint = StatusColors.Done, modifier = Modifier.size(26.dp))
                        Text("Working tree clean", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text("No pending uncommitted changes in active space.", fontSize = 12.sp, color = palette.mutedFg)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(gateway.diffFiles, key = { it.path }) { fileDiff ->
                    val expanded = expandedPaths.isEmpty() || fileDiff.path in expandedPaths
                    val staged = fileDiff.path in gateway.stagedDiffPaths
                    FileDiffCard(
                        file = fileDiff,
                        staged = staged,
                        expanded = expanded,
                        onStage = { onStageFile(fileDiff.path) },
                        onDiscard = { onDiscardFile(fileDiff.path) },
                        onToggle = {
                            expandedPaths = if (fileDiff.path in expandedPaths) {
                                expandedPaths - fileDiff.path
                            } else {
                                expandedPaths + fileDiff.path
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FileDiffCard(
    file: DiffParser.FileDiff,
    staged: Boolean,
    expanded: Boolean,
    onStage: () -> Unit,
    onDiscard: () -> Unit,
    onToggle: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val statusColor = when (file.status) {
        "A" -> StatusColors.Done
        "D" -> StatusColors.Blocked
        else -> palette.diffOrange
    }

    InsetCard(borderColor = if (staged) StatusColors.Done.copy(alpha = 0.5f) else palette.border) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                CompactBadge(label = file.status, tint = statusColor)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.path.substringAfterLast('/'),
                        fontSize = 13.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = file.path.substringBeforeLast('/', "."),
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.subtleFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "+${file.additions}",
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = StatusColors.Done,
                )
                if (file.deletions > 0) {
                    Text(
                        text = "-${file.deletions}",
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = StatusColors.Blocked,
                    )
                }
                // Discard button
                Surface(
                    onClick = onDiscard,
                    shape = RoundedCornerShape(7.dp),
                    color = palette.appBg,
                    border = BorderStroke(0.75.dp, palette.border),
                    modifier = Modifier.size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(HcIcons.Undo, "Discard changes", tint = StatusColors.Blocked, modifier = Modifier.size(13.dp))
                    }
                }
                // Stage (+) button
                Surface(
                    onClick = onStage,
                    shape = RoundedCornerShape(7.dp),
                    color = if (staged) StatusColors.Done else palette.appBg,
                    border = BorderStroke(0.75.dp, if (staged) StatusColors.Done else palette.border),
                    modifier = Modifier.size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (staged) HcIcons.Check else HcIcons.Plus,
                            contentDescription = "Stage file",
                            tint = if (staged) Color(0xFF0E1015) else StatusColors.Done,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }

        if (expanded) {
            HorizontalDivider(color = palette.border)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.terminalBg)
                    .horizontalScroll(rememberScrollState())
            ) {
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .defaultMinSize(minWidth = 360.dp)
                        .padding(vertical = 6.dp)
                ) {
                file.hunks.forEach { hunk ->
                    Text(
                        text = hunk.header,
                        fontSize = 10.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.accent.copy(alpha = 0.1f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                    hunk.lines.forEach { line ->
                        val rowBg = when (line.kind) {
                            DiffParser.LineKind.ADDED -> StatusColors.Done.copy(alpha = 0.14f)
                            DiffParser.LineKind.REMOVED -> StatusColors.Blocked.copy(alpha = 0.14f)
                            else -> Color.Transparent
                        }
                        val prefix = when (line.kind) {
                            DiffParser.LineKind.ADDED -> "+"
                            DiffParser.LineKind.REMOVED -> "-"
                            else -> " "
                        }
                        val lineNum = (line.newLineNumber ?: line.oldLineNumber)?.toString()?.padStart(4) ?: "    "
                        Text(
                            text = "$lineNum  $prefix ${line.text}",
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = when (line.kind) {
                                DiffParser.LineKind.ADDED -> StatusColors.Done
                                DiffParser.LineKind.REMOVED -> StatusColors.Blocked
                                else -> palette.fg.copy(alpha = 0.88f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(rowBg)
                                .padding(horizontal = 10.dp, vertical = 1.5.dp),
                        )
                    }
                }
                }
            }
        }
    }
}

/**
 * Remote SFTP File Browser & Code Preview Screen.
 */
@Composable
fun FileBrowserScreen(
    gateway: HostGatewayState,
    onNavigatePath: (String) -> Unit,
    onOpenEntry: (RemoteFileEntry) -> Unit,
    onClosePreview: () -> Unit,
    onUploadFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    Column(modifier = modifier.fillMaxSize().background(palette.appBg)) {
        FileBrowserBody(
            gateway = gateway,
            onNavigatePath = onNavigatePath,
            onOpenEntry = onOpenEntry,
            onClosePreview = onClosePreview,
            onUploadFile = onUploadFile,
        )
    }
}

@Composable
private fun FileBrowserBody(
    gateway: HostGatewayState,
    onNavigatePath: (String) -> Unit,
    onOpenEntry: (RemoteFileEntry) -> Unit,
    onClosePreview: () -> Unit,
    onUploadFile: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        // Interactive Breadcrumb Path Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface.copy(alpha = 0.7f))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val segments = gateway.currentPath.trim('/').split('/').filter { it.isNotBlank() }
                Text(
                    text = "/",
                    fontSize = 11.5.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.accent,
                    modifier = Modifier.clickable { onNavigatePath("/") },
                )
                segments.forEachIndexed { idx, seg ->
                    Text("/", fontSize = 11.sp, color = palette.subtleFg)
                    val target = "/" + segments.take(idx + 1).joinToString("/")
                    Text(
                        text = seg,
                        fontSize = 11.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = if (idx == segments.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (idx == segments.lastIndex) palette.fg else palette.accent,
                        modifier = Modifier.clickable { onNavigatePath(target) },
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    onClick = {
                        val parent = gateway.currentPath.trimEnd('/').substringBeforeLast('/', "/")
                        onNavigatePath(parent.ifEmpty { "/" })
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = palette.appBg,
                    border = BorderStroke(0.8.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(HcIcons.ArrowUp, null, tint = palette.mutedFg, modifier = Modifier.size(12.dp))
                        Text("Up", fontSize = 11.sp, color = palette.fg)
                    }
                }
            }
        }
        HorizontalDivider(color = palette.border)

        if (gateway.previewFilePath != null) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = gateway.previewFilePath.substringAfterLast('/'),
                        fontSize = 13.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(gateway.previewFileContent.orEmpty()))
                        }) { Text("Copy", fontSize = 11.sp) }
                        OutlinedButton(onClick = onClosePreview) { Text("Back", fontSize = 11.sp) }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.terminalBg,
                    border = BorderStroke(0.85.dp, palette.border),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    Text(
                        text = gateway.previewFileContent.orEmpty(),
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.fg,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(14.dp),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    InsetCard {
                        gateway.files.forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenEntry(entry) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDirectory) HcIcons.Folder else HcIcons.FileCode,
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) palette.accent else palette.mutedFg,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = entry.name,
                                        fontSize = 13.sp,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = palette.fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = if (entry.isDirectory) "dir" else formatBytes(entry.sizeBytes),
                                        fontSize = 11.sp,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = palette.subtleFg,
                                    )
                                    Icon(HcIcons.ChevronRight, null, tint = palette.subtleFg, modifier = Modifier.size(14.dp))
                                }
                            }
                            if (idx < gateway.files.lastIndex) {
                                HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 42.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * In-App Dev Server Web Preview over SSH Local Port Forwarding.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPreviewScreen(
    gateway: HostGatewayState,
    isConnected: Boolean = false,
    onStartForward: (remotePort: Int) -> Unit,
    onStopForward: (localPort: Int) -> Unit,
    onUrlChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var portInput by remember { mutableStateOf("3000") }
    var urlInput by remember(gateway.webPreviewUrl) { mutableStateOf(gateway.webPreviewUrl) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canWebGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canWebGoBack) {
        webViewRef?.goBack()
        canWebGoBack = webViewRef?.canGoBack() == true
    }

    Column(modifier = modifier.fillMaxSize().background(palette.appBg)) {
        // Running Dev Servers & Browser Address Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live discovered servers + common presets strip
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val discoveredPorts = gateway.discoveredServers.map { it.port to it.processName }
                val presets = if (discoveredPorts.isNotEmpty()) discoveredPorts else listOf(3000 to "Next.js", 5173 to "Vite", 8080 to "API")
                presets.forEach { (preset, label) ->
                    val selected = gateway.activeForwards.any { it.remotePort == preset } || urlInput.contains(":$preset")
                    Surface(
                        onClick = { portInput = preset.toString(); onStartForward(preset) },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) palette.previewBlue.copy(alpha = 0.18f) else palette.appBg,
                        border = BorderStroke(0.8.dp, if (selected) palette.previewBlue else palette.border),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) StatusColors.Done else palette.subtleFg)
                            )
                            Text(
                                text = ":$preset · $label",
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = if (selected) palette.previewBlue else palette.fg,
                            )
                        }
                    }
                }
            }

            if (gateway.activeForwards.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    gateway.activeForwards.forEach { fwd ->
                        Surface(
                            onClick = { onStopForward(fwd.localPort) },
                            shape = RoundedCornerShape(8.dp),
                            color = StatusColors.Done.copy(alpha = 0.15f),
                            border = BorderStroke(0.75.dp, StatusColors.Done.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = "127.0.0.1:${fwd.localPort} → :${fwd.remotePort} ×",
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = StatusColors.Done,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Address Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("http://127.0.0.1:3000", fontSize = 12.sp) },
                )
                Button(
                    onClick = {
                        onUrlChange(urlInput)
                        webViewRef?.loadUrl(urlInput)
                    },
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Go", fontSize = 12.sp) }
            }
        }
        HorizontalDivider(color = palette.border)

        if (!isConnected && gateway.activeForwards.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(palette.previewBlue.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.Globe, null, tint = palette.previewBlue, modifier = Modifier.size(24.dp))
                        }
                        Text("Local Dev Server Tunnel", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                        Text(
                            text = "Connect an SSH or Herdr host and tap any port chip above to tunnel remote localhost dev servers straight into this embedded preview.",
                            fontSize = 12.5.sp,
                            color = palette.mutedFg,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactBadge("SSH -L Tunnel", palette.previewBlue)
                            CompactBadge("127.0.0.1 Only", StatusColors.Done)
                        }
                    }
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return true
                                val scheme = uri.scheme?.lowercase()
                                val host = uri.host?.lowercase()
                                val allowed = scheme == "https" ||
                                    (scheme == "http" && (host == "127.0.0.1" || host == "localhost"))
                                return !allowed
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                canWebGoBack = view?.canGoBack() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                canWebGoBack = view?.canGoBack() == true
                            }
                        }
                        if (isAllowedPreviewUrl(gateway.webPreviewUrl)) {
                            loadUrl(gateway.webPreviewUrl)
                        }
                        webViewRef = this
                    }
                },
                update = { wv ->
                    if (wv.url != gateway.webPreviewUrl && isAllowedPreviewUrl(gateway.webPreviewUrl)) {
                        wv.loadUrl(gateway.webPreviewUrl)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ReviewTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) palette.accent else palette.mutedFg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

private fun isAllowedPreviewUrl(url: String): Boolean {
    val trimmed = url.trim().lowercase()
    return trimmed.startsWith("https://") ||
        trimmed.startsWith("http://127.0.0.1") ||
        trimmed.startsWith("http://localhost")
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    else -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
}
