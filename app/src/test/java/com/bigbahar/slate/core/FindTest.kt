package com.bigbahar.slate.core

import org.junit.Assert.*
import org.junit.Test

class FindTest {
    private fun app(label: String, pkg: String = "x.${label.lowercase()}", cat: Int = -1, at: Long = 0) = AppMeta(label, label, pkg, cat, at)

    @Test fun bestMatchFirst() {
        val a = listOf("Google Maps", "Maps", "Mapsy", "Roadmaps", "Clock").map { app(it) }
        assertEquals(listOf("Maps", "Mapsy", "Google Maps", "Roadmaps"), Search.apps("maps", a, emptyMap()).map { it.label })
        assertEquals(listOf("Google Maps"), Search.apps("gm", a, emptyMap()).map { it.label })
    }
    @Test fun moreOpenedWinsATie() = assertEquals("Cb", Search.apps("c", listOf(app("Ca"), app("Cb")), mapOf("Cb" to 3)).first().label)
    @Test fun accentsAndHebrew() {
        assertEquals(1, Search.rank("cafe", "Café Finder")); assertEquals(1, Search.rank("יומ", "יומן")); assertNull(Search.rank(" ", "Maps"))
    }
    @Test fun sums() {
        assertEquals("84", Search.sum("12*(3+4)")); assertEquals("0.3", Search.sum("0.1+0.2")); assertEquals("12", Search.sum("15% × 80"))
        assertEquals("-4", Search.sum("-2^2")); assertEquals("0.333333333333", Search.sum("1/3")); assertEquals("1000", Search.sum("1,000*1"))
    }
    @Test fun notSums() = listOf("1/0", "2+", "maps", "12", "-5", "(((", "9^999999", "1..2+1", "a+1").forEach { assertNull(it, Search.sum(it)) }
    @Test fun libraryGroups() {
        val a = listOf(app("WhatsApp", "com.whatsapp"), app("Game", cat = 0, at = 9), app("Odd"), app("Clock", "com.sec.clock"))
        val g = Library.groups(a, mapOf("Odd" to 2))
        assertEquals(listOf("Odd"), g[0].apps); assertEquals("Game", g[1].apps.first())
        assertEquals(setOf("Social", "Games", "Utilities", "Other"), g.drop(2).map { it.name }.toSet()); assertEquals("Other", g.last().name)
    }
    @Test fun alphabetPutsSymbolsLast() = assertEquals(listOf('A', 'Z', '#'), Library.alphabet(listOf(app("9gag"), app("zed"), app("Ab"))).map { it.first })
    @Test fun settingsByName() {
        assertEquals(Look.CLEAR, Settings().set("look", "clear").look)
        for ((n, v) in listOf("look" to "pink", "tintHue" to "400", "largeIcons" to "yes", "nope" to "1")) assertThrows(IllegalArgumentException::class.java) { Settings().set(n, v) }
    }
}
