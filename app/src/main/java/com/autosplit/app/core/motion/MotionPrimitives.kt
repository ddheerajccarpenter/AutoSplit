package com.autosplit.app.core.motion

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.autosplit.app.ui.theme.LocalExpressiveMotionEnabled

/**
 * Centralized motion design tokens for Auto Split.
 * Spring specs are used for surfaces with physical momentum; tween specs for informational transitions.
 */
object AutoSplitMotion {
    // Informational transition durations (ms)
    const val THEME_COLOR_MS = 220
    const val SCREEN_TRANSITION_MS = 260
    const val CONTENT_FADE_MS = 170
    const val DIALOG_APPEAR_MS = 210
    const val FILTER_SELECT_MS = 190

    // Bottom navigation bump-pop tuning targets
    const val NAV_PRESS_SCALE = 0.965f
    const val NAV_POP_SCALE_Y_BOOST = 0.068f
    const val NAV_POP_SCALE_X_BOOST = 0.022f
    const val NAV_ICON_POP_BOOST = 0.055f
    const val NAV_ICON_REST_SCALE = 1.03f
    val NavRestingUpwardBump = 4.5.dp
    val NavPopExtraLift = 3.0.dp
    val NavPillRestingCornerRadius = 22.dp
    val NavPillEmergingCornerRadius = 17.dp

    // Physical damped springs
    fun buttonReleaseSpring() = spring<Float>(
        dampingRatio = 0.84f,
        stiffness = 560f
    )

    fun cardReleaseSpring() = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 360f
    )

    fun navBumpPopSpring() = spring<Float>(
        dampingRatio = 0.64f,
        stiffness = 340f
    )

    fun navContractSpring() = spring<Float>(
        dampingRatio = 0.88f,
        stiffness = 500f
    )

    fun navPressReleaseSpring() = spring<Float>(
        dampingRatio = 0.62f,
        stiffness = 390f
    )

    fun expandableSizeSpring() = spring<IntSize>(
        dampingRatio = 0.84f,
        stiffness = 420f
    )

    fun screenSlideSpring() = spring<IntOffset>(
        dampingRatio = 0.92f,
        stiffness = 440f
    )

    // Eased specs
    fun themeColorSpec() = tween<Color>(
        durationMillis = THEME_COLOR_MS,
        easing = FastOutSlowInEasing
    )

    fun screenSlideTween() = tween<IntOffset>(
        durationMillis = SCREEN_TRANSITION_MS,
        easing = FastOutSlowInEasing
    )

    fun screenScaleTween() = tween<Float>(
        durationMillis = SCREEN_TRANSITION_MS,
        easing = FastOutSlowInEasing
    )

    fun contentFadeTween(durationMs: Int = CONTENT_FADE_MS) = tween<Float>(
        durationMillis = durationMs,
        easing = FastOutSlowInEasing
    )

    fun filterColorSpec() = tween<Color>(
        durationMillis = FILTER_SELECT_MS,
        easing = FastOutSlowInEasing
    )

    fun filterFloatSpec() = spring<Float>(
        dampingRatio = 0.80f,
        stiffness = 520f
    )
}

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

enum class PressWeight(val compression: Float, val tilt: Float, val shadeAlpha: Float) {
    /** Minimal tonal acknowledgment without tilt (e.g. small switches/checkboxes when subtle) */
    TONAL(0f, 0f, 0.08f),
    /** Small localized motion for switches, checkboxes, and compact indicators */
    SUBTLE(0.015f, 0.8f, 0.09f),
    /** Chips, segmented pills, icon buttons, dropdown triggers, and text buttons */
    LIGHT(0.022f, 1.8f, 0.11f),
    /** Primary and secondary action buttons, FAB */
    MEDIUM(0.032f, 3.2f, 0.13f),
    /** Expense cards, balance cards, and interactive activity rows */
    HEAVY(0.035f, 5.0f, 0.14f)
}

// Main-pass events reach the innermost surface first. Claim only the visual effect;
// click, selection, long press and scroll recognizers retain their original input.
internal val LocalPressOwners = staticCompositionLocalOf { mutableSetOf<PointerId>() }

