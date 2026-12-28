package com.bigbahar.slate

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import com.bigbahar.slate.core.Search

/** What search finds besides apps. The screen and the command line both use this. */
object Find {
    class Place(val name: String, val action: String)

    val places = listOf(
        Place("Wi-Fi", Settings.ACTION_WIFI_SETTINGS), Place("Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS), Place("Display and brightness", Settings.ACTION_DISPLAY_SETTINGS),
        Place("Sound", Settings.ACTION_SOUND_SETTINGS), Place("Battery", Intent.ACTION_POWER_USAGE_SUMMARY), Place("Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        Place("Notifications", "android.settings.NOTIFICATION_SETTINGS"), Place("Apps", Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS), Place("Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS),
        Place("Language", Settings.ACTION_LOCALE_SETTINGS), Place("Date and time", Settings.ACTION_DATE_SETTINGS), Place("Keyboard", Settings.ACTION_INPUT_METHOD_SETTINGS),
        Place("Flight mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS), Place("Security", Settings.ACTION_SECURITY_SETTINGS), Place("Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS),
        Place("Software and device", Settings.ACTION_DEVICE_INFO_SETTINGS),
    )

    private fun <T> best(q: String, all: List<T>, name: (T) -> String) = all.mapNotNull { x -> Search.rank(q, name(x))?.let { it to x } }.sortedBy { it.first }.take(4).map { it.second }

    fun settings(q: String) = best(q, places) { it.name }

    fun contacts(c: Context, q: String): List<Pair<String, Uri>> = runCatching {
        c.contentResolver.query(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q)), arrayOf("_id", "lookup", "display_name"), null, null, null)?.use { x ->
            generateSequence { if (x.moveToNext()) (x.getString(2) ?: "") to ContactsContract.Contacts.getLookupUri(x.getLong(0), x.getString(1)) else null }.take(4).toList()
        }
    }.getOrNull().orEmpty()

    private val launcher get() = Home.app.getSystemService(LauncherApps::class.java)
    fun name(s: ShortcutInfo) = (s.shortLabel ?: s.longLabel ?: "").toString()

    /** Slow. Only the default home app may read these. Without an app: the shortcuts of every app. */
    fun shortcuts(a: AppInfo? = null): List<ShortcutInfo> {
        if (!launcher.hasShortcutHostPermission()) return emptyList()
        val q = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        if (a != null) q.setPackage(a.meta.pkg).setActivity(a.info.componentName)
        return runCatching { launcher.getShortcuts(q, a?.info?.user ?: android.os.Process.myUserHandle()).orEmpty().filter { it.isEnabled && name(it).isNotBlank() }.sortedBy { it.rank } }.getOrDefault(emptyList())
    }

    fun shortcuts(q: String, all: List<ShortcutInfo>) = best(q, all, ::name)

    fun start(s: ShortcutInfo): Boolean = runCatching { launcher.startShortcut(s, null, null) }.isSuccess

    fun web(c: Context, q: String): Intent = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q).takeIf { it.resolveActivity(c.packageManager) != null }
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))

    fun info(a: AppInfo) = runCatching { launcher.startAppDetailsActivity(a.info.componentName, a.info.user, null, null) }.isSuccess

    /** Android shows its own question before anything is removed. */
    fun uninstall(a: AppInfo): Intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.meta.pkg, null)).putExtra(Intent.EXTRA_USER, a.info.user).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun canUninstall(a: AppInfo) = a.info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
}
