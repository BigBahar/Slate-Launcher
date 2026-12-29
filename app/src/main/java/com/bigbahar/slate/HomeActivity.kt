package com.bigbahar.slate

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bigbahar.slate.ui.HomeScreen
import com.bigbahar.slate.ui.SlateTheme

class HomeActivity : ComponentActivity() {
    /** Set by the screen; the Home gesture calls it. */
    var onHome: (from: Boolean) -> Unit = {}
    /** Where the icon of an app is on screen now. */
    var placeOf: (String) -> android.graphics.RectF? = { null }
    var onReceived: () -> Unit = {}
    /** Slate is on screen again after another app, or after the tablet slept. */
    var onBack: (slept: Boolean) -> Unit = {}
    private var away = false; private var slept = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // The wallpaper is Slate's own, so the status bar text is always light on it.
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        Home.language(resources.configuration.locales.toLanguageTags())
        setContent { SlateTheme { HomeScreen(this) } }
    }

    /** What to do with the answer of the widget page that was opened last. */
    var answer: ((Boolean) -> Unit)? = null
    /** Shows a part of the screen by name; `slatectl go` uses it. */
    var go: (String) -> Unit = {}

    @Deprecated("Android's widget pages have no newer way to answer")
    override fun onActivityResult(ask: Int, result: Int, data: Intent?) {
        super.onActivityResult(ask, result, data)
        if (ask == ASK) answer.also { answer = null }?.invoke(result == RESULT_OK)
    }

    override fun onStart() { super.onStart(); Widgets.start(); Live.start(this) }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (!i.hasCategory(Intent.CATEGORY_HOME)) return
        // Over the home screen, Home first puts away what Slate shows on top of it.
        val shown = SystemLayer.now?.leave() == true
        if (!visible) { onHome(true); receive(i) } else if (!shown) onHome(false)
    }

    /**
     * The Home swipe tells a home app which window is closing and asks where its icon is; Android then shrinks the window into it.
     * The names are those of AOSP's launcher (GestureNavContract); Android has no public class for them.
     */
    private fun receive(i: Intent) = runCatching {
        val x = i.getBundleExtra("gesture_nav_contract_v1") ?: return@runCatching
        val c = x.getParcelable(Intent.EXTRA_COMPONENT_NAME, android.content.ComponentName::class.java) ?: return@runCatching
        val u = x.getParcelable(Intent.EXTRA_USER, android.os.UserHandle::class.java) ?: return@runCatching
        val back = x.getParcelable("android.intent.extra.REMOTE_CALLBACK", android.os.Message::class.java)?.takeIf { it.replyTo != null } ?: return@runCatching
        val key = Home.keyOf(c, u).takeIf { it in Home.apps } ?: Home.apps.values.firstOrNull { it.meta.pkg == c.packageName && it.info.user == u }?.key ?: return@runCatching
        val to = placeOf(key) ?: return@runCatching
        back.replyTo.send(android.os.Message.obtain().apply { copyFrom(back); data = Bundle().apply { putParcelable("gesture_nav_contract_icon_position", to) } })
        onReceived()
    }.onFailure { android.util.Log.w("Slate", "closing window not received", it) }

    // A tablet that goes to sleep can pause Slate without stopping it.
    override fun onPause() { super.onPause(); if (!getSystemService(android.os.PowerManager::class.java).isInteractive) { away = true; slept = true } }
    override fun onStop() { super.onStop(); away = true; if (now === this) visible = false; SystemLayer.now?.sync(); Widgets.stop(); Live.stop(this) }
    override fun onDestroy() { super.onDestroy(); if (now === this) now = null }
    companion object {
        const val ASK = 41
        @Volatile var visible = false; private set
        var now: HomeActivity? = null; private set
        /** What to show once the home screen is in front, for [go]. */
        var next by mutableStateOf<String?>(null)
    }

    private var checked = 0L
    override fun onResume() {
        super.onResume(); visible = true; now = this; SystemLayer.now?.sync(); Live.tick(); com.bigbahar.slate.ui.Motion.read(this)
        if (away) { away = false; val slept = slept.also { slept = false }; onBack(slept) }
        val now = System.currentTimeMillis()
        if (now - checked > 3600_000L) { checked = now; Thread { Updater.check(install = false) }.start() }
    }
}
