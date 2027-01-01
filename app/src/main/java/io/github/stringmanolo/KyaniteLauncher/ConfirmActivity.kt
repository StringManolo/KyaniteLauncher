package io.github.stringmanolo.KyaniteLauncher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.telephony.SmsManager
import android.widget.Toast

/**
 * The confirmations of the terminal: unhide, unlock or open an app after the phone's PIN; send an SMS or call after a
 * tap. Exported for KyaniteAndroid; anything else lacks the [Tickets] pass and gets nothing.
 */
class ConfirmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // the PIN screen is already up; its result is on the way
        val action = intent.getStringExtra("action")
        if (!Tickets.use(intent.getStringExtra("ticket"), action)) return finish()
        if (action == "sms" || action == "call") return confirmPhone(action == "sms")
        if (action == "set") return confirmSetting()
        if (action == "grant") return grant()
        val target = intent.getStringExtra("target")
        val name = target?.let { appLabels(this)[it] }
        val title = when (action) {
            "unhide" -> R.string.unhide
            "unlock" -> R.string.unlock
            "open" -> R.string.open
            else -> null
        }
        if (name == null || title == null) return finish()
        val question = "${getString(title)}: $name"
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        val pin = keyguard.createConfirmDeviceCredentialIntent(getString(R.string.app_name), question)
        when {
            pin != null -> startActivityForResult(pin, 1)
            // without a screen lock the launcher shows hidden apps without asking too, but never silently
            action == "unhide" -> AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(question)
                .setPositiveButton(android.R.string.ok) { _, _ -> apply() }
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener { finish() }
                .show()
            else -> {
                Toast.makeText(this, R.string.need_lock, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun fail(text: Int) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun confirmSetting() {
        val table = intent.getStringExtra("target")
        val text = intent.getStringExtra("text") ?: ""
        val key = text.substringBefore('\n')
        val value = text.substringAfter('\n', "")
        if (!Prefs(this).advanced) return fail(R.string.advanced_off)
        if (table !in listOf("system", "secure", "global") || key.isEmpty() || text.length > 480 ||
            text.any { it.isISOControl() && it != '\n' } || value.contains('\n')) return fail(R.string.bad_request)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.advanced_warning_title)
            .setMessage("$table / $key\n\n${Phone.get(this, table!!, key)}\n→ $value")
            .setPositiveButton(android.R.string.ok) { _, _ ->
                try {
                    Phone.put(this, table, key, value)
                } catch (e: RuntimeException) {
                    // SecurityException: permission not granted. IllegalArgumentException: Android refuses that key.
                    Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    /** A permission asked from the terminal: Android's own popup or screen is where the user accepts it. */
    private fun grant() {
        if (!Phone.enabled(this)) return fail(R.string.phone_off)
        val runtime = mapOf("contacts" to Manifest.permission.READ_CONTACTS, "sms" to Manifest.permission.READ_SMS,
            "sendsms" to Manifest.permission.SEND_SMS, "calls" to Manifest.permission.CALL_PHONE)
        val name = intent.getStringExtra("target")
        runtime[name]?.let { return requestPermissions(arrayOf(it), 2) }
        // Android only grants the precise one when both are asked together
        if (name == "location") return requestPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        val screen = when (name) {
            "system" -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
            "notifications" -> Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
            "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "usage" -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            else -> return fail(R.string.bad_request)
        }
        startActivity(screen)
        finish()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.any { it != PackageManager.PERMISSION_GRANTED }) fail(R.string.perm_refused) else finish()
    }

    private fun confirmPhone(sms: Boolean) {
        val number = Phone.number(intent.getStringExtra("target"))
        val text = if (sms) (intent.getStringExtra("text") ?: "").map { if (it.isISOControl() && it != '\n') ' ' else it }.joinToString("") else ""
        val permission = if (sms) Manifest.permission.SEND_SMS else Manifest.permission.CALL_PHONE
        val problem = when {
            !Phone.enabled(this) -> R.string.phone_off
            !Phone.granted(this, permission) -> R.string.no_permission
            // the whole message must fit on the screen: the user approves exactly what is sent
            number == null || (sms && (text.isEmpty() || text.length > 480)) -> R.string.bad_request
            else -> null
        }
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            return finish()
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(if (sms) R.string.confirm_sms else R.string.confirm_call, number))
            .setMessage(if (sms) text else null)
            .setPositiveButton(if (sms) R.string.send else R.string.call) { _, _ -> perform(sms, number!!, text) }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun perform(sms: Boolean, number: String, text: String) {
        try {
            if (sms) {
                @Suppress("DEPRECATION")
                val manager = SmsManager.getDefault()
                manager.sendMultipartTextMessage(number, null, manager.divideMessage(text), null, null)
            } else startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)))
        } catch (e: RuntimeException) {
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == RESULT_OK) apply()
        finish()
    }

    private fun apply() {
        val prefs = Prefs(this)
        val target = intent.getStringExtra("target") ?: return
        when (intent.getStringExtra("action")) {
            "unhide" -> prefs.hidden = prefs.hidden - target
            "unlock" -> prefs.locked = prefs.locked - target
            "open" -> try {
                (getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps)
                    .startMainActivity(ComponentName.unflattenFromString(target), Process.myUserHandle(), null, null)
            } catch (e: RuntimeException) {
                Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show()
            }
        }
        Prefs.changed = true
    }
}
