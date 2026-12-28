package com.bigbahar.slate

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bigbahar.slate.ui.DockOverApps
import com.bigbahar.slate.ui.SlateTheme

/** What Slate shows on top of other apps. It uses the accessibility permission only to be allowed to draw there. */
class SystemLayer : AccessibilityService() {
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var strip: View? = null
    private var pane: Pane? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_OFF) close(); sync() }
    }

    override fun onServiceConnected() {
        now = this
        registerReceiver(screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) })
        sync()
    }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); dropStrip(); sync() } // the turned screen has other edges
    override fun onDestroy() {
        if (now === this) { now = null; runCatching { unregisterReceiver(screen) } }
        close(); dropStrip()
        super.onDestroy()
    }

    /** Never on the lock screen, and only while Slate is the home app: another home app, such as Kiosk, may be keeping apps out of reach. */
    private val allowed get() = Home.settings.appDock && isHome(this) && !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Puts the strip that feels the swipe in place, or takes it away. */
    fun sync() {
        val want = allowed && !HomeActivity.visible
        if (!want) close()
        if (want && strip == null) strip = strip().also { windows.addView(it, params(dp(360), dp(14), LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = androidsOwn() }) }
        else if (!want) dropStrip()
    }

    fun show(): Boolean {
        sync() // the home app can have changed since the strip was put there
        if (!allowed || HomeActivity.visible) return false
        if (pane == null) pane = Pane(this).also { windows.addView(it.view, params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, 0).apply { flags = flags or LayoutParams.FLAG_LAYOUT_NO_LIMITS }) }
        return true
    }
    fun close() { pane?.let { windows.removeViewImmediate(it.view); it.end() }; pane = null }
    val open get() = pane != null

    private fun dropStrip() { strip?.let { windows.removeView(it) }; strip = null }
    /** The height at the bottom edge where swipes belong to Android. */
    private fun androidsOwn() = windows.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.mandatorySystemGestures()).bottom
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun params(w: Int, h: Int, flags: Int) = LayoutParams(w, h, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags or LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; title = "Slate Dock"
        fitInsetsTypes = 0
    }

    @SuppressLint("ClickableViewAccessibility") // TalkBack reaches the Dock through the home screen
    private fun strip() = View(this).apply {
        var from = 0f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnTouchListener { _, e ->
            when (e.actionMasked) { MotionEvent.ACTION_DOWN -> from = e.rawY; MotionEvent.ACTION_MOVE -> if (from - e.rawY > dp(20)) { from = -1e6f; show() } }
            true
        }
    }

    /** A Compose screen in a window of its own, which has no activity to lend it a lifecycle. */
    private class Pane(s: SystemLayer) : SavedStateRegistryOwner {
        private val life = LifecycleRegistry(this); private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = life
        override val savedStateRegistry get() = saved.savedStateRegistry
        val view = ComposeView(s)
        init {
            saved.performRestore(null); life.currentState = Lifecycle.State.RESUMED
            view.setViewTreeLifecycleOwner(this); view.setViewTreeSavedStateRegistryOwner(this)
            view.setContent { SlateTheme { DockOverApps(s::close) } }
        }
        fun end() { life.currentState = Lifecycle.State.DESTROYED }
    }

    companion object {
        var now by mutableStateOf<SystemLayer?>(null); private set
        val component get() = ComponentName(Home.app, SystemLayer::class.java)
    }
}
