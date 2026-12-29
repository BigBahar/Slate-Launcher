package com.bigbahar.slate

import android.app.WallpaperManager
import android.graphics.*
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.InputStream

/** Slate's own copy of the wallpaper (apps may not read the system one), and the blurred copy the glass is made from. */
object Wallpaper {
    /** [clear] is a little out of focus, for the Dock and other clear glass; [soft] much more, for panels. */
    class Picture(val sharp: Bitmap, val clear: Bitmap, val soft: Bitmap, val light: Boolean)

    var now by mutableStateOf<Picture?>(null); private set
    private val file get() = File(Home.app.filesDir, "wallpaper.jpg")
    /** The person chose a picture of their own. */
    var custom by mutableStateOf(false); private set
    private var dark = false

    /** Slate's own wallpaper comes in a light and a dark version. */
    fun tone(night: Boolean) { if (night != dark) { dark = night; if (!custom && now != null) Thread { set(null, false) }.start() } }

    /** Slow: off the main thread. */
    @Synchronized fun load() { val own = if (file.exists()) runCatching { decode(ImageDecoder.createSource(file)) }.getOrNull() else null; val night = dark; val p = make(own ?: standard())
        Home.ui.post { custom = own != null; now = p; if (own == null && night != dark) Thread { set(null, false) }.start() } } // it became dark meanwhile

