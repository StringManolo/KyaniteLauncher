package io.github.stringmanolo.KyaniteLauncher

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Optional accessibility service, only for what Android offers no other way: system buttons (lock, power menu, recents...)
 * and the night light overlay. It is declared without access to window content: it cannot read the screen or type.
 */
class Actions : AccessibilityService() {
    private var filter: View? = null
    private var cover: LockCover? = null

    override fun onServiceConnected() {
        instance = this
        Crash.record(this)
        cover?.stop()
        cover = LockCover(this).apply { start() }
        nightLight(Prefs(this).nightLight)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        nightLight(0)
        cover?.stop()
        cover = null
        instance = null
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** An orange veil that lets touches through; 0 removes it. */
    private fun nightLight(percent: Int) {
        val windows = getSystemService(WINDOW_SERVICE) as WindowManager
        filter?.let { windows.removeView(it) }
        filter = null
        if (percent <= 0) return
        val view = View(this).apply { setBackgroundColor(Color.argb(percent * 255 / 100, 255, 110, 0)) }
        val size = WindowManager.LayoutParams.MATCH_PARENT
        windows.addView(view, WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT))
        filter = view
    }

    companion object {
        @Volatile private var instance: Actions? = null

        /** The numbers are AccessibilityService.GLOBAL_ACTION_*; lock and screenshot need Android 9. */
        private val BUTTONS = linkedMapOf("back" to 1, "home" to 2, "recents" to 3, "notifications" to 4, "quick" to 5,
            "power" to 6, "lock" to 8, "shot" to 9)

        fun connected() = instance != null

        /** "Not turned on" and "on, but Android does not run it" need different answers. */
        fun missing(ctx: android.content.Context): String {
            val on = android.provider.Settings.Secure.getString(ctx.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return ctx.getString(if (on.contains(ctx.packageName + "/")) R.string.accessibility_stuck else R.string.no_accessibility)
        }

        fun press(ctx: android.content.Context, name: String) {
            val action = requireNotNull(BUTTONS[name]) { BUTTONS.keys.joinToString(" | ") }
            val service = checkNotNull(instance) { missing(ctx) }
            check(action < 8 || Build.VERSION.SDK_INT >= 28) { "Android 9+" }
            check(service.performGlobalAction(action)) { ctx.getString(R.string.cant_open) }
        }

        fun nightLight(ctx: android.content.Context, value: String?): String {
            val prefs = Prefs(ctx)
            if (value == null) return if (prefs.nightLight == 0) "off" else "${prefs.nightLight}%"
            // never opaque enough to hide the screen
            val percent = if (value == "off") 0 else value.removeSuffix("%").toIntOrNull()
            require(percent != null && percent in 0..60) { "off | 0-60" }
            val service = checkNotNull(instance) { missing(ctx) }
            prefs.nightLight = percent
            Handler(Looper.getMainLooper()).post { service.nightLight(percent) }
            return ""
        }
    }
}
