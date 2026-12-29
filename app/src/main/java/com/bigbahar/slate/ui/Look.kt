package com.bigbahar.slate.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.bigbahar.slate.*
import com.bigbahar.slate.R
import com.bigbahar.slate.core.Tone

val Inter = FontFamily(Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold))

/** Colours for things that sit on glass. */
class Ink(val dark: Boolean) {
    val main = if (dark) Color.White else Color(0xFF111114)
    val soft = if (dark) Color(0xFFD6D6DB) else Color(0xFF3A3A3F)
    val fill = if (dark) Color(0x3D787880) else Color(0x1F787880)
    val line = if (dark) Color(0x24FFFFFF) else Color(0x1F000000)
    /** For words and small signs. */
    val accent = if (dark) Color(0xFF5EB0FF) else Color(0xFF0A5FD0)
    /** Behind white words. */
    val strong = Color(0xFF0A6FEB)
    val on = if (dark) Color(0xFF30D158) else Color(0xFF34C759)
    val track = if (dark) Color(0x70787880) else Color(0x3D787880)
    val danger = if (dark) Color(0xFFFF9C8F) else Color(0xFFB01217)
    /** Panels: menus, search, an open folder. */
    val glass = if (dark) Color(0xB31C1C1E) else Color(0xB3F7F7F8)
    /** The Dock, folder icons and other things the wallpaper shows through. */
    val clear = if (dark) Color(0x1AFFFFFF) else Color(0x1FFFFFFF)
    /** Sheets, and the groups on them. */
    val solid = if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val group = if (dark) Color(0xFF2C2C2E) else Color.White
    val widget = if (dark) Color(0xFF1C1C1E) else Color.White
}
val LocalInk = staticCompositionLocalOf { Ink(true) }
/** False when the person turned animations off in Android's settings. */
val LocalMotion = staticCompositionLocalOf { true }

/** No overshoot: everything that was not thrown. */
fun <T> calm(response: Float = 0.35f) = spring<T>(1f, stiffness(response))
/** A little overshoot: only after a throw or a drop. */
fun <T> lively(response: Float = 0.35f) = spring<T>(0.8f, stiffness(response))
private fun stiffness(r: Float) = (2 * Math.PI / r).let { (it * it).toFloat() }.coerceIn(Spring.StiffnessVeryLow, Spring.StiffnessHigh)

/** Follows Android's "remove animations". Read again each time Slate comes to the front. */
object Motion {
    var on by mutableStateOf(true); private set
    fun read(c: android.content.Context) { on = Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

@Composable fun SlateTheme(content: @Composable () -> Unit) {
    val dark = when (Home.settings.tone) { Tone.AUTO -> isSystemInDarkTheme(); Tone.LIGHT -> false; Tone.DARK -> true }
    CompositionLocalProvider(LocalInk provides remember(dark) { Ink(dark) }, LocalMotion provides Motion.on, content = content)
    LaunchedEffect(dark) { Wallpaper.tone(dark) }
}

/** A wallpaper of the person's own steps back in the dark, as the panels do. Slate's has a dark version instead. */
@Composable fun Dusk(light: Float = 0f) {
    val v by androidx.compose.animation.core.animateFloatAsState(if (!LocalInk.current.dark) light else if (Wallpaper.custom) 0.32f else maxOf(light, 0.06f), calm(0.5f), label = "dusk")
    androidx.compose.foundation.layout.Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = v) })
}

@Composable fun Words(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, color: Color = LocalInk.current.main, weight: FontWeight = FontWeight.Normal,
    lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, onWallpaper: Boolean = false,
) = (if (size.value < 12) 12.sp else size).let { size -> BasicText(text, modifier, TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content,
    color = if (onWallpaper) Color.White else color, fontSize = size, fontWeight = weight, fontFamily = Inter, textAlign = align,
    lineHeight = if (size.value > 24) 1.12.em else 1.35.em, letterSpacing = if (size.value > 24) (-0.02).em else if (size.value < 13) 0.005.em else 0.em,
    shadow = if (onWallpaper) Shadow(Color(0x73000000), Offset(0f, 1f), 4f) else null,
), maxLines = lines, overflow = TextOverflow.Ellipsis) }

