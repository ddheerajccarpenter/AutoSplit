package com.autosplit.app.core.motion

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.max

@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    var reducedMotion by remember(context) {
        mutableStateOf(readAnimatorScaleZero(context))
    }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reducedMotion = readAnimatorScaleZero(context)
            }
        }
        runCatching {
            resolver.registerContentObserver(uri, false, observer)
        }
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }

    return reducedMotion
}

private fun readAnimatorScaleZero(context: Context): Boolean {
    return runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)
}

enum class PressWeight(
    val compressDelta: Float,
    val maxTiltDeg: Float,
    val shiftFraction: Float,
    val holeShadowAlpha: Float
) {
    /** Crisp pills, chips, and compact controls */
    LIGHT(compressDelta = 0.045f, maxTiltDeg = 6.5f, shiftFraction = 0.025f, holeShadowAlpha = 0.13f),
    /** Standard buttons, nav tabs, and FAB */
    MEDIUM(compressDelta = 0.065f, maxTiltDeg = 9.0f, shiftFraction = 0.032f, holeShadowAlpha = 0.16f),
    /** Heavy cards, summary tiles, and list rows */
    HEAVY(compressDelta = 0.055f, maxTiltDeg = 10.5f, shiftFraction = 0.036f, holeShadowAlpha = 0.18f)
}

@Stable
class DirectionalPressController internal constructor() {
    var isTouchDown by mutableStateOf(false)
        internal set
    var normX by mutableFloatStateOf(0f)
        internal set
    var normY by mutableFloatStateOf(0f)
        internal set
    var touchPx by mutableStateOf(Offset.Unspecified)
        internal set
    var componentSize by mutableStateOf(IntSize.Zero)
        internal set
    var depth by mutableFloatStateOf(0f)
        internal set
}

@Composable
fun rememberDirectionalPressController(): DirectionalPressController {
    return remember { DirectionalPressController() }
}

/**
 * Physical 4-side directional press-dent ("hole" pocket) + heavy-in / elastic-bounce release.
 * Pressing near any side tilts and recesses that side backward along Z while casting a localized
 * concave pocket shadow around the contact point, then snaps back elastically on release.
 */
fun Modifier.elasticDirectionalPress(
    controller: DirectionalPressController? = null,
    interactionSource: InteractionSource? = null,
    enabled: Boolean = true,
    weight: PressWeight = PressWeight.MEDIUM,
    shape: Shape = RectangleShape,
    triggerHapticOnRelease: Boolean = true
): Modifier = composed {
    val activeController = controller ?: rememberDirectionalPressController()
    val reducedMotion = rememberReducedMotionEnabled()
    val haptic = LocalHapticFeedback.current
    val interactionPressed by (interactionSource?.collectIsPressedAsState() ?: remember { mutableStateOf(false) })
    val effectivelyPressed = enabled && (activeController.isTouchDown || interactionPressed)

    val depthAnim = remember { Animatable(0f) }
    var wasPressed by remember { mutableStateOf(false) }

    val pressDownSpring = remember {
        // Dense, weighted physical compression as thumb presses into the surface
        spring<Float>(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessMedium
        )
    }
    val releaseBounceSpring = remember {
        // Elastic underdamped rebound past flat so the surface springs back to life
        spring<Float>(
            dampingRatio = 0.44f,
            stiffness = Spring.StiffnessMediumLow
        )
    }

    LaunchedEffect(effectivelyPressed, reducedMotion) {
        if (reducedMotion) {
            depthAnim.snapTo(0f)
            activeController.depth = 0f
            wasPressed = false
            return@LaunchedEffect
        }
        if (effectivelyPressed) {
            wasPressed = true
            depthAnim.animateTo(1f, animationSpec = pressDownSpring) {
                activeController.depth = value
            }
        } else {
            if (wasPressed && triggerHapticOnRelease) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            wasPressed = false
            depthAnim.animateTo(0f, animationSpec = releaseBounceSpring) {
                activeController.depth = value
            }
        }
    }

    val currentDepth = if (reducedMotion) 0f else depthAnim.value
    val nx = activeController.normX
    val ny = activeController.normY

    this
        .onSizeChanged { activeController.componentSize = it }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                activeController.touchPx = down.position
                activeController.normX = ((down.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                activeController.normY = ((down.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                activeController.isTouchDown = true
                try {
                    waitForUpOrCancellation()
                } finally {
                    activeController.isTouchDown = false
                }
            }
        }
        .graphicsLayer {
            if (!reducedMotion && abs(currentDepth) > 0.0005f) {
                val clampedPositive = currentDepth.coerceAtLeast(-0.3f)
                val stretchBias = (abs(nx) - abs(ny)) * 0.018f * clampedPositive
                scaleX = (1f - weight.compressDelta * clampedPositive - stretchBias).coerceIn(0.84f, 1.06f)
                scaleY = (1f - weight.compressDelta * clampedPositive + stretchBias).coerceIn(0.84f, 1.06f)

                // Tilt the pressed edge backward into Z; keep slight fulcrum opposite the press
                rotationY = nx * weight.maxTiltDeg * currentDepth
                rotationX = -ny * weight.maxTiltDeg * currentDepth
                cameraDistance = 9.5f * density

                // Subtle translational sink toward the pressed edge
                translationX = nx * size.width * weight.shiftFraction * currentDepth
                translationY = ny * size.height * weight.shiftFraction * currentDepth
                transformOrigin = TransformOrigin(
                    pivotFractionX = (0.5f - nx * 0.12f).coerceIn(0.3f, 0.7f),
                    pivotFractionY = (0.5f - ny * 0.12f).coerceIn(0.3f, 0.7f)
                )
            }
        }
        .clip(shape)
        .drawWithContent {
            drawContent()
            if (!reducedMotion && currentDepth > 0.01f) {
                val center = if (activeController.touchPx != Offset.Unspecified) {
                    activeController.touchPx
                } else {
                    Offset(size.width / 2f, size.height / 2f)
                }
                val radius = max(size.width, size.height).coerceAtLeast(1f) * 0.85f
                val holeAlpha = (weight.holeShadowAlpha * currentDepth).coerceIn(0f, 0.24f)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = holeAlpha),
                            Color.Black.copy(alpha = holeAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = radius
                    )
                )
            }
        }
}

