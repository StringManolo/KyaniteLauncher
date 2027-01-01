package io.github.stringmanolo.KyaniteLauncher

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.LauncherApps
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import java.security.SecureRandom

/** Passes that only KyaniteAndroid can get, each good once, for one action, for a minute. */
object Tickets {
    /** Actions that use the launcher's permissions. */
    val PHONE = listOf("sms", "call", "set", "grant")
    private val issued = HashMap<String, Pair<String, Long>>()

    @Synchronized fun issue(action: String): String {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val ticket = bytes.joinToString("") { "%02x".format(it) }
        issued[ticket] = action to SystemClock.elapsedRealtime()
        return ticket
    }

    @Synchronized fun use(ticket: String?, action: String?): Boolean {
        val (wanted, since) = issued.remove(ticket) ?: return false
        return wanted == action && SystemClock.elapsedRealtime() - since < 60_000
    }
}

/** The launcher apps of this user, as component name to label. No icons: this is for the terminal. */
fun appLabels(ctx: Context): Map<String, String> =
    (ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps).getActivityList(null, Process.myUserHandle())
        .associate { it.componentName.flattenToString() to it.label.toString() }

/**
 * The `phone` command of KyaniteAndroid. Only that app may call. Nothing here can weaken a protection: unhiding,
 * unlocking, sending and calling are not offered, they go through [ConfirmActivity]. The phone's data is in [Phone].
 */
class ControlProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (callingPackage !in KYANITE) throw SecurityException("only KyaniteAndroid")
        val ctx = context ?: return error("not ready")
        val prefs = Prefs(ctx)
        val out = Bundle()
        if (method.startsWith("phone_")) {
            if (!Phone.trusts(ctx, callingPackage!!)) return error(ctx.getString(R.string.phone_off))
            return try {
                out.apply {
                    putString("out", when (method) {
                        "phone_status" -> Phone.status(ctx)
                        "phone_contacts" -> Phone.contacts(ctx, arg ?: "")
                        "phone_sms" -> Phone.sms(ctx, arg?.toIntOrNull() ?: 10)
                        "phone_notifications" -> Phone.notifications(ctx)
                        "phone_brightness" -> Phone.brightness(ctx, arg)
                        "phone_screen" -> { Actions.press(ctx, arg ?: ""); "" }
                        "phone_nightlight" -> Actions.nightLight(ctx, arg)
                        "phone_recents" -> Phone.recents(ctx)
                        "phone_wifiscan" -> Phone.wifiScan(ctx)
                        "phone_ringer" -> Phone.ringer(ctx, arg)
                        "phone_rotation", "phone_font", "phone_timeout" -> Phone.system(ctx, method.removePrefix("phone_"), arg)
                        else -> return error("unknown command")
                    })
                }
            } catch (e: IllegalStateException) {
                error(e.message ?: "failed")
            } catch (e: IllegalArgumentException) {
                error(e.message ?: "failed")
            }
        }
        // one-use pass for ConfirmActivity: without it any app could put a "send SMS?" dialog in front of the user
        if (method == "ticket") {
            if (arg in Tickets.PHONE && !Phone.trusts(ctx, callingPackage!!)) return error(ctx.getString(R.string.phone_off))
            return out.apply { putString("out", Tickets.issue(arg ?: "")) }
        }
        when (method) {
            "status" -> {
                val names = appLabels(ctx)
                val hidden = prefs.hidden.toSet()
                fun list(keys: List<String>) =
                    keys.filter { it !in hidden }.mapNotNull { names[it] }.joinToString(", ").ifEmpty { "-" }
                out.putString("out", "mode        ${prefs.mode.id}\ntheme       ${prefs.theme.id}\n" +
                    "favourites  ${list(prefs.favourites)}\nlocked      ${list(prefs.locked)}")
            }
            "mode" -> {
                // with the theme dock the terminal is not home, whatever the mode says
                if (arg == null) out.putString("out", if (prefs.themeDock) "dock" else prefs.mode.id)
                else prefs.mode = Mode.values().firstOrNull { it.id == arg }
                    ?: return error("modes: ${Mode.values().joinToString(" ") { it.id }}")
            }
            "theme" -> {
                if (arg == null) out.putString("out", THEMES.joinToString("\n") { (if (it.id == prefs.theme.id) "* " else "  ") + it.id })
                else prefs.theme = THEMES.firstOrNull { it.id == arg.lowercase() }
                    ?: return error("themes: ${THEMES.joinToString(" ") { it.id }}")
            }
            "fullscreen" -> when (arg) {
                null -> out.putString("out", if (prefs.fullscreen) "on" else "off")
                "on", "off" -> prefs.fullscreen = arg == "on"
                else -> return error("on | off")
            }
            "rename" -> {
                if (arg == null || arg !in appLabels(ctx)) return error("that app is not in the launcher")
                val name = extras?.getString("name").orEmpty().filter { !it.isISOControl() }.trim().take(40)
                // no name: back to the real one
                prefs.names = if (name.isEmpty()) prefs.names - arg else prefs.names + (arg to name)
            }
            "locked" -> out.putBoolean("locked", arg != null && prefs.isLocked(arg))
            "hide", "lock" -> {
                if (arg == null || arg !in appLabels(ctx)) return error("that app is not in the launcher")
                val pkg = ComponentName.unflattenFromString(arg)!!.packageName
                if (method == "hide") {
                    if (prefs.isLocked(pkg)) return error("that app is locked: unlock it first")
                    if (arg !in prefs.hidden) prefs.hidden = prefs.hidden + arg
                } else {
                    val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    if (!keyguard.isDeviceSecure) return error(ctx.getString(R.string.need_lock))
                    if (arg !in prefs.locked) prefs.locked = prefs.locked + arg
                }
            }
            else -> return error("unknown command")
        }
        Prefs.changed = true
        return out
    }

    private fun error(text: String) = Bundle().apply { putString("error", text) }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
