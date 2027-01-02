package io.github.stringmanolo.KyaniteLauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/**
 * Export and import of the launcher's settings as one JSON file. Only the listed settings travel: never the lock
 * screen's secret, who may use the phone commands or the advanced switch.
 */
object Backup {
    private const val FORMAT = "kyanite-launcher"
    private const val LIMIT = 1_000_000
    private val TEXTS = listOf("mode", "theme", "favourites", "grid", "dock", "desk", "order", "hidden", "locked", "names")
    private val FLAGS = listOf("themeDock", "fullscreen", "recovery", "lockShake", "lockNews", "dockSeeded", "seeded")
    private val NUMBERS = listOf("workspaces", "nightLight")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun export(ctx: Context): String {
        val all = prefs(ctx).all
        val out = JSONObject().put("format", FORMAT)
        // the lists are kept one item per line: as arrays they can be read and edited
        for (key in TEXTS) (all[key] as? String)?.let { value ->
            out.put(key, if (key == "mode" || key == "theme") value else JSONArray(value.split('\n').filter { it.isNotEmpty() }))
        }
        for (key in FLAGS) (all[key] as? Boolean)?.let { out.put(key, it) }
        for (key in NUMBERS) (all[key] as? Int)?.let { out.put(key, it) }
        return out.toString(2)
    }

    fun read(input: InputStream): String {
        val bytes = ByteArray(LIMIT + 1)
        var size = 0
        while (size < bytes.size) {
            val n = input.read(bytes, size, bytes.size - size)
            if (n < 0) break
            size += n
        }
        require(size <= LIMIT)
        return String(bytes, 0, size)
    }

    /** Throws, and changes nothing, when [text] is not one of our files. */
    fun restore(ctx: Context, text: String) {
        val json = JSONObject(text)
        require(json.optString("format") == FORMAT)
        val edit = prefs(ctx).edit()
        for (key in TEXTS) if (json.has(key)) {
            if (key == "mode" || key == "theme") edit.putString(key, json.getString(key))
            else {
                val list = json.getJSONArray(key)
                edit.putString(key, (0 until list.length()).joinToString("\n") { list.getString(it) })
            }
        }
        for (key in FLAGS) if (json.has(key)) edit.putBoolean(key, json.getBoolean(key))
        for (key in NUMBERS) if (json.has(key)) edit.putInt(key, json.getInt(key))
        edit.apply()
    }
}
