package com.autosplit.app.core.motion

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import com.autosplit.app.ui.theme.LocalExpressiveMotionEnabled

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

enum class PressWeight(val compression: Float, val tilt: Float) {
    TONAL(0f, 0f),
    LIGHT(0.02f, 1.5f),
    MEDIUM(0.03f, 3f),
    HEAVY(0.035f, 5f)
}

// Main-pass events reach the innermost surface first. Claim only the visual effect;
// click, selection, long press and scroll recognizers retain their original input.
internal val LocalPressOwners = staticCompositionLocalOf { mutableSetOf<PointerId>() }

fun Modifier.elasticDirectionalPress(
    enabled: Boolean = true,
    weight: PressWeight = PressWeight.MEDIUM,
    shape: Shape = RectangleShape
): Modifier = composed {
    val owners = LocalPressOwners.current
    val tonal = !LocalExpressiveMotionEnabled.current || weight == PressWeight.TONAL
    val tint = MaterialTheme.colorScheme.onSurface
    var pressed by remember { mutableStateOf(false) }
    var contact by remember { mutableStateOf(Offset.Zero) }
    val depth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed || tonal) snap() else spring(dampingRatio = 1f, stiffness = 520f),
        label = "surfacePress"
    )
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
            val strength = if (pressed) 1f else depth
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
                layer.cameraDistance = size.maxDimension * 2f
                layer.record {
                    this@onDrawWithContent.drawContent()
                    drawOutline(
                        outline,
                        Brush.radialGradient(
                            listOf(tint.copy(alpha = 0.14f * strength), tint.copy(alpha = 0f)),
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
    ).elasticDirectionalPress(enabled, weight, shape)
}
