package com.bigbahar.slate.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class Place(val name: String, val area: String = "", val lat: Double, val lon: Double)

enum class Sky(val words: String) { CLEAR("Clear"), PART("Partly cloudy"), CLOUD("Cloudy"), FOG("Fog"), RAIN("Rain"), SNOW("Snow"), STORM("Thunderstorm") }

/** Temperatures are in Celsius. [hours] starts with the hour that was current when it was read, [days] with today. */
@Serializable
data class Forecast(val place: Place, val at: Long, val offset: Int, val temp: Double, val sky: Sky, val day: Boolean, val hours: List<Hour>, val days: List<Day>) {
    @Serializable data class Hour(val time: Long, val temp: Double, val sky: Sky, val day: Boolean)
    @Serializable data class Day(val time: Long, val low: Double, val high: Double, val sky: Sky)

    companion object {
        /** WMO weather codes, as Open-Meteo sends them. */
        fun sky(code: Int) = when (code) {
            0, 1 -> Sky.CLEAR
            2 -> Sky.PART
            3 -> Sky.CLOUD
            45, 48 -> Sky.FOG
            in 51..67, in 80..82 -> Sky.RAIN
            in 71..77, 85, 86 -> Sky.SNOW
            in 95..99 -> Sky.STORM
            else -> Sky.CLOUD
        }

        /** Reads an Open-Meteo answer asked for with timeformat=unixtime. Hours that have passed are left out. */
        fun read(text: String, place: Place, now: Long): Forecast {
            val r = Json.parseToJsonElement(text).jsonObject; val c = r.getValue("current").jsonObject
            val h = r.getValue("hourly").jsonObject; val d = r.getValue("daily").jsonObject
            fun JsonObject.list(k: String) = getValue(k).jsonArray.map { it.jsonPrimitive.doubleOrNull }
            val ht = h.list("temperature_2m"); val hs = h.list("weather_code"); val hd = h.list("is_day")
            val lo = d.list("temperature_2m_min"); val hi = d.list("temperature_2m_max"); val ds = d.list("weather_code")
            fun JsonObject.num(k: String) = getValue(k).jsonPrimitive.double
            return Forecast(place, now, r.num("utc_offset_seconds").toInt(), c.num("temperature_2m"), sky(c.num("weather_code").toInt()), c.num("is_day") > 0,
                h.list("time").mapIndexedNotNull { i, t -> Hour((t ?: return@mapIndexedNotNull null).toLong() * 1000, ht.getOrNull(i) ?: return@mapIndexedNotNull null, sky(hs.getOrNull(i)?.toInt() ?: 3), (hd.getOrNull(i) ?: 1.0) > 0) }.filter { it.time > now - 3600_000 }.take(24),
                d.list("time").mapIndexedNotNull { i, t -> Day((t ?: return@mapIndexedNotNull null).toLong() * 1000, lo.getOrNull(i) ?: return@mapIndexedNotNull null, hi.getOrNull(i) ?: return@mapIndexedNotNull null, sky(ds.getOrNull(i)?.toInt() ?: 3)) })
                .also { require(it.days.isNotEmpty() && it.hours.isNotEmpty()) { "The forecast is empty" } }
        }

        fun places(text: String): List<Place> = Json.parseToJsonElement(text).jsonObject["results"]?.jsonArray.orEmpty().map { it.jsonObject }.map { o ->
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            Place(s("name")!!, listOfNotNull(s("admin1"), s("country")).distinct().joinToString(", "), s("latitude")!!.toDouble(), s("longitude")!!.toDouble())
        }

        fun degrees(celsius: Double, fahrenheit: Boolean) = "${Math.round(if (fahrenheit) celsius * 9 / 5 + 32 else celsius)}°"
    }
}
