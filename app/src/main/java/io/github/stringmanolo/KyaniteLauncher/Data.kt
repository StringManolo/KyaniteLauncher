package io.github.stringmanolo.KyaniteLauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Color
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
    Theme("dojo", "Dojo", R.drawable.wall_dojo, "#F22B2A27", "#E9E5DC"),
    Theme("panel", "Panel", R.drawable.wall_panel, "#F237362F", "#62B0FF"),
    Theme("samurai", "Samurái", R.drawable.wall_samurai, "#F20B0B0B", "#4D94FF"),
    Theme("washi", "Washi", R.drawable.wall_washi, "#F21D2330", "#D2CBBA"),
    Theme("sargadelos", "Sargadelos", R.drawable.wall_sargadelos, "#F20B2A6F", "#D5DDEA"),
    Theme("cies", "Illas Cíes", R.drawable.wall_cies, "#F20B5258", "#D6E6E2"),
    Theme("bandeira", "Bandeira", R.drawable.wall_bandeira, "#F210334D", "#4FB3E8"),
    Theme("meigas", "Meigas", R.drawable.wall_meigas, "#F22A2038", "#6FB8FF")
)

enum class Mode(val id: String, val label: Int) {
    BAR("bar", R.string.mode_bar), GRID("grid", R.string.mode_grid), TERMINAL("terminal", R.string.mode_term)
}

/** [key] is the flattened component name, stable across restarts. */
class App(val key: String, val label: String, val pkg: String, val icon: Drawable) {
    val search = plain(label)
}

fun plain(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

fun loadApps(ctx: Context): List<App> {
    val launcher = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    val density = ctx.resources.displayMetrics.densityDpi
    val names = Prefs(ctx).names
    return launcher.getActivityList(null, Process.myUserHandle())
        .filter { it.applicationInfo.packageName != ctx.packageName }
        .map { App(it.componentName.flattenToString(), names[it.componentName.flattenToString()] ?: it.label.toString(), it.applicationInfo.packageName, it.getIcon(density)) }
        .sortedBy { it.search }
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
        get() = p.getBoolean("fullscreen", false)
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
