package app.almanac.journal.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.almanac.journal.reminders.CheckInReminders
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.security.findActivity
import app.almanac.journal.ui.theme.AppearancePrefs
import app.almanac.journal.ui.theme.LocalAlmanacExtras
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context.findActivity() as? FragmentActivity
    val extras = LocalAlmanacExtras.current
    var showTimePicker by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportMarkdownToUri(uri)
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.saveReminder(true, state.reminderSettings.hour, state.reminderSettings.minute)
        } else {
            viewModel.saveReminder(false, state.reminderSettings.hour, state.reminderSettings.minute)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        state.statusBanner?.let { banner ->
            item(key = "banner") {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(banner, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::clearBanner) { Text("Dismiss") }
                    }
                }
            }
        }

        item(key = "hub_sync") {
            SettingsCard(title = "Almanac Hub & Sync") {
                OutlinedTextField(
                    value = state.hubBaseUrl,
                    onValueChange = viewModel::updateHubUrl,
                    label = { Text("Hub Base URL") },
                    placeholder = { Text("https://hub.mullet-pantone.ts.net/almanac/journal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.bearerToken,
                    onValueChange = viewModel::updateBearerToken,
                    label = { Text("Bearer Token (optional on Tailnet)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Background sync enabled", style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = state.syncEnabled,
                        onCheckedChange = viewModel::updateSyncEnabled,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = viewModel::testConnection,
                        enabled = state.connectionStatus != ConnectionStatus.Testing,
                    ) {
                        Text(if (state.connectionStatus == ConnectionStatus.Testing) "Testing…" else "Test Connection")
                    }
                    Button(
                        onClick = viewModel::syncNow,
                        enabled = !state.isSyncing,
                    ) {
                        Text(if (state.isSyncing) "Syncing…" else "Sync Now")
                    }
                }

                state.connectionDetail?.let { detail ->
                    val statusColor = when (state.connectionStatus) {
                        ConnectionStatus.Connected -> extras.positive
                        ConnectionStatus.AuthFailed, ConnectionStatus.Failed -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(detail, style = MaterialTheme.typography.labelMedium, color = statusColor)
                }

                val lastSyncedText = state.syncState?.lastSyncedAt?.let { ms ->
                    val fmt = DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault())
                    "Last synced: ${fmt.format(Instant.ofEpochMilli(ms))}"
                } ?: "Never synced"
                Text(
                    text = "$lastSyncedText · Pending mutations: ${state.outboxCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.syncState?.lastError?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        item(key = "appearance") {
            SettingsCard(title = "Appearance") {
                val modes = listOf(
                    AppearancePrefs.Mode.SYSTEM to "System",
                    AppearancePrefs.Mode.LIGHT to "Paper",
                    AppearancePrefs.Mode.DARK to "Obsidian",
                    AppearancePrefs.Mode.OLED to "OLED",
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = state.appearanceMode == mode,
                            onClick = { viewModel.setAppearanceMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                        ) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }
        }

        item(key = "privacy_lock") {
            SettingsCard(title = "Privacy & Security") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Biometric App Lock", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Fail-closed gate + FLAG_SECURE screen protection",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.lockState.enabled,
                        onCheckedChange = { wantEnable ->
                            if (activity != null) {
                                viewModel.toggleBiometricLock(activity, wantEnable)
                            }
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Allow device PIN/pattern fallback", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.lockState.allowDeviceCredential,
                        onCheckedChange = viewModel::setAllowDeviceCredential,
                    )
                }
            }
        }

        item(key = "reminders") {
            SettingsCard(title = "Daily Check-In Reminder") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Daily reminder", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Generic private notification at %02d:%02d".format(
                                state.reminderSettings.hour,
                                state.reminderSettings.minute,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.reminderSettings.enabled,
                        onCheckedChange = { wantEnable ->
                            if (wantEnable && CheckInReminders.needsNotificationPermission(context)) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.saveReminder(
                                    wantEnable,
                                    state.reminderSettings.hour,
                                    state.reminderSettings.minute,
                                )
                            }
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showTimePicker = true }) {
                        Text("Change Time")
                    }
                    if (!CheckInReminders.notificationsAllowed(context) && state.reminderSettings.enabled) {
                        TextButton(onClick = {
                            context.startActivity(CheckInReminders.notificationSettingsIntent(context))
                        }) {
                            Text("Notification Settings")
                        }
                    }
                }
            }
        }

        item(key = "transcription") {
            SettingsCard(title = "Handwriting Recognition") {
                Text(
                    text = if (state.transcriptionConsent) {
                        "On-device ML Kit recognition is enabled."
                    } else {
                        "ML Kit recognition is off until you opt in from the Ink Studio."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.transcriptionConsent) {
                    OutlinedButton(onClick = viewModel::revokeTranscriptionConsent) {
                        Text("Revoke Recognition Consent")
                    }
                }
            }
        }

        item(key = "export") {
            SettingsCard(title = "Export") {
                Text(
                    text = "Export all active journal entries and transcripts into a single UTF-8 Markdown file.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        exportLauncher.launch("almanac-journal-${LocalDate.now()}.md")
                    },
                ) {
                    Text("Export Readable Markdown")
                }
            }
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = state.reminderSettings.hour,
            initialMinute = state.reminderSettings.minute,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Check-in time") },
            text = {
                SecureWindowEffect(enabled = state.lockState.enabled)
                TimePicker(state = pickerState)
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveReminder(state.reminderSettings.enabled, pickerState.hour, pickerState.minute)
                        showTimePicker = false
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            content()
        }
    }
}
