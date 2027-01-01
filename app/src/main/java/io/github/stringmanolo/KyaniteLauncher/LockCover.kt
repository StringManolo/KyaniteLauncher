package io.github.stringmanolo.KyaniteLauncher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.TextClock
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** The secret of the lock screen (a PIN, or the dots of a pattern). Only a salted, slow hash is kept. */
object Secret {
    private fun hash(secret: String, salt: ByteArray) = Base64.encodeToString(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(secret.toCharArray(), salt, 20_000, 160)).encoded,
        Base64.NO_WRAP)

    fun set(prefs: Prefs, secret: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.lockSecret = Base64.encodeToString(salt, Base64.NO_WRAP) + " " + hash(secret, salt)
    }

    fun matches(prefs: Prefs, secret: String): Boolean {
        val parts = prefs.lockSecret.split(' ')
        return parts.size == 2 && hash(secret, Base64.decode(parts[0], Base64.NO_WRAP)) == parts[1]
    }
}

fun bootCount(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0)

/** A 3x3 pattern; reports the touched dots as digits when the finger is lifted. */
class PatternView(ctx: Context, private val done: (String) -> Unit) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = ctx.dp(5).toFloat() }
    private val dots = StringBuilder()

    private fun x(i: Int) = width * (i % 3 * 2 + 1) / 6f
    private fun y(i: Int) = height * (i / 3 * 2 + 1) / 6f

    override fun onDraw(canvas: Canvas) {
        for (n in 1 until dots.length) {
            val a = dots[n - 1] - '0'
            val b = dots[n] - '0'
            canvas.drawLine(x(a), y(a), x(b), y(b), paint)
        }
        for (i in 0..8) canvas.drawCircle(x(i), y(i), context.dp(if (dots.indexOf(('0' + i).toString()) >= 0) 14 else 8).toFloat(), paint)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) dots.setLength(0)
        for (i in 0..8) {
            val dx = e.x - x(i)
            val dy = e.y - y(i)
            val near = width / 8f
            if (dx * dx + dy * dy < near * near && dots.indexOf(('0' + i).toString()) < 0) dots.append('0' + i)
        }
        if (e.action == MotionEvent.ACTION_UP) {
            val drawn = dots.toString()
            dots.setLength(0)
            if (drawn.isNotEmpty()) done(drawn)
        }
        invalidate()
        return true
    }
}

/**
 * The launcher's lock screen: a cover drawn by the accessibility service when the screen goes off.
 *
 * It must never be able to trap its owner, so it is NOT a security barrier against a determined person: "Emergency"
 * moves it aside for a moment, it steps aside for calls and alarms, and after a reboot it is only shown if the user asked for that.
 * Android's own screen lock, if set, stays underneath and is the real protection.
 */
