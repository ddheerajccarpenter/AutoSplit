package com.autosplit.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.motion.rememberReducedMotionEnabled
import com.autosplit.app.core.motion.rememberSpringPressState
import com.autosplit.app.core.motion.springPressScale
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LiquidGlassSurface
import com.autosplit.app.ui.theme.AutoSplitSpacing

enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: FaSolidIcon
) {
    HOME("home", "Home", FaSolidIcon.HOUSE),
    ACTIVITY("activity", "Activity", FaSolidIcon.RECEIPT),
    BALANCES("balances", "Balances", FaSolidIcon.SCALE_BALANCED)
}

@Composable
fun FloatingBottomNavigationBar(
    selectedDestination: TopLevelDestination,
    onSelectDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()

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
            shadowElevation = 14.dp,
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TopLevelDestination.entries.forEach { destination ->
                    val isSelected = destination == selectedDestination
                    val interactionSource = remember(destination) { MutableInteractionSource() }
                    val pressState by rememberSpringPressState(
                        interactionSource = interactionSource,
                        reducedMotion = reducedMotion,
                        pressedScale = 0.96f
                    )

                    val pillColor = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    }
                    val contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .springPressScale(pressState)
                            .clip(RoundedCornerShape(24.dp))
                            .background(pillColor)
                            .semantics { selected = isSelected }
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

@Composable
fun FloatingAddExpenseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val pressState by rememberSpringPressState(
        interactionSource = interactionSource,
        reducedMotion = reducedMotion,
        pressedScale = 0.92f
    )

    LiquidGlassSurface(
        shape = CircleShape,
        shadowElevation = 14.dp,
        highlightShiftProgress = pressState.highlightShiftProgress,
        modifier = modifier
            .size(AutoSplitSpacing.FabSize)
            .springPressScale(pressState)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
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
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
