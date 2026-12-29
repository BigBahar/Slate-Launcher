package com.bigbahar.slate

import com.bigbahar.slate.ui.go
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bigbahar.slate.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.FutureTask

/** The other end of `slatectl`. The manifest asks callers for the DUMP permission, which adb has and installed apps cannot get. */
class Ctl : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val done = goAsync()
        Thread {
            val out = try { JSONObject().put("ok", true).also { run(c, i, it) } }
            catch (e: Throwable) { val x = (e as? java.util.concurrent.ExecutionException)?.cause ?: e; JSONObject().put("ok", false).put("error", x.message ?: x.javaClass.simpleName) }
            done.resultCode = if (out.getBoolean("ok")) Activity.RESULT_OK else Activity.RESULT_CANCELED
            // Base64 keeps quotes and Hebrew whole on their way through `am`.
            done.resultData = android.util.Base64.encodeToString(out.toString().toByteArray(), android.util.Base64.NO_WRAP)
            done.finish()
        }.start()
    }

    private fun <T> main(f: () -> T): T = FutureTask(f).also { Home.ui.post(it) }.get()

    private fun run(c: Context, i: Intent, r: JSONObject) {
        // One base64 JSON object, so no value is ever read by a shell.
        val a = JSONObject(String(android.util.Base64.decode(i.getStringExtra("args") ?: "e30=", android.util.Base64.DEFAULT)))
        fun s(k: String): String = a.optString(k).ifEmpty { throw IllegalArgumentException("$k is missing") }
        fun side() = if (a.optString("side", "land") == "port") Side.PORT else Side.LAND
        fun pos() = if (a.has("x")) Pos(a.optInt("page"), a.getInt("x"), a.getInt("y")) else null
        fun app(k: String = "app"): String = find(s(k))
        /** An id, or a name. An app and a widget can share a name, such as Clock: commands for widgets look at widgets first, the others last. */
        fun item(k: String = "item", widgetFirst: Boolean = false): String { val v = s(k); if (v in Home.layout.items || Home.layout.widget(v) != null) return v
            fun byKind() = Home.layout.widgets.filter { i -> i.widgets.any { it.kind.equals(v, true) } }.let { w -> require(w.size < 2) { "$v could be ${w.joinToString(" or ") { it.id }}" }; w.firstOrNull()?.id }
            fun byName() = Home.layout.items.values.firstOrNull { it is AppItem && it.app == runCatching { find(v) }.getOrNull() || it is FolderItem && it.name.equals(v, true) }?.id
            return (if (widgetFirst) byKind() ?: byName() else byName() ?: byKind()) ?: throw IllegalArgumentException("Nothing on the home screen is called $v")
        }
        fun widget(k: String = "item") = item(k, true).also { require(Home.layout.widget(it) != null) { "${s(k)} is not a widget" } }
        fun size() = s("size").let { v -> Size.entries.firstOrNull { it.name.equals(v, true) } ?: throw IllegalArgumentException("size must be S, M, L or XL") }
        /** Brings the home screen to the front, for things Android allows only there. */
        fun front() { c.startActivity(Intent(c, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); for (n in 1..30) if (!HomeActivity.visible) Thread.sleep(100) }
        fun onShow(p: Pos?) = p.also { check(it == null || it.page !in Home.layout.hidden(side())) { "Page ${it!!.page} is hidden" } }
        fun folder(k: String = "item") = item(k).also { require(Home.layout.items[it] is FolderItem) { "${s(k)} is not a folder" } }
        fun edit(f: (Layout) -> Layout) { val before = Home.layout; Home.edit(f); r.put("changed", before != Home.layout) }

        when (val cmd = i.getStringExtra("cmd")) {
            "status" -> main {
                r.put("version", Updater.installedName).put("versionCode", Updater.installedCode).put("defaultHome", isHome(c)).put("apps", Home.apps.size)
                    .put("pages", JSONObject().put("land", Home.layout.pages(Side.LAND)).put("port", Home.layout.pages(Side.PORT))).put("dock", JSONArray(Home.layout.dock))
                    .put("customWallpaper", Wallpaper.custom).put("update", JSONObject().put("note", Updater.state.note).put("waiting", Updater.state.waiting ?: JSONObject.NULL)).put("updateUrl", Updater.url)
            }
            "apps" -> main { r.put("apps", JSONArray(Home.apps.values.sortedBy { it.label.lowercase() }.map { JSONObject().put("app", it.key).put("label", it.label).put("category", Library.category(it.meta)).put("onHome", Home.layout.hasApp(it.key)) })) }
            "layout-get" -> main { r.put("layout", JSONObject(LayoutFile.encode(Home.layout))) }
            "layout-set" -> { val l = LayoutFile.decode(a.getJSONObject("layout").toString()); main { edit { l }; Home.prune() } }
            "place" -> main { edit { l -> val k = app(); check(l.items.values.none { it is AppItem && it.app == k }) { "$k is already on the home screen; use move" }; l.addApp(k, side(), onShow(pos())) } }
            "move" -> main { edit { it.move(item(), side(), onShow(pos()) ?: throw IllegalArgumentException("page, x and y are missing")) } }
            "remove" -> main { edit { it.remove(item()) } }
            "folder-add" -> main { edit { l -> val k = app(); l.intoFolder(k, item("onto"), a.optString("name").ifEmpty { "Folder" }) } }
            "folder-rename" -> main { edit { it.rename(folder(), s("name")) } }
            "folder-out" -> main { val f = folder(); val k = app(); check(k in (Home.layout.items[f] as FolderItem).apps) { "$k is not in that folder" }; edit { it.outOfFolder(f, k, side(), onShow(pos()) ?: Pos(Home.layout.visiblePages(side()).first(), 0, 0)) } }
            "dock-add" -> main {
                val k = app(); check(k in Home.layout.dock || Home.layout.dock.size < Layout.DOCK_MAX) { "The Dock is full" }
                edit { l -> l.toDock(k, a.optInt("index", l.dock.size)) }
            }
            "folder-order" -> main {
                val f = folder(); val k = app(); val now = (Home.layout.items[f] as FolderItem).apps
                check(k in now) { "$k is not in that folder" }
                edit { l -> l.setFolder(f, (now - k).toMutableList().apply { add(a.getInt("index").coerceIn(0, size), k) }) }
            }
            "dock-remove" -> main { edit { it.undock(app()) } }
            "close-gaps" -> main { edit { it.closeGaps(side()) } }
            "page-move" -> main { edit { it.movePage(side(), a.getInt("from"), a.getInt("to")) } }
            "page-hide" -> main { val n = a.getInt("page"); check(n in 0 until Home.layout.pages(side())) { "There is no page $n" }; check(!a.getBoolean("hide") || Home.layout.visiblePages(side()) != listOf(n)) { "One page always stays visible" }; edit { it.hidePage(side(), a.getInt("page"), a.getBoolean("hide")) } }
            "wallpaper-file" -> File(c.getExternalFilesDir(null), "wallpaper.in").let { f -> try { f.inputStream().use { Wallpaper.set(it) } } finally { f.delete() } }
            "wallpaper-reset" -> Wallpaper.reset()
            "settings-get" -> main { r.put("settings", JSONObject(Home.settingsJson())) }
            "settings-set" -> { if (s("name") == "root" && s("value") == "true") check(Root.run(":")) { "No root. Allow Slate in the KernelSU, Magisk or APatch app, then try again" }; main { Home.change { it.set(s("name"), s("value")) }; r.put("settings", JSONObject(Home.settingsJson())) } }
            "library" -> main { r.put("groups", JSONArray(Library.groups(Home.metas(), Home.usage.opens).map { JSONObject().put("name", it.name).put("apps", JSONArray(it.apps)) }))
                r.put("alphabet", JSONArray(Library.alphabet(Home.metas()).map { (c, l) -> JSONObject().put("letter", "$c").put("apps", JSONArray(l.map { it.key })) })) }
            "search" -> {
                val q = s("query"); val all = Find.shortcuts()
                r.put("shortcuts", JSONArray(Find.shortcuts(q, all).map { JSONObject().put("id", it.id).put("label", Find.name(it)).put("package", it.`package`) }))
                r.put("settings", JSONArray(Find.settings(q).map { it.name })).put("contactsAllowed", c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == 0)
                r.put("contacts", JSONArray(if (r.getBoolean("contactsAllowed")) Find.contacts(c, q).map { it.first } else emptyList<String>()))
                main { r.put("apps", JSONArray(Search.apps(s("query"), Home.metas(), Home.usage.opens).map { JSONObject().put("app", it.key).put("label", it.label) })).put("sum", Search.sum(q) ?: JSONObject.NULL) }
            }
            "open" -> main { check(Home.open(c, app())) { "It could not be opened" } }
            "shortcuts" -> { val x = main { Home.apps.getValue(app()) }; r.put("shortcuts", JSONArray(Find.shortcuts(x).map { JSONObject().put("id", it.id).put("label", Find.name(it)) })) }
            "shortcut-open" -> { val x = main { Home.apps.getValue(app()) }; val v = s("shortcut"); val sc = Find.shortcuts(x).firstOrNull { it.id == v || Find.name(it).equals(v, true) } ?: throw IllegalArgumentException("${x.label} has no shortcut called $v")
                // Android starts a shortcut only while the home screen is in front, as it is when someone taps one.
                front()
                check(Find.start(sc)) { "It could not be opened" }
            }
            "widgets" -> { val all = Widgets.all(); r.put("widgets", JSONArray(Own.entries.map { JSONObject().put("kind", it.kind).put("label", it.label).put("app", "Slate").put("size", "any") } +
                all.map { JSONObject().put("kind", it.kind).put("label", it.label).put("app", it.app).put("size", it.size.name) })) }
            "widget-add" -> {
                val v = s("kind"); val size = size(); val today = a.optBoolean("today"); require(!today || size != Size.XL) { "Size XL does not fit in Today View" }
                val own = Own.entries.firstOrNull { it.kind.equals(v, true) }
                val p = if (own != null) null else Widgets.all().filter { it.kind == v || it.kind == "android:$v" || it.label.equals(v, true) }.let { l -> require(l.isNotEmpty()) { "No widget called $v. See: slatectl widgets" }; require(l.size == 1) { "$v could be ${l.joinToString(" or ") { it.kind }}" }; l[0] }
                main {
                    val at = onShow(pos()); val n = if (p == null) 0 else Widgets.connect(p) ?: throw IllegalStateException("Android has not allowed Slate to add widgets. Run: slatectl allow widgets")
                    val kind = own?.kind ?: p!!.kind; r.put("id", "i${Home.layout.nextId}").put("needsSetup", p != null && Widgets.needsSetup(p.info))
                    edit { if (today) it.addToday(size, kind, n) else it.addWidget(size, kind, n, side(), at) }; Live.tick()
                }
            }
            "widget-setup" -> {
                val w = main { Home.layout.widget(widget())!!.widgets.filter { Widgets.isAndroid(it.kind) }.let { l -> require(l.size == 1) { if (l.isEmpty()) "Only widgets of other apps have a setup page" else "There are ${l.size} in that stack; take one out first" }; l[0] } }
                val lost = Widgets.info(w.androidId) == null; val p = if (lost) Widgets.provider(w.kind) ?: throw IllegalStateException("Its app no longer offers this widget") else null
                check(lost || Widgets.canSetUp(w)) { "This widget has nothing to set up" }
                front(); main { val h = HomeActivity.now ?: throw IllegalStateException("The home screen did not open"); if (p != null) Widgets.connect(h, p) { n -> Home.edit { it.rebind(w.id, n) } } else Widgets.setUp(h, w) }
                r.put("setupPage", p == null || Widgets.needsSetup(p.info))
            }
            "widget-size" -> main { val z = size(); val w = widget(); require(z != Size.XL || w in Home.layout.items) { "Size XL does not fit in Today View" }; edit { it.resize(w, z, side()) } }
            "widget-stack" -> main { val f = widget(); val o = widget("onto"); edit { it.stack(f, o) }; check(r.getBoolean("changed")) { "They must be two widgets of the same size on the home screen, with ${Layout.STACK_MAX} at most in a stack" } }
            "widget-unstack", "stack-order" -> main {
                val w = widget(); val v = s("widget"); val one = Home.layout.widget(w)!!.widgets.filter { it.id == v || it.kind.equals(v, true) }.let { l -> require(l.size == 1) { if (l.isEmpty()) "$v is not in that stack" else "$v could be ${l.joinToString(" or ") { it.id }}" }; l[0].id }
                edit { if (cmd == "stack-order") it.stackOrder(w, one, a.getInt("index")) else it.unstack(w, one) }
            }
            "today-move" -> main { val w = widget(); require(w !in Home.layout.items) { "${s("item")} is not in Today View" }; edit { it.moveToday(w, a.getInt("index")) } }
            "go" -> { val v = s("where"); front(); main { (HomeActivity.now ?: throw IllegalStateException("The home screen did not open")).go(v) } }
            "weather" -> {
                if (a.has("city")) {
                    val q = a.getString("city"); if (q.isEmpty()) main { Home.change { it.copy(city = null) } }
                    else { val p = Weather.find(q); require(p.isNotEmpty()) { "No city called $q" }; r.put("others", JSONArray(p.drop(1).map { "${it.name}, ${it.area}" })); main { Home.change { it.copy(city = p[0]) } } }
                }
                val f = Weather.refresh(a.has("city") || a.optBoolean("refresh")); main { }
                r.put("weather", f?.let { JSONObject(kotlinx.serialization.json.Json.encodeToString(com.bigbahar.slate.core.Forecast.serializer(), it)) } ?: JSONObject.NULL)
            }
            "photos" -> {
                val dir = File(c.getExternalFilesDir(null), "photos.in")
                // Made by Slate: a folder that adb makes there can be closed to the app.
                if (a.optBoolean("prepare")) check(dir.isDirectory || dir.mkdirs()) { "Slate could not make a folder for the pictures" }
                if (a.optBoolean("clear")) Photos.clear()
                if (a.optBoolean("add")) try { val f = dir.listFiles().orEmpty().sortedBy { it.name }; check(f.isNotEmpty()) { "No pictures arrived" }; val n = Photos.add(f.map { android.graphics.ImageDecoder.createSource(it) }); check(n == f.size) { "$n of ${f.size} pictures were added (at most ${Photos.MAX}, and they must be pictures)" } } finally { dir.deleteRecursively() }
                main { r.put("photos", JSONArray(Photos.files.map { it.name })) }
            }
            "calendar" -> { check(Live.calendarAllowed) { "Slate may not read the calendar. Run: slatectl allow calendar" }
                r.put("events", JSONArray(Live.agenda().map { JSONObject().put("title", it.title).put("begin", it.begin).put("end", it.end).put("allDay", it.allDay) })) }
            "control-center" -> main {
                val l = SystemLayer.now
                when (s("do")) {
                    "show" -> { checkNotNull(l) { "Slate may not draw over other apps yet. Run: slatectl allow layer" }; check(l.showCenter()) { "Control Center shows only while the tablet is unlocked, Slate is the home app and the setting controlCenter is on" } }
                    "hide" -> l?.close()
                    "power" -> { checkNotNull(l) { "Slate may not do that yet. Run: slatectl allow layer" }; l.close(); check(l.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)) { "Android did not open it" } }
                }
                r.put("allowed", l != null).put("on", Home.settings.controlCenter).put("open", l?.centerOpen == true)
            }
            "controls" -> {
                if (a.has("set")) { val l = if (a.getString("set") == "default") Controls.first else Controls.parse(a.getString("set")); main { Home.change { it.copy(controls = l) } } }
                val n = Quick.read()
                r.put("arranged", Controls.text(Home.settings.controls)).put("root", Home.settings.root)
                    .put("controls", JSONArray(Knob.entries.filter { Quick.available(it) }.map { k -> JSONObject().put("control", k.name.lowercase()).put("title", k.title).put("shown", Home.settings.controls.any { it.knob == k }).put("on", k in n.on).put("level", n.level[k]?.let { Math.round(it * 100) } ?: JSONObject.NULL) }))
                    .put("song", n.song?.let { JSONObject().put("title", it.title).put("artist", it.artist).put("playing", it.playing).put("app", it.app) } ?: JSONObject.NULL)
            }
            "control" -> {
                val k = Controls.knob(s("name")); val v = a.optString("value", "toggle").lowercase(); check(Quick.available(k)) { "This tablet has no ${k.title.lowercase()}" }
                val keys = mapOf("play" to android.view.KeyEvent.KEYCODE_MEDIA_PLAY, "pause" to android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, "next" to android.view.KeyEvent.KEYCODE_MEDIA_NEXT, "previous" to android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS, "on" to android.view.KeyEvent.KEYCODE_MEDIA_PLAY, "off" to android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
                var page: String? = null
                when {
                    v == "more" -> check(Quick.more(k)) { "${k.title} has no page of its own" }
                    k.slider -> { val f = v.toFloatOrNull()?.takeIf { it in 0f..100f } ?: throw IllegalArgumentException("${k.title} takes a number from 0 to 100"); check(Quick.level(k, f / 100)) { "Slate may not change that yet. Run: slatectl allow brightness" } }
                    k == Knob.MEDIA && v in keys -> Quick.play(keys.getValue(v))
                    v == "toggle" -> page = Quick.press(k).page
                    v == "on" || v == "off" -> page = Quick.press(k, v == "on").page
                    else -> throw IllegalArgumentException("$v does not fit ${k.title}")
                }
                val n = Quick.read(); r.put("on", k in n.on).put("level", n.level[k]?.let { Math.round(it * 100) } ?: JSONObject.NULL).put("page", page?.ifEmpty { "opened" } ?: JSONObject.NULL)
            }
            "app-dock" -> main {
                val l = SystemLayer.now
                when (s("do")) {
                    "show" -> { checkNotNull(l) { "Slate may not draw over other apps yet. Run: slatectl allow layer" }; check(l.showDock()) { "The Dock shows only inside another app, while the tablet is unlocked, Slate is the home app and the setting appDock is on" } }
                    "hide" -> l?.close()
                }
                r.put("allowed", l != null).put("on", Home.settings.appDock).put("open", l?.dockOpen == true)
            }
            "lock-screen" -> main {
                when (s("do")) {
                    "show" -> { checkNotNull(SystemLayer.now) { "Slate may not do that yet. Run: slatectl allow layer" }; check(LockActivity.show(c)) { "Slate’s lock screen shows only while the setting lockScreen is on, Slate is the home app, and no app is pinned and no call is going on" } }
                    "hide" -> LockActivity.now?.open {}
                }
                r.put("allowed", SystemLayer.now != null).put("on", Home.settings.lockScreen).put("open", LockActivity.visible).put("locked", c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
            }
            "contact" -> { check(c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == 0) { "Slate may not read contacts. Run: slatectl allow contacts" }
                val (n, u) = Find.contacts(c, s("name")).firstOrNull() ?: throw IllegalArgumentException("No contact matches ${s("name")}"); main { c.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; r.put("name", n) }
            "notes" -> main {
                val n = Badges.notes; val i = a.optInt("open", -1)
                r.put("allowed", Badges.allowed).put("on", Home.settings.lockScreen).put("notes", JSONArray(n.map { JSONObject().put("name", it.name).put("title", if (it.private) "" else it.title).put("text", if (it.private) "" else it.text).put("time", it.time) }))
                if (i >= 0) { val x = requireNotNull(n.getOrNull(i)) { "There is no notification $i" }; LockActivity.now?.takeIf { LockActivity.visible }?.open { x.go() } ?: x.go() }
            }
            "badges" -> main { r.put("allowed", Badges.allowed).put("counts", JSONObject(Badges.counts as Map<*, *>)) }
            "app-info" -> main { check(Find.info(Home.apps.getValue(app()))) { "It could not be opened" } }
            "uninstall" -> main { val x = Home.apps.getValue(app()); check(Find.canUninstall(x)) { "${x.label} came with the tablet and cannot be uninstalled" }; c.startActivity(Find.uninstall(x)) }
            "open-setting" -> main { val v = s("name"); c.startActivity(Intent((Find.places.firstOrNull { it.name.equals(v, true) } ?: throw IllegalArgumentException("No setting called $v. Known: ${Find.places.joinToString { it.name }}")).action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "web" -> main { c.startActivity(Find.web(c, s("query")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "check-update" -> { val u = Updater.check(a.optBoolean("install")); check(!u.failed) { u.note }; r.put("note", u.note).put("waiting", u.waiting ?: JSONObject.NULL) }
            "update-url" -> { Updater.url = a.optString("url"); r.put("updateUrl", Updater.url) }
            "backup" -> main { r.put("backup", JSONObject().put("layout", JSONObject(LayoutFile.encode(Home.layout))).put("settings", JSONObject(Home.settingsJson()))) }
            "restore" -> {
                val b = a.getJSONObject("backup"); val l = LayoutFile.decode(b.getJSONObject("layout").toString()); val s = Home.settingsFrom(b.getJSONObject("settings").toString()).let { if (it.root && !Root.run(":")) it.copy(root = false) else it }
                main { edit { l }; Home.prune(); Home.change { s } }
            }
            else -> throw IllegalArgumentException("Unknown command $cmd")
        }
        Home.flush()
    }

    /** An app by its key, its package, or its exact name. */
    private fun find(v: String): String {
        val all = Home.apps.values
        all.firstOrNull { it.key == v }?.let { return it.key }
        val some = all.filter { it.meta.pkg == v }.ifEmpty { all.filter { it.label.equals(v, true) } }
        return when (some.size) {
            1 -> some[0].key
            0 -> throw IllegalArgumentException("No app called $v")
            else -> throw IllegalArgumentException("$v could be ${some.joinToString(" or ") { it.key }}")
        }
    }
}

fun isHome(c: Context) = c.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
