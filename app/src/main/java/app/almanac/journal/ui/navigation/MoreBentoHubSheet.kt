package app.almanac.journal.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.ui.theme.LocalAlmanacExtras

enum class MoreDestination {
    SOUL,
    VAULT,
    OPEN_LOOPS_INBOX,
    SEARCH,
    REVIEWS_MEMORIES,
    SETTINGS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreBentoHubSheet(
    lockEnabled: Boolean,
    openLoopsCount: Int,
    pendingProposalsCount: Int,
    syncSummary: String,
    onSelect: (MoreDestination) -> Unit,
    onDismiss: () -> Unit,
) {
    val extras = LocalAlmanacExtras.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = extras.bgElevated,
        dragHandle = null,
    ) {
        SecureWindowEffect(enabled = lockEnabled)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "More Tools",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "On-Device · Private",
                    style = MaterialTheme.typography.labelMedium,
                    color = extras.accentLock,
                )
            }

            // 0. Hero Soul & Zero-Knowledge Vault 2-col row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoCard(
                    icon = Icons.Default.Fingerprint,
                    accentColor = MaterialTheme.colorScheme.primary,
                    accentContainer = MaterialTheme.colorScheme.primaryContainer,
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    title = "User Soul",
                    subtitle = "SOUL.md · Sapphire · Tally",
                    compact = true,
                    trailingChevron = false,
                    onClick = { onSelect(MoreDestination.SOUL) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                BentoCard(
                    icon = Icons.Default.Lock,
                    accentColor = extras.accentLock,
                    accentContainer = extras.accentLockContainer,
                    borderColor = extras.accentLockBorder,
                    title = "Personal Vault",
                    subtitle = "Zero-Knowledge · E2EE",
                    compact = true,
                    trailingChevron = false,
                    onClick = { onSelect(MoreDestination.VAULT) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // 1. Hero Card: Open Loops & Proposals Inbox (Ochre highlight only when items need attention)
            val hasAttention = openLoopsCount + pendingProposalsCount > 0
            BentoCard(
                icon = Icons.Default.Inbox,
                accentColor = if (hasAttention) extras.accentLock else MaterialTheme.colorScheme.primary,
                accentContainer = if (hasAttention) extras.accentLockContainer else MaterialTheme.colorScheme.primaryContainer,
                borderColor = if (hasAttention) extras.accentLockBorder else MaterialTheme.colorScheme.outlineVariant,
                title = "Open Loops & Inbox",
                subtitle = if (hasAttention) {
                    "$openLoopsCount open · $pendingProposalsCount proposal(s)"
                } else {
                    "All caught up · Open Loops & Inbox"
                },
                compact = false,
                trailingChevron = true,
                onClick = { onSelect(MoreDestination.OPEN_LOOPS_INBOX) },
            )

            // 2 & 3. Equal-height 2-col row: Search + Reviews & Memories
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoCard(
                    icon = Icons.Default.Search,
                    accentColor = MaterialTheme.colorScheme.primary,
                    accentContainer = MaterialTheme.colorScheme.primaryContainer,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    title = "Search",
                    subtitle = "FTS5 · Tags · Ink",
                    compact = true,
                    trailingChevron = false,
                    onClick = { onSelect(MoreDestination.SEARCH) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                BentoCard(
                    icon = Icons.Default.AutoStories,
                    accentColor = extras.accentLock,
                    accentContainer = extras.accentLockContainer,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    title = "Reviews",
                    subtitle = "Rituals · Archive",
                    compact = true,
                    trailingChevron = false,
                    onClick = { onSelect(MoreDestination.REVIEWS_MEMORIES) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // 4. Wide Footer Card: Sync, Privacy & Settings
            BentoCard(
                icon = Icons.Default.Tune,
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                accentContainer = extras.bgSubtle,
                borderColor = MaterialTheme.colorScheme.outlineVariant,
                title = "Sync, Privacy & Settings",
                subtitle = "$syncSummary · Lock, Theme & Export",
                compact = false,
                trailingChevron = true,
                onClick = { onSelect(MoreDestination.SETTINGS) },
            )

            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun BentoCard(
    icon: ImageVector,
    accentColor: Color,
    accentContainer: Color,
    borderColor: Color,
    title: String,
    subtitle: String,
    compact: Boolean,
    trailingChevron: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = shape,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, shape)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        if (compact) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.height(12.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (trailingChevron) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
