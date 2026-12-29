package com.bigbahar.slate

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bigbahar.slate.core.Knob
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlin.math.roundToInt

/** Runs commands as root (KernelSU, Magisk, APatch; temporary root too), only while the setting is on. Waits for `su`: never on the main thread. */
object Root {
    private const val OK = "slate-root-ok"
    fun su(script: String): Boolean = Home.settings.root && run(script)
    fun run(script: String): Boolean = try {
        val p = ProcessBuilder("su", "-c", "[ \"$(id -u)\" = 0 ] || exit 1\n{ $script\n} </dev/null >/dev/null 2>&1 && echo $OK").redirectErrorStream(true).start()
        p.outputStream.close()
        // Long enough to answer the root app's question.
        if (p.waitFor(30, TimeUnit.SECONDS)) p.inputStream.bufferedReader().readText().contains(OK) else { p.destroy(); false }
    } catch (e: Exception) { Log.i("Slate", "no root: ${e.message}"); false }

    /** Gives Slate the accessibility permission, next to the services that already have it. */
    fun allowLayer(): Boolean = SystemLayer.component.flattenToString().let { me ->
        val key = "enabled_accessibility_services"
        run("on=$(settings get secure $key)\ncase \":\$on:\" in *\":$me:\"*) ;; ::|:null:) settings put secure $key '$me' ;; *) settings put secure $key \"\$on:$me\" ;; esac\nsettings put secure accessibility_enabled 1")
    }
}

/** What the controls in Control Center show and do. */
object Quick {
    class Song(val title: String, val artist: String, val art: Bitmap?, val playing: Boolean, val app: String)
    data class Now(val on: Set<Knob> = emptySet(), val level: Map<Knob, Float> = emptyMap(), val song: Song? = null)
    /** How a press ended: done, or Android's own page was opened because Slate may not do it, and why. */
    class Outcome(val page: String? = null)

