package com.sysadmindoc.alarmclock.service

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DeviceProductInfo
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display

/**
 * Which of a flip phone's two screens the ringing screen belongs on.
 *
 * A phone that swaps one display between its screens, as book-style foldables
 * do, lists a single display and is left alone.
 */
internal object CoverDisplays {
    /** A hinge reads 0 closed and 180 flat. The gap keeps a half-open phone from switching back and forth. */
    const val CLOSED_MAX_DEGREES = 30f
    const val OPEN_MIN_DEGREES = 60f

    /** [builtIn] is null when the phone doesn't say how the display is connected. */
    data class Screen(val id: Int, val state: Int, val flags: Int, val builtIn: Boolean?)

    /**
     * The one built-in screen besides the main one. Null with none, and with
     * several, where there's no telling which one faces out.
     */
    fun cover(screens: List<Screen>): Screen? =
        screens.filter { it.id != Display.DEFAULT_DISPLAY && it.isPartOfThePhone() }.singleOrNull()

    /**
     * The display to move the ringing screen to, or null to leave it alone.
     * Without a hinge [angle], the phone counts as closed while only its cover
     * display is lit, and as open again once the main one is.
     */
    fun target(screens: List<Screen>, angle: Float?, onCover: Boolean): Int? {
        val main = screens.firstOrNull { it.id == Display.DEFAULT_DISPLAY } ?: return null
        val mainOn = main.state == Display.STATE_ON
        if (onCover) {
            val opened = angle?.let { it >= OPEN_MIN_DEGREES } ?: mainOn
            return Display.DEFAULT_DISPLAY.takeIf { opened }
        }
        val cover = cover(screens) ?: return null
        val coverLit = cover.state != Display.STATE_OFF && cover.state != Display.STATE_UNKNOWN
        val closed = angle?.let { it <= CLOSED_MAX_DEGREES } ?: coverLit
        return cover.id.takeIf { closed && !mainOn }
    }

    /** Whether this phone shows the app a cover display at all. */
    fun hasCover(context: Context): Boolean = runCatching { cover(screens(context)) != null }.getOrDefault(false)

    fun screens(context: Context): List<Screen> =
        context.getSystemService(DisplayManager::class.java)?.displays.orEmpty().map { display ->
            Screen(display.displayId, display.state, display.flags, isBuiltIn(display))
        }

    private fun isBuiltIn(display: Display): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return when (display.deviceProductInfo?.connectionToSinkType) {
            null, DeviceProductInfo.CONNECTION_TO_SINK_UNKNOWN -> null
            DeviceProductInfo.CONNECTION_TO_SINK_BUILT_IN -> true
            else -> false
        }
    }

    /**
     * Android marks HDMI, USB-C and cast screens as made for presentations,
     * and an app's own virtual display is never a secure one.
     */
    private fun Screen.isPartOfThePhone(): Boolean =
        flags and Display.FLAG_PRIVATE == 0 &&
            flags and Display.FLAG_SECURE != 0 &&
            (builtIn ?: (flags and Display.FLAG_PRESENTATION == 0))
}

/**
 * Opens the ringing screen on the cover display of a closed flip phone, where
 * some phones only show a notification, and brings it back to the main display
 * when the phone is opened while it still rings.
 *
 * Opening a screen there from the background takes "Display over other apps".
 * Without it, or on a phone with one display, nothing changes.
 */
internal class CoverDisplayLauncher(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())

    /** Only touched on the main thread, through [handler]. */
    private var following: Following? = null

    /**
     * Follows the ring that [screen] shows. [onMoved] gets each move to a
     * display, with the reason when it failed.
     */
    fun start(screen: Intent, onMoved: (displayId: Int, failure: Exception?) -> Unit) {
        if (!canOpenOnCover()) return
        handler.post {
            following?.end()
            following = Following(screen, onMoved).apply { begin() }
        }
    }

    /** The ring ended, or another alarm took over. */
    fun stop() {
        handler.post {
            following?.end()
            following = null
        }
    }

    // Android ignores the display asked for on a phone without the feature.
    private fun canOpenOnCover(): Boolean = runCatching {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS) &&
            Settings.canDrawOverlays(context)
    }.getOrDefault(false)

    private inner class Following(
        private val screen: Intent,
        private val onMoved: (Int, Exception?) -> Unit
    ) : SensorEventListener, DisplayManager.DisplayListener {
        private val displays = context.getSystemService(DisplayManager::class.java)
        private val sensors = context.getSystemService(SensorManager::class.java)
        private val firstLook = Runnable {
            settled = true
            look()
        }

        private var angle: Float? = null
        private var onCover = false
        private var settled = false

        fun begin() {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    // An on-change sensor: it reports where the hinge is now, then every move.
                    sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let {
                        sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, handler)
                    }
                }
                displays?.registerDisplayListener(this, handler)
            }.onFailure { Log.w(TAG, "Couldn't follow the hinge or the displays", it) }
            handler.postDelayed(firstLook, SETTLE_MILLIS)
        }

        fun end() {
            handler.removeCallbacks(firstLook)
            runCatching { sensors?.unregisterListener(this) }
            runCatching { displays?.unregisterDisplayListener(this) }
        }

        private fun look() {
            if (!settled || following !== this) return
            val target = runCatching { CoverDisplays.target(CoverDisplays.screens(context), angle, onCover) }
                .getOrNull() ?: return
            try {
                context.startActivity(screen, ActivityOptions.makeBasic().setLaunchDisplayId(target).toBundle())
                onCover = target != Display.DEFAULT_DISPLAY
                onMoved(target, null)
            } catch (e: Exception) {
                // A phone that refuses the display once won't be asked again in
                // this ring. The notification still opens the screen.
                end()
                onMoved(target, e)
            }
        }

        override fun onSensorChanged(event: SensorEvent) {
            angle = event.values.firstOrNull() ?: return
            look()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onDisplayAdded(displayId: Int) = look()
        override fun onDisplayRemoved(displayId: Int) = look()
        override fun onDisplayChanged(displayId: Int) = look()
    }

    companion object {
        private const val TAG = "CoverDisplayLauncher"

        /**
         * Lets the usual launch wake the main display first. A phone that shows
         * the ringing screen by itself is left alone.
         */
        const val SETTLE_MILLIS = 700L
    }
}
