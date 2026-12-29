package com.bigbahar.slate

import android.app.Activity
import android.appwidget.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.UserManager
import android.util.Log
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.bigbahar.slate.core.*

/** Slate's own widgets. The name in lower case is the kind stored in the layout. */
enum class Own(val label: String, val about: String) {
    CLOCK("Clock", "The time, the date and your next alarm"), CALENDAR("Calendar", "Today and what comes next"),
    BATTERY("Battery", "How full the tablet is"), WEATHER("Weather", "Now, the next hours and the week"), PHOTOS("Photos", "Your pictures, a new one every 15 minutes");
    val kind = name.lowercase()
    companion object { fun of(kind: String) = entries.firstOrNull { it.kind == kind } }
}

/** Widgets that other apps offer. */
object Widgets {
    private const val ANDROID = "android:"
    class Provider(val kind: String, val label: String, val app: String, val pkg: String, val size: Size, val info: AppWidgetProviderInfo)

    private val manager get() = AppWidgetManager.getInstance(Home.app)
    /** Goes up when apps with widgets come, go or change. */
    var version by mutableIntStateOf(0); private set
    private val host by lazy { object : AppWidgetHost(Home.app, 1024) { override fun onProvidersChanged() { version++ } } }
    private val views = HashMap<Int, AppWidgetHostView>()

    fun isAndroid(kind: String) = kind.startsWith(ANDROID)
    fun packageOf(kind: String) = kind.removePrefix(ANDROID).substringBefore('/')
    fun profileOf(kind: String) = kind.substringAfter('#', "").toLongOrNull()

    fun all(): List<Provider> = Home.app.getSystemService(UserManager::class.java).userProfiles.flatMap { u ->
        manager.getInstalledProvidersForProfile(u).filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.map { i ->
            val pkg = i.provider.packageName
            val app = runCatching { Home.app.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
            Provider(ANDROID + Home.keyOf(i.provider, u), i.loadLabel(Home.app.packageManager), app, pkg, sizeOf(i), i)
        }
    }.sortedWith(compareBy({ it.app.lowercase() }, { it.label.lowercase() }))

    fun provider(kind: String) = all().firstOrNull { it.kind == kind }
    fun info(androidId: Int): AppWidgetProviderInfo? = if (androidId == 0) null else manager.getAppWidgetInfo(androidId)
    fun name(w: WidgetRef) = Own.of(w.kind)?.label ?: info(w.androidId)?.loadLabel(Home.app.packageManager) ?: provider(w.kind)?.label ?: "Widget"
    fun canSetUp(w: WidgetRef) = info(w.androidId).let { it?.configure != null && (needsSetup(it) || it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0) }
    fun needsSetup(i: AppWidgetProviderInfo) = i.configure != null && i.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0

    /** The smallest of Slate's sizes that the widget asks for. */
    private fun sizeOf(i: AppWidgetProviderInfo): Size {
        val d = Home.app.resources.displayMetrics.density
        val w = if (i.targetCellWidth > 0) i.targetCellWidth else Math.ceil(i.minWidth / d / 90.0).toInt()
        val h = if (i.targetCellHeight > 0) i.targetCellHeight else Math.ceil(i.minHeight / d / 90.0).toInt()
        // Slate's cells are about twice as wide as those Android counts in.
        return if (h <= 2) (if (w <= 2) Size.S else Size.M) else if (w <= 4) Size.L else Size.XL
    }

    fun start() { runCatching { host.startListening() }.onFailure { Log.w("Slate", "widgets do not update", it) } }
    fun stop() { runCatching { host.stopListening() } }

    /** Gives back Android widgets that are no longer on the screen. Only at start, so that a layout put back in the meantime still works. */
    fun clean() {
        val used = Home.layout.widgets.flatMap { it.widgets }.map { it.androidId }.toSet()
        runCatching { host.appWidgetIds.filter { it !in used }.forEach(host::deleteAppWidgetId) }
    }

    /** Lets go of the views of widgets that were removed. Their ids stay until the next start, see [clean]. */
    fun forget(l: Layout) { if (views.isNotEmpty()) views.keys.retainAll(l.widgets.flatMap { it.widgets }.map { it.androidId }.toSet()) }

    /** Connects a widget without asking. Null when Android wants the person's permission first. */
    fun connect(p: Provider): Int? {
        val id = host.allocateAppWidgetId()
        val ok = runCatching { manager.bindAppWidgetIdIfAllowed(id, p.info.profile, p.info.provider, null) }.getOrDefault(false)
        if (!ok) host.deleteAppWidgetId(id)
        return id.takeIf { ok }
    }

    /** Connects a widget, asks for permission when needed, and opens the widget's own setup page when it has to be set up. */
    fun connect(a: HomeActivity, p: Provider, done: (Int) -> Unit) {
        val id = host.allocateAppWidgetId()
        fun fail() { host.deleteAppWidgetId(id) }
        a.answer?.invoke(false) // an older question nobody answered
        fun configure() {
            val i = p.info
            if (!needsSetup(i)) return done(id)
            a.answer = { if (it) done(id) else fail() }
            runCatching { open(a, id, HomeActivity.ASK) }.onFailure { a.answer = null; done(id) }
        }
        if (runCatching { manager.bindAppWidgetIdIfAllowed(id, p.info.profile, p.info.provider, null) }.getOrDefault(false)) return configure()
        a.answer = { if (it) configure() else fail() }
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.info.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.info.profile)
        runCatching { a.startActivityForResult(ask, HomeActivity.ASK) }.onFailure { a.answer = null; fail() }
    }

