package io.github.stringmanolo.KyaniteLauncher

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * The bars of the 24 desktop themes, ported from KyaniteDesktop (panel/themes.rs and panel/themes/modern.rs), in their
 * narrow (upright phone) form. Pure Kotlin: everything is drawn through [Brush] in "design pixels", so the same code
 * paints the phone and the previews made on a computer.
 */

/** The few drawing operations the bars need. Colours are 0xRRGGBB, [a] is 0..255. */
interface Brush {
    fun rect(x: Float, y: Float, w: Float, h: Float, c: Int, a: Int = 255)
    fun round(x: Float, y: Float, w: Float, h: Float, r: Float, c: Int, a: Int = 255)
    fun outline(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float, c: Int, a: Int = 255)
    fun disc(cx: Float, cy: Float, r: Float, c: Int, a: Int = 255)
    fun ring(cx: Float, cy: Float, r: Float, width: Float, c: Int)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, c: Int)
    fun poly(c: Int, vararg points: Float)
    fun fade(x: Float, y: Float, w: Float, h: Float, c: Int, from: Int, to: Int, across: Boolean = false)
    /** [align]: -1 starts at x, 0 centred on it, 1 ends there; cy is the middle of the line. */
    fun text(x: Float, cy: Float, s: String, size: Float, c: Int, align: Int, bold: Boolean = false, gap: Float = 0f)
    fun width(s: String, size: Float, bold: Boolean = false, gap: Float = 0f): Float
    fun icon(key: String, cx: Float, cy: Float, size: Float)
    /** The K of Kyanite, [size] high; [tint] repaints it. */
    fun logo(cx: Float, cy: Float, size: Float, tint: Int? = null)
    fun lance(x: Float, y: Float, height: Float): Float
}

class Task(val key: String, val label: String, val running: Boolean = false, val active: Boolean = false)

/** [pins]: the apps the user put in the dock. [recents]: lately used ones, the latest first (the "open windows"). */
class DockState(
    val pins: List<Task>,
    val recents: List<Task>,
    val time: String,
    val weekday: String,
    val day: String,
    val month: String,
    val fan: Boolean = false,
    /** The workspace shown, from 0, and how many there are. */
    val page: Int = 0,
    val pages: Int = 1
) {
    val short = "$day $month"
    val date = "$weekday $month $day, $time"
    /** Pins first, then the recent apps that are not pinned. */
    val entries = pins + recents.filter { r -> pins.none { it.key == r.key } }
}

sealed class Touch {
    object Menu : Touch()
    object Desktop : Touch()
    object NextDesk : Touch()
    class Workspace(val page: Int) : Touch()
    object Fan : Touch()
    class Open(val key: String) : Touch()
}

class Area(val x: Float, val y: Float, val w: Float, val h: Float, val touch: Touch)

private const val USER = "kyanite"

private class Look(val top: Int, val bottom: Int, val side: Int, val bar: Int, val fg: Int, val alpha: Int,
                   val accent: Int, val onAccent: Int, val field: Int, val dim: Int)

private const val NONE = 0
private const val PANEL = 1
private const val MENU = 2
private const val STATUS = 3
private const val ACTIVITIES = 4
private const val PILLS = 5
private const val STARS = 6
private const val TASKS = 1
private const val TASKBAR = 2
private const val CENTERED = 3
private const val DOCKED = 4
private const val BIGDOCK = 5
private const val LEDGE = 6
private const val LEFTDOCK = 1
private const val RAIL = 2
private const val RUNES = 3
private const val RIGHTDOCK = 4

private val LOOKS = mapOf(
    "securitydojo" to Look(PANEL, TASKS, NONE, 0x3A3935, 0xE6E4DF, 255, 0xE8842A, 0x111111, 0x3A3A3A, 0xA5A5A1),
    "lagoa" to Look(NONE, TASKBAR, NONE, 0x245EDB, 0xFFFFFF, 255, 0x0A5BE0, 0xFFFFFF, 0xD6D2C2, 0x545C70),
    "cristal" to Look(NONE, TASKBAR, NONE, 0x1D3550, 0xFFFFFF, 205, 0x35D69A, 0x04121C, 0x22425F, 0x8FB0C8),
    "fluido" to Look(NONE, CENTERED, NONE, 0xF3F3F3, 0x1A1A1A, 240, 0x3D4FC0, 0xFFFFFF, 0xE2E5F2, 0x5C6280),
    "mareira" to Look(MENU, DOCKED, NONE, 0xEEEAF4, 0x1D1D1F, 215, 0xF58A6B, 0x24101A, 0x44335F, 0xB7A3C4),
    "pergameo" to Look(MENU, NONE, RIGHTDOCK, 0xDDDDDD, 0x000000, 255, 0x4A5F86, 0xFFFFFF, 0xC3C8D0, 0x505866),
    "toxo" to Look(ACTIVITIES, NONE, LEFTDOCK, 0x1D1D1D, 0xFFFFFF, 225, 0xF2B81E, 0x231400, 0x422C45, 0xB39CAE),
    "brote" to Look(STATUS, DOCKED, NONE, 0xF4F8EC, 0x1F2A1A, 230, 0x5F7A32, 0xFFFFFF, 0xE6E4CC, 0x646A50),
    "nacre" to Look(STATUS, DOCKED, NONE, 0x2C2C44, 0xFFFFFF, 160, 0x7FE0D6, 0x0A1A2A, 0x34376A, 0xA5A3CC),
    "faro" to Look(PILLS, NONE, RAIL, 0x0D1728, 0xEAF0FA, 225, 0xF5C46A, 0x201400, 0x243A58, 0x94A6C0),
    "ardora" to Look(PILLS, BIGDOCK, NONE, 0x06121D, 0xE4FBF8, 225, 0x35E0DC, 0x021416, 0x163447, 0x7EA9B0),
    "beirado" to Look(STATUS, LEDGE, NONE, 0x15161B, 0xF4EFE8, 240, 0xF0A24E, 0x1F1000, 0x343741, 0x9C9AA2),
    "constela" to Look(STARS, NONE, NONE, 0x08141C, 0xE6FFF2, 225, 0x6CF2A8, 0x04180E, 0x243260, 0x98A4C8),
    "caballeros" to Look(PANEL, TASKS, NONE, 0x3A3935, 0xE6E4DF, 255, 0xE86820, 0x140600, 0x303033, 0x98989A),
    "mago" to Look(NONE, NONE, RUNES, 0x141116, 0xF3E8C8, 225, 0xC99A3C, 0x180F00, 0x2C2832, 0xA89E80)
)

/** The camera hole (or notch) at the top of the screen, in design pixels. */
class Hole(val l: Float, val r: Float, val b: Float)

/**
 * Paints the bars of theme [id] on a screen [W] × [H] design pixels; [top] and [bottom] are kept free (notch,
 * navigation bar). With a [hole] the top bars move up beside the camera. Returns what can be touched; later areas are
 * on top. [free] is then the room left for the desktop icons: distances from the left, top, right and bottom edges.
 */
