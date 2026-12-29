package com.bigbahar.slate.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class LayoutTest {
    private fun apps(n: Int) = (1..n).fold(Layout()) { l, i -> l.addApp("app$i") }
    private fun Layout.ok() = also { assertNull(problem()) }
    private fun Layout.allApps() = (dock + items.values.flatMap { when (it) { is AppItem -> listOf(it.app); is FolderItem -> it.apps; else -> emptyList() } }).sorted()

    @Test fun fillsThenStartsANewPage() {
        val l = apps(25).ok()
        assertEquals(2, l.pages(Side.LAND)); assertEquals(2, l.pages(Side.PORT))
        assertEquals(Pos(0, 5, 0), l.land["i6"]); assertEquals(Pos(0, 0, 1), l.port["i5"])
    }

    @Test fun keepsGaps() = assertEquals(Pos(0, 3, 3), apps(2).move("i2", Side.LAND, Pos(0, 3, 3)).ok().land["i2"])

    @Test fun movingChangesOneOrientationOnly() {
        val l = apps(3); assertEquals(l.port, l.move("i1", Side.LAND, Pos(0, 4, 3)).port)
    }

    @Test fun displacedAppGoesToTheNearestFreeCell() {
        val l = apps(2).move("i2", Side.LAND, Pos(0, 0, 0)).ok()
        assertEquals(Pos(0, 0, 0), l.land["i2"]); assertEquals(Pos(0, 1, 0), l.land["i1"])
    }

    /** The apps of a page in reading order, with a dot for each empty cell, up to the last app. */
    private fun Layout.row(side: Side = Side.LAND, page: Int = 0) = (0 until side.rows * side.cols).joinToString("") { i -> itemAt(side, page, i % side.cols, i / side.cols)?.let { id -> (items[id] as? AppItem)?.app?.removePrefix("app") ?: "#" } ?: "." }.trimEnd('.')

    @Test fun theNextAppsCloseTheGap() {
        val l = apps(9)
        for (x in listOf(l.toDock("app3"), l.removeApp("app3"), l.remove("i3"))) for (s in Side.entries) assertEquals("12456789", x.ok().row(s))
        assertEquals("1245#789", l.intoFolder("app3", "i6").ok().row())
    }
    @Test fun aGapLeftOnPurposeStays() {
        val l = apps(6).move("i6", Side.LAND, Pos(0, 2, 1)).ok(); assertEquals("12345...6", l.row())
        assertEquals("1345....6", l.toDock("app2").ok().row()); assertEquals("123456", l.closeGaps(Side.LAND).ok().row())
    }
    @Test fun anAppDroppedBetweenOthersPushesThemAlong() {
        val l = apps(9)
        assertEquals("234156789", l.move("i1", Side.LAND, Pos(0, 3, 0)).ok().row()); assertEquals("912345678", l.move("i9", Side.LAND, Pos(0, 0, 0)).ok().row())
        assertEquals("12x3456789", l.addApp("x", Side.LAND, Pos(0, 2, 0)).ok().row())
        val full = apps(24).addApp("x", Side.LAND, Pos(0, 0, 0)).ok(); assertEquals("24", full.row(page = 1)); assertEquals(25, full.allApps().size)
    }
    @Test fun appsFlowAroundAWidget() {
        val l = apps(8).addWidget(Size.S, "clock", at = Pos(0, 0, 0)).ok(); val n = l.closeGaps(Side.LAND).ok()
        assertEquals(8, n.toDock("app1").ok().allApps().size); assertFalse('.' in n.toDock("app1").row()); assertFalse('.' in n.remove("i9").ok().row())
    }
    @Test fun aFolderOfOneIsAnApp() {
        val f = apps(3).intoFolder("app1", "i2").ok()
        for (l in listOf(f.setFolder("i2", listOf("app2")), f.toDock("app1"), f.removeApp("app1"))) { assertEquals(AppItem("i2", "app2"), l.ok().items["i2"]); assertEquals(f.land["i2"], l.land["i2"]) }
        val old = f.copy(items = f.items + ("i2" to FolderItem("i2", "Old", listOf("app2")))); assertEquals(AppItem("i2", "app2"), old.withoutSmallFolders().ok().items["i2"])
    }

    @Test fun widgetOnAFullPagePushesAppsOn() {
        val l = apps(24).addWidget(Size.L, "clock", at = Pos(0, 0, 0)).ok()
        assertEquals(Pos(0, 0, 0), l.land["i25"]); assertEquals(24, l.allApps().size); assertEquals(4, l.onPage(Side.LAND, 1).size)
    }

    @Test fun widestWidgetFitsPortrait() { Layout().addWidget(Size.XL, "calendar").ok() }

    @Test fun folderTakesThePlaceAndGoesWhenEmpty() {
        var l = apps(3).intoFolder("app1", "i2").ok()
        assertEquals(listOf("app2", "app1"), (l.items["i2"] as FolderItem).apps); assertNull(l.items["i1"])
        l = l.outOfFolder("i2", "app1", Side.LAND, Pos(0, 5, 3)).ok()
        assertEquals(listOf("app1", "app2", "app3"), l.allApps())
        assertEquals(AppItem("i2", "app2"), l.items["i2"]); assertEquals(listOf("app1", "app2", "app3"), l.allApps())
    }

    @Test fun uninstallCleansEverywhere() {
        val l = apps(3).intoFolder("app1", "i2").toDock("app1").removeApp("app1").ok()
        assertEquals(listOf("app2", "app3"), l.allApps())
    }

    @Test fun fullDockRefusesAndKeepsTheApp() {
        val full = (1..Layout.DOCK_MAX).fold(apps(1)) { l, i -> l.toDock("d$i") }
        assertEquals(full, full.toDock("app1"))
    }

    @Test fun anAppIsInOnePlaceOnly() {
        val start = apps(4).intoFolder("app1", "i2").ok()
        for (l in listOf(start.toDock("app1"), start.toDock("app3"), start.toDock("app3").addApp("app3"), start.intoFolder("app1", "i4"), start.addApp("app1"), start.toDock("app1").intoFolder("app1", "i3")))
            assertEquals(listOf("app1", "app2", "app3", "app4"), l.ok().allApps())
        assertNotNull(start.copy(dock = listOf("app1")).problem())
    }

    @Test fun stacksOnlyEqualSizes() {
        val l = Layout().addWidget(Size.S, "clock").addWidget(Size.S, "battery").addWidget(Size.M, "weather")
        assertEquals(l, l.stack("i3", "i1"))
        val s = l.stack("i2", "i1").ok()
        assertEquals(listOf("clock", "battery"), (s.items["i1"] as WidgetItem).widgets.map { it.kind })
        assertEquals(1, (s.unstack("i1", "i1.1").ok().items["i1"] as WidgetItem).widgets.size)
    }

    @Test fun randomEditsNeverLoseOrOverlap() {
        repeat(300) { seed ->
            val r = Random(seed); var l = apps(40).addWidget(Size.M, "clock").addWidget(Size.S, "battery").addWidget(Size.XL, "calendar")
            val want = l.allApps()
            repeat(25) {
                val side = Side.entries.random(r); val id = l.items.keys.random(r); val to = Pos(r.nextInt(4), r.nextInt(8), r.nextInt(8))
                val i = l.items[id]
                l = when (r.nextInt(7)) {
                    5 -> l.movePage(side, r.nextInt(3), r.nextInt(3))
                    6 -> l.hidePage(side, r.nextInt(3), r.nextBoolean())
                    0 -> if (i is AppItem) l.intoFolder(i.app, l.items.keys.random(r)) else l
                    1 -> if (i is FolderItem) l.outOfFolder(id, i.apps.random(r), side, to) else l
                    2 -> if (i is WidgetItem) l.resize(id, Size.entries.random(r), side) else l
                    3 -> if (i is AppItem) l.toDock(i.app, r.nextInt(5)) else l
                    else -> l.move(id, side, to)
                }
                assertNull("seed $seed", l.problem()); assertEquals("seed $seed", want, l.allApps())
            }
        }
    }

    @Test fun pagesMoveAndHide() {
        val l = apps(49).movePage(Side.LAND, 2, 0).ok()
        assertEquals(0, l.land.getValue("i49").page); assertEquals(1, l.land.getValue("i1").page); assertEquals(2, l.port.getValue("i49").page)
        val h = l.hidePage(Side.LAND, 0, true).ok()
        assertEquals(listOf(1, 2), h.visiblePages(Side.LAND)); assertNotEquals(0, h.addApp("new").ok().land.getValue("i50").page)
        assertEquals(setOf(2), h.movePage(Side.LAND, 0, 2).ok().hidden(Side.LAND))
        assertEquals(emptySet<Int>(), h.remove("i49").ok().hidden(Side.LAND)) // the hidden page is gone, so nothing is hidden
        assertEquals(1, h.hidePage(Side.LAND, 1, true).hidePage(Side.LAND, 2, true).ok().visiblePages(Side.LAND).size)
    }

    /** A layout as Slate 0.3 saved it: full pages of 6x5 and 5x6, a page with widgets, and a hidden page. */
    private fun old(): String {
        val items = LinkedHashMap<String, Item>(); val land = HashMap<String, Pos>(); val port = HashMap<String, Pos>(); var n = 0
        fun add(i: Item, l: Pos, p: Pos) { items[i.id] = i; land[i.id] = l; port[i.id] = p }
        for (k in 0 until 30) { n++; add(AppItem("i$n", "app$n"), Pos(0, k % 6, k / 6), Pos(0, k % 5, k / 5)) }
        n++; add(WidgetItem("i$n", Size.S, listOf(WidgetRef("i$n.1", "clock"))), Pos(1, 0, 0), Pos(1, 0, 0))
        n++; add(WidgetItem("i$n", Size.L, listOf(WidgetRef("i$n.1", "calendar"))), Pos(1, 2, 0), Pos(1, 0, 2))
        n++; add(FolderItem("i$n", "Two", listOf("x", "y")), Pos(1, 0, 4), Pos(1, 4, 5))
        n++; add(AppItem("i$n", "last"), Pos(2, 3, 2), Pos(2, 4, 1))
        return LayoutFile.encode(Layout(items, land, port, listOf("d1"), n + 1, setOf(2), setOf(2))).replace(Regex(""",\s*"grid": "6x4""""), "")
    }

    @Test fun theOldGridLosesNothing() {
        val text = old(); assertFalse("grid" in text); val l = LayoutFile.decode(text).ok()
        assertEquals(((1..30).map { "app$it" } + listOf("x", "y", "last", "d1")).sorted(), l.allApps()); assertEquals(34, l.items.size)
        assertEquals(Pos(0, 5, 3), l.land["i24"]); assertEquals(Pos(1, 0, 0), l.land["i25"]) // the fifth row moved to a page of its own
        assertEquals(Pos(2, 0, 0), l.land["i31"]); assertEquals(Pos(2, 1, 0), l.land["i32"]); assertEquals(Pos(3, 3, 2), l.land["i34"])
        assertEquals(setOf(3), l.hidden(Side.LAND)); assertEquals(setOf(3), l.hidden(Side.PORT))
        assertEquals(l, LayoutFile.decode(LayoutFile.encode(l))) // converted only once
    }

    @Test fun theOldGridIsKeptBesideTheNewOne() {
        val d = Files.createTempDirectory("slate").toFile()
        try {
            val text = old(); File(d, "layout.json").writeText(text); val f = LayoutFile(d); val l = f.load()!!
            f.save(l); f.save(l.toDock("app1")); assertEquals(text, File(d, "layout.6x5.json").readText()); assertEquals(l.toDock("app1"), f.load())
        } finally { d.deleteRecursively() }
    }

    @Test fun damagedFileFallsBackToBackup() {
        val d = Files.createTempDirectory("slate").toFile()
        try {
            val f = LayoutFile(d); val a = apps(2); f.save(a); f.save(apps(3))
            File(d, "layout.json").writeText("{ half")
            assertEquals(a, f.load())
            f.save(apps(5)) // the damaged file must not replace the good backup
            File(d, "layout.json").delete(); assertEquals(a, f.load())
        } finally { d.deleteRecursively() }
    }

    @Test(expected = IllegalArgumentException::class) fun refusesOverlap() {
        LayoutFile.decode(LayoutFile.encode(apps(2)).replace("\"x\": 1", "\"x\": 0"))
    }
}