fun Modifier.elasticDirectionalPress(
    enabled: Boolean = true,
    weight: PressWeight = PressWeight.MEDIUM,
    shape: Shape = RectangleShape,
    highlightColor: Color = Color.Unspecified
): Modifier = composed {
    val owners = LocalPressOwners.current
    val expressive = LocalExpressiveMotionEnabled.current
    val tonal = !expressive || weight == PressWeight.TONAL
    val tint = if (highlightColor != Color.Unspecified) highlightColor else MaterialTheme.colorScheme.onSurface
    var pressed by remember { mutableStateOf(false) }
    var contact by remember { mutableStateOf(Offset.Zero) }

    val depthAnim = remember { Animatable(0f) }
    LaunchedEffect(pressed, tonal, weight) {
        if (pressed) {
            depthAnim.snapTo(1f)
        } else if (tonal) {
            depthAnim.snapTo(0f)
        } else {
            val spec = when (weight) {
                PressWeight.HEAVY -> AutoSplitMotion.cardReleaseSpring()
                else -> AutoSplitMotion.buttonReleaseSpring()
            }
            depthAnim.animateTo(0f, animationSpec = spec)
        }
    }

    this.pointerInput(enabled, owners) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!owners.add(down.id)) return@awaitEachGesture
            try {
                if (!enabled) {
                    // A disabled child also masks its parent's visual response.
                    do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                    return@awaitEachGesture
                }
                contact = down.position
                pressed = true
                while (true) {
                    // Observe after the hierarchy has had the chance to take over scrolling.
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || event.changes.size != 1) break
                    if (change.isConsumed && change.position != change.previousPosition) break
                    val point = change.position
                    if (point.x < 0 || point.x >= size.width || point.y < 0 || point.y >= size.height) break
                    contact = point
                }
            } finally {
                pressed = false
                owners.remove(down.id)
            }
        }
    }.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val layer = obtainGraphicsLayer()
        onDrawWithContent {
            val strength = if (pressed) 1f else depthAnim.value
            if (!enabled || strength <= 0f || size.minDimension <= 0f) {
                drawContent()
            } else if (tonal) {
                drawContent()
                drawOutline(outline, tint.copy(alpha = 0.09f * strength))
            } else {
                val nx = (2f * contact.x / size.width - 1f).coerceIn(-1f, 1f)
                val ny = (2f * contact.y / size.height - 1f).coerceIn(-1f, 1f)
                // Transform recorded pixels only. Layout, semantics and child hit boxes stay fixed.
                layer.scaleX = 1f - weight.compression * strength
                layer.scaleY = layer.scaleX
                layer.rotationY = nx * weight.tilt * strength
                layer.rotationX = -ny * weight.tilt * strength
                layer.cameraDistance = size.maxDimension * 2.2f
                layer.record {
                    this@onDrawWithContent.drawContent()
                    drawOutline(
                        outline,
                        Brush.radialGradient(
                            listOf(tint.copy(alpha = weight.shadeAlpha * strength), tint.copy(alpha = 0f)),
                            center = contact,
                            radius = size.maxDimension * 0.72f
                        )
                    )
                }
                drawLayer(layer)
            }
        }
    }
}

fun Modifier.elasticClickable(
    enabled: Boolean = true,
    weight: PressWeight = PressWeight.HEAVY,
    shape: Shape = RectangleShape,
    highlightColor: Color = Color.Unspecified,
    role: Role? = null,
    onClickLabel: String? = null,
    onClick: () -> Unit
): Modifier = composed {
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        onClickLabel = onClickLabel,
        role = role,
        onClick = onClick
    ).elasticDirectionalPress(
        enabled = enabled,
        weight = weight,
        shape = shape,
        highlightColor = highlightColor
    )
}

@Composable
fun animateThemeColor(target: Color, label: String = "themeColor"): Color {
    val expressive = LocalExpressiveMotionEnabled.current
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = if (expressive) AutoSplitMotion.themeColorSpec() else snap(),
        label = label
    )
    return animated
}

@Composable
fun animateThemeFloat(target: Float, label: String = "themeFloat"): Float {
    val expressive = LocalExpressiveMotionEnabled.current
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = if (expressive) {
            tween(durationMillis = AutoSplitMotion.THEME_COLOR_MS, easing = FastOutSlowInEasing)
        } else {
            snap()
        },
        label = label
    )
    return animated
}
