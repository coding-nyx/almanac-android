package app.almanac.journal.ui.navigation

import android.annotation.SuppressLint
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.almanac.journal.ui.theme.LocalAlmanacExtras

enum class DockTab {
    JOURNAL,
    REVIEWS,
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun SculptedFloatingDock(
    activeTab: DockTab?,
    isMoreOpen: Boolean,
    hasLiveIndicator: Boolean,
    onSelectTab: (DockTab) -> Unit,
    onMorePressed: () -> Unit,
    onComposePressed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extras = LocalAlmanacExtras.current
    val capsuleShape = RoundedCornerShape(999.dp)
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val tabsClusterWidth = if (screenWidthDp < 380) 188.dp else 208.dp
    val capsuleWidth = tabsClusterWidth + 48.dp + 10.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
            // Primary 58dp frosted capsule: [Journal | Reviews | •••]
            Box(
                modifier = Modifier
                    .width(capsuleWidth)
                    .height(58.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = capsuleShape,
                        ambientColor = Color.Black.copy(alpha = 0.16f),
                        spotColor = Color.Black.copy(alpha = 0.22f),
                    )
                    .clip(capsuleShape)
                    .background(extras.dockGlassFill)
                    .border(1.dp, extras.dockBorder, capsuleShape),
            ) {
                // 1dp top inner specular rim gradient
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    extras.dockSpecularRim,
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Spring-sliding pill container for Journal | Reviews
                    BoxWithConstraints(
                        modifier = Modifier
                            .width(tabsClusterWidth)
                            .fillMaxHeight(),
                    ) {
                        val slotWidth = maxWidth / 2f
                        if (activeTab != null && !isMoreOpen) {
                            val targetOffset = if (activeTab == DockTab.REVIEWS) slotWidth else 0.dp
                            val pillOffset by animateDpAsState(
                                targetValue = targetOffset,
                                animationSpec = spring(stiffness = 480f, dampingRatio = 0.78f),
                                label = "dockActivePill",
                            )
                            Box(
                                modifier = Modifier
                                    .offset(x = pillOffset)
                                    .width(slotWidth)
                                    .fillMaxHeight()
                                    .clip(capsuleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                        capsuleShape,
                                    ),
                            )
                        }

                        Row(modifier = Modifier.fillMaxSize()) {
                            CapsuleTabButton(
                                label = "Journal",
                                icon = Icons.Default.Book,
                                selected = activeTab == DockTab.JOURNAL && !isMoreOpen,
                                onClick = { onSelectTab(DockTab.JOURNAL) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            CapsuleTabButton(
                                label = "Reviews",
                                icon = Icons.AutoMirrored.Filled.EventNote,
                                selected = activeTab == DockTab.REVIEWS && !isMoreOpen,
                                onClick = { onSelectTab(DockTab.REVIEWS) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }

                    // Icon-only More (•••) slot inside capsule with live Teal dot
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isMoreOpen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            )
                            .clickable(role = Role.Button, onClick = onMorePressed)
                            .semantics { contentDescription = "More tools" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreHoriz,
                            contentDescription = null,
                            tint = if (isMoreOpen) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(22.dp),
                        )
                        if (hasLiveIndicator) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 9.dp, end = 9.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }

            // Detached 52dp Teal + Compose Orb
            Surface(
                onClick = onComposePressed,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .size(52.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f),
                        CircleShape,
                    )
                    .semantics { contentDescription = "New journal entry" },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CapsuleTabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun DetachedFloatingRail(
    activeTab: DockTab?,
    isSoulActive: Boolean = false,
    isMoreOpen: Boolean,
    hasLiveIndicator: Boolean,
    onSelectTab: (DockTab) -> Unit,
    onSoulPressed: () -> Unit = {},
    onMorePressed: () -> Unit,
    onComposePressed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extras = LocalAlmanacExtras.current
    val railShape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(12.dp)
            .width(68.dp)
            .fillMaxHeight()
            .shadow(
                elevation = 10.dp,
                shape = railShape,
                ambientColor = Color.Black.copy(alpha = 0.16f),
                spotColor = Color.Black.copy(alpha = 0.22f),
            )
            .clip(railShape)
            .background(extras.dockGlassFill)
            .border(1.dp, extras.dockBorder, railShape),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, extras.dockSpecularRim, Color.Transparent),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconButton(
                onClick = onComposePressed,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "New journal entry" },
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
            }

            Spacer(Modifier.height(16.dp))

            RailButton(
                icon = Icons.Default.Book,
                label = "Journal",
                selected = activeTab == DockTab.JOURNAL && !isMoreOpen,
                onClick = { onSelectTab(DockTab.JOURNAL) },
            )

            Spacer(Modifier.height(8.dp))

            RailButton(
                icon = Icons.AutoMirrored.Filled.EventNote,
                label = "Reviews",
                selected = activeTab == DockTab.REVIEWS && !isMoreOpen,
                onClick = { onSelectTab(DockTab.REVIEWS) },
            )

            Spacer(Modifier.height(8.dp))

            RailButton(
                icon = Icons.Default.Fingerprint,
                label = "User Soul",
                selected = isSoulActive && !isMoreOpen,
                onClick = onSoulPressed,
            )

            Spacer(Modifier.weight(1f))

            Box {
                RailButton(
                    icon = Icons.Default.MoreHoriz,
                    label = "More",
                    selected = isMoreOpen,
                    onClick = onMorePressed,
                )
                if (hasLiveIndicator) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 8.dp, end = 8.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(22.dp),
        )
    }
}