    var now by mutableStateOf(Now()); private set
    private val c get() = Home.app
    private val audio get() = c.getSystemService(AudioManager::class.java)
    private val notes get() = c.getSystemService(NotificationManager::class.java)
    private val cameras get() = c.getSystemService(CameraManager::class.java)
    private val flash by lazy { if (!c.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) null else runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull() }
    @Volatile private var torch = false
    private val torchWatch = object : CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, on: Boolean) { if (id == flash) torch = on } }

    fun available(k: Knob) = k != Knob.TORCH || flash != null
    val canWrite get() = Settings.System.canWrite(c)

    /** Watches while Control Center is open. */
    fun watch(on: Boolean) { if (flash != null) runCatching { if (on) cameras.registerTorchCallback(torchWatch, Home.ui) else cameras.unregisterTorchCallback(torchWatch) } }

    fun read(): Now {
        fun global(k: String) = Settings.Global.getInt(c.contentResolver, k, 0) == 1
        val on = buildSet {
            if (c.getSystemService(WifiManager::class.java).isWifiEnabled) add(Knob.WIFI)
            if (global(Settings.Global.BLUETOOTH_ON)) add(Knob.BLUETOOTH)
            if (global(Settings.Global.AIRPLANE_MODE_ON)) add(Knob.AIRPLANE)
            if (Settings.System.getInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0) add(Knob.ROTATION)
            if (notes.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) add(Knob.QUIET)
            if (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) add(Knob.DARK)
            if (torch) add(Knob.TORCH)
        }
        val s = AudioManager.STREAM_MUSIC
        // The eye sees steps in dark light better than in bright light, so the slider is not the plain number.
        val light = (Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f).pow(1 / 2.2f)
        // Android keeps whole steps. Where the finger let go counts, as long as it stands for the step Android has.
        fun kept(k: Knob, real: Float, step: (Float) -> Int) = now.level[k]?.takeIf { step(it) == step(real) } ?: real
        val loud = audio.getStreamMaxVolume(s)
        return Now(on, mapOf(Knob.BRIGHTNESS to kept(Knob.BRIGHTNESS, light) { (it.pow(2.2f) * 255).roundToInt().coerceIn(1, 255) }, Knob.VOLUME to kept(Knob.VOLUME, audio.getStreamVolume(s).toFloat() / loud) { (it * loud).roundToInt() }), player()?.let(::song)?.takeIf { it.playing || it.title.isNotBlank() })
    }
    fun refresh() { val n = runCatching { read() }.onFailure { Log.w("Slate", "controls not read", it) }.getOrNull() ?: return; Home.ui.post { now = n } }

    private fun player(): MediaController? = if (!Badges.allowed) null else runCatching { c.getSystemService(MediaSessionManager::class.java).getActiveSessions(Badges.component) }.getOrNull()
        ?.let { l -> l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull { it.metadata != null } }
    private fun song(p: MediaController): Song? = p.metadata?.let { m ->
        Song(m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "", m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "", m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART), p.playbackState?.state == PlaybackState.STATE_PLAYING, p.packageName)
    }

    /** Turns [k] on or off, or does what it stands for. Can wait for root: not on the main thread. */
    fun press(k: Knob, on: Boolean = k !in read().on): Outcome {
        fun open(why: String?, vararg i: Intent): Outcome { for (x in i) if (runCatching { c.startActivity(x.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return Outcome(why ?: ""); throw IllegalStateException("Nothing on this tablet can open that") }
        fun rootOr(cmd: String, vararg page: Intent) = if (Root.su(cmd)) Outcome() else open("${k.title} can be switched directly only with root, so Android’s page was opened", *page)
        fun global(a: Int): Outcome { val l = checkNotNull(SystemLayer.now) { "Slate may not do that yet: allow it in Accessibility" }; Home.ui.post { l.close() }; Thread.sleep(450); check(l.performGlobalAction(a)) { "Android did not do it" }; return Outcome() }
        val way = if (on) "enable" else "disable"
        return when (k) {
            Knob.WIFI -> rootOr("svc wifi $way", Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS))
            Knob.BLUETOOTH -> rootOr("svc bluetooth $way", Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            Knob.AIRPLANE -> rootOr("cmd connectivity airplane-mode $way", Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
            Knob.DARK -> rootOr("cmd uimode night ${if (on) "yes" else "no"}", Intent("android.settings.DARK_THEME_SETTINGS"), Intent(Settings.ACTION_DISPLAY_SETTINGS))
            Knob.ROTATION -> if (!canWrite) open(WRITE, writePage()) else {
                // Locked the way it is held now, not the way it was locked last time.
                if (on) c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.let { Settings.System.putInt(c.contentResolver, Settings.System.USER_ROTATION, it.rotation) }
                Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 0 else 1); Outcome()
            }
            Knob.QUIET -> if (!notes.isNotificationPolicyAccessGranted) open("Slate needs Do not disturb access for that, so its page was opened", Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) else {
                notes.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL); Thread.sleep(150)
                // Something else, such as a schedule, can be keeping it on. Slate can end only its own.
                if (!on && Knob.QUIET in read().on) open("Another rule keeps Do not disturb on, so its page was opened", Intent("android.settings.ZEN_MODE_SETTINGS")) else Outcome()
            }
            Knob.TORCH -> { cameras.setTorchMode(checkNotNull(flash) { "This tablet has no torch" }, on); torch = on; Outcome() }
            Knob.SCREENSHOT -> global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            Knob.LOCK -> global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            Knob.TIMER -> open(null, Intent(AlarmClock.ACTION_SHOW_TIMERS), Intent(AlarmClock.ACTION_SHOW_ALARMS))
            Knob.CAMERA -> open(null, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            Knob.SETTINGS -> open(null, Intent(Settings.ACTION_SETTINGS))
            Knob.CONNECT -> open(null, Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            Knob.MEDIA -> { play(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); Outcome() }
            Knob.BRIGHTNESS, Knob.VOLUME -> throw IllegalArgumentException("${k.title} takes a number from 0 to 100")
        }.also { refresh() }
    }

    /** Works without any permission: the key goes to whatever played last. */
    fun play(key: Int) { for (a in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) audio.dispatchMediaKeyEvent(KeyEvent(a, key)) }

    /** False when Slate may not change it yet. */
    fun level(k: Knob, v: Float): Boolean {
        val f = v.coerceIn(0f, 1f)
        if (k == Knob.VOLUME) audio.setStreamVolume(AudioManager.STREAM_MUSIC, (f * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
        else { if (!canWrite) return false; Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (f.pow(2.2f) * 255).roundToInt().coerceIn(1, 255)) }
        Home.ui.post { now = now.copy(level = now.level + (k to f)) }
        return true
    }

    const val WRITE = "Slate needs permission to change system settings for that, so its page was opened"
    fun writePage() = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android's page for [k], as holding it opens. False when there is none. */
    fun more(k: Knob): Boolean {
        val a = when (k) {
            Knob.CONNECT -> Settings.ACTION_WIRELESS_SETTINGS; Knob.WIFI -> Settings.ACTION_WIFI_SETTINGS; Knob.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS; Knob.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            Knob.BRIGHTNESS, Knob.DARK, Knob.ROTATION -> Settings.ACTION_DISPLAY_SETTINGS; Knob.VOLUME -> Settings.ACTION_SOUND_SETTINGS; Knob.QUIET -> "android.settings.ZEN_MODE_SETTINGS"
            Knob.MEDIA -> return player()?.let { c.packageManager.getLaunchIntentForPackage(it.packageName) }?.let { runCatching { c.startActivity(it) }.isSuccess } ?: false
            else -> return false
        }
        return runCatching { c.startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}
