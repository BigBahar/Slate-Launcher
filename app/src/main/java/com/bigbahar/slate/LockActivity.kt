package com.bigbahar.slate

import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bigbahar.slate.ui.LockScreen
import com.bigbahar.slate.ui.Motion
import com.bigbahar.slate.ui.SlateTheme

/** The Slate icon among the apps. Opens the home screen with Slate Settings. */
class OpenActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        HomeActivity.next = "settings"
        // Asked for as the home app where it is one, so that Android brings back the home screen that is there and does not make a second.
        startActivity((if (isHome(this)) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME) else Intent(this, HomeActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

/** Slate's cover over Android's lock screen. It unlocks nothing: Android itself asks for the PIN or fingerprint underneath. */
class LockActivity : ComponentActivity() {
    /** Brings the cover back into place. The screen sets it. */
    var onStay: () -> Unit = {}
    /** The PIN page is up: a second request would end the first. */
    private var asking = false
    /** Open: the cover fades out, and then ends. What it covered can be seen by now. */
    var away by mutableStateOf(false); private set

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); now = this
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        onBackPressedDispatcher.addCallback(this) {} // Back does not leave a lock screen
        if (Wallpaper.now == null) Thread { Wallpaper.load() }.start() // the home screen may not have been opened yet
        setContent { SlateTheme { LockScreen(this) } }
    }

    override fun onStart() {
        super.onStart()
        if (!wanted(this)) return leave()
        WindowCompat.getInsetsController(window, window.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        visible = true; asking = false; away = false; through(false); Motion.read(this); Live.start(this); Badges.now?.count(); onStay(); SystemLayer.now?.sync()
    }
    /** By now it is settled whether Android is locked. If not, what is underneath gets ready to be seen before a finger moves the cover. */
    override fun onResume() { super.onResume(); if (visible) through(!getSystemService(KeyguardManager::class.java).isKeyguardLocked) }
    override fun onStop() { super.onStop(); if (visible) { visible = false; Live.stop(this); SystemLayer.now?.sync() } }
    override fun onDestroy() { super.onDestroy(); if (now === this) now = null }

    /** Whether what is under the cover shows where the cover has moved away. Only while Android itself is unlocked. */
    fun through(on: Boolean) { setTranslucent(on); window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if (on) 0 else android.graphics.Color.BLACK)) }

    fun leave() { if (visible) { through(!getSystemService(KeyguardManager::class.java).isKeyguardLocked); away = true } else end() }
    /** Without Android's own movement, which would bring a second picture of the cover. */
    fun end() {
        finish()
        if (android.os.Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0) else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    /** Android asks for the PIN if there is one. [then] runs only once the tablet is really unlocked. */
    fun open(then: () -> Unit) {
        val k = getSystemService(KeyguardManager::class.java)
        if (asking) return
        if (!k.isKeyguardLocked) { leave(); return then() }
        asking = true
        k.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { asking = false; leave(); then() }
            override fun onDismissCancelled() { asking = false; onStay() }
            override fun onDismissError() { asking = false; onStay() }
        })
    }

    companion object {
        var now: LockActivity? = null; private set
        var visible by mutableStateOf(false); private set

        /** Not while another home app, a pinned app or a call is in charge of the screen. */
        fun wanted(c: Context) = Home.settings.lockScreen && SystemLayer.now != null && isHome(c) &&
            c.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE && c.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL
        fun show(c: Context): Boolean = wanted(c) && runCatching { c.startActivity(Intent(c, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }.isSuccess
    }
}
