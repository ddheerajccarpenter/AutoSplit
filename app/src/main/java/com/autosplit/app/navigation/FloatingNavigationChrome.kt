package com.autosplit.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticDirectionalPress
import com.autosplit.app.core.motion.rememberDirectionalPressController
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LiquidGlassSurface
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: FaSolidIcon
) {
    HOME("home", "Home", FaSolidIcon.HOUSE),
    ACTIVITY("activity", "Activity", FaSolidIcon.CHART_SIMPLE),
    BALANCES("balances", "Balances", FaSolidIcon.SCALE_BALANCED)
}

@Composable
fun FloatingBottomNavigationBar(
    selectedDestination: TopLevelDestination,
    onSelectDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    pageOffset: Float = selectedDestination.ordinal.toFloat()
) {
    val destinations = TopLevelDestination.entries
    val count = destinations.size.coerceAtLeast(1)
    val clampedOffset = pageOffset.coerceIn(0f, (count - 1).toFloat())
    val fraction = clampedOffset - clampedOffset.toInt()
    val fluidStretch = sin(fraction * Math.PI).toFloat().coerceIn(0f, 1f)
    val barHighlightX = ((clampedOffset + 0.5f) / count.toFloat()).coerceIn(0.1f, 0.9f)
    val isDark = isSystemInDarkTheme()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(
                horizontal = AutoSplitSpacing.ScreenHorizontal,
                vertical = AutoSplitSpacing.FloatingBarBottomMargin
            ),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            shape = RoundedCornerShape(32.dp),
            shadowElevation = 16.dp,
            highlightFocusX = barHighlightX,
            highlightFocusY = 0.28f,
            pressDepth = fluidStretch * 0.65f,
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxWidth()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp)
            ) {
                val gap = 6.dp
                val totalGap = gap * (count - 1)
                val slotWidth = ((maxWidth - totalGap) / count).coerceAtLeast(1.dp)
                // Liquid droplet stretches subtly horizontally while sliding between tabs
                val pillExtraWidth = slotWidth * (0.12f * fluidStretch)
                val baseX = (slotWidth + gap) * clampedOffset
                val centeredAdjustedX = (baseX - pillExtraWidth / 2f).coerceIn(
                    0.dp,
                    (maxWidth - (slotWidth + pillExtraWidth)).coerceAtLeast(0.dp)
                )

                // Continuous sliding Liquid Glass pill behind active tab
                LiquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = if (isDark) 4.dp else 6.dp,
                    highlightFocusX = 0.5f,
                    highlightFocusY = 0.25f,
                    pressDepth = 0.45f + fluidStretch * 0.4f,
                    tintAlpha = if (isDark) 0.46f else 0.78f,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = centeredAdjustedX.roundToPx(),
                                y = 0
                            )
                        }
                        .width(slotWidth + pillExtraWidth)
                        .height(50.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (isDark) 0.08f else 0.34f),
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.52f else 0.56f)
                                    )
                                )
                            )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEachIndexed { index, destination ->
                        val distance = abs(clampedOffset - index)
                        val isSelected = distance < 0.5f
                        val interactionSource = remember(destination) { MutableInteractionSource() }
                        val pressController = rememberDirectionalPressController()

                        val contentColor = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .elasticDirectionalPress(
                                    controller = pressController,
                                    interactionSource = interactionSource,
                                    weight = PressWeight.LIGHT,
                                    shape = RoundedCornerShape(24.dp)
                                )
                                .clip(RoundedCornerShape(24.dp))
                                .semantics { selected = destination == selectedDestination }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelectDestination(destination) }
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                FaIcon(
                                    icon = destination.icon,
                                    contentDescription = null,
                                    size = 17.dp,
                                    tint = contentColor
                                )
                                Text(
                                    text = destination.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FloatingAddExpenseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressController = rememberDirectionalPressController()
    val focusX = ((pressController.normX + 1f) * 0.5f).coerceIn(0.1f, 0.9f)
    val focusY = ((pressController.normY + 1f) * 0.5f).coerceIn(0.1f, 0.9f)

    LiquidGlassSurface(
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 14.dp,
        highlightFocusX = focusX,
        highlightFocusY = focusY,
        pressDepth = pressController.depth.coerceIn(0f, 1f),
        tintAlpha = 0.72f,
        modifier = modifier
            .size(AutoSplitSpacing.FabSize)
            .elasticDirectionalPress(
                controller = pressController,
                interactionSource = interactionSource,
                weight = PressWeight.MEDIUM,
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.76f))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "Add expense",
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            FaIcon(
                icon = FaSolidIcon.PLUS,
                contentDescription = "Add expense",
                size = 20.dp,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