    fun set(uri: Uri) = set(decode(ImageDecoder.createSource(Home.app.contentResolver, uri)))
    fun set(i: InputStream) = set(decode(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(i.readBytes()))))

    fun reset() { file.delete(); set(null) }

    /** The number Android gave to its copy of Slate's own wallpaper. */
    private val ours get() = File(Home.app.filesDir, "wallpaper.id")

    /** [chosen] by the person. Otherwise it only turned light or dark, and a wallpaper that something else gave Android stays. */
    @Synchronized private fun set(b: Bitmap?, chosen: Boolean = true) {
        if (b != null) {
            val tmp = File(Home.app.filesDir, "wallpaper.tmp")
            tmp.outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG, 94, it)) { "The picture could not be saved" } }
            check(tmp.renameTo(file)) { "The picture could not be saved" }
        }
        val p = make(b ?: standard())
        Home.ui.post { custom = b != null; now = p }
        // The system copy shows behind opening apps. Slate still works when a policy forbids setting it.
        runCatching {
            val m = WallpaperManager.getInstance(Home.app)
            if (chosen || ours.exists() && ours.readText() == "${m.getWallpaperId(WallpaperManager.FLAG_SYSTEM)}") {
                val id = m.setBitmap(p.sharp, null, true, WallpaperManager.FLAG_SYSTEM); if (b == null) ours.writeText("$id") else ours.delete()
            }
        }.onFailure { Log.w("Slate", "system wallpaper not set", it) }
    }

    internal fun decode(s: ImageDecoder.Source, longest: Float = 2560f): Bitmap = ImageDecoder.decodeBitmap(s) { d, info, _ ->
        val k = longest / maxOf(info.size.width, info.size.height)
        if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    private fun make(b: Bitmap): Picture {
        fun small(w: Int, r: Int) = blur(Bitmap.createScaledBitmap(b, w, (w.toFloat() * b.height / b.width).toInt().coerceAtLeast(1), true).copy(Bitmap.Config.ARGB_8888, true), r)
        val soft = small(320, 5); val w = soft.width; val h = soft.height
        var sum = 0f; var n = 0
        for (y in 0 until h step 6) for (x in 0 until w step 6) { sum += Color.luminance(soft.getPixel(x, y)); n++ }
        return Picture(b, small(640, 2), soft, sum / n > 0.5f)
    }

    /** Three box blurs, which look like a Gaussian one. */
    private fun blur(b: Bitmap, r: Int): Bitmap {
        val w = b.width; val h = b.height; var a = IntArray(w * h); b.getPixels(a, 0, w, 0, 0, w, h)
        fun pass(src: IntArray, n: Int, lines: Int, step: Int, jump: Int): IntArray {
            val out = IntArray(src.size)
            for (l in 0 until lines) for (i in 0 until n) {
                var rr = 0; var g = 0; var bb = 0
                for (k in -r..r) { val p = src[l * jump + (i + k).coerceIn(0, n - 1) * step]; rr += p shr 16 and 255; g += p shr 8 and 255; bb += p and 255 }
                val c = 2 * r + 1; out[l * jump + i * step] = Color.rgb(rr / c, g / c, bb / c)
            }
            return out
        }
        repeat(3) { a = pass(a, w, h, 1, w); a = pass(a, h, w, w, 1) }
        b.setPixels(a, 0, w, 0, 0, w, h); return b
    }

    /** Slate's own wallpaper: slow folds of colour, drawn here so that no picture has to ship. */
    private fun standard(): Bitmap = runCatching { folds() }.getOrElse {
        Log.w("Slate", "own wallpaper not drawn", it)
        Bitmap.createBitmap(1600, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(if (dark) 0xFF1C2145.toInt() else 0xFF6E6FB5.toInt()) }
    }

    /** Four large sheets that lie over each other, each with a bright edge and a shade below it. */
    private fun folds(): Bitmap {
        val w = 2560; val h = 2560
        val shader = RuntimeShader("""
            uniform float2 size;
            uniform float night;
            float3 lin(float3 c) { return c * c; }
            float3 ramp(float t) {
                float3 a = mix(float3(0.812, 0.667, 0.600), float3(0.043, 0.055, 0.110), night);
                float3 b = mix(float3(0.847, 0.608, 0.502), float3(0.110, 0.129, 0.271), night);
                float3 c = mix(float3(0.788, 0.545, 0.659), float3(0.263, 0.220, 0.435), night);
                float3 d = mix(float3(0.431, 0.435, 0.710), float3(0.541, 0.310, 0.431), night);
                float3 e = mix(float3(0.184, 0.247, 0.478), float3(0.788, 0.541, 0.471), night);
                t = clamp(t, 0.0, 1.0) * 4.0;
                float3 o = mix(lin(a), lin(b), smoothstep(0.0, 1.0, t));
                o = mix(o, lin(c), smoothstep(1.0, 2.0, t));
                o = mix(o, lin(d), smoothstep(2.0, 3.0, t));
                return mix(o, lin(e), smoothstep(3.0, 4.0, t));
            }
            // How far p is below the edge of sheet i, as a part of the picture.
            float edge(float2 u, float i) {
                float2 q = float2(u.x * 0.86 + u.y * 0.51, -u.x * 0.51 + u.y * 0.86);
                return q.y - (-0.22 + i * 0.27) - 0.115 * sin(q.x * (2.3 + 0.35 * i) + i * 1.9 + 0.4) - 0.035 * sin(q.x * 5.1 - i * 2.3);
            }
            half4 main(float2 p) {
                float2 u = p / size;
                float3 c = ramp(0.04 + 0.30 * u.y);
                for (int k = 0; k < 4; k++) {
                    float i = float(k);
                    float d = edge(u, i);
                    if (d < 0.0) {
                        // The sheet above throws a shade on what lies under it.
                        c *= 1.0 - 0.22 * exp(d * 26.0);
                    } else {
                        float3 s = ramp(0.12 + 0.21 * i + 0.62 * d + 0.10 * sin(u.x * 2.6 + i));
                        s *= mix(0.84, 1.0, smoothstep(0.0, 0.34, d));
                        float shine = exp(-d * 150.0) * 0.20 + exp(-d * 1300.0) * 0.42;
                        c = s + shine * mix(float3(1.0, 0.96, 0.93), float3(0.62, 0.56, 0.80), night) * mix(1.0, 0.55, night);
                    }
                }
                c = sqrt(clamp(c, 0.0, 1.0));
                // A grain smaller than one step of colour, against bands.
                c += (fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
                return half4(half3(c), 1.0);
            }""")
        shader.setFloatUniform("night", if (dark) 1f else 0f)
        shader.setFloatUniform("size", w.toFloat(), h.toFloat())
        val node = RenderNode("wall").apply { setPosition(0, 0, w, h) }
        node.beginRecording().drawPaint(Paint().apply { this.shader = shader }); node.endRecording()
        return hardware(node, w, h)
    }

    private fun hardware(node: RenderNode, w: Int, h: Int): Bitmap {
        val reader = android.media.ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 1, android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val r = HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node); isOpaque = true }
        try {
            r.start(); r.createRenderRequest().setWaitForPresent(true).syncAndDraw(); r.stop()
            reader.acquireNextImage().use { i -> return i.hardwareBuffer!!.use { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB))!!.copy(Bitmap.Config.ARGB_8888, false) } }
        } finally { r.destroy(); reader.close() }
    }
}
