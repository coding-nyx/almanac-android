package app.almanac.journal.ui.vault

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.almanac.journal.data.DecryptedVaultRecord
import app.almanac.journal.data.VaultCategories
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.security.findActivity
import app.almanac.journal.ui.theme.LocalAlmanacExtras
import app.almanac.journal.vault.VaultField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    viewModel: VaultViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Vault ALWAYS enforces FLAG_SECURE unconditionally (even if global AppLock is disabled).
    SecureWindowEffect(enabled = true)

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context.findActivity() as? FragmentActivity
    val extras = LocalAlmanacExtras.current

    var editingItem by remember { mutableStateOf<DecryptedVaultRecord?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showRotate by remember { mutableStateOf(false) }
    val revealedMap = remember { mutableStateMapOf<String, Boolean>() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Personal Vault",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Zero-Knowledge · AES-256-GCM · Excluded from AI & MCP",
                        style = MaterialTheme.typography.labelSmall,
                        color = extras.accentLock,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.isUnlocked) {
                        IconButton(onClick = { showRotate = true }) {
                            Icon(Icons.Default.Key, contentDescription = "Rotate passphrase")
                        }
                        IconButton(onClick = viewModel::lockVault) {
                            Icon(Icons.Default.Lock, contentDescription = "Lock Vault", tint = extras.accentLock)
                        }
                        Button(
                            onClick = {
                                editingItem = null
                                showEditor = true
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    } else {
                        TextButton(onClick = onNavigateBack) { Text("Back") }
                    }
                }
            }
        }

        state.error?.let { err ->
            item(key = "err") {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::clearBanner) { Text("OK") }
                    }
                }
            }
        }

        state.statusMessage?.let { msg ->
            item(key = "status") {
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
                        Text(msg, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::clearBanner) { Text("OK") }
                    }
                }
            }
        }

        if (state.generatedRecoveryKey != null) {
            item(key = "recovery_banner") {
                RecoveryKeyCard(
                    recoveryKey = state.generatedRecoveryKey!!,
                    onCopy = { copySensitive(context, "Recovery Key", state.generatedRecoveryKey!!) },
                    onAcknowledge = viewModel::acknowledgeRecoveryKey,
                )
            }
        } else if (!state.isInitialized) {
            item(key = "setup") {
                VaultSetupPanel(busy = state.busy, onSetup = viewModel::setupVault)
            }
        } else if (!state.isUnlocked) {
            item(key = "unlock") {
                VaultUnlockPanel(
                    busy = state.busy,
                    biometricEnrolled = state.biometricEnrolled && activity != null,
                    onUnlockPassphrase = viewModel::unlockWithPassphrase,
                    onUnlockRecovery = viewModel::unlockWithRecoveryKey,
                    onBiometricUnlock = {
                        val act = activity ?: return@VaultUnlockPanel
                        val cipher = viewModel.createBiometricDecryptCipher() ?: return@VaultUnlockPanel
                        launchBiometricCryptoPrompt(
                            activity = act,
                            title = "Unlock Personal Vault",
                            subtitle = "Authenticate to unwrap your Vault Master Key",
                            cipher = cipher,
                            onSuccess = { authed -> viewModel.completeBiometricUnlock(authed) },
                        )
                    },
                )
            }
        } else {
            item(key = "biometric_and_cats") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activity != null && canUseStrongBiometrics(context)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (state.biometricEnrolled) "Biometric Vault unlock active" else "Enable Biometric Vault unlock",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.biometricEnrolled) {
                                TextButton(onClick = viewModel::disableBiometricUnlock) { Text("Disable") }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        val cipher = viewModel.createBiometricEncryptCipher() ?: return@OutlinedButton
                                        launchBiometricCryptoPrompt(
                                            activity = activity,
                                            title = "Enroll Biometric Vault Unlock",
                                            subtitle = "Store Keystore-protected Vault key for fingerprint unlock",
                                            cipher = cipher,
                                            onSuccess = { authed -> viewModel.completeBiometricEnrollment(authed) },
                                        )
                                    },
                                ) {
                                    Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Enroll")
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = state.selectedCategory == "all",
                            onClick = { viewModel.selectCategory("all") },
                            label = { Text("All") },
                        )
                        VaultCategories.ALL.forEach { cat ->
                            FilterChip(
                                selected = state.selectedCategory == cat,
                                onClick = { viewModel.selectCategory(cat) },
                                label = { Text(VaultCategories.label(cat)) },
                            )
                        }
                    }
                }
            }

            if (state.items.isEmpty()) {
                item(key = "empty_vault") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, extras.accentLockBorder, RoundedCornerShape(14.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Vault is empty", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Store Gov IDs, insurance policies, emergency contacts, medical details, or recovery codes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(state.items, key = { it.entity.id }) { rec ->
                    VaultItemCard(
                        rec = rec,
                        revealedMap = revealedMap,
                        onCopy = { label, value -> copySensitive(context, label, value) },
                        onEdit = {
                            editingItem = rec
                            showEditor = true
                        },
                        onArchive = { viewModel.archiveItem(rec.entity.id) },
                    )
                }
            }
        }
    }

    if (showEditor) {
        VaultEditorBottomSheet(
            editing = editingItem,
            onDismiss = { showEditor = false },
            onSave = { cat, scope, starred, expiresOn, title, issuer, identifier, fields, notes ->
                viewModel.saveItem(
                    existingId = editingItem?.entity?.id,
                    category = cat,
                    scope = scope,
                    starred = starred,
                    expiresOn = expiresOn,
                    title = title,
                    issuer = issuer,
                    identifier = identifier,
                    fields = fields,
                    notesMarkdown = notes,
                    attachments = editingItem?.plaintext?.attachments.orEmpty(),
                )
                showEditor = false
            },
        )
    }

    if (showRotate) {
        RotatePassphraseSheet(
            busy = state.busy,
            onDismiss = { showRotate = false },
            onRotate = { nextPass, rotateRec ->
                viewModel.rotatePassphrase(nextPass, rotateRec)
                showRotate = false
            },
        )
    }
}

