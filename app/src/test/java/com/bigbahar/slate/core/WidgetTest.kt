package com.bigbahar.slate.core

import org.junit.Assert.*
import org.junit.Test

class WidgetTest {
    private fun Layout.ok() = also { assertNull(it.problem()) }

    @Test fun todayKeepsItsOwnWidgets() {
        val l = Layout().addWidget(Size.S, "clock").addToday(Size.XL, "calendar").addToday(Size.S, "battery").ok()
        assertEquals(listOf(Size.L, Size.S), l.today.map { it.size })
        assertEquals(listOf("i3", "i2"), l.moveToday("i3", 0).ok().today.map { it.id })
        assertEquals(l, l.resize("i2", Size.XL, Side.LAND))
        assertEquals(Size.M, l.resize("i2", Size.M, Side.LAND).ok().today[0].size)
        assertEquals(listOf("i3"), l.remove("i2").ok().today.map { it.id })
        assertEquals(1, l.unstack("i2", "i2.1").ok().today.size)
        assertEquals(l, LayoutFile.decode(LayoutFile.encode(l)))
    }

    @Test fun stackOrderAndLimits() {
        var l = Layout().addWidget(Size.S, "clock").addWidget(Size.S, "battery").addWidget(Size.M, "weather").stack("i2", "i1").ok()
        assertEquals(listOf("battery", "clock"), l.stackOrder("i1", "i2.1", 0).ok().widget("i1")!!.widgets.map { it.kind })
        assertEquals("a different size does not stack", l, l.stack("i3", "i1"))
        repeat(20) { l = l.addWidget(Size.S, "clock").let { n -> n.stack("i${n.nextId - 1}", "i1") }.ok() }
        assertEquals(Layout.STACK_MAX, l.widget("i1")!!.widgets.size)
    }

    @Test fun aNewWidgetLooksForRoomFromThePageOnScreen() {
        val l = (1..40).fold(Layout()) { a, i -> a.addApp("a$i") }
        assertEquals(1, l.addWidget(Size.S, "clock", from = 1).ok().land.getValue("i41").page)
        assertTrue("nothing moved", l.addWidget(Size.S, "clock", from = 0).ok().land.filterKeys { it != "i41" } == l.land)
    }

    @Test fun oneAndroidWidgetIsInOnePlace() {
        val l = Layout().addWidget(Size.S, "android:a/.B", 7).ok()
        assertNotNull(l.addToday(Size.S, "android:a/.B", 7).problem())
        assertEquals(9, l.rebind("i1.1", 9).ok().widget("i1")!!.widgets[0].androidId)
        assertNotNull(l.copy(today = listOf(l.widget("i1")!!)).problem())
    }

    @Test fun readsAForecastAndSkipsHoursThatPassed() {
        val hour = 3600L; val t0 = 1_766_880_000L
        val text = """{"utc_offset_seconds":7200,"current":{"temperature_2m":17.6,"weather_code":61,"is_day":1},
          "hourly":{"time":[$t0,${t0 + hour},${t0 + 2 * hour},${t0 + 3 * hour}],"temperature_2m":[15.0,16.0,null,18.0],"weather_code":[0,3,3,95],"is_day":[0,1,1,1]},
          "daily":{"time":[$t0],"temperature_2m_min":[11.2],"temperature_2m_max":[19.8],"weather_code":[2]}}"""
        val f = Forecast.read(text, Place("Haifa", lat = 32.8, lon = 35.0), (t0 + hour + 60) * 1000)
        assertEquals(Sky.RAIN, f.sky); assertEquals(listOf(16.0, 18.0), f.hours.map { it.temp }); assertEquals(Sky.STORM, f.hours[1].sky)
        assertEquals("18°", Forecast.degrees(f.temp, false)); assertEquals("64°", Forecast.degrees(f.temp, true)); assertEquals(Sky.PART, f.days[0].sky)
    }

    @Test fun readsPlacesAndNoPlaces() {
        assertEquals(Place("Haifa", "Haifa, Israel", 32.8, 35.0), Forecast.places("""{"results":[{"name":"Haifa","admin1":"Haifa","country":"Israel","latitude":32.8,"longitude":35.0}]}""")[0])
        assertTrue(Forecast.places("""{"generationtime_ms":1}""").isEmpty())
    }

    @Test fun aForecastWithoutDaysIsRefused() {
        val text = """{"utc_offset_seconds":0,"current":{"temperature_2m":1.0,"weather_code":0,"is_day":1},"hourly":{"time":[1000],"temperature_2m":[1.0],"weather_code":[0],"is_day":[1]},"daily":{"time":[1000],"temperature_2m_min":[null],"temperature_2m_max":[null],"weather_code":[]}}"""
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { Forecast.read(text, Place("X", lat = 0.0, lon = 0.0), 1_000_000) }
    }
}
