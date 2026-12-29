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
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.Composable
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
import com.bigbahar.slate.ui.ControlCenter
import com.bigbahar.slate.ui.DockOverApps
import com.bigbahar.slate.ui.Pull
import com.bigbahar.slate.ui.SlateTheme

/** What Slate shows on top of other apps. It uses the accessibility permission only to be allowed to draw there. */
class SystemLayer : AccessibilityService() {
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var strip: View? = null
    private var corner: View? = null
    private var shade: View? = null
    private var pane: Pane? = null
    /** Android can take its token back from a service that keeps running. The windows that are up still hold a good one. */
    private var token: IBinder? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) { close(); LockActivity.show(c) }
            // Without a PIN Android says this each time the screen goes on, also when nobody has opened anything. The cover then stays until it is swiped away.
            if (i.action == Intent.ACTION_USER_PRESENT && getSystemService(KeyguardManager::class.java).isDeviceSecure) LockActivity.now?.leave()
            sync()
        }
    }

    override fun onServiceConnected() {
        if (now === this) { close(); dropStrips(); runCatching { unregisterReceiver(screen) } }
        now = this; token = null
        registerReceiver(screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) })
        sync()
    }
    /** Another window came up. Only that fact is used, never what is in it: it is the one sign that another app has become the home app. */
    override fun onAccessibilityEvent(e: AccessibilityEvent?) { if ((strip != null || corner != null || shade != null) && !isHome(this)) sync() }
    override fun onInterrupt() {}
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); dropStrips(); sync() } // the turned screen has other edges
    override fun onDestroy() {
        if (now === this) { now = null; runCatching { unregisterReceiver(screen) } }
        close(); dropStrips()
        super.onDestroy()
    }

    /** Never on the lock screen (which can come up some time after the screen went off), and only while Slate is the home app: another home app, such as Kiosk, may be keeping apps out of reach. */
    private val allowed get() = getSystemService(android.os.PowerManager::class.java).isInteractive && isHome(this) && !LockActivity.visible && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val dockAllowed get() = allowed && Home.settings.appDock && !HomeActivity.visible
    private val centerAllowed get() = allowed && Home.settings.controlCenter

    /** Puts the strips that feel the swipes in place, or takes them away. */
    fun sync() {
        val dock = dockAllowed; val center = centerAllowed
        if (pane?.let { if (it.pull == null) !dock else !center } == true) close()
        if (dock && strip == null) strip = strip().takeIf { add(it, params(dp(360), dp(14), LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = androidsOwn() }) }
        else if (!dock) { strip = gone(strip) }
        if (center && corner == null) corner = corner().takeIf { add(it, params(dp(150), maxOf(dp(24), statusBar()), LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.TOP or Gravity.RIGHT; title = "Slate corner" }) }
        else if (!center) { corner = gone(corner) }
        // Android's status bar is hidden on the home screen, and would need a second swipe to open the notifications.
        val top = allowed && Home.settings.statusBar && HomeActivity.visible; val wide = windows.currentWindowMetrics.bounds.width() - if (center) dp(150) else 0
        if (shade?.let { it.layoutParams?.width != wide } == true) shade = gone(shade)
        if (top && shade == null) shade = shade().takeIf { add(it, params(wide, maxOf(dp(24), statusBar()), LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.TOP or Gravity.LEFT; title = "Slate top" }) }
        else if (!top) { shade = gone(shade) }
    }

    fun showDock(): Boolean {
        sync() // the home app can have changed since the strip was put there
        if (!dockAllowed) return false
        if (pane?.pull != null) close()
        if (pane == null) pane = Pane(this, null) { DockOverApps(::close) }.takeIf { p -> add(p.view, full()).also { if (!it) p.end() } }
        return pane != null
    }

    /** [follow]: a finger is pulling it down, and will say where it goes. */
    fun showCenter(follow: Boolean = false): Boolean {
        sync()
        if (!centerAllowed) return false
        if (pane != null && pane?.pull == null) close()
        if (pane == null) {
            val soft = windows.isCrossWindowBlurEnabled && !Home.settings.solidGlass; val pull = Pull(!follow).apply { if (follow) finger = 0f }; val p = full()
            if (soft) p.flags = p.flags or LayoutParams.FLAG_BLUR_BEHIND
            pane = Pane(this, pull) { ControlCenter(pull, soft, { k -> if (soft) pane?.let { p.blurBehindRadius = (dp(34) * k).toInt(); runCatching { windows.updateViewLayout(it.view, p) } } }, ::close) }.takeIf { n -> add(n.view, p).also { if (!it) n.end() } }
        } else if (!follow) pane?.pull?.let { it.finger = null; it.open = true }
        return pane != null
    }
    /** Puts Control Center or the Dock away as the person would. False when there was none. */
    fun leave(): Boolean { val p = pane ?: return false; if (p.pull == null || p.pull.finger != null) close() else { p.pull.speed = 0f; p.pull.open = false }; return true }
    fun close() { val p = pane ?: return; pane = null; runCatching { windows.removeViewImmediate(p.view) }; p.end() }
    val dockOpen get() = pane?.let { it.pull == null } == true
    val centerOpen get() = pane?.pull?.open == true

    private fun add(v: View, p: LayoutParams) = try { p.token = token; windows.addView(v, p); token = p.token; true } catch (e: WindowManager.BadTokenException) { token = null; false }
    private fun full() = params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.FLAG_LAYOUT_NO_LIMITS)
    private fun statusBar() = windows.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
    private fun dropStrips() { strip = gone(strip); corner = gone(corner); shade = gone(shade) }
    /** Android may have taken the window away already. */
    private fun gone(v: View?): View? { if (v != null) runCatching { windows.removeView(v) }; return null }
    /** Nothing tells Slate that another app became the home app, so the first touch finds out and later ones reach what is below. */
    private fun stillAllowed(v: View, e: MotionEvent, ok: () -> Boolean): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { mine = ok(); if (!mine) v.post { sync() } }
        return mine
    }
    private var mine = true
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
        setOnTouchListener { v, e ->
            if (stillAllowed(v, e) { dockAllowed }) when (e.actionMasked) { MotionEvent.ACTION_DOWN -> from = e.rawY; else -> if (from - e.rawY > dp(if (e.actionMasked == MotionEvent.ACTION_CANCEL) 8 else 20)) { from = -1e6f; showDock() } }
            true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun shade() = View(this).apply {
        var from = 0f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnTouchListener { v, e ->
            if (stillAllowed(v, e) { allowed }) when (e.actionMasked) { MotionEvent.ACTION_DOWN -> from = e.rawY; else -> if (e.rawY - from > dp(8)) { from = 1e6f; performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) } }
            true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun corner() = View(this).apply {
        var from = 0f; var on = false; var speed = VelocityTracker.obtain(); val reach = dp(260).toFloat(); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnTouchListener { v, e ->
            speed.addMovement(e)
            if (stillAllowed(v, e) { centerAllowed }) when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { from = e.rawY; on = false; speed.clear(); speed.addMovement(e) }
                MotionEvent.ACTION_MOVE -> { if (!on && e.rawY - from > dp(8)) { on = !centerOpen && showCenter(true) }; if (on) pane?.pull?.finger = ((e.rawY - from) / reach).coerceAtLeast(0f) }
                // Android's own gestures take a fast swipe away from every window. It was on its way down, so it still counts.
                MotionEvent.ACTION_CANCEL -> { if (on) pane?.pull?.letGo(2f) else if (e.rawY - from > dp(4)) showCenter(); on = false }
                MotionEvent.ACTION_UP -> if (on) {
                    speed.computeCurrentVelocity(1000)
                    // When the tablet stutters too few touches arrive to measure the speed, so the whole swipe tells it.
                    val fast = speed.yVelocity.takeIf { it != 0f } ?: ((e.rawY - from) * 1000 / (e.eventTime - e.downTime).coerceAtLeast(1))
                    pane?.pull?.let { it.finger = ((e.rawY - from) / reach).coerceAtLeast(0f); it.letGo(fast / reach) }; on = false
                } else if (e.rawY - from > dp(40)) showCenter() // a stutter can swallow every touch between the first and the last
            }
            true
        }
    }

    /** A Compose screen in a window of its own, which has no activity to lend it a lifecycle. */
    private class Pane(s: SystemLayer, val pull: Pull?, content: @Composable () -> Unit) : SavedStateRegistryOwner {
        private val life = LifecycleRegistry(this); private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = life
        override val savedStateRegistry get() = saved.savedStateRegistry
        val view = ComposeView(s)
        init {
            saved.performRestore(null); life.currentState = Lifecycle.State.RESUMED
            view.setViewTreeLifecycleOwner(this); view.setViewTreeSavedStateRegistryOwner(this)
            view.setContent { SlateTheme(content) }
        }
        fun end() { life.currentState = Lifecycle.State.DESTROYED }
    }

    companion object {
        var now by mutableStateOf<SystemLayer?>(null); private set
        val component get() = ComponentName(Home.app, SystemLayer::class.java)
    }
}
