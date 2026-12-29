package com.bigbahar.slate.core

import org.junit.Assert.*
import org.junit.Test

class ControlsTest {
    private fun sound(l: List<Tile>) {
        val p = Controls.pack(l); val seen = HashSet<Pair<Int, Int>>()
        for (t in l) { val (x, y) = p.getValue(t.knob); assertTrue(x >= 0 && x + t.w <= Controls.COLUMNS); for (i in 0 until t.w) for (j in 0 until t.h) assertTrue("$t overlaps", seen.add(x + i to y + j)) }
    }
    @Test fun nothingOverlapsInAnyOrderOrSize() {
        val r = java.util.Random(7)
        repeat(300) { var l = Controls.first.shuffled(r); l.forEach { t -> if (r.nextBoolean()) l = Controls.resize(l, t.knob) }; sound(l) }
    }
    @Test fun resizeGoesRoundTheAllowedSizes() { for (k in Knob.entries) { var l = listOf(Tile(k)); repeat(k.sizes.size) { l = Controls.resize(l, k); assertTrue((l[0].w to l[0].h) in k.sizes) }; assertEquals(listOf(Tile(k)), l) } }
    @Test fun moveKeepsEverything() { val l = Controls.move(Controls.first, Knob.SETTINGS, 0); assertEquals(Knob.SETTINGS, l[0].knob); assertEquals(Controls.first.toSet(), l.toSet()); assertEquals(l, Controls.move(l, Knob.TORCH, 2)); assertEquals(Knob.SETTINGS, Controls.move(l, Knob.SETTINGS, 99).last().knob) }
    @Test fun textGoesBothWays() { assertEquals(Controls.first, Controls.parse(Controls.text(Controls.first))); assertEquals(emptyList<Tile>(), Controls.parse("")) }
    @Test fun badTextIsRefused() { for (t in listOf("wifi:9x9", "nothing", "wifi,wifi")) assertThrows(IllegalArgumentException::class.java) { Controls.parse(t) } }
    @Test fun damagedSettingsKeepWhatTheyCan() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        fun read(controls: String) = json.decodeFromString(Settings.serializer(), """{"tintHue":120,"controls":$controls}""")
        assertEquals(listOf(Tile(Knob.VOLUME)), read("\"wifi:9x1,lamp,volume,volume,media:0x0\"").controls)
        for (bad in listOf("[{\"knob\":\"WIFI\",\"w\":9,\"h\":1}]", "{}")) assertEquals(Controls.first, read(bad).controls)
        assertEquals(120f, read("[7]").tintHue)
        val s = Settings(controls = listOf(Tile(Knob.DARK), Tile(Knob.MEDIA, 4, 2))); assertEquals(s, json.decodeFromString(Settings.serializer(), json.encodeToString(Settings.serializer(), s)))
    }
    @Test fun emptyHasNoRows() = assertEquals(0, Controls.rows(emptyList()))
    @Test fun theUsualControlsOfBeforeBecomeTheNewOnes() {
        val before = "wifi:2x1,media:2x2,bluetooth:2x1,airplane:1x1,rotation:1x1,brightness:1x2,volume:1x2,quiet:2x1,dark:1x1,screenshot:1x1,lock:1x1,timer:1x1,camera:1x1,settings:1x1"
        assertEquals(Controls.first, Controls.saved(before)); assertEquals(Controls.parse("wifi:1x1,dark"), Controls.saved("wifi:1x1,dark"))
    }
}
