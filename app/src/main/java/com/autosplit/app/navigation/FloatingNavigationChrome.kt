package com.autosplit.app.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticDirectionalPress
import com.autosplit.app.core.motion.rememberDirectionalPressController
import com.autosplit.app.core.motion.rememberReducedMotionEnabled
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LiquidGlassSurface
import com.autosplit.app.ui.theme.AutoSplitSpacing
import com.autosplit.app.ui.theme.LocalAutoSplitDarkTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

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
 * Progressive rubber-banding at bar ends copied directly from web LensTrack (`constant = 0.55`).
 */
internal fun rubberBandDrag(
    rawX: Float,
    minX: Float,
    maxX: Float,
    givePx: Float,
    constant: Float = 0.55f
): Float {
    if (givePx <= 0f) return rawX.coerceIn(minX, maxX)
    if (rawX < minX) {
        val overshoot = rawX - minX
        val sign = sign(overshoot)
        val x = abs(overshoot)
        return minX + sign * (1f - 1f / (x * constant / givePx + 1f)) * givePx
    }
    if (rawX > maxX) {
        val overshoot = rawX - maxX
        val sign = sign(overshoot)
        val x = abs(overshoot)
        return maxX + sign * (1f - 1f / (x * constant / givePx + 1f)) * givePx
    }
    return rawX
}

internal fun nearestDestinationIndex(xPx: Float, slotStepPx: Float, count: Int): Int {
    if (count <= 1 || slotStepPx <= 0f) return 0
    return (xPx / slotStepPx).roundToInt().coerceIn(0, count - 1)
}

internal fun isReleaseInsideBarBounds(
    xPx: Float,
    yPx: Float,
    widthPx: Float,
    heightPx: Float,
    slopXPx: Float,
    slopYPx: Float
): Boolean {
    return xPx >= -slopXPx && xPx <= widthPx + slopXPx &&
        yPx >= -slopYPx && yPx <= heightPx + slopYPx
}

internal fun computeDirectionalSquash(
    velocityXPxPerSec: Float,
    maxSquash: Float = 0.14f,
    referenceSpeedPxPerSec: Float = 1500f
): Float {
    return maxSquash * tanh(abs(velocityXPxPerSec) / referenceSpeedPxPerSec)
}

