package com.bigbahar.slate.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive

/** Everything Control Center can hold, with the sizes each may have, in cells. */
enum class Knob(val title: String, vararg val sizes: Pair<Int, Int>) {
    /** Flight mode, Wi-Fi and Bluetooth in one block, with a way to Android's other connections. */
    CONNECT("Connections", 2 to 2),
    WIFI("Wi-Fi", 2 to 1, 1 to 1), BLUETOOTH("Bluetooth", 2 to 1, 1 to 1), AIRPLANE("Flight mode", 1 to 1, 2 to 1),
    MEDIA("Music", 2 to 2, 4 to 2), BRIGHTNESS("Brightness", 1 to 2, 2 to 2), VOLUME("Volume", 1 to 2, 2 to 2),
    ROTATION("Rotation lock", 1 to 1, 2 to 1), QUIET("Do not disturb", 2 to 1, 1 to 1), DARK("Dark mode", 1 to 1, 2 to 1), TORCH("Torch", 1 to 1, 2 to 1),
    SCREENSHOT("Screenshot", 1 to 1, 2 to 1), LOCK("Lock screen", 1 to 1, 2 to 1), TIMER("Timer", 1 to 1, 2 to 1), CAMERA("Camera", 1 to 1, 2 to 1), SETTINGS("Settings", 1 to 1, 2 to 1);

    val slider get() = this == BRIGHTNESS || this == VOLUME
}

data class Tile(val knob: Knob, val w: Int, val h: Int) { constructor(k: Knob) : this(k, k.sizes[0].first, k.sizes[0].second) }

object Controls {
    const val COLUMNS = 4
    val first = listOf(Tile(Knob.CONNECT), Tile(Knob.MEDIA), Tile(Knob.ROTATION), Tile(Knob.DARK), Tile(Knob.BRIGHTNESS), Tile(Knob.VOLUME), Tile(Knob.QUIET),
        Tile(Knob.SCREENSHOT), Tile(Knob.LOCK), Tile(Knob.TIMER), Tile(Knob.CAMERA), Tile(Knob.SETTINGS))

    /** The left top cell of each tile: the first gap it fits in, row by row. */
    fun pack(tiles: List<Tile>): Map<Knob, Pair<Int, Int>> {
        val full = HashSet<Pair<Int, Int>>(); val out = LinkedHashMap<Knob, Pair<Int, Int>>()
        for (t in tiles) {
            val at = generateSequence(0) { it + 1 }.flatMap { y -> (0..COLUMNS - t.w).asSequence().map { it to y } }.first { (x, y) -> cells(x, y, t).none { it in full } }
            full += cells(at.first, at.second, t); out[t.knob] = at
        }
        return out
    }
    private fun cells(x: Int, y: Int, t: Tile) = (0 until t.w).flatMap { i -> (0 until t.h).map { x + i to y + it } }
    fun rows(tiles: List<Tile>) = pack(tiles).let { p -> tiles.maxOfOrNull { p.getValue(it.knob).second + it.h } ?: 0 }

    fun add(l: List<Tile>, k: Knob) = if (l.any { it.knob == k }) l else l + Tile(k)
    fun remove(l: List<Tile>, k: Knob) = l.filter { it.knob != k }
    fun move(l: List<Tile>, k: Knob, to: Int): List<Tile> { val t = l.firstOrNull { it.knob == k } ?: return l; return (l - t).toMutableList().apply { add(to.coerceIn(0, size), t) } }
    /** The next size this control can have. */
    fun resize(l: List<Tile>, k: Knob) = l.map { t -> if (t.knob != k) t else k.sizes[(k.sizes.indexOf(t.w to t.h) + 1) % k.sizes.size].let { t.copy(w = it.first, h = it.second) } }

    fun knob(name: String) = Knob.entries.firstOrNull { it.name.equals(name.trim(), true) } ?: throw IllegalArgumentException("${name.trim()} is not a control. There are: ${Knob.entries.joinToString { it.name.lowercase() }}")
    /** Reads "wifi:2x1,volume,dark". A control without a size gets its usual one. */
    fun parse(text: String): List<Tile> {
        val l = text.split(',').filter { it.isNotBlank() }.map { p ->
            val k = knob(p.substringBefore(':'))
            if (':' !in p) Tile(k) else k.sizes.firstOrNull { "${it.first}x${it.second}" == p.substringAfter(':').trim() }?.let { Tile(k, it.first, it.second) }
                ?: throw IllegalArgumentException("${k.name.lowercase()} can be ${k.sizes.joinToString(" or ") { "${it.first}x${it.second}" }}")
        }
        require(l.map { it.knob }.toSet().size == l.size) { "A control can be there only once" }
        return l
    }
    /** Reads a saved arrangement. A part this version does not know is left out, so it cannot cost the other settings. */
    fun saved(text: String) = if (text == BEFORE) first else text.split(',').mapNotNull { runCatching { parse(it).firstOrNull() }.getOrNull() }.distinctBy { it.knob }
    /** What 0.3 began with. Whoever never changed it gets the new one. */
    private const val BEFORE = "wifi:2x1,media:2x2,bluetooth:2x1,airplane:1x1,rotation:1x1,brightness:1x2,volume:1x2,quiet:2x1,dark:1x1,screenshot:1x1,lock:1x1,timer:1x1,camera:1x1,settings:1x1"
    fun text(l: List<Tile>) = l.joinToString(",") { "${it.knob.name.lowercase()}:${it.w}x${it.h}" }
}

/** Saves the controls as the text the command line uses. */
object ControlsText : KSerializer<List<Tile>> {
    override val descriptor = PrimitiveSerialDescriptor("Controls", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: List<Tile>) = encoder.encodeString(Controls.text(value))
    override fun deserialize(decoder: Decoder) = ((decoder as JsonDecoder).decodeJsonElement() as? JsonPrimitive)?.let { Controls.saved(it.content) } ?: Controls.first
}
