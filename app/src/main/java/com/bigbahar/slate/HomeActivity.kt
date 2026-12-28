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

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // The wallpaper is Slate's own, so the status bar text is always light on it.
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        Home.language(resources.configuration.locales.toLanguageTags())
        setContent { SlateTheme { HomeScreen(this) } }
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.hasCategory(Intent.CATEGORY_HOME)) onHome()
    }

    override fun onStop() { super.onStop(); visible = false }
    companion object { @Volatile var visible = false; private set }

    private var checked = 0L
    override fun onResume() {
        super.onResume(); visible = true; com.bigbahar.slate.ui.Motion.read(this)
        val now = System.currentTimeMillis()
        if (now - checked > 3600_000L) { checked = now; Thread { Updater.check(install = false) }.start() }
    }
}
