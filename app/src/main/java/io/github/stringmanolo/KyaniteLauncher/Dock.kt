package io.github.stringmanolo.KyaniteLauncher

import android.annotation.SuppressLint
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Design pixels across the screen: the desktop's bars then have sizes a finger can use. */
private const val DESIGN_WIDTH = 430f

/** Apps used in the last day, latest first: what stands for the "open windows" (needs usage access). */
private fun recentApps(ctx: Context, shown: Map<String, App>): List<App> {
    if (!Phone.canSeeUsage(ctx)) return emptyList()
    val usage = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val now = System.currentTimeMillis()
    val byPackage = shown.values.associateBy { it.pkg }
    return usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now).orEmpty()
        .filter { it.packageName in byPackage && it.lastTimeUsed > now - 86_400_000L }
        .sortedByDescending { it.lastTimeUsed }.mapNotNull { byPackage[it.packageName] }.distinct().take(6)
}

/** The home screen of "Use theme dock": the wallpaper with the bars of the desktop theme. */
class DockView(
    private val activity: MainActivity,
    private val theme: Theme,
    apps: List<App>,
    pins: List<String>,
    private val pages: Int,
    page: Int,
    /** The room left for the desktop icons, in pixels: left, top, right, bottom. */
    private val onFree: (IntArray) -> Unit,
    private val onWorkspace: (Int) -> Unit
) : View(activity), Brush {
    var page = page
        set(v) {
            field = v
            invalidate()
        }
    private val shown = apps.associateBy { it.key }
    private val pinned = pins.mapNotNull { shown[it] }
    private var recents = recentApps(activity, shown)
    private val logo = BitmapFactory.decodeResource(resources, R.drawable.kyanite_logo)
    private val lance = BitmapFactory.decodeResource(resources, R.drawable.lance)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val box = RectF()
    private var canvas = Canvas()
    private var areas = emptyList<Area>()
    private var fan = false
    private var u = 1f
    /** Status bar height when it is shown. */
    var statusBar = 0
    private var free = IntArray(4)

    private val main = Handler(Looper.getMainLooper())
    private val minute = object : Runnable {
        override fun run() {
            invalidate()
            main.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000)
        }
    }

    private val gestures = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            when (val touch = at(e)) {
                Touch.Menu -> activity.openList()
                Touch.Desktop -> activity.showRecents()
                Touch.Fan -> { fan = !fan; invalidate() }
                Touch.NextDesk -> onWorkspace((page + 1) % pages)
                is Touch.Workspace -> onWorkspace(touch.page)
                is Touch.Open -> shown[touch.key]?.let { activity.open(it) }
                null -> if (fan) { fan = false; invalidate() }
            }
            performClick()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val touch = at(e)
            if (touch is Touch.Open) shown[touch.key]?.let { activity.appMenu(it) } else activity.settings()
        }
    })

    private fun at(e: MotionEvent): Touch? = areas.lastOrNull {
        val x = e.x / u
        val y = e.y / u
        x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h
    }?.touch

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // what is not part of a bar belongs to the desktop icons underneath; asked before the detector starts its
        // long press timer
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !fan && at(event) == null) return false
        return gestures.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        minute.run()
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(minute)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val next = paintOn(c)
        // the camera and the lines of the bars are only known once painted
        if (!next.contentEquals(free)) {
            free = next
            post { onFree(next) }
        }
    }

    /** The camera at the top of the screen, if the phone tells where it is. */
    private fun hole(): Hole? {
        if (Build.VERSION.SDK_INT < 28) return null
        val rects = rootWindowInsets?.displayCutout?.boundingRects ?: return null
        val top = rects.firstOrNull { it.top <= 4 && it.width() < width * 0.7f } ?: return null
        return Hole(top.left / u, top.right / u, top.bottom / u)
    }

    private fun topInset(): Float {
        if (statusBar > 0) return statusBar / u
        if (Build.VERSION.SDK_INT < 28) return 0f
        return (rootWindowInsets?.displayCutout?.safeInsetTop ?: 0) / u
    }

    private fun paintOn(c: Canvas): IntArray {
        canvas = c
        // the shorter side: on its side the phone gets longer bars, not bigger ones
        u = minOf(width, height) / DESIGN_WIDTH
        if (u <= 0f) return IntArray(4)
        val now = Date()
        fun f(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
        val active = recents.firstOrNull()?.key
        fun task(a: App) = Task(a.key, a.label, recents.any { it.key == a.key }, a.key == active)
        val state = DockState(pinned.map(::task), recents.map(::task), f("HH:mm"), f("EEE"), f("d"), f("MMM"), fan, page, pages)
        c.save()
        c.scale(u, u)
        val painter = DockPainter(this, width / u, height / u, state, if (statusBar > 0) null else hole())
        areas = painter.paint(theme.id, topInset(), 0f)
        c.restore()
        return IntArray(4) { (painter.free[it] * u).toInt() }
    }

    private fun fill(c: Int, a: Int = 255): Paint {
        paint.reset()
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
        paint.color = (a shl 24) or c
        return paint
    }

    private fun stroke(c: Int, width: Float) = fill(c).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
    }

    override fun rect(x: Float, y: Float, w: Float, h: Float, c: Int, a: Int) = canvas.drawRect(x, y, x + w, y + h, fill(c, a))

    override fun round(x: Float, y: Float, w: Float, h: Float, r: Float, c: Int, a: Int) {
        box.set(x, y, x + w, y + h)
        canvas.drawRoundRect(box, r, r, fill(c, a))
    }

    override fun outline(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float, c: Int, a: Int) {
        box.set(x + width / 2, y + width / 2, x + w - width / 2, y + h - width / 2)
        canvas.drawRoundRect(box, r, r, stroke(c, width).apply { alpha = a })
    }

    override fun disc(cx: Float, cy: Float, r: Float, c: Int, a: Int) = canvas.drawCircle(cx, cy, r, fill(c, a))
    override fun ring(cx: Float, cy: Float, r: Float, width: Float, c: Int) = canvas.drawCircle(cx, cy, r, stroke(c, width))
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, c: Int) = canvas.drawLine(x0, y0, x1, y1, stroke(c, width))

    override fun poly(c: Int, vararg points: Float) {
        path.reset()
        path.moveTo(points[0], points[1])
        for (i in 1 until points.size / 2) path.lineTo(points[2 * i], points[2 * i + 1])
        path.close()
        canvas.drawPath(path, fill(c))
    }

    override fun fade(x: Float, y: Float, w: Float, h: Float, c: Int, from: Int, to: Int, across: Boolean) {
        val p = fill(c)
        p.shader = LinearGradient(x, y, if (across) x + w else x, if (across) y else y + h, (from shl 24) or c, (to shl 24) or c,
            Shader.TileMode.CLAMP)
        canvas.drawRect(x, y, x + w, y + h, p)
    }

    private fun font(size: Float, bold: Boolean, gap: Float, c: Int) = fill(c).apply {
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        letterSpacing = gap / size
    }

    override fun text(x: Float, cy: Float, s: String, size: Float, c: Int, align: Int, bold: Boolean, gap: Float) {
        val p = font(size, bold, gap, c)
        p.textAlign = if (align < 0) Paint.Align.LEFT else if (align == 0) Paint.Align.CENTER else Paint.Align.RIGHT
        canvas.drawText(s, x, cy - (p.ascent() + p.descent()) / 2, p)
    }

    override fun width(s: String, size: Float, bold: Boolean, gap: Float) = font(size, bold, gap, 0).measureText(s)

    override fun icon(key: String, cx: Float, cy: Float, size: Float) {
        val drawable = shown[key]?.icon ?: return
        canvas.save()
        canvas.translate(cx - size / 2, cy - size / 2)
        val old = drawable.copyBounds()
        // drawables want whole numbers: scale a large box down instead of rounding a small one
        canvas.scale(size / 256f, size / 256f)
        drawable.setBounds(0, 0, 256, 256)
        drawable.draw(canvas)
        drawable.bounds = old
        canvas.restore()
    }

    override fun logo(cx: Float, cy: Float, size: Float, tint: Int?) {
        val w = size * logo.width / logo.height
        val p = fill(0)
        if (tint != null) p.colorFilter = PorterDuffColorFilter((0xFF shl 24) or tint, PorterDuff.Mode.SRC_IN)
        box.set(cx - w / 2, cy - size / 2, cx + w / 2, cy + size / 2)
        canvas.drawBitmap(logo, null, box, p)
    }

    override fun lance(x: Float, y: Float, height: Float): Float {
        val w = height * lance.width / lance.height
        box.set(x, y, x + w, y + height)
        canvas.drawBitmap(lance, null, box, fill(0))
        return w
    }
}