private const val GLASS = """
uniform shader wall;
uniform float2 size;
uniform float2 origin;
uniform float radius;
uniform float power;
uniform float band;
uniform float px;
uniform float panel;
uniform float dusk;
layout(color) uniform half4 tint;
float box(float2 q) { float2 d = abs(q) - size * 0.5 + radius; float2 e = max(d, 0.0); return pow(pow(e.x, power) + pow(e.y, power), 1.0 / power) + min(max(d.x, d.y), 0.0) - radius; }
half4 main(float2 p) {
    float2 q = p - size * 0.5;
    float d = box(q);
    float cover = clamp(0.5 - d, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);
    float2 n = normalize(float2(box(q + float2(1, 0)) - box(q - float2(1, 0)), box(q + float2(0, 1)) - box(q - float2(0, 1))) + 0.0001);
    float bend = pow(clamp(1.0 + d / band, 0.0, 1.0), 2.5);
    half3 c = wall.eval(p + origin - n * bend * band * 1.2).rgb * (1.0 - dusk);
    half grey = dot(c, half3(0.30, 0.59, 0.11));
    c = mix(half3(grey), c, 1.20);
    // Panels first bring the picture near their own lightness, so that words stay readable on any wallpaper.
    c = panel > 0.0 ? 0.45 + 0.55 * c : panel < 0.0 ? 0.5 * c : c;
    c = mix(c, tint.rgb, tint.a);
    c *= 1.0 - 0.14 * smoothstep(-2.5 * px, -1.0 * px, d);
    float rim = smoothstep(-1.0 * px, -0.25 * px, d);
    float light = pow(abs(dot(n, normalize(float2(-0.55, -0.83)))), 3.0);
    c += half3(rim * (0.05 + 0.40 * light));
    c += half3(bend * 0.02);
    return half4(clamp(c, 0.0, 1.0), 1.0) * cover;
}"""

/** The corner of an app icon, as a part of its size. */
const val ICON_CORNER = 0.27f

/** Corners that start turning early and gently, like those of the icons. A shape as round as it can be stays a plain pill. */
class Smooth(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): Outline {
        val (r, p) = curve(with(density) { radius.toPx() }, size.minDimension); val w = size.width; val h = size.height
        if (r <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        val path = Path(); val steps = 16
        // One corner, from the side at u = 0 to the side at v = 0; the four are that one, turned.
        fun corner(at: (Float, Float) -> Offset) { for (i in 0..steps) {
            val t = i * Math.PI / 2 / steps; fun away(x: Double) = r * (1 - Math.pow(x.coerceIn(0.0, 1.0), 2.0 / p).toFloat())
            val o = at(away(Math.cos(t)), away(Math.sin(t))); if (path.isEmpty) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        } }
        corner { u, v -> Offset(u, v) }; corner { u, v -> Offset(w - v, u) }; corner { u, v -> Offset(w - u, h - v) }; corner { u, v -> Offset(v, h - u) }
        path.close(); return Outline.Generic(path)
    }
    override fun equals(other: Any?) = other is Smooth && other.radius == radius
    override fun hashCode() = radius.hashCode()
    companion object {
        /** How far the corner reaches, and the power of its curve: 2 is a circle. */
        fun curve(radius: Float, side: Float): Pair<Float, Float> {
            if (radius <= 0f || side <= 0f) return 0f to 2f
            val room = (side / 2 / radius).coerceIn(0f, 1.4f)
            return radius * room to 2f + ((room - 1f) / 0.4f).coerceIn(0f, 1f)
        }
    }
}

