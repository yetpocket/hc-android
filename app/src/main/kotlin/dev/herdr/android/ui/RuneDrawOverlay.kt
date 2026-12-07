package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.core.terminal.GestureRune
import dev.herdr.core.terminal.RuneStrokeRecognizer
import dev.herdr.core.terminal.StrokePoint
import java.util.UUID

/**
 * Full-screen translucent Draw-Rune Gesture Overlay (also triggerable via Volume Down key).
 * Supports recognizing built-in + custom unistroke gestures AND recording new custom runes.
 */
@Composable
fun RuneDrawOverlay(
    runes: List<GestureRune>,
    onRecognized: (GestureRune) -> Unit,
    onSaveCustomRune: (GestureRune) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val points = remember { mutableStateListOf<StrokePoint>() }
    var recordMode by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newSeq by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Draw a Rune: Z (Zoom) · S (Split) · C (^C) · L (Clear) · M (Mic) · V (Paste)") }

    val strokeColor = palette.accent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(runes, recordMode) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            points.clear()
                            points += StrokePoint(offset.x, offset.y)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            points += StrokePoint(change.position.x, change.position.y)
                        },
                        onDragEnd = {
                            if (!recordMode) {
                                val match = RuneStrokeRecognizer.recognize(points.toList(), runes)
                                if (match != null) {
                                    statusText = "Matched ${match.rune.name} → ${match.rune.actionLabel} (${(match.score * 100).toInt()}%)"
                                    onRecognized(match.rune)
                                    onDismiss()
                                } else {
                                    statusText = "No rune matched — try again or tap + Record"
                                }
                            } else {
                                statusText = "Captured ${points.size} points — enter name & command below"
                            }
                        },
                    )
                }
        ) {
            if (points.size >= 2) {
                val path = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 1 until points.size) {
                        lineTo(points[i].x, points[i].y)
                    }
                }
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawCircle(color = strokeColor, radius = 10f, center = Offset(points.first().x, points.first().y))
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surface.copy(alpha = 0.95f),
            border = BorderStroke(0.9.dp, palette.border),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(HcIcons.Draw, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (recordMode) "Record Custom Rune" else "Draw Gesture Rune",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.fg,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { recordMode = !recordMode; points.clear() }) {
                            Text(if (recordMode) "Recognize" else "+ Record", fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = onDismiss) { Text("Close", fontSize = 11.sp) }
                    }
                }
                Text(statusText, fontSize = 11.5.sp, color = palette.mutedFg)
            }
        }

        if (recordMode) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(0.9.dp, palette.border),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(14.dp),
            ) {
                Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Rune Name (e.g. Deploy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newSeq, onValueChange = { newSeq = it }, label = { Text("Terminal Command (\\r for Enter)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        enabled = points.size >= 4 && newName.isNotBlank() && newSeq.isNotBlank(),
                        onClick = {
                            val expanded = newSeq.replace("\\r", "\r").replace("\\n", "\n")
                            onSaveCustomRune(
                                GestureRune(
                                    id = UUID.randomUUID().toString(),
                                    name = newName.trim(),
                                    actionLabel = newSeq.trim(),
                                    actionKey = "seq:$expanded",
                                    points = points.toList(),
                                )
                            )
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save Gesture Rune") }
                }
            }
        }
    }
}
