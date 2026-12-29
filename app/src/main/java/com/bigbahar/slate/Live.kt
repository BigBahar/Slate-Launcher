package com.bigbahar.slate

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.content.*
import android.net.Uri
import android.os.BatteryManager
import android.os.Process
import android.os.UserManager
import android.provider.CalendarContract
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bigbahar.slate.core.Forecast
import com.bigbahar.slate.core.Place
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

/** The time, battery, calendar and weather that Slate's own widgets show. Read only while the home screen is in front. */
object Live {
    data class Battery(val percent: Int, val charging: Boolean, val full: Boolean, val celsius: Float, val leftMs: Long)
    data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val colour: Int)

    var time by mutableLongStateOf(System.currentTimeMillis()); private set
    var battery by mutableStateOf<Battery?>(null); private set
    var alarm by mutableStateOf<Long?>(null); private set
    /** Null until the calendar permission is given. */
    var events by mutableStateOf<List<Event>?>(null); private set
    private val work = Executors.newSingleThreadExecutor()
    private val net = Executors.newSingleThreadExecutor() // a slow network does not hold up the calendar

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_BATTERY_CHANGED) readBattery(i) else tick() }
    }

    fun start(a: Activity) {
        a.registerReceiver(receiver, IntentFilter().apply {
            for (x in listOf(Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_BATTERY_CHANGED, AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)) addAction(x)
        })
        tick()
    }
    fun stop(a: Activity) { runCatching { a.unregisterReceiver(receiver) } }

    fun tick() {
        time = System.currentTimeMillis()
        alarm = Home.app.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
        val kinds = Home.layout.widgets.flatMap { it.widgets }.map { it.kind }
        if (Own.CALENDAR.kind in kinds) readEvents()
        if (Own.WEATHER.kind in kinds) net.execute { Weather.refresh() }
    }

    private fun readBattery(i: Intent) {
        val s = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0); val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val on = s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
        battery = Battery(i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale, on, s == BatteryManager.BATTERY_STATUS_FULL, i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
            if (on) Home.app.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining() else -1)
    }

    val calendarAllowed get() = Home.app.checkSelfPermission(Manifest.permission.READ_CALENDAR) == 0
    fun readEvents() { work.execute { val e = if (calendarAllowed) runCatching { agenda() }.getOrElse { Log.w("Slate", "calendar not read", it); emptyList() } else null; Home.ui.post { events = e } } }

    /** What is still to come in the next seven days. */
    fun agenda(): List<Event> {
        val now = System.currentTimeMillis(); val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now); ContentUris.appendId(it, now + 7 * 86_400_000L) }.build()
        val cols = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.DISPLAY_COLOR)
        val out = ArrayList<Event>()
        Home.app.contentResolver.query(uri, cols, "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext() && out.size < 40) {
                val all = c.getInt(3) != 0
                // All-day events are stored as midnight in London.
                fun local(t: Long) = if (all) t - TimeZone.getDefault().getOffset(t) else t
                val e = Event(c.getString(0)?.ifBlank { null } ?: "No title", local(c.getLong(1)), local(c.getLong(2)), all, c.getInt(4))
                if (e.end > now) out += e
            }
        }
        return out.sortedBy { it.begin }
    }

    fun clock(t: Long): String = DateFormat.getTimeFormat(Home.app).format(Date(t))
    /** A date in the person's own order, such as "MMMMd". */
    fun date(pattern: String, t: Long = time, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), pattern), Locale.getDefault()).apply { timeZone = zone }.format(Date(t))
    fun sameDay(a: Long, b: Long) = date("yyyyMMdd", a) == date("yyyyMMdd", b)
}

/** From Open-Meteo, which needs no account. It is sent the coordinates of the chosen city, never where the tablet is. */
object Weather {
    var now by mutableStateOf<Forecast?>(null); private set
    var note by mutableStateOf<String?>(null); private set
    private val json = Json { ignoreUnknownKeys = true }
    private val file get() = File(Home.app.filesDir, "weather.json")
    private var tried = 0L

    /** Uses the network: call off the main thread. */
    @Synchronized fun refresh(force: Boolean = false): Forecast? {
        val place = Home.settings.city ?: return null.also { Home.ui.post { now = null; note = null } }
        val saved = now?.takeIf { it.place == place } ?: runCatching { json.decodeFromString(Forecast.serializer(), file.readText()) }.getOrNull()?.takeIf { it.place == place }
        val t = System.currentTimeMillis()
        if (!force && (saved != null && t - saved.at in 0 until 30 * 60_000L || t - tried in 0 until 5 * 60_000L)) { Home.ui.post { now = saved }; return saved }
        tried = t
        return try {
            val f = Forecast.read(get("https://api.open-meteo.com/v1/forecast?latitude=${"%.4f".format(Locale.US, place.lat)}&longitude=${"%.4f".format(Locale.US, place.lon)}&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code,is_day" +
                "&daily=weather_code,temperature_2m_min,temperature_2m_max&timeformat=unixtime&timezone=auto&forecast_days=7"), place, t)
            file.writeText(json.encodeToString(Forecast.serializer(), f)); Home.ui.post { now = f; note = null }; f
        } catch (e: Exception) {
            Log.w("Slate", "no weather", e)
            Home.ui.post { now = saved; note = "Weather could not be reached" }
            if (force) throw java.io.IOException("Weather could not be reached") else saved
        }
    }

