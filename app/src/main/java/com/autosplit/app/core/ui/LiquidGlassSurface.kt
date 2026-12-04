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
 * to create subtle edge refraction and upper-left specular lensing on Android 13+.
 */
private const val LIQUID_GLASS_EDGE_SHADER = """
    uniform shader content;
    uniform float2 resolution;
    uniform float highlightShift;

    half4 main(float2 coord) {
        float2 uv = coord / max(resolution, float2(1.0, 1.0));
        float2 center = float2(0.5, 0.5);
        float2 delta = uv - center;
        float dist = length(delta);
        float edgeFactor = smoothstep(0.28, 0.52, dist);
        float2 refractedCoord = coord - delta * (edgeFactor * 4.5);
        half4 base = content.eval(refractedCoord);

        // Subtle upper-left specular sheen that remains still at rest and shifts briefly on press
        float2 lightAxis = normalize(float2(-0.78 + highlightShift * 0.22, -0.62 + highlightShift * 0.14));
        float sheen = clamp(dot(uv - center, lightAxis) + 0.35, 0.0, 1.0);
        half sheenBoost = half(pow(sheen, 3.0) * 0.08);
        return half4(base.rgb + sheenBoost, base.a);
    }
"""

/**
 * Translucent liquid-glass container scoped strictly to the floating bottom navigation bar
 * and floating + button. Foreground content remains un-distorted and sharp above the glass layer.
 */
@Composable
fun LiquidGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 12.dp,
    highlightShiftProgress: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val glassBaseColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.84f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.82f)
    }
    val tintWash = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.14f else 0.18f)

    val topLeftHighlight = if (isDark) {
        Color.White.copy(alpha = 0.24f)
    } else {
        Color.White.copy(alpha = 0.88f)
    }
    val bottomRightEdge = if (isDark) {
        Color.White.copy(alpha = 0.06f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    val shiftOffset = highlightShiftProgress * 90f
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            topLeftHighlight,
            topLeftHighlight.copy(alpha = 0.28f),
            bottomRightEdge
        ),
        start = Offset(shiftOffset, shiftOffset * 0.5f),
        end = Offset(420f + shiftOffset, 220f + shiftOffset * 0.5f)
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
                ambientColor = Color.Black.copy(alpha = 0.14f),
                spotColor = Color.Black.copy(alpha = 0.18f)
            )
            .clip(shape)
    ) {
        // Glass background + AGSL refraction layer (never obscures foreground text/icons)
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
                        agslShader.setFloatUniform("resolution", size.width, size.height)
                        agslShader.setFloatUniform("highlightShift", highlightShiftProgress)
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(agslShader, "content")
                            .asComposeRenderEffect()
                    }
                }
                .background(glassBaseColor)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            topLeftHighlight.copy(alpha = if (isDark) 0.08f else 0.30f),
                            tintWash
                        )
                    )
                )
        )

        // Fine upper-left edge highlight border
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(width = 1.dp, brush = borderBrush, shape = shape)
        )

        // Crisp foreground navigation / button content
        content()
    }
}