@Composable
fun FloatingBottomNavigationBar(
    selectedDestination: TopLevelDestination,
    onSelectDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val destinations = TopLevelDestination.entries
    val count = destinations.size
    val reducedMotion = rememberReducedMotionEnabled()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val scope = rememberCoroutineScope()

    val latestSelected by rememberUpdatedState(selectedDestination)
    val latestOnSelect by rememberUpdatedState(onSelectDestination)

    var targetRestIndex by remember { mutableIntStateOf(selectedDestination.ordinal) }
    var isLifted by remember { mutableStateOf(false) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    var pressedTapIndex by remember { mutableIntStateOf(-1) }

    val lensXAnim = remember { Animatable(0f) }
    val liftAnim = remember { Animatable(0f) }
    val squashAnim = remember { Animatable(0f) }

    val liftSpring = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 580f) }
    val settleSpring = remember { spring<Float>(dampingRatio = 0.82f, stiffness = 600f) }
    val snapSpring = remember { spring<Float>(dampingRatio = 0.72f, stiffness = 310f) }
    val jellySpring = remember { spring<Float>(dampingRatio = 0.30f, stiffness = 420f) }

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
        // Outer bar host MUST NOT clip so the lifted Liquid Glass lens rises freely above top edge
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxWidth()
                .height(64.dp)
                .pointerInput(reducedMotion, latestSelected) {
                    val barWidthPx = size.width.toFloat()
                    val barHeightPx = size.height.toFloat()
                    val padXPx = with(density) { 8.dp.toPx() }
                    val gapPx = with(density) { 6.dp.toPx() }
                    val slotWidthPx = (barWidthPx - 2f * padXPx - 2f * gapPx) / count
                    val slotStepPx = slotWidthPx + gapPx
                    val maxX = (count - 1) * slotStepPx
                    val maxGivePx = with(density) { 14.dp.toPx() }
                    val forgivenessXPx = with(density) { 32.dp.toPx() }
                    val forgivenessYPx = with(density) { 44.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downLocalX = (down.position.x - padXPx).coerceAtLeast(0f)
                        val downIndex = nearestDestinationIndex(downLocalX, slotStepPx, count)
                        pressedTapIndex = downIndex

                        val touchSlop = viewConfiguration.touchSlop
                        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

                        var tappedUp = false
                        var abortedEarly = false
                        var latestPos = down.position

                        val timedResult = withTimeoutOrNull(longPressTimeoutMs) {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || change.isConsumed) {
                                    abortedEarly = true
                                    return@withTimeoutOrNull true
                                }
                                if (change.changedToUpIgnoreConsumed()) {
                                    latestPos = change.position
                                    tappedUp = true
                                    return@withTimeoutOrNull true
                                }
                                if ((change.position - down.position).getDistance() > touchSlop) {
                                    latestPos = change.position
                                    abortedEarly = true
                                    return@withTimeoutOrNull false
                                }
                                latestPos = change.position
                            }
                        }

                        if (tappedUp) {
                            val targetDest = destinations[downIndex]
                            pressedTapIndex = -1
                            if (targetDest != latestSelected) {
                                targetRestIndex = targetDest.ordinal
                                scope.launch {
                                    val destX = targetDest.ordinal * slotStepPx
                                    if (reducedMotion) lensXAnim.snapTo(destX)
                                    else lensXAnim.animateTo(destX, snapSpring)
                                }
                                latestOnSelect(targetDest)
                            }
                            return@awaitEachGesture
                        }

                        if (abortedEarly) {
                            pressedTapIndex = -1
                            return@awaitEachGesture
                        }

                        // A hold anywhere on the navbar previews the tab under the finger.
                        if (timedResult == null) {
                            isLifted = true
                            pressedTapIndex = -1
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                            val anchorX = downIndex * slotStepPx
                            val startPointerX = latestPos.x
                            var currentDragX = anchorX
                            previewIndex = downIndex

                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, latestPos)

                            if (!reducedMotion) {
                                scope.launch { liftAnim.animateTo(1f, liftSpring) }
                            }

                            var completed = false
                            var releaseX = latestPos.x
                            var releaseY = latestPos.y
                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (change == null) break
                                    if (change.changedToUpIgnoreConsumed()) {
                                        releaseX = change.position.x
                                        releaseY = change.position.y
                                        completed = true
                                        change.consume()
                                        break
                                    }
                                    if (!change.pressed) break
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)

                                    val rawX = anchorX + (change.position.x - startPointerX)
                                    currentDragX = rubberBandDrag(
                                        rawX = rawX,
                                        minX = 0f,
                                        maxX = maxX,
                                        givePx = min(maxGivePx, slotStepPx * 0.14f)
                                    )
                                    val vx = velocityTracker.calculateVelocity().x
                                    val hovered = nearestDestinationIndex(currentDragX, slotStepPx, count)
                                    if (hovered != previewIndex) {
                                        previewIndex = hovered
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch {
                                        lensXAnim.snapTo(currentDragX)
                                        if (reducedMotion) squashAnim.snapTo(0f)
                                        else squashAnim.animateTo(computeDirectionalSquash(vx), jellySpring)
                                    }
                                }

                                val releaseInside = completed && isReleaseInsideBarBounds(
                                    releaseX, releaseY, barWidthPx, barHeightPx,
                                    forgivenessXPx, forgivenessYPx
                                )
                                val chosenIndex = if (releaseInside) {
                                    nearestDestinationIndex(currentDragX, slotStepPx, count)
                                } else latestSelected.ordinal
                                val target = destinations[chosenIndex]

                                if (releaseInside && target != latestSelected) {
                                    latestOnSelect(target)
                                }
                                targetRestIndex = if (releaseInside) chosenIndex else latestSelected.ordinal
                                previewIndex = null
                                pressedTapIndex = -1
                                isLifted = false
                                scope.launch {
                                    if (reducedMotion) {
                                        squashAnim.snapTo(0f)
                                        liftAnim.snapTo(0f)
                                        lensXAnim.snapTo(targetRestIndex * slotStepPx)
                                    } else {
                                        launch { squashAnim.animateTo(0f, jellySpring) }
                                        launch { liftAnim.animateTo(0f, settleSpring) }
                                        launch { lensXAnim.animateTo(targetRestIndex * slotStepPx, snapSpring) }
                                    }
                                }
                            } finally {
                                // System gesture cancellation must not leave a floating lens behind.
                                if (isLifted) {
                                    isLifted = false
                                    previewIndex = null
                                    pressedTapIndex = -1
                                    scope.launch {
                                        if (reducedMotion) {
                                            liftAnim.snapTo(0f)
                                            squashAnim.snapTo(0f)
                                            lensXAnim.snapTo(latestSelected.ordinal * slotStepPx)
                                        } else {
                                            launch { liftAnim.animateTo(0f, settleSpring) }
                                            launch { squashAnim.animateTo(0f, jellySpring) }
                                            launch { lensXAnim.animateTo(latestSelected.ordinal * slotStepPx, snapSpring) }
                                        }
                                    }
                                }
                            }
                        } else {
                            pressedTapIndex = -1
                        }
                    }
                }
        ) {
            val horizontalPad = 8.dp
            val verticalPad = 7.dp
            val gap = 6.dp
            val barWidthPx = with(density) { maxWidth.toPx() }
            val padXPx = with(density) { horizontalPad.toPx() }
            val gapPx = with(density) { gap.toPx() }
            val trackWidth = (maxWidth - horizontalPad * 2).coerceAtLeast(1.dp)
            val slotWidth = ((trackWidth - gap * (count - 1)) / count).coerceAtLeast(1.dp)
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val slotStepPx = slotWidthPx + gapPx
            val slotHeight = (maxHeight - verticalPad * 2).coerceAtLeast(1.dp)

            LaunchedEffect(slotStepPx) {
                if (!isLifted && slotStepPx > 0f) {
                    lensXAnim.snapTo(targetRestIndex * slotStepPx)
                }
            }

            // Sync from NavController as single source of truth (e.g. Android Back or quick tap)
            LaunchedEffect(selectedDestination, slotStepPx) {
                if (!isLifted && selectedDestination.ordinal != targetRestIndex) {
                    targetRestIndex = selectedDestination.ordinal
                    val targetX = targetRestIndex * slotStepPx
                    if (reducedMotion) {
                        lensXAnim.snapTo(targetX)
                    } else {
                        lensXAnim.animateTo(targetX, animationSpec = snapSpring)
                    }
                }
            }

            val normalizedFocusX = if (barWidthPx > 0f) {
                ((padXPx + lensXAnim.value + slotWidthPx / 2f) / barWidthPx).coerceIn(0.08f, 0.92f)
            } else {
                0.5f
            }
            val liftProgress = liftAnim.value.coerceIn(0f, 1.08f)
            val squash = if (reducedMotion) 0f else squashAnim.value
            val restingPillAlpha = (1f - liftProgress * 2.2f).coerceIn(0f, 1f)

            // Steady clipped Liquid Glass bar shell (never squashes or jumps vertically)
            LiquidGlassSurface(
                shape = RoundedCornerShape(32.dp),
                shadowElevation = 12.dp,
                highlightFocusX = normalizedFocusX,
                highlightFocusY = 0.30f,
                pressDepth = liftProgress * 0.45f,
                zoomAmount = if (liftProgress > 0.05f) 1.03f else 1.0f,
                reducedMotion = reducedMotion,
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(0f)
            ) {}

            // Rest + Interactive Track (unclipped!)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPad, vertical = verticalPad)
                    /* .pointerInput(slotStepPx, barWidthPx, barHeightPx, reducedMotion) {
                        return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downLocalX = (down.position.x - padXPx).coerceAtLeast(0f)
                            val downIndex = (downLocalX / slotStepPx).toInt().coerceIn(0, count - 1)
                            pressedTapIndex = downIndex

                            val touchSlop = viewConfiguration.touchSlop
                            val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

                            var tappedUp = false
                            var abortedEarly = false
                            var latestPos = down.position

                            val timedResult = withTimeoutOrNull(longPressTimeoutMs) {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (change == null || change.isConsumed) {
                                        abortedEarly = true
                                        return@withTimeoutOrNull true
                                    }
                                    if (change.changedToUpIgnoreConsumed()) {
                                        latestPos = change.position
                                        tappedUp = true
                                        return@withTimeoutOrNull true
                                    }
                                    if ((change.position - down.position).getDistance() > touchSlop) {
                                        latestPos = change.position
                                        abortedEarly = true
                                        return@withTimeoutOrNull false
                                    }
                                    latestPos = change.position
                                }
                            }

                            if (tappedUp) {
                                val targetDest = destinations[downIndex]
                                val insideBar = isReleaseInsideBarBounds(
                                    latestPos.x, latestPos.y, barWidthPx, barHeightPx,
                                    forgivenessXPx, forgivenessYPx
                                )
                                pressedTapIndex = -1
                                if (insideBar && targetDest != latestSelected) {
                                    targetRestIndex = targetDest.ordinal
                                    scope.launch {
                                        val destX = targetDest.ordinal * slotStepPx
                                        if (reducedMotion) lensXAnim.snapTo(destX)
                                        else lensXAnim.animateTo(destX, snapSpring)
                                    }
                                    latestOnSelect(targetDest)
                                }
                                return@awaitEachGesture
                            }

                            if (abortedEarly) {
                                pressedTapIndex = -1
                                return@awaitEachGesture
                            }

                            // timedResult == null => Long-press held!
                            if (timedResult == null && downIndex == latestSelected.ordinal) {
                                // Activate Hold-to-Lift Lens!
                                isLifted = true
                                pressedTapIndex = -1
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                                val anchorX = downIndex * slotStepPx
                                val startPointerX = latestPos.x
                                var currentDragX = anchorX
                                var insideZone = true
                                var lastHoverIdx: Int? = downIndex
                                previewIndex = downIndex

                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, latestPos)

                                scope.launch {
                                    if (reducedMotion) {
                                        liftAnim.snapTo(1f)
                                    } else {
                                        liftAnim.animateTo(1f, liftSpring)
                                    }
                                }

                                var committedRelease = false
                                var releaseX = latestPos.x
                                var releaseY = latestPos.y

                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (change == null) {
                                        break
                                    }
                                    if (change.changedToUpIgnoreConsumed()) {
                                        releaseX = change.position.x
                                        releaseY = change.position.y
                                        committedRelease = true
                                        change.consume()
                                        break
                                    }
                                    if (!change.pressed) {
                                        break
                                    }
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)

                                    val rawX = anchorX + (change.position.x - startPointerX)
                                    currentDragX = rubberBandDrag(
                                        rawX = rawX,
                                        minX = 0f,
                                        maxX = maxX,
                                        givePx = min(maxGivePx, slotStepPx * 0.14f)
                                    )

                                    val vx = velocityTracker.calculateVelocity().x
                                    val squashTarget = if (reducedMotion) {
                                        0f
                                    } else {
                                        computeDirectionalSquash(vx)
                                    }

                                    insideZone = isReleaseInsideBarBounds(
                                        change.position.x,
                                        change.position.y,
                                        barWidthPx,
                                        barHeightPx,
                                        forgivenessXPx,
                                        forgivenessYPx
                                    )
                                    val hovered = if (insideZone) {
                                        nearestDestinationIndex(currentDragX, slotStepPx, count)
                                    } else {
                                        null
                                    }
                                    if (hovered != previewIndex) {
                                        previewIndex = hovered
                                        if (hovered != null && hovered != lastHoverIdx) {
                                            lastHoverIdx = hovered
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }

                                    scope.launch {
                                        lensXAnim.snapTo(currentDragX)
                                        if (reducedMotion) {
                                            squashAnim.snapTo(0f)
                                        } else {
                                            squashAnim.animateTo(squashTarget, jellySpring)
                                        }
                                    }
                                }

                                val releaseInside = committedRelease && isReleaseInsideBarBounds(
                                    releaseX, releaseY, barWidthPx, barHeightPx,
                                    forgivenessXPx, forgivenessYPx
                                )
                                val chosenIndex = if (releaseInside) {
                                    nearestDestinationIndex(currentDragX, slotStepPx, count)
                                } else {
                                    latestSelected.ordinal
                                }

                                isLifted = false
                                previewIndex = null
                                pressedTapIndex = -1
                                targetRestIndex = chosenIndex

                                scope.launch {
                                    if (reducedMotion) {
                                        squashAnim.snapTo(0f)
                                        liftAnim.snapTo(0f)
                                        lensXAnim.snapTo(chosenIndex * slotStepPx)
                                    } else {
                                        launch { squashAnim.animateTo(0f, jellySpring) }
                                        launch { liftAnim.animateTo(0f, settleSpring) }
                                        launch { lensXAnim.animateTo(chosenIndex * slotStepPx, snapSpring) }
                                    }
                                }

                                if (releaseInside && chosenIndex != latestSelected.ordinal) {
                                    latestOnSelect(destinations[chosenIndex])
                                }
                            } else {
                                // Long-press on unselected tab: wait for release without lifting
                                pressedTapIndex = -1
                            }
                        }
                    } */
            ) {
                // Resting pale sage selected pill (hidden cleanly as lifted lens takes over)
                if (restingPillAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .zIndex(1f)
                            .offset { IntOffset(x = lensXAnim.value.roundToInt(), y = 0) }
                            .width(slotWidth)
                            .height(slotHeight)
                            .alpha(restingPillAlpha)
                            .background(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(24.dp)
                            )
                    )
                }

                // Lifted Translucent Liquid Glass Lens — top edge rises above the bar, never clipped
                if (liftProgress > 0.01f) {
                    val overhang = if (reducedMotion) 2.dp else 12.dp
                    val spreadFraction = 0.06f
                    val targetWidth = slotWidth * (1f + spreadFraction * liftProgress)
                    val targetHeight = slotHeight + overhang * liftProgress
                    val extraW = (targetWidth - slotWidth) / 2f
                    // Shift slightly upward so the top edge clearly rises above the bar
                    val verticalLiftOffset = -(4.dp * liftProgress)

                    LiquidGlassSurface(
                        shape = RoundedCornerShape(28.dp),
                        shadowElevation = (16.dp * liftProgress).coerceAtLeast(0.dp),
                        highlightFocusX = 0.5f,
                        highlightFocusY = 0.24f,
                        pressDepth = (0.4f + liftProgress * 0.6f).coerceIn(0f, 1f),
                        zoomAmount = if (reducedMotion) 1.0f else 1.05f,
                        useTranslucentLensFill = true,
                        reducedMotion = reducedMotion,
                        modifier = Modifier
                            .zIndex(1.5f)
                            .offset {
                                IntOffset(
                                    x = (lensXAnim.value - extraW.toPx()).roundToInt(),
                                    y = verticalLiftOffset.toPx().roundToInt()
                                )
                            }
                            .width(targetWidth)
                            .height(targetHeight)
                            .graphicsLayer {
                                alpha = (liftProgress * 3.5f).coerceIn(0f, 1f)
                                if (!reducedMotion) {
                                    scaleX = (1f + squash).coerceIn(0.88f, 1.2f)
                                    scaleY = (1f - squash * 0.6f).coerceIn(0.86f, 1.08f)
                                }
                            }
                    ) {}
                }

                // Crisp Material 3 tab items (sharp icons + labels on top of resting pill & glass lens)
                Row(
                    modifier = Modifier
                        .zIndex(2f)
                        .fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEachIndexed { index, destination ->
                        val isCurrentRoute = destination == selectedDestination
                        val isPreviewed = previewIndex == index
                        val isHighlighted = if (isLifted) isPreviewed else isCurrentRoute
                        val isTappedPress = pressedTapIndex == index && !isLifted

                        val targetContentColor = when {
                            isHighlighted -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val contentColor by animateColorAsState(
                            targetValue = targetContentColor,
                            animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
                            label = "navItemColor"
                        )
                        val itemScale by animateFloatAsState(
                            targetValue = when {
                                reducedMotion -> 1f
                                isLifted && isPreviewed -> 1.07f
                                isTappedPress -> 0.94f
                                else -> 1f
                            },
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                            label = "navItemScale"
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .graphicsLayer {
                                    scaleX = itemScale
                                    scaleY = itemScale
                                }
                                .semantics(mergeDescendants = true) {
                                    role = Role.Tab
                                    selected = isCurrentRoute
                                    onClick(label = destination.label) {
                                        onSelectDestination(destination)
                                        true
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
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
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Medium
                                    ),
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
