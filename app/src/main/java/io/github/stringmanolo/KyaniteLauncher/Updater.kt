package io.github.stringmanolo.KyaniteLauncher

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates from the GitHub releases, as in KyaniteAndroid. Modes:
 *  none    nothing, ever (the default)
 *  manual  the releases page opens in the browser
 *  auto    every few hours the latest release is read; a newer APK is downloaded and its install offered
 * This file is the only code of the launcher that uses the network. Android asks to confirm every install and only
 * accepts an APK signed with the same key as the installed one.
 */
object Updater {
    private const val REPO = "StringManolo/KyaniteLauncher"
    private const val PAGE = "https://github.com/$REPO/releases"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    private const val APK = "KyaniteLauncher.apk"
    private const val LIMIT = 50L * 1024 * 1024
    private val HOURS = listOf(8, 24, 72, 168)

    private class Release(val tag: String, val apk: String?)

    @Volatile private var busy = false

    /** Debug builds have another package name: a release APK would be a second app, not an update. */
    private fun debug(ctx: Context) = ctx.packageName.endsWith(".debug")

    private fun version(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"

    private fun newer(tag: String, current: String): Boolean {
        fun numbers(s: String) = Regex("\\d+").findAll(s).map { it.value.toIntOrNull() ?: 0 }.toList()
        val a = numbers(tag)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun connect(address: String): HttpURLConnection {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "KyaniteLauncher")
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
        return c
    }

    private fun latest(): Release {
        val json = JSONObject(connect(LATEST).inputStream.bufferedReader().use { it.readText() })
        var apk: String? = null
        val assets = json.optJSONArray("assets")
        if (assets != null) for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val url = asset.optString("browser_download_url")
            // only our own release files
            if (asset.optString("name") == APK && url.startsWith("$PAGE/download/")) apk = url
        }
        return Release(json.getString("tag_name"), apk)
    }

    private fun file(ctx: Context) = File(ctx.cacheDir, "update.apk")

    private fun download(ctx: Context, url: String) {
        val part = File(ctx.cacheDir, "update.part")
        connect(url).inputStream.use { input ->
            part.outputStream().use { out ->
                val buffer = ByteArray(1 shl 16)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > LIMIT) throw IOException("too big")
                    out.write(buffer, 0, n)
                }
            }
        }
        if (!part.renameTo(file(ctx))) throw IOException("cannot save")
    }

    /** The version of a downloaded update that is newer than this app, or null. */
    private fun downloaded(ctx: Context): String? {
        val f = file(ctx)
        if (!f.isFile) return null
        val info = ctx.packageManager.getPackageArchiveInfo(f.path, 0) ?: return null
        val name = info.versionName ?: return null
        return if (info.packageName == ctx.packageName && newer(name, version(ctx))) name else null
    }

    private fun canInstall(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    private fun allowInstall(activity: Activity) {
        start(activity, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
    }

    private fun start(activity: Activity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            say(activity, activity.getString(R.string.cant_open))
        }
    }

    private fun say(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()

    private fun install(activity: Activity) {
        if (!canInstall(activity)) return allowInstall(activity)
        try {
            val installer = activity.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(activity.packageName)
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                val apk = file(activity)
                session.openWrite("update", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // Android writes the result into the intent, so it has to be mutable; it names our own receiver
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(activity, id, Intent(activity, Installed::class.java), flags)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            say(activity, activity.getString(R.string.update_failed, e.message))
        }
    }

    private fun offer(activity: MainActivity, name: String) {
        activity.dialog()
            .setTitle(activity.getString(R.string.update_ready, name))
            .setPositiveButton(R.string.install) { _, _ -> install(activity) }
            .setNegativeButton(R.string.later, null)
            .show()
    }

    /** Reads the latest release in the background; [asked] by the user, so every outcome is said. */
    private fun check(activity: MainActivity, asked: Boolean) {
        if (busy) return
        busy = true
        val app = activity.applicationContext
        Thread {
            var found: String? = null
            var message: String
            var failed = false
            try {
                val release = latest()
                if (release.apk != null && newer(release.tag, version(app))) {
                    val have = downloaded(app)
                    if (have == null || newer(release.tag, have)) download(app, release.apk)
                    found = downloaded(app) ?: throw IOException("not an update of this app")
                    message = app.getString(R.string.update_ready, found)
                } else message = app.getString(R.string.up_to_date, release.tag)
            } catch (e: Exception) {
                failed = true
                message = app.getString(R.string.update_failed, e.message)
            }
            activity.runOnUiThread {
                busy = false
                val prefs = Prefs(app)
                prefs.updateInfo = message
                // no network or GitHub said no: try again in an hour, not in days
                if (failed) prefs.updateChecked = System.currentTimeMillis() - (prefs.updateHours - 1) * 3_600_000L
                if (activity.isFinishing) return@runOnUiThread
                val version = found
                // on its own it offers each version once: it stays in the Updates menu
                if (version != null && (asked || prefs.updateOffered != version)) {
                    prefs.updateOffered = version
                    offer(activity, version)
                } else if (asked) say(activity, message)
            }
        }.start()
    }

    /** Called whenever the home screen comes back. */
    fun checkIfDue(activity: MainActivity) {
        val prefs = Prefs(activity)
        if (prefs.updateMode != "auto" || debug(activity)) return
        val now = System.currentTimeMillis()
        if (now - prefs.updateChecked in 0 until prefs.updateHours * 3_600_000L) return
        prefs.updateChecked = now
        check(activity, false)
    }

    fun menu(activity: MainActivity) {
        val prefs = Prefs(activity)
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun text(id: Int) = activity.getString(id)
        for ((mode, label) in listOf("none" to R.string.update_none, "manual" to R.string.update_manual,
            "auto" to R.string.update_auto)) {
            items += ((if (prefs.updateMode == mode) "◉  " else "○  ") + text(label)) to {
                prefs.updateMode = mode
                if (mode == "auto") {
                    prefs.updateChecked = 0
                    if (!canInstall(activity)) allowInstall(activity)
                    else if (!debug(activity)) check(activity, true)
                }
                if (mode != "auto") menu(activity)
            }
        }
        if (prefs.updateMode == "manual") items += text(R.string.open_releases) to {
            start(activity, Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)))
        }
        if (prefs.updateMode == "auto" && !debug(activity)) {
            items += text(R.string.check_now) to { check(activity, true) }
            items += activity.getString(R.string.update_every, prefs.updateHours) to {
                prefs.updateHours = HOURS[(HOURS.indexOf(prefs.updateHours) + 1) % HOURS.size]
                menu(activity)
            }
            if (!canInstall(activity)) items += text(R.string.allow_install) to { allowInstall(activity) }
            downloaded(activity)?.let { name ->
                items += activity.getString(R.string.install_version, name) to { install(activity) }
            }
        }
        if (debug(activity)) items += text(R.string.update_debug) to {}
        if (prefs.updateInfo.isNotEmpty()) items += prefs.updateInfo to {}
        activity.dialog()
            .setTitle(activity.getString(R.string.updates, version(activity)))
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }
}

/** What Android answers to an install: first that the user has to confirm it. */
class Installed : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            Toast.makeText(context, context.getString(R.string.update_failed, why), Toast.LENGTH_LONG).show()
        }
    }
}
