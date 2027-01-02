package io.github.stringmanolo.KyaniteLauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Color
import android.os.Build
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.Path
import android.graphics.Canvas
import android.graphics.Paint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Process
import java.text.Normalizer

class Theme(val id: String, val label: String, val wall: Int, bar: String, accent: String, text: String = "#FFFFFF") {
    val bar = Color.parseColor(bar)
    val accent = Color.parseColor(accent)
    val text = Color.parseColor(text)
}

val THEMES = listOf(
    Theme("kyanite", "Kyanite", R.drawable.wall_kyanite, "#F214284A", "#62B0FF"),
    Theme("dojo", "道場 (Dojo)", R.drawable.wall_dojo, "#F22B2A27", "#E9E5DC"),
    Theme("panel", "Panel", R.drawable.wall_panel, "#F237362F", "#62B0FF"),
    Theme("samurai", "Samurái", R.drawable.wall_samurai, "#F20B0B0B", "#4D94FF"),
    Theme("washi", "Washi", R.drawable.wall_washi, "#F21D2330", "#D2CBBA"),
    Theme("sargadelos", "Sargadelos", R.drawable.wall_sargadelos, "#F20B2A6F", "#D5DDEA"),
    Theme("cies", "Illas Cíes", R.drawable.wall_cies, "#F20B5258", "#D6E6E2"),
    Theme("bandeira", "Bandeira", R.drawable.wall_bandeira, "#F210334D", "#4FB3E8"),
    Theme("meigas", "Meigas", R.drawable.wall_meigas, "#F22A2038", "#6FB8FF"),
    Theme("securitydojo", "Security Dojo", R.drawable.wall_securitydojo, "#F23A3935", "#E8842A", "#E6E4DF"),
    Theme("lagoa", "Lagoa", R.drawable.wall_lagoa, "#F2245EDB", "#0A5BE0", "#FFFFFF"),
    Theme("cristal", "Cristal", R.drawable.wall_cristal, "#F21D3550", "#35D69A", "#FFFFFF"),
    Theme("fluido", "Fluido", R.drawable.wall_fluido, "#F2F3F3F3", "#3D4FC0", "#1A1A1A"),
    Theme("mareira", "Mareira", R.drawable.wall_mareira, "#F2EEEAF4", "#F58A6B", "#1D1D1F"),
    Theme("pergameo", "Pergameo", R.drawable.wall_pergameo, "#F2DDDDDD", "#4A5F86", "#000000"),
    Theme("toxo", "Toxo", R.drawable.wall_toxo, "#F21D1D1D", "#F2B81E", "#FFFFFF"),
    Theme("brote", "Brote", R.drawable.wall_brote, "#F2F4F8EC", "#5F7A32", "#1F2A1A"),
    Theme("nacre", "Nacre", R.drawable.wall_nacre, "#F22C2C44", "#7FE0D6", "#FFFFFF"),
    Theme("faro", "Faro", R.drawable.wall_faro, "#F20D1728", "#F5C46A", "#EAF0FA"),
    Theme("ardora", "Ardora", R.drawable.wall_ardora, "#F206121D", "#35E0DC", "#E4FBF8"),
    Theme("beirado", "Beirado", R.drawable.wall_beirado, "#F215161B", "#F0A24E", "#F4EFE8"),
    Theme("constela", "Constela", R.drawable.wall_constela, "#F208141C", "#6CF2A8", "#E6FFF2"),
    Theme("caballeros", "Caballeros", R.drawable.wall_caballeros, "#F23A3935", "#E86820", "#E6E4DF"),
    Theme("mago", "Mago", R.drawable.wall_mago, "#F2141116", "#C99A3C", "#F3E8C8")
)

enum class Mode(val id: String, val label: Int) {
    BAR("bar", R.string.mode_bar), GRID("grid", R.string.mode_grid), TERMINAL("terminal", R.string.mode_term)
}

/** [key] is the flattened component name, stable across restarts. */
class App(val key: String, val label: String, val pkg: String, val icon: Drawable, val color: Int = Color.GRAY) {
    val search = plain(label)
}