    fun find(name: String): List<Place> = if (name.trim().length < 2) emptyList() else
        Forecast.places(get("https://geocoding-api.open-meteo.com/v1/search?count=8&language=${Locale.getDefault().toLanguageTag().substringBefore('-')}&name=${URLEncoder.encode(name.trim(), "UTF-8")}"))

    fun choose(p: Place?) { Home.change { it.copy(city = p) }; tried = 0; Thread { runCatching { refresh(true) } }.start() }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 10_000; c.readTimeout = 10_000
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream(); val b = ByteArray(16384)
            c.inputStream.use { i -> while (true) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > 1_000_000) throw java.io.IOException("too much data") } }
            return out.toString("UTF-8")
        } finally { c.disconnect() }
    }
}

/** Copies of the pictures chosen for the Photos widget, made smaller. The originals are never touched. */
object Photos {
    const val MAX = 30
    private val dir get() = File(Home.app.filesDir, "photos")
    var files by mutableStateOf<List<File>>(emptyList()); private set

    fun load() { val f = dir.listFiles()?.sortedBy { it.name }.orEmpty().filter { it.extension == "jpg" }; Home.ui.post { files = f } }

    /** Returns how many were added. */
    @Synchronized fun add(sources: List<android.graphics.ImageDecoder.Source>): Int {
        dir.mkdirs(); var n = 0
        for (s in sources) {
            if ((dir.list()?.size ?: 0) >= MAX) break
            runCatching {
                val tmp = File(dir, "new.tmp"); tmp.outputStream().use { check(Wallpaper.decode(s, 1600f).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)) }
                check(tmp.renameTo(File(dir, "${System.currentTimeMillis()}-$n.jpg"))); n++
            }.onFailure { Log.w("Slate", "picture not added", it) }
        }
        load(); return n
    }
    fun pick(uris: List<Uri>) = add(uris.map { android.graphics.ImageDecoder.createSource(Home.app.contentResolver, it) })
    @Synchronized fun clear() { dir.deleteRecursively(); load() }
}

/** A notification for Slate's lock screen. [private]: the person told Android to hide what this app says there. */
class Note(val key: String, val app: String, val title: String, val text: String, val time: Long, val private: Boolean, val open: android.app.PendingIntent?) {
    val icon get() = Home.apps.values.firstOrNull { Badges.owner(it.key) == app }?.key
    val name by lazy { Home.apps[icon]?.label ?: Home.app.packageManager.run { runCatching { getApplicationLabel(getApplicationInfo(app.substringBefore('#'), 0)).toString() }.getOrDefault("App") } }
}

/** Counts waiting notifications for the numbers on icons. What they say is read only for Slate's lock screen, while that is on, and is never saved. */
class Badges : NotificationListenerService() {
    override fun onListenerConnected() { now = this; count() }
    override fun onListenerDisconnected() { now = null; Home.ui.post { counts = emptyMap(); notes = emptyList() } }
    override fun onNotificationPosted(n: StatusBarNotification?) = count()
    override fun onNotificationRemoved(n: StatusBarNotification?) = count()
    override fun onNotificationRankingUpdate(r: RankingMap?) = count()

    fun count() {
        val um = getSystemService(UserManager::class.java)
        fun owner(n: StatusBarNotification) = n.packageName + if (n.user == Process.myUserHandle()) "" else "#" + um.getSerialNumberForUser(n.user)
        val c = runCatching {
            val rank = Ranking()
            activeNotifications.filter { n -> n.isClearable && n.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 && (!currentRanking.getRanking(n.key, rank) || rank.canShowBadge()) }
                .groupingBy(::owner).eachCount()
        }.getOrDefault(emptyMap())
        val l = if (!Home.settings.lockScreen) emptyList() else runCatching {
            activeNotifications.filter { it.isClearable && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.mapNotNull { n ->
                val rank = Ranking(); val known = currentRanking.getRanking(n.key, rank); val e = n.notification.extras
                if (n.notification.visibility == Notification.VISIBILITY_SECRET || known && (rank.lockscreenVisibilityOverride == Notification.VISIBILITY_SECRET || rank.importance <= android.app.NotificationManager.IMPORTANCE_MIN)) null
                else Note(n.key, owner(n), e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(), e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(), n.postTime, known && rank.lockscreenVisibilityOverride == Notification.VISIBILITY_PRIVATE, n.notification.contentIntent)
            }.sortedByDescending { it.time }
        }.getOrDefault(emptyList())
        Home.ui.post { counts = c; notes = l }
    }

    companion object {
        var counts by mutableStateOf<Map<String, Int>>(emptyMap()); private set
        var notes by mutableStateOf<List<Note>>(emptyList()); private set
        @Volatile var now: Badges? = null; private set
        val component get() = ComponentName(Home.app, Badges::class.java)
        val allowed get() = Home.app.getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(component)
        /** For an app key, such as "com.pkg/.Main" or "com.pkg/.Main#10". */
        fun of(app: String) = if (Home.settings.badges) counts[owner(app)] ?: 0 else 0
        fun owner(app: String) = app.substringBefore('/') + if ('#' in app) "#" + app.substringAfter('#') else ""
    }
}
