package io.github.stringmanolo.KyaniteLauncher

import android.Manifest
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The parts of the `phone` command that need a permission. The permissions belong to this app (which has no internet),
 * KyaniteAndroid only asks. Reading is allowed once the user turns phone commands on, and only to the KyaniteAndroid that
 * was installed at that moment (same signature). Sending and calling also need a tap in [ConfirmActivity].
 */
object Phone {
    /** Kept under the size a binder reply can carry. */
    private const val LIMIT = 150_000

    @Suppress("DEPRECATION", "PackageManagerGetSignatures")
    private fun signature(ctx: Context, pkg: String): String? = try {
        ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.let {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun installed(ctx: Context) = KYANITE.mapNotNull { p -> signature(ctx, p)?.let { "$p $it" } }

    fun enable(ctx: Context, on: Boolean): Boolean {
        val trusted = if (on) installed(ctx) else emptyList()
        Prefs(ctx).trusted = trusted
        return !on || trusted.isNotEmpty()
    }

    fun enabled(ctx: Context) = Prefs(ctx).trusted.isNotEmpty()

    fun trusts(ctx: Context, pkg: String) = signature(ctx, pkg)?.let { "$pkg $it" in Prefs(ctx).trusted } == true

    fun granted(ctx: Context, permission: String) = ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun canWrite(ctx: Context) = Settings.System.canWrite(ctx)

    fun canListen(ctx: Context): Boolean {
        val me = ComponentName(ctx, Notifications::class.java)
        return Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
    }

    /** Text written by others must not reach a terminal with control characters in it. */
    private fun clean(s: CharSequence?) = (s ?: "").map { if (it.isISOControl()) ' ' else it }.joinToString("")

    fun status(ctx: Context): String {
        fun yes(b: Boolean) = if (b) "yes" else "no"
        return "contacts       ${yes(granted(ctx, Manifest.permission.READ_CONTACTS))}\n" +
            "read SMS       ${yes(granted(ctx, Manifest.permission.READ_SMS))}\n" +
            "send SMS       ${yes(granted(ctx, Manifest.permission.SEND_SMS))}\n" +
            "calls          ${yes(granted(ctx, Manifest.permission.CALL_PHONE))}\n" +
            "system settings ${yes(canWrite(ctx))}\n" +
            "silent mode    ${yes(canSilence(ctx))}\n" +
            "accessibility  ${yes(Actions.connected())}\n" +
            (Crash.last(ctx).let { if (it.isEmpty()) "" else "last crash     $it\n" }) +
            "usage access   ${yes(canSeeUsage(ctx))}\n" +
            "location       ${yes(granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION))}\n" +
            "notifications  ${yes(canListen(ctx))}"
    }

    fun canSilence(ctx: Context) =
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted

    fun ringer(ctx: Context, value: String?): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val modes = mapOf("normal" to AudioManager.RINGER_MODE_NORMAL, "vibrate" to AudioManager.RINGER_MODE_VIBRATE,
            "silent" to AudioManager.RINGER_MODE_SILENT)
        if (value == null) return modes.entries.first { it.value == am.ringerMode }.key
        val mode = requireNotNull(modes[value]) { "normal | vibrate | silent" }
        // entering or leaving silence is "do not disturb" for Android
        check(canSilence(ctx) || (mode != AudioManager.RINGER_MODE_SILENT && am.ringerMode != AudioManager.RINGER_MODE_SILENT)) {
            ctx.getString(R.string.no_permission)
        }
        am.ringerMode = mode
        return ""
    }

    /** rotation, font size and screen timeout: ordinary system settings. */
    fun system(ctx: Context, what: String, value: String?): String {
        val r = ctx.contentResolver
        val auto = Settings.System.ACCELEROMETER_ROTATION
        if (value == null) return when (what) {
            "rotation" -> if (Settings.System.getInt(r, auto, 0) == 1) "auto"
                else if (Settings.System.getInt(r, Settings.System.USER_ROTATION, 0) % 2 == 0) "portrait" else "landscape"
            "font" -> "${(Settings.System.getFloat(r, Settings.System.FONT_SCALE, 1f) * 100).toInt()}%"
            else -> "${Settings.System.getInt(r, Settings.System.SCREEN_OFF_TIMEOUT, 0) / 1000} s"
        }
        check(canWrite(ctx)) { ctx.getString(R.string.no_permission) }
        val n = value.removeSuffix("%").toIntOrNull()
        when (what) {
            "rotation" -> {
                require(value in listOf("auto", "portrait", "landscape")) { "auto | portrait | landscape" }
                if (value != "auto") Settings.System.putInt(r, Settings.System.USER_ROTATION, if (value == "portrait") 0 else 1)
                Settings.System.putInt(r, auto, if (value == "auto") 1 else 0)
            }
            "font" -> {
                require(n != null && n in 70..200) { "70-200" }
                Settings.System.putFloat(r, Settings.System.FONT_SCALE, n / 100f)
            }
            else -> {
                require(n != null && n in 5..1800) { "5-1800 (seconds)" }
                Settings.System.putInt(r, Settings.System.SCREEN_OFF_TIMEOUT, n * 1000)
            }
        }
        return ""
    }

    fun canSeeUsage(ctx: Context): Boolean {
        val usage = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        // without the access Android answers with nothing
        return usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now).isNotEmpty()
    }

