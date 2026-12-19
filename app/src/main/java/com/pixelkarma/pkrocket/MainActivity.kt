package com.pixelkarma.pkrocket

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.text.Editable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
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
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/** Minimal, offline-first home screen. All UI is native Android Views. */
class MainActivity : Activity() {
    private lateinit var backdrop: NativeBackdrop
    private lateinit var scroller: ScrollView
    private lateinit var page: LinearLayout
    private lateinit var doneButton: Button
    private lateinit var addMenuRow: LinearLayout
    private var bottomInset = 0
    private var glowAnimator: ValueAnimator? = null
    private val prefs by lazy { getSharedPreferences("launcher", MODE_PRIVATE) }
    private val recoveryPrefs by lazy { getSharedPreferences("launcher_recovery", MODE_PRIVATE) }

    private fun editSettings(change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().also(change).apply()
        recoveryPrefs.edit().also(change).apply()
    }

    private val installedVersion by lazy { packageManager.getPackageInfo(packageName, 0).versionName ?: "0.0.0" }
    private val ui = Handler(Looper.getMainLooper())
    private val updateExecutor = Executors.newSingleThreadExecutor()
    private val apps = mutableListOf<Launchable>()
    private val home = mutableListOf<HomeItem>()
    private val hidden = linkedSetOf<String>()
    private val badgeLabels = mutableMapOf<String, MutableList<Pair<TextView, CharSequence>>>()
    private var badgedPackages = emptySet<String>()
    private var requestingBadgeAccess = false
    private val notificationDotsEnabled get() = prefs.getBoolean("notification_dots", false)
    private val drawerFilterTargets = mutableListOf<Pair<View, List<String>>>()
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
    private var alignment = 0
    private var drawerAlignment = 0
    private var drawerSwipeFromLeft = false
    private var drawerFont = "System"
    private var drawerSize = 1
    private var listSize = 1
    private var lineHeight = 1
    private var clockSize = 1
    private var clockType = DEFAULT_CLOCK_TYPE
    private var use24Hour = true
    private var motion = 0
    private var listFont = "System"
    private var clockFont = "System"
    private var showSeconds = false
    private var showStatusBar = false
    private var keyboardOnDrawer = true
    private var drawerKeyboardPending = false
    private var drawerKeyboardActive = false
    private var drawerSearchQuery = ""
    private var drawerSearch: EditText? = null
    private var themeId = "dusk"
    private var reordering = false
    private val reorderRows = mutableListOf<ReorderRow>()
    private val pageLocation = IntArray(2)
    private val scrollLocation = IntArray(2)
    private var dragCandidate: ReorderRow? = null
    private var drag: HomeDrag? = null
    private val dropLine = GradientDrawable().apply { setColor(Color.WHITE); alpha = 150 }
    private val scrollDrag = object : Runnable {
        override fun run() {
            val current = drag ?: return
            scroller.getLocationOnScreen(scrollLocation)
            val y = current.pointerY - scrollLocation[1]
            val step = when {
                y < dp(72) -> -dp(8)
                y > scroller.height - dp(72) -> dp(8)
                else -> return
            }
            val previous = scroller.scrollY
            scroller.scrollBy(0, step)
            updateDrag(current)
            if (scroller.scrollY != previous) ui.postDelayed(this, 16)
        }
    }
    private var pressY = 0f
    private var pressX = 0f
    private var pressedInDrawerSwipeArea = false
    private var liveClockView: TextView? = null
    private var liveDateView: TextView? = null
    private var liveBatteryView: TextView? = null
    private var updateChecking = false
    private var updateDownloading = false
    private var updateInstalling = false
    private var activityResumed = false
    private var returningFromInstallSettings = false
    private val pendingUpdateVersion get() = prefs.getString(DOWNLOADED_UPDATE_VERSION, null)

    private var updateAvailable: ReleaseInfo? = null

    private companion object {
        const val DEFAULT_CLOCK_TYPE = 2
        const val RELEASES_URL = "https://github.com/pixelkarma/pkrocket/releases"
        const val UPDATE_INSTALL_REQUEST = 43
        val DRAWER_SEARCH_SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
    }

    private enum class HapticSetting(val label: String, val key: String) {
        MENU("Menu slide down", "haptic_menu"),
        APP_LIST("App List in and out", "haptic_app_list"),
        LONG_PRESS("Long-press indicator", "haptic_long_press"),
        BUTTONS("Button haptics", "haptic_buttons")
    }

    private data class HapticState(val drawerOpen: Boolean, val menu: String?, val editTarget: String?)

    private data class Launchable(val label: String, val packageName: String, val activity: String, val system: Boolean)
    private data class ReleaseInfo(val version: String, val apkName: String, val apkUrl: String, val sha256: String)
    private data class HomeItem(
        val id: String,
        var title: String,
        var packageName: String? = null,
        val children: MutableList<String> = mutableListOf(),
        val childTitles: MutableMap<String, String> = mutableMapOf()
    ) {
        val folder: Boolean get() = packageName == null
    }
    private data class ReorderRow(val item: HomeItem, val childIndex: Int?, val view: View, val label: TextView)
    private data class DropPosition(val folder: HomeItem?, val index: Int, val lineY: Int, val highlight: TextView? = null)
    private data class HomeDrag(
        val source: ReorderRow,
        val touchOffset: Float,
        var pointerY: Float,
        var destination: DropPosition? = null
    )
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
        // Recover before seedHome can write defaults. Populate the backup on first upgrade.
        prefs.restoreMissingFrom(recoveryPrefs)
        recoveryPrefs.restoreMissingFrom(prefs)
        loadState()
        refreshApps()
        if (!prefs.contains("home")) seedHome()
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
        doneButton = pillButton("Done").apply {
            minWidth = dp(96)
            visibility = View.GONE
            setOnLauncherClick { finishReordering() }
        }
        frame.addView(doneButton, FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        frame.setOnApplyWindowInsetsListener { _, insets ->
            bottomInset = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            updateReorderControls()
            insets
        }
        setContentView(frame)
        updateInstalling = savedInstanceState?.getBoolean("updateInstalling") == true
        if (updateInstalling || returningFromInstallSettings) screen = Screen.SETTINGS
        render()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        requestingBadgeAccess = false
        NotificationDotsService.onBadgesChanged = ::refreshNotificationDots
        refreshNotificationDots()
        backdrop.setAnimationAllowed(window.decorView.hasWindowFocus())
        refreshApps()
        render()
        ui.removeCallbacks(ticker)
        ui.post(ticker)
    }

    override fun onPause() {
        activityResumed = false
        NotificationDotsService.onBadgesChanged = null
        ui.removeCallbacks(ticker)
        backdrop.setAnimationAllowed(false)
        hideDrawerKeyboard()
        reordering = false
        clearReorderViews()
        if (!requestingBadgeAccess && !updateDownloading && !updateInstalling && !returningFromInstallSettings) {
            screen = Screen.HOME
        }
        openFolder = null
        activeMenu = null
        settingsMenu = null
        addMenu = false
        drawerSearchQuery = ""
        super.onPause()
    }

