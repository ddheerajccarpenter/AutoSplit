package com.autosplit.app.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LiquidGlassSurface
import com.autosplit.app.ui.theme.AutoSplitSpacing
import com.autosplit.app.ui.theme.LocalExpressiveMotionEnabled
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: FaSolidIcon
) {
    HOME("home", "Home", FaSolidIcon.HOUSE),
    ACTIVITY("activity", "Activity", FaSolidIcon.CHART_SIMPLE),
    BALANCES("balances", "Balances", FaSolidIcon.SCALE_BALANCED)
}

private fun insidePill(point: Offset, width: Int, height: Int): Boolean {
    val radius = minOf(width, height) / 2f
    val center = Offset(point.x.coerceIn(radius, width - radius), height / 2f)
    return (point - center).getDistanceSquared() <= radius * radius
}

@Composable
fun FloatingBottomNavigationBar(
    selectedDestination: TopLevelDestination,
    onSelectDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val destinations = TopLevelDestination.entries
    val selected = selectedDestination.ordinal
    val onSelect by rememberUpdatedState(onSelectDestination)
    val reducedMotion = !LocalExpressiveMotionEnabled.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var drag by remember { mutableStateOf<Float?>(null) }
    var pressedIndex by remember { mutableStateOf<Int?>(null) }
    val preview = pressedIndex ?: selected
    val settled by animateFloatAsState(
        targetValue = drag ?: selected.toFloat(),
        animationSpec = if (drag != null || reducedMotion) snap() else spring(dampingRatio = 1f, stiffness = 550f),
        label = "tabIndicator"
    )
    Box(
        modifier.fillMaxWidth().navigationBarsPadding().padding(
            horizontal = AutoSplitSpacing.ScreenHorizontal,
            vertical = AutoSplitSpacing.FloatingBarBottomMargin
        ),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            Modifier.widthIn(max = AutoSplitSpacing.MaxContentWidth).fillMaxWidth().height(64.dp)
        ) {
            val inset = 8.dp
            val gap = 6.dp
            val slot = (maxWidth - inset * 2 - gap * (destinations.size - 1)) / destinations.size
            val step = slot + gap
            LiquidGlassSurface(
                shape = CircleShape,
                reducedMotion = reducedMotion,
                modifier = Modifier.fillMaxSize().pointerInput(selected, step, rtl) {
                    fun fractionAt(x: Float): Float {
                        val local = if (rtl) size.width - x else x
                        return ((local - inset.toPx() - slot.toPx() / 2f) / step.toPx())
                            .coerceIn(0f, destinations.lastIndex.toFloat())
                    }
                    awaitEachGesture {
                        // One owner for pointer navigation. Selectable retains keyboard and TalkBack actions.
                        val down = awaitFirstDown(pass = PointerEventPass.Initial)
                        if (!insidePill(down.position, size.width, size.height)) return@awaitEachGesture
                        // Leave down/up untouched so each Material tab can complete a normal tap.
                        // This parent only claims the stream after horizontal intent is clear.
                        pressedIndex = fractionAt(down.position.x).roundToInt()
                        var tracking = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.singleOrNull() ?: break
                                if (change.id != down.id || change.isConsumed) break
                                val position = change.position
                                val delta = position - down.position
                                val inside = insidePill(position, size.width, size.height)
                                val fraction = fractionAt(position.x)
                                if (!tracking && delta.getDistance() > viewConfiguration.touchSlop) {
                                    if (abs(delta.y) >= abs(delta.x)) break
                                    tracking = true
                                }
                                if (!change.pressed) {
                                    if (tracking) {
                                        change.consume()
                                        val target = fraction.roundToInt()
                                        if (inside && target != selected) onSelect(destinations[target])
                                    }
                                    break
                                }
                                if (tracking) {
                                    // Direct manipulation remains 1:1 even when motion is reduced;
                                    // only the settle animation is removed in that mode.
                                    drag = fraction
                                    pressedIndex = if (inside) fraction.roundToInt() else null
                                    change.consume()
                                }
                            }
                        } finally {
                            drag = null
                            pressedIndex = null
                        }
                    }
                }
            ) {
                Box(Modifier.fillMaxSize().padding(horizontal = inset, vertical = 7.dp)) {
                    Box(
                        Modifier.offset { IntOffset(((drag ?: settled) * step.toPx()).roundToInt(), 0) }
                            .width(slot).height(50.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                    )
                    Row(
                        Modifier.fillMaxSize().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        destinations.forEachIndexed { index, destination ->
                            val highlighted = index == preview
                            val color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            Column(
                                Modifier.weight(1f).height(50.dp).selectable(
                                    selected = index == selected,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { if (index != selected) onSelect(destination) }
                                ).background(
                                    color = if (pressedIndex == index && (drag == null || reducedMotion))
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                    else androidx.compose.ui.graphics.Color.Transparent,
                                    shape = CircleShape
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                            ) {
                                FaIcon(destination.icon, null, size = 17.dp, tint = color)
                                Text(
                                    destination.label,
                                    color = color,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium
                                    ),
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
fun FloatingAddExpenseButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    LiquidGlassSurface(
        shape = shape,
        shadowElevation = 14.dp,
        tintAlpha = 0.72f,
        reducedMotion = !LocalExpressiveMotionEnabled.current,
        modifier = modifier.size(AutoSplitSpacing.FabSize).elasticClickable(
            weight = PressWeight.MEDIUM, shape = shape, role = Role.Button,
            onClickLabel = "Add expense", onClick = onClick
        )
    ) {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.76f)),
            contentAlignment = Alignment.Center
        ) {
            FaIcon(FaSolidIcon.PLUS, "Add expense", size = 20.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
