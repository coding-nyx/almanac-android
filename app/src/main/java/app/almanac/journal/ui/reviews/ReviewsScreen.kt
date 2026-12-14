package app.almanac.journal.ui.reviews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.almanac.journal.data.db.OpenLoopEntity
import app.almanac.journal.data.db.ProposalEntity
import app.almanac.journal.data.db.ReviewEntity
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.sync.SyncJson
import app.almanac.journal.ui.theme.LocalAlmanacExtras
import app.almanac.journal.ui.theme.stripMarkdownPreview
import java.time.LocalDate
import java.time.temporal.WeekFields

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewsScreen(
    viewModel: ReviewsViewModel,
    lockEnabled: Boolean,
    requestedTab: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var tabIndex by remember { mutableIntStateOf(requestedTab) } // 0 = Reviews, 1 = Open Loops, 2 = Proposals
    LaunchedEffect(requestedTab) {
        tabIndex = requestedTab
    }
    var editingReview by remember { mutableStateOf<ReviewEntity?>(null) }
    var showNewReviewSheet by remember { mutableStateOf(false) }
    var showNewLoopDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Reflect & Review",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (tabIndex == 0 || tabIndex == 1) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button) {
                            if (tabIndex == 0) {
                                editingReview = null
                                showNewReviewSheet = true
                            } else {
                                showNewLoopDialog = true
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (tabIndex == 0) "New review" else "New loop",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val pendingCount = state.proposals.count { it.status == "pending" }
            val labels = listOf(
                "Reviews",
                "Open Loops",
                if (pendingCount > 0) "Inbox ($pendingCount)" else "Inbox",
            )
            labels.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = tabIndex == idx,
                    onClick = { tabIndex = idx },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = labels.size),
                ) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        state.message?.let { msg ->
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
                    Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::clearMessage) { Text("OK") }
                }
            }
        }

        when (tabIndex) {
            0 -> ReviewsTab(
                reviews = state.reviews,
                onOpenReview = { rev ->
                    editingReview = rev
                    showNewReviewSheet = true
                },
            )
            1 -> OpenLoopsTab(
                loops = state.openLoops,
                selectedFilter = state.loopStatusFilter,
                onFilterChange = viewModel::setLoopFilter,
                onStatusChange = viewModel::updateOpenLoopStatus,
            )
            2 -> ProposalsTab(
                proposals = state.proposals,
                isHubConfigured = state.isHubConfigured,
                isWorking = state.isWorking,
                onApply = viewModel::applyProposal,
                onReject = viewModel::rejectProposal,
            )
        }
    }

    if (showNewReviewSheet) {
        ReviewEditorSheet(
            existing = editingReview,
            lockEnabled = lockEnabled,
            onSave = { kind, periodKey, title, body, intentions, finalized ->
                viewModel.saveReview(
                    id = editingReview?.id,
                    kind = kind,
                    periodKey = periodKey,
                    title = title,
                    bodyMarkdown = body,
                    focusIntentions = intentions,
                    finalized = finalized,
                )
                showNewReviewSheet = false
            },
            onDismiss = { showNewReviewSheet = false },
        )
    }

    if (showNewLoopDialog) {
        NewOpenLoopDialog(
            lockEnabled = lockEnabled,
            onCreate = { title, quote, revisitDate ->
                viewModel.createOpenLoop(title, quote, revisitDate)
                showNewLoopDialog = false
            },
            onDismiss = { showNewLoopDialog = false },
        )
    }
}

