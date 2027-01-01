package io.github.stringmanolo.KyaniteLauncher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import java.util.concurrent.Executors

private const val AUTH = 1
private const val PERMISSION = 2
private const val NOTIFY = 3
private const val SETUP = 4
private const val BAR_FAVOURITES = 8
private const val DOCK = 5
internal val KYANITE = listOf("io.github.stringmanolo.KyaniteAndroid", "io.github.stringmanolo.KyaniteAndroid.debug")

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var root: SwipeLayout
    private var apps: List<App> = emptyList()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Bar mode: the full list is open. Grid mode: the search screen is open. */
    private var listing = false
    private var query = ""
    private var page = 0
    private var moving: App? = null
    private var afterAuth: (() -> Unit)? = null
    private var list: ListView? = null

    private val changes = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    private val launcherApps get() = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        root = SwipeLayout(this)
        root.isFocusableInTouchMode = true
        applyFullscreen()
        setContentView(root)
        launcherApps.registerCallback(changes, main)
        render()
        reload()
        askNotifications()
        if (recover(intent)) return
        // not after the system recreated us: coming back from the terminal must not bounce into it again
        if (savedInstanceState == null && prefs.mode == Mode.TERMINAL && prefs.setup == 0) openTerminal()
    }

    /** A button of the recovery notification. */
    private fun recover(intent: Intent): Boolean {
        val id = intent.getStringExtra(Recovery.EXTRA_MODE) ?: return false
        intent.removeExtra(Recovery.EXTRA_MODE)
        prefs.mode = Mode.values().firstOrNull { it.id == id } ?: return false
        render()
        return true
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && prefs.recovery && !prefs.askedNotify &&
            !Phone.granted(this, Manifest.permission.POST_NOTIFICATIONS)) {
            prefs.askedNotify = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFY)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyFullscreen() {
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (prefs.fullscreen) flags = flags or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        window.decorView.systemUiVisibility = flags
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullscreen()
    }

    override fun onResume() {
        super.onResume()
        applyFullscreen()
        Recovery.update(this)
        if (prefs.setup > 1) setupStep()
        // something was changed from the terminal or by ConfirmActivity
        if (Prefs.changed) {
            Prefs.changed = false
            reload()
        }
    }

    override fun onDestroy() {
        launcherApps.unregisterCallback(changes)
        worker.shutdown()
        super.onDestroy()
    }

    /** Icons are read off the UI thread. */
    private fun reload() {
        worker.execute {
            val found = loadApps(applicationContext)
            main.post {
                apps = found
                seedFavourites()
                render()
            }
        }
    }

    /** First run: put the usual four apps in the favourites. */
    private fun seedFavourites() {
        if (prefs.seeded || apps.isEmpty()) return
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")),
            Intent("android.media.action.STILL_IMAGE_CAMERA")
        )
        val packages = intents.mapNotNull { packageManager.resolveActivity(it, 0)?.activityInfo?.packageName }
        prefs.favourites = packages.mapNotNull { p -> apps.firstOrNull { it.pkg == p }?.key }.distinct()
        prefs.seeded = true
    }

    /** Home pressed while we are the launcher. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        listing = false
        query = ""
        moving = null
        hideKeyboard()
        render()
        if (!recover(intent) && prefs.mode == Mode.TERMINAL && prefs.setup == 0) openTerminal()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        hideKeyboard()
        if (listing || query.isNotEmpty() || moving != null) {
            listing = false
            query = ""
            moving = null
            hideKeyboard()
            render()
        }
    }

    private fun visible(): List<App> {
        val hidden = prefs.hidden.toSet()
        return apps.filter { it.key !in hidden }
    }

    private fun byKey(keys: List<String>): List<App> {
        val all = visible().associateBy { it.key }
        return keys.mapNotNull { all[it] }
    }

    private fun render() {
        val theme = prefs.theme
        root.removeAllViews()
        root.onSwipeUp = null
        root.onSwipeDown = null
        list = null
        root.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(theme.wall)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.argb(if (listing || query.isNotEmpty()) 170 else 45, 0, 0, 0))
        }
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        if (prefs.mode == Mode.GRID && !listing) gridScreen(content) else barScreen(content)
        content.requestApplyInsets()
    }

    // ---- Search bar mode (also the search screen of the other modes)

    private fun barScreen(content: LinearLayout) {
        val theme = prefs.theme
        val middle = FrameLayout(this)
        content.addView(middle, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val favourites = LinearLayout(this).apply { setGravity(Gravity.BOTTOM) }
        byKey(prefs.favourites).take(BAR_FAVOURITES).forEach { app ->
            val cell = FrameLayout(this).apply {
                addView(icon(app, 38), FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
                setOnClickListener { open(app) }
                setOnLongClickListener { appMenu(app); true }
            }
            favourites.addView(cell, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        val results = ListView(this).apply {
            divider = null
            isStackFromBottom = true
            isVerticalScrollBarEnabled = false
        }
        list = results
        val empty = label(getString(R.string.no_apps), 16f).apply { setPadding(dp(20), 0, 0, dp(12)) }
        middle.addView(results, FrameLayout.LayoutParams(MATCH, MATCH))
        middle.addView(empty, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM))
        middle.addView(favourites, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        fun refresh() {
            val searching = listing || query.isNotEmpty()
            val found = if (searching) visible().filter { it.search.contains(plain(query)) }
                .sortedBy { !it.search.startsWith(plain(query)) } else emptyList()
            // Best match at the bottom, next to the thumb.
            results.adapter = AppAdapter(found.asReversed())
            results.visibility = if (searching) View.VISIBLE else View.GONE
            empty.visibility = if (searching && found.isEmpty() && apps.isNotEmpty()) View.VISIBLE else View.GONE
            favourites.visibility = if (searching) View.GONE else View.VISIBLE
        }

        val bar = LinearLayout(this).apply {
            setGravity(Gravity.CENTER_VERTICAL)
            background = rounded(theme.bar, dp(26))
        }
        val menu = label("⋮", 22f, theme.text).apply {
            setGravity(Gravity.CENTER)
            contentDescription = getString(R.string.menu)
            setOnClickListener { settings() }
        }
        val input = EditText(this).apply {
            background = null
            hint = getString(R.string.search)
            setHintTextColor(Color.argb(150, 255, 255, 255))
            setTextColor(theme.text)
            textSize = 17f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(query)
            setSelection(query.length)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    query = s.toString()
                    content.setBackgroundColor(Color.argb(if (listing || query.isNotEmpty()) 170 else 45, 0, 0, 0))
                    refresh()
                }
            })
            setOnEditorActionListener { _, _, _ ->
                val adapter = results.adapter
                if (query.isNotEmpty() && adapter != null && adapter.count > 0) open(adapter.getItem(adapter.count - 1) as App)
                true
            }
        }
        val circle = FrameLayout(this).apply {
            contentDescription = getString(R.string.toggle)
            addView(View(this@MainActivity).apply {
                background = rounded(Color.TRANSPARENT, dp(10)).apply { setStroke(dp(4), theme.accent) }
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener {
                listing = !listing
                query = ""
                hideKeyboard()
                render()
            }
        }
        bar.addView(menu, LinearLayout.LayoutParams(dp(48), dp(52)))
        bar.addView(input, LinearLayout.LayoutParams(0, dp(52), 1f))
        bar.addView(circle, LinearLayout.LayoutParams(dp(52), dp(52)))
        content.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(12), dp(6), dp(12), dp(12)) })
        refresh()
    }

    private inner class AppAdapter(private val items: List<App>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val app = items[position]
            return LinearLayout(this@MainActivity).apply {
                setGravity(Gravity.CENTER_VERTICAL)
                setPadding(dp(20), dp(8), dp(16), dp(8))
                addView(icon(app, 46))
                addView(label(app.label, 18f).apply { setPadding(dp(16), 0, dp(8), 0) }, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (app.key in prefs.locked) addView(label(getString(R.string.locked), 12f, prefs.theme.accent))
                setOnClickListener { open(app) }
                setOnLongClickListener { appMenu(app); true }
            }
        }
    }

    // ---- Grid mode

    /** The user's order first, newly installed apps after it. */
    private fun ordered(): List<App> {
        val position = prefs.order.withIndex().associate { it.value to it.index }
        return visible().sortedWith(compareBy<App> { position[it.key] ?: Int.MAX_VALUE }.thenBy { it.search })
    }

    private fun swap(a: App, b: App) {
        val keys = ordered().map { it.key }.toMutableList()
        val i = keys.indexOf(a.key)
        val j = keys.indexOf(b.key)
        if (i >= 0 && j >= 0) keys[i] = b.key.also { keys[j] = a.key }
        prefs.order = keys
    }

    private fun gridScreen(content: LinearLayout) {
        root.onSwipeUp = { listing = true; render(); focusSearch() }
        root.onSwipeDown = { notifications() }

        val height = resources.displayMetrics.heightPixels
        val rows = ((height - dp(230)) / dp(100)).coerceIn(2, 6)
        val columns = 4
        val dots = LinearLayout(this).apply { setGravity(Gravity.CENTER) }

        fun paintDots(current: Int) {
            for (i in 0 until dots.childCount) {
                dots.getChildAt(i).background = rounded(if (i == current) Color.WHITE else Color.argb(100, 255, 255, 255), dp(5))
            }
        }

        val pages = ordered().chunked(rows * columns).map { group ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(16), dp(8), 0)
                for (r in 0 until rows) {
                    val line = LinearLayout(this@MainActivity)
                    for (c in 0 until columns) {
                        val app = group.getOrNull(r * columns + c)
                        val cell: View = if (app == null) View(this@MainActivity) else tile(app).apply {
                            alpha = if (app.key == moving?.key) 0.4f else 1f
                            setOnClickListener {
                                val from = moving
                                if (from == null) open(app) else {
                                    swap(from, app)
                                    moving = null
                                    render()
                                }
                            }
                            setOnLongClickListener { appMenu(app); true }
                        }
                        line.addView(cell, LinearLayout.LayoutParams(0, MATCH, 1f))
                    }
                    addView(line, LinearLayout.LayoutParams(MATCH, 0, 1f))
                }
            }
        }
        val pager = Pager(this, pages, page) {
            page = it
            paintDots(it)
        }
        content.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (pages.size > 1) repeat(pages.size) {
            dots.addView(View(this), LinearLayout.LayoutParams(dp(8), dp(8)).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        paintDots(pager.page)
        content.addView(dots, LinearLayout.LayoutParams(MATCH, dp(28)))

        val dock = LinearLayout(this).apply { setPadding(dp(8), dp(4), dp(8), dp(16)) }
        byKey(prefs.favourites).take(DOCK).forEach { app ->
            val cell = FrameLayout(this).apply {
                addView(icon(app, 54), FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
                setOnClickListener { open(app) }
                setOnLongClickListener { appMenu(app); true }
            }
            dock.addView(cell, LinearLayout.LayoutParams(0, dp(60), 1f))
        }
        val settingsButton = label("⋮", 22f).apply {
            setGravity(Gravity.CENTER)
            contentDescription = getString(R.string.menu)
            setOnClickListener { settings() }
        }
        dock.addView(settingsButton, LinearLayout.LayoutParams(dp(32), dp(60)))
        content.addView(dock, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    // ---- Terminal mode: a real terminal, KyaniteAndroid

    /**
     * In terminal mode, Home goes straight to KyaniteAndroid. Back from there lands on the search bar screen, so the
     * launcher and its settings stay reachable (also if the terminal is missing or its lock is not passed).
     */
    private fun openTerminal() {
        val intent = KYANITE.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (intent == null) {
            toast(R.string.no_kyanite)
            return
        }
        // asked by package: at start-up the app list is not loaded yet, and the lock must hold anyway
        if (intent.component?.packageName?.let { prefs.isLocked(it) } == true) authenticate { startActivity(intent) }
        else startActivity(intent)
    }

    // ---- Actions

    private fun open(app: App) {
        fun go() {
            try {
                launcherApps.startMainActivity(ComponentName.unflattenFromString(app.key), Process.myUserHandle(), null, null)
                listing = false
                query = ""
                hideKeyboard()
                main.postDelayed({ render() }, 400)
            } catch (e: ActivityNotFoundException) {
                toast(R.string.cant_open)
            } catch (e: SecurityException) {
                toast(R.string.cant_open)
            }
        }
        if (app.key in prefs.locked) authenticate { go() } else go()
    }

    /** Uses the phone's own PIN, pattern or password; the launcher stores no secret. */
    @Suppress("DEPRECATION")
    private fun authenticate(then: () -> Unit) {
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val intent = keyguard.createConfirmDeviceCredentialIntent(getString(R.string.app_name), getString(R.string.auth))
        if (intent == null) {
            toast(R.string.need_lock)
            return
        }
        afterAuth = then
        startActivityForResult(intent, AUTH)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != AUTH) return
        val then = afterAuth
        afterAuth = null
        if (resultCode == RESULT_OK) then?.invoke()
    }

    private fun appMenu(app: App) {
        val favourite = app.key in prefs.favourites
        val locked = app.key in prefs.locked
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        actions += (if (favourite) R.string.remove_fav else R.string.add_fav) to {
            val limit = if (prefs.mode == Mode.GRID) DOCK else BAR_FAVOURITES
            when {
                favourite -> prefs.favourites = prefs.favourites - app.key
                byKey(prefs.favourites).size >= limit -> toast(R.string.fav_full)
                else -> prefs.favourites = prefs.favourites + app.key
            }
            render()
        }
        if (prefs.mode == Mode.GRID && !listing) actions += R.string.move to {
            moving = app
            toast(R.string.move_hint)
            render()
        }
        actions += R.string.hide to {
            // A locked app must not be hideable by someone who cannot unlock it.
            fun hide() {
                prefs.hidden = prefs.hidden + app.key
                render()
            }
            if (locked) authenticate { hide() } else hide()
        }
        actions += (if (locked) R.string.unlock else R.string.lock) to {
            if (locked) authenticate { prefs.locked = prefs.locked - app.key; render() }
            else {
                val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                if (keyguard.isDeviceSecure) prefs.locked = prefs.locked + app.key else toast(R.string.need_lock)
                render()
            }
        }
        actions += R.string.info to {
            appDetails(app.pkg)
        }
        choose(app.label, actions.map { getString(it.first) }) { actions[it].second() }
    }

    private fun choose(title: String, items: List<String>, picked: (Int) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, i -> picked(i) }
            .show()
    }

    @SuppressLint("InlinedApi")
    private fun settings() {
        val items = listOf(R.string.mode, R.string.theme, R.string.hidden, R.string.phone, R.string.set_default).map { getString(it) } +
            listOf(mark(prefs.fullscreen, R.string.fullscreen), mark(prefs.recovery, R.string.recovery),
                getString(R.string.setup_all), mark(prefs.advanced, R.string.advanced),
                getString(R.string.lock_screen))
        choose(getString(R.string.settings), items) { which ->
            when (which) {
                0 -> choose(getString(R.string.mode), Mode.values().map { getString(it.label) }) {
                    prefs.mode = Mode.values()[it]
                    listing = false
                    query = ""
                    page = 0
                    render()
                    if (prefs.mode == Mode.TERMINAL) openTerminal()
                }
                1 -> choose(getString(R.string.theme), THEMES.map { it.label }) {
                    prefs.theme = THEMES[it]
                    render()
                }
                2 -> hiddenApps()
                3 -> phoneSettings()
                7 -> confirmSetup()
                9 -> if ((getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure) authenticate { lockSettings() }
                    else lockSettings()
                8 -> if (prefs.advanced) prefs.advanced = false else unlockAdvanced()
                5 -> {
                    prefs.fullscreen = !prefs.fullscreen
                    applyFullscreen()
                    render()
                }
                6 -> {
                    prefs.recovery = !prefs.recovery
                    prefs.askedNotify = false
                    askNotifications()
                    Recovery.update(this)
                }
                else -> startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            }
        }
    }

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    private fun unlockAdvanced() {
        val code = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.advanced_code)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        dialog().setTitle(R.string.advanced_warning_title)
            .setMessage(R.string.advanced_warning)
            .setView(code)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                // a speed bump against doing it by accident, not a secret
                if (code.text.toString() == "1337") prefs.advanced = true else toast(R.string.advanced_wrong)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun lockSettings() {
        val items = listOf(mark(prefs.lockKind == "", R.string.off), mark(prefs.lockKind == "pin", R.string.pin),
            mark(prefs.lockKind == "pattern", R.string.pattern), mark(prefs.lockShake, R.string.shake),
            mark(prefs.lockAfterBoot, R.string.lock_after_boot), mark(prefs.lockNews, R.string.lock_news))
        choose(getString(R.string.lock_screen), items) {
            when (it) {
                0 -> { prefs.lockKind = ""; prefs.lockSecret = ""; lockSettings() }
                3 -> { prefs.lockShake = !prefs.lockShake; lockSettings() }
                5 -> {
                    prefs.lockNews = !prefs.lockNews
                    if (prefs.lockNews && !Phone.canListen(this)) startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
                    else lockSettings()
                }
                4 -> {
                    prefs.lockAfterBoot = !prefs.lockAfterBoot
                    prefs.lastBoot = bootCount(this)
                    lockSettings()
                }
                else -> {
                    // without the service there is nothing to draw the lock screen with
                    if (!Actions.connected()) {
                        toast(R.string.no_accessibility)
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } else newSecret(if (it == 1) "pin" else "pattern", null)
                }
            }
        }
    }

    /** Asked twice: a typing mistake must not become the secret. */
    private fun newSecret(kind: String, first: String?) {
        var box: AlertDialog? = null
        fun entered(secret: String) {
            box?.dismiss()
            when {
                secret.length < 4 -> { toast(R.string.too_short); newSecret(kind, null) }
                first == null -> newSecret(kind, secret)
                first != secret -> { toast(R.string.no_match); newSecret(kind, null) }
                else -> {
                    Secret.set(prefs, secret)
                    prefs.lockKind = kind
                    toast(R.string.lock_ready)
                }
            }
        }
        val title = if (first != null) R.string.repeat else if (kind == "pin") R.string.pin else R.string.pattern
        val builder = dialog().setTitle(title).setNegativeButton(android.R.string.cancel, null)
        if (kind == "pin") {
            val field = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                setTextColor(Color.WHITE)
            }
            builder.setView(field).setPositiveButton(android.R.string.ok) { _, _ -> entered(field.text.toString()) }
        } else {
            val holder = FrameLayout(this)
            holder.addView(PatternView(this) { entered(it) }, FrameLayout.LayoutParams(dp(260), dp(260), Gravity.CENTER))
            builder.setView(holder)
        }
        box = builder.show()
    }

    // ---- Set up everything: one step each time the launcher is back in front

    private fun confirmSetup() {
        dialog().setTitle(R.string.setup_all)
            .setMessage(R.string.setup_explain)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.setup = 1
                if (!Phone.enable(this, true)) toast(R.string.no_kyanite)
                setupStep()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun setupStep() {
        while (prefs.setup > 0) {
            val step = prefs.setup
            prefs.setup = step + 1
            val screen = when (step) {
                1 -> {
                    var wanted = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_SMS,
                        Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE,
                        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) wanted = wanted + Manifest.permission.POST_NOTIFICATIONS
                    val missing = wanted.filter { !Phone.granted(this, it) }
                    if (missing.isNotEmpty()) return requestPermissions(missing.toTypedArray(), SETUP)
                    null
                }
                2 -> if (Phone.canWrite(this)) null
                    else Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                3 -> if (Phone.canListen(this)) null else Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                4 -> if (Phone.canSilence(this)) null else Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                5 -> if (Actions.connected()) null else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                6 -> if (Phone.canSeeUsage(this)) null else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                7 -> Intent(Settings.ACTION_HOME_SETTINGS)
                else -> {
                    prefs.setup = 0
                    toast(R.string.setup_done)
                    null
                }
            }
            if (screen != null) {
                try {
                    return startActivity(screen)
                } catch (e: ActivityNotFoundException) {
                    toast(R.string.cant_open)
                }
            }
        }
    }

    private fun mark(value: Boolean, text: Int) = (if (value) "☑  " else "☐  ") + getString(text)

    /** The only place of the Kyanite apps that asks for these permissions. */
    private fun phoneSettings() {
        val on = Phone.enabled(this)
        val permissions = listOf(
            R.string.perm_contacts to Manifest.permission.READ_CONTACTS,
            R.string.perm_read_sms to Manifest.permission.READ_SMS,
            R.string.perm_send_sms to Manifest.permission.SEND_SMS,
            R.string.perm_calls to Manifest.permission.CALL_PHONE,
            R.string.perm_location to Manifest.permission.ACCESS_FINE_LOCATION
        )
        val items = mutableListOf(mark(on, R.string.phone_allow))
        if (on) {
            items += permissions.map { mark(Phone.granted(this, it.second), it.first) }
            items += mark(Phone.canWrite(this), R.string.perm_brightness)
            items += mark(Phone.canListen(this), R.string.perm_notifications)
            items += mark(Phone.canSilence(this), R.string.perm_dnd)
            items += mark(Actions.connected(), R.string.perm_accessibility)
            items += mark(Phone.canSeeUsage(this), R.string.perm_usage)
        }
        choose(getString(R.string.phone), items) { i ->
            if (i == 0) {
                if (!Phone.enable(this, !on)) toast(R.string.no_kyanite)
                phoneSettings()
            } else if (i <= permissions.size) {
                val permission = permissions[i - 1].second
                // a granted permission can only be taken away in Android's own screen
                if (Phone.granted(this, permission)) appDetails(packageName)
                else requestPermissions(if (permission == Manifest.permission.ACCESS_FINE_LOCATION)
                    arrayOf(permission, Manifest.permission.ACCESS_COARSE_LOCATION) else arrayOf(permission), PERMISSION)
            } else if (i == permissions.size + 1) {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            } else if (i == permissions.size + 2) {
                startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            } else if (i == permissions.size + 3) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            } else if (i == permissions.size + 4) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == NOTIFY) Recovery.update(this)
        if (requestCode != PERMISSION) return
        // refused twice, Android stops showing the question: its own screen is the way left
        if (grantResults.any { it != PackageManager.PERMISSION_GRANTED }) toast(R.string.perm_refused)
        else phoneSettings()
    }

    private fun appDetails(pkg: String) =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))

    private fun hiddenApps() {
        val hidden = apps.filter { it.key in prefs.hidden }
        if (hidden.isEmpty()) {
            toast(R.string.none_hidden)
            return
        }
        fun show() = choose(getString(R.string.hidden), hidden.map { it.label }) { i ->
            val app = hidden[i]
            choose(app.label, listOf(getString(R.string.unhide))) {
                prefs.hidden = prefs.hidden - app.key
                render()
            }
        }
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (keyguard.isDeviceSecure) authenticate { show() } else show()
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    private fun notifications() {
        // There is no public API for this; if a phone does not allow it, nothing happens.
        try {
            val service = getSystemService("statusbar") ?: return
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
        } catch (e: ReflectiveOperationException) {
        } catch (e: SecurityException) {
        }
    }

    private fun focusSearch() {
        val field = findEditText(root) ?: return
        field.requestFocus()
        field.post { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0) }
    }

    private fun findEditText(view: View): EditText? {
        if (view is EditText) return view
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) findEditText(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun hideKeyboard() {
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        manager.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
