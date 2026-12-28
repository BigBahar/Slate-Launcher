package com.bigbahar.slate

import android.app.PendingIntent
import android.app.job.*
import android.content.*
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Finds and installs Slate's own updates. Android refuses any APK that is not signed with the same key. */
object Updater {
    data class State(val note: String = "Not checked yet", val waiting: String? = null, val busy: Boolean = false, val at: Long = 0, val failed: Boolean = false)
    class Manifest(val code: Long, val name: String, val apk: URL, val sha256: String)

    const val STANDARD_URL = "https://github.com/BigBahar/Slate-Launcher/releases/latest/download/update.json"
    var state by mutableStateOf(State()); private set
    private val prefs get() = Home.app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    /** Only the command line changes this, to test an update before it is published. */
    var url: String
        get() = prefs.getString("url", null) ?: STANDARD_URL
        set(v) = prefs.edit().putString("url", v.ifBlank { null }).apply()

    private val me get() = Home.app.packageManager.getPackageInfo(Home.app.packageName, 0)
    val installedName get() = me.versionName ?: "?"
    val installedCode get() = me.longVersionCode

    fun parse(text: String, from: URL): Manifest {
        val m = JSONObject(text); val sum = m.optString("sha256").lowercase()
        require(Regex("[0-9a-f]{64}").matches(sum)) { "the update has no checksum" }
        return Manifest(m.getLong("versionCode"), m.getString("versionName"), URL(from, m.getString("apk")), sum)
    }

    /** Uses the network: call off the main thread. */
    @Synchronized fun check(install: Boolean): State {
        set(state.copy(busy = true, failed = false, note = "Checking…"))
        return set(try {
            val from = URL(url); val m = parse(open(from) { it.readBytes().toString(Charsets.UTF_8) }, from)
            val now = System.currentTimeMillis()
            when {
                m.code <= installedCode -> State("Slate is up to date", null, false, now)
                !install -> State("Version ${m.name} is ready to install", m.name, false, now)
                else -> install(m).let { State(it, m.name, it.startsWith("Installing"), now, failed = !it.startsWith("Installing")) }
            }
        } catch (e: Exception) {
            State(if (e is java.io.IOException) "Could not reach the update server" else "Update check failed: ${e.message}", state.waiting, false, state.at, failed = true)
        })
    }

    internal fun set(s: State): State { Home.ui.post { state = s }; return s }

    private fun <T> open(u: URL, f: (java.io.InputStream) -> T): T {
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use(f)
        } finally { c.disconnect() }
    }

    private fun install(m: Manifest): String {
        val app = Home.app
        if (!app.packageManager.canRequestPackageInstalls()) {
            app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Allow Slate to install updates, then tap Install again"
        }
        val apk = File(app.cacheDir, "update.apk"); val sum = MessageDigest.getInstance("SHA-256")
        try {
            open(m.apk) { i -> apk.outputStream().use { o -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; sum.update(b, 0, n); o.write(b, 0, n) } } }
            if (sum.digest().joinToString("") { "%02x".format(it) } != m.sha256) return "The update was damaged on the way. Try again"
            val pi = app.packageManager.packageInstaller
            pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(app.packageName); setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            })
            if (HomeActivity.visible) {
                // Android restarts a home app that is replaced while it shows, and can end up with a window that takes no touches.
                app.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Thread.sleep(1200)
            }
            pi.openSession(id).use { s ->
                s.openWrite("slate.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                s.commit(PendingIntent.getBroadcast(app, id, Intent(app, InstallResult::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
            return "Installing version ${m.name}…"
        } finally { apk.delete() }
    }

    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (js.getPendingJob(77) == null) js.schedule(JobInfo.Builder(77, ComponentName(c, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * 3600_000L).setPersisted(true).build())
    }
}

class UpdateJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        Thread {
            // Installing restarts the home screen, so it waits until nobody is looking at it.
            val away = !getSystemService(PowerManager::class.java).isInteractive
            Updater.check(install = Home.settings.autoUpdate && away && packageManager.canRequestPackageInstalls())
            jobFinished(p, false)
        }.start()
        return true
    }
    override fun onStopJob(p: JobParameters) = false
}

class InstallResult : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                Updater.set(Updater.state.copy(note = "Waiting for your OK to install", busy = false))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.set(Updater.State("Updated"))
            else -> Updater.set(Updater.state.copy(busy = false, note = "Update failed: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown"}"))
        }
    }
}
