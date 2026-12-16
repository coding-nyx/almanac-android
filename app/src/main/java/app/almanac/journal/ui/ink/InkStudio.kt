package app.almanac.journal.ui.ink

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ink.InkStroke
import app.almanac.journal.ui.theme.AlmanacInkPalette
import app.almanac.journal.ui.theme.LocalAlmanacExtras

@Composable
fun InkStudio(
    strokes: List<InkStroke>,
    darkPaper: Boolean,
    oledPaper: Boolean = false,
    hasTranscript: Boolean,
    isTranscriptStale: Boolean,
    isTranscribing: Boolean,
    transcriptionProgressText: String? = null,
    onStrokesChanged: (List<InkStroke>) -> Unit,
    onTranscribeClick: () -> Unit,
    onOpenTranscriptClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extras = LocalAlmanacExtras.current
    var colorToken by remember { mutableStateOf(InkColorToken.INK) }
    var strokeWidth by remember { mutableFloatStateOf(3.5f) }
    var eraser by remember { mutableStateOf(false) }
    var fingerDraw by remember { mutableStateOf(false) }
    var canUndoState by remember { mutableStateOf(false) }
    var canRedoState by remember { mutableStateOf(false) }
    var zoomScaleState by remember { mutableFloatStateOf(1f) }
    var canvasRef by remember { mutableStateOf<InkCanvasView?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = !eraser,
                    onClick = { eraser = false },
                    label = { Text("Pen") },
                    leadingIcon = { Icon(Icons.Default.Create, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = eraser,
                    onClick = { eraser = true },
                    label = { Text("Eraser") },
                    leadingIcon = { Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )

                Spacer(Modifier.width(4.dp))

                InkColorToken.entries.forEach { token ->
                    val swatch = AlmanacInkPalette.resolve(token, darkPaper)
                    val selected = !eraser && colorToken == token
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            )
                            .clickable {
                                colorToken = token
                                eraser = false
                            }
                            .semantics { contentDescription = "Ink color ${token.wireName}" },
                    )
                }

                Spacer(Modifier.width(4.dp))

                listOf("Fine" to 2.2f, "Med" to 3.5f, "Bold" to 6.0f).forEach { (label, w) ->
                    val selected = strokeWidth == w
                    FilterChip(
                        selected = selected,
                        onClick = { strokeWidth = w },
                        label = { Text(label) },
                    )
                }

                IconButton(onClick = { canvasRef?.undo() }, enabled = canUndoState) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                }
                IconButton(onClick = { canvasRef?.redo() }, enabled = canRedoState) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                }

                FilterChip(
                    selected = fingerDraw,
                    onClick = { fingerDraw = !fingerDraw },
                    label = { Text("Finger") },
                    leadingIcon = { Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )

                if (zoomScaleState > 1.01f) {
                    AssistChip(
                        onClick = { canvasRef?.resetZoom() },
                        label = { Text("Reset ${(zoomScaleState * 100).toInt()}%") },
                    )
                }

                if (strokes.isNotEmpty()) {
                    AssistChip(
                        onClick = onTranscribeClick,
                        enabled = !isTranscribing,
                        label = {
                            if (isTranscribing) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Text(transcriptionProgressText ?: "Transcribing…")
                                }
                            } else {
                                Text("Transcribe")
                            }
                        },
                        leadingIcon = {
                            if (!isTranscribing) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        },
                    )
                }

                if (hasTranscript || strokes.isNotEmpty()) {
                    TextButton(onClick = onOpenTranscriptClick) {
                        Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Transcript")
                        if (isTranscriptStale) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(extras.warn),
                            )
                        }
                    }
                }
            }
        }

        Surface(
            color = extras.canvas,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1000f / 1400f)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val view = InkCanvasView(ctx)
                    canvasRef = view
                    view.onStrokesChanged = onStrokesChanged
                    view.onHistoryChanged = { u, r ->
                        canUndoState = u
                        canRedoState = r
                    }
                    view.onZoomChanged = { z ->
                        zoomScaleState = z
                    }
                    view.setStrokes(strokes)
                    view
                },
                update = { view ->
                    canvasRef = view
                    view.colorToken = colorToken
                    view.strokeWidth = strokeWidth
                    view.eraser = eraser
                    view.stylusOnly = !fingerDraw
                    view.darkPaper = darkPaper
                    view.oledPaper = oledPaper
                    view.setStrokes(strokes)
                },
            )
        }
    }
}
