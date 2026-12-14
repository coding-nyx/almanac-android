package app.almanac.journal.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.ui.theme.LocalAlmanacExtras

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscriptSheet(
    transcriptText: String?,
    isStale: Boolean,
    isRunning: Boolean,
    lockEnabled: Boolean,
    hasStrokes: Boolean,
    onSaveTranscript: (String) -> Unit,
    onReTranscribe: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    var draft by remember(transcriptText) { mutableStateOf(transcriptText.orEmpty()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SecureWindowEffect(enabled = lockEnabled)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Handwriting Transcript",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (isStale) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = extras.warn)
                        Text(
                            text = "Ink changed since this transcript was created. Re-transcribe or edit manually.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 5,
                maxLines = 10,
                label = { Text("Transcript text") },
                placeholder = { Text("No transcript yet. Tap Recognize or type manually.") },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (hasStrokes) {
                    OutlinedButton(
                        onClick = onReTranscribe,
                        enabled = !isRunning,
                    ) {
                        Text(if (isRunning) "Recognizing…" else "Re-transcribe")
                    }
                } else {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                Button(
                    onClick = {
                        onSaveTranscript(draft)
                        onDismiss()
                    },
                ) {
                    Text("Save transcript")
                }
            }
        }
    }
}

@Composable
fun MlKitConsentDialog(
    lockEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("On-device handwriting recognition") },
        text = {
            SecureWindowEffect(enabled = lockEnabled)
            Text(
                "Almanac can download Google ML Kit's on-device English digital ink model (~20 MB) to convert your strokes into searchable text. Recognition runs on this device, and you can revoke consent anytime in Settings.",
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Enable & Transcribe")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not now")
            }
        },
    )
}

@Composable
fun ReplaceTranscriptConfirmDialog(
    lockEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Replace existing transcript?") },
        text = {
            SecureWindowEffect(enabled = lockEnabled)
            Text("Running recognition again will replace your current transcript text with a new pass over the ink strokes.")
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Replace")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