/**
 * Convenience clickable modifier with 4-quadrant directional elastic dent + bounce physics
 * and zero opaque crossfade/ripple washout.
 */
fun Modifier.elasticClickable(
    enabled: Boolean = true,
    weight: PressWeight = PressWeight.HEAVY,
    shape: Shape = RectangleShape,
    role: Role? = null,
    onClickLabel: String? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val controller = rememberDirectionalPressController()
    this
        .elasticDirectionalPress(
            controller = controller,
            interactionSource = interactionSource,
            enabled = enabled,
            weight = weight,
            shape = shape
        )
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = onClick
        )
}

data class SpringPressState(
    val scale: Float,
    val highlightShiftProgress: Float,
    val normX: Float = 0f,
    val normY: Float = 0f
)

@Composable
fun rememberSpringPressState(
    interactionSource: InteractionSource,
    reducedMotion: Boolean,
    pressedScale: Float = 0.95f
): State<SpringPressState> {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleAnim = remember { Animatable(1f) }
    val highlightAnim = remember { Animatable(0f) }

    val compressSpring = remember {
        spring<Float>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMedium)
    }
    val bounceSpring = remember {
        spring<Float>(dampingRatio = 0.46f, stiffness = Spring.StiffnessMediumLow)
    }

    LaunchedEffect(isPressed, reducedMotion) {
        if (reducedMotion) {
            scaleAnim.snapTo(1f)
            highlightAnim.snapTo(0f)
        } else {
            val targetScale = if (isPressed) pressedScale else 1f
            val targetHighlight = if (isPressed) 1f else 0f
            val spec = if (isPressed) compressSpring else bounceSpring
            scaleAnim.animateTo(targetScale, animationSpec = spec)
            highlightAnim.animateTo(targetHighlight, animationSpec = spec)
        }
    }

    return remember(scaleAnim.value, highlightAnim.value) {
        mutableStateOf(
            SpringPressState(
                scale = scaleAnim.value,
                highlightShiftProgress = highlightAnim.value
            )
        )
    }
}

fun Modifier.springPressScale(
    pressState: SpringPressState
): Modifier = graphicsLayer {
    scaleX = pressState.scale
    scaleY = pressState.scale
}
