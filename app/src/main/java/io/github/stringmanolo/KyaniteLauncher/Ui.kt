package io.github.stringmanolo.KyaniteLauncher

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    setCornerRadius(radius.toFloat())
}

fun Context.label(text: CharSequence, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    setShadowLayer(6f, 0f, 1f, Color.argb(170, 0, 0, 0))
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
}

fun Context.icon(app: App, size: Int) = ImageView(this).apply {
    setImageDrawable(app.icon)
    contentDescription = app.label
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
}

/** Root view: reports vertical swipes without stealing taps or horizontal paging. */
class SwipeLayout(context: Context) : FrameLayout(context) {
    var onSwipeUp: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null
    private var x0 = 0f
    private var y0 = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 3

    private fun vertical(e: MotionEvent): Boolean {
        val dy = e.y - y0
        return abs(dy) > slop && abs(dy) > abs(e.x - x0) * 1.5f
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            x0 = e.x
            y0 = e.y
        }
        if (onSwipeUp == null && onSwipeDown == null) return false
        return e.actionMasked == MotionEvent.ACTION_MOVE && vertical(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && vertical(e)) {
            if (e.y < y0) onSwipeUp?.invoke() else onSwipeDown?.invoke()
        }
        return true
    }
}

/** Horizontal pages that snap; no support libraries needed. */
class Pager(context: Context, pages: List<View>, start: Int, private val onPage: (Int) -> Unit) :
    HorizontalScrollView(context) {
    private val row = LinearLayout(context)
    private val pages = pages.toMutableList()
    var page = start.coerceIn(0, maxOf(0, pages.size - 1))
        private set
    private var downX = 0f
    var onScroll: ((Int) -> Unit)? = null

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScroll?.invoke(l)
    }

    fun addPage(view: View) {
        pages.add(view)
        row.addView(view)
    }

    fun goTo(index: Int) {
        page = index.coerceIn(0, pages.size - 1)
        post { smoothScrollTo(page * width, 0) }
        onPage(page)
    }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        this.pages.forEach { row.addView(it) }
        addView(row, LayoutParams(WRAP, MATCH))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        pages.forEach {
            val lp = it.layoutParams
            lp.width = width
            lp.height = MATCH
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        scrollTo(page * width, 0)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) downX = ev.x
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            val moved = ev.x - downX
            if (abs(moved) > width / 8) page = (page + if (moved < 0) 1 else -1).coerceIn(0, pages.size - 1)
            post { smoothScrollTo(page * width, 0) }
            onPage(page)
            return true
        }
        return super.onTouchEvent(ev)
    }
}
