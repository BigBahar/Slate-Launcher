package com.bigbahar.slate

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.bigbahar.slate.core.Look
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Draws every app's own icon in the continuous-corner square, in one of the four looks. */
object Icons {
    const val PX = 192
    data class Style(val look: Look, val dark: Boolean, val tint: Int)

    private val cache = LruCache<Pair<String, Style>, ImageBitmap>(400)

    fun cached(key: String, s: Style): ImageBitmap? = cache.get(key to s)
    fun forget(pkg: String) { cache.snapshot().keys.filter { it.first.startsWith("$pkg/") }.forEach { cache.remove(it) } }

    /** Slow the first time: call off the main thread. */
    fun load(a: AppInfo, s: Style): ImageBitmap = cached(a.key, s) ?: draw(a, s).asImageBitmap().also { cache.put(a.key to s, it) }

    /** The same corners as [com.bigbahar.slate.ui.Smooth], so that icons and folders match. */
    fun squircle(size: Float): Path = Path().apply {
        val (r, p) = com.bigbahar.slate.ui.Smooth.curve(size * com.bigbahar.slate.ui.ICON_CORNER, size); val steps = 24
        fun away(x: Double) = r * (1 - x.coerceIn(0.0, 1.0).pow(2.0 / p).toFloat())
        for (side in 0..3) for (i in 0..steps) {
            val t = i * Math.PI / 2 / steps; val u = away(cos(t)); val v = away(sin(t))
            val (x, y) = when (side) { 0 -> u to v; 1 -> size - v to u; 2 -> size - u to size - v; else -> v to size - u }
            if (isEmpty) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private class Layers(val back: Bitmap, val front: Bitmap, val mono: Bitmap?)

    private fun bitmap(f: (Canvas) -> Unit) = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888).also { f(Canvas(it)) }

    private fun layers(d: Drawable): Layers {
        if (d is AdaptiveIconDrawable) {
            // Adaptive layers carry a quarter of extra picture on every side; the mask cuts it off.
            val bleed = (PX * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
            fun layer(x: Drawable?) = bitmap { c -> x?.mutate()?.apply { setBounds(-bleed, -bleed, PX + bleed, PX + bleed); draw(c) } }
            return Layers(layer(d.background), layer(d.foreground), d.monochrome?.let(::layer))
        }
        // An old icon that fills its square is used as it is; any other sits on a plate.
        val whole = bitmap { c -> d.setBounds(0, 0, PX, PX); d.draw(c) }
        val fills = listOf(0.04f to 0.5f, 0.96f to 0.5f, 0.5f to 0.04f, 0.5f to 0.96f, 0.1f to 0.1f, 0.9f to 0.9f).all { (x, y) -> Color.alpha(whole.getPixel((x * PX).toInt(), (y * PX).toInt())) > 240 }
        if (fills) return Layers(whole, bitmap {}, null)
        val m = (PX * 0.14f).toInt()
        return Layers(bitmap { it.drawColor(Color.WHITE) }, bitmap { c -> d.setBounds(m, m, PX - m, PX - m); d.draw(c) }, null)
    }

    private class Tone(val cover: Float, val light: Float, val colour: Float, val average: Int)

    /** How much of the picture is painted, how light and how colourful it is. */
    private fun tone(b: Bitmap): Tone {
        var n = 0; var light = 0f; var sat = 0f; var r = 0L; var g = 0L; var bl = 0L; var total = 0; val hsv = FloatArray(3)
        for (y in PX / 8 until PX * 7 / 8 step 6) for (x in PX / 8 until PX * 7 / 8 step 6) {
            total++; val p = b.getPixel(x, y); if (Color.alpha(p) < 128) continue
            n++; light += Color.luminance(p); Color.colorToHSV(p, hsv); sat += hsv[1] * hsv[2]; r += Color.red(p); g += Color.green(p); bl += Color.blue(p)
        }
        if (n == 0) return Tone(0f, 0f, 0f, Color.WHITE)
        return Tone(n.toFloat() / total, light / n, sat / n, Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt()))
    }

    private fun draw(a: AppInfo, s: Style): Bitmap {
        val l = layers(a.info.getIcon(640) ?: Home.app.packageManager.defaultActivityIcon)
        val shape = squircle(PX.toFloat())
        return bitmap { c ->
            c.save(); c.clipPath(shape)
            when (s.look) {
                Look.DEFAULT -> { c.drawBitmap(l.back, 0f, 0f, null); c.drawBitmap(l.front, 0f, 0f, null) }
                Look.DARK -> dark(c, l)
                Look.CLEAR -> { c.drawColor(if (s.dark) 0x8C1C1C1E.toInt() else 0x66FFFFFF); glyph(c, l, Color.WHITE) }
                Look.TINTED -> { plate(c, s.dark, s.tint); glyph(c, l, if (s.dark) s.tint else Color.WHITE) }
            }
            c.restore()
            // A hair of shade keeps a white icon apart from a light picture behind it.
            if (s.look != Look.CLEAR) c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = PX * 0.012f; color = 0x14000000 })
            edge(c, shape, if (s.look == Look.CLEAR) 0.55f else 0.24f)
            // clipPath leaves hard steps; cutting with an antialiased path smooths them.
            c.drawPath(Path().apply { addRect(0f, 0f, PX.toFloat(), PX.toFloat(), Path.Direction.CW); op(shape, Path.Op.DIFFERENCE) }, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT })
        }
    }

    private fun plate(c: Canvas, dark: Boolean, tint: Int) {
        val hsv = FloatArray(3).also { Color.colorToHSV(tint, it) }
        val top = if (dark) 0xFF2C2C2E.toInt() else Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 0.92f))
        val end = if (dark) 0xFF111113.toInt() else Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 0.70f))
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, PX.toFloat(), top, end, Shader.TileMode.CLAMP) })
    }

    private fun dark(c: Canvas, l: Layers) {
        val front = tone(l.front); val back = tone(l.back)
        when {
            // The whole picture is in one layer: keep it, only dimmed.
            front.cover < 0.03f || front.cover > 0.92f -> {
                c.drawBitmap(l.back, 0f, 0f, null); c.drawBitmap(l.front, 0f, 0f, null)
                val light = if (front.cover > 0.92f) front.light else back.light
                c.drawColor(if (light > 0.5f) 0x59000000 else 0x1F000000)
            }
            else -> {
                plate(c, true, 0)
                val p = Paint()
                // A pale mark on a coloured plate takes the plate's colour; a dark mark turns white.
                if (front.colour < 0.15f && front.light > 0.6f && back.colour > 0.25f) p.colorFilter = PorterDuffColorFilter(lift(back.average), PorterDuff.Mode.MULTIPLY)
                else if (front.colour < 0.15f && front.light < 0.25f) p.colorFilter = PorterDuffColorFilter(0xFFF2F2F7.toInt(), PorterDuff.Mode.SRC_IN)
                // A deep blue or red would be lost on black: brought up until it can be seen.
                else if (front.light < 0.22f) { val k = 1.45f; val up = 46f; p.colorFilter = ColorMatrixColorFilter(floatArrayOf(k, 0f, 0f, 0f, up, 0f, k, 0f, 0f, up, 0f, 0f, k, 0f, up, 0f, 0f, 0f, 1f, 0f)) }
                c.drawBitmap(l.front, 0f, 0f, p)
            }
        }
    }

    private fun lift(c: Int): Int { val h = FloatArray(3); Color.colorToHSV(c, h); h[2] = maxOf(h[2], 0.95f); return Color.HSVToColor(h) }

    /** The icon's mark in one colour: its own monochrome layer when it has one, else its shades of light. */
    private fun glyph(c: Canvas, l: Layers, colour: Int) {
        if (l.mono != null) return c.drawBitmap(l.mono, 0f, 0f, Paint().apply { colorFilter = PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN) })
        val front = tone(l.front)
        val alone = front.cover in 0.03f..0.92f
        val src = if (alone) l.front else bitmap { it.drawBitmap(l.back, 0f, 0f, null); it.drawBitmap(l.front, 0f, 0f, null) }
        val r = Color.red(colour) / 255f; val g = Color.green(colour) / 255f; val b = Color.blue(colour) / 255f
        // Shades run from 45% to 100% of the colour, so a dark mark stays readable.
        fun row(k: Float) = floatArrayOf(0.55f * k * 0.30f, 0.55f * k * 0.59f, 0.55f * k * 0.11f, 0f, 0.45f * 255 * k)
        c.drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(row(r) + row(g) + row(b) + floatArrayOf(0f, 0f, 0f, if (alone) 1f else 0.8f, 0f))) })
    }

    /** Thin light along the rim, brighter at the top. */
    private fun edge(c: Canvas, shape: Path, strength: Float) = c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = PX * 0.016f
        val a = (strength * 255).toInt()
        shader = LinearGradient(0f, 0f, PX.toFloat(), PX.toFloat(), intArrayOf(Color.argb(a, 255, 255, 255), Color.argb(a / 6, 255, 255, 255), Color.argb(a / 2, 255, 255, 255)), null, Shader.TileMode.CLAMP)
    })
}
