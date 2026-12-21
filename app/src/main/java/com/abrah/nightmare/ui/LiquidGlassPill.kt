package com.abrah.nightmare.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * ⭐ Liquid Glass magnification lens pill for [NightmareBottomBar].
 *
 * - At rest (`expandProgress == 0f`), renders the exact original soft pill matching
 *   the app's current theme (leaving the bottom bar's resting look untouched).
 * - On long-press or horizontal drag (`expandProgress -> 1f`), morphs into a floating
 *   magnifying glass droplet that smoothly overflows the bar height with elastic
 *   stretch-and-squash physics:
 *   - Android 13+ (API 33+): GPU-accelerated AGSL [RuntimeShader] computing a convex
 *     capsule SDF with Fresnel edge refraction, top-left / bottom-right specular rim
 *     highlights, and subtle chromatic dispersion sheen.
 *   - Android 12 (API 31–32): graceful pure-Compose multi-layer specular glass fallback.
 */
@Composable
internal fun LiquidGlassLens(
    pillWidth: Dp,
    pillHeight: Dp,
    centerXPx: Float,
    barHeightPx: Float,
    expandProgress: Float,
    stretchX: Float,
    accentColor: Color,
    restingColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val pillWpx = with(density) { pillWidth.toPx() }.coerceAtLeast(1f)
    val pillHpx = with(density) { pillHeight.toPx() }.coerceAtLeast(1f)
    val p = expandProgress.coerceIn(0f, 1f)

    // Elastic magnification + velocity-driven stretch & squash
    val scaleX = 1f + 0.16f * p + stretchX
    val scaleY = (1f + 0.24f * p - stretchX * 0.45f).coerceAtLeast(0.92f)
    val shadowPx = with(density) { (14.dp * p).toPx() }

    val shaderHolder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember { LiquidGlassShaderHolder() }
    } else {
        null
    }

    Box(
        modifier = modifier
            .size(width = pillWidth, height = pillHeight)
            .graphicsLayer {
                translationX = centerXPx - pillWpx * 0.5f
                translationY = (barHeightPx - pillHpx) * 0.5f
                this.scaleX = scaleX
                this.scaleY = scaleY
                shadowElevation = shadowPx
                shape = CircleShape
                clip = false
                ambientShadowColor = if (isDark) Color.Black.copy(alpha = 0.55f) else accentColor.copy(alpha = 0.28f)
                spotShadowColor = if (isDark) Color.Black.copy(alpha = 0.65f) else accentColor.copy(alpha = 0.36f)
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r = h * 0.5f
            val corner = CornerRadius(r, r)

            // 1. Resting theme pill (fades out cleanly as the liquid glass lens expands)
            if (p < 0.99f) {
                drawRoundRect(
                    color = restingColor.copy(alpha = restingColor.alpha * (1f - p * 0.85f)),
                    topLeft = Offset.Zero,
                    size = Size(w, h),
                    cornerRadius = corner,
                )
            }

            // 2. Expanded Liquid Glass lens (AGSL shader on API 33+, pure Compose on API 31–32)
            if (p > 0.01f) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderHolder != null) {
                    val brush = shaderHolder.brush(
                        width = w,
                        height = h,
                        expand = p,
                        stretch = stretchX,
                        accent = accentColor,
                        isDark = isDark,
                    )
                    drawRoundRect(
                        brush = brush,
                        topLeft = Offset.Zero,
                        size = Size(w, h),
                        cornerRadius = corner,
                    )
                } else {
                    drawFallbackGlassLens(
                        w = w,
                        h = h,
                        corner = corner,
                        p = p,
                        accent = accentColor,
                        isDark = isDark,
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFallbackGlassLens(
    w: Float,
    h: Float,
    corner: CornerRadius,
    p: Float,
    accent: Color,
    isDark: Boolean,
) {
    // Translucent tinted glass body
    val bodyBrush = Brush.verticalGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = 0.18f * p),
                accent.copy(alpha = 0.22f * p),
                Color.White.copy(alpha = 0.10f * p),
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.62f * p),
                accent.copy(alpha = 0.14f * p),
                Color.White.copy(alpha = 0.42f * p),
            )
        },
    )
    drawRoundRect(brush = bodyBrush, size = Size(w, h), cornerRadius = corner)

    // Soft internal caustic glow
    val glowBrush = Brush.radialGradient(
        colors = listOf(
            accent.copy(alpha = (if (isDark) 0.24f else 0.18f) * p),
            Color.Transparent,
        ),
        center = Offset(w * 0.5f, h * 0.72f),
        radius = maxOf(w, h) * 0.65f,
    )
    drawRoundRect(brush = glowBrush, size = Size(w, h), cornerRadius = corner)

    // Fresnel specular rim stroke (bright top-left, warm/accent bottom-right)
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = (if (isDark) 0.55f else 0.92f) * p),
            accent.copy(alpha = 0.30f * p),
            Color.White.copy(alpha = (if (isDark) 0.28f else 0.68f) * p),
        ),
        start = Offset(0f, 0f),
        end = Offset(w, h),
    )
    drawRoundRect(
        brush = rimBrush,
        size = Size(w, h),
        cornerRadius = corner,
        style = Stroke(width = 1.6.dp.toPx()),
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class LiquidGlassShaderHolder {
    private val shader = RuntimeShader(LIQUID_GLASS_AGSL)

    fun brush(
        width: Float,
        height: Float,
        expand: Float,
        stretch: Float,
        accent: Color,
        isDark: Boolean,
    ): ShaderBrush {
        shader.setFloatUniform("uSize", width.coerceAtLeast(1f), height.coerceAtLeast(1f))
        shader.setFloatUniform("uExpand", expand)
        shader.setFloatUniform("uStretch", stretch)
        shader.setFloatUniform("uAccent", accent.red, accent.green, accent.blue)
        shader.setFloatUniform("uDark", if (isDark) 1f else 0f)
        return ShaderBrush(shader)
    }

    companion object {
        /**
         * AGSL optical capsule lens shader:
         * Computes an exact capsule SDF, derives curved surface normal & Fresnel grazing
         * angle, and renders glass body transparency + directional specular rim highlights
         * + subtle prismatic edge dispersion.
         */
        private const val LIQUID_GLASS_AGSL = """
            uniform float2 uSize;
            uniform float uExpand;
            uniform float uStretch;
            uniform float3 uAccent;
            uniform float uDark;

            float sdCapsule(float2 p, float2 halfSize, float radius) {
                float2 q = abs(p) - (halfSize - float2(radius));
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
            }

            half4 main(float2 fragCoord) {
                float2 halfSize = uSize * 0.5;
                float radius = min(halfSize.x, halfSize.y);
                float2 p = fragCoord - halfSize;

                float d = sdCapsule(p, halfSize, radius);
                // Anti-aliased capsule mask
                float aa = 1.25;
                float inside = 1.0 - smoothstep(-aa, aa, d);
                if (inside <= 0.001) return half4(0.0);

                // Normalized depth from edge (0 at boundary -> 1 deep inside)
                float edgePx = max(-d, 0.0);
                float normDepth = clamp(edgePx / max(radius, 1.0), 0.0, 1.0);

                // Convex glass dome Fresnel: peaks strongly near the capsule rim
                float fresnel = pow(1.0 - normDepth, 2.4);
                float rimBand = smoothstep(5.0, 0.0, edgePx);
                float innerRefract = smoothstep(14.0, 2.0, edgePx) * (1.0 - rimBand);

                // Normalized direction around capsule for directional specular lighting
                float2 uv = p / max(halfSize, float2(1.0));
                float topLeftSpec = clamp((-uv.x * 0.45 - uv.y * 0.85) * 0.5 + 0.5, 0.0, 1.0);
                float bottomRightSpec = clamp((uv.x * 0.45 + uv.y * 0.85) * 0.5 + 0.5, 0.0, 1.0);

                // Subtle prismatic chromatic sheen along the refracting rim
                float3 prism = float3(
                    smoothstep(0.2, 0.9, topLeftSpec + uStretch * 1.4),
                    0.85,
                    smoothstep(0.2, 0.9, bottomRightSpec + uStretch * 1.4)
                );
                float3 rimTint = mix(float3(1.0), mix(uAccent, prism, 0.35), 0.28);

                // Base translucent glass interior
                float3 glassBase = mix(
                    mix(float3(1.0, 1.0, 1.0), uAccent, 0.16),
                    mix(float3(0.16, 0.16, 0.22), uAccent, 0.30),
                    uDark
                );

                // Top sheen + bottom caustic accent glow
                float topGloss = smoothstep(0.15, -0.95, uv.y) * (1.0 - fresnel * 0.35);
                float bottomCaustic = smoothstep(-0.1, 0.95, uv.y) * innerRefract;

                float3 col = glassBase;
                col += float3(1.0) * topGloss * mix(0.26, 0.14, uDark);
                col += uAccent * bottomCaustic * mix(0.28, 0.42, uDark);
                col = mix(col, rimTint, rimBand * mix(0.85, 0.65, uDark));
                col += float3(1.0) * rimBand * pow(topLeftSpec, 2.0) * mix(0.55, 0.42, uDark);
                col += uAccent * rimBand * pow(bottomRightSpec, 2.0) * 0.35;

                // Center stays airy & legible; rim becomes crisp luminous glass
                float baseAlpha = mix(0.30, 0.26, uDark);
                float alpha = clamp(baseAlpha + fresnel * 0.26 + rimBand * 0.46, 0.0, 0.94);
                alpha *= inside * uExpand;

                return half4(half3(col * alpha), half(alpha));
            }
        """
    }
}