class DockPainter(private val b: Brush, private val W: Float, private val H: Float, private val s: DockState,
                  private val hole: Hole? = null) {
    private val areas = ArrayList<Area>()
    val free = FloatArray(4)

    private fun keep(l: Float = 0f, t: Float = 0f, r: Float = 0f, btm: Float = 0f) {
        free[0] = maxOf(free[0], l)
        free[1] = maxOf(free[1], t)
        free[2] = maxOf(free[2], r)
        free[3] = maxOf(free[3], btm)
    }

    /** Where something spanning x0..x1 of the screen may start from the top. */
    private fun clearTop(x0: Float, x1: Float) =
        if (hole == null) topInset else if (hole.r > x0 && hole.l < x1) hole.b + 2 else 2f

    private fun covered(x: Float, width: Float, y: Float) =
        hole != null && oy + y < hole.b && ox + x + width > hole.l - 2 && ox + x < hole.r + 2

    /** [x], or the first place right of the camera when it is in the way. */
    private fun past(x: Float, width: Float, y: Float = 0f) = if (covered(x, width, y)) hole!!.r + 4 - ox else x

    /** For things that end at [right]: moved left of the camera when it is in the way. */
    private fun before(right: Float, width: Float, y: Float = 0f) =
        if (covered(right - width, width, y)) hole!!.l - 6 - ox else right

    /**
     * Places [list] from x0 to x1 in cells at least [min] wide, on up to three lines [rowH] apart, around the camera.
     * Returns the number of lines, so it also measures.
     */
    private fun <T> walk(list: List<T>, x0: Float, y: Float, x1: Float, rowH: Float, min: Float, max: Float,
                         center: Boolean = false, each: (T, Float, Float, Float) -> Unit = { _, _, _, _ -> }): Int {
        if (list.isEmpty()) return 1
        val room = x1 - x0
        var cell = min(room / list.size, max)
        if (cell < min) cell = room / maxOf(1, (room / min).toInt())
        var x = x0 + if (center && cell * list.size < room) (room - cell * list.size) / 2 else 0f
        var row = 0
        for (e in list) {
            x = past(x, cell, y + row * rowH)
            if (x + cell > x1 + 1 && row < 2) {
                row++
                x = past(x0, cell, y + row * rowH)
            }
            if (x + cell > x1 + 1) break
            each(e, x, y + row * rowH, cell)
            x += cell
        }
        return row + 1
    }
    // the surface being painted: bars draw in their own coordinates, like on the desktop
    private var ox = 0f
    private var oy = 0f
    private var w = 0f
    private var h = 0f
    private var topInset = 0f
    private var bottomInset = 0f

    private fun surface(x: Float, y: Float, width: Float, height: Float) {
        ox = x
        oy = y
        w = width
        h = height
    }

    private fun rect(x: Float, y: Float, w: Float, h: Float, c: Int, a: Int = 255) = b.rect(ox + x, oy + y, w, h, c, a)
    private fun round(x: Float, y: Float, w: Float, h: Float, r: Float, c: Int, a: Int = 255) = b.round(ox + x, oy + y, w, h, r, c, a)
    private fun outline(x: Float, y: Float, w: Float, h: Float, r: Float, c: Int, width: Float = 1f) = b.outline(ox + x, oy + y, w, h, r, width, c)
    private fun disc(cx: Float, cy: Float, r: Float, c: Int, a: Int = 255) = b.disc(ox + cx, oy + cy, r, c, a)
    private fun ring(cx: Float, cy: Float, r: Float, width: Float, c: Int) = b.ring(ox + cx, oy + cy, r, width, c)
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, c: Int) = b.line(ox + x0, oy + y0, ox + x1, oy + y1, width, c)
    private fun poly(c: Int, vararg p: Float) = b.poly(c, *FloatArray(p.size) { p[it] + if (it % 2 == 0) ox else oy })
    private fun fade(x: Float, y: Float, w: Float, h: Float, c: Int, from: Int, to: Int, across: Boolean = false) =
        b.fade(ox + x, oy + y, w, h, c, from, to, across)

    private fun text(x: Float, cy: Float, t: String, size: Float, c: Int, align: Int = -1, bold: Boolean = false, gap: Float = 0f) =
        b.text(ox + x, oy + cy, t, size, c, align, bold, gap)

    private fun width(t: String, size: Float, bold: Boolean = false, gap: Float = 0f) = b.width(t, size, bold, gap)

    private fun fit(t: String, size: Float, max: Float): String {
        if (width(t, size) <= max) return t
        var n = t.length
        while (n > 0 && width(t.substring(0, n) + "…", size) > max) n--
        return if (n == 0) "" else t.substring(0, n) + "…"
    }

    private fun icon(t: Task, cx: Float, cy: Float, size: Float) = b.icon(t.key, ox + cx, oy + cy, size)
    private fun logo(cx: Float, cy: Float, size: Float, tint: Int? = null) = b.logo(ox + cx, oy + cy, size, tint)
    private fun hit(x: Float, y: Float, w: Float, h: Float, touch: Touch) {
        areas.add(Area(ox + x, oy + y, w, h, touch))
    }

    private fun card(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Int, edge: Int? = null) {
        round(x - 1, y + 2, w + 2, h + 3, r + 2, 0, 35)
        round(x, y + 3, w, h + 1, r, 0, 45)
        round(x, y, w, h, r, fill)
        if (edge != null) outline(x, y, w, h, r, edge)
    }

    private fun glass(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Int, alpha: Int, edge: Int) {
        val radius = min(r, min(w, h) / 2)
        round(x, y, w, h, radius, fill, alpha)
        outline(x, y, w, h, radius, edge)
    }

    /** The "show desktop" sign: a small screen. */
    private fun screen(cx: Float, cy: Float, size: Float, c: Int) {
        val k = size / 18f
        val x = cx - 9 * k
        val y = cy - 8 * k
        fun seg(a: Float, b2: Float, c2: Float, d: Float) = line(x + a * k, y + b2 * k, x + c2 * k, y + d * k, maxOf(1f, 1.6f * k), c)
        seg(1f, 1f, 17f, 1f)
        seg(17f, 1f, 17f, 12f)
        seg(17f, 12f, 1f, 12f)
        seg(1f, 12f, 1f, 1f)
        seg(5f, 15f, 13f, 15f)
    }

    /** The pager of the desktop: a tap goes to the next workspace. */
    private fun nextDesk(cx: Float, cy: Float, w: Float, h: Float, color: Int) {
        text(cx, cy, "${s.page + 1}/${s.pages}", 12f, color, 0, true)
        hit(cx - w / 2, cy - h / 2, w, h, Touch.NextDesk)
    }

    fun paint(id: String, top: Float, bottom: Float): List<Area> {
        topInset = top
        bottomInset = bottom
        val look = LOOKS[id]
        if (look != null) modern(id, look) else when (id) {
            "kyanite" -> kyanite()
            "panel" -> panel()
            "samurai" -> samurai()
            "washi" -> washi()
            "cies" -> cies()
            "bandeira" -> bandeira()
            "meigas" -> meigas()
            "sargadelos" -> sargadelos()
            else -> dojo()
        }
        return areas
    }

    // ---------------------------------------------------------------- the second family: a table of bars

    private fun modern(id: String, l: Look) {
        val topH = when (l.top) { NONE -> 0f; MENU, ACTIVITIES -> 30f; STATUS -> 34f; PANEL -> 40f; PILLS -> 46f; else -> 92f }
        var sideW = when (l.side) { NONE -> 0f; LEFTDOCK -> 58f; RAIL -> 68f; RUNES -> 84f; else -> 60f }
        var used = topInset
        if (topH > 0) {
            val y = if (hole != null) 0f else topInset
            val base = if (hole != null && l.top != STARS) maxOf(topH, hole.b + 6) else topH
            surface(0f, y, W, base)
            used = y + topBar(id, l, base)
            keep(t = used)
        }
        var bottom = bottomInset
        if (l.bottom != NONE) {
            bottom += bottomBar(id, l)
            keep(btm = bottom)
        }
        if (sideW > 0) {
            val x = if (l.side == RIGHTDOCK) W - sideW else 0f
            val y = if (topH > 0) used else clearTop(x, x + sideW)
            // too many apps for one column (a phone on its side)
            val need = s.entries.size * (if (l.side == RAIL || l.side == RUNES) 44f else 34f)
            val cols = if (need > H - y - bottom - (if (l.side == RUNES) 158 else 16)) 2 else 1
            if (cols == 2) sideW += if (l.side == RAIL || l.side == RUNES) 56f else 44f
            surface(if (l.side == RIGHTDOCK) W - sideW else 0f, y, sideW, H - y - bottom)
            sideBar(id, l, cols)
            if (l.side == RIGHTDOCK) keep(r = sideW) else keep(l = sideW)
        }
    }

    /** The menu button: the K, on a shield for the knights. */
    private fun start(id: String, l: Look, cx: Float, cy: Float, size: Float) {
        if (id == "caballeros") {
            round(cx - size / 2, cy - size / 2, size, size, size / 4, 0x8C8C8E)
            round(cx - size / 2 + 2, cy - size / 2 + 2, size - 4, size - 4, size / 4, 0x101012)
            logo(cx, cy, size * 0.62f, 0xD6D6D6)
            rect(cx - size / 4, cy + size / 2 - 5, size / 2, 2f, l.accent)
        } else logo(cx, cy, size * 0.85f, if (id == "mago") l.accent else null)
        hit(cx - size / 2 - 4, cy - size / 2 - 4, size + 8, size + 8, Touch.Menu)
    }

    private fun showDesktop(fg: Int, cx: Float, cy: Float) {
        screen(cx, cy, 15f, fg)
        hit(cx - 14, cy - 14, 28f, 28f, Touch.Desktop)
    }

    /** The pager: the number of the workspace; a tap goes to the next one. */
    private fun pager(l: Look, x: Float, cy: Float, numbers: Boolean, fg: Int) {
        if (numbers) round(x + 1, cy - 12, 24f, 24f, 3f, l.accent) else disc(x + 13, cy, 9f, l.accent)
        text(x + 13, cy, "${s.page + 1}", 12f, l.onAccent, 0, true)
        hit(x, cy - 16, 28f, 32f, Touch.NextDesk)
    }

    private fun pill(l: Look, x: Float, y: Float, w: Float, h: Float, r: Float) = glass(x, y, w, h, r, l.bar, l.alpha, l.field)

    /** One app of a bar: its icon, the mark of a running one and, with [name], what it is. */
    private fun cellIcon(l: Look, e: Task, x: Float, y: Float, cell: Float, h: Float, size: Float, name: Boolean) {
        if (e.active) round(x + 1, y + 2, cell - 2, h - 4, 8f, l.field)
        icon(e, x + cell / 2, if (name) y + h / 2 - 7 else y + h / 2, min(size, cell - 6))
        if (name) text(x + cell / 2, y + h - 10, fit(e.label, 9f, cell - 4), 9f, if (e.active) l.accent else l.fg, 0)
        if (e.running) {
            val m = min(if (e.active) 18f else 5f, cell)
            rect(x + (cell - m) / 2, y + h - 3, m, 2f, l.accent)
        }
        hit(x, y, cell, h, Touch.Open(e.key))
    }

    private fun slot(n: Int, room: Float, max: Float) = maxOf(22f, min(room / maxOf(n, 1), max))

    private fun topBar(id: String, l: Look, base: Float): Float {
        val cy = if (l.top == STARS) maxOf(20f, if (hole != null) hole.b / 2 else 0f) else base / 2
        var left = 8f
        val startW = if (l.top == ACTIVITIES) 100f else 44f
        left = past(left, startW - 8, cy - 13)
        var x = left + startW
        val lanceRoom = if (id == "caballeros") 20f else 0f
        var right = before(w - 12, width(s.time, 13f, true) + 14, cy - 10)
        val clockAt = right
        val tw = width(s.time, 13f, true)
        var pinsEnd = right - tw - 24
        // how tall: the apps of the bar may need more lines
        var total = base
        if (l.top == PANEL) total += (walk(s.pins, x + lanceRoom, cy - 17, pinsEnd, 34f, 34f, 36f) - 1) * 34f
        if (l.top == STARS) {
            val shift = if (hole != null) maxOf(0f, hole.b - 16) else 0f
            val rows = (min(s.entries.size, 14) + 6) / 7
            total = 92f + shift + maxOf(0, rows - 1) * 58f
        }

        if (l.top == PANEL || l.top == MENU || l.top == ACTIVITIES) {
            rect(0f, 0f, w, total, l.bar, l.alpha)
            rect(0f, -oy, w, oy, l.bar, l.alpha)
            rect(0f, total - 1, w, 1f, 0x101010)
        } else if (l.top == STATUS && id == "brote") {
            // dark text needs a pale band over a photograph
            rect(0f, -oy, w, total + oy, l.bar, 185)
        }
        fun label(x: Float, t: String, align: Int) {
            if ((l.top == STATUS || l.top == STARS) && id != "brote") text(x + 1, cy + 1, t, 13f, 0, align, true)
            text(x, cy, t, 13f, l.fg, align, true)
        }

        if (l.top == PILLS) pill(l, left - 2, cy - 17, 36f, 34f, 16f)
        if (l.top == ACTIVITIES) {
            label(left + 4, "Activities", -1)
            hit(left - 8, 0f, 100f, base, Touch.Menu)
        } else start(id, l, left + 15, cy, 28f)
        if (l.top == PANEL) {
            if (id == "caballeros") x += b.lance(ox + x, oy + cy - 19, 38f) + 8
            walk(s.pins, x, cy - 17, pinsEnd, 34f, 34f, 36f) { pin, px, py, cell ->
                icon(pin, px + cell / 2, py + 17, 27f)
                hit(px, py, cell, 34f, Touch.Open(pin.key))
            }
        }
        if (l.top == PILLS) pill(l, right - tw - 14, cy - 17, tw + 22, 34f, 16f)
        if (l.top == PILLS) right -= 3
        label(right, s.time, 1)
        right = clockAt - tw - 24
        if (l.bottom != TASKS && l.top != PANEL) {
            right = before(right, 30f, cy - 10)
            showDesktop(l.fg, right - 10, cy)
            right -= 28
            right = before(right, 30f, cy - 10)
            if (l.top == PILLS) pill(l, right - 25, cy - 13, 30f, 26f, 13f)
            pager(l, right - 23, cy, false, l.fg)
            right -= 32
        }
        if (l.top == PILLS) {
            x += 6
            // names when they fit, the icons of the apps when they do not
            val cell = min((right - x) / maxOf(s.recents.size, 1), 130f)
            for (t in s.recents) {
                x = past(x, cell, cy - 13)
                if (cell < 26 || x + cell > right + 1) break
                pill(l, x + 1, cy - 15, cell - 3, 30f, 14f)
                if (cell < 80) icon(t, x + cell / 2, cy, min(22f, cell - 8))
                else {
                    icon(t, x + 16, cy, 18f)
                    text(x + 28, cy, fit(t.label, 11f, cell - 36), 11f, l.fg)
                }
                if (t.active) rect(x + cell / 2 - 5, cy + 12, 10f, 2f, l.accent)
                hit(x, 0f, cell, base, Touch.Open(t.key))
                x += cell
            }
        }
        if (l.top == STARS) {
            // fixed places; the bright line joins the active app with its neighbour
            val list = s.entries.take(14)
            if (list.isEmpty()) return total
            val per = min(list.size, 7)
            val cell = slot(per, w - 20, 78f)
            val x0 = (w - cell * per) / 2
            val shift = if (hole != null) maxOf(0f, hole.b - 16) else 0f
            val heights = floatArrayOf(58f, 40f, 62f, 44f)
            fun at(i: Int) = x0 + (i % 7) * cell + cell / 2 to shift + heights[(i % 7) % 4] + (i / 7) * 58f
            for (i in 1 until list.size) if (i % 7 != 0) {
                val a = at(i - 1)
                val c = at(i)
                val lit = list[i].active || list[i - 1].active
                line(a.first, a.second, c.first, c.second, if (lit) 2f else 1f, if (lit) l.accent else l.dim)
            }
            list.forEachIndexed { i, e ->
                val (cx, sy) = at(i)
                if (e.active) disc(cx, sy, 24f, l.accent, 60)
                disc(cx, sy, 18f, if (e.running) l.accent else l.dim)
                disc(cx, sy, 16f, l.bar)
                icon(e, cx, sy, 22f)
                text(cx, sy + 27, fit(e.label, 9f, cell - 4), 9f, l.fg, 0)
                hit(cx - cell / 2, sy - 22, cell, 56f, Touch.Open(e.key))
            }
        }
        return total
    }

    /** Paints the bottom bar and returns its height. */
    private fun bottomBar(id: String, l: Look): Float {
        // measured first: the bar grows with its lines
        surface(0f, H, W, 0f)
        val right = 112f
        val startW = if (id == "lagoa") 96f else 50f
        val apps = s.entries
        val per = maxOf(1, ((W - 46) / 36).toInt())
        // the big dock has the menu in the middle, two cells wide
        val big: List<Task?> = apps.toMutableList<Task?>().apply {
            val at = (min(per, apps.size + 2) - 2).coerceAtLeast(0) / 2
            add(at, null)
            add(at, null)
        }
        val tall = when (l.bottom) {
            TASKS -> 40f
            TASKBAR, CENTERED -> 44f + (walk(apps, 4 + startW, 0f, W - right, 40f, 32f, 44f) - 1) * 40f
            DOCKED -> 66f + (walk(apps, 23f, 0f, W - 23, 48f, 36f, 58f) - 1) * 48f
            BIGDOCK -> 74f + (walk(big, 23f, 0f, W - 23, 50f, 36f, 58f) - 1) * 50f
            else -> 50f + (walk(apps, 6f, 0f, W - 6, 46f, 34f, 100f) - 1) * 46f
        }
        surface(0f, H - bottomInset - tall, W, tall)
        val cy = h / 2
        // the bar's own colour goes on under the navigation bar
        when (l.bottom) {
            TASKS -> {
                // light window list, like the classic two panel desktop
                val ink = 0x3C3A36
                rect(0f, 0f, w, h + bottomInset, 0xCCC8C1)
                rect(0f, 0f, w, 1f, 0xF2F0EC)
                showDesktop(ink, 20f, cy)
                pager(l, w - 34, cy, true, ink)
                var x = 44f
                val room = w - 34 - 8 - x
                val cell = slot(s.recents.size, room, 170f)
                for (t in s.recents) {
                    if (x + cell > 44 + room + 1) break
                    round(x, 5f, cell - 4, h - 9, 3f, if (t.active) 0xAAA69E else 0xC0BCB4)
                    if (cell < 84) icon(t, x + (cell - 4) / 2, cy, min(26f, cell - 8))
                    else {
                        icon(t, x + 16, cy, 22f)
                        text(x + 31, cy, fit(t.label, 12f, cell - 40), 12f, ink)
                    }
                    hit(x, 0f, cell, h, Touch.Open(t.key))
                    x += cell
                }
            }
            TASKBAR, CENTERED -> {
                rect(0f, 0f, w, h + bottomInset, l.bar, l.alpha)
                rect(0f, 0f, w, 1f, l.field)
                val last = h - 22
                var x = 4f
                if (l.bottom == CENTERED && apps.isNotEmpty()) {
                    val used = startW + apps.size * min((w - right - 4 - startW) / apps.size, 44f)
                    if (apps.size * 32f <= w - right - 4 - startW) x = maxOf(x, min((w - used) / 2, w - right - used))
                }
                if (id == "lagoa") {
                    round(x - 14, last - 21, 104f, 42f, 14f, 0x3C8C34)
                    logo(x + 16, last, 22f, 0xFFFFFF)
                    text(x + 32, last, "start", 16f, 0xFFFFFF, -1, true)
                    hit(0f, 0f, x + startW - 4, h, Touch.Menu)
                } else start(id, l, x + 22, last, 30f)
                walk(apps, x + startW, 2f, if (l.bottom == CENTERED && x > 4) x + startW + apps.size * 44f else w - right, 40f, 32f,
                    44f) { e, ax, ay, cell -> cellIcon(l, e, ax, ay, cell, 40f, 28f, false) }
                text(w - 10, last, s.time, 13f, l.fg, 1)
                val edge = w - 20 - width(s.time, 13f)
                showDesktop(l.fg, edge - 12, last)
                pager(l, edge - 54, last, false, l.fg)
            }
            DOCKED, BIGDOCK -> {
                val isBig = l.bottom == BIGDOCK
                val list: List<Task?> = if (isBig) big else apps
                val rowH = if (isBig) 50f else 48f
                var lo = w
                var hi = 0f
                walk(list, 23f, 0f, w - 23, rowH, 36f, 58f, true) { _, ax, _, cell ->
                    lo = min(lo, ax)
                    hi = maxOf(hi, ax + cell)
                }
                if (list.isEmpty()) return tall
                pill(l, lo - 8, 8f, hi - lo + 16, h - 16, 22f)
                var menuDone = false
                walk(list, 23f, (h - rowH * ((tall - (if (isBig) 74f else 66f)) / rowH + 1)) / 2, w - 23, rowH, 36f, 58f,
                    true) { e, ax, ay, cell ->
                    if (e != null) cellIcon(l, e, ax, ay, cell, rowH - 2, if (isBig) 32f else 36f, false)
                    else if (!menuDone) {
                        menuDone = true
                        disc(ax + cell, ay + rowH / 2, 28f, l.accent)
                        logo(ax + cell, ay + rowH / 2, 30f, l.onAccent)
                        hit(ax, ay, cell * 2, rowH, Touch.Menu)
                    }
                }
            }
            LEDGE -> {
                rect(0f, 4f, w, h - 4 + bottomInset, l.bar, l.alpha)
                rect(0f, 4f, w, 2f, l.accent)
                walk(apps, 6f, 6f, w - 6, 46f, 34f, 100f, true) { e, ax, ay, cell ->
                    cellIcon(l, e, ax, ay, cell, 44f, 26f, cell >= 52)
                }
            }
        }
        return tall
    }

    private fun sideBar(id: String, l: Look, cols: Int) {
        val cx = w / 2
        val list = s.entries
        val per = (list.size + cols - 1) / cols
        val cw = w / cols
        when (l.side) {
            LEFTDOCK, RIGHTDOCK -> {
                rect(0f, 0f, w, h + bottomInset, l.bar, if (l.side == RIGHTDOCK) 90 else l.alpha)
                val cell = slot(per, h - 16, 52f)
                list.forEachIndexed { i, e ->
                    val x = (i / per) * cw
                    val y = 8 + (i % per) * cell
                    if (y + cell > h + 1) return@forEachIndexed
                    if (e.active) round(x + 5, y + 2, cw - 10, cell - 4, 8f, l.field)
                    icon(e, x + cw / 2, y + cell / 2, min(34f, cell - 6))
                    if (e.running) rect(if (l.side == LEFTDOCK) x + 1 else x + cw - 4, y + cell / 2 - 4, 3f, 8f, l.accent)
                    hit(x, y, cw, cell, Touch.Open(e.key))
                }
            }
            RAIL, RUNES -> {
                val runes = l.side == RUNES
                var y = 6f
                if (runes) {
                    text(cx, 20f, s.time, 20f, l.fg, 0, true)
                    text(cx, 40f, s.short, 10f, l.dim, 0)
                    start(id, l, cx, 70f, 30f)
                    y = 94f
                }
                val foot = if (runes) 64f else 8f
                val cell = slot(per, h - y - foot - 8, 64f)
                if (!runes) {
                    pill(l, 5f, y, w - 10, min(per * cell + 8, h - y), 20f)
                    y += 4
                }
                list.forEachIndexed { i, e ->
                    val x = (i / per) * cw
                    val top = y + (i % per) * cell
                    if (top + cell > h - foot + 1) return@forEachIndexed
                    val mx = x + cw / 2
                    // short cells drop the name and keep a large icon
                    val named = cell >= 46
                    val iy = top + cell / 2 - if (named) 7 else 0
                    val r = min(23f, cell / 2 - if (named) 7 else 1)
                    if (runes) {
                        if (e.active) disc(mx, iy, r + 3, l.accent, 70)
                        disc(mx, iy, r, if (e.active) l.accent else l.dim)
                        disc(mx, iy, r - 2, l.bar, 245)
                    } else if (e.active) disc(mx, iy, r, l.accent)
                    icon(e, mx, iy, r * 1.3f)
                    if (named) text(mx, top + cell - 9, fit(e.label, 9f, cw - 8), 9f, if (e.active) l.accent else l.fg, 0)
                    if (e.running && !e.active) disc(x + 7, iy, 2.5f, l.accent)
                    hit(x, top, cw, cell, Touch.Open(e.key))
                }
                if (runes) {
                    pager(l, cx - 13, h - 46, false, l.fg)
                    showDesktop(l.fg, cx, h - 16)
                }
            }
        }
    }

    // ---------------------------------------------------------------- Dojo: a wooden rack on the left

    private fun dojo() {
        surface(0f, 0f, 66f, H)
        val paper = 0xEFE3C4
        // wood: planks of three browns
        rect(0f, 0f, w, h, 0x3A2413)
        var y = 0f
        while (y < h) {
            rect(0f, y + 9, w, 2f, 0x321F10)
            rect(0f, y + 11, w, 10f, 0x442B17)
            y += 21
        }
        rect(w - 2, 0f, 2f, h, 0x1B0F06)
        val from = clearTop(0f, 66f)
        surface(0f, from, 66f, H - from - bottomInset)
        keep(l = 66f, t = topInset, btm = bottomInset)
        val cx = w / 2

        disc(cx, 30f, 22f, 0xB08D55)
        disc(cx, 30f, 20f, 0x17120C)
        logo(cx, 30f, 30f)
        hit(0f, 6f, w, 48f, Touch.Menu)

        // from the bottom: show desktop, pager, clock
        val deskY = h - 14
        screen(cx, deskY, 18f, 0xF4E9D4)
        hit(0f, deskY - 12, w, 26f, Touch.Desktop)
        val py = deskY - 27
        rect(cx - 10, py - 10, 20f, 20f, paper)
        text(cx, py, "${s.page + 1}", 11f, 0x24160B, 0)
        hit(cx - 12, py - 12, 24f, 24f, Touch.NextDesk)

        val cy = py - 58
        rect(6f, cy, w - 12, 1f, 0x8A6A42)
        text(cx, cy + 13, s.time, 16f, 0xF4E9D4, 0, true)
        text(cx, cy + 28, s.short, 10f, 0xF4E9D4, 0)
        text(cx, cy + 40, USER, 10f, 0xCDB58C, 0)

        // the rack
        val top = 58f
        val list = s.entries
        val room = cy - 4 - top
        if (list.isEmpty() || room < 20) return
        // one column; two of small keys when there are too many for that
        val cols = if (room / list.size < 27) 2 else 1
        val rows = (list.size + cols - 1) / cols
        val slot = maxOf(20f, min(room / rows, 46f))
        val kx = if (cols == 1) 11f else 7f
        val kw = if (cols == 1) 44f else 25f
        list.forEachIndexed { k, e ->
            val col = k % cols
            val ky = top + (k / cols) * slot
            if (ky + slot > top + room + 1) return
            val bx = kx + col * (kw + 2)
            val bh = slot - if (cols == 1) 4 else 2
            round(bx, ky, kw, bh, 4f, 0x6B4D2C)
            round(bx + 1, ky + 1, kw - 2, bh - 2, 3f, if (e.active) paper else 0x241A10)
            icon(e, bx + kw / 2, ky + bh / 2, min(28f, min(bh, kw) - 5))
            if (e.running) {
                val mh = if (e.active) bh * 2 / 3 else bh / 4
                val mx = if (cols == 1 || col == 0) 2f else w - 7
                round(mx, ky + (bh - mh) / 2, 4f, mh, 2f, paper)
            }
            if (cols == 1) hit(0f, ky, w, bh, Touch.Open(e.key)) else hit(bx, ky, kw, bh, Touch.Open(e.key))
        }
    }

    // ---------------------------------------------------------------- Kyanite: no bar, icons on a mist-blue fade

    private fun kyanite() {
        val list = s.entries
        surface(0f, H, W, 0f)
        val rows = walk(list, 6f, 0f, W - 6, 34f, 34f, 52f)
        val tall = 60f + (rows - 1) * 34f
        surface(0f, H - bottomInset - tall, W, tall)
        keep(t = topInset, btm = bottomInset + tall)
        val navy = 0x051024
        fade(0f, 0f, w, h / 2, navy, 0, 150)
        fade(0f, h / 2, w, h / 2 + bottomInset, navy, 150, 225)

        // icons on top, the rest in a row below them
        val y = h - 15
        logo(22f, y, 24f)
        hit(0f, y - 15, 52f, 30f, Touch.Menu)
        val right = w - 12
        text(right, y, s.time, 18f, 0xEAF4FF, 1, false, 3f)
        val x = right - width(s.time, 18f, false, 3f) - 30
        screen(x, y, 15f, 0x8FB4E0)
        hit(x - 18, y - 14, 36f, 28f, Touch.Desktop)
        nextDesk(x - 44, y, 44f, 28f, 0x54B9FB)

        walk(list, 6f, h - 62 - (rows - 1) * 34f, w - 6, 34f, 34f, 52f, true) { e, ix, iy, cell ->
            icon(e, ix + cell / 2, iy + 14, min(28f, cell - 6))
            if (e.running) {
                val lw = min(if (e.active) 30f else 8f, cell)
                rect(ix + (cell - lw) / 2, iy + 30, lw, 2f, if (e.active) 0x54B9FB else 0x8FB4E0)
            }
            hit(ix, iy - 2, cell, 34f, Touch.Open(e.key))
        }
    }

    // ---------------------------------------------------------------- Panel: an instrument column on the right

    private fun panel() {
        val pw = 178f
        surface(W - pw, 0f, pw, H)
        fade(0f, 0f, w, h, 0x34332E, 255, 255, true)
        rect(0f, 0f, 2f, h, 0x171612)
        val from = clearTop(W - pw, W)
        surface(W - pw, from, pw, H - from - bottomInset)
        keep(r = pw, t = topInset, btm = bottomInset)
        fun sep(y: Float) {
            rect(0f, y, w, 1f, 0x171612)
            rect(0f, y + 1, w, 1f, 0x47463F)
        }
        val pad = 10f
        val inner = w - 2 * pad

        // clock
        round(pad, 7f, inner, 42f, 4f, 0x0D1410)
        text(w / 2, 28f, s.time, 30f, 0x7CF2B0, 0, false, 3f)
        val dy = 59f
        text(pad, dy, "${s.weekday} ${s.day} ${s.month}".uppercase(), 10f, 0xB4B1A9)
        text(pad + inner, dy, USER, 10f, 0xB4B1A9, 1)
        var y = dy + 10
        sep(y)

        // launchers: the menu and the pins, three per row
        text(pad, y + 11, "LAUNCH", 9f, 0x8C8A82, -1, false, 2f)
        y += 21
        val gap = 4f
        val low = H < 600
        val per = if (low) 4 else 3
        val tw = (inner - (per - 1) * gap) / per
        val th = if (low) 28f else 34f
        val count = min(s.pins.size + 1, per * 5)
        for (i in 0 until count) {
            val x = pad + (i % per) * (tw + gap)
            val ty = y + (i / per) * (th + gap)
            round(x, ty, tw, th, 4f, if (i == 0) 0x1D1C18 else 0x3B3A34)
            if (i == 0) logo(x + tw / 2, ty + th / 2, 24f) else icon(s.pins[i - 1], x + tw / 2, ty + th / 2, th - 10)
            hit(x, ty, tw, th, if (i == 0) Touch.Menu else Touch.Open(s.pins[i - 1].key))
        }
        y += ((count + per - 1) / per) * (th + gap) + 2
        sep(y)

        // pager and show desktop at the bottom
        val foot = h - 48
        sep(foot)
        val showW = 30f
        val cells = inner - showW - gap
        val cell = cells / s.pages
        for (i in 0 until s.pages) {
            val x = pad + i * cell
            rect(x + 1, foot + 6, cell - 2, 36f, if (i == s.page) 0x2E4664 else 0x3B3A34)
            if (i == s.page) outline(x + 1, foot + 6, cell - 2, 36f, 0f, 0x64B0FE)
            text(x + cell / 2, foot + 24, "${i + 1}", 12f, 0xFFFFFF, 0)
            hit(x, foot, cell, 48f, Touch.Workspace(i))
        }
        val sx = w - pad - showW
        round(sx, foot + 6, showW, 36f, 4f, 0x3B3A34)
        screen(sx + showW / 2, foot + 24, 18f, 0xFFFFFF)
        hit(sx, foot, showW, 48f, Touch.Desktop)

        // the recent apps fill what is left
        if (foot - y < 40) return
        text(pad, y + 11, "WINDOWS", 9f, 0x8C8A82, -1, false, 2f)
        y += 21
        val n = s.recents.size
        val room = foot - y - 2
        if (n == 0 || room < 16) return
        val row = maxOf(16f, min(room / n, 30f))
        for (t in s.recents) {
            if (y + row > foot) break
            if (t.active) round(pad, y, inner, row - 1, 4f, 0x1D1C18)
            val cy = y + row / 2
            if (t.active) rect(pad, y + 3, 2f, row - 7, 0x64B0FE)
            icon(t, pad + 13, cy, min(20f, row - 4))
            val size = maxOf(10f, min(12f, row - 3))
            text(pad + 28, cy, fit(t.label, size, inner - 32), size, 0xFFFFFF)
            hit(0f, y, w, row, Touch.Open(t.key))
            y += row
        }
    }

    // ---------------------------------------------------------------- Samurai: the edge of a blade, no bar

    private fun blade(x: Float, y: Float, bw: Float, bh: Float, skew: Float, c: Int) =
        poly(c, x + skew, y, x + skew + bw, y, x + bw, y + bh, x, y + bh)

    private fun samurai() {
        val blue = 0x4E95FF
        val top = if (hole != null) 0f else topInset
        val base = if (hole != null) maxOf(46f, hole.b + 4) else 46f
        surface(0f, top, W, base)
        val cy0 = base / 2
        val lx = past(10f, 54f, cy0 - 15)
        val first = lx + 56
        val right = before(w - 8, 70f, cy0 - 12)
        val limit = right - maxOf(width(s.time, 20f, false, 2f), width(s.short, 11f)) - 12
        val rows = walk(s.pins, first, cy0 - 20, limit, 40f, 32f, 46f)
        val tall = base + (rows - 1) * 40f
        keep(t = top + tall + 6)
        rect(0f, -top, w, top, 0x000000, 235)
        fade(0f, 0f, w, tall + 4, 0x000000, 235, 0)
        val ly = tall
        val len = min(560f, w)
        fade(0f, ly, len * 3 / 5, 2f, 0xFFFFFF, 255, 200, true)
        fade(len * 3 / 5, ly, len - len * 3 / 5, 2f, 0xBFC6D2, 200, 0, true)
        blade(72f, ly - 6, 6f, 12f, 4f, blue)
        logo(lx + 27, cy0, 30f)
        hit(lx, 0f, 54f, base, Touch.Menu)
        text(right, cy0 - 5, s.time, 20f, 0xF3F3F3, 1, false, 2f)
        text(right, cy0 + 14, s.short, 11f, 0xE4E4E4, 1)
        walk(s.pins, first, cy0 - 20, limit, 40f, 32f, 46f) { pin, px, py, cell ->
            icon(pin, px + cell / 2, py + 20, min(28f, cell - 4))
            hit(px, py, cell, 40f, Touch.Open(pin.key))
        }

        surface(0f, H - bottomInset - 46, W, 46f)
        keep(btm = bottomInset + 46)
        fade(0f, 0f, w, h, 0x000000, 0, 240)
        rect(0f, h, w, bottomInset, 0x000000, 240)
        val blen = min(600f, w)
        fade(w - blen, 1f, blen * 2 / 5, 2f, 0xBFC6D2, 0, 200, true)
        fade(w - blen + blen * 2 / 5, 1f, blen - blen * 2 / 5, 2f, 0xFFFFFF, 200, 255, true)
        val cy = h - 21
        val y0 = cy - 21
        var x = 10f
        screen(x + 22, cy, 18f, 0xFFFFFF)
        hit(x, y0, 44f, h - y0, Touch.Desktop)
        x += 48
        val pagerX = w - 48
        disc(w - 27, cy, 17f, blue)
        nextDesk(w - 27, cy, 42f, 42f, 0xFFFFFF)
        val n = s.recents.size
        val room = pagerX - 8 - x
        if (n == 0 || room < 24) return
        // too many for names: icons, the active one crossed by the blade mark
        if (room / n < 104) {
            val slot = maxOf(20f, min(room / n, 44f))
            for (t in s.recents) {
                if (x + slot > pagerX) break
                if (t.active) rect(x + 4, h - 5, slot - 8, 3f, blue)
                icon(t, x + slot / 2, cy, min(24f, slot - 4))
                hit(x, y0, slot, h - y0, Touch.Open(t.key))
                x += slot
            }
            return
        }
        for (t in s.recents) {
            val size = if (t.active) 15f else 13f
            val mark = if (t.active) 20f else 0f
            val label = fit(t.label, size, min(room / n, 190f) - 28 - mark)
            val cell = width(label, size, false, 1f) + 28 + mark
            if (x + cell > pagerX - 8) break
            if (t.active) blade(x + 14, cy - 12, 4f, 24f, 10f, blue)
            text(x + 14 + mark, cy, label, size, if (t.active) 0xFFFFFF else 0xA9A9A9, -1, false, 1f)
            hit(x, y0, cell, h - y0, Touch.Open(t.key))
            x += cell
        }
    }

    // ---------------------------------------------------------------- Washi: a clock on paper and an ensō that opens a fan

    private val paper = 0xFEFDF8
    private val edge = 0xD8D0BC
    private val ink = 0x202328

    private fun enso(x: Float, y: Float) {
        val k = 76f / 66f
        disc(x + 33 * k, y + 33 * k, 32 * k, paper)
        val curves = arrayOf(
            floatArrayOf(48f, 12f, 36f, 2f, 14f, 8f, 8f, 26f),
            floatArrayOf(8f, 26f, 3f, 44f, 18f, 60f, 36f, 59f),
            floatArrayOf(36f, 59f, 52f, 58f, 62f, 45f, 60f, 31f),
            floatArrayOf(60f, 31f, 59.5f, 27.5f, 58f, 24f, 56.5f, 21.5f),
            floatArrayOf(56.5f, 21.5f, 55.5f, 20f, 55f, 19f, 54f, 18f)
        )
        var lx = Float.NaN
        var ly = 0f
        for (c in curves) for (i in 0..14) {
            val t = i / 14f
            val m = 1 - t
            val f = floatArrayOf(m * m * m, 3 * m * m * t, 3 * m * t * t, t * t * t)
            val px = x + k * (f[0] * c[0] + f[1] * c[2] + f[2] * c[4] + f[3] * c[6])
            val py = y + k * (f[0] * c[1] + f[1] * c[3] + f[2] * c[5] + f[3] * c[7])
            if (!lx.isNaN()) line(lx, ly, px, py, 5 * k, ink)
            lx = px
            ly = py
        }
        hit(x, y, 76f, 76f, Touch.Fan)
    }

    private fun washi() {
        val date = "${s.weekday} ${s.day} ${s.month} · $USER"
        val cw = min(maxOf(width(s.time, 46f, false, 3f), width(date, 13f)) + 32, W - 16)
        val from = clearTop(8f, 8f + cw)
        surface(0f, from, min(330f, W), 96f)
        keep(t = from + 92, btm = bottomInset + 96)
        card(8f, 6f, cw, 80f, 1f, paper, edge)
        text(24f, 37f, s.time, 46f, ink, -1, false, 3f)
        text(24f, 70f, date, 13f, 0x5F5B52)

        surface(0f, 0f, W, H - bottomInset)
        enso(w - 92, h - 90)
        if (!s.fan) return
        val cx = w - 54
        val cy = h - 52
        // the menu and the pins on arcs around the circle
        val count = s.pins.size + 1
        var i = 0
        for ((radius, room) in listOf(104f to 5, 158f to 7, 212f to 9)) {
            val here = min(room, count - i)
            if (here <= 0) break
            val step = min(88f / (room - 1), 29f)
            for (k in 0 until here) {
                val a = (2 + k * step) * PI.toFloat() / 180
                val x = cx - radius * cos(a)
                val y = cy - radius * sin(a)
                card(x - 24, y - 24, 48f, 48f, 24f, paper, edge)
                if (i == 0) logo(x, y, 28f) else icon(s.pins[i - 1], x, y, 26f)
                hit(x - 24, y - 24, 48f, 48f, if (i == 0) Touch.Menu else Touch.Open(s.pins[i - 1].key))
                i++
            }
        }
        // recent apps on paper slips, up the left side
        val top = h - 340
        val slips = s.recents.take(6)
        val step = maxOf(22f, min((340f - 58) / maxOf(slips.size, 1), 44f))
        val sh = min(38f, step - 3)
        var y = h - 12 - sh
        val offsets = floatArrayOf(8f, 18f, 30f, 42f, 56f, 72f)
        slips.forEachIndexed { k, t ->
            if (y < top) return@forEachIndexed
            val x = offsets[min(k, offsets.size - 1)]
            card(x, y, 118f, sh, 6f, paper, edge)
            if (t.active) rect(x + 3, y + 6, 4f, sh - 12, 0xB4432F)
            icon(t, x + 22, y + sh / 2, min(22f, sh - 6))
            val tx = x + 38
            text(tx, y + sh / 2, fit(t.label, 13f, x + 118 - tx - 8), 13f, ink, -1, t.active)
            hit(x, y, 118f, sh, Touch.Open(t.key))
            y -= step
        }
        // pager and show desktop above the arcs
        var x = w - 12 - 2 * 42 + 8
        val py = h - 316
        disc(x + 17, py, 17f, ink)
        text(x + 17, py, "${s.page + 1}", 13f, 0xFFFFFF, 0)
        hit(x, py - 17, 34f, 34f, Touch.NextDesk)
        x += 42
        disc(x + 17, py, 17f, ink)
        disc(x + 17, py, 15f, paper)
        screen(x + 17, py, 17f, ink)
        hit(x, py - 17, 34f, 34f, Touch.Desktop)
    }

    // ---------------------------------------------------------------- Cíes: square tiles in the corners

    private val cream = 0xFEFAEF
    private val sea = 0x116E73
    private val deep = 0x1A3C3E

    private fun tile(x: Float, y: Float, touch: Touch?, fill: Int) {
        card(x, y, 56f, 56f, 11f, fill)
        if (touch != null) hit(x, y, 56f, 56f, touch)
    }

    private fun tileLabel(x: Float, y: Float, label: String) =
        text(x + 28, y + 46, fit(label.removePrefix("Kyanite "), 9f, 52f), 9f, deep, 0)

    private fun cies() {
        val size = 56f
        val gap = 8f
        val from = clearTop(W - 136, W)
        surface(W - 136, from, 136f, H - from - bottomInset - 66)
        keep(r = 136f, t = topInset, btm = bottomInset + 72)
        val x0 = w - gap - 2 * size - gap
        fun at(i: Int) = x0 + (i % 2) * (size + gap) to gap + (i / 2) * (size + gap)
        var (x, y) = at(0)
        tile(x, y, Touch.Menu, cream)
        logo(x + size / 2, y + size / 2, 34f)
        at(1).let { x = it.first; y = it.second }
        tile(x, y, null, sea)
        text(x + size / 2, y + 17, s.time, 17f, 0xFFFFFF, 0, true)
        text(x + size / 2, y + 33, s.short, 10f, 0xFFFFFF, 0)
        text(x + size / 2, y + 45, USER, 10f, 0xFFFFFF, 0)
        for ((i, pin) in s.pins.withIndex()) {
            at(i + 2).let { x = it.first; y = it.second }
            if (y + size > h) break
            tile(x, y, Touch.Open(pin.key), cream)
            icon(pin, x + size / 2, y + 23, 30f)
            tileLabel(x, y, pin.label)
        }

        surface(0f, H - bottomInset - 72, W, 72f)
        y = h - gap - size + 3
        // bottom right: show desktop and the pager
        val dx = w - gap - size
        tile(dx, y, Touch.Desktop, cream)
        screen(dx + size / 2, y + 23, 18f, sea)
        tileLabel(dx, y, "Desktop")
        val px = dx - gap - size
        card(px, y, size, size, 11f, cream)
        nextDesk(px + size / 2, y + size / 2, size, size, sea)
        // bottom left: one tile per recent app, the active one raised
        val n = s.recents.size
        val room = px - 2 * gap
        if (n == 0 || room < 24) return
        val small = n * (size + gap) - gap > room
        val g = if (small) 4f else gap
        val side = if (small) maxOf(22f, min((room + g) / n - g, size)) else size
        x = gap
        for (t in s.recents) {
            if (x + side > px - g) break
            val ty = y + size - side - if (t.active) 4 else 0
            if (t.active) round(x - 3, ty - 3, side + 6, side + 6, min(13f, side / 3), sea)
            card(x, ty, side, side, if (small) 6f else 11f, cream)
            if (side == size) {
                icon(t, x + size / 2, ty + 23, 30f)
                tileLabel(x, ty, t.label)
            } else icon(t, x + side / 2, ty + side / 2, min(30f, side - 8))
            hit(x, ty, side, side, Touch.Open(t.key))
            x += side + g
        }
    }

    // ---------------------------------------------------------------- Bandeira: a white band crossed by the blue stripe

    private fun bandeira() {
        val flag = 0x29A7E2
        val top = if (hole != null) 0f else topInset
        val bar = if (hole != null) maxOf(48f, hole.b + 6) else 48f
        surface(0f, top, W, bar)
        val cy = bar / 2
        val lx = past(4f, 36f, cy - 12)
        var right = before(w - 2, 30f, cy - 10)
        val desk = right - 30
        val clock = desk - 3
        val pageX = clock - width(s.time, 14f, true) - 22
        val lo = lx + 40
        val hi = pageX - 17
        val stripe = 22f
        // one band when everything fits; else the pinned apps get their own lines under it
        val one = lo + (s.pins.size + s.recents.size) * 30f + stripe <= hi
        val rows = if (one) 0 else walk(s.pins, 8f, bar, w - 8, 36f, 34f, 44f)
        val tall = bar + rows * 36f + if (one) 0f else 4f
        keep(t = top + tall + 4)
        rect(0f, -top, w, top + tall, 0xFFFFFF)
        fade(0f, tall, w, 4f, 0x0F3248, 50, 0)
        logo(lx + 18, cy, 26f)
        hit(lx, 0f, 40f, bar, Touch.Menu)
        screen(desk + 14, cy, 16f, 0x1E6792)
        hit(desk, 0f, 30f, bar, Touch.Desktop)
        text(clock, cy, s.time, 14f, 0x0F3248, 1, true)
        nextDesk(pageX, cy, 32f, bar, flag)
        val count = if (one) s.pins.size + s.recents.size else s.recents.size
        val slot = maxOf(24f, min((hi - lo - stripe) / maxOf(count, 1), 34f))
        var x = lo
        for (t in s.recents) {
            x = past(x, slot, cy - 12)
            if (x + slot > hi) break
            icon(t, x + slot / 2, cy, min(22f, slot - 3))
            if (t.active) rect(x + 2, bar - 9, slot - 4, 3f, flag)
            hit(x, 0f, slot, bar, Touch.Open(t.key))
            x += slot
        }
        poly(flag, x, 0f, x + stripe * 0.45f, 0f, x + stripe, bar, x + stripe * 0.55f, bar)
        x += stripe
        if (one) for (pin in s.pins) {
            icon(pin, x + slot / 2, cy, min(22f, slot - 3))
            hit(x, 0f, slot, bar, Touch.Open(pin.key))
            x += slot
        } else walk(s.pins, 8f, bar, w - 8, 36f, 34f, 44f) { pin, px, py, cell ->
            icon(pin, px + cell / 2, py + 17, 26f)
            hit(px, py, cell, 36f, Touch.Open(pin.key))
        }
    }

    // ---------------------------------------------------------------- Meigas: floating capsules, fireflies and a moon

    private val night = 0x1D1628
    private val dusk = 0x4B3A66
    private val moon = 0xF3ECFC
    private val mist = 0xA597BB

    private fun meigas() {
        val cw = min(540f, W - 16)
        val cx0 = (W - cw) / 2
        // the clock capsule stays below a camera in the middle
        val middle = hole != null && hole.r > W / 2 - 46 && hole.l < W / 2 + 46
        val from = if (hole == null) topInset else if (middle) hole.b else maxOf(0f, hole.b - 52)
        surface(0f, from, W, 60f)
        glass(cx0, 8f, cw, 44f, 24f, night, 235, dusk)
        var cy = 30f
        // the clock in the middle, with a glow
        val kw = 92f
        val kx = (w - kw) / 2
        for (i in 6 downTo 1) {
            val g = i * 1.6f
            glass(kx - g, 2 - min(g, 2f), kw + 2 * g, 56 + 2 * min(g, 2f), 32f, 0x72B7FC, 12, 0x2A2038)
        }
        glass(kx, 2f, kw, 56f, 30f, 0x130C1C, 255, 0x72B7FC)
        text(w / 2, 22f, s.time, 19f, moon, 0, true)
        text(w / 2, 41f, "${s.weekday} ${s.day} ${s.month}", 11f, mist, 0)
        // menu and pins: half on each side of the clock
        val room = (cw - kw) / 2 - 8
        // the K keeps room around it; pins that would crowd go to the capsule below
        val menuW = 46f
        val bw = 32f
        val leftPins = min((s.pins.size + 1) / 2, maxOf(0, ((room - menuW) / bw).toInt()))
        val side = maxOf(0, (room / bw).toInt())
        val size = 24f
        var x = cx0 + 4
        hit(x, 8f, menuW, 44f, Touch.Menu)
        logo(x + menuW / 2, cy, 26f)
        x += menuW
        for (pin in s.pins.take(leftPins)) {
            icon(pin, x + bw / 2, cy, size)
            hit(x, 8f, bw, 44f, Touch.Open(pin.key))
            x += bw
        }
        x = cx0 + cw - 4
        for (pin in s.pins.drop(leftPins).take(side).reversed()) {
            x -= bw
            icon(pin, x + bw / 2, cy, size)
            hit(x, 8f, bw, 44f, Touch.Open(pin.key))
        }
        // the pins that do not fit beside the clock get a capsule of their own
        val more = s.pins.drop(leftPins + min(side, s.pins.size - leftPins))
        var under = 60f
        if (more.isNotEmpty()) {
            val rows = walk(more, cx0 + 8, 64f, cx0 + cw - 8, 38f, 34f, 46f)
            glass(cx0, 62f, cw, rows * 38f + 4, 22f, night, 235, dusk)
            walk(more, cx0 + 8, 64f, cx0 + cw - 8, 38f, 34f, 46f, true) { pin, px, py, cell ->
                icon(pin, px + cell / 2, py + 19, 26f)
                hit(px, py, cell, 38f, Touch.Open(pin.key))
            }
            under += rows * 38f + 8
        }
        keep(t = from + under, btm = bottomInset + 56)

        surface(0f, H - bottomInset - 56, W, 56f)
        val deskW = 34f
        val moonW = 38f
        val pad = 6f
        val fixed = 2 * pad + deskW + 17 + moonW
        val n = s.recents.size
        val free = w - 16 - fixed
        val maxTask = if (n > 0) maxOf(20f, min(free / n, 170f)) else 0f
        // too many for names: icons
        val icons = n > 0 && maxTask < 74
        val widths = s.recents.map { if (icons) min(maxTask, 42f) else min(width(it.label, 13f) + 46, maxTask) }
        var total = fixed
        var shown = 0
        for (cell in widths) {
            if (total + cell > w - 16) break
            total += cell
            shown++
        }
        x = (w - total) / 2
        glass(x, 0f, total, 48f, 26f, night, 235, dusk)
        cy = 24f
        x += pad
        screen(x + deskW / 2, cy, 18f, mist)
        hit(x, 0f, deskW, 48f, Touch.Desktop)
        x += deskW
        s.recents.take(shown).forEachIndexed { i, t ->
            val cell = widths[i]
            if (t.active) round(x, cy - 20, cell, 40f, 20f, 0x2A2038)
            val fx = if (icons) x + cell / 2 else x + 20
            val fy = if (icons) cy + 15 else cy
            if (t.active) {
                disc(fx, fy, 10f, 0xFFC864, 45)
                disc(fx, fy, 6.5f, 0xFFC864, 90)
                disc(fx, fy, 3.5f, 0xFFD98A)
            } else disc(fx, fy, if (icons) 2f else 3.5f, dusk)
            if (icons) icon(t, x + cell / 2, cy - 3, min(22f, cell - 3))
            else text(x + 32, cy, fit(t.label, 13f, cell - 40), 13f, moon)
            hit(x, 0f, cell, 48f, Touch.Open(t.key))
            x += cell
        }
        x += 8
        rect(x, cy - 13, 1f, 26f, dusk)
        x += 9
        disc(x + moonW / 2, cy, 16f, moon)
        nextDesk(x + moonW / 2, cy, moonW, 48f, 0x130C1C)
    }

    // ---------------------------------------------------------------- Sargadelos: apps as beads on a thin line

    private fun sargadelos() {
        val list = s.entries
        surface(0f, H, W, 0f)
        val rows = walk(list, 10f, 0f, W - 10, 40f, 34f, 84f)
        val tall = 80f + (rows - 1) * 40f
        surface(0f, H - bottomInset - tall, W, tall)
        keep(t = topInset, btm = bottomInset + tall)
        val navy = 0x0A1A46
        val cobalt = 0x1C3470
        fade(0f, 0f, w, h / 2, navy, 0, 140)
        fade(0f, h / 2, w, h / 2 + bottomInset, navy, 140, 225)
        val x0 = 10f
        val x1 = w - 10
        // its own line, clear of the beads
        val by = h - 17
        disc(28f, by, 15f, 0xFFFFFF)
        disc(28f, by, 14f, cobalt)
        logo(28f, by, 20f, 0xFFFFFF)
        hit(2f, by - 17, 60f, 34f, Touch.Menu)
        text(x1, by, s.time, 17f, 0xFFFFFF, 1, false, 1f)
        val x = x1 - width(s.time, 17f, false, 1f) - 36
        screen(x + 13, by, 15f, 0xC3CEEC)
        hit(x, by - 16, 28f, 32f, Touch.Desktop)
        nextDesk(x - 30, by, 40f, 32f, 0xFFFFFF)
        val first = h - 42 - (rows - 1) * 40f
        for (r in 0 until rows) rect(x0, first + r * 40f, x1 - x0, 1f, 0xFFFFFF, 200)
        walk(list, x0, first - 34, x1, 40f, 34f, 84f, true) { e, ix, iy, cell ->
            val c = ix + cell / 2
            val y = iy + 34
            icon(e, c, y - 20, min(26f, cell - 6))
            val r = if (e.active) 6.5f else 4.5f
            disc(c, y, r, 0xFFFFFF)
            if (!e.running) disc(c, y, r - 1.2f, cobalt)
            hit(ix, iy, cell, 40f, Touch.Open(e.key))
        }
    }
}
