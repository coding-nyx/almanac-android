package app.almanac.journal.ui.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.sync.SyncMerger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictSheet(
    localTitle: String,
    localBody: String,
    canonicalEntry: EntryEntity?,
    lockEnabled: Boolean,
    onResolve: (ConflictResolution) -> Unit,
    onDismiss: () -> Unit,
) {
    val cleanLocalTitle = localTitle.removeSuffix(" (Conflict copy)").trim()
    val initialMergedTitle = canonicalEntry?.title?.takeIf { it.isNotBlank() } ?: cleanLocalTitle
    val initialMergedBody = if (canonicalEntry != null) {
        SyncMerger.buildCombinedBodyDraft(canonicalEntry.bodyMd, localBody)
    } else {
        localBody
    }

    var showMergeEditor by remember(canonicalEntry?.id, localBody) { mutableStateOf(false) }
    var mergedTitle by remember(initialMergedTitle) { mutableStateOf(initialMergedTitle) }
    var mergedBody by remember(initialMergedBody) { mutableStateOf(initialMergedBody) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SecureWindowEffect(enabled = lockEnabled)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Merge & Resolve Sync Conflict",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Both devices edited overlapping content before syncing. Combine them below or choose which version to keep.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("This copy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(cleanLocalTitle.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium)
                    Text(localBody.ifBlank { "(empty)" }, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (canonicalEntry != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Original synced entry", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        Text(canonicalEntry.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium)
                        Text(canonicalEntry.bodyMd.ifBlank { "(empty)" }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (canonicalEntry != null && showMergeEditor) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Combined Merge Draft", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        OutlinedTextField(
                            value = mergedTitle,
                            onValueChange = { mergedTitle = it },
                            label = { Text("Merged title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = mergedBody,
                            onValueChange = { mergedBody = it },
                            label = { Text("Merged markdown") },
                            minLines = 4,
                            maxLines = 10,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                onResolve(ConflictResolution.MERGE_BOTH(mergedTitle, mergedBody))
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Apply Merged Entry")
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canonicalEntry != null && !showMergeEditor) {
                    Button(
                        onClick = { showMergeEditor = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Combine & Merge Both Versions")
                    }
                }
                OutlinedButton(
                    onClick = {
                        onResolve(ConflictResolution.KEEP_BOTH)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Keep Both as Separate Entries")
                }
                if (canonicalEntry != null) {
                    OutlinedButton(
                        onClick = {
                            onResolve(ConflictResolution.KEEP_THIS_COPY)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Keep This Copy & Replace Original")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            onResolve(ConflictResolution.DISCARD_COPY)
                            onDismiss()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Keep Original & Discard This Copy")
                    }
                }
            }
        }
    }
}