/** A soft shadow outside the shape only, so that it does not darken the glass. */
private fun Modifier.lifted(shape: Smooth, y: Dp, blur: Dp, dark: Float) = drawBehind {
    val o = shape.createOutline(size, layoutDirection, this); val path = (o as? Outline.Generic)?.path ?: return@drawBehind
    clipPath(path, androidx.compose.ui.graphics.ClipOp.Difference) {
        drawIntoCanvas { it.drawPath(path, androidx.compose.ui.graphics.Paint().apply { asFrameworkPaint().apply { color = android.graphics.Color.TRANSPARENT; setShadowLayer(blur.toPx(), 0f, y.toPx(), android.graphics.Color.argb((dark * 255).toInt(), 0, 0, 0)) } }) }
    }
}

/** A panel: menus, search, an open folder. Its words must be readable, so more of its own colour than of the wallpaper. */
fun Modifier.glass(radius: Dp): Modifier = composed { val ink = LocalInk.current; lifted(Smooth(radius), 8.dp, 28.dp, 0.20f).material(radius, ink.glass, if (ink.dark) -1f else 1f, ink.solid) }
/** Clear glass: the wallpaper's own lines can be followed through it. */
fun Modifier.clear(radius: Dp, tint: Color? = null, shadow: Boolean = true): Modifier = composed { val ink = LocalInk.current; (if (shadow) lifted(Smooth(radius), 2.dp, 12.dp, 0.12f) else Modifier).material(radius, tint ?: ink.clear, 0f, if (tint != null) Color(0xFF636366) else if (ink.dark) Color(0xFF3A3A3C) else Color(0xFFD9D9DE)) }
/** Over other apps, where Slate cannot see what is below: a neutral plate instead of glass that would show the wrong picture. */
fun Modifier.plate(radius: Dp): Modifier = composed { val ink = LocalInk.current; val s = Smooth(radius)
    lifted(s, 6.dp, 24.dp, 0.24f).background(ink.solid.copy(alpha = if (Home.settings.solidGlass) 1f else 0.92f), s).border(0.75.dp, Color.White.copy(alpha = if (ink.dark) 0.16f else 0.7f), s) }

/** Bends the wallpaper near its rim and catches light along the edge. [panel]: 1 light, -1 dark, 0 clear glass. */
private fun Modifier.material(radius: Dp, tint: Color, panel: Float, solid: Color): Modifier = composed {
    val pic = Wallpaper.now; val view = LocalView.current; val dark = LocalInk.current.dark
    if (Home.settings.solidGlass || pic == null) return@composed drawBehind { drawOutline(Smooth(radius).createOutline(size, layoutDirection, this), solid) }
    val glass = remember { RuntimeShader(GLASS) }; val from = if (panel == 0f) pic.clear else pic.soft
    val wall = remember(from) { BitmapShader(from, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR } }
    // Clear glass has the wallpaper as it looks in the dark behind it.
    val dusk = if (panel == 0f && dark && Wallpaper.custom) 0.32f else 0f
    var origin by remember { mutableStateOf(Offset.Zero) }
    // Drawn into its own layer, which the GPU keeps: redrawing its neighbours does not run the shader again.
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.onGloballyPositioned { origin = it.positionInRoot() }.drawBehind {
        val w = view.rootView.width.toFloat(); val h = view.rootView.height.toFloat()
        if (w == 0f || h == 0f) return@drawBehind
        val k = maxOf(w / from.width, h / from.height)
        wall.setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((w - from.width * k) / 2, (h - from.height * k) / 2) })
        glass.setInputShader("wall", wall)
        glass.setFloatUniform("size", size.width, size.height); glass.setFloatUniform("origin", origin.x, origin.y); glass.setFloatUniform("panel", panel); glass.setFloatUniform("dusk", dusk)
        val (r, p) = Smooth.curve(radius.toPx(), size.minDimension); glass.setFloatUniform("radius", r); glass.setFloatUniform("power", p); glass.setFloatUniform("band", minOf(14.dp.toPx(), size.minDimension / 2)); glass.setFloatUniform("px", density)
        glass.setColorUniform("tint", android.graphics.Color.valueOf(tint.red, tint.green, tint.blue, tint.alpha))
        drawRect(ShaderBrush(glass))
    }
}
