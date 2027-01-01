package io.github.stringmanolo.KyaniteLauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/** A permanent notification to get out of a broken setup: change the mode or the launcher without using either. */
object Recovery {
    const val EXTRA_MODE = "recovery_mode"
    private const val ID = 1

    @Suppress("DEPRECATION")
    fun update(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!Prefs(ctx).recovery) return nm.cancel(ID)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel("recovery", ctx.getString(R.string.recovery), NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        fun mode(request: Int, mode: Mode) = PendingIntent.getActivity(ctx, request,
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_MODE, mode.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        val other = PendingIntent.getActivity(ctx, 9, Intent(Settings.ACTION_HOME_SETTINGS), flags)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, "recovery") else Notification.Builder(ctx)
        builder.setSmallIcon(R.drawable.ic_k)
            .setContentTitle(ctx.getString(R.string.recovery))
            .setOngoing(true)
            .addAction(0, ctx.getString(R.string.mode_bar), mode(1, Mode.BAR))
            .addAction(0, ctx.getString(R.string.mode_grid), mode(2, Mode.GRID))
            .addAction(0, ctx.getString(R.string.other_launcher), other)
        nm.notify(ID, builder.build())
    }
}
