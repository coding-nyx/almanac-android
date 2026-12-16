package app.almanac.journal.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.ink.TranscriptionUiState
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.ui.ink.InkStudio
import app.almanac.journal.ui.theme.LocalAlmanacExtras
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val MOOD_TOKENS = listOf("calm", "focused", "grateful", "stretched", "flat", "anxious", "energized")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    transcriptionStateFlow: StateFlow<TranscriptionUiState>,
    darkPaper: Boolean,
    oledPaper: Boolean = false,
    lockEnabled: Boolean,
    onNavigateBack: () -> Unit,
    onOpenEntry: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val transcriptionState by transcriptionStateFlow.collectAsStateWithLifecycle()
    val extras = LocalAlmanacExtras.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var modeIndex by remember { mutableIntStateOf(0) } // 0 = Write, 1 = Ink
    var showDetails by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showTranscriptSheet by remember { mutableStateOf(false) }
    var showConflictSheet by remember { mutableStateOf(false) }
    var tagInput by remember { mutableStateOf("") }

    LaunchedEffect(state.isDeleted) {
        if (state.isDeleted) onNavigateBack()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                viewModel.flushNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushNow()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.statusBars,
        containerColor = extras.bgEditorSheet,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = extras.bgEditorSheet),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.flushNow()
                            onNavigateBack()
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AssistChip(
                            onClick = { showDatePicker = true },
                            label = { Text(state.date) },
                            leadingIcon = {
                                Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(15.dp))
                            },
                        )
                        Text(
                            text = if (state.isSaving) "Saving…" else if (state.lastSavedAt != null) "Saved" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = extras.faint,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleStarred) {
                        Icon(
                            imageVector = if (state.starred) Icons.Default.Star else Icons.Default.StarOutline,
                            contentDescription = "Star entry",
                            tint = if (state.starred) extras.accentLock else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = viewModel::togglePrivate) {
                        Icon(
                            imageVector = if (state.aiVisible) Icons.Default.LockOpen else Icons.Default.Lock,
                            contentDescription = if (state.aiVisible) "Make private" else "Private entry",
                            tint = if (!state.aiVisible) extras.accentLock else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Archive entry",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (modeIndex == 0) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.isAiEntry) {
                        AiEntryBanner(
                            authorName = state.authorName,
                            referencedEntries = state.referencedEntries,
                            onOpenEntry = { refId ->
                                viewModel.flushNow()
                                onOpenEntry(refId)
                            },
                        )
                    }

                    if (!state.aiVisible) {
                        PrivateBanner(extras = extras)
                    }

                    if (state.syncState == EntryEntity.SYNC_CONFLICT || state.conflictOfId != null) {
                        ConflictBanner(extras = extras, onClick = { showConflictSheet = true })
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = true,
                            onClick = { modeIndex = 0 },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) {
                            Text("Write")
                        }
                        SegmentedButton(
                            selected = false,
                            onClick = { modeIndex = 1 },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) {
                            Text("Ink (${state.strokes.size})")
                        }
                    }

                    // Writing sheet FIRST for distraction-free archival composition
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (state.title.isEmpty()) {
                            Text(
                                text = "Entry title…",
                                style = MaterialTheme.typography.headlineMedium,
                                color = extras.faint,
                            )
                        }
                        BasicTextField(
                            value = state.title,
                            onValueChange = viewModel::updateTitle,
                            textStyle = MaterialTheme.typography.headlineMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp),
                    ) {
                        if (state.bodyMd.isEmpty()) {
                            Text(
                                text = "Write your chronicle in Markdown…",
                                style = MaterialTheme.typography.bodyLarge,
                                color = extras.faint,
                            )
                        }
                        BasicTextField(
                            value = state.bodyMd,
                            onValueChange = viewModel::updateBody,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 240.dp),
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Collapsible single-row Details summary bar (Mood, Energy, Tags)
                    DetailsExpander(
                        state = state,
                        expanded = showDetails,
                        onToggle = { showDetails = !showDetails },
                        tagInput = tagInput,
                        onTagInputChange = { tagInput = it },
                        onMoodSelect = viewModel::updateMood,
                        onEnergySelect = viewModel::updateEnergy,
                        onAddTag = {
                            viewModel.addTag(tagInput)
                            tagInput = ""
                        },
                        onRemoveTag = viewModel::removeTag,
                    )
                }

                // 48dp Sculpted Inset Formatting Pill Bar above the soft keyboard
                SculptedFormattingPillBar(
                    onInsert = viewModel::insertMarkdownSnippet,
                    onSwitchToInk = { modeIndex = 1 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            } else {
                // Non-scrollable container in Ink mode so verticalScroll never competes with stylus strokes
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.isAiEntry) {
                        AiEntryBanner(
                            authorName = state.authorName,
                            referencedEntries = state.referencedEntries,
                            onOpenEntry = { refId ->
                                viewModel.flushNow()
                                onOpenEntry(refId)
                            },
                        )
                    }

                    if (!state.aiVisible) {
                        PrivateBanner(extras = extras)
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = false,
                            onClick = { modeIndex = 0 },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) {
                            Text("Write")
                        }
                        SegmentedButton(
                            selected = true,
                            onClick = { modeIndex = 1 },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) {
                            Text("Ink (${state.strokes.size})")
                        }
                    }

                    InkStudio(
                        strokes = state.strokes,
                        darkPaper = darkPaper,
                        oledPaper = oledPaper,
                        hasTranscript = !state.transcriptText.isNullOrBlank(),
                        isTranscriptStale = state.isTranscriptStale,
                        isTranscribing = transcriptionState.isRunning && transcriptionState.activeEntryId == state.entryId,
                        transcriptionProgressText = if (transcriptionState.activeEntryId == state.entryId) {
                            transcriptionState.progressText
                        } else {
                            null
                        },
                        onStrokesChanged = viewModel::updateStrokes,
                        onTranscribeClick = { viewModel.requestTranscription() },
                        onOpenTranscriptClick = { showTranscriptSheet = true },
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = runCatching {
            LocalDate.parse(state.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            viewModel.updateDate(picked.toString())
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("Set date")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            SecureWindowEffect(enabled = lockEnabled)
            DatePicker(state = pickerState)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Archive entry?") },
            text = {
                SecureWindowEffect(enabled = lockEnabled)
                Text("This moves the entry out of your active journal and syncs the archive state.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.softDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Archive")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showTranscriptSheet) {
        TranscriptSheet(
            transcriptText = state.transcriptText,
            isStale = state.isTranscriptStale,
            isRunning = transcriptionState.isRunning && transcriptionState.activeEntryId == state.entryId,
            lockEnabled = lockEnabled,
            hasStrokes = state.strokes.isNotEmpty(),
            onSaveTranscript = viewModel::saveTranscript,
            onReTranscribe = { viewModel.requestTranscription(forceReplace = true) },
            onDismiss = { showTranscriptSheet = false },
        )
    }

    if (state.showConsentDialog) {
        MlKitConsentDialog(
            lockEnabled = lockEnabled,
            onConfirm = viewModel::grantTranscriptionConsentAndRun,
            onDismiss = viewModel::dismissTranscriptionDialogs,
        )
    }

    if (state.showReplaceTranscriptConfirm) {
        ReplaceTranscriptConfirmDialog(
            lockEnabled = lockEnabled,
            onConfirm = { viewModel.requestTranscription(forceReplace = true) },
            onDismiss = viewModel::dismissTranscriptionDialogs,
        )
    }

    if (showConflictSheet) {
        ConflictSheet(
            localTitle = state.title,
            localBody = state.bodyMd,
            canonicalEntry = state.conflictingEntry,
            lockEnabled = lockEnabled,
            onResolve = viewModel::resolveConflict,
            onDismiss = { showConflictSheet = false },
        )
    }
}

@Composable
private fun AiEntryBanner(
    authorName: String?,
    referencedEntries: List<ReferencedEntrySummary>,
    onOpenEntry: (String) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "AI Commentary${authorName?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (referencedEntries.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Commenting on:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                    referencedEntries.forEach { ref ->
                        AssistChip(
                            onClick = { onOpenEntry(ref.id) },
                            label = {
                                Text(
                                    text = ref.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivateBanner(extras: app.almanac.journal.ui.theme.AlmanacExtras) {
    Surface(
        color = extras.accentLockContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extras.accentLockBorder, RoundedCornerShape(10.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = extras.accentLock,
            )
            Text(
                text = "Private · Hidden from AI & MCP",
                style = MaterialTheme.typography.labelMedium,
                color = extras.accentLock,
            )
        }
    }
}

@Composable
private fun ConflictBanner(
    extras: app.almanac.journal.ui.theme.AlmanacExtras,
    onClick: () -> Unit,
) {
    Surface(
        color = extras.accentLockContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extras.accentLockBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = extras.accentLock)
            Text(
                text = "Sync conflict copy — tap to resolve",
                style = MaterialTheme.typography.labelLarge,
                color = extras.accentLock,
            )
        }
    }
}

@Composable
private fun DetailsExpander(
    state: EditorUiState,
    expanded: Boolean,
    onToggle: () -> Unit,
    tagInput: String,
    onTagInputChange: (String) -> Unit,
    onMoodSelect: (String) -> Unit,
    onEnergySelect: (Int) -> Unit,
    onAddTag: () -> Unit,
    onRemoveTag: (String) -> Unit,
) {
    val summaryParts = buildList {
        state.mood?.let { add(it) }
        state.energy?.let { add("E$it/5") }
        if (state.tags.isNotEmpty()) add(state.tags.joinToString(" ") { "#$it" })
    }
    val summaryText = if (summaryParts.isEmpty()) "Mood, energy & tags" else summaryParts.joinToString(" · ")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onToggle),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (summaryParts.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Hide details" else "Show details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MOOD_TOKENS.forEach { mood ->
                        FilterChip(
                            selected = state.mood == mood,
                            onClick = { onMoodSelect(mood) },
                            label = { Text(mood) },
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    (1..5).forEach { e ->
                        FilterChip(
                            selected = state.energy == e,
                            onClick = { onEnergySelect(e) },
                            label = { Text("E$e") },
                        )
                    }
                }

                if (state.tags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.tags.forEach { tag ->
                            AssistChip(
                                onClick = { onRemoveTag(tag) },
                                label = { Text("#$tag") },
                                trailingIcon = {
                                    Icon(Icons.Default.Close, contentDescription = "Remove $tag", modifier = Modifier.size(14.dp))
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = tagInput,
                    onValueChange = onTagInputChange,
                    placeholder = { Text("Add tag (e.g. reflection)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        if (tagInput.isNotBlank()) {
                            IconButton(onClick = onAddTag) {
                                Icon(Icons.Default.Add, contentDescription = "Add tag")
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SculptedFormattingPillBar(
    onInsert: (String) -> Unit,
    onSwitchToInk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extras = LocalAlmanacExtras.current
    val shape = RoundedCornerShape(999.dp)

    Surface(
        color = extras.bgElevated,
        shape = shape,
        modifier = modifier
            .height(48.dp)
            .shadow(elevation = 6.dp, shape = shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val actions = listOf(
                "H1" to "# ",
                "H2" to "## ",
                "B" to "**bold**",
                "I" to "*italic*",
                "\"" to "> ",
                "☑" to "- [ ] ",
            )
            actions.forEach { (label, snippet) ->
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onInsert(snippet) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onSwitchToInk)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Default.Brush,
                    contentDescription = "Switch to Ink",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Ink",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
