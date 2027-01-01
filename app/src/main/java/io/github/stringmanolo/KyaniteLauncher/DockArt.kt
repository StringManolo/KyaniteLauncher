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
    val fan: Boolean = false
) {
    val short = "$day $month"
    val date = "$weekday $month $day, $time"
    /** Pins first, then the recent apps that are not pinned. */
    val entries = pins + recents.filter { r -> pins.none { it.key == r.key } }
}

sealed class Touch {
    object Menu : Touch()
    object Desktop : Touch()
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

/**
 * Paints the bars of theme [id] on a screen [W] × [H] design pixels; [top] and [bottom] are kept free (notch,
 * navigation bar). Returns what can be touched; later areas are on top.
 */
class DockPainter(private val b: Brush, private val W: Float, private val H: Float, private val s: DockState) {
    private val areas = ArrayList<Area>()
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

    /** The pager of the desktop: a phone has one desktop, so it leads to the recent apps. */
    private fun nextDesk(cx: Float, cy: Float, w: Float, h: Float, color: Int) {
        text(cx, cy, "1/1", 12f, color, 0, true)
        hit(cx - w / 2, cy - h / 2, w, h, Touch.Desktop)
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
        val bottomH = when (l.bottom) { NONE -> 0f; TASKS -> 40f; TASKBAR, CENTERED -> 44f; LEDGE -> 48f; DOCKED -> 66f; else -> 74f }
        val sideW = when (l.side) { NONE -> 0f; LEFTDOCK -> 58f; RAIL -> 68f; RUNES -> 84f; else -> 60f }
        if (topH > 0) {
            surface(0f, 0f, W, topInset)
            if (l.top == PANEL || l.top == MENU || l.top == ACTIVITIES) rect(0f, 0f, w, h, l.bar, l.alpha)
            surface(0f, topInset, W, topH)
            topBar(id, l)
        }
        if (bottomH > 0) {
            surface(0f, H - bottomInset - bottomH, W, bottomH)
            bottomBar(id, l)
        }
        if (sideW > 0) {
            val y = topInset + topH
            surface(if (l.side == RIGHTDOCK) W - sideW else 0f, y, sideW, H - y - bottomH - bottomInset)
            sideBar(id, l)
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

    /** One desktop: one number, or one dot. */
    private fun pager(l: Look, x: Float, cy: Float, numbers: Boolean, fg: Int) {
        if (numbers) {
            round(x + 1, cy - 12, 24f, 24f, 3f, l.accent)
            text(x + 13, cy, "1", 12f, l.onAccent, 0)
        } else disc(x + 8, cy, 5f, l.accent)
        hit(x, cy - 14, if (numbers) 26f else 17f, 28f, Touch.Desktop)
    }

    private fun pill(l: Look, x: Float, y: Float, w: Float, h: Float, r: Float) = glass(x, y, w, h, r, l.bar, l.alpha, l.field)

    /** Pins and recent apps in a row of [slot] wide cells, with a mark under the running ones. */
    private fun row(l: Look, x0: Float, y: Float, slot: Float, h: Float, icon: Float, names: Boolean) {
        var x = x0
        for (e in s.entries) {
            if (x + slot > w + 1) break
            if (e.active) round(x + 1, y + 2, slot - 2, h - 4, 8f, l.field)
            icon(e, x + slot / 2, if (names) y + h / 2 - 7 else y + h / 2, min(icon, slot - 4))
            if (names) text(x + slot / 2, y + h - 10, fit(e.label, 9f, slot - 4), 9f, if (e.active) l.accent else l.fg, 0)
            if (e.running) {
                val m = min(if (e.active) 18f else 5f, slot)
                rect(x + (slot - m) / 2, y + h - 3, m, 2f, l.accent)
            }
            hit(x, y, slot, h, Touch.Open(e.key))
            x += slot
        }
    }

    private fun slot(n: Int, room: Float, max: Float) = maxOf(22f, min(room / maxOf(n, 1), max))

    private fun topBar(id: String, l: Look) {
        val cy = if (l.top == STARS) 20f else h / 2
        if (l.top == PANEL || l.top == MENU || l.top == ACTIVITIES) {
            rect(0f, 0f, w, h, l.bar, l.alpha)
            rect(0f, h - 1, w, 1f, 0x101010)
        } else if (l.top == STATUS && id == "brote") {
            // dark text needs a pale band over a photograph
            rect(0f, -topInset, w, h + topInset, l.bar, 185)
        }
        fun label(x: Float, t: String, align: Int) {
            if ((l.top == STATUS || l.top == STARS) && id != "brote") text(x + 1, cy + 1, t, 13f, 0, align, true)
            text(x, cy, t, 13f, l.fg, align, true)
        }

        var x = 8f
        if (l.top == PILLS) {
            pill(l, 6f, 6f, 34f, h - 12, 16f)
            x = 10f
        }
        if (l.top == ACTIVITIES) {
            label(12f, "Activities", -1)
            hit(0f, 0f, 92f, h, Touch.Menu)
            x = 100f
        } else {
            start(id, l, x + 13, cy, 26f)
            x += 36
        }
        if (l.top == PANEL) {
            if (id == "caballeros") x += b.lance(ox + x, oy + 1, h - 2) + 8
            for (pin in s.pins.take(8)) {
                icon(pin, x + 13, cy, 26f)
                hit(x, 0f, 30f, h, Touch.Open(pin.key))
                x += 34
            }
        }
        // on a narrow screen: just the clock on the right
        var right = w - 12
        val tw = width(s.time, 13f, true)
        if (l.top == PILLS) {
            pill(l, right - tw - 14, 6f, tw + 22, h - 12, 16f)
            right -= 3
        }
        label(right, s.time, 1)
        right -= tw + 24
        if (l.bottom != TASKS) {
            showDesktop(l.fg, right - 10, cy)
            right -= 28
            if (right - 17 > x) {
                if (l.top == PILLS) pill(l, right - 23, 10f, 29f, h - 20, 14f)
                pager(l, right - 17, cy, false, l.fg)
                right -= 29
            }
        }
        if (l.top == PILLS) {
            x += 12
            val cell = min((right - x) / maxOf(s.recents.size, 1), 130f)
            for (t in s.recents) {
                if (cell < 30 || x + cell > right) break
                pill(l, x, 8f, cell - 6, h - 16, 14f)
                disc(x + 12, cy, 4f, if (t.active) l.accent else l.dim)
                text(x + 20, cy, fit(t.label, 11f, cell - 30), 11f, l.fg)
                hit(x, 0f, cell, h, Touch.Open(t.key))
                x += cell
            }
        }
        if (l.top == STARS) {
            // fixed places; the bright line joins the active app with its neighbour
            val list = s.entries.take(7)
            if (list.isEmpty()) return
            val cell = slot(list.size, w - 20, 78f)
            val x0 = (w - cell * list.size) / 2
            val heights = floatArrayOf(58f, 34f, 62f, 40f)
            fun at(i: Int) = x0 + i * cell + cell / 2 to heights[i % 4]
            for (i in 1 until list.size) {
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
    }

    private fun bottomBar(id: String, l: Look) {
        val cy = h / 2
        val n = s.entries.size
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
                val room = w - 34 - 12 - x
                val cell = slot(s.recents.size, room, 170f)
                for (t in s.recents) {
                    if (x + cell > 44 + room + 1) break
                    round(x, 5f, cell - 4, h - 9, 3f, if (t.active) 0xAAA69E else 0xC0BCB4)
                    text(x + 8, cy, fit(t.label, 12f, cell - 18), 12f, ink)
                    hit(x, 0f, cell, h, Touch.Open(t.key))
                    x += cell
                }
            }
            TASKBAR, CENTERED -> {
                rect(0f, 0f, w, h + bottomInset, l.bar, l.alpha)
                rect(0f, 0f, w, 1f, l.field)
                val right = 117f
                val cell = slot(n + 1, w - right - 50, 48f)
                var x = 4f
                if (l.bottom == CENTERED) x = maxOf(x, min((w - cell * (n + 1)) / 2, w - right - cell * (n + 1)))
                if (id == "lagoa") {
                    round(x - 14, 1f, 92f, h - 2, 14f, 0x3C8C34)
                    logo(x + 12, cy, 20f, 0xFFFFFF)
                    text(x + 28, cy, "start", 16f, 0xFFFFFF, -1, true)
                    hit(0f, 0f, x + 78, h, Touch.Menu)
                    x += 84
                } else {
                    start(id, l, x + cell / 2, cy, 30f)
                    x += cell
                }
                val all = w
                w -= right - 20
                row(l, x, 0f, slot(n, w - x, cell), h, 28f, false)
                w = all
                text(w - 10, cy, s.time, 13f, l.fg, 1)
                val edge = w - 20 - width(s.time, 13f)
                showDesktop(l.fg, edge - 12, cy)
                pager(l, edge - 49, cy, false, l.fg)
            }
            DOCKED, BIGDOCK -> {
                val big = l.bottom == BIGDOCK
                val extra = if (big) 1 else 0
                val cell = slot(n + extra, w - 30, 58f)
                val count = min(n, ((w - 30) / cell).toInt() - extra)
                val dw = cell * (count + extra) + 16
                val x = (w - dw) / 2
                pill(l, x, 8f, dw, h - 16, 22f)
                val list = s.entries.take(count)
                val half = if (big) list.size / 2 else -1
                if (big) {
                    // the menu sits in the middle of the dock, under the thumb
                    val mx = x + 8 + half * cell
                    disc(mx + cell / 2, cy, 28f, l.accent)
                    logo(mx + cell / 2, cy, 28f, l.onAccent)
                    hit(mx, 0f, cell, h, Touch.Menu)
                }
                list.forEachIndexed { i, e ->
                    val ex = x + 8 + (i + if (big && i >= half) 1 else 0) * cell
                    if (!big && e.active) round(ex + 1, 12f, cell - 2, h - 24, 8f, l.field)
                    icon(e, ex + cell / 2, cy, min(if (big) 30f else 36f, cell - 4))
                    if (e.running) rect(ex + cell / 2 - 3, h - 13, 6f, 2f, l.accent)
                    hit(ex, 0f, cell, h, Touch.Open(e.key))
                }
            }
            LEDGE -> {
                rect(0f, 8f, w, h - 8 + bottomInset, l.bar, l.alpha)
                rect(0f, 8f, w, 2f, l.accent)
                val cell = slot(n, w - 16, 100f)
                row(l, maxOf(8f, (w - cell * n) / 2), 0f, cell, h, 24f, true)
            }
        }
    }

    private fun sideBar(id: String, l: Look) {
        val cx = w / 2
        val list = s.entries
        when (l.side) {
            LEFTDOCK, RIGHTDOCK -> {
                rect(0f, 0f, w, h + bottomInset, l.bar, if (l.side == RIGHTDOCK) 90 else l.alpha)
                val cell = slot(list.size, h - 16, 52f)
                list.forEachIndexed { i, e ->
                    val y = 8 + i * cell
                    if (y + cell > h) return
                    if (e.active) round(5f, y + 2, w - 10, cell - 4, 8f, l.field)
                    icon(e, cx, y + cell / 2, min(34f, cell - 6))
                    if (e.running) rect(if (l.side == LEFTDOCK) 1f else w - 4, y + cell / 2 - 4, 3f, 8f, l.accent)
                    hit(0f, y, w, cell, Touch.Open(e.key))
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
                val cell = slot(list.size, h - y - foot, 64f)
                if (!runes) {
                    pill(l, 5f, y, w - 10, min(list.size * cell + 8, h - y), 20f)
                    y += 4
                }
                for (e in list) {
                    if (y + cell > h - foot + 1) break
                    val iy = y + cell / 2 - 7
                    val r = min(23f, cell / 2 - 7)
                    if (runes) {
                        if (e.active) disc(cx, iy, r + 6, l.accent, 70)
                        disc(cx, iy, r, if (e.active) l.accent else l.dim)
                        disc(cx, iy, r - 2, l.bar, 245)
                    } else if (e.active) disc(cx, iy, r, l.accent)
                    icon(e, cx, iy, r * 1.3f)
                    text(cx, y + cell - 9, fit(e.label, 9f, w - 12), 9f, if (e.active) l.accent else l.fg, 0)
                    if (e.running && !e.active) disc(9f, iy, 2.5f, l.accent)
                    hit(0f, y, w, cell, Touch.Open(e.key))
                    y += cell
                }
                if (runes) {
                    pager(l, cx - 8, h - 44, false, l.fg)
                    showDesktop(l.fg, cx, h - 18)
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
        surface(0f, topInset, 66f, H - topInset - bottomInset)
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
        text(cx, py, "1", 11f, 0x24160B, 0)
        hit(cx - 12, py - 12, 24f, 24f, Touch.Desktop)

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
        val tall = 60f
        surface(0f, H - bottomInset - tall, W, tall)
        val navy = 0x051024
        fade(0f, 0f, w, h / 2, navy, 0, 150)
        fade(0f, h / 2, w, h / 2 + bottomInset, navy, 150, 225)

        // icons on top, the rest in a row below them
        val y = h - 14
        logo(20f, y, 22f)
        hit(0f, y - 14, 44f, 28f, Touch.Menu)
        val right = w - 12
        text(right, y, s.time, 18f, 0xEAF4FF, 1, false, 3f)
        val x = right - width(s.time, 18f, false, 3f) - 30
        screen(x, y, 15f, 0x8FB4E0)
        hit(x - 18, y - 14, 36f, 28f, Touch.Desktop)
        nextDesk(x - 44, y, 44f, 28f, 0x54B9FB)

        val list = s.entries
        if (list.isEmpty()) return
        val lo = 6f
        val hi = w - 6
        val top = h - 58
        val rh = 28f
        val slot = maxOf(20f, min((hi - lo) / list.size, 52f))
        val total = min(slot * list.size, hi - lo)
        var ix = maxOf(lo, min((w - total) / 2, hi - total))
        for (e in list) {
            if (ix + slot > hi + 1) break
            icon(e, ix + slot / 2, top + rh / 2 - 2, min(minOf(rh - 4, 32f), slot - 6))
            if (e.running) {
                val lw = min(if (e.active) 30f else 8f, slot)
                rect(ix + (slot - lw) / 2, top + rh - 1, lw, 2f, if (e.active) 0x54B9FB else 0x8FB4E0)
            }
            hit(ix, top - 8, slot, rh + 8, Touch.Open(e.key))
            ix += slot
        }
    }

    // ---------------------------------------------------------------- Panel: an instrument column on the right

    private fun panel() {
        val pw = 178f
        surface(W - pw, 0f, pw, H)
        fade(0f, 0f, w, h, 0x34332E, 255, 255, true)
        rect(0f, 0f, 2f, h, 0x171612)
        surface(W - pw, topInset, pw, H - topInset - bottomInset)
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
        val tw = (inner - 2 * gap) / 3
        val th = 34f
        val count = min(s.pins.size + 1, 9)
        for (i in 0 until count) {
            val x = pad + (i % 3) * (tw + gap)
            val ty = y + (i / 3) * (th + gap)
            round(x, ty, tw, th, 4f, if (i == 0) 0x1D1C18 else 0x3B3A34)
            if (i == 0) logo(x + tw / 2, ty + th / 2, 24f) else icon(s.pins[i - 1], x + tw / 2, ty + th / 2, 22f)
            hit(x, ty, tw, th, if (i == 0) Touch.Menu else Touch.Open(s.pins[i - 1].key))
        }
        y += ((count + 2) / 3) * (th + gap) + 2
        sep(y)

        // pager and show desktop at the bottom
        val foot = h - 48
        sep(foot)
        val showW = 34f
        val cell = inner - showW - gap
        rect(pad, foot + 6, cell, 36f, 0x2E4664)
        outline(pad, foot + 6, cell, 36f, 0f, 0x64B0FE)
        text(pad + cell / 2, foot + 24, "1", 12f, 0xFFFFFF, 0)
        hit(pad, foot, cell + gap, 48f, Touch.Desktop)
        val sx = w - pad - showW
        round(sx, foot + 6, showW, 36f, 4f, 0x3B3A34)
        screen(sx + showW / 2, foot + 24, 18f, 0xFFFFFF)
        hit(sx, foot, showW, 48f, Touch.Desktop)

        // the recent apps fill what is left
        text(pad, y + 11, "WINDOWS", 9f, 0x8C8A82, -1, false, 2f)
        y += 21
        val n = s.recents.size
        val room = foot - y - 2
        if (n == 0 || room < 16) return
        val row = maxOf(14f, min(room / n, 27f))
        for (t in s.recents) {
            if (y + row > foot) break
            if (t.active) round(pad, y, inner, row - 1, 4f, 0x1D1C18)
            val cy = y + row / 2
            if (t.active) disc(pad + 11, cy, 6.5f, 0x64B0FE, 70)
            disc(pad + 11, cy, 3.5f, if (t.active) 0x64B0FE else 0x66645C)
            val size = maxOf(10f, min(12f, row - 3))
            text(pad + 22, cy, fit(t.label, size, inner - 28), size, 0xFFFFFF)
            hit(0f, y, w, row, Touch.Open(t.key))
            y += row
        }
    }

    // ---------------------------------------------------------------- Samurai: the edge of a blade, no bar

    private fun blade(x: Float, y: Float, bw: Float, bh: Float, skew: Float, c: Int) =
        poly(c, x + skew, y, x + skew + bw, y, x + bw, y + bh, x, y + bh)

    private fun samurai() {
        val blue = 0x4E95FF
        surface(0f, 0f, W, topInset)
        rect(0f, 0f, w, h, 0x000000, 235)
        surface(0f, topInset, W, 50f)
        fade(0f, 0f, w, h, 0x000000, 235, 0)
        val ly = 46f
        val len = min(560f, w)
        fade(0f, ly, len * 3 / 5, 2f, 0xFFFFFF, 255, 200, true)
        fade(len * 3 / 5, ly, len - len * 3 / 5, 2f, 0xBFC6D2, 200, 0, true)
        blade(72f, 40f, 6f, 12f, 4f, blue)
        var x = 10f
        var bw = 54f
        logo(x + bw / 2, 23f, 30f)
        hit(x, 0f, bw, 44f, Touch.Menu)
        x += bw + 18 - 16
        val right = w - 8
        text(right, 18f, s.time, 20f, 0xF3F3F3, 1, false, 2f)
        text(right, 37f, s.short, 11f, 0xE4E4E4, 1)
        val limit = right - maxOf(width(s.time, 20f, false, 2f), width(s.short, 11f)) - 12
        bw = maxOf(28f, min((limit - x) / maxOf(s.pins.size, 1), 46f))
        for (pin in s.pins) {
            if (x + bw > limit) break
            icon(pin, x + bw / 2, 23f, min(26f, bw - 4))
            hit(x, 0f, bw, 44f, Touch.Open(pin.key))
            x += bw
        }

        surface(0f, H - bottomInset - 46, W, 46f)
        fade(0f, 0f, w, h, 0x000000, 0, 240)
        rect(0f, h, w, bottomInset, 0x000000, 240)
        val blen = min(600f, w)
        fade(w - blen, 1f, blen * 2 / 5, 2f, 0xBFC6D2, 0, 200, true)
        fade(w - blen + blen * 2 / 5, 1f, blen - blen * 2 / 5, 2f, 0xFFFFFF, 200, 255, true)
        val cy = h - 21
        val y0 = cy - 21
        x = 10f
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
        surface(0f, topInset, min(330f, W), 96f)
        val date = "${s.weekday} ${s.day} ${s.month} · $USER"
        val cw = min(maxOf(width(s.time, 46f, false, 3f), width(date, 13f)) + 32, w - 16)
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
            var tx = x + 10
            if (t.active) {
                rect(tx, y + sh / 2 - 6, 13f, 13f, 0xB4432F)
                tx += 20
            }
            text(tx, y + sh / 2, fit(t.label, 13f, x + 118 - tx - 8), 13f, ink, -1, t.active)
            hit(x, y, 118f, sh, Touch.Open(t.key))
            y -= step
        }
        // pager and show desktop above the arcs
        var x = w - 12 - 2 * 42 + 8
        val py = h - 316
        disc(x + 17, py, 17f, ink)
        text(x + 17, py, "1", 13f, 0xFFFFFF, 0)
        hit(x, py - 17, 34f, 34f, Touch.Desktop)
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
        surface(W - 136, topInset, 136f, H - topInset - bottomInset - 66)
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
        val bar = 48f
        surface(0f, 0f, W, topInset)
        rect(0f, 0f, w, h, 0xFFFFFF)
        surface(0f, topInset, W, bar)
        rect(0f, 0f, w, bar, 0xFFFFFF)
        fade(0f, bar, w, 4f, 0x0F3248, 50, 0)
        val cy = bar / 2
        logo(20f, cy, 24f)
        hit(0f, 0f, 40f, bar, Touch.Menu)
        var x = w - 30
        screen(x + 14, cy, 16f, 0x1E6792)
        hit(x, 0f, 30f, bar, Touch.Desktop)
        text(x - 3, cy, s.time, 14f, 0x0F3248, 1, true)
        x -= width(s.time, 14f, true) + 22
        nextDesk(x, cy, 32f, bar, flag)
        val lo = 40f
        val hi = x - 17
        val stripe = 22f
        val slot = maxOf(16f, min((hi - lo - stripe) / maxOf(s.pins.size + s.recents.size, 1), 34f))
        val size = min(22f, slot - 3)
        x = lo
        for (t in s.recents) {
            if (x + slot > hi) return
            icon(t, x + slot / 2, cy, size)
            if (t.active) rect(x + 2, bar - 9, slot - 4, 3f, flag)
            hit(x, 0f, slot, bar, Touch.Open(t.key))
            x += slot
        }
        poly(flag, x, 0f, x + stripe * 0.45f, 0f, x + stripe, bar, x + stripe * 0.55f, bar)
        x += stripe
        for (pin in s.pins) {
            if (x + slot > hi + 1) break
            icon(pin, x + slot / 2, cy, size)
            hit(x, 0f, slot, bar, Touch.Open(pin.key))
            x += slot
        }
    }

    // ---------------------------------------------------------------- Meigas: floating capsules, fireflies and a moon

    private val night = 0x1D1628
    private val dusk = 0x4B3A66
    private val moon = 0xF3ECFC
    private val mist = 0xA597BB

    private fun meigas() {
        surface(0f, topInset, W, 60f)
        val cw = min(540f, w - 16)
        val cx0 = (w - cw) / 2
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
        var leftPins = (s.pins.size + 1) / 2
        val bw = maxOf(26f, min(room / (leftPins + 1), 44f))
        val side = maxOf(1, (room / bw).toInt())
        leftPins = min(leftPins, side - 1)
        val size = min(26f, bw - 4)
        var x = cx0 + 4
        hit(x, 8f, bw, 44f, Touch.Menu)
        logo(x + bw / 2, cy, min(size, 24f))
        x += bw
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

    /** One-colour line drawings on a 24×24 grid, for the programs the theme has a sign for. */
    private fun glyph(name: String, cx: Float, cy: Float, size: Float, c: Int): Boolean {
        val k = size / 24
        val n = name.lowercase()
        fun ringOf(rx: Float) = FloatArray(66) {
            val a = (it / 2) / 32f * 2 * PI.toFloat()
            if (it % 2 == 0) 12 + rx * cos(a) else 12 + 9.5f * sin(a)
        }
        val lines: List<FloatArray> = if (n.contains("term") || n.contains("kyaniteandroid")) listOf(
            floatArrayOf(2f, 4f, 22f, 4f, 22f, 20f, 2f, 20f, 2f, 4f), floatArrayOf(6f, 9f, 10f, 12f, 6f, 15f), floatArrayOf(12f, 15f, 18f, 15f))
        else if (n.contains("firefox") || n.contains("fennec") || n.contains("browser") || n.contains("chrom"))
            listOf(ringOf(9.5f), ringOf(4.5f), floatArrayOf(2.5f, 12f, 21.5f, 12f))
        else return false
        for (l in lines) for (i in 0 until l.size / 2 - 1) {
            line(cx + (l[2 * i] - 12) * k, cy + (l[2 * i + 1] - 12) * k, cx + (l[2 * i + 2] - 12) * k, cy + (l[2 * i + 3] - 12) * k,
                maxOf(1f, 1.7f * k), c)
        }
        return true
    }

    private fun sargadelos() {
        surface(0f, H - bottomInset - 66, W, 66f)
        val navy = 0x0A1A46
        val cobalt = 0x1C3470
        fade(0f, 0f, w, h / 2, navy, 0, 140)
        fade(0f, h / 2, w, h / 2 + bottomInset, navy, 140, 225)
        val y = h - 29
        val x0 = 10f
        val x1 = w - 10
        rect(x0, y, x1 - x0, 1f, 0xFFFFFF, 200)
        val by = y + 15
        disc(24f, by, 14f, 0xFFFFFF)
        disc(24f, by, 13f, cobalt)
        logo(24f, by, 13 * 1.45f, 0xFFFFFF)
        hit(2f, by - 15, 44f, 30f, Touch.Menu)
        text(x1, by, s.time, 17f, 0xFFFFFF, 1, false, 1f)
        val x = x1 - width(s.time, 17f, false, 1f) - 36
        screen(x + 13, by, 15f, 0xC3CEEC)
        hit(x, y, 28f, h - y, Touch.Desktop)
        nextDesk(x - 30, by, 40f, h - y, 0xFFFFFF)
        val list = s.entries
        if (list.isEmpty()) return
        val slot = maxOf(20f, min((x1 - x0) / list.size, 84f))
        val total = min(slot * list.size, x1 - x0)
        var ix = maxOf(x0, min((w - total) / 2, x1 - total))
        for (e in list) {
            if (ix + slot > x1 + 1) break
            val c = ix + slot / 2
            val gy = y - 22
            val size = min(24f, slot - 2)
            if (!glyph("${e.label} ${e.key}", c, gy, size, 0xFFFFFF)) icon(e, c, gy, size)
            val r = if (e.active) 6.5f else 4.5f
            disc(c, y, r, 0xFFFFFF)
            if (!e.running) disc(c, y, r - 1.2f, cobalt)
            hit(ix, gy - 16, slot, h - gy + 16, Touch.Open(e.key))
            ix += slot
        }
    }
}
