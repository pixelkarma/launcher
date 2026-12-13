package app.minimallauncher.demo

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.text.Editable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.RelativeSizeSpan
import android.widget.Button
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max

/** Minimal, offline-first home screen. All UI is native Android Views. */
class MainActivity : Activity() {
    private lateinit var backdrop: NativeBackdrop
    private lateinit var scroller: ScrollView
    private lateinit var page: LinearLayout
    private val prefs by lazy { getSharedPreferences("launcher", MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())
    private val updateExecutor = Executors.newSingleThreadExecutor()
    private val apps = mutableListOf<Launchable>()
    private val home = mutableListOf<HomeItem>()
    private val hidden = linkedSetOf<String>()
    private val homeRows = linkedMapOf<String, View>()
    private val drawerFilterTargets = mutableListOf<Pair<View, String>>()
    private val drawerActionRows = mutableMapOf<View, String>()
    private val typefaceCache = mutableMapOf<String, Typeface>()
    private val bundledFontFiles = mapOf(
        "VT323" to "vt323", "OCR-A" to "ocr-a", "Arimo" to "arimo", "Jost" to "jost", "Libre Franklin" to "libre-franklin",
        "Inter" to "inter", "EB Garamond" to "eb-garamond", "Libre Baskerville" to "libre-baskerville",
        "Tinos" to "tinos", "Bodoni Moda" to "bodoni-moda", "Cousine" to "cousine", "Roboto Slab" to "roboto-slab"
    )
    private var screen = Screen.HOME
    private var openFolder: String? = null
    private var activeMenu: String? = null
    private var settingsMenu: String? = null
    private var addMenu = false
    private var moveMode = false
    private var alignment = 0
    private var listSize = 1
    private var lineHeight = 1
    private var clockSize = 1
    private var clockType = 0
    private var use24Hour = true
    private var motion = 0
    private var listFont = "System"
    private var clockFont = "System"
    private var showSeconds = false
    private var showStatusBar = true
    private var keyboardOnDrawer = true
    private var drawerKeyboardPending = false
    private var drawerKeyboardActive = false
    private var drawerSearchQuery = ""
    private var drawerSearch: EditText? = null
    private var themeId = "dusk"
    private var swipeLeft = ""
    private var swipeRight = ""
    private var pressY = 0f
    private var pressX = 0f
    private var liveClockView: TextView? = null
    private var liveDateView: TextView? = null
    private var liveBatteryView: TextView? = null
    private var updateChecking = false
    private var updateDownloading = false
    private var updateAvailable: ReleaseInfo? = null

    private data class Launchable(val label: String, val packageName: String, val activity: String, val system: Boolean)
    private data class ReleaseInfo(val version: String, val apkName: String, val apkUrl: String, val checksumUrl: String)
    private data class DragPayload(var rootItemId: String? = null, var sourceFolderId: String? = null, var packageName: String? = null)
    private data class HomeItem(val id: String, var title: String, var packageName: String? = null, val children: MutableList<String> = mutableListOf()) {
        val folder: Boolean get() = packageName == null
    }
    private enum class Screen { HOME, DRAWER, SETTINGS }
    data class Theme(val id: String, val name: String, val colors: List<Int>, val solid: Boolean = false)

    private val themes by lazy {
        listOf(
            Theme("dusk", "Dusk", colors("#171923", "#40374b", "#795767")),
            Theme("ocean", "Ocean", colors("#101923", "#1c465a", "#24768a")),
            Theme("forest", "Forest", colors("#111916", "#293f32", "#45694e")),
            Theme("ember", "Ember", colors("#211414", "#522621", "#a14a39")),
            Theme("violet", "Violet", colors("#151329", "#38305c", "#694c85")),
            Theme("rose", "Rose", colors("#21151d", "#542b3e", "#99566f")),
            Theme("teal", "Teal", colors("#101b1c", "#1d4847", "#287a73")),
            Theme("sunset", "Sunset", colors("#211a17", "#5e3b2c", "#a86b45")),
            Theme("midnight", "Midnight", colors("#090d16", "#16243c", "#253b60")),
            Theme("muted-red", "Muted Red", colors("#9a5a5a"), true),
            Theme("muted-orange", "Muted Orange", colors("#a87952"), true),
            Theme("muted-yellow", "Muted Yellow", colors("#9e9259"), true),
            Theme("muted-green", "Muted Green", colors("#5d8069"), true),
            Theme("muted-blue", "Muted Blue", colors("#587b92"), true),
            Theme("muted-indigo", "Muted Indigo", colors("#62658c"), true),
            Theme("muted-violet", "Muted Violet", colors("#82668f"), true),
            Theme("grey", "Grey", colors("#75777c"), true),
            Theme("dark-grey", "Dark Grey", colors("#373a40"), true),
            Theme("black", "Black", colors("#090a0d"), true),
            Theme("bright-red", "Bright Red", colors("#f04452"), true),
            Theme("bright-orange", "Bright Orange", colors("#ff8a32"), true),
            Theme("bright-yellow", "Bright Yellow", colors("#ffd43b"), true),
            Theme("bright-green", "Bright Green", colors("#47c96b"), true),
            Theme("bright-blue", "Bright Blue", colors("#2f93f4"), true),
            Theme("bright-indigo", "Bright Indigo", colors("#5554d8"), true),
            Theme("bright-violet", "Bright Violet", colors("#a24ae8"), true)
        )
    }
    private val fontChoices = listOf("System", "System Mono", "VT323", "OCR-A", "Arimo", "Jost", "Libre Franklin", "Inter", "EB Garamond", "Libre Baskerville", "Tinos", "Bodoni Moda", "Cousine", "Roboto Slab")
    private val ticker = object : Runnable {
        override fun run() {
            if (screen == Screen.HOME) refreshClockText()
            ui.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        loadState()
        refreshApps()
        if (home.isEmpty()) seedHome()
        backdrop = NativeBackdrop(this)
        backdrop.setTheme(currentTheme(), motion)
        scroller = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            setPadding(dp(24), dp(54), dp(24), dp(44))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        scroller.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            if (screen == Screen.DRAWER && scrollY > dp(24)) hideDrawerKeyboard()
        }
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroller.addView(page)
        val frame = FrameLayout(this)
        frame.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        frame.addView(scroller, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
        render()
        handleInstallStatus(intent)
    }

    override fun onResume() {
        super.onResume()
        backdrop.setAnimationAllowed(window.decorView.hasWindowFocus())
        refreshApps()
        render()
        val pendingUpdate = prefs.getString("pending_update_install", null)
        if (pendingUpdate != null && (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls())) {
            prefs.edit().remove("pending_update_install").apply()
            installDownloadedUpdate(File(pendingUpdate))
        }
        ui.removeCallbacks(ticker)
        ui.post(ticker)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInstallStatus(intent)
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        backdrop.setAnimationAllowed(false)
        hideDrawerKeyboard()
        screen = Screen.HOME
        openFolder = null
        activeMenu = null
        settingsMenu = null
        addMenu = false
        moveMode = false
        drawerSearchQuery = ""
        super.onPause()
    }

    override fun onDestroy() {
        updateExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        backdrop.setAnimationAllowed(hasFocus && !isFinishing)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pressY = event.rawY
            pressX = event.rawX
        }
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val dy = event.rawY - pressY
            val dx = event.rawX - pressX
            when {
                screen == Screen.HOME && dy < -dp(60) -> {
                    screen = Screen.DRAWER; drawerKeyboardPending = keyboardOnDrawer; drawerFilterTargets.clear(); openFolder = null; activeMenu = null; render()
                }
                screen == Screen.DRAWER && scroller.scrollY == 0 && dy > dp(64) && kotlin.math.abs(dy) > kotlin.math.abs(dx) -> {
                    leaveDrawer(); screen = Screen.HOME; activeMenu = null; render()
                }
                screen == Screen.HOME && kotlin.math.abs(dx) > dp(80) && kotlin.math.abs(dx) > kotlin.math.abs(dy) &&
                    apps.any { it.packageName == (if (dx < 0) swipeLeft else swipeRight) } -> {
                    val pkg = if (dx < 0) swipeLeft else swipeRight
                    apps.firstOrNull { it.packageName == pkg }?.let(::launch)
                }
            }
        }
        return handled
    }

