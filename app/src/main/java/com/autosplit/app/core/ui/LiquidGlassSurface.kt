package com.autosplit.app.core.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * AGSL shader applied strictly to the liquid-glass background layer (never to foreground labels/icons)
 * to create genuine optical edge refraction, fluid highlight tracking across swipe/press,
 * and specular glass rim catching light.
 */
private const val LIQUID_GLASS_EDGE_SHADER = """
    uniform shader content;
    uniform float2 resolution;
    uniform float2 highlightFocus;
    uniform float pressDepth;

    half4 main(float2 coord) {
        float2 uv = coord / max(resolution, float2(1.0, 1.0));
        float2 center = float2(0.5, 0.5);
        float2 delta = uv - center;
        float dist = length(delta);

        // Strong outer optical lensing along the pill edge + subtle bend near press point
        float edgeFactor = smoothstep(0.22, 0.52, dist);
        float2 touchPull = (uv - highlightFocus) * (pressDepth * 0.035);
        float2 refractedCoord = coord - (delta * (edgeFactor * 5.8)) - touchPull * resolution;
        half4 base = content.eval(refractedCoord);

        // Specular sheen tracking highlightFocus (slider pill or press coordinate)
        float spotDist = length((uv - highlightFocus) * float2(1.0, 1.4));
        float specular = clamp(1.0 - spotDist * 1.45, 0.0, 1.0);
        float2 lightAxis = normalize(float2(-0.78 + (highlightFocus.x - 0.5) * 0.45, -0.62));
        float rimSheen = clamp(dot(uv - center, lightAxis) + 0.36, 0.0, 1.0);

        half boost = half(pow(rimSheen, 3.0) * 0.085 + pow(specular, 2.2) * (0.07 + pressDepth * 0.06));
        return half4(base.rgb + boost, base.a);
    }
"""

/**
 * Translucent Liquid Glass container for the floating bottom navigation bar, sliding active
 * indicator pill, and floating + action button. Foreground text/icons sit crisply above the glass.
 */
@Composable
fun LiquidGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 14.dp,
    highlightShiftProgress: Float = 0f,
    highlightFocusX: Float = 0.28f + highlightShiftProgress * 0.25f,
    highlightFocusY: Float = 0.32f,
    pressDepth: Float = highlightShiftProgress,
    tintAlpha: Float? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val glassBaseColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.78f)
    }
    val resolvedTintAlpha = tintAlpha ?: if (isDark) 0.16f else 0.22f
    val tintWash = MaterialTheme.colorScheme.primaryContainer.copy(alpha = resolvedTintAlpha)

    val topLeftHighlight = if (isDark) {
        Color.White.copy(alpha = 0.32f)
    } else {
        Color.White.copy(alpha = 0.94f)
    }
    val bottomRightEdge = if (isDark) {
        Color.White.copy(alpha = 0.09f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)
    }

    val shiftOffset = highlightFocusX * 220f
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            topLeftHighlight,
            topLeftHighlight.copy(alpha = 0.34f),
            bottomRightEdge
        ),
        start = Offset(shiftOffset * 0.35f, highlightFocusY * 45f),
        end = Offset(380f + shiftOffset * 0.35f, 220f + highlightFocusY * 45f)
    )

    val agslShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_GLASS_EDGE_SHADER) }.getOrNull()
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.15f),
                spotColor = Color.Black.copy(alpha = 0.20f)
            )
            .clip(shape)
    ) {
        // Glass refraction & specular layer
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
                        agslShader.setFloatUniform("resolution", size.width, size.height)
                        agslShader.setFloatUniform(
                            "highlightFocus",
                            highlightFocusX.coerceIn(0f, 1f),
                            highlightFocusY.coerceIn(0f, 1f)
                        )
                        agslShader.setFloatUniform("pressDepth", pressDepth.coerceIn(0f, 1f))
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(agslShader, "content")
                            .asComposeRenderEffect()
                    }
                }
                .background(glassBaseColor)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            topLeftHighlight.copy(alpha = if (isDark) 0.11f else 0.38f),
                            tintWash
                        )
                    )
                )
        )

        // Bright specular glass rim border
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(width = 1.dp, brush = borderBrush, shape = shape)
        )

        content()
    }
}