class LockCover(private val service: Context) : SensorEventListener {
    private val main = Handler(Looper.getMainLooper())
    private val windows = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audio = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val sensors = service.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var view: View? = null
    private var locked = false
    private var wrong = 0
    private var blockedUntil = 0L
    private var lastShake = 0L
    private var pausedUntil = 0L
    private var news: android.widget.TextView? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                if (Prefs(service).lockKind.isNotEmpty() && Prefs(service).lockSecret.isNotEmpty()) locked = true
                sensors.unregisterListener(this@LockCover)
                pausedUntil = 0L
                refresh()
            } else shakeSensor()
        }
    }

    /** The accelerometer only runs while the locked screen is on. */
    private fun shakeSensor() {
        if (!locked || !Prefs(service).lockShake) return
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    private val held = Runnable { unlock() }

    private inner class Root : FrameLayout(service) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 4) main.postDelayed(held, 5000)
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> main.removeCallbacks(held)
            }
            if (e.actionMasked == MotionEvent.ACTION_DOWN) stayOn(this)
            super.dispatchTouchEvent(e)
            return true
        }

        // something got in front, normally the notification shade: close it
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            main.removeCallbacks(collapse)
            if (!hasWindowFocus) main.post(collapse) else immersive(this)
        }

        // Back does nothing here
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = event.keyCode == KeyEvent.KEYCODE_BACK || super.dispatchKeyEvent(event)
    }

    private val collapse = object : Runnable {
        @Suppress("DEPRECATION", "MissingPermission")
        override fun run() {
            val shown = view ?: return
            if (shown.hasWindowFocus()) return
            // GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE on Android 12+, the old broadcast before
            if (Build.VERSION.SDK_INT >= 31) (service as? AccessibilityService)?.performGlobalAction(15)
            else service.sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
            main.postDelayed(this, 400)
        }
    }

    private val dim = Runnable { view?.keepScreenOn = false }

    /** The system's own lock screen timeout is a few seconds: keep the screen on for a while after each touch. */
    private fun stayOn(shown: View) {
        shown.keepScreenOn = true
        main.removeCallbacks(dim)
        main.postDelayed(dim, 30_000)
    }

    @Suppress("DEPRECATION")
    private fun immersive(shown: View) {
        shown.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    /** Calls and alarms have their own screens, which must not be covered. */
    private fun busy() = audio.mode != AudioManager.MODE_NORMAL || (Build.VERSION.SDK_INT >= 26 &&
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM })

    private val watch = object : Runnable {
        override fun run() {
            refresh()
        }
    }

    private fun refresh() {
        main.removeCallbacks(watch)
        val show = locked && !busy() && SystemClock.elapsedRealtime() >= pausedUntil
        if (show && view == null) add()
        else if (show) view?.let { if (!it.hasWindowFocus()) main.post(collapse) }
        if (!show) remove()
        showNews()
        if (locked) main.postDelayed(watch, 1000)
    }

    /** Only app and title: the lock screen is what anybody holding the phone can read. */
    private fun showNews() {
        val box = news ?: return
        val pm = service.packageManager
        box.text = if (!Prefs(service).lockNews) "" else Notifications.current().orEmpty()
            .filter { it.isClearable && it.notification.visibility != android.app.Notification.VISIBILITY_SECRET }
            .take(5).joinToString("\n") {
                val app = try { pm.getApplicationLabel(pm.getApplicationInfo(it.packageName, 0)) } catch (e: android.content.pm.PackageManager.NameNotFoundException) { it.packageName }
                // a notification marked private shows only which app it is from
                val title = if (it.notification.visibility == android.app.Notification.VISIBILITY_PUBLIC) it.notification.extras.getCharSequence("android.title") else null
                if (title == null) "$app" else "$app: $title"
            }
    }

    fun start() {
        service.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        // Android starts the service again after a reboot: a new boot number tells that apart from merely enabling it
        val prefs = Prefs(service)
        val boot = bootCount(service)
        val rebooted = prefs.lastBoot >= 0 && prefs.lastBoot != boot
        prefs.lastBoot = boot
        if (rebooted && prefs.lockAfterBoot && prefs.lockKind.isNotEmpty() && prefs.lockSecret.isNotEmpty()) {
            locked = true
            refresh()
            shakeSensor()
        }
    }

    fun stop() {
        unlock()
        service.unregisterReceiver(screen)
    }

    private fun unlock() {
        locked = false
        wrong = 0
        sensors.unregisterListener(this)
        refresh()
    }

    private fun remove() {
        main.removeCallbacks(held)
        main.removeCallbacks(collapse)
        main.removeCallbacks(dim)
        news = null
        view?.let { windows.removeView(it) }
        view = null
    }

    private fun attempt(secret: String, message: android.widget.TextView) {
        val now = SystemClock.elapsedRealtime()
        if (now < blockedUntil) return
        if (Secret.matches(Prefs(service), secret)) return unlock()
        wrong++
        if (wrong % 5 == 0) blockedUntil = now + 30_000
        message.text = service.getString(if (wrong % 5 == 0) R.string.lock_wait else R.string.lock_wrong)
    }

    private fun add() {
        val prefs = Prefs(service)
        val root = Root()
        root.addView(ImageView(service).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(prefs.theme.wall)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        val column = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setGravity(Gravity.CENTER_HORIZONTAL)
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(0, service.dp(60), 0, service.dp(24))
        }
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        column.addView(TextClock(service).apply {
            format24Hour = "HH:mm"
            textSize = 56f
            setTextColor(Color.WHITE)
        })
        val message = service.label("", 15f, Color.WHITE).apply { setGravity(Gravity.CENTER) }
        column.addView(message, LinearLayout.LayoutParams(MATCH, 0, 1f))
        news = service.label("", 13f, Color.LTGRAY).apply { setGravity(Gravity.CENTER); maxLines = 5 }
        column.addView(news, LinearLayout.LayoutParams(MATCH, WRAP))
        showNews()
        val side = service.dp(280)
        if (prefs.lockKind == "pattern") {
            column.addView(PatternView(service) { attempt(it, message) }, LinearLayout.LayoutParams(side, side))
        } else {
            val typed = StringBuilder()
            val dots = service.label("", 30f, Color.WHITE).apply { setGravity(Gravity.CENTER) }
            column.addView(dots, LinearLayout.LayoutParams(MATCH, service.dp(48)))
            for (row in listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓"))) {
                val line = LinearLayout(service)
                for (key in row) line.addView(service.label(key, 28f, Color.WHITE).apply {
                    setGravity(Gravity.CENTER)
                    setOnClickListener {
                        when (key) {
                            "⌫" -> if (typed.isNotEmpty()) typed.setLength(typed.length - 1)
                            "✓" -> { attempt(typed.toString(), message); typed.setLength(0) }
                            else -> if (typed.length < 16) typed.append(key)
                        }
                        dots.text = "•".repeat(typed.length)
                    }
                }, LinearLayout.LayoutParams(0, service.dp(68), 1f))
                column.addView(line, LinearLayout.LayoutParams(side, WRAP))
            }
        }
        column.addView(service.label(service.getString(R.string.emergency), 15f, Color.WHITE).apply {
            setGravity(Gravity.CENTER)
            setPadding(0, service.dp(24), 0, 0)
            setOnClickListener {
                // still locked: the cover only steps aside long enough to place the call (and stays away during it)
                pausedUntil = SystemClock.elapsedRealtime() + 30_000
                sensors.unregisterListener(this@LockCover)
                refresh()
                try {
                    service.startActivity(Intent("com.android.phone.EmergencyDialer.DIAL").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: RuntimeException) {
                    service.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        })
        val size = WindowManager.LayoutParams.MATCH_PARENT
        // focusable, so that the system bars stay hidden; over the status bar and the notch
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE)
        if (Build.VERSION.SDK_INT >= 28) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        immersive(root)
        windows.addView(root, params)
        view = root
        stayOn(root)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val g = Math.sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble()) / 9.81
        if (g < 2.3) return
        // two jolts close together, so that a bump does not unlock
        val now = SystemClock.elapsedRealtime()
        if (now - lastShake in 150..800) unlock()
        else if (now - lastShake > 800) lastShake = now
    }

    override fun onAccuracyChanged(s: Sensor, accuracy: Int) = Unit
}