    override fun onBackPressed() {
        when {
            settingsMenu != null -> { settingsMenu = null; render() }
            activeMenu != null -> { activeMenu = null; render() }
            screen == Screen.SETTINGS -> { screen = Screen.HOME; render() }
            screen == Screen.DRAWER -> { leaveDrawer(); screen = Screen.HOME; render() }
            moveMode -> { moveMode = false; render() }
            openFolder != null -> { openFolder = null; render() }
            addMenu -> { addMenu = false; render() }
            else -> super.onBackPressed()
        }
    }

    private fun render() {
        page.removeAllViews()
        homeRows.clear()
        page.gravity = when (alignment) { 1 -> Gravity.CENTER_HORIZONTAL; 2 -> Gravity.END; else -> Gravity.START }
        when (screen) {
            Screen.HOME -> renderHome()
            Screen.DRAWER -> renderDrawer()
            Screen.SETTINGS -> renderSettings()
        }
        if (showStatusBar) window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    private fun renderHome() {
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = alignmentGravity(); setPadding(0, dp(16), 0, dp(24)) }
        val clockText = text("", clockTextSize(), alpha = 1f, font = clockFont).apply { isClickable = false; isFocusable = false; isSingleLine = true }
        val date = text("", 16f, alpha = .78f, font = clockFont).apply {
            setPadding(0, dp(8), 0, 0)
            typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(typeface, 500, false) else Typeface.create(typeface, Typeface.BOLD)
            maxLines = 2
            isSingleLine = false
            isClickable = false
            isFocusable = false
        }
        val batteryDate = text("", 16f, alpha = .78f, font = clockFont).apply {
            typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(typeface, 500, false) else Typeface.create(typeface, Typeface.BOLD)
            isSingleLine = true
            isClickable = false
            isFocusable = false
        }
        header.setOnLongClickListener {
            if (!moveMode) { screen = Screen.SETTINGS; activeMenu = null; settingsMenu = null; render() }
            true
        }
        liveClockView = clockText
        liveDateView = date
        liveBatteryView = if (clockType > 0) batteryDate else null
        if (clockType == 0) header.addView(clockText)
        else {
            val analogRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL or horizontalGravity()
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            val diameter = dp(clockTextSize().toInt() * 2)
            val face: View = if (clockType == 1) AnalogFace(this).apply { setColor(0xfff4f0f4.toInt()); setSeconds(showSeconds) }
            else ProgressFace(this).apply { setColor(0xfff4f0f4.toInt()); setSeconds(showSeconds) }
            face.layoutParams = LinearLayout.LayoutParams(diameter, diameter)
            val side = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, 0, 0)
                gravity = horizontalGravity()
            }
            analogRow.addView(face)
            analogRow.addView(side, LinearLayout.LayoutParams(0, -2, 1f))
            side.addView(date, LinearLayout.LayoutParams(-1, -2))
            side.addView(batteryDate, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            header.addView(analogRow)
        }
        if (clockType == 0) header.addView(date)
        page.addView(header, LinearLayout.LayoutParams(-1, -2))
        refreshClockText(clockText, date, if (clockType > 0) batteryDate else null)
        if (moveMode) {
            home.forEach { item ->
                addHomeItem(item, false)
                if (item.folder) item.children.forEach { pkg ->
                    apps.firstOrNull { it.packageName == pkg }?.let { child -> addFolderChildRow(item, child) }
                }
            }
        } else if (openFolder == null) {
            home.forEach { item -> addHomeItem(item, false) }
        } else {
            home.forEach { item ->
                val isOpenFolder = item.id == openFolder
                if (isOpenFolder) addHomeItem(item, false)
                else addHomeItem(item, false, forcedAlpha = .5f)
                if (isOpenFolder) {
                    item.children.forEach { pkg ->
                        apps.firstOrNull { it.packageName == pkg }?.let { child -> addFolderChildRow(item, child) }
                    }
                }
            }
        }
        if (activeMenu != null) { /* Menu rows are rendered inline from addHomeItem. */ }
        page.addView(View(this), LinearLayout.LayoutParams(1, dp(14)))
        val plus = text("+", max(20f, listTextSize()), alpha = if (activeMenu != null || openFolder != null || moveMode) .5f else 1f).apply { setPadding(0, dp(4), 0, dp(12)) }
        plus.setOnClickListener {
            if (moveMode) { moveMode = false; render(); return@setOnClickListener }
            if (activeMenu != null || openFolder != null) { closeTransient(); return@setOnClickListener }
            addMenu = !addMenu; render()
        }
        page.addView(plus)
        if (addMenu) {
            val actions = horizontalActions(listOf("App" to { chooseApp("Add app to home") { app -> home.add(HomeItem(newId(), app.label, app.packageName)); saveState(); addMenu = false; render() } }, "Folder" to { addFolder() }))
            addMenuWithTween(actions)
        }
        attachBackgroundClick()
    }

    private fun addHomeItem(item: HomeItem, child: Boolean, forcedAlpha: Float? = null) {
        val selected = activeMenu == item.id
        val dim = forcedAlpha ?: when { activeMenu != null && !selected -> .5f; openFolder != null && openFolder != item.id -> .5f; else -> 1f }
        val label = text(item.title, listTextSize(), font = listFont).apply {
            setPadding(dp(4), verticalRowPadding(), dp(4), verticalRowPadding())
            gravity = alignmentGravity()
            isSingleLine = true
            minHeight = dp(50)
            isClickable = false
            isFocusable = false
        }
        val payload = DragPayload(rootItemId = item.id)
        val row = createHomeHitArea(label) { shadow -> startItemDrag(shadow, payload) }
        row.alpha = dim
        row.setOnClickListener {
            if (moveMode) return@setOnClickListener
            if (activeMenu != null || addMenu) closeTransient()
            else if (!item.folder && openFolder != null) { openFolder = null; render() }
            else if (!item.folder) apps.firstOrNull { it.packageName == item.packageName }?.let(::launch)
            else { openFolder = if (openFolder == item.id) null else item.id; render() }
        }
        row.setOnLongClickListener {
            if (!moveMode && screen == Screen.HOME) { activeMenu = item.id; openFolder = null; addMenu = false; render() }
            true
        }
        homeRows["root:${item.id}"] = row
        page.addView(row, LinearLayout.LayoutParams(if (moveMode) -1 else -2, -2))
        if (selected) {
            val actions = if (item.folder) listOf(
                "Rename" to { renameItem(item) }, "Remove" to { confirmRemove(item) }, "Add" to { chooseApp("Add app to ${item.title}") { app -> if (item.children.none { it == app.packageName }) item.children.add(app.packageName); saveState(); activeMenu = item.id; render() } }
            ) else listOf(
                "Rename" to { renameItem(item) }, "Change app" to { chooseApp("Replace ${item.title}") { app -> item.packageName = app.packageName; item.title = app.label; saveState(); activeMenu = null; render() } }, "Remove" to { confirmRemove(item) }
            )
            addMenuWithTween(horizontalActions(actions, dim = 1f))
        }
    }

    private fun addFolderChildRow(folder: HomeItem, app: Launchable) {
        val id = "child:${app.packageName}"
        val selected = activeMenu == id
        val alpha = if (activeMenu != null && !selected) .5f else 1f
        val label = text(displayLabel(app), listTextSize(), font = listFont).apply {
            setPadding(if (alignment == 0) dp(20) else dp(4), verticalRowPadding(), if (alignment == 2) dp(20) else dp(4), verticalRowPadding())
            minHeight = dp(50)
            gravity = alignmentGravity()
            isClickable = false
            isFocusable = false
        }
        val payload = DragPayload(sourceFolderId = folder.id, packageName = app.packageName)
        val row = createHomeHitArea(label) { shadow -> startItemDrag(shadow, payload) }
        row.alpha = alpha
        row.setOnClickListener {
            if (moveMode) return@setOnClickListener
            if (activeMenu != null || addMenu) { activeMenu = null; render() }
            else if (alpha < 1f) { activeMenu = null; render() }
            else launch(app)
        }
        row.setOnLongClickListener { if (!moveMode) { activeMenu = id; addMenu = false; render() }; true }
        homeRows["child:${app.packageName}"] = row
        page.addView(row, LinearLayout.LayoutParams(if (moveMode) -1 else -2, -2))
        if (selected) {
            addMenuWithTween(horizontalActions(listOf(
                "Rename" to { renameApp(app) },
                "Change app" to { chooseApp("Replace ${displayLabel(app)}") { replacement ->
                    val index = folder.children.indexOf(app.packageName)
                    if (index >= 0) folder.children[index] = replacement.packageName
                    activeMenu = null; saveState(); render()
                } },
                "Remove" to { folder.children.remove(app.packageName); activeMenu = null; saveState(); render() }
            )))
        }
    }

    private fun createHomeHitArea(label: TextView, onHandleTouch: (View) -> Boolean): FrameLayout {
        val hitArea = FrameLayout(this).apply {
            minimumWidth = (resources.displayMetrics.widthPixels * .30f).toInt()
            minimumHeight = dp(50)
            isClickable = true
            isFocusable = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val handle = if (moveMode) DragHandleView(this).apply {
            contentDescription = "Drag to reorder"
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) onHandleTouch(hitArea) else true
            }
        } else null
        if (alignment == 2) {
            content.addView(label)
            handle?.let { content.addView(it, LinearLayout.LayoutParams(dp(32), dp(50))) }
        } else {
            handle?.let { content.addView(it, LinearLayout.LayoutParams(dp(32), dp(50))) }
            content.addView(label)
        }
        val contentGravity = when (alignment) {
            1 -> Gravity.CENTER
            2 -> Gravity.END or Gravity.CENTER_VERTICAL
            else -> Gravity.START or Gravity.CENTER_VERTICAL
        }
        hitArea.addView(content, FrameLayout.LayoutParams(-2, -1, contentGravity))
        return hitArea
    }

    private fun startItemDrag(shadow: View, payload: DragPayload): Boolean {
        val label = payload.rootItemId ?: payload.packageName.orEmpty()
        return shadow.startDragAndDrop(ClipData.newPlainText("launcher-item", label), View.DragShadowBuilder(shadow), payload, 0)
    }

    private fun dropOnHomeItem(payload: DragPayload, target: HomeItem, after: Boolean) {
        val rootItemId = payload.rootItemId
        if (rootItemId != null) {
            val moving = home.firstOrNull { it.id == rootItemId }
            if (target.folder && moving?.folder == false) {
                val packageName = moving.packageName ?: return
                if (target.children.contains(packageName)) return
                home.remove(moving)
                target.children.add(packageName)
                payload.rootItemId = null
                payload.sourceFolderId = target.id
                payload.packageName = packageName
                saveState()
                renderMoveOrder()
                return
            }
            moveRootItem(rootItemId, target.id, after)
            return
        }
        if (target.folder && payload.sourceFolderId != target.id) {
            val source = home.firstOrNull { it.id == payload.sourceFolderId } ?: return
            val packageName = payload.packageName ?: return
            if (!source.children.remove(packageName) || target.children.contains(packageName)) return
            target.children.add(packageName)
            payload.sourceFolderId = target.id
            saveState()
            renderMoveOrder()
            return
        }
        val targetIndex = home.indexOfFirst { it.id == target.id }
        if (targetIndex >= 0) dropFolderChildToRoot(payload, targetIndex + if (after) 1 else 0)
    }

    private fun dropOnFolderChild(payload: DragPayload, folder: HomeItem, target: Launchable, after: Boolean) {
        val rootItemId = payload.rootItemId
        if (rootItemId != null) {
            val moving = home.firstOrNull { it.id == rootItemId }
            if (moving?.folder == false) {
                val packageName = moving.packageName ?: return
                if (folder.children.contains(packageName)) return
                val insertion = folder.children.indexOf(target.packageName).let { it + if (after) 1 else 0 }
                home.remove(moving)
                folder.children.add(insertion.coerceIn(0, folder.children.size), packageName)
                payload.rootItemId = null
                payload.sourceFolderId = folder.id
                payload.packageName = packageName
                saveState()
                renderMoveOrder()
                return
            }
            moveRootItem(rootItemId, folder.id, after)
            return
        }
        val source = home.firstOrNull { it.id == payload.sourceFolderId } ?: return
        if (payload.packageName == target.packageName && source.id == folder.id) return
        val from = source.children.indexOf(payload.packageName)
        val targetIndex = folder.children.indexOf(target.packageName)
        if (from < 0 || targetIndex < 0) return
        val packageName = source.children.removeAt(from)
        var insertion = folder.children.indexOf(target.packageName)
        if (after) insertion++
        folder.children.add(insertion.coerceIn(0, folder.children.size), packageName)
        payload.sourceFolderId = folder.id
        saveState()
        renderMoveOrder()
    }

    private fun moveRootItem(sourceId: String, targetId: String, after: Boolean) {
        if (sourceId == targetId) return
        val sourceIndex = home.indexOfFirst { it.id == sourceId }
        val targetIndex = home.indexOfFirst { it.id == targetId }
        if (sourceIndex < 0 || targetIndex < 0) return
        if ((!after && sourceIndex == targetIndex - 1) || (after && sourceIndex == targetIndex + 1)) return
        val moving = home.removeAt(sourceIndex)
        var insertion = home.indexOfFirst { it.id == targetId }
        if (after) insertion++
        home.add(insertion.coerceIn(0, home.size), moving)
        saveState()
        renderMoveOrder()
    }

    private fun dropFolderChildToRoot(payload: DragPayload, insertion: Int) {
        val folder = home.firstOrNull { it.id == payload.sourceFolderId } ?: return
        val packageName = payload.packageName ?: return
        val app = apps.firstOrNull { it.packageName == packageName } ?: return
        if (!folder.children.remove(packageName)) return
        val moved = HomeItem(newId(), displayLabel(app), app.packageName)
        home.add(insertion.coerceIn(0, home.size), moved)
        payload.rootItemId = moved.id
        payload.sourceFolderId = null
        saveState()
        renderMoveOrder()
    }

    private fun dropAtHomeEnd(payload: DragPayload) {
        if (payload.rootItemId != null) {
            val item = home.firstOrNull { it.id == payload.rootItemId } ?: return
            if (home.lastOrNull()?.id == item.id) return
            home.remove(item)
            home.add(item)
            saveState()
            renderMoveOrder()
        } else {
            dropFolderChildToRoot(payload, home.size)
        }
    }

    private fun reorderHomeAtPageY(payload: DragPayload, y: Float) {
        val rows = homeRows.entries.sortedBy { it.value.top }
        if (rows.isEmpty()) return
        val first = rows.first()
        val last = rows.last()
        if (y < first.value.top) {
            movePayloadBefore(payload, first.key)
            return
        }
        if (y > last.value.bottom) {
            dropAtHomeEnd(payload)
            return
        }
        val target = rows.firstOrNull { y >= it.value.top && y <= it.value.bottom } ?: return
        val after = y >= target.value.top + target.value.height / 2f
        when {
            target.key.startsWith("root:") -> {
                val targetItem = home.firstOrNull { it.id == target.key.removePrefix("root:") } ?: return
                dropOnHomeItem(payload, targetItem, after)
            }
            target.key.startsWith("child:") -> {
                val targetApp = apps.firstOrNull { it.packageName == target.key.removePrefix("child:") } ?: return
                val folder = home.firstOrNull { it.children.contains(targetApp.packageName) } ?: return
                dropOnFolderChild(payload, folder, targetApp, after)
            }
        }
    }

    private fun movePayloadBefore(payload: DragPayload, rowKey: String) {
        if (rowKey.startsWith("root:")) {
            val target = home.firstOrNull { it.id == rowKey.removePrefix("root:") } ?: return
            dropOnHomeItem(payload, target, after = false)
        } else if (rowKey.startsWith("child:")) {
            val targetApp = apps.firstOrNull { it.packageName == rowKey.removePrefix("child:") } ?: return
            val folder = home.firstOrNull { it.children.contains(targetApp.packageName) } ?: return
            dropOnFolderChild(payload, folder, targetApp, after = false)
        }
    }

    private fun renderMoveOrder() {
        val oldTops = homeRows.mapValues { it.value.top }
        render()
        page.post {
            homeRows.forEach { (key, row) ->
                val oldTop = oldTops[key] ?: return@forEach
                val offset = oldTop - row.top
                if (offset != 0) {
                    row.translationY = offset.toFloat()
                    row.animate().translationY(0f).setDuration(170L).start()
                }
            }
        }
    }

    private fun addMenuWithTween(view: View) {
        view.alpha = 0f
        view.translationY = -dp(8).toFloat()
        page.addView(view)
        view.animate().alpha(1f).translationY(0f).setDuration(180L).start()
    }

    private fun renderDrawer() {
        drawerFilterTargets.clear()
        drawerActionRows.clear()
        val all = apps.filter { it.packageName !in hidden }
        val search = EditText(this).apply {
            setSingleLine(true)
            hint = "Search apps"
            setHintTextColor(0x99f5f2f5.toInt())
            setTextColor(0xfff5f2f5.toInt())
            textSize = listTextSize()
            typeface = typefaceFor(listFont)
            background = null
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(0, dp(10), 0, dp(14))
            setText(drawerSearchQuery)
        }
        drawerSearch = search
        page.addView(search)
        all.forEach { app ->
            val id = "drawer:${app.packageName}"
            val dim = when { activeMenu == id -> 1f; activeMenu != null -> .5f; else -> 1f }
            val row = text(displayLabel(app), listTextSize(), dim, font = listFont).apply { setPadding(0, verticalRowPadding(), 0, verticalRowPadding()); minHeight = dp(50) }
            drawerFilterTargets.add(row to displayLabel(app))
            row.setOnClickListener { if (activeMenu != null) { activeMenu = null; render() } else launch(app) }
            row.setOnLongClickListener { activeMenu = id; render(); true }
            page.addView(row)
            if (activeMenu == id) {
                val uninstallable = app.packageName != packageName && (apps.firstOrNull { it.packageName == app.packageName }?.system == false)
                val actionRow = horizontalActions(listOf(
                    "Info" to { openAppInfo(app) },
                    "Rename" to { renameApp(app) },
                    "Hide" to { hidden.add(app.packageName); saveState(); activeMenu = null; render() },
                    (if (uninstallable) "Uninstall" else "Uninstall") to { if (uninstallable) uninstallApp(app) else Toast.makeText(this, "This app is managed by the system", Toast.LENGTH_SHORT).show() }
                ), dim = 1f, disabledIndex = if (uninstallable) -1 else 3)
                drawerActionRows[actionRow] = id
                drawerFilterTargets.add(actionRow to displayLabel(app))
                addMenuWithTween(actionRow)
            }
        }
        if (hidden.isNotEmpty()) {
            val hiddenFolder = text(".hidden", listTextSize(), 1f, font = listFont).apply { setPadding(0, dp(18), 0, verticalRowPadding()); minHeight = dp(50) }
            drawerFilterTargets.add(hiddenFolder to ".hidden")
            hiddenFolder.setOnClickListener { activeMenu = if (activeMenu == "hidden:folder") null else "hidden:folder"; render() }
            page.addView(hiddenFolder)
            if (activeMenu == "hidden:folder" || activeMenu?.startsWith("hidden:") == true) hidden.forEach { pkg ->
                val app = apps.firstOrNull { it.packageName == pkg } ?: return@forEach
                val id = "hidden:$pkg"
                val row = text(displayLabel(app), listTextSize(), 1f, font = listFont).apply { setPadding(dp(10), verticalRowPadding(), 0, verticalRowPadding()); minHeight = dp(50) }
                drawerFilterTargets.add(row to app.label)
                row.setOnClickListener { if (activeMenu == id) { activeMenu = null; render() } else launch(app) }
                row.setOnLongClickListener { activeMenu = id; render(); true }
                page.addView(row)
                if (activeMenu == id) {
                    val actionRow = horizontalActions(listOf("Show" to { hidden.remove(pkg); saveState(); activeMenu = null; render() }, "Info" to { openAppInfo(app) }), dim = 1f)
                    drawerActionRows[actionRow] = id
                    drawerFilterTargets.add(actionRow to app.label)
                    addMenuWithTween(actionRow)
                }
            }
        }
        page.addView(View(this), LinearLayout.LayoutParams(1, dp(150)))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                drawerSearchQuery = s?.toString().orEmpty()
                if (activeMenu != null) activeMenu = null
                val query = drawerSearchQuery.trim()
                drawerFilterTargets.forEach { (view, label) ->
                    val menuId = drawerActionRows[view]
                    view.visibility = if (label.contains(query, ignoreCase = true) && (menuId == null || menuId == activeMenu)) View.VISIBLE else View.GONE
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        val initialQuery = drawerSearchQuery.trim()
        drawerFilterTargets.forEach { (view, label) ->
            val menuId = drawerActionRows[view]
            view.visibility = if (label.contains(initialQuery, ignoreCase = true) && (menuId == null || menuId == activeMenu)) View.VISIBLE else View.GONE
        }
        if (keyboardOnDrawer && (drawerKeyboardPending || drawerKeyboardActive)) {
            search.requestFocus()
            ui.postDelayed({
                if (screen == Screen.DRAWER && keyboardOnDrawer && (drawerKeyboardPending || drawerKeyboardActive)) {
                    (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
                    drawerKeyboardActive = true
                    drawerKeyboardPending = false
                }
            }, 180L)
        }
        attachBackgroundClick()
    }

    private fun renderSettings() {
        sectionLabel("General")
        setting("Align", listOf("Left", "Center", "Right")[alignment]) { alignment = (alignment + 1) % 3; saveState(); render() }
        settingToggle("Notifications bar", showStatusBar) { showStatusBar = it; saveState(); render() }
        settingToggle("Keyboard on app list", keyboardOnDrawer) {
            keyboardOnDrawer = it; saveState()
            if (!it) hideDrawerKeyboard()
        }
        setting("Swipe left", swipeTargetLabel(swipeLeft)) { chooseSwipeTarget(true) }
        setting("Swipe right", swipeTargetLabel(swipeRight)) { chooseSwipeTarget(false) }
        sectionLabel("Fonts")
        setting("List Font", listFont) { toggleSettingsMenu("listFont") }
        if (settingsMenu == "listFont") fontChoices.forEach { optionRow(it, it == listFont, it) { listFont = it; settingsMenu = null; saveState(); render() } }
        setting("List Size", listOf("Smaller", "Normal", "Larger")[listSize]) { listSize = (listSize + 1) % 3; saveState(); render() }
        setting("Line Height", listOf("Tight", "Normal", "Loose")[lineHeight]) { lineHeight = (lineHeight + 1) % 3; saveState(); render() }
        sectionLabel("Clock")
        setting("Clock Font", clockFont) { toggleSettingsMenu("clockFont") }
        if (settingsMenu == "clockFont") fontChoices.forEach { optionRow(it, it == clockFont, it) { clockFont = it; settingsMenu = null; saveState(); render() } }
        setting("Clock Size", listOf("Smaller", "Normal", "Larger")[clockSize]) { clockSize = (clockSize + 1) % 3; saveState(); render() }
        setting("Clock Type", listOf("Digital", "Analog", "Progress")[clockType]) { clockType = (clockType + 1) % 3; saveState(); render() }
        settingToggle("24-hour time", use24Hour) { use24Hour = it; saveState(); render() }
        settingToggle("Clock Seconds", showSeconds) { showSeconds = it; saveState(); render() }
        sectionLabel("Theme")
        setting("Theme", currentTheme().name) { toggleSettingsMenu("theme") }
        if (settingsMenu == "theme") {
            val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(3), 0, dp(8)) }
            themes.chunked(7).forEach { rowThemes ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START; setPadding(0, dp(4), 0, dp(4)) }
                rowThemes.forEach { theme ->
                    val swatch = View(this).apply {
                        background = (if (theme.solid) GradientDrawable().apply { setColor(theme.colors.first()) }
                        else GradientDrawable(GradientDrawable.Orientation.TL_BR, theme.colors.toIntArray())).apply {
                            cornerRadius = dp(3).toFloat()
                            if (themeId == theme.id) setStroke(dp(3), 0xfff6f3f5.toInt())
                        }
                        contentDescription = theme.name
                        setOnClickListener { themeId = theme.id; if (theme.solid) motion = 0; backdrop.setTheme(theme, motion); saveState(); render() }
                        setOnLongClickListener { Toast.makeText(this@MainActivity, theme.name, Toast.LENGTH_SHORT).show(); true }
                    }
                    row.addView(swatch, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(10) })
                }
                grid.addView(row)
            }
            addMenuWithTween(grid)
        }
        val motionEnabled = !currentTheme().solid
        setting("Background Motion", if (!motionEnabled) "None" else listOf("None", "Slow", "Fast")[motion]) {
            if (motionEnabled) { motion = (motion + 1) % 3; backdrop.setTheme(currentTheme(), motion); saveState(); render() }
        }.alpha = if (motionEnabled) 1f else .34f
        sectionLabel("Updates")
        val updateLabel = when {
            updateChecking -> "Checking for updates…"
            updateDownloading -> "Downloading update…"
            updateAvailable != null -> "Update to ${updateAvailable!!.version}"
            else -> "Check for updates"
        }
        settingButton(updateLabel) { onUpdateButtonTap() }
        val setLauncherLabel = when {
            isHomeRoleHeld() -> "Launcher selected"
            Build.VERSION.SDK_INT >= 29 -> "Set as launcher"
            else -> "Set launcher"
        }
        settingButton(setLauncherLabel) { requestHomeRole() }
        settingButton("Advanced") { }
        page.addView(View(this), LinearLayout.LayoutParams(1, dp(150)))
        attachBackgroundClick()
    }

    private fun setting(label: String, value: String, click: () -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(7), 0, dp(7)); minimumHeight = dp(48) }
        val key = text(label, settingsTextSize(), font = listFont).apply { isClickable = false; isFocusable = false }
        val v = text(value, settingsTextSize(), 1f, font = listFont).apply { gravity = Gravity.END; isClickable = false; isFocusable = false }
        row.addView(key, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(v, LinearLayout.LayoutParams(-2, -2))
        val activeSubmenuRow = when (settingsMenu) {
            "theme" -> label == "Theme"
            "listFont" -> label == "List Font"
            "clockFont" -> label == "Clock Font"
            else -> false
        }
        val allowedDuringSubmenu = label == "Clock Seconds"
        val enabled = settingsMenu == null || activeSubmenuRow || allowedDuringSubmenu
        row.alpha = if (enabled) 1f else .22f
        row.setOnClickListener { if (enabled) { if (settingsMenu != null && !activeSubmenuRow && !allowedDuringSubmenu) settingsMenu = null; click() } }
        page.addView(row); return row
    }

    private fun settingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(5)); minimumHeight = dp(48) }
        val enabled = settingsMenu == null || label == "Clock Seconds"
        row.alpha = if (enabled) 1f else .22f
        row.addView(text(label, settingsTextSize(), font = listFont).apply { isClickable = false; isFocusable = false }, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = Switch(this).apply { isChecked = checked; isEnabled = enabled; buttonTintList = null; setOnCheckedChangeListener { _, state -> if (enabled) onChange(state) } }
        row.addView(toggle); row.setOnClickListener { if (enabled) toggle.isChecked = !toggle.isChecked }; page.addView(row)
    }

    private fun optionRow(label: String, selected: Boolean, face: String = listFont, click: () -> Unit) {
        val row = text(if (selected) "$label  ✓" else label, settingsTextSize(), if (selected) 1f else .84f, font = face).apply { setPadding(dp(12), dp(9), 0, dp(9)); minHeight = dp(46) }
        row.setOnClickListener { click() }
        if (settingsMenu == "listFont" || settingsMenu == "clockFont") addMenuWithTween(row) else page.addView(row)
    }

    private fun sectionLabel(label: String) {
        val section = text(label.uppercase(Locale.getDefault()), max(13f, settingsTextSize() - 7f), .46f, font = listFont).apply {
            setPadding(0, dp(22), 0, dp(5))
            isClickable = false
            isFocusable = false
        }
        page.addView(section)
    }

    private fun settingButton(label: String, click: () -> Unit) {
        val enabled = settingsMenu == null
        val button = text(label, settingsTextSize(), if (enabled) 1f else .22f, font = listFont).apply { setPadding(0, dp(12), 0, dp(12)); gravity = alignmentGravity(); minHeight = dp(50) }
        button.setOnClickListener { if (enabled) click() }; page.addView(button)
    }

    private fun toggleSettingsMenu(which: String) { settingsMenu = if (settingsMenu == which) null else which; activeMenu = null; render() }

    private fun onUpdateButtonTap() {
        when {
            updateChecking || updateDownloading -> Unit
            updateAvailable != null -> downloadAndInstallUpdate(updateAvailable!!)
            else -> checkForUpdates()
        }
    }

    private fun checkForUpdates() {
        updateChecking = true
        updateAvailable = null
        render()
        updateExecutor.execute {
            try {
                val connection = (URL("https://api.github.com/repos/pixelkarma/launcher/releases/latest").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "MinimalLauncher")
                }
                val release = connection.inputStream.bufferedReader().use { reader ->
                    val json = JSONObject(reader.readText())
                    val tag = json.getString("tag_name").removePrefix("v")
                    val assets = json.getJSONArray("assets").let { array -> (0 until array.length()).map { array.getJSONObject(it) } }
                    val apkAsset = assets.firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                        ?: throw IllegalStateException("The latest release has no APK attached")
                    val checksumAsset = assets.firstOrNull { it.optString("name") == "SHA256SUMS.txt" }
                        ?: throw IllegalStateException("The release has no SHA-256 checksum file")
                    ReleaseInfo(
                        tag,
                        apkAsset.getString("name"),
                        apkAsset.getString("browser_download_url"),
                        checksumAsset.getString("browser_download_url")
                    )
                }.also { connection.disconnect() }
                val installed = packageManager.getPackageInfo(packageName, 0).versionName ?: "0.0.0"
                val newer = compareVersions(release.version, installed) > 0
                runOnUiThread {
                    updateChecking = false
                    updateAvailable = release.takeIf { newer }
                    Toast.makeText(
                        this,
                        if (newer) "Version ${release.version} is available" else "You're up to date",
                        Toast.LENGTH_SHORT
                    ).show()
                    render()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    updateChecking = false
                    Toast.makeText(this, "Update check failed: ${error.message ?: "network error"}", Toast.LENGTH_LONG).show()
                    render()
                }
            }
        }
    }

    private fun compareVersions(first: String, second: String): Int {
        val left = first.split('.').map { it.toIntOrNull() ?: 0 }
        val right = second.split('.').map { it.toIntOrNull() ?: 0 }
        for (index in 0 until max(left.size, right.size)) {
            val difference = (left.getOrElse(index) { 0 }).compareTo(right.getOrElse(index) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    private fun downloadAndInstallUpdate(release: ReleaseInfo) {
        updateDownloading = true
        render()
        updateExecutor.execute {
            try {
                val updateDir = File(cacheDir, "updates").apply { mkdirs() }
                val apk = File(updateDir, "MinimalLauncher-${release.version}.apk")
                val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "MinimalLauncher")
                }
                connection.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                connection.disconnect()
                if (apk.length() == 0L) throw IllegalStateException("The downloaded APK is empty")
                val checksumConnection = (URL(release.checksumUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "MinimalLauncher")
                }
                val checksumText = checksumConnection.inputStream.bufferedReader().use { it.readText() }
                checksumConnection.disconnect()
                val expectedHash = checksumText.lineSequence().mapNotNull { line ->
                    val fields = line.trim().split(Regex("\\s+"), limit = 2)
                    if (fields.size == 2 && fields[1].trimStart('*') == release.apkName) fields[0].lowercase(Locale.ROOT) else null
                }.firstOrNull() ?: throw IllegalStateException("No checksum found for the APK")
                val actualHash = MessageDigest.getInstance("SHA-256").digest(apk.readBytes())
                    .joinToString("") { byte -> "%02x".format(byte) }
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    apk.delete()
                    throw IllegalStateException("The APK checksum does not match")
                }
                runOnUiThread {
                    updateDownloading = false
                    render()
                    installDownloadedUpdate(apk)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    updateDownloading = false
                    Toast.makeText(this, "Update download failed: ${error.message ?: "network error"}", Toast.LENGTH_LONG).show()
                    render()
                }
            }
        }
    }

    private fun installDownloadedUpdate(apk: File) {
        if (!apk.isFile) {
            Toast.makeText(this, "Downloaded update is missing", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            prefs.edit().putString("pending_update_install", apk.absolutePath).apply()
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Allow installs from Minimal Launcher, then return here", Toast.LENGTH_LONG).show()
            return
        }
        updateExecutor.execute {
            try {
                val installer = packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(packageName)
                }
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    apk.inputStream().use { input ->
                        session.openWrite("base.apk", 0, apk.length()).use { output ->
                            input.copyTo(output)
                            session.fsync(output)
                        }
                    }
                    val statusIntent = Intent(this, MainActivity::class.java).apply {
                        action = "app.minimallauncher.demo.UPDATE_INSTALL_STATUS"
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val statusReceiver = PendingIntent.getActivity(this, sessionId, statusIntent, flags)
                    session.commit(statusReceiver.intentSender)
                }
            } catch (error: Exception) {
                runOnUiThread { Toast.makeText(this, "Could not start installer: ${error.message ?: "install error"}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun handleInstallStatus(intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
            confirmation?.let(::startActivity)
        }
    }

    private fun horizontalActions(items: List<Pair<String, () -> Unit>>, dim: Float = 1f, disabledIndex: Int = -1): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = horizontalGravity(); setPadding(dp(12), dp(2), 0, dp(8)) }
        items.forEachIndexed { index, pair ->
            val disabled = index == disabledIndex
            val action = text(pair.first, max(16f, listTextSize() - 1), if (disabled) .25f else dim, font = listFont).apply {
                setPadding(dp(4), dp(6), dp(12), dp(6)); if (disabled) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                setOnClickListener { if (!disabled) pair.second() }
            }
            row.addView(action, LinearLayout.LayoutParams(-2, -2))
        }
        return row
    }

    private fun attachBackgroundClick() {
        // Taps on unused space dismiss inline menus and collapse open folders.
        page.setOnDragListener { _, event ->
            if (screen != Screen.HOME || !moveMode) return@setOnDragListener false
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> event.localState is DragPayload
                android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                    (event.localState as? DragPayload)?.let { reorderHomeAtPageY(it, event.y) }
                    true
                }
                android.view.DragEvent.ACTION_DROP -> {
                    (event.localState as? DragPayload)?.let { payload ->
                        reorderHomeAtPageY(payload, event.y)
                        saveState()
                    }
                    true
                }
                android.view.DragEvent.ACTION_DRAG_ENDED -> true
                else -> true
            }
        }
        page.setOnLongClickListener {
            if (screen == Screen.HOME && !moveMode) {
                moveMode = true
                activeMenu = null
                openFolder = null
                addMenu = false
                render()
                true
            } else false
        }
        page.setOnClickListener {
            if (screen == Screen.HOME && moveMode) { moveMode = false; render() }
            else if (activeMenu != null || addMenu || openFolder != null || settingsMenu != null) closeTransient()
            else if (screen == Screen.SETTINGS) { screen = Screen.HOME; render() }
        }
    }

    private fun closeTransient() { activeMenu = null; addMenu = false; openFolder = null; settingsMenu = null; moveMode = false; render() }

    private fun hideDrawerKeyboard() {
        drawerSearch?.let { field ->
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        }
        drawerKeyboardActive = false
        drawerKeyboardPending = false
    }

    private fun leaveDrawer() {
        hideDrawerKeyboard()
        drawerSearch = null
        drawerSearchQuery = ""
        drawerFilterTargets.clear()
        drawerActionRows.clear()
        scroller.scrollTo(0, 0)
    }

    private fun addFolder() {
        val input = android.widget.EditText(this).apply { setText("Folder") }
        AlertDialog.Builder(this).setTitle("New folder").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Add") { _, _ ->
            home.add(HomeItem(newId(), input.text.toString().ifBlank { "Folder" })); addMenu = false; saveState(); render()
        }.show()
    }

    private fun renameItem(item: HomeItem) {
        val input = android.widget.EditText(this).apply { setText(item.title); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("Rename").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ -> item.title = input.text.toString().ifBlank { item.title }; activeMenu = null; saveState(); render() }.show()
    }

    private fun confirmRemove(item: HomeItem) {
        AlertDialog.Builder(this).setMessage("Remove ${item.title} from the home list?").setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ -> home.remove(item); openFolder = null; activeMenu = null; saveState(); render() }.show()
    }

    private fun renameApp(app: Launchable) {
        val input = android.widget.EditText(this).apply { setText(app.label); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("Rename").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
            prefs.edit().putString("rename:${app.packageName}", input.text.toString()).apply(); activeMenu = null; render()
        }.show()
    }

    private fun chooseApp(title: String, selected: (Launchable) -> Unit) {
        if (apps.isEmpty()) { Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle(title).setItems(apps.map(::displayLabel).toTypedArray()) { _, which -> selected(apps[which]) }.setNegativeButton("Cancel", null).show()
    }

    private fun launch(app: Launchable) {
        try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName(app.packageName, app.activity)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { Toast.makeText(this, "Could not open ${app.label}", Toast.LENGTH_SHORT).show() }
    }

    private fun openAppInfo(app: Launchable) {
        activeMenu = null
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))) } catch (_: Exception) { }
    }

    private fun uninstallApp(app: Launchable) {
        activeMenu = null
        try { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))) } catch (_: Exception) { Toast.makeText(this, "Uninstall is unavailable", Toast.LENGTH_SHORT).show() }
    }

    private fun swipeTargetLabel(packageName: String): String =
        apps.firstOrNull { it.packageName == packageName }?.let(::displayLabel) ?: "None"

    private fun chooseSwipeTarget(left: Boolean) {
        val labels = (listOf("None") + apps.map(::displayLabel)).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (left) "Swipe left" else "Swipe right")
            .setItems(labels) { _, which ->
                val packageName = if (which == 0) "" else apps[which - 1].packageName
                if (left) swipeLeft = packageName else swipeRight = packageName
                saveState()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun requestHomeRole() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val manager = getSystemService(Context.ROLE_SERVICE) as RoleManager
                if (manager.isRoleAvailable(RoleManager.ROLE_HOME)) startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), 42)
                else startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } else startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
            catch (_: Exception) { Toast.makeText(this, "Open Settings and choose Default apps → Home app", Toast.LENGTH_LONG).show() }
        }
    }

    private fun isHomeRoleHeld(): Boolean = if (Build.VERSION.SDK_INT >= 29) {
        (getSystemService(Context.ROLE_SERVICE) as RoleManager).isRoleHeld(RoleManager.ROLE_HOME)
    } else {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    private fun refreshApps() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolves = packageManager.queryIntentActivities(launcherIntent, 0)
        apps.clear()
        resolves.mapNotNull { info ->
            val ri = info.activityInfo ?: return@mapNotNull null
            if (ri.packageName == packageName) return@mapNotNull null
            val label = try { packageManager.getApplicationLabel(ri.applicationInfo).toString() } catch (_: Exception) { ri.loadLabel(packageManager).toString() }
            Launchable(label, ri.packageName, ri.name, ri.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase(Locale.ROOT) }.forEach { apps.add(it) }
    }

    private fun seedHome() {
        val wanted = listOf("Phone", "Messages", "Camera", "Music", "Settings")
        wanted.mapNotNull { name -> apps.firstOrNull { it.label.equals(name, true) } }.forEach { app -> home.add(HomeItem(newId(), displayLabel(app), app.packageName)) }
        if (home.size < 3) apps.take(5).filter { app -> home.none { it.packageName == app.packageName } }.forEach { home.add(HomeItem(newId(), displayLabel(it), it.packageName)) }
        val folderApps = listOf("Calendar", "Files", "Maps").mapNotNull { name -> apps.firstOrNull { it.label.contains(name, true) } }
        if (folderApps.isNotEmpty()) home.add(3.coerceAtMost(home.size), HomeItem(newId(), "Work", null, folderApps.map { it.packageName }.toMutableList()))
        saveState()
    }

    private fun loadState() {
        alignment = prefs.getInt("alignment", 0).coerceIn(0, 2)
        listSize = prefs.getInt("listSize", 1).coerceIn(0, 2); lineHeight = prefs.getInt("lineHeight", 1).coerceIn(0, 2)
        clockSize = prefs.getInt("clockSize", 1).coerceIn(0, 2); clockType = prefs.getInt("clockType", 0).coerceIn(0, 2)
        use24Hour = prefs.getBoolean("use24Hour", true)
        motion = prefs.getInt("motion", 0).coerceIn(0, 2); listFont = prefs.getString("listFont", "System") ?: "System"; clockFont = prefs.getString("clockFont", "System") ?: "System"
        showSeconds = prefs.getBoolean("seconds", false); showStatusBar = prefs.getBoolean("statusBar", true); keyboardOnDrawer = prefs.getBoolean("keyboardOnDrawer", true); themeId = prefs.getString("theme", "dusk") ?: "dusk"
        swipeLeft = prefs.getString("swipeLeft", "")?.takeIf { value -> value.isBlank() || apps.any { it.packageName == value } }.orEmpty()
        swipeRight = prefs.getString("swipeRight", "")?.takeIf { value -> value.isBlank() || apps.any { it.packageName == value } }.orEmpty()
        try {
            val array = JSONArray(prefs.getString("home", "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i); val children = mutableListOf<String>(); val childArray = o.optJSONArray("children") ?: JSONArray()
                for (j in 0 until childArray.length()) children.add(childArray.getString(j))
                home.add(HomeItem(o.getString("id"), o.getString("title"), o.optString("package").ifBlank { null }, children))
            }
            val hiddenJson = JSONArray(prefs.getString("hidden", "[]")); for (i in 0 until hiddenJson.length()) hidden.add(hiddenJson.getString(i))
        } catch (_: Exception) { home.clear(); hidden.clear() }
    }

    private fun saveState() {
        val array = JSONArray()
        home.forEach { item -> array.put(JSONObject().put("id", item.id).put("title", item.title).put("package", item.packageName ?: "").put("children", JSONArray(item.children))) }
        prefs.edit().putString("home", array.toString()).putString("hidden", JSONArray(hidden.toList()).toString())
            .putInt("alignment", alignment).putInt("listSize", listSize).putInt("lineHeight", lineHeight).putInt("clockSize", clockSize).putInt("clockType", clockType).putBoolean("use24Hour", use24Hour).putInt("motion", motion)
            .putString("listFont", listFont).putString("clockFont", clockFont).putBoolean("seconds", showSeconds).putBoolean("statusBar", showStatusBar).putBoolean("keyboardOnDrawer", keyboardOnDrawer).putString("theme", themeId).putString("swipeLeft", swipeLeft).putString("swipeRight", swipeRight).apply()
    }

    private fun refreshClockText(clockView: TextView? = liveClockView, dateView: TextView? = liveDateView, batteryView: TextView? = liveBatteryView) {
        val time = SimpleDateFormat(timePattern(), Locale.getDefault()).format(Date())
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100); if (level >= 0) "${level * 100 / scale}%" else ""
        }.orEmpty()
        val weekday = SimpleDateFormat("EEEE", Locale.getDefault()).format(Date())
        val monthDay = SimpleDateFormat("MMMM d", Locale.getDefault()).format(Date())
        val dateText = if (clockType > 0) "$weekday\n$monthDay" else {
            (listOf(weekday, monthDay) + listOfNotNull(battery.takeIf { it.isNotEmpty() })).joinToString(" · ")
        }
        val clockLabel: CharSequence = if (clockType == 0 && !use24Hour) {
            val markerStart = time.indexOfLast { it.isWhitespace() || it == '\u00a0' }.coerceAtLeast(0)
            SpannableString(time).apply { setSpan(RelativeSizeSpan(.45f), markerStart, time.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        } else time
        clockView?.text = clockLabel
        dateView?.text = dateText
        batteryView?.text = battery
    }

    private fun timePattern() = when {
        use24Hour && showSeconds -> "HH:mm:ss"
        use24Hour -> "HH:mm"
        showSeconds -> "h:mm:ss a"
        else -> "h:mm a"
    }

    private fun collectTextViews(view: View, out: MutableList<TextView>) { if (view is TextView) out.add(view); if (view is ViewGroup) for (i in 0 until view.childCount) collectTextViews(view.getChildAt(i), out) }
    private fun currentTheme() = themes.firstOrNull { it.id == themeId } ?: themes.first()
    private fun displayLabel(app: Launchable) = prefs.getString("rename:${app.packageName}", null) ?: app.label
    private fun text(value: String, size: Float, alpha: Float = 1f, bold: Boolean = false, font: String = "System") = TextView(this).apply {
        text = value; textSize = size; setTextColor(0xfff5f2f5.toInt()); this.alpha = alpha; includeFontPadding = false; gravity = alignmentGravity(); typeface = typefaceFor(font, bold); isClickable = true; isFocusable = true
    }
    private fun typefaceFor(name: String, bold: Boolean = false): Typeface {
        bundledFontFiles[name]?.let { fileName ->
            val font = try { typefaceCache.getOrPut(name) { Typeface.createFromAsset(assets, "fonts/$fileName.ttf") } } catch (_: Exception) { null }
            if (font != null) return Typeface.create(font, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val family = when (name) {
            "System Mono", "VT323", "OCR-A", "Cousine" -> Typeface.MONOSPACE
            "EB Garamond", "Libre Baskerville", "Tinos", "Bodoni Moda", "Roboto Slab" -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
        return Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun alignmentGravity() = when (alignment) { 1 -> Gravity.CENTER; 2 -> Gravity.END; else -> Gravity.START }
    private fun horizontalGravity() = when (alignment) { 1 -> Gravity.CENTER_HORIZONTAL; 2 -> Gravity.END; else -> Gravity.START }
    private fun listTextSize() = when (listSize) { 0 -> 21f; 2 -> 28f; else -> 24f }
    private fun settingsTextSize() = 21f
    private fun clockTextSize() = when (clockSize) { 0 -> 42f; 2 -> 74f; else -> 58f }
    private fun verticalRowPadding() = dp(when (lineHeight) { 0 -> 7; 2 -> 20; else -> 13 })
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun dp(value: Float) = (value * resources.displayMetrics.density).toInt()
    private fun newId() = "item-${System.nanoTime()}"
    private fun colors(vararg values: String) = values.map { android.graphics.Color.parseColor(it) }

}

private class NativeBackdrop(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var colors = intArrayOf(0xff171923.toInt(), 0xff40374b.toInt(), 0xff795767.toInt())
    private var solid = false
    private var speed = 0
    private var phase = 0f
    private var animationAllowed = false
    private val handler = Handler(Looper.getMainLooper())
    private val animator = object : Runnable {
        override fun run() {
            if (!animationAllowed || speed == 0) return
            phase += if (speed == 2) .035f else .009f
            invalidate()
            handler.postDelayed(this, 48L)
        }
    }
    fun setTheme(theme: MainActivity.Theme, motion: Int) {
        colors = theme.colors.toIntArray(); solid = theme.solid; speed = if (solid) 0 else motion
        updateAnimation(); invalidate()
    }
    fun setAnimationAllowed(allowed: Boolean) {
        animationAllowed = allowed
        updateAnimation()
    }
    private fun updateAnimation() {
        handler.removeCallbacks(animator)
        if (animationAllowed && speed > 0) handler.post(animator)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (solid) { canvas.drawColor(colors[0]); return }
        paint.shader = android.graphics.LinearGradient(0f, 0f, w, h, colors, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(w * (.22f + .22f * kotlin.math.sin(phase)), h * (.22f + .12f * kotlin.math.cos(phase)), w * .70f, colors[2], 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(w * (.84f - .2f * kotlin.math.cos(phase * .7f)), h * (.76f + .18f * kotlin.math.sin(phase * .8f)), w * .58f, colors[1], 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint); paint.shader = null
    }
}

private class AnalogFace(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var color = 0xffffffff.toInt()
    private var showSeconds = false
    fun setColor(value: Int) { color = value }
    fun setSeconds(value: Boolean) { showSeconds = value }
    override fun onDraw(canvas: Canvas) {
        val cX = width / 2f; val cY = height / 2f; val radius = minOf(cX, cY) * .9f
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = max(2f, resources.displayMetrics.density * 1.5f); canvas.drawCircle(cX, cY, radius, p)
        val cal = java.util.Calendar.getInstance(); val minute = cal.get(java.util.Calendar.MINUTE); val hour = cal.get(java.util.Calendar.HOUR) + minute / 60f; val second = cal.get(java.util.Calendar.SECOND)
        hand(canvas, cX, cY, radius * .48f, hour / 12f * 360f - 90f, p.strokeWidth * 2.3f, color)
        hand(canvas, cX, cY, radius * .72f, minute / 60f * 360f - 90f, p.strokeWidth * 1.5f, color)
        if (showSeconds) hand(canvas, cX, cY, radius * .80f, second / 60f * 360f - 90f, max(1f, p.strokeWidth * .45f), 0xffe04b53.toInt())
        p.style = Paint.Style.FILL; p.color = color; canvas.drawCircle(cX, cY, p.strokeWidth * 1.3f, p)
        postInvalidateDelayed(if (showSeconds) 1000L else 60_000L)
    }
    private fun hand(c: Canvas, x: Float, y: Float, length: Float, angle: Float, stroke: Float, color: Int) {
        val rad = Math.toRadians(angle.toDouble()); p.color = color; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND
        c.drawLine(x, y, x + kotlin.math.cos(rad).toFloat() * length, y + kotlin.math.sin(rad).toFloat() * length, p)
    }
}

private class ProgressFace(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var color = 0xffffffff.toInt()
    private var showSeconds = false

    fun setColor(value: Int) { color = value }
    fun setSeconds(value: Boolean) { showSeconds = value }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val centerY = height / 2f
        val radius = minOf(centerX, centerY) * .88f
        val bounds = android.graphics.RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(42, Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(centerX, centerY, radius, paint)

        val now = java.util.Calendar.getInstance()
        val hour = now.get(java.util.Calendar.HOUR_OF_DAY)
        val minute = now.get(java.util.Calendar.MINUTE)
        val second = if (showSeconds) now.get(java.util.Calendar.SECOND) else 0
        val elapsedSeconds = hour * 3600 + minute * 60 + second
        val progress = elapsedSeconds / 86_400f
        paint.color = color
        canvas.drawArc(bounds, -90f, progress * 360f, true, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(2f, resources.displayMetrics.density * 1.5f)
        paint.color = color
        canvas.drawCircle(centerX, centerY, radius, paint)
        postInvalidateDelayed(if (showSeconds) 1000L else 60_000L)
    }
}

private class DragHandleView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xfff5f2f5.toInt()
        strokeWidth = 2f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val centerY = height / 2f
        val half = 7f * resources.displayMetrics.density
        val gap = 5f * resources.displayMetrics.density
        for (row in -1..1) {
            val y = centerY + row * gap
            canvas.drawLine(centerX - half, y, centerX + half, y, paint)
        }
    }
}