@Composable
private fun VaultSetupPanel(busy: Boolean, onSetup: (String) -> Unit) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf<String?>(null) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Create Zero-Knowledge Vault", style = MaterialTheme.typography.titleLarge)
            Text(
                "Set a strong passphrase (min 10 chars). Plaintext is encrypted on-device before storage or sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it; mismatch = null },
                label = { Text("Vault Passphrase") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirm,
                onValueChange = { confirm = it; mismatch = null },
                label = { Text("Confirm Passphrase") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            mismatch?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
            Button(
                enabled = !busy,
                onClick = {
                    when {
                        pass.length < 10 -> mismatch = "Use at least 10 characters."
                        pass != confirm -> mismatch = "Passphrases do not match."
                        else -> onSetup(pass)
                    }
                },
            ) { Text(if (busy) "Deriving key…" else "Initialize Vault") }
        }
    }
}

@Composable
private fun RecoveryKeyCard(
    recoveryKey: String,
    onCopy: () -> Unit,
    onAcknowledge: () -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    var ack by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = extras.accentLockContainer),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extras.accentLockBorder, RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Save Your Recovery Key", style = MaterialTheme.typography.titleLarge, color = extras.accentLock)
            Text(
                "Almanac cannot reset a forgotten passphrase. Store this Recovery Key safely offline:",
                style = MaterialTheme.typography.bodySmall,
            )
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = recoveryKey,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(12.dp),
                )
            }
            OutlinedButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy Recovery Key")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = ack, onCheckedChange = { ack = it })
                Text("I saved this Recovery Key safely offline.", style = MaterialTheme.typography.bodySmall)
            }
            Button(enabled = ack, onClick = onAcknowledge) { Text("Continue to Vault") }
        }
    }
}

@Composable
private fun VaultUnlockPanel(
    busy: Boolean,
    biometricEnrolled: Boolean,
    onUnlockPassphrase: (String) -> Unit,
    onUnlockRecovery: (String) -> Unit,
    onBiometricUnlock: () -> Unit,
) {
    var recoveryMode by remember { mutableStateOf(false) }
    var secret by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Vault Locked", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = secret,
                onValueChange = { secret = it },
                label = { Text(if (recoveryMode) "Recovery Key" else "Vault Passphrase") },
                visualTransformation = if (recoveryMode) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy && secret.isNotBlank(),
                    onClick = {
                        if (recoveryMode) onUnlockRecovery(secret) else onUnlockPassphrase(secret)
                    },
                ) { Text(if (busy) "Unlocking…" else "Unlock") }

                if (biometricEnrolled && !recoveryMode) {
                    OutlinedButton(onClick = onBiometricUnlock) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Biometrics")
                    }
                }
            }
            TextButton(onClick = { recoveryMode = !recoveryMode; secret = "" }) {
                Text(if (recoveryMode) "Use Passphrase instead" else "Use Recovery Key")
            }
        }
    }
}

