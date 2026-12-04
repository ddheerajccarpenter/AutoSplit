package com.autosplit.app.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.motion.elasticDirectionalPress
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.ui.theme.LocalExpressiveMotionEnabled

@Composable
fun SpringButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    content: @Composable () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.elasticDirectionalPress(
            enabled = enabled,
            weight = PressWeight.MEDIUM,
            shape = shape,
            highlightColor = colors.contentColor
        ),
        enabled = enabled,
        shape = shape,
        colors = colors,
        contentPadding = contentPadding,
        content = { content() }
    )
}

@Composable
fun SpringOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    content: @Composable () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.elasticDirectionalPress(
            enabled = enabled,
            weight = PressWeight.LIGHT,
            shape = shape
        ),
        enabled = enabled,
        shape = shape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        content = { content() }
    )
}

@Composable
fun PressIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.elasticDirectionalPress(enabled, PressWeight.LIGHT, CircleShape),
        enabled = enabled,
        content = content
    )
}

@Composable
fun PressTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.elasticDirectionalPress(enabled, PressWeight.LIGHT, ButtonDefaults.textShape),
        enabled = enabled
    ) { content() }
}

/**
 * Interactive card surface with touch-to-bump directional press feedback.
 * Use plain [Surface] for non-interactive display/section cards.
 */
@Composable
fun PressCard(
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    contentColor: Color = contentColorFor(color),
    border: BorderStroke? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val interactiveModifier = if (onClick != null) {
        modifier.elasticClickable(
            weight = PressWeight.HEAVY,
            shape = shape,
            highlightColor = contentColor,
            onClick = onClick
        )
    } else {
        modifier.elasticDirectionalPress(
            weight = PressWeight.HEAVY,
            shape = shape,
            highlightColor = contentColor
        )
    }
    Surface(
        modifier = interactiveModifier,
        shape = shape,
        color = color,
        contentColor = contentColor,
        border = border,
        content = content
    )
}

/**
 * Accessible, scroll-safe filter chip whose touch-to-bump highlight conforms strictly
 * to the visible chip shape while preserving a >= 48dp minimum touch target height.
 */
@Composable
fun SpringFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val expressive = LocalExpressiveMotionEnabled.current
    val chipShape = RoundedCornerShape(12.dp)
    val colorSpec = if (expressive) AutoSplitMotion.filterColorSpec() else snap()

    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        animationSpec = colorSpec,
        label = "filterChipBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = colorSpec,
        label = "filterChipFg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = colorSpec,
        label = "filterChipBorder"
    )

    Box(
        modifier = modifier.heightIn(min = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = chipShape,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .heightIn(min = 36.dp)
                .semantics { this.selected = selected }
                .elasticClickable(
                    weight = PressWeight.LIGHT,
                    shape = chipShape,
                    highlightColor = contentColor,
                    role = Role.Tab,
                    onClick = onClick
                )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AnimatedVisibility(
                    visible = selected,
                    enter = if (expressive) {
                        fadeIn(AutoSplitMotion.contentFadeTween(140)) +
                            scaleIn(AutoSplitMotion.buttonReleaseSpring(), initialScale = 0.7f)
                    } else {
                        androidx.compose.animation.EnterTransition.None
                    },
                    exit = if (expressive) {
                        fadeOut(AutoSplitMotion.contentFadeTween(110)) +
                            scaleOut(AutoSplitMotion.buttonReleaseSpring(), targetScale = 0.7f)
                    } else {
                        androidx.compose.animation.ExitTransition.None
                    }
                ) {
                    FaIcon(
                        icon = FaSolidIcon.CHECK,
                        contentDescription = null,
                        size = 11.dp,
                        tint = contentColor
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Shared segmented pill selector with smooth color transition and touch-to-bump per segment.
 */
@Composable
fun <T> SpringSegmentedControl(
    options: List<T>,
    selectedOption: T,
    optionLabel: (T) -> String,
    onSelectOption: (T) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    border: BorderStroke? = null
) {
    val expressive = LocalExpressiveMotionEnabled.current
    val pillShape = RoundedCornerShape(50)
    val colorSpec = if (expressive) AutoSplitMotion.filterColorSpec() else snap()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = pillShape,
        color = containerColor,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                val segBg by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    animationSpec = colorSpec,
                    label = "segmentBg"
                )
                val segFg by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = colorSpec,
                    label = "segmentFg"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .semantics { selected = isSelected }
                        .elasticClickable(
                            weight = PressWeight.LIGHT,
                            shape = pillShape,
                            highlightColor = segFg,
                            role = Role.Tab,
                            onClick = { onSelectOption(option) }
                        )
                        .clip(pillShape)
                        .background(segBg)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = optionLabel(option),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = segFg,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun SyncStatusBadge(
    syncStatus: SyncStatus,
    modifier: Modifier = Modifier
) {
    when (syncStatus) {
        SyncStatus.SYNCED -> Unit
        SyncStatus.WAITING_TO_SYNC -> {
            Surface(
                modifier = modifier,
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FaIcon(
                        icon = FaSolidIcon.CLOCK,
                        contentDescription = null,
                        size = 11.dp
                    )
                    Text(
                        text = "Waiting to sync",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        SyncStatus.SYNC_FAILED -> {
            Surface(
                modifier = modifier,
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FaIcon(
                        icon = FaSolidIcon.CIRCLE_EXCLAMATION,
                        contentDescription = null,
                        size = 11.dp
                    )
                    Text(
                        text = "Sync failed",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
fun LedgerErrorCard(
    title: String,
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FaIcon(
                    icon = FaSolidIcon.CIRCLE_EXCLAMATION,
                    contentDescription = null,
                    size = 18.dp,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium
            )
            SpringButton(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                FaIcon(
                    icon = FaSolidIcon.ROTATE_RIGHT,
                    contentDescription = null,
                    size = 14.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
