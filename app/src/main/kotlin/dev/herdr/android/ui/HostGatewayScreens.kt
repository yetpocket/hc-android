package dev.herdr.android.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.herdr.android.state.HostGatewayState
import dev.herdr.core.herdr.DiffParser
import dev.herdr.core.transport.RemoteFileEntry

/**
 * Git Diff Viewer (aligned with Herdr Changes mod).
 */
@Composable
fun DiffViewerScreen(
    gateway: HostGatewayState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expandedPaths by remember { mutableStateOf(setOf<String>()) }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Git Diff (${gateway.diffFiles.size} files)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedButton(onClick = onRefresh) {
                Text(if (gateway.diffLoading) "Loading…" else "Refresh", fontSize = 12.sp)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        gateway.diffError?.let { err ->
            Text(err, color = StatusColors.Blocked, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
        }

        if (gateway.diffFiles.isEmpty() && !gateway.diffLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Working tree clean (no unstaged diff)", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(gateway.diffFiles, key = { it.path }) { fileDiff ->
                    val expanded = expandedPaths.isEmpty() || fileDiff.path in expandedPaths
                    FileDiffCard(
                        file = fileDiff,
                        expanded = expanded,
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
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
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
                    val statusColor = when (file.status) {
                        "A" -> StatusColors.Done
                        "D" -> StatusColors.Blocked
                        else -> StatusColors.Working
                    }
                    Text(
                        text = file.status,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMonoFamily,
                        color = statusColor,
                    )
                    Text(
                        text = file.path,
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMonoFamily,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "+${file.additions} -${file.deletions}",
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = StatusColors.Done,
                )
            }

            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp)
                ) {
                    file.hunks.forEach { hunk ->
                        Text(
                            text = hunk.header,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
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
                                text = "$lineNum $prefix ${line.text}",
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = when (line.kind) {
                                    DiffParser.LineKind.ADDED -> StatusColors.Done
                                    DiffParser.LineKind.REMOVED -> StatusColors.Blocked
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(rowBg)
                                    .padding(horizontal = 8.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Remote SFTP File Browser & Upload Screen (aligned with Herdr Files).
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
    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Remote Files (SFTP)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = gateway.currentPath,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    val parent = gateway.currentPath.trimEnd('/').substringBeforeLast('/', "/")
                    onNavigatePath(parent.ifEmpty { "/" })
                }) { Text("↑ Up", fontSize = 11.sp) }
                Button(onClick = onUploadFile) { Text("Upload", fontSize = 11.sp) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (gateway.previewFilePath != null) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = gateway.previewFilePath,
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onClosePreview) { Text("Back", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    Text(
                        text = gateway.previewFileContent.orEmpty(),
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMonoFamily,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(gateway.files, key = { it.fullPath }) { entry ->
                    Surface(
                        onClick = { onOpenEntry(entry) },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${if (entry.isDirectory) "📁" else "📄"} ${entry.name}",
                                fontSize = 13.sp,
                                fontFamily = JetBrainsMonoFamily,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (entry.isDirectory) "dir" else formatBytes(entry.sizeBytes),
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Embedded Web Preview Browser over SSH Local Port Forwarding.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPreviewScreen(
    gateway: HostGatewayState,
    onStartForward: (remotePort: Int) -> Unit,
    onStopForward: (localPort: Int) -> Unit,
    onUrlChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var portInput by remember { mutableStateOf("3000") }
    var urlInput by remember(gateway.webPreviewUrl) { mutableStateOf(gateway.webPreviewUrl) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit) },
                    label = { Text("Remote Port", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.width(120.dp),
                )
                Button(onClick = { portInput.toIntOrNull()?.let(onStartForward) }) {
                    Text("Forward", fontSize = 12.sp)
                }
                listOf(3000, 5173, 8080).forEach { preset ->
                    Surface(
                        onClick = { portInput = preset.toString(); onStartForward(preset) },
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Text(
                            text = ":$preset",
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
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
                            shape = RoundedCornerShape(6.dp),
                            color = StatusColors.Done.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = "127.0.0.1:${fwd.localPort} → :${fwd.remotePort} ×",
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = StatusColors.Done,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    label = { Text("Preview URL", fontSize = 11.sp) },
                )
                OutlinedButton(onClick = {
                    onUrlChange(urlInput)
                    webViewRef?.loadUrl(urlInput)
                }) { Text("Go", fontSize = 12.sp) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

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
