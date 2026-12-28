package com.bigbahar.slate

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
            catch (e: Exception) { val x = (e as? java.util.concurrent.ExecutionException)?.cause ?: e; JSONObject().put("ok", false).put("error", x.message ?: x.javaClass.simpleName) }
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
        fun item(k: String = "item"): String = s(k).let { v -> if (v in Home.layout.items) v else
            Home.layout.items.values.firstOrNull { it is AppItem && it.app == runCatching { find(v) }.getOrNull() || it is FolderItem && it.name.equals(v, true) }?.id ?: throw IllegalArgumentException("Nothing on the home screen is called $v") }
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
            "page-move" -> main { edit { it.movePage(side(), a.getInt("from"), a.getInt("to")) } }
            "page-hide" -> main { val n = a.getInt("page"); check(n in 0 until Home.layout.pages(side())) { "There is no page $n" }; check(!a.getBoolean("hide") || Home.layout.visiblePages(side()) != listOf(n)) { "One page always stays visible" }; edit { it.hidePage(side(), a.getInt("page"), a.getBoolean("hide")) } }
            "wallpaper-file" -> File(c.getExternalFilesDir(null), "wallpaper.in").let { f -> try { f.inputStream().use { Wallpaper.set(it) } } finally { f.delete() } }
            "wallpaper-reset" -> Wallpaper.reset()
            "settings-get" -> main { r.put("settings", JSONObject(Home.settingsJson())) }
            "settings-set" -> main { Home.change { it.set(s("name"), s("value")) }; r.put("settings", JSONObject(Home.settingsJson())) }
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
                c.startActivity(Intent(c, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); for (n in 1..30) if (!HomeActivity.visible) Thread.sleep(100)
                check(Find.start(sc)) { "It could not be opened" }
            }
            "app-info" -> main { check(Find.info(Home.apps.getValue(app()))) { "It could not be opened" } }
            "uninstall" -> main { val x = Home.apps.getValue(app()); check(Find.canUninstall(x)) { "${x.label} came with the tablet and cannot be uninstalled" }; c.startActivity(Find.uninstall(x)) }
            "open-setting" -> main { val v = s("name"); c.startActivity(Intent((Find.places.firstOrNull { it.name.equals(v, true) } ?: throw IllegalArgumentException("No setting called $v. Known: ${Find.places.joinToString { it.name }}")).action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "web" -> main { c.startActivity(Find.web(c, s("query")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "check-update" -> { val u = Updater.check(a.optBoolean("install")); check(!u.failed) { u.note }; r.put("note", u.note).put("waiting", u.waiting ?: JSONObject.NULL) }
            "update-url" -> { Updater.url = a.optString("url"); r.put("updateUrl", Updater.url) }
            "backup" -> main { r.put("backup", JSONObject().put("layout", JSONObject(LayoutFile.encode(Home.layout))).put("settings", JSONObject(Home.settingsJson()))) }
            "restore" -> {
                val b = a.getJSONObject("backup"); val l = LayoutFile.decode(b.getJSONObject("layout").toString()); val s = Home.settingsFrom(b.getJSONObject("settings").toString())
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
