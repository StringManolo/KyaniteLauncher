package io.github.stringmanolo.KyaniteLauncher

import android.content.Context

/** Keeps the last crash on the phone (nothing is sent anywhere), shown by "phone status". */
object Crash {
    private var installed = false

    fun record(ctx: Context) {
        if (installed) return
        installed = true
        val prefs = ctx.applicationContext.getSharedPreferences("crash", Context.MODE_PRIVATE)
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            prefs.edit().putString("last", java.util.Date().toString() + "\n" + error.stackTraceToString().take(2000)).commit()
            next?.uncaughtException(thread, error)
        }
    }

    fun last(ctx: Context): String = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("last", "")!!
}
