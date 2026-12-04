package com.autosplit.app.core.motion

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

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

private fun readAnimatorScaleZero(context: android.content.Context): Boolean {
    return runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)
}

data class SpringPressState(
    val scale: Float,
    val highlightShiftProgress: Float
)

@Composable
fun rememberSpringPressState(
    interactionSource: InteractionSource,
    reducedMotion: Boolean,
    pressedScale: Float = 0.96f
): State<SpringPressState> {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleAnim = remember { Animatable(1f) }
    val highlightAnim = remember { Animatable(0f) }

    val pressSpring = remember {
        spring<Float>(
            dampingRatio = 0.64f,
            stiffness = Spring.StiffnessMedium
        )
    }

    LaunchedEffect(isPressed, reducedMotion) {
        if (reducedMotion) {
            scaleAnim.snapTo(1f)
            highlightAnim.snapTo(0f)
        } else {
            val targetScale = if (isPressed) pressedScale else 1f
            val targetHighlight = if (isPressed) 1f else 0f
            scaleAnim.animateTo(targetScale, animationSpec = pressSpring)
            highlightAnim.animateTo(targetHighlight, animationSpec = pressSpring)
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
