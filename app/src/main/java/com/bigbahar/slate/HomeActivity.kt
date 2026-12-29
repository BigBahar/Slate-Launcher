package com.bigbahar.slate

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.bigbahar.slate.ui.HomeScreen
import com.bigbahar.slate.ui.SlateTheme

class HomeActivity : ComponentActivity() {
    /** Set by the screen; the Home gesture calls it. */
    var onHome: () -> Unit = {}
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
        if (i.hasCategory(Intent.CATEGORY_HOME)) onHome()
    }

    // A tablet that goes to sleep can pause Slate without stopping it.
    override fun onPause() { super.onPause(); if (!getSystemService(android.os.PowerManager::class.java).isInteractive) { away = true; slept = true } }
    override fun onStop() { super.onStop(); away = true; if (now === this) visible = false; SystemLayer.now?.sync(); Widgets.stop(); Live.stop(this) }
    override fun onDestroy() { super.onDestroy(); if (now === this) now = null }
    companion object {
        const val ASK = 41
        @Volatile var visible = false; private set
        var now: HomeActivity? = null; private set
    }

    private var checked = 0L
    override fun onResume() {
        super.onResume(); visible = true; now = this; SystemLayer.now?.sync(); Live.tick(); com.bigbahar.slate.ui.Motion.read(this)
        if (away) { away = false; val slept = slept.also { slept = false }; onBack(slept) }
        val now = System.currentTimeMillis()
        if (now - checked > 3600_000L) { checked = now; Thread { Updater.check(install = false) }.start() }
    }
}