    override fun onDestroy() {
        updateExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("updateInstalling", updateInstalling)
        outState.putBoolean("returningFromInstallSettings", returningFromInstallSettings)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != UPDATE_INSTALL_REQUEST) return
        updateInstalling = false
        if (resultCode == RESULT_OK) {
            updateAvailable = null
            UpdateApkProvider.file(this).delete()
        } else if (resultCode != RESULT_CANCELED) {
            Toast.makeText(this, "Android could not install the update", Toast.LENGTH_LONG).show()
        }
        render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        backdrop.setAnimationAllowed(hasFocus && !isFinishing)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pressY = event.rawY
            pressX = event.rawX
            val decor = window.decorView
            var sideGestureInset = 0
            var bottomGestureInset = 0
            if (Build.VERSION.SDK_INT >= 29) {
                @Suppress("DEPRECATION")
                val gestures = decor.rootWindowInsets?.systemGestureInsets
                sideGestureInset = if (drawerSwipeFromLeft) gestures?.left ?: 0 else gestures?.right ?: 0
                bottomGestureInset = gestures?.bottom ?: 0
            }
            // Give the app a wide start area immediately inside Android's Back gesture.
            val distanceFromEdge = if (drawerSwipeFromLeft) event.x else decor.width - event.x
            pressedInDrawerSwipeArea = distanceFromEdge >= sideGestureInset &&
                distanceFromEdge <= sideGestureInset + dp(112) &&
                event.y < decor.height - bottomGestureInset
        }
        if (screen == Screen.HOME && reordering) {
            return dispatchReorderTouch(event)
        }
        if (screen == Screen.HOME && event.actionMasked == MotionEvent.ACTION_UP) {
            val dy = event.rawY - pressY
            val dx = event.rawX - pressX
            if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                val swipedIntoDrawer = if (drawerSwipeFromLeft) dx > dp(64) else dx < -dp(64)
                if (swipedIntoDrawer && pressedInDrawerSwipeArea) {
                    cancelChildTouch(event)
                    playGestureHaptic(HapticSetting.APP_LIST, opening = true)
                    screen = Screen.DRAWER
                    drawerKeyboardPending = keyboardOnDrawer
                    openFolder = null
                    activeMenu = null
                    addMenu = false
                    scroller.scrollTo(0, 0)
                    render()
                    return true
                }
            }
            val slop = ViewConfiguration.get(this).scaledTouchSlop
            if (addMenu && kotlin.math.abs(dx) <= slop && kotlin.math.abs(dy) <= slop) {
                addMenuRow.getLocationOnScreen(pageLocation)
                val x = event.rawX - pageLocation[0]
                val y = event.rawY - pageLocation[1]
                if (x < 0 || x >= addMenuRow.width || y < 0 || y >= addMenuRow.height) {
                    cancelChildTouch(event)
                    hapticInteraction(tap = false) { closeTransient() }
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun cancelChildTouch(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    override fun onBackPressed() = hapticInteraction(tap = false) {
        when {
            reordering -> finishReordering()
            settingsMenu != null -> { settingsMenu = null; render() }
            activeMenu != null -> { activeMenu = null; render() }
            screen == Screen.SETTINGS -> { screen = Screen.HOME; render() }
            screen == Screen.DRAWER -> { leaveDrawer(); screen = Screen.HOME; render() }
            openFolder != null -> { openFolder = null; render() }
            addMenu -> { addMenu = false; render() }
            else -> super.onBackPressed()
        }
    }

    private fun render() {
        clearReorderViews()
        badgeLabels.clear()
        page.removeAllViews()
        page.gravity = when (screen) {
            Screen.HOME -> horizontalGravity()
            Screen.DRAWER -> drawerGravity()
            Screen.SETTINGS -> Gravity.LEFT
        }
        when (screen) {
            Screen.HOME -> renderHome()
            Screen.DRAWER -> renderDrawer()
            Screen.SETTINGS -> renderSettings()
        }
        updateReorderControls()
        if (reordering) startReorderGlow()
        if (showStatusBar) window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    private fun renderHome() {
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = alignmentGravity(); setPadding(0, dp(16), 0, dp(24)) }
        val isProgress = clockType == 2
        val dateSize = 16f
        val clockText = text("", if (isProgress) dateSize + 1f else clockTextSize(), font = clockFont).apply {
            isClickable = false
            isFocusable = false
            isSingleLine = true
            if (isProgress) {
                setTextColor(Color.WHITE)
                typeface = Typeface.create(typeface, Typeface.BOLD)
            }
        }
        val date = text("", dateSize, alpha = .78f, font = clockFont).apply {
            setPadding(0, dp(if (isProgress) 2 else 8), 0, 0)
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
        header.setOnLauncherLongClick {
            if (!reordering) { screen = Screen.SETTINGS; activeMenu = null; settingsMenu = null; addMenu = false; render() }
            true
        }
        liveClockView = clockText.takeIf { clockType != 1 }
        liveDateView = date
        liveBatteryView = if (clockType > 0) batteryDate else null
        if (clockType == 0) header.addView(clockText)
        else {
            val clockOnRight = alignment == 2
            val detailGravity = if (clockOnRight) Gravity.RIGHT else Gravity.LEFT
            val clockRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // Measure the face first so the details fit the remaining space in either order.
                layoutDirection = if (clockOnRight) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            }
            val diameter = dp(clockTextSize().toInt() * 2)
            val face: View = if (clockType == 1) AnalogFace(this).apply { setColor(0xfff4f0f4.toInt()); setSeconds(showSeconds) }
            else ProgressFace(this).apply { setColor(0xfff4f0f4.toInt()); setSeconds(showSeconds) }
            val side = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = detailGravity
                val gap = dp(14)
                setPadding(if (clockOnRight) 0 else gap, 0, if (clockOnRight) gap else 0, 0)
            }
            clockRow.addView(face, LinearLayout.LayoutParams(diameter, diameter))
            clockRow.addView(side, LinearLayout.LayoutParams(-2, -2))
            clockText.gravity = detailGravity
            date.gravity = detailGravity
            batteryDate.gravity = detailGravity
            if (isProgress) side.addView(clockText, LinearLayout.LayoutParams(-2, -2))
            side.addView(date, LinearLayout.LayoutParams(-2, -2))
            side.addView(batteryDate, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            header.addView(clockRow, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = when (alignment) {
                    1 -> Gravity.CENTER_HORIZONTAL
                    2 -> Gravity.RIGHT
                    else -> Gravity.LEFT
                }
            })
        }
        if (clockType == 0) header.addView(date)
        page.addView(header, LinearLayout.LayoutParams(-1, -2))
        refreshClockText()
        home.forEach { item ->
            addHomeItem(item)
            if (item.id == openFolder) {
                item.children.forEachIndexed { index, pkg ->
                    apps.firstOrNull { it.packageName == pkg }?.let { child -> addFolderChildRow(item, child, index) }
                }
            }
        }
        page.addView(View(this), LinearLayout.LayoutParams(1, dp(14)))
        if (reordering) {
            attachBackgroundClick()
            return
        }
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = if (alignment == 2) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        addMenuRow = addRow
        val toggle = text(if (addMenu) "×" else "●", max(24f, listTextSize()),
            alpha = if (activeMenu != null || openFolder != null) .5f else 1f).apply {
            minWidth = dp(48)
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL or if (alignment == 2) Gravity.RIGHT else Gravity.LEFT
            contentDescription = if (addMenu) "Close add menu" else "Open add menu"
            setOnLauncherClick {
                if (activeMenu != null || openFolder != null) closeTransient()
                else {
                    addMenu = !addMenu
                    render()
                }
            }
        }
        addRow.addView(toggle)
        if (addMenu) {
            val actions = listOf(
                "App" to {
                    chooseApp("Add app to home") { app ->
                        home.add(HomeItem(newId(), app.label, app.packageName))
                        saveState()
                        addMenu = false
                        render()
                    }
                },
                "Folder" to { addFolder() },
                "Arrange" to { startReordering() }
            )
            val gap = dp(16)
            val buttons = actions.map { (title, action) ->
                text(title, listTextSize(), font = listFont).apply {
                    minHeight = dp(48)
                    gravity = Gravity.CENTER_VERTICAL
                    isSingleLine = true
                    setOnLauncherClick { action() }
                }
            }
            val available = page.width - dp(48) - gap * (buttons.size - 1)
            val textWidth = buttons.sumOf { it.paint.measureText(it.text.toString()).toDouble() }
            val scale = if (available > 0 && available < textWidth) (available / textWidth).toFloat() else 1f
            buttons.forEachIndexed { index, button ->
                if (scale < 1f) button.setTextSize(TypedValue.COMPLEX_UNIT_PX, button.textSize * scale)
                addRow.addView(button, LinearLayout.LayoutParams(-2, -2).apply {
                    if (index > 0) marginStart = gap
                })
            }
        }
        page.addView(addRow, LinearLayout.LayoutParams(-2, -2).apply {
            if (alignment == 2) gravity = Gravity.RIGHT
        })
        attachBackgroundClick()
    }

    private fun addHomeItem(item: HomeItem) {
        val selected = activeMenu == item.id
        val dim = when { reordering -> 1f; activeMenu != null && !selected -> .5f; openFolder != null && openFolder != item.id -> .5f; else -> 1f }
        val emptyFolder = item.folder && item.children.isEmpty()
        val title = if (item.folder) folderLabel(item.title, emptyFolder) else item.title
        val label = text(title, listTextSize(), font = listFont).apply {
            setPadding(dp(4), verticalRowPadding(), dp(4), verticalRowPadding())
            gravity = alignmentGravity()
            isSingleLine = true
            if (item.folder) ellipsize = if (emptyFolder) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
            minHeight = dp(50)
            isClickable = false
            isFocusable = false
        }
        item.packageName?.let { bindBadgeLabel(it, label, title) }
        val row = createHomeHitArea(label)
        row.alpha = dim
        row.setOnLauncherClick {
            if (reordering) {
                if (item.folder) toggleFolder(item)
            } else if (activeMenu != null || addMenu) closeTransient()
            else if (!item.folder && openFolder != null) { openFolder = null; render() }
            else if (!item.folder) apps.firstOrNull { it.packageName == item.packageName }?.let(::launch)
            else toggleFolder(item)
        }
        row.setOnLauncherLongClick {
            if (screen == Screen.HOME && !reordering) { activeMenu = item.id; openFolder = null; addMenu = false; render() }
            true
        }
        addHomeRow(row, label, item)
        if (selected) {
            val actions = if (item.folder) listOf(
                "Rename" to { renameItem(item) }, "Remove" to { confirmRemove(item) }, "Add" to { chooseApp("Add app to ${item.title}") { app -> if (item.children.none { it == app.packageName }) item.children.add(app.packageName); saveState(); activeMenu = item.id; render() } }
            ) else listOf(
                "Rename" to { renameItem(item) }, "Change app" to { chooseApp("Replace ${item.title}") { app -> item.packageName = app.packageName; item.title = app.label; saveState(); activeMenu = null; render() } }, "Remove" to { confirmRemove(item) }
            )
            addMenuWithTween(editActionButtons(actions))
        }
    }

    private fun addFolderChildRow(folder: HomeItem, app: Launchable, index: Int) {
        val id = "child:${folder.id}:$index"
        val selected = activeMenu == id
        val alpha = if (activeMenu != null && !selected) .5f else 1f
        val title = folder.childTitles[app.packageName] ?: displayLabel(app)
        val label = text(title, listTextSize(), font = listFont).apply {
            val left = when (alignment) { 0 -> dp(20); 1 -> dp(36); else -> dp(4) }
            val right = if (alignment == 2) dp(20) else dp(4)
            setPadding(left, verticalRowPadding(), right, verticalRowPadding())
            minHeight = dp(50)
            gravity = alignmentGravity()
            isClickable = false
            isFocusable = false
        }
        bindBadgeLabel(app.packageName, label, title)
        val row = createHomeHitArea(label)
        row.alpha = alpha
        row.setOnLauncherClick {
            if (reordering) return@setOnLauncherClick
            if (activeMenu != null || addMenu) { activeMenu = null; render() }
            else if (alpha < 1f) { activeMenu = null; render() }
            else launch(app)
        }
        row.setOnLauncherLongClick { if (!reordering) { activeMenu = id; addMenu = false; render() }; true }
        addHomeRow(row, label, folder, index)
        if (selected) {
            addMenuWithTween(editActionButtons(listOf(
                "Rename" to { renameApp(app, folder) },
                "Change app" to { chooseApp("Replace ${displayLabel(app)}") { replacement ->
                    folder.children[index] = replacement.packageName
                    if (app.packageName !in folder.children) folder.childTitles.remove(app.packageName)
                    activeMenu = null; saveState(); render()
                } },
                "Remove" to {
                    folder.children.removeAt(index)
                    if (app.packageName !in folder.children) folder.childTitles.remove(app.packageName)
                    activeMenu = null; saveState(); render()
                }
            )))
        }
    }

    private fun toggleFolder(item: HomeItem) {
        openFolder = if (openFolder == item.id) null else item.id
        render()
    }

    private fun startReordering() {
        reordering = true
        activeMenu = null
        addMenu = false
        render()
    }

    private fun finishReordering() {
        reordering = false
        render()
    }

    private fun addHomeRow(view: View, label: TextView, item: HomeItem, childIndex: Int? = null) {
        page.addView(view, LinearLayout.LayoutParams(-2, -2))
        if (reordering) {
            reorderRows.add(ReorderRow(item, childIndex, view, label))
        }
    }

    private fun updateReorderControls() {
        val visible = screen == Screen.HOME && reordering
        doneButton.visibility = if (visible) View.VISIBLE else View.GONE
        val margin = bottomInset + dp(16)
        val params = doneButton.layoutParams as FrameLayout.LayoutParams
        if (params.bottomMargin != margin) {
            params.bottomMargin = margin
            doneButton.layoutParams = params
        }
        val clearance = if (visible) margin + dp(64) else dp(44)
        if (scroller.paddingBottom != clearance) {
            scroller.setPadding(scroller.paddingLeft, scroller.paddingTop, scroller.paddingRight, clearance)
        }
    }

    private fun startReorderGlow() {
        // Keep a clear edit-mode indicator when system animations are disabled.
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            reorderRows.forEach { it.label.setShadowLayer(dp(9).toFloat(), 0f, 0f, 0xffa9b6ff.toInt()) }
            return
        }
        glowAnimator = ValueAnimator.ofFloat(0f, dp(13).toFloat()).apply {
            duration = 2100
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animation ->
                val radius = animation.animatedValue as Float
                reorderRows.forEach { it.label.setShadowLayer(radius, 0f, 0f, 0xffa9b6ff.toInt()) }
            }
            start()
        }
    }

    private fun clearReorderViews() {
        glowAnimator?.cancel()
        glowAnimator = null
        ui.removeCallbacks(scrollDrag)
        if (drag != null) page.overlay.remove(dropLine)
        drag = null
        dragCandidate = null
        reorderRows.clear()
    }

    private fun dispatchReorderTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                doneButton.getLocationOnScreen(pageLocation)
                if (event.rawX >= pageLocation[0] && event.rawX < pageLocation[0] + doneButton.width &&
                    event.rawY >= pageLocation[1] && event.rawY < pageLocation[1] + doneButton.height) {
                    dragCandidate = null
                    return super.dispatchTouchEvent(event)
                }
                page.getLocationOnScreen(pageLocation)
                val x = event.rawX - pageLocation[0]
                val y = event.rawY - pageLocation[1]
                dragCandidate = reorderRows.firstOrNull { row ->
                    x >= row.view.left && x < row.view.right && y >= row.view.top && y < row.view.bottom
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val candidate = dragCandidate
                val slop = ViewConfiguration.get(this).scaledTouchSlop
                if (drag == null && candidate != null && kotlin.math.abs(event.rawY - pressY) > slop) {
                    cancelChildTouch(event)
                    page.getLocationOnScreen(pageLocation)
                    drag = HomeDrag(candidate, pressY - pageLocation[1] - candidate.view.top, event.rawY)
                    candidate.view.translationZ = dp(8).toFloat()
                    page.overlay.add(dropLine)
                }
                drag?.let { current ->
                    current.pointerY = event.rawY
                    updateDrag(current)
                    ui.removeCallbacks(scrollDrag)
                    ui.post(scrollDrag)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                drag?.let { current ->
                    current.pointerY = event.rawY
                    updateDrag(current)
                    if (applyDrop(current)) saveState()
                    render()
                    return true
                }
                dragCandidate = null
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                if (drag != null) {
                    render()
                    return true
                }
                dragCandidate = null
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun updateDrag(current: HomeDrag) {
        page.getLocationOnScreen(pageLocation)
        val source = current.source
        val top = current.pointerY - pageLocation[1] - current.touchOffset
        val center = top + source.view.height / 2f
        val destination = findDropPosition(source, center)
        if (current.destination?.highlight !== destination?.highlight) {
            current.destination?.highlight?.background = null
            destination?.highlight?.setBackgroundColor(0xff4355b9.toInt())
        }
        source.view.alpha = if (destination?.highlight != null) .25f else 1f
        current.destination = destination
        source.view.translationY = top - source.view.top
        val indent = when {
            destination == null -> 0
            source.childIndex == null && destination.folder != null -> 1
            source.childIndex != null && destination.folder == null -> -1
            else -> 0
        }
        source.view.translationX = (if (alignment == 2) -indent else indent) * dp(16).toFloat()

        if (destination == null || destination.highlight != null) {
            dropLine.setBounds(0, 0, 0, 0)
        } else {
            val inset = if (destination.folder == null) 0 else dp(16)
            val left = if (alignment == 2) 0 else inset
            val right = page.width - if (alignment == 2) inset else 0
            dropLine.setBounds(left, destination.lineY, right, destination.lineY + dp(2))
        }
    }

    private fun findDropPosition(source: ReorderRow, y: Float): DropPosition? {
        val target = reorderRows.firstOrNull { y < it.view.bottom }
            ?: return DropPosition(null, home.size, reorderRows.last().view.bottom)
        val before = y < target.view.top + target.view.height / 2f
        val lineY = if (before) target.view.top else target.view.bottom
        val childIndex = target.childIndex
        val movingFolder = source.childIndex == null && source.item.folder
        if (!movingFolder && target.item.folder) {
            val folder = target.item
            val fraction = (y - target.view.top) / target.view.height
            folderDrop(childIndex, folder.children.size, folder.id == openFolder, fraction)?.let { drop ->
                val packageName = source.childIndex?.let { source.item.children[it] } ?: source.item.packageName
                if ((source.childIndex == null || source.item !== folder) && packageName in folder.children) return null
                return DropPosition(folder, drop.index, lineY, if (drop.highlightName) target.label else null)
            }
        }
        val after = !before || childIndex != null
        val rootIndex = home.indexOf(target.item) + if (after) 1 else 0
        val rootLine = if (after && target.item.id == openFolder) {
            reorderRows.last { it.item === target.item }.view.bottom
        } else lineY
        return DropPosition(null, rootIndex, rootLine)
    }

    private fun applyDrop(current: HomeDrag): Boolean {
        val (folder, insertion) = current.destination ?: return false
        val (item, childIndex) = current.source
        val sourceFolder = if (childIndex == null) null else item
        val sourceIndex = childIndex ?: home.indexOf(item)
        val index = insertion - if (sourceFolder === folder && sourceIndex < insertion) 1 else 0
        if (sourceFolder === folder && sourceIndex == index) return false

        if (sourceFolder == null) home.removeAt(sourceIndex)
        val packageName = if (sourceFolder == null) item.packageName else sourceFolder.children.removeAt(sourceIndex)
        if (sourceFolder != null && sourceFolder === folder) {
            sourceFolder.children.add(index, requireNotNull(packageName))
        } else if (folder != null) {
            val pkg = requireNotNull(packageName)
            folder.children.add(index, pkg)
            folder.childTitles[pkg] = if (sourceFolder == null) item.title else
                sourceFolder.childTitles.remove(pkg) ?: apps.firstOrNull { it.packageName == pkg }?.let(::displayLabel) ?: pkg
        } else if (sourceFolder == null) {
            home.add(index, item)
        } else {
            val pkg = requireNotNull(packageName)
            val title = sourceFolder.childTitles[pkg] ?: apps.firstOrNull { it.packageName == pkg }?.let(::displayLabel) ?: pkg
            if (pkg !in sourceFolder.children) sourceFolder.childTitles.remove(pkg)
            home.add(index, HomeItem(newId(), title, pkg))
        }
        return true
    }

    private fun createHomeHitArea(label: TextView): FrameLayout {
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
        content.addView(label)
        val contentGravity = when (alignment) {
            1 -> Gravity.CENTER
            2 -> Gravity.END or Gravity.CENTER_VERTICAL
            else -> Gravity.START or Gravity.CENTER_VERTICAL
        }
        hitArea.addView(content, FrameLayout.LayoutParams(-2, -1, contentGravity))
        return hitArea
    }

    private fun addMenuWithTween(view: View) {
        view.alpha = 0f
        view.translationY = -dp(8).toFloat()
        page.addView(view)
        view.animate().alpha(1f).translationY(0f).setDuration(180L).start()
    }

    private fun drawerAppLabel(app: Launchable): CharSequence {
        val name = displayLabel(app)
        if (name == app.label) return name
        return SpannableString("$name (${app.label})").apply {
            setSpan(RelativeSizeSpan(.85f), name.length + 1, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun drawerAppRow(label: CharSequence, alpha: Float = 1f, inset: Int = 0) =
        text(label, listTextSize(drawerSize), alpha, font = drawerFont).apply {
            val insetLeft = if (drawerAlignment == 2) 0 else inset
            val insetRight = if (drawerAlignment == 2) inset else 0
            setPadding(insetLeft, verticalRowPadding(), insetRight, verticalRowPadding())
            minHeight = dp(50)
            if (label is SpannableString) {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        }

    private fun drawerSearchKey(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(DRAWER_SEARCH_SEPARATORS, "")

    private fun renderDrawer() {
        drawerFilterTargets.clear()
        drawerActionRows.clear()
        val all = apps.filter { it.packageName !in hidden }
        val search = EditText(this).apply {
            setSingleLine(true)
            hint = "Search apps"
            setHintTextColor(0x99f5f2f5.toInt())
            setTextColor(0xfff5f2f5.toInt())
            textSize = listTextSize(drawerSize)
            typeface = typefaceFor(drawerFont)
            gravity = drawerGravity() or Gravity.CENTER_VERTICAL
            background = null
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(0, dp(10), 0, dp(14))
            setText(drawerSearchQuery)
        }
        drawerSearch = search
        page.addView(search, LinearLayout.LayoutParams(-1, -2))
        all.forEach { app ->
            val id = "drawer:${app.packageName}"
            val dim = when { activeMenu == id -> 1f; activeMenu != null -> .5f; else -> 1f }
            val label = drawerAppLabel(app)
            val searchNames = listOf(displayLabel(app), app.label)
            val row = drawerAppRow(label, dim)
            bindBadgeLabel(app.packageName, row, label)
            drawerFilterTargets.add(row to searchNames)
            row.setOnLauncherClick { if (activeMenu != null) { activeMenu = null; render() } else launch(app) }
            row.setOnLauncherLongClick { activeMenu = id; render(); true }
            page.addView(row)
            if (activeMenu == id) {
                val uninstallable = app.packageName != packageName && (apps.firstOrNull { it.packageName == app.packageName }?.system == false)
                val actionRow = editActionButtons(listOf(
                    "Info" to { openAppInfo(app) },
                    "Rename" to { renameApp(app) },
                    "Hide" to { hidden.add(app.packageName); saveState(); activeMenu = null; render() },
                    (if (uninstallable) "Uninstall" else "Uninstall") to { if (uninstallable) uninstallApp(app) else Toast.makeText(this, "This app is managed by the system", Toast.LENGTH_SHORT).show() }
                ), disabledIndex = if (uninstallable) -1 else 3)
                drawerActionRows[actionRow] = id
                drawerFilterTargets.add(actionRow to searchNames)
                addMenuWithTween(actionRow)
            }
        }
        val hiddenFolder = if (hidden.isNotEmpty()) {
            val hiddenFolder = text(".hidden", listTextSize(drawerSize), font = drawerFont).apply { setPadding(0, dp(18), 0, verticalRowPadding()); minHeight = dp(50) }
            hiddenFolder.setOnLauncherClick { activeMenu = if (activeMenu == "hidden:folder") null else "hidden:folder"; render() }
            page.addView(hiddenFolder)
            if (activeMenu == "hidden:folder" || activeMenu?.startsWith("hidden:") == true) hidden.forEach { pkg ->
                val app = apps.firstOrNull { it.packageName == pkg } ?: return@forEach
                val id = "hidden:$pkg"
                val label = drawerAppLabel(app)
                val searchNames = listOf(displayLabel(app), app.label)
                val row = drawerAppRow(label, inset = dp(10))
                bindBadgeLabel(app.packageName, row, label)
                drawerFilterTargets.add(row to searchNames)
                row.setOnLauncherClick { if (activeMenu == id) { activeMenu = null; render() } else launch(app) }
                row.setOnLauncherLongClick { activeMenu = id; render(); true }
                page.addView(row)
                if (activeMenu == id) {
                    val actionRow = editActionButtons(listOf("Show" to { hidden.remove(pkg); saveState(); activeMenu = null; render() }, "Info" to { openAppInfo(app) }))
                    drawerActionRows[actionRow] = id
                    drawerFilterTargets.add(actionRow to searchNames)
                    addMenuWithTween(actionRow)
                }
            }
            hiddenFolder
        } else null

        fun applyFilter() {
            val query = drawerSearchQuery.trim()
            val searchKey = drawerSearchKey(query)
            hiddenFolder?.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
            drawerFilterTargets.forEach { (view, names) ->
                val menuId = drawerActionRows[view]
                val matches = names.any { name ->
                    name.contains(query, ignoreCase = true) ||
                        (searchKey.isNotEmpty() && drawerSearchKey(name).contains(searchKey, ignoreCase = true))
                }
                view.visibility = if (matches && (menuId == null || menuId == activeMenu)) View.VISIBLE else View.GONE
            }
        }

        page.addView(View(this), LinearLayout.LayoutParams(1, dp(150)))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                drawerSearchQuery = s?.toString().orEmpty()
                hapticInteraction(tap = false) {
                    activeMenu = null
                    applyFilter()
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        applyFilter()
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

    private fun bindBadgeLabel(packageName: String, view: TextView, title: CharSequence) {
        badgeLabels.getOrPut(packageName) { mutableListOf() }.add(view to title)
        if (packageName in badgedPackages) view.text = withNotificationDot(title)
    }

    private fun withNotificationDot(title: CharSequence): CharSequence =
        SpannableStringBuilder().apply {
            val rightAligned = (if (screen == Screen.DRAWER) drawerAlignment else alignment) == 2
            if (rightAligned) append("● ")
            append(title)
            if (!rightAligned) append(" ●")
            val dot = if (rightAligned) 0 else length - 1
            setSpan(RelativeSizeSpan(.78f), dot, dot + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    private fun refreshNotificationDots() {
        val packages = if (notificationDotsEnabled && NotificationDotsService.hasAccess(this)) {
            NotificationDotsService.packagesWithBadges()
        } else emptySet()
        val changedPackages = (badgedPackages - packages) + (packages - badgedPackages)
        badgedPackages = packages
        for (pkg in changedPackages) {
            badgeLabels[pkg]?.forEach { (view, title) ->
                view.text = if (pkg in packages) withNotificationDot(title) else title
            }
        }
    }

    private fun requestBadgeAccess() {
        try {
            requestingBadgeAccess = true
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            requestingBadgeAccess = false
            Toast.makeText(this, "Notification access settings are unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderSettings() {
        sectionLabel("General")
        setting("Align", listOf("Left", "Center", "Right")[alignment]) { alignment = (alignment + 1) % 3; saveState(); render() }
        settingToggle("Notifications bar", showStatusBar) { showStatusBar = it; saveState(); render() }
        settingToggle("Notification dots", notificationDotsEnabled) { enabled ->
            editSettings { putBoolean("notification_dots", enabled) }
            refreshNotificationDots()
            render()
        }
        if (notificationDotsEnabled && !NotificationDotsService.hasAccess(this)) {
            settingButton("Grant notification access") { requestBadgeAccess() }
        }
        sectionLabel("Menu")
        setting("List Font", listFont, valueFont = listFont) { toggleSettingsMenu("listFont") }
        if (settingsMenu == "listFont") fontChoices.forEach { optionRow(it, it == listFont, it) { listFont = it; settingsMenu = null; saveState(); render() } }
        setting("List Size", listOf("Smaller", "Normal", "Larger")[listSize]) { listSize = (listSize + 1) % 3; saveState(); render() }
        setting("Line Height", listOf("Tight", "Normal", "Loose")[lineHeight]) { lineHeight = (lineHeight + 1) % 3; saveState(); render() }
        sectionLabel("App List")
        setting("Align", listOf("Left", "Center", "Right")[drawerAlignment]) {
            drawerAlignment = (drawerAlignment + 1) % 3
            saveState()
            render()
        }
        setting("Swipe from", if (drawerSwipeFromLeft) "Left side" else "Right side") {
            drawerSwipeFromLeft = !drawerSwipeFromLeft
            saveState()
            render()
        }
        settingToggle("Auto-keyboard", keyboardOnDrawer) {
            keyboardOnDrawer = it
            saveState()
            if (!it) hideDrawerKeyboard()
        }
        setting("Font", drawerFont, valueFont = drawerFont) { toggleSettingsMenu("drawerFont") }
        if (settingsMenu == "drawerFont") fontChoices.forEach { font ->
            optionRow(font, font == drawerFont, font) {
                drawerFont = font
                settingsMenu = null
                saveState()
                render()
            }
        }
        setting("Size", listOf("Smaller", "Normal", "Larger")[drawerSize]) {
            drawerSize = (drawerSize + 1) % 3
            saveState()
            render()
        }
        sectionLabel("Clock")
        setting("Clock Font", clockFont, valueFont = clockFont) { toggleSettingsMenu("clockFont") }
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
                        setOnLauncherClick { themeId = theme.id; if (theme.solid) motion = 0; backdrop.setTheme(theme, motion); saveState(); render() }
                        setOnLauncherLongClick { Toast.makeText(this@MainActivity, theme.name, Toast.LENGTH_SHORT).show(); true }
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
        sectionLabel("Haptics")
        HapticSetting.values().forEach { setting ->
            settingToggle(setting.label, prefs.getBoolean(setting.key, true)) { enabled ->
                editSettings { putBoolean(setting.key, enabled) }
            }
        }
        sectionLabel("System")
        val updateLabel = when {
            updateChecking -> "Checking for updates…"
            updateAvailable != null -> "Update to ${updateAvailable!!.version}"
            else -> "Check for updates"
        }
        setting(updateLabel, installedVersion) { onUpdateButtonTap() }
        val setLauncherLabel = when {
            isHomeRoleHeld() -> "PkRocket selected"
            Build.VERSION.SDK_INT >= 29 -> "Set as launcher"
            else -> "Set launcher"
        }
        settingButton(setLauncherLabel) { requestHomeRole() }
        settingButton("Relaunch") { relaunch() }
        settingButton("Reset") { confirmReset() }
        page.addView(View(this), LinearLayout.LayoutParams(1, dp(150)))
        attachBackgroundClick()
    }

    private fun setting(label: String, value: String, valueFont: String = "System", click: () -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(7), 0, dp(7)); minimumHeight = dp(48) }
        val key = text(label, settingsTextSize()).apply { isClickable = false; isFocusable = false }
        val v = text(value, settingsTextSize(), 1f, font = valueFont).apply { gravity = Gravity.RIGHT; isClickable = false; isFocusable = false }
        row.addView(key, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(v, LinearLayout.LayoutParams(-2, -2))
        val activeSubmenuRow = when (settingsMenu) {
            "theme" -> label == "Theme"
            "listFont" -> label == "List Font"
            "drawerFont" -> label == "Font"
            "clockFont" -> label == "Clock Font"
            else -> false
        }
        val allowedDuringSubmenu = label == "Clock Seconds"
        val enabled = settingsMenu == null || activeSubmenuRow || allowedDuringSubmenu
        row.alpha = if (enabled) 1f else .22f
        if (enabled) row.setOnLauncherClick { click() }
        page.addView(row); return row
    }

    private fun settingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(5)); minimumHeight = dp(48) }
        val enabled = settingsMenu == null || label == "Clock Seconds"
        row.alpha = if (enabled) 1f else .22f
        row.addView(text(label, settingsTextSize()).apply { isClickable = false; isFocusable = false }, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = Switch(this).apply {
            isChecked = checked
            isEnabled = enabled
            buttonTintList = null
            setOnCheckedChangeListener { _, state -> if (enabled) hapticInteraction { onChange(state) } }
        }
        row.addView(toggle)
        row.setOnClickListener { if (enabled) toggle.isChecked = !toggle.isChecked }
        page.addView(row)
    }

    private fun optionRow(label: String, selected: Boolean, face: String, click: () -> Unit) {
        val row = text(if (selected) "$label  ✓" else label, settingsTextSize(), if (selected) 1f else .84f, font = face).apply { setPadding(dp(12), dp(9), 0, dp(9)); minHeight = dp(46) }
        row.setOnLauncherClick { click() }
        if (settingsMenu == "listFont" || settingsMenu == "drawerFont" || settingsMenu == "clockFont") addMenuWithTween(row) else page.addView(row)
    }

    private fun sectionLabel(label: String) {
        val section = text(label.uppercase(Locale.getDefault()), max(13f, settingsTextSize() - 7f), .46f).apply {
            setPadding(0, dp(22), 0, dp(5))
            isClickable = false
            isFocusable = false
        }
        page.addView(section)
    }

    private fun settingButton(label: String, click: () -> Unit) {
        val enabled = settingsMenu == null
        val button = text(label, settingsTextSize(), if (enabled) 1f else .22f).apply { setPadding(0, dp(12), 0, dp(12)); minHeight = dp(50) }
        if (enabled) button.setOnLauncherClick { click() }
        page.addView(button)
    }

    private fun toggleSettingsMenu(which: String) { settingsMenu = if (settingsMenu == which) null else which; activeMenu = null; render() }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset PkRocket?")
            .setMessage("Restore the default home layout and settings? Folders, custom names, and the hidden app list will be cleared.")
            .setLauncherCancelButton()
            .setPositiveButton("Reset") { _, _ ->
                playHaptic(HapticSetting.BUTTONS, HapticFeedbackConstants.VIRTUAL_KEY)
                editSettings { clear() }
                recreate()
            }
            .show()
    }

    private fun relaunch() {
        if (isHomeRoleHeld()) {
            finishAndRemoveTask()
        } else {
            startActivity(Intent.makeRestartActivityTask(ComponentName(this, MainActivity::class.java)))
        }
    }

    private fun onUpdateButtonTap() {
        if (updateChecking) return
        val release = updateAvailable
        if (release != null) {
            val releasePage = Uri.parse("$RELEASES_URL/tag")
                .buildUpon().appendPath("v${release.version}").build()
            val browserIntent = Intent(Intent.ACTION_VIEW, releasePage).addCategory(Intent.CATEGORY_BROWSABLE)
            try {
                startActivity(browserIntent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "No browser is available to open the release page", Toast.LENGTH_LONG).show()
            }
            return
        }
        checkForUpdates()
    }

    private fun checkForUpdates() {
        updateChecking = true
        updateAvailable = null
        render()
        updateExecutor.execute {
            try {
                val connection = (URL("$RELEASES_URL/latest/download/update.json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "PkRocket")
                }
                val json = try {
                    connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                } finally {
                    connection.disconnect()
                }
                val version = json.getString("version")
                val newer = compareVersions(version, installedVersion) > 0
                val release = if (newer) {
                    val apkUrl = json.getString("apk_url")
                    if (!apkUrl.startsWith("$RELEASES_URL/download/")) {
                        throw IllegalStateException("The update manifest has an invalid APK link")
                    }
                    ReleaseInfo(
                        version,
                        json.getString("apk_name"),
                        apkUrl,
                        json.getString("sha256")
                    )
                } else null
                runOnUiThread {
                    updateChecking = false
                    updateAvailable = release
                    Toast.makeText(
                        this,
                        if (release != null) "Version ${release.version} is available" else "You're up to date",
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
                val apk = UpdateApkProvider.file(this)
                val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "PkRocket")
                }
                try {
                    connection.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                } finally {
                    connection.disconnect()
                }
                if (apk.length() == 0L) throw IllegalStateException("The downloaded APK is empty")
                val actualHash = MessageDigest.getInstance("SHA-256").digest(apk.readBytes())
                    .joinToString("") { byte -> "%02x".format(byte) }
                if (!actualHash.equals(release.sha256, ignoreCase = true)) {
                    apk.delete()
                    throw IllegalStateException("The APK checksum does not match")
                }
                if (packageManager.getPackageArchiveInfo(apk.absolutePath, 0)?.packageName != packageName) {
                    apk.delete()
                    throw IllegalStateException("This APK is for a different application ID")
                }
                runOnUiThread {
                    updateDownloading = false
                    prefs.edit().putString(DOWNLOADED_UPDATE_VERSION, release.version).apply()
                    if (activityResumed) installDownloadedUpdate() else render()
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

    private fun canInstallUpdates() = Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()

    @Suppress("DEPRECATION")
    private fun installDownloadedUpdate() {
        val version = pendingUpdateVersion ?: return
        val apk = UpdateApkProvider.file(this)
        if (compareVersions(version, installedVersion) <= 0 || !apk.isFile) {
            prefs.edit().remove(DOWNLOADED_UPDATE_VERSION).apply()
            render()
            return
        }
        if (!canInstallUpdates()) {
            try {
                returningFromInstallSettings = true
                render()
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                Toast.makeText(this, "Allow installs from PkRocket, then return here", Toast.LENGTH_LONG).show()
            } catch (_: ActivityNotFoundException) {
                returningFromInstallSettings = false
                Toast.makeText(this, "Install permission settings are unavailable", Toast.LENGTH_LONG).show()
            }
            return
        }
        val install = Intent(Intent.ACTION_INSTALL_PACKAGE, UpdateApkProvider.uri(this)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
        try {
            updateInstalling = true
            render()
            startActivityForResult(install, UPDATE_INSTALL_REQUEST)
            prefs.edit().remove(DOWNLOADED_UPDATE_VERSION).apply()
        } catch (_: ActivityNotFoundException) {
            updateInstalling = false
            Toast.makeText(this, "Android's package installer is unavailable", Toast.LENGTH_LONG).show()
            render()
        } catch (_: SecurityException) {
            updateInstalling = false
            Toast.makeText(this, "Android blocked the install request", Toast.LENGTH_LONG).show()
            render()
        }
    }

    private fun pillButton(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Color.BLACK)
        setPadding(dp(24), 0, dp(24), 0)
        minWidth = 0
        minHeight = dp(48)
        background = RippleDrawable(ColorStateList.valueOf(0x26000000), GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(24).toFloat()
        }, null)
        stateListAnimator = null
        elevation = dp(8).toFloat()
    }

    private fun editActionButtons(items: List<Pair<String, () -> Unit>>, disabledIndex: Int = -1): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (screen == Screen.DRAWER) drawerGravity() else horizontalGravity()
            setPadding(dp(12), dp(4), dp(12), dp(8))
            clipToPadding = false
        }
        items.forEachIndexed { index, (label, click) ->
            val action = pillButton(label).apply {
                setOnLauncherClick { click() }
                if (index == disabledIndex) {
                    isEnabled = false
                    alpha = .25f
                    paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                }
            }
            row.addView(action, LinearLayout.LayoutParams(-2, -2).apply {
                if (index < items.lastIndex) bottomMargin = dp(8)
            })
        }
        return row
    }

    private fun hapticState(): HapticState {
        val menu = when {
            screen == Screen.SETTINGS -> "settings:${settingsMenu.orEmpty()}"
            addMenu -> "add"
            openFolder != null -> "folder:$openFolder"
            activeMenu == "hidden:folder" -> "hidden"
            else -> null
        }
        val editTarget = activeMenu?.takeUnless { it == "hidden:folder" }
        return HapticState(screen == Screen.DRAWER, menu, editTarget)
    }

    private fun hapticInteraction(tap: Boolean = true, action: () -> Unit) {
        val before = hapticState()
        action()
        val after = hapticState()
        when {
            before.drawerOpen != after.drawerOpen ->
                playGestureHaptic(HapticSetting.APP_LIST, after.drawerOpen)
            before.editTarget != after.editTarget ->
                playHaptic(HapticSetting.LONG_PRESS, if (after.editTarget != null) {
                    HapticFeedbackConstants.LONG_PRESS
                } else HapticFeedbackConstants.CLOCK_TICK)
            before.menu != after.menu ->
                playGestureHaptic(HapticSetting.MENU, after.menu != null)
            tap -> playHaptic(HapticSetting.BUTTONS, HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private fun View.setOnLauncherClick(tap: Boolean = true, action: () -> Unit) {
        setOnClickListener { hapticInteraction(tap, action) }
    }

    private fun View.setOnLauncherLongClick(action: () -> Boolean) {
        // View normally emits LONG_PRESS itself after a handled long click.
        isHapticFeedbackEnabled = false
        setOnLongClickListener {
            var handled = false
            hapticInteraction(tap = false) { handled = action() }
            handled
        }
    }

    private fun playGestureHaptic(setting: HapticSetting, opening: Boolean) {
        val effect = if (Build.VERSION.SDK_INT >= 30) {
            if (opening) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.GESTURE_END
        } else {
            if (opening) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.CLOCK_TICK
        }
        playHaptic(setting, effect)
    }

    private fun AlertDialog.Builder.setLauncherCancelButton() =
        setNegativeButton("Cancel") { _, _ -> playHaptic(HapticSetting.BUTTONS, HapticFeedbackConstants.VIRTUAL_KEY) }

    private fun playHaptic(setting: HapticSetting, effect: Int) {
        if (prefs.getBoolean(setting.key, true)) window.decorView.performHapticFeedback(effect)
    }

    private fun attachBackgroundClick() {
        // Taps on unused space dismiss inline menus and collapse open folders.
        page.setOnLauncherClick(tap = false) {
            if (reordering) return@setOnLauncherClick
            if (activeMenu != null || addMenu || openFolder != null || settingsMenu != null) closeTransient()
            else if (screen == Screen.SETTINGS) { screen = Screen.HOME; render() }
        }
    }

    private fun closeTransient() { activeMenu = null; addMenu = false; openFolder = null; settingsMenu = null; render() }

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
        AlertDialog.Builder(this).setTitle("New folder").setView(input).setLauncherCancelButton().setPositiveButton("Add") { _, _ ->
            hapticInteraction {
                home.add(HomeItem(newId(), input.text.toString().ifBlank { "Folder" }))
                addMenu = false
                saveState()
                render()
            }
        }.show()
    }

    private fun renameItem(item: HomeItem) {
        val input = android.widget.EditText(this).apply { setText(item.title); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("Rename").setView(input).setLauncherCancelButton().setPositiveButton("Save") { _, _ ->
            hapticInteraction { item.title = input.text.toString().ifBlank { item.title }; activeMenu = null; saveState(); render() }
        }.show()
    }

    private fun confirmRemove(item: HomeItem) {
        AlertDialog.Builder(this).setMessage("Remove ${item.title} from the home list?").setLauncherCancelButton().setPositiveButton("Remove") { _, _ ->
            hapticInteraction { home.remove(item); openFolder = null; activeMenu = null; saveState(); render() }
        }.show()
    }

    private fun renameApp(app: Launchable, folder: HomeItem? = null) {
        val localTitle = folder?.childTitles?.get(app.packageName)
        val input = android.widget.EditText(this).apply { setText(localTitle ?: app.label); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("Rename").setView(input).setLauncherCancelButton().setPositiveButton("Save") { _, _ ->
            hapticInteraction {
                val title = input.text.toString()
                if (localTitle != null) {
                    folder.childTitles[app.packageName] = title.ifBlank { app.label }
                    saveState()
                } else {
                    editSettings { putString("rename:${app.packageName}", title) }
                }
                activeMenu = null
                render()
            }
        }.show()
    }

    private fun chooseApp(title: String, selected: (Launchable) -> Unit) {
        if (apps.isEmpty()) { Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle(title).setItems(apps.map(::displayLabel).toTypedArray()) { _, which -> hapticInteraction { selected(apps[which]) } }.setLauncherCancelButton().show()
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
        val dialer = getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        val messaging = Telephony.Sms.getDefaultSmsPackage(this)
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val browser = packageManager.resolveActivity(webIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val defaults = listOf(
            "Settings" to "com.android.settings",
            "Phone" to dialer,
            "Messages" to messaging,
            "Web" to browser
        )
        defaults.forEach { (title, pkg) ->
            val app = apps.firstOrNull { it.packageName == pkg }
                ?: apps.firstOrNull { it.label.equals(title, ignoreCase = true) }
            if (app != null && home.none { it.packageName == app.packageName }) {
                home.add(HomeItem(newId(), title, app.packageName))
            }
        }
        saveState()
    }

    private fun loadState() {
        alignment = prefs.getInt("alignment", 0).coerceIn(0, 2)
        listSize = prefs.getInt("listSize", 1).coerceIn(0, 2); lineHeight = prefs.getInt("lineHeight", 1).coerceIn(0, 2)
        clockSize = prefs.getInt("clockSize", 1).coerceIn(0, 2); clockType = prefs.getInt("clockType", DEFAULT_CLOCK_TYPE).coerceIn(0, 2)
        use24Hour = prefs.getBoolean("use24Hour", true)
        motion = prefs.getInt("motion", 0).coerceIn(0, 2); listFont = prefs.getString("listFont", "System") ?: "System"; clockFont = prefs.getString("clockFont", "System") ?: "System"
        drawerAlignment = prefs.getInt("drawerAlignment", 0).coerceIn(0, 2)
        drawerSwipeFromLeft = prefs.getBoolean("drawerSwipeFromLeft", false)
        drawerFont = prefs.getString("drawerFont", listFont) ?: listFont
        drawerSize = prefs.getInt("drawerSize", listSize).coerceIn(0, 2)
        showSeconds = prefs.getBoolean("seconds", false); showStatusBar = prefs.getBoolean("statusBar", false); keyboardOnDrawer = prefs.getBoolean("keyboardOnDrawer", true); themeId = prefs.getString("theme", "dusk") ?: "dusk"
        try {
            val array = JSONArray(prefs.getString("home", "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i); val children = mutableListOf<String>(); val childArray = o.optJSONArray("children") ?: JSONArray()
                for (j in 0 until childArray.length()) children.add(childArray.getString(j))
                val titles = o.optJSONObject("childTitles")
                val childTitles = children.mapNotNull { pkg ->
                    titles?.optString(pkg)?.takeIf { it.isNotEmpty() }?.let { pkg to it }
                }.toMap(mutableMapOf())
                home.add(HomeItem(o.getString("id"), o.getString("title"), o.optString("package").ifBlank { null }, children, childTitles))
            }
            val hiddenJson = JSONArray(prefs.getString("hidden", "[]")); for (i in 0 until hiddenJson.length()) hidden.add(hiddenJson.getString(i))
        } catch (_: Exception) { home.clear(); hidden.clear() }
    }

    private fun saveState() {
        val array = JSONArray()
        home.forEach { item -> array.put(JSONObject().put("id", item.id).put("title", item.title).put("package", item.packageName ?: "").put("children", JSONArray(item.children)).put("childTitles", JSONObject(item.childTitles))) }
        editSettings {
            putString("home", array.toString()).putString("hidden", JSONArray(hidden.toList()).toString())
                .putInt("drawerAlignment", drawerAlignment).putString("drawerFont", drawerFont).putInt("drawerSize", drawerSize)
                .putBoolean("drawerSwipeFromLeft", drawerSwipeFromLeft)
                .putInt("alignment", alignment).putInt("listSize", listSize).putInt("lineHeight", lineHeight).putInt("clockSize", clockSize).putInt("clockType", clockType).putBoolean("use24Hour", use24Hour).putInt("motion", motion)
                .putString("listFont", listFont).putString("clockFont", clockFont).putBoolean("seconds", showSeconds).putBoolean("statusBar", showStatusBar).putBoolean("keyboardOnDrawer", keyboardOnDrawer).putString("theme", themeId)
        }
    }

    private fun refreshClockText() {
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
        liveClockView?.text = clockLabel
        liveDateView?.text = dateText
        liveBatteryView?.text = battery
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
    private fun text(value: CharSequence, size: Float, alpha: Float = 1f, bold: Boolean = false, font: String = "System") = TextView(this).apply {
        text = value; textSize = size; setTextColor(0xfff5f2f5.toInt()); this.alpha = alpha; includeFontPadding = false; gravity = when (screen) {
            Screen.HOME -> alignmentGravity()
            Screen.DRAWER -> drawerGravity() or Gravity.CENTER_VERTICAL
            Screen.SETTINGS -> Gravity.LEFT or Gravity.CENTER_VERTICAL
        }; typeface = typefaceFor(font, bold); isClickable = true; isFocusable = true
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
    private fun drawerGravity() = when (drawerAlignment) {
        1 -> Gravity.CENTER_HORIZONTAL
        2 -> Gravity.RIGHT
        else -> Gravity.LEFT
    }

    private fun listTextSize(size: Int = listSize) = when (size) { 0 -> 21f; 2 -> 28f; else -> 24f }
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
    private var color = Color.WHITE
    private var showSeconds = false
    private var dotFill: BitmapShader? = null

    fun setColor(value: Int) {
        if (color != value) {
            color = value
            dotFill = null
            invalidate()
        }
    }

    fun setSeconds(value: Boolean) { showSeconds = value }

    private fun createDotFill(): BitmapShader {
        val spacing = (4f * resources.displayMetrics.density).roundToInt().coerceAtLeast(2)
        val tile = Bitmap.createBitmap(spacing, spacing, Bitmap.Config.ARGB_8888)
        val midpoint = spacing / 2f
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@ProgressFace.color }
        Canvas(tile).drawCircle(midpoint, midpoint, spacing * .23f, dotPaint)
        return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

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
        paint.shader = dotFill ?: createDotFill().also { dotFill = it }
        canvas.drawArc(bounds, -90f, progress * 360f, true, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(2f, resources.displayMetrics.density * 1.5f)
        paint.color = color
        canvas.drawCircle(centerX, centerY, radius, paint)
        postInvalidateDelayed(if (showSeconds) 1000L else 60_000L)
    }
}
