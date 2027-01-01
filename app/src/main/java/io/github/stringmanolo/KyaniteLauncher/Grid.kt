package io.github.stringmanolo.KyaniteLauncher

import android.content.ClipData
import android.graphics.Color
import android.graphics.Point
import android.graphics.Canvas
import android.text.TextPaint
import android.util.TypedValue
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private const val COLUMNS = 4
private const val ROWS = 6
internal const val DOCK = 5

/** Something on a page: one app, or a folder when [name] is not null. */
class Item(var page: Int, var col: Int, var row: Int, val keys: MutableList<String>, var name: String? = null) {
    fun save() = "$page,$col,$row\t" + (name?.let { "#$it\t" } ?: "") + keys.joinToString("\t")

    companion object {
        fun load(line: String): Item? {
            val parts = line.split('\t')
            val at = parts[0].split(',').mapNotNull { it.toIntOrNull() }
            if (at.size != 3 || parts.size < 2) return null
            val name = parts[1].takeIf { it.startsWith("#") }?.drop(1)
            return Item(at[0], at[1], at[2], parts.drop(if (name == null) 1 else 2).toMutableList(), name)
        }
    }
}

/**
 * The paged home screen: free placement on a 4×6 grid, folders, a dock of five, page dots, notification dots.
 * All sizes are measured on a 720 px wide screenshot and scaled to the screen width ([u]).
 */