@Composable
private fun VaultItemCard(
    rec: DecryptedVaultRecord,
    revealedMap: MutableMap<String, Boolean>,
    onCopy: (String, String) -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    val plain = rec.plaintext
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extras.accentLockBorder, RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${VaultCategories.label(rec.entity.category)} · ${rec.entity.scope}" +
                        (rec.entity.expiresOn?.let { " · Exp $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = extras.accentLock,
                )
                Row {
                    TextButton(onClick = onEdit) { Text("Edit") }
                    IconButton(onClick = onArchive) {
                        Icon(Icons.Default.Delete, contentDescription = "Archive", modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (plain == null) {
                Text(rec.error ?: "Unable to decrypt", color = MaterialTheme.colorScheme.error)
            } else {
                Text(plain.title, style = MaterialTheme.typography.titleMedium)
                plain.issuer?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                plain.identifier?.let { idVal ->
                    val key = "${rec.entity.id}:id"
                    val revealed = revealedMap[key] == true
                    SecretFieldRow(
                        label = "Identifier",
                        value = idVal,
                        sensitive = true,
                        revealed = revealed,
                        onToggle = { revealedMap[key] = !revealed },
                        onCopy = { onCopy("Identifier", idVal) },
                    )
                }
                plain.fields.forEachIndexed { idx, field ->
                    val key = "${rec.entity.id}:f:$idx"
                    val revealed = revealedMap[key] == true
                    SecretFieldRow(
                        label = field.label,
                        value = field.value,
                        sensitive = field.sensitive,
                        revealed = revealed,
                        onToggle = { revealedMap[key] = !revealed },
                        onCopy = { onCopy(field.label, field.value) },
                    )
                }
                if (plain.notesMarkdown.isNotBlank()) {
                    Text(
                        text = plain.notesMarkdown,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SecretFieldRow(
    label: String,
    value: String,
    sensitive: Boolean,
    revealed: Boolean,
    onToggle: () -> Unit,
    onCopy: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = if (sensitive && !revealed) "••••••••••••" else value,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
            if (sensitive) {
                IconButton(onClick = onToggle) {
                    Icon(
                        if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = "Toggle reveal",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaultEditorBottomSheet(
    editing: DecryptedVaultRecord?,
    onDismiss: () -> Unit,
    onSave: (
        category: String,
        scope: String,
        starred: Boolean,
        expiresOn: String?,
        title: String,
        issuer: String?,
        identifier: String?,
        fields: List<VaultField>,
        notes: String,
    ) -> Unit,
) {
    var category by remember { mutableStateOf(editing?.entity?.category ?: "gov_id") }
    var scope by remember { mutableStateOf(editing?.entity?.scope ?: "personal") }
    var starred by remember { mutableStateOf(editing?.entity?.starred ?: false) }
    var expiresOn by remember { mutableStateOf(editing?.entity?.expiresOn.orEmpty()) }
    var title by remember { mutableStateOf(editing?.plaintext?.title.orEmpty()) }
    var issuer by remember { mutableStateOf(editing?.plaintext?.issuer.orEmpty()) }
    var identifier by remember { mutableStateOf(editing?.plaintext?.identifier.orEmpty()) }
    var notes by remember { mutableStateOf(editing?.plaintext?.notesMarkdown.orEmpty()) }
    var fields by remember { mutableStateOf(editing?.plaintext?.fields.orEmpty()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SecureWindowEffect(enabled = true)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (editing != null) "Edit Vault Item" else "New Vault Item",
                style = MaterialTheme.typography.titleLarge,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VaultCategories.ALL.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(VaultCategories.label(cat)) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("personal", "professional").forEach { s ->
                    FilterChip(
                        selected = scope == s,
                        onClick = { scope = s },
                        label = { Text(s.replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title (encrypted)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = issuer,
                onValueChange = { issuer = it },
                label = { Text("Issuer / Institution (encrypted)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = identifier,
                onValueChange = { identifier = it },
                label = { Text("ID / Policy Number (encrypted)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = expiresOn,
                onValueChange = { expiresOn = it },
                label = { Text("Expiry Date YYYY-MM-DD (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Custom Fields", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { fields = fields + VaultField("", "", sensitive = true) }) {
                    Text("+ Add Field")
                }
            }
            fields.forEachIndexed { idx, f ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = f.label,
                        onValueChange = { v -> fields = fields.toMutableList().also { it[idx] = f.copy(label = v) } },
                        label = { Text("Label") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = f.value,
                        onValueChange = { v -> fields = fields.toMutableList().also { it[idx] = f.copy(value = v) } },
                        label = { Text("Value") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Private Notes (encrypted)") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = starred, onCheckedChange = { starred = it })
                Text("Star item", style = MaterialTheme.typography.bodyMedium)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        onSave(category, scope, starred, expiresOn.takeIf { it.isNotBlank() }, title, issuer, identifier, fields, notes)
                    },
                ) { Text("Encrypt & Save") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RotatePassphraseSheet(
    busy: Boolean,
    onDismiss: () -> Unit,
    onRotate: (String, Boolean) -> Unit,
) {
    var nextPass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var rotateRec by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SecureWindowEffect(enabled = true)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Rotate Vault Passphrase", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = nextPass,
                onValueChange = { nextPass = it },
                label = { Text("New Passphrase (min 10 chars)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirm,
                onValueChange = { confirm = it },
                label = { Text("Confirm Passphrase") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = rotateRec, onCheckedChange = { rotateRec = it })
                Text("Also rotate Recovery Key", style = MaterialTheme.typography.bodySmall)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = !busy && nextPass.length >= 10 && nextPass == confirm,
                    onClick = { onRotate(nextPass, rotateRec) },
                ) { Text("Rotate") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun copySensitive(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, value)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
}

private fun canUseStrongBiometrics(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
        BiometricManager.BIOMETRIC_SUCCESS

private fun launchBiometricCryptoPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    cipher: javax.crypto.Cipher,
    onSuccess: (javax.crypto.Cipher) -> Unit,
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                result.cryptoObject?.cipher?.let(onSuccess)
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText("Use Passphrase")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
}
