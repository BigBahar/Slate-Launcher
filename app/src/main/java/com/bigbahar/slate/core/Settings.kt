package com.bigbahar.slate.core

import kotlinx.serialization.Serializable

enum class Look { DEFAULT, DARK, CLEAR, TINTED }
enum class Tone { AUTO, LIGHT, DARK }

@Serializable
data class Settings(
    val look: Look = Look.DEFAULT,
    val tone: Tone = Tone.AUTO,
    val tintHue: Float = 215f,
    val tintSaturation: Float = 0.6f,
    val largeIcons: Boolean = false,
    val dockRecents: Boolean = true,
    val dockLibrary: Boolean = true,
    val solidGlass: Boolean = false,
    /** The Dock can be pulled up inside other apps, once the accessibility permission is given. */
    val appDock: Boolean = true,
    /** Control Center opens from the top right corner, with the same permission. */
    val controlCenter: Boolean = true,
    @Serializable(ControlsText::class) val controls: List<Tile> = Controls.first,
    /** Slate's own time, date, Wi-Fi and battery on the home screen, in place of Android's status bar. Needs Control Center. */
    val statusBar: Boolean = true,
    /** Lets Slate use root for what Android keeps from apps, such as switching Wi-Fi. */
    val root: Boolean = false,
    /** Slate's clock, music and notifications over Android's lock screen. */
    val lockScreen: Boolean = false,
    /** What notifications say is shown there too, even when the tablet has a PIN. */
    val lockPreviews: Boolean = false,
    val newAppsHome: Boolean = true,
    val autoUpdate: Boolean = true,
    /** Numbers on icons for waiting notifications. */
    val badges: Boolean = true,
    val fahrenheit: Boolean = java.util.Locale.getDefault().country in setOf("US", "LR", "BS", "KY", "PW", "FM", "MH"),
    /** The place the weather widgets show. */
    val city: Place? = null,
    /** The first-run setup was finished. */
    val welcomed: Boolean = false,
) {
    /** Changes one setting by name, as the command line does. Throws with the allowed values when it cannot. */
    fun set(name: String, value: String): Settings {
        fun bool() = value.toBooleanStrictOrNull() ?: throw IllegalArgumentException("$name must be true or false")
        fun num(max: Float) = value.toFloatOrNull()?.takeIf { it in 0f..max } ?: throw IllegalArgumentException("$name must be 0 to $max")
        return when (name) {
            "look" -> copy(look = pick(name, value))
            "tone" -> copy(tone = pick(name, value))
            "tintHue" -> copy(tintHue = num(360f))
            "tintSaturation" -> copy(tintSaturation = num(1f))
            "largeIcons" -> copy(largeIcons = bool())
            "dockRecents" -> copy(dockRecents = bool())
            "dockLibrary" -> copy(dockLibrary = bool())
            "controlCenter" -> copy(controlCenter = bool())
            "controls" -> copy(controls = Controls.parse(value))
            "statusBar" -> copy(statusBar = bool())
            "root" -> copy(root = bool())
            "appDock" -> copy(appDock = bool())
            "solidGlass" -> copy(solidGlass = bool())
            "lockScreen" -> copy(lockScreen = bool())
            "lockPreviews" -> copy(lockPreviews = bool())
            "newAppsHome" -> copy(newAppsHome = bool())
            "welcomed" -> copy(welcomed = bool())
            "badges" -> copy(badges = bool())
            "fahrenheit" -> copy(fahrenheit = bool())
            "autoUpdate" -> copy(autoUpdate = bool())
            else -> throw IllegalArgumentException("Unknown setting $name")
        }
    }

    private inline fun <reified E : Enum<E>> pick(name: String, value: String): E = enumValues<E>().firstOrNull { it.name.equals(value, true) }
        ?: throw IllegalArgumentException("$name must be one of ${enumValues<E>().joinToString { it.name.lowercase() }}")
}