fun plain(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

fun loadApps(ctx: Context): List<App> {
    val launcher = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    val density = ctx.resources.displayMetrics.densityDpi
    val names = Prefs(ctx).names
    val size = ctx.resources.displayMetrics.widthPixels * 105 / 720
    return launcher.getActivityList(null, Process.myUserHandle())
        .filter { it.applicationInfo.packageName != ctx.packageName }
        .map {
            val key = it.componentName.flattenToString()
            // the package manager's icon is the one with the phone's theme (EMUI, MIUI)
            val themed = try { ctx.packageManager.getActivityIcon(it.componentName) } catch (e: PackageManager.NameNotFoundException) { it.getIcon(density) }
            val icon = trimmed(ctx, shaped(ctx, themed, size), size)
            App(key, names[key] ?: it.label.toString(), it.applicationInfo.packageName, icon, colorOf(icon))
        }
        .sortedBy { it.search }
}

/**
 * The app's own icon. Adaptive icons (Android 8+) get the rounded square of the original launchers; old style ones are
 * drawn as they are.
 */
private fun shaped(ctx: Context, icon: Drawable, size: Int): Drawable {
    if (Build.VERSION.SDK_INT < 26 || icon !is AdaptiveIconDrawable || size <= 0) return icon
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val path = Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.25f, size * 0.25f, Path.Direction.CW) }
    canvas.clipPath(path)
    // the layers are 1.5 times the visible part
    for (layer in listOfNotNull(icon.background, icon.foreground)) {
        layer.setBounds(-size / 4, -size / 4, size + size / 4, size + size / 4)
        layer.draw(canvas)
    }
    return BitmapDrawable(ctx.resources, bitmap)
}

/** Fills the icon's square: themed icons often come with an empty margin, which made them smaller than the original. */
private fun trimmed(ctx: Context, icon: Drawable, size: Int): Drawable {
    if (size <= 0) return icon
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    icon.setBounds(0, 0, size, size)
    icon.draw(Canvas(bitmap))
    val pixels = IntArray(size * size).also { bitmap.getPixels(it, 0, size, 0, 0, size, size) }
    var left = size; var top = size; var right = -1; var bottom = -1
    for (i in pixels.indices) if (Color.alpha(pixels[i]) > 127) {
        val x = i % size; val y = i / size
        if (x < left) left = x
        if (x > right) right = x
        if (y < top) top = y
        if (y > bottom) bottom = y
    }
    if (right < 0) return icon
    // not more than 12 %: an icon that is small on purpose stays so
    val scale = minOf(size.toFloat() / maxOf(right - left + 1, bottom - top + 1), 1.12f)
    if (scale < 1.02f) return BitmapDrawable(ctx.resources, bitmap)
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
        translate(size / 2f, size / 2f)
        scale(scale, scale)
        translate(-(left + right + 1) / 2f, -(top + bottom + 1) / 2f)
        drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return BitmapDrawable(ctx.resources, out)
}

/** The colour of an icon's notification dot: its average. */
private fun colorOf(icon: Drawable): Int {
    val one = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    val old = icon.copyBounds()
    icon.setBounds(0, 0, 8, 8)
    icon.draw(Canvas(one))
    icon.bounds = old
    var r = 0; var g = 0; var b = 0; var n = 0
    for (x in 0 until 8) for (y in 0 until 8) {
        val c = one.getPixel(x, y)
        if (Color.alpha(c) > 128) { r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++ }
    }
    return if (n == 0) Color.GRAY else Color.rgb(r / n, g / n, b / n)
}

class Prefs(private val ctx: Context) {
    companion object {
        /** Set when something outside MainActivity changed the settings, so that it redraws. */
        @Volatile var changed = false
    }

    private val p = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var mode: Mode
        // the terminal is the default, when there is one
        get() = Mode.values().firstOrNull { it.name == p.getString("mode", null) }
            ?: if (KYANITE.any { ctx.packageManager.getLaunchIntentForPackage(it) != null }) Mode.TERMINAL else Mode.BAR
        set(v) = p.edit().putString("mode", v.name).apply()

    var theme: Theme
        get() = THEMES.firstOrNull { it.id == p.getString("theme", null) } ?: THEMES[0]
        set(v) = p.edit().putString("theme", v.id).apply()

    /** Ordered lists are kept as one string per line. */
    private fun list(name: String) = p.getString(name, "")!!.split('\n').filter { it.isNotEmpty() }
    private fun save(name: String, v: List<String>) = p.edit().putString(name, v.joinToString("\n")).apply()

