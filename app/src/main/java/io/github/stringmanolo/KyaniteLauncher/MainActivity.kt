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
import android.content.res.Configuration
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
import android.view.WindowManager
import android.graphics.Rect
import kotlin.math.hypot
import android.widget.AbsListView
import android.view.ViewAnimationUtils
import android.util.TypedValue
import android.graphics.drawable.ColorDrawable
import java.util.concurrent.Executors

private const val AUTH = 1
private const val PERMISSION = 2
private const val NOTIFY = 3
private const val SETUP = 4
private const val EXPORT = 5
private const val IMPORT = 6
private const val BAR_FAVOURITES = 11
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
    internal var page = 0
    private var grid: GridScreen? = null
    private var docks: DockView? = null
    private var reveal = false
    private var bottomInset = 0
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
        Crash.record(this)
        prefs = Prefs(this)
        root = SwipeLayout(this)
        root.isFocusableInTouchMode = true
        // With the status bar hidden Android may not resize the window for the keyboard: measure what it covers.
        root.viewTreeObserver.addOnGlobalLayoutListener { fitKeyboard() }
        applyFullscreen()
        setContentView(root)
        launcherApps.registerCallback(changes, main)
        render()
        reload()
        askNotifications()
        if (recover(intent)) return
        // not after the system recreated us: coming back from the terminal must not bounce into it again
        if (savedInstanceState == null && prefs.mode == Mode.TERMINAL && !prefs.themeDock && prefs.setup == 0) openTerminal()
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
        // the notch is part of the screen too
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullscreen()
    }

    override fun onResume() {
        super.onResume()
        applyFullscreen()
        Recovery.update(this)
        Updater.checkIfDue(this)
        // notification dots
        if ((prefs.mode != Mode.TERMINAL || prefs.themeDock) && apps.isNotEmpty() && !listing && query.isEmpty()) render()
        if (prefs.setup > 1) setupStep()
        // something was changed from the terminal or by ConfirmActivity
        if (Prefs.changed) {
            Prefs.changed = false
            reload()
        }
    }

    /** Turned to the side or back: every screen is measured from the display. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyFullscreen()
        render()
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
        page = 0
        hideKeyboard()
        render()
        if (!recover(intent) && prefs.mode == Mode.TERMINAL && !prefs.themeDock && prefs.setup == 0) openTerminal()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        hideKeyboard()
        if (grid?.closeFolder() == true) return
        if (listing || query.isNotEmpty()) {
            listing = false
            query = ""
            render()
        }
    }

    internal fun visible(): List<App> {
        val hidden = prefs.hidden.toSet()
        return apps.filter { it.key !in hidden }
    }

    private fun byKey(keys: List<String>): List<App> {
        val all = visible().associateBy { it.key }
        return keys.mapNotNull { all[it] }
    }

    private var content: View? = null
    private var keyboard = 0

    private fun fitKeyboard() {
        val frame = Rect().also { root.getWindowVisibleDisplayFrame(it) }
        val at = IntArray(2).also { root.getLocationOnScreen(it) }
        val hidden = at[1] + root.height - frame.bottom
        val now = if (hidden > root.height * 0.15f) hidden else 0
        if (now == keyboard) return
        keyboard = now
        content?.setPadding(0, 0, 0, maxOf(bottomInset, keyboard))
    }

    private fun render() {
        val theme = prefs.theme
        root.removeAllViews()
        root.onSwipeUp = null
        root.onSwipeDown = null
        list = null
        grid = null
        docks = null
        val wallpaper = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(theme.wall)
        }
        val docked = prefs.themeDock && !listing && query.isEmpty()
        val paged = prefs.mode == Mode.GRID && !prefs.themeDock && !listing
        // the paged home scrolls a wallpaper wider than the screen
        val width = if (paged) (resources.displayMetrics.widthPixels * 1.3f).toInt() else MATCH
        root.addView(wallpaper, FrameLayout.LayoutParams(width, MATCH))
        val content = FrameLayout(this)
        // under the status bar, above the navigation bar and the keyboard
        @Suppress("DEPRECATION")
        content.setOnApplyWindowInsetsListener { view, insets ->
            bottomInset = insets.systemWindowInsetBottom
            view.setPadding(0, 0, 0, maxOf(bottomInset, keyboard))
            insets
        }
        content.setPadding(0, 0, 0, maxOf(bottomInset, keyboard))
        this.content = content
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        if (docked) dockScreen(content) else if (paged) gridScreen(content, wallpaper) else barScreen(content)
        content.requestApplyInsets()
    }

    // ---- Search bar mode (also the search screen of the other modes)

    /** Sizes measured on a 576 px wide screenshot, scaled to this screen. */
    private fun barScreen(content: FrameLayout) {
        val theme = prefs.theme
        val u = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) / 576f
        fun px(v: Float) = (v * u).toInt()
        val screen = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(screen, FrameLayout.LayoutParams(MATCH, MATCH))
        val middle = FrameLayout(this)
        screen.addView(middle, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val favourites = LinearLayout(this).apply { setGravity(Gravity.CENTER) }
        val news = Notifications.packages()
        byKey(prefs.favourites).take(BAR_FAVOURITES).forEach { app ->
            val cell = FrameLayout(this).apply {
                contentDescription = app.label
                addView(ImageView(this@MainActivity).apply { setImageDrawable(app.icon) },
                    FrameLayout.LayoutParams(px(31f), px(31f), Gravity.CENTER))
                if (app.pkg in news) addView(View(this@MainActivity).apply { background = rounded(app.color, px(6f)) },
                    FrameLayout.LayoutParams(px(11f), px(11f), Gravity.CENTER).apply { leftMargin = px(28f); bottomMargin = px(28f) })
                setOnClickListener { open(app) }
                setOnLongClickListener { appMenu(app); true }
            }
            favourites.addView(cell, LinearLayout.LayoutParams(px(49.5f), px(72f)))
        }
        val results = ListView(this).apply {
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            isStackFromBottom = true
            isVerticalScrollBarEnabled = false
        }
        list = results
        val empty = label(getString(R.string.no_apps), 16f).apply { setPadding(px(34f), 0, 0, px(20f)) }
        middle.addView(results, FrameLayout.LayoutParams(MATCH, MATCH).apply { bottomMargin = px(16f) })
        middle.addView(empty, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM))
        middle.addView(favourites, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { bottomMargin = px(27f) })

        val bar = FrameLayout(this)
        val menu = label("⋮", 20f, theme.text).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 36f * u)
            setGravity(Gravity.CENTER)
            alpha = 0.7f
            setShadowLayer(0f, 0f, 0f, 0)
            contentDescription = getString(R.string.menu)
            setOnClickListener { settings() }
        }
        val ring = View(this)
        val circle = FrameLayout(this).apply {
            contentDescription = getString(R.string.toggle)
            addView(ring, FrameLayout.LayoutParams(px(36f), px(36f), Gravity.CENTER))
            setOnClickListener {
                if (query.isEmpty()) {
                    listing = !listing
                    reveal = listing
                }
                query = ""
                hideKeyboard()
                render()
            }
        }

        /** Dark while idle, the theme's colour while the list is open. */
        fun paintBar() {
            val open = listing && query.isEmpty()
            val light = luminance(theme.accent) > 0.6f
            val stroke = if (!open) theme.accent else if (light) Color.BLACK else Color.WHITE
            bar.background = rounded(if (open) theme.accent else theme.bar, px(31f))
            ring.background = rounded(Color.TRANSPARENT, px(18f)).apply { setStroke(px(6f), stroke) }
            menu.visibility = if (open) View.INVISIBLE else View.VISIBLE
        }

        fun refresh() {
            val searching = listing || query.isNotEmpty()
            val found = if (searching) visible().filter { it.search.contains(plain(query)) }
                .sortedBy { !it.search.startsWith(plain(query)) } else emptyList()
            // Best match (or A) at the bottom, next to the thumb.
            results.adapter = AppAdapter(found.asReversed(), u)
            results.visibility = if (searching) View.VISIBLE else View.GONE
            empty.visibility = if (searching && found.isEmpty() && apps.isNotEmpty()) View.VISIBLE else View.GONE
            favourites.visibility = if (searching) View.GONE else View.VISIBLE
            content.setBackgroundColor(Color.argb(if (searching) 40 else 0, 0, 0, 0))
            paintBar()
        }

        val input = EditText(this).apply {
            background = null
            setPadding(0, 0, 0, 0)
            setTextColor(theme.text)
            textSize = 17f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            contentDescription = getString(R.string.search)
            setText(query)
            setSelection(query.length)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    query = s.toString()
                    refresh()
                }
            })
            setOnEditorActionListener { _, _, _ ->
                val adapter = results.adapter
                if (query.isNotEmpty() && adapter != null && adapter.count > 0) open(adapter.getItem(adapter.count - 1) as App)
                true
            }
        }
        bar.addView(input, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(px(64f), 0, px(70f), 0) })
        bar.addView(menu, FrameLayout.LayoutParams(px(70f), MATCH, Gravity.LEFT))
        bar.addView(circle, FrameLayout.LayoutParams(px(70f), MATCH, Gravity.RIGHT))
        screen.addView(bar, LinearLayout.LayoutParams(MATCH, px(62f)).apply { setMargins(px(17f), 0, px(17f), px(17f)) })
        refresh()

        // the list grows out of the ring
        if (reveal) {
            reveal = false
            results.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    v.removeOnLayoutChangeListener(this)
                    v.post {
                        if (v.isAttachedToWindow) ViewAnimationUtils.createCircularReveal(v, v.width - px(52f), v.height, 0f,
                            hypot(v.width.toFloat(), v.height.toFloat())).setDuration(250).start()
                    }
                }
            })
        }
    }

    private fun luminance(c: Int) = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f

    private inner class AppAdapter(private val items: List<App>, private val u: Float) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val app = items[position]
            fun px(v: Float) = (v * u).toInt()
            return LinearLayout(this@MainActivity).apply {
                setGravity(Gravity.CENTER_VERTICAL)
                setPadding(px(34f), 0, px(17f), 0)
                layoutParams = AbsListView.LayoutParams(MATCH, px(101f))
                addView(ImageView(this@MainActivity).apply { setImageDrawable(app.icon) },
                    LinearLayout.LayoutParams(px(72f), px(72f)))
                addView(label(app.label, 16f, Color.rgb(225, 225, 225)).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, 23f * u)
                    setPadding(px(19f), 0, px(8f), 0)
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (app.key in prefs.locked) addView(label(getString(R.string.locked), 12f, prefs.theme.accent))
                setOnClickListener { open(app) }
                setOnLongClickListener { appMenu(app); true }
            }
        }
    }

    // ---- The bars of the desktop theme

    private fun dockScreen(content: FrameLayout) {
        root.onSwipeUp = { openList() }
        root.onSwipeDown = { notifications() }
        page = page.coerceIn(0, prefs.workspaces - 1)
        // the workspaces first, the bars over them
        val desk = GridScreen(this, prefs, apps, View(this), desk = true) { docks?.page = it }
        val room = FrameLayout.LayoutParams(MATCH, MATCH)
        content.addView(desk, room)
        grid = desk
        val view = DockView(this, prefs.theme, visible(), prefs.favourites, prefs.workspaces, page, { free ->
            room.setMargins(free[0], free[1], free[2], free[3])
            desk.layoutParams = room
        }) { desk.goTo(it) }
        if (!prefs.fullscreen) view.statusBar = resources.getIdentifier("status_bar_height", "dimen", "android")
            .let { if (it == 0) 0 else resources.getDimensionPixelSize(it) }
        docks = view
        content.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    internal fun openList() {
        listing = true
        reveal = false
        render()
    }

    /** "Show desktop" and the pager of the theme's bar: Android's recent apps, if we may press that button. */
    internal fun showRecents() {
        if (!Actions.connected()) return openList()
        try {
            Actions.press(this, "recents")
        } catch (e: IllegalStateException) {
            toast(R.string.cant_open)
        }
    }

    // ---- Grid mode

    private fun gridScreen(content: FrameLayout, wallpaper: View) {
        root.onSwipeUp = { listing = true; render(); focusSearch() }
        root.onSwipeDown = { notifications() }
        grid = GridScreen(this, prefs, apps, wallpaper)
        content.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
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

    internal fun open(app: App) {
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
        val file = data?.data
        if (requestCode == EXPORT || requestCode == IMPORT) {
            if (resultCode == RESULT_OK && file != null) backup(file, requestCode == EXPORT)
            return
        }
        if (requestCode != AUTH) return
        val then = afterAuth
        afterAuth = null
        if (resultCode == RESULT_OK) then?.invoke()
    }

    private fun backup(file: Uri, export: Boolean) {
        try {
            if (export) {
                contentResolver.openOutputStream(file, "wt")!!.use { it.write(Backup.export(this).toByteArray()) }
                toast(R.string.exported)
            } else {
                val text = contentResolver.openInputStream(file)!!.use { Backup.read(it) }
                Backup.restore(this, text)
                toast(R.string.imported)
                applyFullscreen()
                reload()
            }
        } catch (e: Exception) {
            // not ours, damaged, or the file cannot be used
            toast(R.string.backup_failed)
        }
    }

    /** Both ways need the phone's lock when there is something hidden or locked: a file must not get round it. */
    private fun pickBackup(export: Boolean) {
        fun pick() {
            val intent = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(if (export) "application/json" else "*/*")
                .putExtra(Intent.EXTRA_TITLE, "kyanite-launcher.json")
            try {
                startActivityForResult(intent, if (export) EXPORT else IMPORT)
            } catch (e: ActivityNotFoundException) {
                toast(R.string.cant_open)
            }
        }
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (keyguard.isDeviceSecure && (prefs.hidden.isNotEmpty() || prefs.locked.isNotEmpty())) authenticate { pick() }
        else pick()
    }

    /** Which workspace an app goes to. */
    private fun sendToWorkspace(app: App) {
        val docked = prefs.themeDock
        val store = if (docked) prefs.desk else prefs.grid
        val count = if (docked) prefs.workspaces
            else (store.mapNotNull { Item.load(it)?.page }.maxOrNull() ?: 0) + 2
        choose(getString(R.string.add_desk), (1..count).map { getString(R.string.workspace_n, it) }) { i ->
            val next = Desk.add(store, app.key, i)
            if (next == null) toast(R.string.workspace_full)
            else {
                if (docked) prefs.desk = next
                else {
                    prefs.grid = next
                    prefs.dock = prefs.dock - app.key
                }
                toast(R.string.added_desk)
                render()
            }
        }
    }

    internal fun appMenu(app: App, inFolder: Boolean = false, removeIcon: (() -> Unit)? = null, takeOut: () -> Unit = {}) {
        val favourite = app.key in prefs.favourites
        val locked = app.key in prefs.locked
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (inFolder) actions += R.string.take_out to takeOut
        if (removeIcon != null) actions += R.string.remove_desk to removeIcon
        else if (!inFolder && (prefs.themeDock || prefs.mode == Mode.GRID)) actions += R.string.add_desk to { sendToWorkspace(app) }
        if (prefs.themeDock || prefs.mode != Mode.GRID || listing) actions += (if (favourite) R.string.remove_fav else R.string.add_fav) to {
            when {
                favourite -> prefs.favourites = prefs.favourites - app.key
                byKey(prefs.favourites).size >= BAR_FAVOURITES -> toast(R.string.fav_full)
                else -> prefs.favourites = prefs.favourites + app.key
            }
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
        actions += R.string.uninstall to {
            fun ask() = startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")))
            if (locked) authenticate { ask() } else ask()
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
    internal fun settings() {
        val items = listOf(R.string.mode, R.string.theme, R.string.hidden, R.string.phone, R.string.set_default).map { getString(it) } +
            listOf(mark(prefs.fullscreen, R.string.fullscreen), mark(prefs.recovery, R.string.recovery),
                getString(R.string.setup_all), mark(prefs.advanced, R.string.advanced),
                getString(R.string.lock_screen), mark(prefs.themeDock, R.string.theme_dock),
                getString(R.string.workspaces, prefs.workspaces), getString(R.string.export), getString(R.string.import_),
                getString(R.string.updates_menu))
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
                10 -> {
                    prefs.themeDock = !prefs.themeDock
                    listing = false
                    query = ""
                    render()
                }
                11 -> choose(getString(R.string.workspaces, prefs.workspaces), (1..9).map { it.toString() }) { i ->
                    // icons of workspaces that go away move to the last one that stays
                    var desk = prefs.desk
                    desk.mapNotNull { Item.load(it) }.filter { it.page > i }.flatMap { it.keys }.forEach { key ->
                        desk = (i downTo 0).firstNotNullOfOrNull { Desk.add(desk, key, it) } ?: desk
                    }
                    prefs.desk = desk
                    prefs.workspaces = i + 1
                    page = 0
                    render()
                }
                12 -> pickBackup(true)
                13 -> pickBackup(false)
                14 -> Updater.menu(this)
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

    internal fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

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