    /** Apps used in the last day, latest first. Hidden apps stay hidden. */
    fun recents(ctx: Context): String {
        check(canSeeUsage(ctx)) { ctx.getString(R.string.no_permission) }
        val usage = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val hidden = Prefs(ctx).hidden.mapNotNull { ComponentName.unflattenFromString(it)?.packageName }.toSet()
        val apps = appLabels(ctx).entries.associate { ComponentName.unflattenFromString(it.key)!!.packageName to it.value }
        val date = SimpleDateFormat("HH:mm", Locale.US)
        return usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now)
            .filter { it.packageName in apps && it.packageName !in hidden && it.lastTimeUsed > now - 86_400_000L }
            .sortedByDescending { it.lastTimeUsed }.distinctBy { it.packageName }.take(12)
            .joinToString("\n") { "${date.format(Date(it.lastTimeUsed))}  %-24s %s".format(apps[it.packageName], it.packageName) }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    fun wifiScan(ctx: Context): String {
        need(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        // Android limits how often a scan really runs; the latest results are shown either way
        wifi.startScan()
        val found = wifi.scanResults.filter { it.SSID.isNotEmpty() }.sortedByDescending { it.level }.distinctBy { it.SSID }
        check(found.isNotEmpty()) { ctx.getString(R.string.no_networks) }
        return found.joinToString("\n") {
            val security = listOf("WPA3" to "SAE", "WPA2" to "WPA2", "WPA" to "WPA", "WEP" to "WEP")
                .firstOrNull { s -> s.second in it.capabilities }?.first ?: "open"
            "%-32s %4d dBm  %s".format(clean(it.SSID), it.level, security)
        }
    }

    private fun need(ctx: Context, permission: String) {
        check(granted(ctx, permission)) { ctx.getString(R.string.no_permission) }
    }

    fun contacts(ctx: Context, filter: String): String {
        need(ctx, Manifest.permission.READ_CONTACTS)
        val name = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
        val number = ContactsContract.CommonDataKinds.Phone.NUMBER
        val found = LinkedHashSet<String>()
        var size = 0
        ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(name, number), null, null, "$name COLLATE NOCASE")?.use {
            while (size < LIMIT && it.moveToNext()) {
                val n = clean(it.getString(0))
                val num = clean(it.getString(1))
                if (n.contains(filter, true) || num.replace(" ", "").contains(filter)) {
                    val line = "%-28s %s".format(n, num)
                    if (found.add(line)) size += line.length
                }
            }
        }
        return found.joinToString("\n")
    }