@Composable
private fun ArchivalEmptyCard(
    title: String,
    subtitle: String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ReviewsTab(
    reviews: List<ReviewEntity>,
    onOpenReview: (ReviewEntity) -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (reviews.isEmpty()) {
            item(key = "empty_reviews") {
                ArchivalEmptyCard(
                    title = "No guided reviews yet",
                    subtitle = "Tap + New review above to reflect on your week, month, quarter, or year.",
                )
            }
        } else {
            items(reviews, key = { it.id }) { review ->
                val cleanBody = stripMarkdownPreview(review.bodyMarkdown)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .clickable { onOpenReview(review) },
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${review.kind.uppercase()} · ${review.periodKey}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = review.status,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (review.status == "finalized") extras.positive else extras.accentLock,
                            )
                        }
                        Text(
                            text = review.title.ifBlank { "${review.kind.replaceFirstChar { it.uppercase() }} Review" },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (cleanBody.isNotBlank()) {
                            Text(
                                text = cleanBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenLoopsTab(
    loops: List<OpenLoopEntity>,
    selectedFilter: String?,
    onFilterChange: (String?) -> Unit,
    onStatusChange: (String, String) -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(null to "All", "open" to "Open", "snoozed" to "Snoozed", "resolved" to "Resolved", "dismissed" to "Dismissed")
                .forEach { (status, label) ->
                    FilterChip(
                        selected = selectedFilter == status,
                        onClick = { onFilterChange(status) },
                        label = { Text(label) },
                    )
                }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loops.isEmpty()) {
                item(key = "empty_loops") {
                    ArchivalEmptyCard(
                        title = "No open loops",
                        subtitle = "Unresolved threads and follow-up intentions appear here.",
                    )
                }
            } else {
                items(loops, key = { it.id }) { loop ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(loop.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text(
                                    text = loop.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (loop.status == "open") extras.accentLock else MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (loop.quote.isNotBlank()) {
                                Text(
                                    text = "“${stripMarkdownPreview(loop.quote)}”",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            loop.revisitDate?.let { d ->
                                Text("Revisit: $d", style = MaterialTheme.typography.labelSmall, color = extras.accentLock)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (loop.status != "resolved") {
                                    AssistChip(onClick = { onStatusChange(loop.id, "resolved") }, label = { Text("Resolve") })
                                }
                                if (loop.status != "snoozed") {
                                    AssistChip(onClick = { onStatusChange(loop.id, "snoozed") }, label = { Text("Snooze") })
                                }
                                if (loop.status != "open") {
                                    AssistChip(onClick = { onStatusChange(loop.id, "open") }, label = { Text("Reopen") })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProposalsTab(
    proposals: List<ProposalEntity>,
    isHubConfigured: Boolean,
    isWorking: Boolean,
    onApply: (String) -> Unit,
    onReject: (String) -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isHubConfigured) {
            Surface(
                color = extras.accentLockContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extras.accentLockBorder, RoundedCornerShape(10.dp)),
            ) {
                Text(
                    text = "Connect to hub in Settings to apply or dismiss pending proposals.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = extras.accentLock,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (proposals.isEmpty()) {
                item(key = "empty_proposals") {
                    ArchivalEmptyCard(
                        title = "Proposals Inbox is clear",
                        subtitle = "Suggestions staged by MCP agents or optional AI appear here for your approval.",
                    )
                }
            } else {
                items(proposals, key = { it.id }) { p ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(p.source.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(p.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(p.summary, style = MaterialTheme.typography.titleMedium)
                            p.rationale?.takeIf { it.isNotBlank() }?.let { r ->
                                Text(r, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (p.status == "pending") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onApply(p.id) },
                                        enabled = isHubConfigured && !isWorking,
                                    ) {
                                        Text("Apply")
                                    }
                                    OutlinedButton(
                                        onClick = { onReject(p.id) },
                                        enabled = isHubConfigured && !isWorking,
                                    ) {
                                        Text("Dismiss")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewEditorSheet(
    existing: ReviewEntity?,
    lockEnabled: Boolean,
    onSave: (kind: String, periodKey: String, title: String, body: String, intentions: List<String>, finalized: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val today = LocalDate.now()
    val defaultWeek = "%d-W%02d".format(today.year, today.get(WeekFields.ISO.weekOfWeekBasedYear()))
    var kind by remember(existing) { mutableStateOf(existing?.kind ?: "weekly") }
    var periodKey by remember(existing) { mutableStateOf(existing?.periodKey ?: defaultWeek) }
    var title by remember(existing) { mutableStateOf(existing?.title ?: "Weekly Check-in") }
    var body by remember(existing) {
        mutableStateOf(
            existing?.bodyMarkdown ?: "## Highlights\n\n## Challenges\n\n## Patterns\n",
        )
    }
    var intentionsText by remember(existing) {
        val list = existing?.let {
            runCatching { SyncJson.decodeFromString<List<String>>(it.focusIntentionsJson) }.getOrNull()
        } ?: emptyList()
        mutableStateOf(list.joinToString("\n"))
    }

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
                text = if (existing == null) "New Guided Review" else "Edit Review",
                style = MaterialTheme.typography.headlineMedium,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("weekly", "monthly", "quarterly", "annual").forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text(k.replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
            OutlinedTextField(
                value = periodKey,
                onValueChange = { periodKey = it },
                label = { Text("Period key (e.g. 2026-W42)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Reflection (Markdown)") },
                minLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = intentionsText,
                onValueChange = { intentionsText = it },
                label = { Text("Next focus intentions (one per line)") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(
                    onClick = {
                        onSave(kind, periodKey, title, body, intentionsText.lines(), false)
                    },
                ) {
                    Text("Save draft")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSave(kind, periodKey, title, body, intentionsText.lines(), true)
                    },
                ) {
                    Text("Finalize")
                }
            }
        }
    }
}

@Composable
private fun NewOpenLoopDialog(
    lockEnabled: Boolean,
    onCreate: (title: String, quote: String, revisitDate: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var quote by remember { mutableStateOf("") }
    var revisitDate by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Open Loop") },
        text = {
            SecureWindowEffect(enabled = lockEnabled)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("What needs follow-up?") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = quote,
                    onValueChange = { quote = it },
                    label = { Text("Context / quote (optional)") },
                )
                OutlinedTextField(
                    value = revisitDate,
                    onValueChange = { revisitDate = it },
                    label = { Text("Revisit YYYY-MM-DD (optional)") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, quote, revisitDate) },
                enabled = title.isNotBlank(),
            ) {
                Text("Add Loop")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
