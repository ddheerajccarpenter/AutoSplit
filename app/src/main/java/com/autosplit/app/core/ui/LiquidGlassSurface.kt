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
 * AGSL shader applied strictly to the liquid-glass surface layer (never to foreground labels/icons)
 * to create genuine optical edge lensing, localized refraction beneath/along the moving glass lens,
 * and specular rim sheen on Android 13+.
 */
private const val LIQUID_GLASS_EDGE_SHADER = """
    uniform shader content;
    uniform float2 resolution;
    uniform float2 highlightFocus;
    uniform float pressDepth;
    uniform float zoomAmount;

    half4 main(float2 coord) {
        float2 uv = coord / max(resolution, float2(1.0, 1.0));
        float2 center = float2(0.5, 0.5);
        float2 delta = uv - center;
        float dist = length(delta);

        // Edge refraction band (strongest near bezel perimeter) + mild lens zoom near highlightFocus
        float edgeFactor = smoothstep(0.20, 0.52, dist);
        float zoomPull = (zoomAmount - 1.0) * 0.55;
        float2 toFocus = uv - highlightFocus;
        float focusFalloff = exp(-dot(toFocus, toFocus) * 6.0);
        float2 refractedUv = uv - (delta * (edgeFactor * 0.045)) - (toFocus * (zoomPull * focusFalloff + pressDepth * 0.028));
        half4 base = content.eval(refractedUv * resolution);

        // Specular catchlight along top-left bezel and moving lens focus
        float spotDist = length(toFocus * float2(1.0, 1.35));
        float specular = clamp(1.0 - spotDist * 1.4, 0.0, 1.0);
        float2 lightAxis = normalize(float2(-0.76 + (highlightFocus.x - 0.5) * 0.45, -0.64));
        float rimSheen = clamp(dot(delta, lightAxis) + 0.36, 0.0, 1.0);

        half boost = half(pow(rimSheen, 3.0) * 0.075 + pow(specular, 2.2) * (0.06 + pressDepth * 0.07));
        return half4(base.rgb + boost, base.a);
    }
"""

/**
 * Translucent Liquid Glass container with optional clip separation so overhanging sibling
 * elements (such as a lifted nav bar lens) can sit cleanly without clipping.
 */
@Composable
fun LiquidGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 12.dp,
    highlightShiftProgress: Float = 0f,
    highlightFocusX: Float = 0.28f + highlightShiftProgress * 0.25f,
    highlightFocusY: Float = 0.32f,
    pressDepth: Float = highlightShiftProgress,
    zoomAmount: Float = 1.0f,
    tintAlpha: Float? = null,
    useTranslucentLensFill: Boolean = false,
    reducedMotion: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val glassBaseColor = when {
        useTranslucentLensFill && isDark -> Color(0xFF2B332D).copy(alpha = 0.72f)
        useTranslucentLensFill -> Color.White.copy(alpha = 0.76f)
        isDark -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.84f)
        else -> MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f)
    }
    val resolvedTintAlpha = tintAlpha ?: when {
        useTranslucentLensFill && isDark -> 0.26f
        useTranslucentLensFill -> 0.22f
        isDark -> 0.14f
        else -> 0.14f
    }
    val tintWash = MaterialTheme.colorScheme.primaryContainer.copy(alpha = resolvedTintAlpha)

    val topLeftHighlight = if (isDark) {
        Color.White.copy(alpha = if (useTranslucentLensFill) 0.46f else 0.28f)
    } else {
        Color.White.copy(alpha = if (useTranslucentLensFill) 0.98f else 0.92f)
    }
    // Tuned for near-white (#FAF8F4) backgrounds: keep lifted bottom/right lens edges clearly visible
    val bottomRightEdge = if (isDark) {
        Color.White.copy(alpha = if (useTranslucentLensFill) 0.16f else 0.08f)
    } else {
        Color(0xFFB5C2B7).copy(alpha = if (useTranslucentLensFill) 0.78f else 0.58f)
    }

    val shiftOffset = highlightFocusX * 220f
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            topLeftHighlight,
            topLeftHighlight.copy(alpha = if (useTranslucentLensFill) 0.48f else 0.32f),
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
                ambientColor = Color.Black.copy(alpha = if (useTranslucentLensFill) 0.16f else 0.12f),
                spotColor = Color.Black.copy(alpha = if (useTranslucentLensFill) 0.24f else 0.16f)
            )
            .clip(shape)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (!reducedMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
                        agslShader.setFloatUniform("resolution", size.width, size.height)
                        agslShader.setFloatUniform(
                            "highlightFocus",
                            highlightFocusX.coerceIn(0f, 1f),
                            highlightFocusY.coerceIn(0f, 1f)
                        )
                        agslShader.setFloatUniform("pressDepth", pressDepth.coerceIn(0f, 1f))
                        agslShader.setFloatUniform("zoomAmount", zoomAmount.coerceIn(0.9f, 1.25f))
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(agslShader, "content")
                            .asComposeRenderEffect()
                    }
                }
                .background(glassBaseColor)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            topLeftHighlight.copy(alpha = if (isDark) 0.14f else 0.44f),
                            tintWash
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = if (useTranslucentLensFill) 1.25.dp else 1.dp,
                    brush = borderBrush,
                    shape = shape
                )
        )

        content()
    }
}
