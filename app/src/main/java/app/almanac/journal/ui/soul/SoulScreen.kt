package app.almanac.journal.ui.soul

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.almanac.journal.data.SoulDomains
import app.almanac.journal.data.SoulRepository
import app.almanac.journal.data.db.ConnectorSnapshotEntity
import app.almanac.journal.data.db.ExternalLinkEntity
import app.almanac.journal.data.db.SoulRecordEntity
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.sync.SyncJson
import app.almanac.journal.ui.theme.LocalAlmanacExtras
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoulScreen(
    viewModel: SoulViewModel,
    lockEnabled: Boolean,
    onOpenVault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extras = LocalAlmanacExtras.current

    var editingRecord by remember { mutableStateOf<SoulRecordEntity?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var linkTarget by remember { mutableStateOf<SoulRecordEntity?>(null) }

    val tabs = listOf(
        "dossier" to "Dossier",
        SoulDomains.IDENTITY to "Identity",
        SoulDomains.CAREER to "Career",
        SoulDomains.PEOPLE to "People",
        SoulDomains.HEALTH to "Health",
        "ecosystem" to "Sapphire & Tally",
    )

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
                        text = "User Soul",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Private & professional identity, people, health & links",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onOpenVault,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = extras.accentLock, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Vault")
                    }
                    Button(
                        onClick = {
                            editingRecord = null
                            showEditorSheet = true
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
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
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::clearStatus) { Text("OK") }
                    }
                }
            }
        }

        item(key = "scope_and_tabs") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val scopes = listOf("all" to "All", "personal" to "Personal", "professional" to "Professional")
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    scopes.forEachIndexed { idx, (key, label) ->
                        SegmentedButton(
                            selected = state.selectedScope == key,
                            onClick = { viewModel.selectScope(key) },
                            shape = SegmentedButtonDefaults.itemShape(idx, scopes.size),
                        ) { Text(label) }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tabs.forEach { (key, label) ->
                        FilterChip(
                            selected = state.selectedTab == key,
                            onClick = { viewModel.selectTab(key) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }

        if (state.selectedTab == "dossier") {
            item(key = "soul_md") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Compiled SOUL.md", style = MaterialTheme.typography.titleMedium)
                            Row {
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("SOUL.md", state.compiledSoulMd))
                                    },
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy SOUL.md", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/markdown"
                                            putExtra(Intent.EXTRA_SUBJECT, "SOUL.md")
                                            putExtra(Intent.EXTRA_TEXT, state.compiledSoulMd)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share SOUL.md"))
                                    },
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = "Share SOUL.md", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Text(
                            text = state.compiledSoulMd.take(1200),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 14,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (state.selectedTab == "ecosystem" || state.selectedTab == "dossier") {
            item(key = "ecosystem_cards") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EcosystemSnapshotCard(
                        app = "sapphire",
                        snapshot = state.snapshots["sapphire"],
                        refreshing = state.isRefreshingEcosystem,
                        onRefresh = { viewModel.refreshConnector("sapphire") },
                    )
                    EcosystemSnapshotCard(
                        app = "tally",
                        snapshot = state.snapshots["tally"],
                        refreshing = state.isRefreshingEcosystem,
                        onRefresh = { viewModel.refreshConnector("tally") },
                    )
                }
            }
        }

        if (state.selectedTab != "ecosystem") {
            if (state.selectedTab != "dossier") {
                item(key = "search") {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::updateQuery,
                        placeholder = { Text("Filter records…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            val displayRecords = if (state.selectedTab == "dossier") {
                state.records.filter { it.pinned }.ifEmpty { state.records.take(6) }
            } else {
                state.records
            }

            if (displayRecords.isEmpty()) {
                item(key = "empty") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("No Soul records here yet", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Capture values, career roles, key people, or routines and link them to Sapphire & Tally.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(displayRecords, key = { it.id }) { record ->
                    SoulRecordItemCard(
                        record = record,
                        links = state.linksBySource[record.id].orEmpty(),
                        onEdit = {
                            editingRecord = record
                            showEditorSheet = true
                        },
                        onCycleVisibility = { viewModel.cycleVisibility(record) },
                        onAttachLink = { linkTarget = record },
                        onRemoveLink = viewModel::removeLink,
                        onArchive = { viewModel.archiveRecord(record.id) },
                    )
                }
            }
        }
    }

    if (showEditorSheet) {
        val defaultDomain = if (state.selectedTab in SoulDomains.ALL) state.selectedTab else SoulDomains.IDENTITY
        SoulEditorBottomSheet(
            lockEnabled = lockEnabled,
            initial = editingRecord,
            defaultDomain = defaultDomain,
            onDismiss = { showEditorSheet = false },
            onSave = { domain, kind, scope, title, summary, body, tags, vis, pinned, from, to ->
                viewModel.saveRecord(
                    existing = editingRecord,
                    domain = domain,
                    kind = kind,
                    scope = scope,
                    title = title,
                    summary = summary,
                    bodyMarkdown = body,
                    tags = tags,
                    aiVisibility = vis,
                    pinned = pinned,
                    effectiveFrom = from,
                    effectiveTo = to,
                )
                showEditorSheet = false
            },
        )
    }

    linkTarget?.let { target ->
        AttachExternalLinkSheet(
            lockEnabled = lockEnabled,
            targetTitle = target.title,
            onDismiss = { linkTarget = null },
            onAttach = { app, entityType, extId, label, urlPath ->
                viewModel.attachLink(target.id, app, entityType, extId, label, urlPath)
                linkTarget = null
            },
        )
    }
}

@Composable
private fun SoulRecordItemCard(
    record: SoulRecordEntity,
    links: List<ExternalLinkEntity>,
    onEdit: () -> Unit,
    onCycleVisibility: () -> Unit,
    onAttachLink: () -> Unit,
    onRemoveLink: (String) -> Unit,
    onArchive: () -> Unit,
) {
    val tags = remember(record.tagsJson) { SoulRepository.decodeTags(record.tagsJson) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (record.pinned) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "Pinned",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        text = "${record.domain} · ${record.kind.replace('_', ' ')} · ${record.scope}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AssistChip(
                    onClick = onCycleVisibility,
                    label = { Text(SoulViewModel.visibilityLabel(record.aiVisibility), style = MaterialTheme.typography.labelSmall) },
                )
            }

            Text(
                text = record.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (record.summary.isNotBlank()) {
                Text(
                    text = record.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (record.bodyMarkdown.isNotBlank()) {
                Text(
                    text = record.bodyMarkdown,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (tags.isNotEmpty()) {
                Text(
                    text = tags.joinToString(" ") { "#$it" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (links.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    links.forEach { link ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "[${link.app.uppercase()}] ${link.label} (${link.entityType})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { onRemoveLink(link.id) }) { Text("Unlink") }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onEdit) { Text("Edit") }
                    TextButton(onClick = onAttachLink) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Link")
                    }
                }
                IconButton(onClick = onArchive) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Archive",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EcosystemSnapshotCard(
    app: String,
    snapshot: ConnectorSnapshotEntity?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val title = if (app == "sapphire") "Sapphire · Work & Notes" else "Tally · Finances"
    val parsed = remember(snapshot?.summaryJson) {
        snapshot?.summaryJson?.let {
            runCatching { SyncJson.decodeFromString<JsonObject>(it) }.getOrNull()
        }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onRefresh, enabled = !refreshing) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh $app", modifier = Modifier.size(18.dp))
                }
            }
            if (parsed == null) {
                Text(
                    text = "No snapshot synced yet. Configure $title on your Almanac hub and sync.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (app == "sapphire") {
                val projects = parsed["projectsCount"]?.jsonPrimitive?.intOrNull ?: 0
                val openItems = parsed["openItemsCount"]?.jsonPrimitive?.intOrNull ?: 0
                val meetings = parsed["recentMeetingsCount"]?.jsonPrimitive?.intOrNull ?: 0
                Text(
                    text = "$projects projects · $openItems open items · $meetings meetings",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                val currency = parsed["currency"]?.jsonPrimitive?.contentOrNull ?: "INR"
                val netWorth = parsed["netWorthMinor"]?.jsonPrimitive?.longOrNull
                val accounts = parsed["accountsCount"]?.jsonPrimitive?.intOrNull ?: 0
                val subs = parsed["activeSubscriptionsCount"]?.jsonPrimitive?.intOrNull ?: 0
                val nwStr = if (netWorth != null) "$currency ${netWorth / 100}" else "—"
                Text(
                    text = "Net Worth: $nwStr · $accounts accounts · $subs subscriptions",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoulEditorBottomSheet(
    lockEnabled: Boolean,
    initial: SoulRecordEntity?,
    defaultDomain: String,
    onDismiss: () -> Unit,
    onSave: (
        domain: String,
        kind: String,
        scope: String,
        title: String,
        summary: String,
        body: String,
        tags: List<String>,
        aiVisibility: String,
        pinned: Boolean,
        from: String?,
        to: String?,
    ) -> Unit,
) {
    var domain by remember { mutableStateOf(initial?.domain ?: defaultDomain) }
    var kind by remember { mutableStateOf(initial?.kind ?: SoulViewModel.defaultKind(domain)) }
    var scope by remember { mutableStateOf(initial?.scope ?: if (domain == SoulDomains.CAREER) "professional" else "personal") }
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var summary by remember { mutableStateOf(initial?.summary.orEmpty()) }
    var body by remember { mutableStateOf(initial?.bodyMarkdown.orEmpty()) }
    var tagsRaw by remember { mutableStateOf(initial?.let { SoulRepository.decodeTags(it.tagsJson).joinToString(", ") }.orEmpty()) }
    var aiVisibility by remember { mutableStateOf(initial?.aiVisibility ?: "public_to_ai") }
    var pinned by remember { mutableStateOf(initial?.pinned ?: false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SecureWindowEffect(enabled = lockEnabled)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (initial != null) "Edit Soul Record" else "New Soul Record",
                style = MaterialTheme.typography.titleLarge,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SoulDomains.ALL.forEach { d ->
                    FilterChip(
                        selected = domain == d,
                        onClick = {
                            domain = d
                            val validKinds = SoulDomains.KINDS_BY_DOMAIN[d].orEmpty()
                            if (kind !in validKinds) kind = validKinds.first()
                        },
                        label = { Text(d.replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SoulDomains.KINDS_BY_DOMAIN[domain].orEmpty().forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text(k.replace('_', ' ')) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("personal", "professional", "shared").forEach { s ->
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
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = summary,
                onValueChange = { summary = it },
                label = { Text("Summary (used for SOUL.md & Summary Only)") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Details (Markdown)") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = tagsRaw,
                onValueChange = { tagsRaw = it },
                label = { Text("Tags (comma-separated)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("public_to_ai", "summary_only", "private").forEach { vis ->
                    FilterChip(
                        selected = aiVisibility == vis,
                        onClick = { aiVisibility = vis },
                        label = { Text(SoulViewModel.visibilityLabel(vis)) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = pinned, onCheckedChange = { pinned = it })
                Text("Pin to Soul Dossier & SOUL.md", style = MaterialTheme.typography.bodyMedium)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val tags = tagsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                        onSave(domain, kind, scope, title, summary, body, tags, aiVisibility, pinned, null, null)
                    },
                ) { Text("Save") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachExternalLinkSheet(
    lockEnabled: Boolean,
    targetTitle: String,
    onDismiss: () -> Unit,
    onAttach: (app: String, entityType: String, externalId: String, label: String, urlPath: String) -> Unit,
) {
    var app by remember { mutableStateOf("sapphire") }
    var entityType by remember { mutableStateOf("project") }
    var externalId by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var urlPath by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SecureWindowEffect(enabled = lockEnabled)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Link to \"$targetTitle\"", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("sapphire", "tally", "almanac").forEach { a ->
                    FilterChip(
                        selected = app == a,
                        onClick = {
                            app = a
                            entityType = SoulDomains.ENTITY_TYPES_BY_APP[a]?.firstOrNull() ?: "note"
                        },
                        label = { Text(a.replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SoulDomains.ENTITY_TYPES_BY_APP[app].orEmpty().forEach { et ->
                    FilterChip(
                        selected = entityType == et,
                        onClick = { entityType = et },
                        label = { Text(et.replace('_', ' ')) },
                    )
                }
            }
            OutlinedTextField(
                value = externalId,
                onValueChange = { externalId = it },
                label = { Text("External ID (e.g., SAP-42 or account UUID)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Display Label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = urlPath,
                onValueChange = { urlPath = it },
                label = { Text("URL Path (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = externalId.isNotBlank() && label.isNotBlank(),
                    onClick = { onAttach(app, entityType, externalId, label, urlPath) },
                ) { Text("Attach") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