    var favourites: List<String>
        get() = list("favourites")
        set(v) = save("favourites", v)
    /** The paged home: one [Item] per line. */
    var grid: List<String>
        get() = list("grid")
        set(v) = save("grid", v)
    /** The workspaces of "Use theme dock": one [Item] per line, only what the user put there. */
    var desk: List<String>
        get() = list("desk")
        set(v) = save("desk", v)
    var workspaces: Int
        get() = p.getInt("workspaces", 4).coerceIn(1, 9)
        set(v) = p.edit().putInt("workspaces", v).apply()
    /** "none", "manual" or "auto": see [Updater]. */
    var updateMode: String
        get() = p.getString("updateMode", "none") ?: "none"
        set(v) = p.edit().putString("updateMode", v).apply()
    var updateHours: Int
        get() = p.getInt("updateHours", 8).coerceAtLeast(1)
        set(v) = p.edit().putInt("updateHours", v).apply()
    var updateChecked: Long
        get() = p.getLong("updateChecked", 0L)
        set(v) = p.edit().putLong("updateChecked", v).apply()
    var updateInfo: String
        get() = p.getString("updateInfo", "") ?: ""
        set(v) = p.edit().putString("updateInfo", v).apply()
    var updateOffered: String
        get() = p.getString("updateOffered", "") ?: ""
        set(v) = p.edit().putString("updateOffered", v).apply()
    var dock: List<String>
        get() = list("dock")
        set(v) = save("dock", v)
    var dockSeeded: Boolean
        get() = p.getBoolean("dockSeeded", false)
        set(v) = p.edit().putBoolean("dockSeeded", v).apply()
    /** "Use theme dock": the bars of the desktop theme instead of search, grid or terminal. */
    var themeDock: Boolean
        get() = p.getBoolean("themeDock", false)
        set(v) = p.edit().putBoolean("themeDock", v).apply()
    var order: List<String>
        get() = list("order")
        set(v) = save("order", v)
    var hidden: List<String>
        get() = list("hidden")
        set(v) = save("hidden", v)
    var locked: List<String>
        get() = list("locked")
        set(v) = save("locked", v)

    fun isLocked(pkg: String) = locked.any { ComponentName.unflattenFromString(it)?.packageName == pkg }

    /** "package signature" of the KyaniteAndroid allowed to use the phone commands; empty = off. */
    var trusted: List<String>
        get() = list("trusted")
        set(v) = save("trusted", v)

    var fullscreen: Boolean
        get() = p.getBoolean("fullscreen", true)
        set(v) = p.edit().putBoolean("fullscreen", v).apply()

    var recovery: Boolean
        get() = p.getBoolean("recovery", true)
        set(v) = p.edit().putBoolean("recovery", v).apply()

    var askedNotify: Boolean
        get() = p.getBoolean("askedNotify", false)
        set(v) = p.edit().putBoolean("askedNotify", v).apply()

    /** Names the user gave to apps: component to name. */
    var names: Map<String, String>
        get() = list("names").associate { it.substringBefore('\t') to it.substringAfter('\t') }
        set(v) = save("names", v.map { "${it.key}\t${it.value}" })

    /** Writing raw Android settings, unlocked with a code in the launcher. */
    var advanced: Boolean
        get() = p.getBoolean("advanced", false)
        set(v) = p.edit().putBoolean("advanced", v).apply()

    /** Next step of "set up everything"; 0 = not running. */
    var setup: Int
        get() = p.getInt("setup", 0)
        set(v) = p.edit().putInt("setup", v).apply()

    var nightLight: Int
        get() = p.getInt("nightLight", 0)
        set(v) = p.edit().putInt("nightLight", v).apply()

    /** "", "pin" or "pattern". */
    var lockKind: String
        get() = p.getString("lockKind", "")!!
        set(v) = p.edit().putString("lockKind", v).apply()

    var lockSecret: String
        get() = p.getString("lockSecret", "")!!
        set(v) = p.edit().putString("lockSecret", v).apply()

    var lockShake: Boolean
        get() = p.getBoolean("lockShake", false)
        set(v) = p.edit().putBoolean("lockShake", v).apply()

    var lockAfterBoot: Boolean
        get() = p.getBoolean("lockAfterBoot", false)
        set(v) = p.edit().putBoolean("lockAfterBoot", v).apply()

    /** Boot number the lock screen last saw; -1 = none yet. */
    var lastBoot: Int
        get() = p.getInt("lastBoot", -1)
        set(v) = p.edit().putInt("lastBoot", v).apply()

    var lockNews: Boolean
        get() = p.getBoolean("lockNews", false)
        set(v) = p.edit().putBoolean("lockNews", v).apply()

    var seeded: Boolean
        get() = p.getBoolean("seeded", false)
        set(v) = p.edit().putBoolean("seeded", v).apply()
}
