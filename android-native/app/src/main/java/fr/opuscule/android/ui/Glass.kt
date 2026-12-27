package fr.opuscule.android.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What scrolls behind the glass: [glassSource] records it, [glass] draws it again, blurred and bent. */
internal class GlassBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** Room a scrolling screen leaves at its end so that its last row clears the floating dock. */
internal val LocalDockInset = compositionLocalOf<Dp> { 0.dp }

internal fun Modifier.glassSource(backdrop: GlassBackdrop): Modifier =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) this
    else onGloballyPositioned { backdrop.origin = it.positionInRoot() }.drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/** A pane of glass. Without a backdrop, or before Android 12, it is only a translucent tint. */
@Composable
internal fun Modifier.glass(shape: Shape, radius: Dp, backdrop: GlassBackdrop? = null, elevation: Dp = 14.dp): Modifier {
    val dark = LocalIsDarkTheme.current
    val lens = rememberGraphicsLayer()
    val live = backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val tint = if (dark) Color(0xFF1F1C2B).copy(alpha = if (live) .74f else .92f) else Color.White.copy(alpha = if (live) .74f else .92f)
    val edge = Brush.verticalGradient(
        if (dark) listOf(Color(0x47E2DCFF), Color(0x14E2DCFF)) else listOf(Color.White, Color(0x1F2B1A62)),
    )
    var origin by remember { mutableStateOf(Offset.Zero) }
    val shaded = shadow(elevation, shape, clip = false, ambientColor = Color(0xFF231455), spotColor = Color(0xFF231455)).clip(shape)
    val glazed = if (backdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) shaded
    else shaded.onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        var effectSize = Size.Unspecified
        onDrawBehind {
        val shift = backdrop.origin - origin
        if (effectSize != size) {
            effectSize = size
            lens.renderEffect = glassEffect(size.width, size.height, radius.toPx(), density).asComposeRenderEffect()
        }
        lens.record { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
        drawLayer(lens)
        }
    }
    return glazed.background(tint).border(1.dp, edge, shape)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun glassEffect(width: Float, height: Float, radius: Float, density: Float): RenderEffect {
    val blur = 11f * density
    val plain = RenderEffect.createBlurEffect(blur * 1.6f, blur * 1.6f, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !lensWorks) return plain
    // A driver may refuse the shader: the pane then stays a plain blur.
    return runCatching {
        val lens = RuntimeShader(LENS).apply {
            setFloatUniform("size", width, height)
            setFloatUniform("radius", radius)
            setFloatUniform("rim", 15f * density)
            setFloatUniform("bend", 24f * density)
        }
        RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(lens, "content"),
            RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP),
        )
    }.getOrElse { lensWorks = false; plain }
}

private var lensWorks = true

// Near the rim, light comes from further inside the pane, as through the bevel of a thick piece of glass.
private const val LENS = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float rim;
uniform float bend;

float edge(float2 p) {
    float2 q = abs(p - size * .5) - size * .5 + radius;
    return length(max(q, 0.)) + min(max(q.x, q.y), 0.) - radius;
}

half4 main(float2 p) {
    float inside = -edge(p);
    float slope = clamp(1. - inside / rim, 0., 1.);
    float2 normal = float2(edge(p + float2(1., 0.)) - edge(p - float2(1., 0.)), edge(p + float2(0., 1.)) - edge(p - float2(0., 1.)));
    float2 q = clamp(p - normal * .5 * slope * slope * bend, float2(0.), size - 1.);
    half4 color = content.eval(q);
    half gray = dot(color.rgb, half3(.2126, .7152, .0722));
    return half4(clamp(mix(half3(gray), color.rgb, 1.5), 0., 1.), color.a);
}
"""
