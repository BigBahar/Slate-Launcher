package com.bigbahar.slate

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bigbahar.slate.core.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors

class SlateApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Home.start(this)
        Updater.schedule(this)
    }
}

class AppInfo(val meta: AppMeta, val info: LauncherActivityInfo) {
    val key get() = meta.key
    val label get() = meta.label
}

@Serializable
data class Usage(val opens: Map<String, Int> = emptyMap(), val recent: List<String> = emptyList())

/** Everything the screen shows. Read and change it on the main thread; saving happens on [disk]. */
object Home {
    lateinit var app: Application; private set
    val ui = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true; prettyPrint = true }
    private lateinit var file: LayoutFile

    var apps by mutableStateOf<Map<String, AppInfo>>(emptyMap()); private set
    var layout by mutableStateOf(Layout()); private set
    var settings by mutableStateOf(Settings()); private set
    var usage by mutableStateOf(Usage()); private set

    private val launcher get() = app.getSystemService(LauncherApps::class.java)

    fun start(a: Application) {
        if (::app.isInitialized) return
        app = a
        file = LayoutFile(a.filesDir)
        settings = read("settings.json", Settings.serializer(), Settings())
        usage = read("usage.json", Usage.serializer(), Usage())
        apps = loadApps(); language = a.resources.configuration.locales.toLanguageTags()
        val saved = file.load()
        if (saved != null) { layout = saved; prune() } else edit { firstLayout() }
        Widgets.clean(); Photos.load()
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: UserHandle) = refresh(p)
            override fun onPackageAdded(p: String, u: UserHandle) {
                val before = apps.keys; refresh(p)
                val new = apps.values.filter { it.key !in before && it.meta.pkg == p && !layout.hasApp(it.key) }
                if (settings.newAppsHome) edit { new.fold(it) { l, a -> l.addApp(a.key) } }
            }
            override fun onPackageChanged(p: String, u: UserHandle) = refresh(p)
            override fun onPackagesAvailable(p: Array<String>, u: UserHandle, r: Boolean) = refresh(*p)
            // The app is only away for a moment (updating, or on storage that was unplugged): keep its place.
            override fun onPackagesUnavailable(p: Array<String>, u: UserHandle, r: Boolean) {}
        }, ui)
    }

    /** App names come in the language of the moment, so a new language loads them again. */
    fun language(tags: String) { if (tags != language) { if (language != null) apps = loadApps(); language = tags } }
    private var language: String? = null

    fun edit(change: (Layout) -> Layout) {
        val next = change(layout)
        if (next == layout) return
        next.problem()?.let { throw IllegalStateException(it) }
        layout = next; Widgets.forget(next)
        disk.execute { runCatching { file.save(next) }.onFailure { Log.e("Slate", "layout not saved", it) } }
    }

    fun change(f: (Settings) -> Settings) { val was = settings.lockScreen; settings = f(settings); val s = settings; SystemLayer.now?.sync(); if (s.lockScreen != was) Badges.now?.count(); write("settings.json") { json.encodeToString(Settings.serializer(), s) } }

    fun settingsJson(s: Settings = settings) = json.encodeToString(Settings.serializer(), s)
    fun settingsFrom(text: String) = json.decodeFromString(Settings.serializer(), text)

    fun opened(key: String) {
        usage = Usage(usage.opens + (key to (usage.opens[key] ?: 0) + 1), (listOf(key) + (usage.recent - key)).take(20))
        val u = usage; write("usage.json") { json.encodeToString(Usage.serializer(), u) }
    }

    /** Up to three recent apps that are not already in the Dock. */
    fun dockRecents() = if (settings.dockRecents) usage.recent.filter { it in apps && it !in layout.dock }.take(3) else emptyList()

    fun metas() = apps.values.map { it.meta }

    /** Waits until everything changed so far is on disk. */
    fun flush() { disk.submit {}.get() }

    private fun <T> read(name: String, s: kotlinx.serialization.KSerializer<T>, none: T): T =
        runCatching { json.decodeFromString(s, File(app.filesDir, name).readText()) }.getOrDefault(none)

    private fun write(name: String, text: () -> String) = disk.execute {
        runCatching {
            val tmp = File(app.filesDir, "$name.tmp"); tmp.writeText(text())
            check(tmp.renameTo(File(app.filesDir, name)))
        }.onFailure { Log.e("Slate", "$name not saved", it) }
    }

    /** The name of an app, also of one that is switched off. */
    fun nameOf(key: String): String = apps[key]?.label ?: key.substringBefore('/').let { p -> runCatching { app.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(p, android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS)).toString() } }.getOrDefault(p) }
    fun keyOf(c: ComponentName, u: UserHandle): String =
        c.flattenToShortString() + if (u == Process.myUserHandle()) "" else "#" + app.getSystemService(UserManager::class.java).getSerialNumberForUser(u)

    private fun loadApps(): Map<String, AppInfo> = app.getSystemService(UserManager::class.java).userProfiles.flatMap { u ->
        launcher.getActivityList(null, u).map {
            AppInfo(AppMeta(keyOf(it.componentName, u), it.label.toString(), it.componentName.packageName, it.applicationInfo.category, it.firstInstallTime), it)
        }
    }.associateBy { it.key }

    private fun refresh(vararg pkgs: String) {
        apps = loadApps()
        for (p in pkgs) Icons.forget(p)
        prune()
    }

    /** Drops apps that were uninstalled. An app that is only updating or disabled for a moment still counts as installed. */
    fun prune() {
        val placed = layout.dock + layout.items.values.flatMap { when (it) { is AppItem -> listOf(it.app); is FolderItem -> it.apps; else -> emptyList() } }
        val gone = placed.distinct().filter { it !in apps && !installed(it.substringBefore('/'), it.substringAfter('#', "").toLongOrNull()) }
        if (gone.isNotEmpty()) edit { gone.fold(it) { l, k -> l.removeApp(k) } }
        val lost = layout.widgets.flatMap { i -> i.widgets.filter { w -> Widgets.isAndroid(w.kind) && !installed(Widgets.packageOf(w.kind), Widgets.profileOf(w.kind)) }.map { i.id to it.id } }
        if (lost.isNotEmpty()) edit { lost.fold(it) { l, (i, w) -> l.unstack(i, w) } }
    }

    private fun installed(pkg: String, profile: Long?): Boolean = runCatching {
        if (profile != null) {
            // A paused work profile lists no apps, but they are still installed.
            val u = app.getSystemService(UserManager::class.java).getUserForSerialNumber(profile) ?: return false
            return launcher.getApplicationInfo(pkg, 0, u) != null
        }
        app.packageManager.getApplicationInfo(pkg, android.content.pm.PackageManager.ApplicationInfoFlags.of(android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong())).flags and
            android.content.pm.ApplicationInfo.FLAG_INSTALLED != 0
    }.getOrDefault(false)

    /** First run: everyday apps in the Dock, the rest on pages, A to Z. */
    private fun firstLayout(): Layout {
        val pm = app.packageManager
        fun of(intent: android.content.Intent) = pm.resolveActivity(intent, 0)?.activityInfo?.packageName?.let { p -> apps.values.firstOrNull { it.meta.pkg == p }?.key }
        val i = android.content.Intent.ACTION_MAIN
        fun cat(c: String) = of(android.content.Intent(i).addCategory(c))
        val dock = listOfNotNull(
            of(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))),
            cat(android.content.Intent.CATEGORY_APP_MESSAGING), cat(android.content.Intent.CATEGORY_APP_EMAIL), cat(android.content.Intent.CATEGORY_APP_MUSIC),
            cat(android.content.Intent.CATEGORY_APP_CALENDAR), cat(android.content.Intent.CATEGORY_APP_FILES),
            of(android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)), of(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)),
        ).distinct().take(6)
        val widgets = Layout().addWidget(Size.S, Own.CLOCK.kind).addWidget(Size.S, Own.CALENDAR.kind).addWidget(Size.S, Own.BATTERY.kind)
            .addToday(Size.S, Own.CLOCK.kind).addToday(Size.S, Own.BATTERY.kind).addToday(Size.M, Own.WEATHER.kind).addToday(Size.L, Own.CALENDAR.kind)
        val start = dock.fold(widgets) { l, k -> l.toDock(k) }
        return apps.values.sortedBy { it.label.lowercase() }.filter { it.key !in dock }.fold(start) { l, a -> l.addApp(a.key) }
    }

    fun open(c: Context, key: String, from: android.graphics.Rect? = null, options: android.os.Bundle? = null): Boolean {
        val a = apps[key] ?: return false
        if (a.meta.pkg == app.packageName && HomeActivity.visible) { HomeActivity.now?.go("settings"); return true }
        return runCatching { launcher.startMainActivity(a.info.componentName, a.info.user, from, options); opened(key) }
            .onFailure { android.widget.Toast.makeText(c, "${a.label} could not be opened", android.widget.Toast.LENGTH_SHORT).show() }.isSuccess
    }
}