    fun sms(ctx: Context, max: Int): String {
        need(ctx, Manifest.permission.READ_SMS)
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val found = ArrayList<String>()
        var size = 0
        ctx.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "date", "body"), null, null, "date DESC")?.use {
            while (found.size < max.coerceIn(1, 200) && size < LIMIT && it.moveToNext()) {
                val line = "${date.format(Date(it.getLong(1)))}  ${clean(it.getString(0))}\n  ${clean(it.getString(2))}"
                found.add(line)
                size += line.length
            }
        }
        return found.asReversed().joinToString("\n")
    }

    fun notifications(ctx: Context): String {
        val list = Notifications.current() ?: error(ctx.getString(R.string.no_permission))
        val pm = ctx.packageManager
        return list.joinToString("\n") {
            val extras = it.notification.extras
            // apps we cannot see (no launcher icon) show their package name
            val who = try { pm.getApplicationLabel(pm.getApplicationInfo(it.packageName, 0)).toString() } catch (e: PackageManager.NameNotFoundException) { it.packageName }
            "${clean(who)}: ${clean(extras.getCharSequence("android.title"))}\n  ${clean(extras.getCharSequence("android.text"))}"
        }.take(LIMIT)
    }

    private fun maxBrightness(ctx: Context): Int {
        val system = android.content.res.Resources.getSystem()
        val id = system.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        var max = if (id != 0) system.getInteger(id) else 255
        // a phone that declares less than it is using right now has a wider scale
        val now = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 0)
        if (now > max) max = listOf(1023, 2047, 4095).firstOrNull { it >= now } ?: now
        return max
    }

    fun brightness(ctx: Context, value: String?): String {
        val r = ctx.contentResolver
        val mode = Settings.System.SCREEN_BRIGHTNESS_MODE
        if (value == null) {
            if (Settings.System.getInt(r, mode, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) return "auto"
            return "${minOf(100, Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS, 0) * 100 / maxBrightness(ctx))}%"
        }
        check(canWrite(ctx)) { ctx.getString(R.string.no_permission) }
        if (value == "auto") {
            Settings.System.putInt(r, mode, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        } else {
            val n = value.removeSuffix("%").toIntOrNull()
            require(n != null && n in 0..100) { "0-100 | auto" }
            Settings.System.putInt(r, mode, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, maxOf(1, n * maxBrightness(ctx) / 100))
        }
        return ""
    }

    /**
     * A raw Android setting, as SetEdit does. "system" needs "modify system settings"; "secure" and "global" need
     * WRITE_SECURE_SETTINGS, which only ADB can grant. Android itself refuses some keys.
     */
    fun put(ctx: Context, table: String, key: String, value: String) {
        val r = ctx.contentResolver
        when (table) {
            "system" -> Settings.System.putString(r, key, value)
            "secure" -> Settings.Secure.putString(r, key, value)
            "global" -> Settings.Global.putString(r, key, value)
        }
    }

    fun get(ctx: Context, table: String, key: String): String? = try {
        val r = ctx.contentResolver
        when (table) {
            "system" -> Settings.System.getString(r, key)
            "secure" -> Settings.Secure.getString(r, key)
            else -> Settings.Global.getString(r, key)
        }
    } catch (e: SecurityException) {
        null
    }

    /** No '*' or '#': those are operator codes (call forwarding, etc.), not numbers. */
    fun number(s: String?): String? {
        val n = (s ?: "").filter { it !in " -()" }
        return n.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() || c == '+' } }
    }
}

/** Only for `phone notifications`. Android binds it only with "notification access"; nothing is stored. */
class Notifications : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    companion object {
        @Volatile private var instance: Notifications? = null

        /** Apps with something to say (not music players and other ongoing ones). Empty without the access. */
        fun packages(): Set<String> = current()?.filter { !it.isOngoing }?.map { it.packageName }?.toSet() ?: emptySet()

        fun current(): List<StatusBarNotification>? = try { instance?.activeNotifications?.toList() } catch (e: SecurityException) { null }
    }
}
