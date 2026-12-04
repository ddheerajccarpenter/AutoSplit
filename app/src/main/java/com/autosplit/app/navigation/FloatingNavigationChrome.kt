package com.autosplit.app.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LiquidGlassSurface
import com.autosplit.app.ui.theme.AutoSplitSpacing
import com.autosplit.app.ui.theme.LocalAutoSplitExtendedColors
import com.autosplit.app.ui.theme.LocalExpressiveMotionEnabled
import com.autosplit.app.ui.theme.LocalThemeDarkProgress
import kotlinx.coroutines.delay
import kotlin.math.PI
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

/**
 * Deterministic release boundary for hold-to-swipe navigation:
 * accepts slight thumb drift around the bar (±24dp horizontal, ±28dp vertical) while
 * cleanly canceling if the finger is dragged outside that tolerance before release.
 */
private fun isWithinBarSwipeBounds(
    point: Offset,
    barWidthPx: Float,
    barHeightPx: Float,
    horizontalTolerancePx: Float,
    verticalTolerancePx: Float
): Boolean {
    return point.x in -horizontalTolerancePx..(barWidthPx + horizontalTolerancePx) &&
        point.y in -verticalTolerancePx..(barHeightPx + verticalTolerancePx)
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
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    // Transient hold-to-swipe preview index (only differs from committed `selected` while pointer is active)
    var pressedIndex by remember { mutableStateOf<Int?>(null) }
    var isHoldOrDragging by remember { mutableStateOf(false) }
    var pointerNormXInTab by remember { mutableFloatStateOf(0f) }

    // Cancel stale transient state if reduced-motion setting changes mid-gesture
    val activeTargetIndex = pressedIndex ?: selected

    // Trigger subtle haptic when hold-to-swipe moves preview across tabs
    LaunchedEffect(pressedIndex, isHoldOrDragging) {
        if (isHoldOrDragging && pressedIndex != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Hold timer for tactile bump-pop preview before dragging starts
    LaunchedEffect(pressedIndex) {
        if (pressedIndex != null && !isHoldOrDragging) {
            delay(210L)
            if (pressedIndex != null) {
                isHoldOrDragging = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }

    val barHeight = 64.dp
    val headroom = 8.dp
    val inset = 8.dp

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
        Box(
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxWidth()
                .height(barHeight + headroom)
        ) {
            val horizontalTolerancePx = with(density) { 24.dp.toPx() }
            val verticalTolerancePx = with(density) { 28.dp.toPx() }
            val insetPx = with(density) { inset.toPx() }
            val headroomPx = with(density) { headroom.toPx() }

            // Unified bar pointer container anchored to the bottom bar region
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(barHeight)
                    .pointerInput(selected, rtl) {
                        val contentWidthPx = (size.width - insetPx * 2f).coerceAtLeast(1f)
                        val slotWidthPx = contentWidthPx / destinations.size

                        fun indexAt(x: Float): Int {
                            val localX = if (rtl) size.width - x else x
                            val raw = ((localX - insetPx) / slotWidthPx).toInt()
                            return raw.coerceIn(0, destinations.lastIndex)
                        }

                        fun localNormX(x: Float, index: Int): Float {
                            val localX = if (rtl) size.width - x else x
                            val slotCenter = insetPx + (index + 0.5f) * slotWidthPx
                            return ((localX - slotCenter) / (slotWidthPx * 0.5f)).coerceIn(-1f, 1f)
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(pass = PointerEventPass.Initial)
                            if (down.position.x < 0f || down.position.x > size.width ||
                                down.position.y < -headroomPx || down.position.y > size.height
                            ) {
                                return@awaitEachGesture
                            }

                            val startIdx = indexAt(down.position.x)
                            pressedIndex = startIdx
                            pointerNormXInTab = localNormX(down.position.x, startIdx)
                            var tracking = false

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.singleOrNull() ?: break
                                    if (change.id != down.id || change.isConsumed) break

                                    val pos = change.position
                                    val delta = pos - down.position
                                    val inside = isWithinBarSwipeBounds(
                                        point = pos,
                                        barWidthPx = size.width.toFloat(),
                                        barHeightPx = size.height.toFloat(),
                                        horizontalTolerancePx = horizontalTolerancePx,
                                        verticalTolerancePx = verticalTolerancePx
                                    )

                                    if (!tracking && delta.getDistance() > viewConfiguration.touchSlop) {
                                        if (!isHoldOrDragging && abs(delta.y) > abs(delta.x) * 1.4f && !inside) break
                                        tracking = true
                                        isHoldOrDragging = true
                                    }

                                    if (!change.pressed) {
                                        if (tracking) {
                                            change.consume()
                                            if (inside) {
                                                val targetIdx = indexAt(pos.x)
                                                if (targetIdx != selected) {
                                                    onSelect(destinations[targetIdx])
                                                }
                                            }
                                        }
                                        break
                                    }

                                    if (inside) {
                                        val hovered = indexAt(pos.x)
                                        pressedIndex = hovered
                                        pointerNormXInTab = localNormX(pos.x, hovered)
                                    } else {
                                        pressedIndex = null
                                    }

                                    if (tracking) {
                                        change.consume()
                                    }
                                }
                            } finally {
                                pressedIndex = null
                                isHoldOrDragging = false
                                pointerNormXInTab = 0f
                            }
                        }
                    }
            ) {
                // Stationary liquid glass bar backdrop clipped to CircleShape; siblings above stay unclipped
                // so the active item's upward bump-pop never clips against the bar edge.
                LiquidGlassSurface(
                    shape = CircleShape,
                    reducedMotion = reducedMotion,
                    modifier = Modifier.fillMaxSize()
                ) {}

                // Unclipped tab items row; each tab owns its own organic bump-pop pill
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = inset, vertical = 6.dp)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEachIndexed { index, destination ->
                        val isCommitted = index == selected
                        val isTargeted = index == activeTargetIndex
                        val isPressedHere = pressedIndex == index

                        BumpPopNavItem(
                            destination = destination,
                            isCommitted = isCommitted,
                            isTargeted = isTargeted,
                            isPressedHere = isPressedHere,
                            isHoldPreview = isHoldOrDragging && isPressedHere,
                            pointerNormX = if (isPressedHere) pointerNormXInTab else 0f,
                            reducedMotion = reducedMotion,
                            onClick = {
                                if (index != selected) {
                                    onSelect(destination)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .zIndex(if (isTargeted) 2f else 0f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BumpPopNavItem(
    destination: TopLevelDestination,
    isCommitted: Boolean,
    isTargeted: Boolean,
    isPressedHere: Boolean,
    isHoldPreview: Boolean,
    pointerNormX: Float,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val darkProgress = LocalThemeDarkProgress.current
    val extendedColors = LocalAutoSplitExtendedColors.current
    val density = LocalDensity.current

    // 0f = contracted into surface, 1f = popped & resting elevated
    val activationAnim = remember { Animatable(if (isTargeted) 1f else 0f) }
    // 0f = unpressed, 1f = finger pressing down
    val pressAnim = remember { Animatable(0f) }

    LaunchedEffect(isTargeted, reducedMotion) {
        val target = if (isTargeted) 1f else 0f
        if (reducedMotion) {
            activationAnim.snapTo(target)
        } else if (isTargeted) {
            activationAnim.animateTo(1f, animationSpec = AutoSplitMotion.navBumpPopSpring())
        } else {
            activationAnim.animateTo(0f, animationSpec = AutoSplitMotion.navContractSpring())
        }
    }

    LaunchedEffect(isPressedHere, reducedMotion) {
        if (isPressedHere) {
            // Immediate tactile touch-down response within the next rendered frame
            pressAnim.snapTo(1f)
        } else if (reducedMotion) {
            pressAnim.snapTo(0f)
        } else {
            pressAnim.animateTo(0f, animationSpec = AutoSplitMotion.navPressReleaseSpring())
        }
    }

    val colorSpec = if (reducedMotion) snap<Color>() else AutoSplitMotion.filterColorSpec()
    val contentColor by animateColorAsState(
        targetValue = if (isTargeted) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = colorSpec,
        label = "navItemContentColor"
    )
    val pillBaseColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.primaryContainer,
        animationSpec = colorSpec,
        label = "navPillBase"
    )

    val activation = activationAnim.value
    val press = pressAnim.value
    // Mid-pop bell curve (peaks at 1.0 during activation transit, settles cleanly to 0 at rest)
    val clampedAct = activation.coerceIn(0f, 1f)
    val midPop = if (reducedMotion) 0f else sin(PI.toFloat() * clampedAct)

    val upwardBumpPx = with(density) {
        if (reducedMotion) 0f
        else {
            val restLift = AutoSplitMotion.NavRestingUpwardBump.toPx() * activation.coerceAtLeast(0f)
            val popLift = AutoSplitMotion.NavPopExtraLift.toPx() * midPop
            val holdLift = if (isHoldPreview) 1.5.dp.toPx() else 0f
            val pressDip = 1.6.dp.toPx() * press * (1f - 0.5f * if (isHoldPreview) 1f else 0f)
            (restLift + popLift + holdLift - pressDip).coerceAtLeast(0f)
        }
    }

    // Vertical stretch is noticeably stronger than horizontal expansion during the pop
    val pillScaleX = if (reducedMotion) 1f else {
        (0.84f + 0.16f * activation + AutoSplitMotion.NAV_POP_SCALE_X_BOOST * midPop) *
            (1f - (1f - AutoSplitMotion.NAV_PRESS_SCALE) * press)
    }
    val pillScaleY = if (reducedMotion) 1f else {
        (0.78f + 0.22f * activation + AutoSplitMotion.NAV_POP_SCALE_Y_BOOST * midPop) *
            (1f - (1f - AutoSplitMotion.NAV_PRESS_SCALE) * press)
    }

    // Content (icon + label) moves cohesively with the pill and scales subtly on pop
    val contentScale = if (reducedMotion) 1f else {
        val restBoost = (AutoSplitMotion.NAV_ICON_REST_SCALE - 1f) * clampedAct
        val popBoost = AutoSplitMotion.NAV_ICON_POP_BOOST * midPop
        val pressCompress = 0.03f * press
        (1f + restBoost + popBoost - pressCompress).coerceIn(0.95f, 1.09f)
    }

    val cornerRadius = if (reducedMotion) {
        AutoSplitMotion.NavPillRestingCornerRadius
    } else {
        val emerging = AutoSplitMotion.NavPillEmergingCornerRadius.value
        val resting = AutoSplitMotion.NavPillRestingCornerRadius.value
        (emerging + (resting - emerging) * clampedAct).dp
    }
    val pillShape = RoundedCornerShape(cornerRadius)
    val pillAlpha = if (reducedMotion) (if (isTargeted) 1f else 0f) else clampedAct

    val restElevation = if (reducedMotion) 0.dp else (5.5f * clampedAct + 2f * midPop).dp
    val tiltDeg = if (reducedMotion) 0f else pointerNormX * 3.5f * press

    val rimTopColor = androidx.compose.ui.graphics.lerp(
        Color.White.copy(alpha = 0.85f * pillAlpha),
        Color(0xFF9AC0FF).copy(alpha = 0.48f * pillAlpha),
        darkProgress
    )
    val rimBottomColor = androidx.compose.ui.graphics.lerp(
        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f * pillAlpha),
        Color(0xFF496B9E).copy(alpha = 0.35f * pillAlpha),
        darkProgress
    )

    Box(
        modifier = modifier
            .height(52.dp)
            .padding(horizontal = 3.dp)
            .selectable(
                selected = isCommitted,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        // Active / preview bump-pop pill (elevated, organically morphing, localized directional sheen)
        if (pillAlpha > 0.01f || press > 0.01f) {
            val touchBumpAlpha = if (pillAlpha <= 0.01f && press > 0.01f) 0.14f * press else 0f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = -upwardBumpPx
                        scaleX = if (pillAlpha <= 0.01f) 1f - 0.03f * press else pillScaleX
                        scaleY = if (pillAlpha <= 0.01f) 1f - 0.03f * press else pillScaleY
                        rotationY = tiltDeg
                        cameraDistance = 12f * density.density
                        alpha = if (pillAlpha <= 0.01f) press else pillAlpha
                    }
                    .shadow(
                        elevation = restElevation,
                        shape = pillShape,
                        ambientColor = Color.Black.copy(alpha = lerp(0.16f, 0.42f, darkProgress)),
                        spotColor = Color.Black.copy(alpha = lerp(0.22f, 0.50f, darkProgress))
                    )
                    .clip(pillShape)
                    .background(
                        color = if (pillAlpha <= 0.01f) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = touchBumpAlpha)
                        } else {
                            pillBaseColor
                        }
                    )
                    .drawWithContent {
                        drawContent()
                        if (pillAlpha > 0.01f) {
                            // Subtle top-down directional highlight so the pill reads as an elevated soft surface
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        extendedColors.glassRimTopLeft.copy(alpha = lerp(0.42f, 0.16f, darkProgress)),
                                        Color.Transparent
                                    )
                                )
                            )
                            if (press > 0.01f) {
                                val focusX = size.width * (0.5f + 0.35f * pointerNormX)
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            contentColor.copy(alpha = 0.12f * press),
                                            Color.Transparent
                                        ),
                                        center = Offset(focusX, size.height * 0.5f),
                                        radius = size.maxDimension * 0.65f
                                    )
                                )
                            }
                        }
                    }
                    .then(
                        if (pillAlpha > 0.05f) {
                            Modifier.border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(listOf(rimTopColor, rimBottomColor)),
                                shape = pillShape
                            )
                        } else {
                            Modifier
                        }
                    )
            )
        }

        // Foreground icon + label travel as one cohesive unit with the bump
        Column(
            modifier = Modifier
                .graphicsLayer {
                    translationY = -upwardBumpPx
                    scaleX = contentScale
                    scaleY = contentScale
                    rotationY = tiltDeg * 0.7f
                    cameraDistance = 12f * density.density
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
        ) {
            FaIcon(
                icon = destination.icon,
                contentDescription = null,
                size = 17.dp,
                tint = contentColor
            )
            Text(
                text = destination.label,
                color = contentColor,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (isTargeted) FontWeight.SemiBold else FontWeight.Medium
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
        modifier = modifier
            .size(AutoSplitSpacing.FabSize)
            .elasticClickable(
                weight = PressWeight.MEDIUM,
                shape = shape,
                highlightColor = MaterialTheme.colorScheme.onPrimaryContainer,
                role = Role.Button,
                onClickLabel = "Add expense",
                onClick = onClick
            )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.76f)),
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