    fun setUp(a: Activity, w: WidgetRef) { runCatching { open(a, w.androidId, 0) } }

    /** Opens a widget's own setup page. From Android 14 it is blocked unless the home screen says that it may open. */
    private fun open(a: Activity, id: Int, ask: Int) = host.startAppWidgetConfigureActivityForResult(a, id, 0, ask, if (android.os.Build.VERSION.SDK_INT < 34) null else
        android.app.ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())

    /** One view per widget, moved along when its place on the screen changes. */
    fun view(c: Context, id: Int): AppWidgetHostView {
        val v = views.getOrPut(id) { host.createView(c.applicationContext, id, info(id)).apply { setPadding(0, 0, 0, 0) } }
        (v.parent as? ViewGroup)?.removeView(v)
        return v
    }

    fun resized(v: AppWidgetHostView, w: Float, h: Float) { if (v.tag == w to h) return; v.tag = w to h; runCatching { v.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h))) } }

    /** A still picture, for a widget that is being carried. */
    fun picture(id: Int): Bitmap? = views[id]?.takeIf { it.width > 0 }?.let { v ->
        runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) } }.getOrNull()
    }

    /** A widget with a list in it scrolls by itself, so pulling down on it does not open search. */
    fun scrolls(id: Int): Boolean {
        fun f(v: View): Boolean = v.canScrollVertically(1) || v.canScrollVertically(-1) || v is ViewGroup && (0 until v.childCount).any { f(v.getChildAt(it)) }
        return views[id]?.let(::f) ?: false
    }

    fun preview(p: Provider): Bitmap? = runCatching {
        val dpi = Home.app.resources.displayMetrics.densityDpi
        val d = p.info.loadPreviewImage(Home.app, dpi) ?: p.info.loadIcon(Home.app, dpi) ?: return null
        val k = (640f / maxOf(d.intrinsicWidth, d.intrinsicHeight, 1)).coerceAtMost(1f)
        val w = (d.intrinsicWidth * k).toInt().coerceAtLeast(1); val h = (d.intrinsicHeight * k).toInt().coerceAtLeast(1)
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, w, h); d.draw(Canvas(it)) }
    }.getOrNull()
}
