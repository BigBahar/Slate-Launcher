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
    class Picture(val sharp: Bitmap, val soft: Bitmap, val light: Boolean)

    var now by mutableStateOf<Picture?>(null); private set
    private val file get() = File(Home.app.filesDir, "wallpaper.jpg")
    val custom get() = file.exists()

    /** Slow: off the main thread. */
    fun load() { val p = make(if (custom) runCatching { decode(ImageDecoder.createSource(file)) }.getOrNull() ?: standard() else standard()); Home.ui.post { now = p } }

    fun set(uri: Uri) = set(decode(ImageDecoder.createSource(Home.app.contentResolver, uri)))
    fun set(i: InputStream) = set(decode(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(i.readBytes()))))

    fun reset() { file.delete(); set(null) }

    private fun set(b: Bitmap?) {
        if (b != null) {
            val tmp = File(Home.app.filesDir, "wallpaper.tmp")
            tmp.outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG, 94, it)) { "The picture could not be saved" } }
            check(tmp.renameTo(file)) { "The picture could not be saved" }
        }
        val p = make(b ?: standard())
        Home.ui.post { now = p }
        // The system copy shows behind opening apps. Slate still works when a policy forbids setting it.
        runCatching { WallpaperManager.getInstance(Home.app).setBitmap(p.sharp, null, true, WallpaperManager.FLAG_SYSTEM) }.onFailure { Log.w("Slate", "system wallpaper not set", it) }
    }

    internal fun decode(s: ImageDecoder.Source, longest: Float = 2560f): Bitmap = ImageDecoder.decodeBitmap(s) { d, info, _ ->
        val k = longest / maxOf(info.size.width, info.size.height)
        if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    private fun make(b: Bitmap): Picture {
        val w = 160; val h = (160f * b.height / b.width).toInt().coerceAtLeast(1)
        val soft = blur(Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.ARGB_8888, true), 5)
        var sum = 0f; var n = 0
        for (y in 0 until h step 6) for (x in 0 until w step 6) { sum += Color.luminance(soft.getPixel(x, y)); n++ }
        return Picture(b, soft, sum / n > 0.5f)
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
        Bitmap.createBitmap(1600, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF0B2733.toInt()) }
    }

    private fun folds(): Bitmap {
        val w = 1600; val h = 1600
        val shader = RuntimeShader("""
            uniform float2 size;
            half4 main(float2 p) {
                float2 u = p / size;
                float a = sin(u.x * 2.6 + sin(u.y * 2.1 + 0.6) * 1.5) * 0.5 + 0.5;
                float b = sin(u.y * 3.4 - u.x * 1.7 + a * 2.2) * 0.5 + 0.5;
                float fold = smoothstep(0.0, 1.0, fract(b * 1.9 + u.x * 0.55));
                float3 deep = float3(0.035, 0.105, 0.150);
                float3 sea = float3(0.055, 0.340, 0.400);
                float3 sand = float3(0.930, 0.610, 0.400);
                float3 c = mix(deep, sea, a);
                c = mix(c, sand, pow(b, 2.6) * 0.78);
                c *= 0.80 + 0.28 * fold;
                return half4(half3(c), 1.0);
            }""")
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