class GridScreen(
    private val activity: MainActivity,
    private val prefs: Prefs,
    apps: List<App>,
    private val wallpaper: View
) : FrameLayout(activity) {
    private val installed = apps.associateBy { it.key }
    private val shown = activity.visible().associateBy { it.key }
    private val theme = prefs.theme
    private val items = prefs.grid.mapNotNull { Item.load(it) }.toMutableList()
    private val dock = prefs.dock.toMutableList()
    private var u = 1f
    private var pitch = 0f
    private var pages = 1
    private var pager: Pager? = null
    private var dots: FrameLayout? = null
    private var folder: View? = null
    private val news = Notifications.packages()

    /** What is being dragged: an app key or a whole item, and where it came from. */
    private class Drag(val item: Item?, val key: String?, val fromDock: Boolean) {
        var start: Point? = null
        var menu: (() -> Unit)? = null
    }

    private var edgeSince = 0L

    init {
        if (installed.isNotEmpty()) reconcile()
        setOnLongClickListener { activity.settings(); true }
        setOnDragListener { _, e -> drag(e) }
    }

    private fun px(v: Float) = (v * u).roundToInt()

    /** Forgets uninstalled apps and gives new ones the first free cell. Hidden apps keep their place. */
    private fun reconcile() {
        items.forEach { item -> item.keys.retainAll { it in installed } }
        items.removeAll { it.keys.isEmpty() }
        dock.retainAll { it in installed }
        if (!prefs.dockSeeded) {
            dock.clear()
            dock.addAll(prefs.favourites.filter { it in installed }.take(DOCK))
            prefs.dockSeeded = true
        }
        val placed = (items.flatMap { it.keys } + dock).toSet()
        val order = prefs.order.withIndex().associate { it.value to it.index }
        installed.values.filter { it.key !in placed }
            .sortedWith(compareBy<App> { order[it.key] ?: Int.MAX_VALUE }.thenBy { it.search })
            .forEach { add(it.key) }
        save()
    }

    private fun add(key: String) {
        var page = 0
        while (true) {
            for (row in 0 until ROWS) for (col in 0 until COLUMNS) if (at(page, col, row) == null) {
                items.add(Item(page, col, row, mutableListOf(key)))
                return
            }
            page++
        }
    }

    private fun at(page: Int, col: Int, row: Int) = items.firstOrNull { it.page == page && it.col == col && it.row == row }

    private fun save() {
        // pages left empty disappear
        val used = items.map { it.page }.distinct().sorted()
        items.forEach { it.page = used.indexOf(it.page) }
        prefs.grid = items.map { it.save() }
        prefs.dock = dock
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { build() }
    }

    private fun build() {
        if (width == 0 || height == 0) return
        removeAllViews()
        folder = null
        u = width / 720f
        pitch = min(px(205f).toFloat(), (height - px(503f)) / 5f)
        pages = (items.maxOfOrNull { it.page } ?: 0) + 1

        val views = (0 until pages).map { page ->
            val sheet = FrameLayout(context)
            sheet.setOnLongClickListener { activity.settings(); true }
            items.filter { it.page == page }.forEach { item ->
                val view = itemView(item) ?: return@forEach
                sheet.addView(view, LayoutParams(px(168f), pitch.roundToInt()).apply {
                    leftMargin = px(24f + item.col * 168f)
                    topMargin = (px(116f) + item.row * pitch).roundToInt()
                })
            }
            sheet as View
        }
        val pager = Pager(context, views, activity.page) {
            activity.page = it
            paintDots(it)
        }
        pager.onScroll = { x -> parallax(x) }
        this.pager = pager
        addView(pager, LayoutParams(MATCH, MATCH))
        pager.post { parallax(pager.scrollX) }

        val dots = FrameLayout(context)
        this.dots = dots
        addView(dots, LayoutParams(MATCH, px(24f), Gravity.BOTTOM).apply { bottomMargin = px(205f) })
        paintDots(pager.page)

        // the dock takes no space of its own: it floats over the bottom of the pager
        val keys = dock.filter { it in shown }
        val first = (720f - (keys.size - 1) * 134f) / 2f
        keys.forEachIndexed { i, key ->
            val app = shown[key] ?: return@forEachIndexed
            val view = appIcon(app, Drag(null, key, true))
            addView(view, LayoutParams(px(118f), px(118f), Gravity.BOTTOM or Gravity.LEFT).apply {
                leftMargin = px(first + i * 134f - 59f)
                bottomMargin = px(64f)
            })
        }
    }

    private fun parallax(x: Int) {
        val max = (pages - 1) * width
        wallpaper.translationX = if (max <= 0) -(wallpaper.width - width) / 2f
        else -(wallpaper.width - width) * (x.toFloat() / max).coerceIn(0f, 1f)
    }

    private fun paintDots(current: Int) {
        val dots = dots ?: return
        dots.removeAllViews()
        if (pages < 2) return
        val first = 360f - (pages - 1) * 12f
        for (i in 0 until pages) {
            val size = if (i == current) 11f else 7f
            dots.addView(View(context).apply {
                background = rounded(if (i == current) theme.accent else Color.argb(128, 255, 255, 255), px(size))
            }, LayoutParams(px(size), px(size), Gravity.CENTER_VERTICAL).apply { leftMargin = px(first + i * 24f - size / 2) })
        }
    }

    /** The icon with its notification dot; [118×118] with the icon in the middle. */
    private fun appIcon(app: App, drag: Drag): FrameLayout = FrameLayout(context).apply {
        contentDescription = app.label
        addView(ImageView(context).apply { setImageDrawable(app.icon) },
            LayoutParams(px(105f), px(105f), Gravity.CENTER))
        if (app.pkg in news) {
            addView(View(context).apply { background = rounded(app.color, px(13f)) },
                LayoutParams(px(26f), px(26f), Gravity.TOP or Gravity.RIGHT))
        }
        setOnClickListener { activity.open(app) }
        drag.menu = { activity.appMenu(app) }
        setOnLongClickListener { startDrag(this, drag) }
    }

    private fun startDrag(view: View, drag: Drag): Boolean {
        val shadow = object : View.DragShadowBuilder(view) {
            override fun onDrawShadow(canvas: Canvas) = view.draw(canvas)
        }
        return view.startDragAndDrop(ClipData.newPlainText("", ""), shadow, drag, 0)
    }

    /** "Photo Edi.." the way the original cuts names. */
    private fun cut(text: String, paint: TextPaint, max: Float): String {
        if (paint.measureText(text) <= max) return text
        var n = text.length
        while (n > 0 && paint.measureText(text.substring(0, n) + "..") > max) n--
        return text.substring(0, n) + ".."
    }

    private fun caption(text: String) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 23f * u)
        setTextColor(Color.WHITE)
        setShadowLayer(4f * u, 0f, 2f * u, Color.argb(160, 0, 0, 0))
        includeFontPadding = false
        maxLines = 1
        setGravity(Gravity.CENTER)
        this.text = cut(text, paint, 150f * u)
    }

    private fun itemView(item: Item): View? {
        val cell = FrameLayout(context)
        val name = item.name
        val icon: View
        val title: String
        if (name == null) {
            val app = shown[item.keys.first()] ?: return null
            icon = appIcon(app, Drag(item, app.key, false))
            title = app.label
        } else {
            icon = FrameLayout(context).apply {
                contentDescription = name
                val box = FrameLayout(context).apply {
                    background = rounded(theme.accent and 0x00FFFFFF or 0x66000000, px(26f))
                    item.keys.mapNotNull { shown[it] }.take(9).forEachIndexed { i, app ->
                        addView(ImageView(context).apply { setImageDrawable(app.icon) },
                            LayoutParams(px(23f), px(23f)).apply {
                                leftMargin = px(12f + (i % 3) * 29f)
                                topMargin = px(12f + (i / 3) * 29f)
                            })
                    }
                }
                addView(box, LayoutParams(px(105f), px(105f), Gravity.CENTER))
                setOnClickListener { openFolder(item) }
                setOnLongClickListener { startDrag(this, Drag(item, null, false).also { d -> d.menu = { renameFolder(item) } }) }
            }
            title = name
        }
        // the 118 px holder is 6.5 px bigger than the icon on each side
        cell.addView(icon, LayoutParams(px(118f), px(118f), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        cell.addView(caption(title), LayoutParams(MATCH, px(34f)).apply { topMargin = px(124f) })
        // the icon starts where the cell says, not 6.5 px lower
        cell.translationY = -6.5f * u
        return cell
    }

    private fun openFolder(item: Item) {
        val overlay = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setOnClickListener { closeFolder() }
        }
        val name = caption(item.name ?: "").apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 44f * u)
            text = item.name
            setOnClickListener { renameFolder(item) }
        }
        overlay.addView(name, LayoutParams(MATCH, px(70f)).apply { topMargin = px(250f) })

        val apps = item.keys.mapNotNull { shown[it] }
        val grid = FrameLayout(context)
        apps.forEachIndexed { i, app ->
            val cell = FrameLayout(context)
            val icon = appIcon(app, Drag(item, app.key, false))
            icon.setOnLongClickListener { activity.appMenu(app, item.keys.size > 1) { takeOut(item, app.key) }; true }
            cell.addView(icon, LayoutParams(px(118f), px(118f), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            cell.addView(caption(app.label), LayoutParams(MATCH, px(34f)).apply { topMargin = px(124f) })
            grid.addView(cell, LayoutParams(px(190f), px(200f)).apply {
                leftMargin = px(15f + (i % 3) * 190f)
                topMargin = px(30f + (i / 3) * 200f)
            })
        }
        val panel = ScrollView(context).apply {
            background = rounded(theme.bar and 0x00FFFFFF or 0xB0000000.toInt(), px(50f))
            addView(grid)
        }
        val rows = ((apps.size + 2) / 3).coerceIn(1, 3)
        overlay.addView(panel, LayoutParams(px(600f), px(rows * 200f + 30f), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = px(360f) })
        folder = overlay
        addView(overlay, LayoutParams(MATCH, MATCH))
    }

    /** @return whether there was a folder to close */
    fun closeFolder(): Boolean {
        val open = folder ?: return false
        removeView(open)
        folder = null
        return true
    }

    private fun takeOut(item: Item, key: String) {
        item.keys.remove(key)
        if (item.keys.size == 1) item.name = null
        add(key)
        save()
        build()
    }

    private fun renameFolder(item: Item) {
        val field = EditText(context).apply {
            setText(item.name)
            setTextColor(Color.WHITE)
            setSingleLine()
        }
        activity.dialog().setTitle(R.string.folder_name).setView(field)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                item.name = field.text.toString().replace('\t', ' ').replace('\n', ' ')
                save()
                build()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun drag(e: DragEvent): Boolean {
        val drag = e.localState as? Drag ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> edgeSince = 0L
            DragEvent.ACTION_DRAG_LOCATION -> {
                val start = drag.start ?: Point(e.x.toInt(), e.y.toInt()).also { drag.start = it }
                val moved = hypot(e.x - start.x, e.y - start.y) > px(40f)
                val side = if (e.x < px(40f)) -1 else if (e.x > width - px(40f)) 1 else 0
                val now = System.currentTimeMillis()
                if (side == 0 || !moved) edgeSince = 0L
                else if (edgeSince == 0L) edgeSince = now
                else if (now - edgeSince > 600) {
                    edgeSince = now
                    turn(side)
                }
            }
            DragEvent.ACTION_DROP -> {
                val start = drag.start
                if (start == null || hypot(e.x - start.x, e.y - start.y) <= px(40f)) drag.menu?.invoke()
                else drop(drag, e.x, e.y)
            }
            DragEvent.ACTION_DRAG_ENDED -> if (!e.result) drag.menu?.takeIf { drag.start == null }?.invoke()
        }
        return true
    }

    /** Dragging against a side turns the page; past the last one there is a new, empty page. */
    private fun turn(side: Int) {
        val pager = pager ?: return
        val next = pager.page + side
        if (next < 0) return
        if (next >= pages) {
            if (items.none { it.page == pages - 1 }) return
            pages++
            pager.addPage(FrameLayout(context))
        }
        pager.goTo(next)
    }

    private fun drop(drag: Drag, x: Float, y: Float) {
        val moving = drag.item
        val key = drag.key
        var displaced: Item? = null
        if (y > height - px(190f)) {
            // onto the dock: apps only
            if (key != null) {
                val without = dock.filter { it != key && it in shown }
                if (without.size < DOCK) {
                    val step = 134f * u
                    val first = width / 2f - (without.size - 1) * step / 2f
                    val index = without.indices.count { x > first + it * step }
                    remove(drag)
                    dock.remove(key)
                    val before = without.getOrNull(index)
                    if (before == null) dock.add(key) else dock.add(dock.indexOf(before), key)
                }
            }
        } else {
            val page = pager?.page ?: 0
            val col = ((x - px(24f)) / (168f * u)).toInt().coerceIn(0, COLUMNS - 1)
            val row = ((y - px(116f)) / pitch).toInt().coerceIn(0, ROWS - 1)
            var target = at(page, col, row)
            // a cell that only holds hidden apps looks empty: they move elsewhere
            displaced = target?.takeIf { t -> t !== moving && t.keys.none { it in shown } }
            if (displaced != null) {
                items.remove(displaced)
                target = null
            }
            when {
                target == null -> if (moving != null && (moving.name != null || moving.keys.size == 1)) {
                    moving.page = page
                    moving.col = col
                    moving.row = row
                } else if (key != null) {
                    remove(drag)
                    items.add(Item(page, col, row, mutableListOf(key)))
                }
                target === moving -> Unit
                // an app on an app makes a folder, on a folder it goes in
                key != null && (moving == null || moving.name == null) -> {
                    remove(drag)
                    if (target.name == null) target.name = context.getString(R.string.folder)
                    target.keys.add(key)
                }
                // a folder onto something: they trade places
                moving != null -> {
                    target.page = moving.page.also { moving.page = page }
                    target.col = moving.col.also { moving.col = col }
                    target.row = moving.row.also { moving.row = row }
                }
            }
        }
        displaced?.let { d -> d.keys.forEach { add(it) } }
        activity.page = pager?.page ?: 0
        save()
        post { build() }
    }

    private fun remove(drag: Drag) {
        if (drag.fromDock) dock.remove(drag.key)
        else drag.item?.let {
            it.keys.remove(drag.key)
            if (it.keys.isEmpty()) items.remove(it)
        }
    }
}
