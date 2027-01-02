package com.frostysys.ui.tv

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.frostysys.BuildConfig
import com.frostysys.MainActivity
import com.frostysys.R
import com.frostysys.RnaAdbToolsActivity
import com.frostysys.RnaAiActivity
import com.frostysys.RnaApplication
import com.frostysys.RnaFileExplorerActivity
import com.frostysys.RnaHomeInterceptorService
import com.frostysys.WebContainerActivity
import com.frostysys.data.TvAppCustomEntity
import com.frostysys.ui.MainViewModel
import com.frostysys.ui.theme.AppFontManager
import com.frostysys.ui.tv.ultralite.UltraAppDialogs
import com.frostysys.ui.tv.ultralite.UltraAppItem
import com.frostysys.ui.tv.ultralite.UltraAppsController
import com.frostysys.ui.tv.ultralite.UltraBackdropController
import com.frostysys.ui.tv.ultralite.UltraBrowserController
import com.frostysys.ui.tv.ultralite.UltraControlPanelDialog
import com.frostysys.ui.tv.ultralite.UltraFontApplier
import com.frostysys.ui.tv.ultralite.UltraHomeController
import com.frostysys.ui.tv.ultralite.UltraLauncherPrefs
import com.frostysys.ui.tv.ultralite.UltraMotionEngine
import com.frostysys.ui.tv.ultralite.UltraOverlaysAndDialogs
import com.frostysys.ui.tv.ultralite.UltraSideDrawers
import com.frostysys.ui.tv.ultralite.UltraVirtualAction
import com.frostysys.ui.tv.ultralite.applyUltraCapsuleFocusStyle
import com.frostysys.ui.tv.ultralite.dpPx
import com.frostysys.ui.tv.ultralite.ultraColor
import com.frostysys.util.RealWatchNextProgram
import com.frostysys.util.RnaUnifiedApkDownloader
import com.frostysys.util.TvWatchNextHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 100% Pure Kotlin + Android XML Ultra-Lite TV Launcher with 1:1 visual, functional,
 * and motion parity against GoogleTvLauncherScreen.kt — ZERO Jetpack Compose imports.
 *
 * Explicit Reuse Boundary: Launches existing [RnaAiActivity] and [RnaFileExplorerActivity]
 * directly via Intent.
 */
class UltraLiteLauncherActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var rootFrame: FrameLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var overlayHost: FrameLayout
    private var activeOverlayDismiss: (() -> Unit)? = null

    // Top bar widgets
    private lateinit var btnProfile: LinearLayout
    private lateinit var profileAvatarImg: ImageView
    private lateinit var profileAvatarText: TextView
    private lateinit var profileNameText: TextView
    private lateinit var btnSearch: ImageView
    private lateinit var btnAi: ImageView
    private lateinit var tabHome: LinearLayout
    private lateinit var tabApps: LinearLayout
    private lateinit var tabBrowser: LinearLayout
    private lateinit var btnDevices: ImageView
    private lateinit var btnControls: ImageView
    private lateinit var btnInputs: ImageView
    private lateinit var btnWallpapers: ImageView
    private lateinit var btnUpdates: FrameLayout
    private lateinit var updatesBadge: View
    private lateinit var btnSettings: ImageView
    private lateinit var sleepTimerPill: TextView
    private lateinit var clockText: TextView

    // Modular pure-View controllers
    private lateinit var backdropController: UltraBackdropController
    private lateinit var homeController: UltraHomeController
    private lateinit var appsController: UltraAppsController
    private lateinit var browserController: UltraBrowserController

    private val sharedRowPool = RecyclerView.RecycledViewPool().apply {
        setMaxRecycledViews(0, 20)
    }

    private var activeTab = 0 // 0=Home, 1=Apps, 2=Browser
    private var homeView: View? = null
    private var appsView: View? = null
    private var lastFocusedBeforeOverlay: View? = null

    private var allApps: List<UltraAppItem> = emptyList()
    private var favoriteApps: List<UltraAppItem> = emptyList()
    private var recentApps: List<UltraAppItem> = emptyList()
    private var smartApps: List<UltraAppItem> = emptyList()
    private var continuePrograms: List<RealWatchNextProgram> = emptyList()
    private var customMap: Map<String, TvAppCustomEntity> = emptyMap()
    private var recentTimestamps: Map<String, Long> = emptyMap()

    private var lastUserInteractionMs = System.currentTimeMillis()
    private var ambientShowing = false
    private var updateCheckRunning = false
    private var updateDialog: Dialog? = null
    private var latestUpdateAvailable = false
    private var updateNetCallbackRegistered = false
    private var updateConnectivityManager: ConnectivityManager? = null
    private val updateNetCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post { scheduleUpdateCheck() }
        }
    }

    private val clockFormat = SimpleDateFormat("h:mm", Locale.getDefault())
    private val tickRunnable = object : Runnable {
        override fun run() {
            clockText.text = clockFormat.format(Date())
            updateSleepTimerPill()
            checkAmbientIdle()
            mainHandler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TvPerformanceMode.syncFromPrefs(this)
        AppFontManager.init(this)
        prefs = getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        if (!TvPerformanceMode.isUltraXmlAnimationsEnabled && !TvPerformanceMode.isUltraAnimationsEnabled) {
            window.setWindowAnimations(0)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(ColorDrawable(ultraColor(R.color.ultra_surface_dim)))

        setContentView(R.layout.activity_ultra_lite)
        bindViews()
        initControllers()
        UltraFontApplier.applyRecursively(rootFrame)

        updateProfileHeader()
        loadRecentTimestamps()
        handleIncomingIntent(intent)
        switchTab(activeTab, initial = true)
        backdropController.refresh()
        loadAppsAsync()
        registerUpdateNetworkCallback()
        scheduleUpdateCheck()
    }

    override fun onResume() {
        super.onResume()
        TvPerformanceMode.syncFromPrefs(this)
        if (!TvPerformanceMode.isUltraMode) {
            routeBackToComposeLauncher()
            return
        }
        lastUserInteractionMs = System.currentTimeMillis()
        updateProfileHeader()
        backdropController.onResume()
        backdropController.refresh()
        if (browserController.isCreated()) browserController.onResume()
        mainHandler.removeCallbacks(tickRunnable)
        tickRunnable.run()
        if (TvWatchNextHelper.isContinueWatchingEnabled(this)) {
            loadContinueWatchingAsync()
        }
        scheduleUpdateCheck()
        checkPendingBackgroundUpdate()
    }

    override fun onPause() {
        mainHandler.removeCallbacks(tickRunnable)
        backdropController.onPause()
        if (browserController.isCreated()) browserController.onPause()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastUserInteractionMs = System.currentTimeMillis()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        UltraIconLoader.clear()
        sharedRowPool.clear()
    }

    override fun onDestroy() {
        unregisterUpdateNetworkCallback()
        runCatching { updateDialog?.dismiss() }
        updateDialog = null
        mainHandler.removeCallbacksAndMessages(null)
        scope.cancel()
        backdropController.onDestroy()
        browserController.destroy()
        sharedRowPool.clear()
        super.onDestroy()
    }

    private fun bindViews() {
        rootFrame = findViewById(R.id.ultra_root)
        contentHost = findViewById(R.id.ultra_content_host)
        overlayHost = findViewById(R.id.ultra_overlay_host)

        btnProfile = findViewById(R.id.ultra_btn_profile)
        profileAvatarImg = findViewById(R.id.ultra_profile_avatar_img)
        profileAvatarText = findViewById(R.id.ultra_profile_avatar_text)
        profileNameText = findViewById(R.id.ultra_profile_name)
        btnSearch = findViewById(R.id.ultra_btn_search)
        btnAi = findViewById(R.id.ultra_btn_ai)
        tabHome = findViewById(R.id.ultra_tab_home)
        tabApps = findViewById(R.id.ultra_tab_apps)
        tabBrowser = findViewById(R.id.ultra_tab_browser)
        btnDevices = findViewById(R.id.ultra_btn_devices)
        btnControls = findViewById(R.id.ultra_btn_controls)
        btnInputs = findViewById(R.id.ultra_btn_inputs)
        btnWallpapers = findViewById(R.id.ultra_btn_wallpapers)
        btnUpdates = findViewById(R.id.ultra_btn_updates)
        updatesBadge = findViewById(R.id.ultra_btn_updates_badge)
        btnSettings = findViewById(R.id.ultra_btn_settings)
        sleepTimerPill = findViewById(R.id.ultra_sleep_timer_pill)
        clockText = findViewById(R.id.ultra_clock)

        val focusTargets = listOf(
            btnProfile, btnSearch, btnAi, tabHome, tabApps, tabBrowser,
            btnDevices, btnControls, btnInputs, btnWallpapers, btnUpdates, btnSettings,
            sleepTimerPill, clockText
        )
        focusTargets.forEach { v ->
            v.setOnFocusChangeListener { target, hasFocus ->
                val isSelectedTab = (target === tabHome && activeTab == 0) ||
                    (target === tabApps && activeTab == 1) ||
                    (target === tabBrowser && activeTab == 2)
                applyUltraCapsuleFocusStyle(target, hasFocus, isSelectedTab)
            }
            // topBarSafeDownRedirect: keep D-pad DOWN from leaving user stranded
            v.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val dest = when (activeTab) {
                        0 -> homeController.getFirstFocusable()
                        1 -> appsController.getFirstFocusable()
                        2 -> browserController.getFirstFocusable()
                        else -> null
                    }
                    if (dest != null) {
                        dest.requestFocus()
                        return@setOnKeyListener true
                    }
                }
                false
            }
        }

        btnProfile.setOnClickListener { showProfileQuickDialog() }
        btnSearch.setOnClickListener { showSearchDialog() }
        btnAi.setOnClickListener { runCatching { startActivity(Intent(this, RnaAiActivity::class.java)) } }
        tabHome.setOnClickListener { switchTab(0) }
        tabApps.setOnClickListener { switchTab(1) }
        tabBrowser.setOnClickListener { switchTab(2) }
        btnDevices.setOnClickListener { showDevicesDrawer() }
        btnControls.setOnClickListener { showControlPanel() }
        btnInputs.setOnClickListener { UltraOverlaysAndDialogs.showInputSelector(this) }
        btnWallpapers.setOnClickListener { showWallpaperGallery() }
        btnUpdates.setOnClickListener { showUpdatesDrawer() }
        btnSettings.setOnClickListener { launchNormalAndroidSettings(this) }
        sleepTimerPill.setOnClickListener { showSleepTimerDialog() }
        clockText.setOnClickListener { showUpdatesDrawer() }
        updateUpdatesBadge()
    }

    private fun initControllers() {
        backdropController = UltraBackdropController(this, rootFrame, prefs, scope)

        homeController = UltraHomeController(
            context = this,
            prefs = prefs,
            sharedPool = sharedRowPool,
            onLaunchApp = { launchApp(it) },
            onAppLongClick = { item, _ -> showAppContextMenu(item) },
            onOpenYoutubeSearch = { q -> openYoutubeSearch(q) },
            onVoiceSearch = {
                runCatching { startActivity(Intent(this, RnaAiActivity::class.java)) }
            },
            onLaunchWatchNext = { prog ->
                TvWatchNextHelper.launchWatchNextProgram(
                    context = this,
                    program = prog,
                    onLaunchAstroDodge = { switchTab(2); browserController.openUrl("https://www.youtube.com/tv") },
                    onLaunchDirectUrl = { url, _ -> switchTab(2); browserController.openUrl(url) }
                )
            },
            onDismissWatchNext = { prog ->
                scope.launch {
                    runCatching { TvWatchNextHelper.removePlayNextItem(this@UltraLiteLauncherActivity, prog.id) }
                    loadContinueWatchingAsync()
                }
            },
            onApplyRecommendedWallpaper = { uri ->
                prefs.edit().putString(KEY_WALLPAPER_MODE_TYPE, "STATIC").apply()
                UltraLauncherPrefs.writeWallpaperUri(prefs, uri)
                backdropController.refresh()
                Toast.makeText(this, "Wallpaper updated", Toast.LENGTH_SHORT).show()
            },
            onOpenAddApps = { showAddAppsDialog() },
            onOpenCreateRnaApp = {
                runCatching {
                    startActivity(Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_FORCE_COMPOSE_LAUNCHER, true)
                    })
                }
            },
            onOpenRnaManager = { switchTab(1) },
            onOpenAllApps = { switchTab(1) },
            onOpenControlPanel = { showControlPanel() },
            onSaveFavoritesOrder = { ordered -> persistFavoritesOrder(ordered) }
        )

        appsController = UltraAppsController(
            context = this,
            prefs = prefs,
            onLaunchApp = { launchApp(it) },
            onAppLongClick = { item, _ -> showAppContextMenu(item) },
            onCreateRnaApp = {
                runCatching {
                    startActivity(Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_FORCE_COMPOSE_LAUNCHER, true)
                    })
                }
            },
            onSearchApps = { showSearchDialog() }
        )

        browserController = UltraBrowserController(this)
    }

    private fun switchTab(tab: Int, initial: Boolean = false) {
        val dir = if (tab >= activeTab) 1 else -1
        activeTab = tab

        tabHome.isSelected = (tab == 0)
        tabApps.isSelected = (tab == 1)
        tabBrowser.isSelected = (tab == 2)
        listOf(tabHome to 0, tabApps to 1, tabBrowser to 2).forEach { (v, idx) ->
            if (!v.isFocused) applyUltraCapsuleFocusStyle(v, false, activeTab == idx)
        }

        val view: View = when (tab) {
            0 -> homeView ?: homeController.buildView().also { homeView = it }
            1 -> appsView ?: appsController.buildView().also { appsView = it }
            else -> browserController.ensureView()
        }

        contentHost.removeAllViews()
        (view.parent as? ViewGroup)?.removeView(view)
        contentHost.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        if (!initial) {
            UltraMotionEngine.animateTabEnter(view, dir)
        } else {
            tabHome.post { tabHome.requestFocus() }
        }
    }

    private fun showControlPanel() {
        UltraControlPanelDialog(
            activity = this,
            prefs = prefs,
            scope = scope,
            onHomeChanged = {
                homeController.rebuild()
                homeController.updateData(favoriteApps, recentApps, smartApps, continuePrograms)
            },
            onShapeChanged = {
                homeController.rebuild()
                homeController.updateData(favoriteApps, recentApps, smartApps, continuePrograms)
                appsController.refreshShapeAndData()
            },
            onBackdropChanged = { backdropController.refresh() },
            onFontChanged = {
                UltraFontApplier.applyRecursively(rootFrame)
                homeController.rebuild()
                appsController.refreshShapeAndData()
            },
            onSwitchToCompose = { routeBackToComposeLauncher() },
            onOpenWallpapers = { showWallpaperGallery() },
            onOpenDevices = { showDevicesDrawer() },
            onOpenUpdates = { showUpdatesDrawer() },
            onOpenInputs = { UltraOverlaysAndDialogs.showInputSelector(this) },
            onOpenSearch = { showSearchDialog() },
            onOpenProfiles = { showProfileQuickDialog() },
            onOpenAmbient = { showAmbientOverlay() },
            onOpenSleepTimer = { showSleepTimerDialog() },
            onOpenBrowser = { switchTab(2) },
            onOpenAppsTab = { switchTab(1) },
            onOpenAddApps = { showAddAppsDialog() },
            onOpenAbout = { UltraOverlaysAndDialogs.showAboutDialog(this) },
            onOpenScreenTimeInfo = { UltraOverlaysAndDialogs.showScreenTimeSummary(this, allApps) }
        ).show()
    }

    private fun showDevicesDrawer() {
        lastFocusedBeforeOverlay = currentFocus
        val dismiss: () -> Unit = {
            overlayHost.removeAllViews()
            overlayHost.visibility = View.GONE
            activeOverlayDismiss = null
            lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
        }
        activeOverlayDismiss = dismiss
        UltraSideDrawers.showDevicesDrawer(this, overlayHost, scope) {
            activeOverlayDismiss = null
            lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
        }
    }

    private fun showUpdatesDrawer() {
        lastFocusedBeforeOverlay = currentFocus
        val dismiss: () -> Unit = {
            overlayHost.removeAllViews()
            overlayHost.visibility = View.GONE
            activeOverlayDismiss = null
            lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
        }
        activeOverlayDismiss = dismiss
        UltraSideDrawers.showUpdatesDrawer(this, overlayHost, scope) {
            activeOverlayDismiss = null
            lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
        }
    }

    private fun showAmbientOverlay() {
        if (ambientShowing) return
        ambientShowing = true
        lastFocusedBeforeOverlay = currentFocus
        val dismiss: () -> Unit = {
            overlayHost.removeAllViews()
            overlayHost.visibility = View.GONE
            activeOverlayDismiss = null
            ambientShowing = false
            lastUserInteractionMs = System.currentTimeMillis()
            lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
        }
        activeOverlayDismiss = dismiss
        UltraOverlaysAndDialogs.showAmbientOverlay(this, overlayHost) {
            activeOverlayDismiss = null
            ambientShowing = false
            lastUserInteractionMs = System.currentTimeMillis()
            lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
        }
    }

    private fun showWallpaperGallery() {
        UltraOverlaysAndDialogs.showWallpaperGallery(this, prefs, scope) {
            backdropController.refresh()
        }
    }

    private fun showSearchDialog() {
        UltraOverlaysAndDialogs.showSearchDialog(
            activity = this,
            allApps = allApps,
            onLaunchApp = { launchApp(it) },
            onSearchWeb = { q -> switchTab(2); browserController.openUrl(q) },
            onSearchYouTube = { q -> openYoutubeSearch(q) }
        )
    }

    private fun showSleepTimerDialog() {
        UltraOverlaysAndDialogs.showSleepTimerDialog(this, prefs) {
            updateSleepTimerPill()
        }
    }

    private fun showAddAppsDialog() {
        UltraAppDialogs.showAddAppsToHomeDialog(this, allApps) { item ->
            toggleFavorite(item)
        }
    }

    private fun showProfileQuickDialog() {
        val profiles = runCatching { loadTvProfiles(prefs) }.getOrDefault(emptyList())
        val currentId = TvProfilePersistenceStore.readActiveProfileIdWithFallback(prefs)

        val dlg = Dialog(this, R.style.UltraDialogTheme)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(ultraColor(R.color.ultra_scrim_modal))
            setOnClickListener { dlg.dismiss() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ultraColor(R.color.ultra_dialog_surface))
                cornerRadius = 28f * resources.displayMetrics.density
                setStroke((1.5f * resources.displayMetrics.density).toInt(), Color.argb(56, 255, 255, 255))
            }
            setPadding(dpPx(24), dpPx(22), dpPx(24), dpPx(20))
            isClickable = true
        }
        panel.addView(TextView(this).apply {
            text = "Who's Watching?"
            setTextColor(ultraColor(R.color.ultra_on_surface))
            textSize = 20f
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(this@UltraLiteLauncherActivity, bold = true)
            setPadding(dpPx(4), 0, 0, dpPx(14))
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var firstFocus: View? = null

        val items = profiles.ifEmpty {
            listOf(
                TvUserProfile(
                    id = currentId,
                    name = if (currentId.equals("default", true)) "Home" else currentId.replaceFirstChar { it.uppercase() },
                    avatarUri = "preset://av_01",
                    wallpaperUri = RnaWallpaperRepository.DEFAULT_WALLPAPER_URI
                )
            )
        }
        items.forEach { profile ->
            val selected = profile.id == currentId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.ultra_card_selector)
                setPadding(dpPx(14), dpPx(12), dpPx(14), dpPx(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dpPx(8) }
                setOnFocusChangeListener { v, f -> UltraMotionEngine.animateFocusScale(v, f, 1.02f) }
                setOnClickListener {
                    TvProfilePersistenceStore.writeActiveProfileIdDurable(prefs, profile.id)
                    if (profile.wallpaperUri.isNotBlank()) {
                        prefs.edit().putString(KEY_WALLPAPER_MODE_TYPE, profile.wallpaperModeType.ifBlank { "STATIC" }).apply()
                        UltraLauncherPrefs.writeWallpaperUri(prefs, profile.wallpaperUri)
                    }
                    updateProfileHeader()
                    backdropController.refresh()
                    loadAppsAsync()
                    dlg.dismiss()
                }
            }

            val avatarBox = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dpPx(40), dpPx(40)).apply { marginEnd = dpPx(12) }
            }
            val preset = resolveOfflinePresetAvatar(profile.avatarUri)
            avatarBox.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (preset != null) {
                    colors = intArrayOf(preset.bgTopHex, preset.bgBottomHex)
                    orientation = GradientDrawable.Orientation.TL_BR
                } else {
                    setColor(ultraColor(R.color.ultra_primary_container))
                }
            }
            val glyph = TextView(this).apply {
                text = preset?.glyph ?: profile.name.take(1).uppercase()
                setTextColor(preset?.fgHex ?: ultraColor(R.color.ultra_on_primary_container))
                textSize = 15f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            avatarBox.addView(glyph)
            row.addView(avatarBox)

            val nameTv = TextView(this).apply {
                text = profile.name
                setTextColor(ultraColor(R.color.ultra_on_surface))
                textSize = 14.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(nameTv)
            if (selected) {
                row.addView(TextView(this).apply {
                    text = "Active"
                    setTextColor(ultraColor(R.color.ultra_primary))
                    textSize = 11.5f
                    tag = "font_display"
                })
            }
            if (firstFocus == null) firstFocus = row
            list.addView(row)
        }
        scroll.addView(list)
        panel.addView(scroll)

        val closeBtn = TextView(this).apply {
            text = "Close"
            setTextColor(ultraColor(R.color.ultra_on_surface))
            textSize = 13f
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.ultra_pill_selector)
            setPadding(dpPx(18), dpPx(10), dpPx(18), dpPx(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpPx(40)).apply {
                gravity = Gravity.END
                topMargin = dpPx(10)
            }
            setOnFocusChangeListener { v, f ->
                (v as TextView).setTextColor(if (f) ultraColor(R.color.ultra_on_focus_white) else ultraColor(R.color.ultra_on_surface))
            }
            setOnClickListener { dlg.dismiss() }
        }
        panel.addView(closeBtn)

        backdrop.addView(panel, FrameLayout.LayoutParams(dpPx(420), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        dlg.setContentView(backdrop)
        dlg.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        dlg.setOnShowListener { UltraMotionEngine.animateModalPopIn(panel) }
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
        firstFocus?.post { firstFocus?.requestFocus() }
    }

    private fun showAppContextMenu(item: UltraAppItem) {
        UltraAppDialogs.showContextMenu(
            activity = this,
            item = item,
            scope = scope,
            onOpen = { launchApp(item) },
            onToggleFavorite = { toggleFavorite(item) },
            onMove = {
                switchTab(0)
                homeController.enterMoveMode(item.packageName)
            },
            onCustomize = {
                UltraAppDialogs.showCustomizeDialog(this, item, customMap[item.packageName]) { updated, hidden ->
                    setHiddenPackage(item.packageName, hidden)
                    scope.launch {
                        (application as RnaApplication).repository.upsertTvCustomization(updated)
                        loadAppsAsync()
                    }
                }
            },
            onDetails = { UltraAppDialogs.showDetailsDialog(this, item) },
            onToggleHidden = {
                setHiddenPackage(item.packageName, !item.isHidden)
                loadAppsAsync()
            }
        )
    }

    private fun updateProfileHeader() {
        val profiles = runCatching { loadTvProfiles(prefs) }.getOrDefault(emptyList())
        val id = TvProfilePersistenceStore.readActiveProfileIdWithFallback(prefs)
        val active = profiles.firstOrNull { it.id == id }
        val display = active?.name?.takeIf { it.isNotBlank() }
            ?: if (id.equals("default", true)) "Home" else id.replaceFirstChar { it.uppercase() }
        profileNameText.text = display

        val avatarUri = active?.avatarUri.orEmpty()
        val preset = if (avatarUri.isNotBlank()) resolveOfflinePresetAvatar(avatarUri) else null
        when {
            avatarUri.startsWith("data:image/") -> {
                val bmp = runCatching {
                    val b64 = avatarUri.substringAfter("base64,", "")
                    if (b64.isBlank()) null else {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }.getOrNull()
                if (bmp != null) {
                    profileAvatarImg.setImageBitmap(bmp)
                    profileAvatarImg.visibility = View.VISIBLE
                    profileAvatarText.visibility = View.GONE
                } else {
                    profileAvatarImg.visibility = View.GONE
                    profileAvatarText.visibility = View.VISIBLE
                    profileAvatarText.text = display.take(1).uppercase()
                }
            }
            avatarUri.startsWith("file://") || avatarUri.startsWith("content://") -> {
                val bmp = runCatching {
                    contentResolver.openInputStream(Uri.parse(avatarUri))?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (bmp != null) {
                    profileAvatarImg.setImageBitmap(bmp)
                    profileAvatarImg.visibility = View.VISIBLE
                    profileAvatarText.visibility = View.GONE
                } else {
                    profileAvatarImg.visibility = View.GONE
                    profileAvatarText.visibility = View.VISIBLE
                    profileAvatarText.text = display.take(1).uppercase()
                }
            }
            preset != null -> {
                profileAvatarImg.visibility = View.GONE
                profileAvatarText.visibility = View.VISIBLE
                profileAvatarText.text = preset.glyph
                profileAvatarText.setTextColor(preset.fgHex)
                profileAvatarText.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    colors = intArrayOf(preset.bgTopHex, preset.bgBottomHex)
                    orientation = GradientDrawable.Orientation.TL_BR
                }
            }
            else -> {
                profileAvatarImg.visibility = View.GONE
                profileAvatarText.visibility = View.VISIBLE
                profileAvatarText.text = display.take(1).uppercase()
            }
        }
    }

    private fun updateUpdatesBadge() {
        val hasPending = RnaBackgroundUpdateManager.pendingUpdate.value != null
        updatesBadge.visibility = if (!BuildConfig.IS_FDROID && (hasPending || latestUpdateAvailable)) View.VISIBLE else View.GONE
    }

    private fun updateSleepTimerPill() {
        val endMs = UltraLauncherPrefs.readSleepTimerEndMs(prefs)
        if (endMs <= 0L) {
            sleepTimerPill.visibility = View.GONE
            return
        }
        val remMs = endMs - System.currentTimeMillis()
        if (remMs <= 0L) {
            UltraLauncherPrefs.writeSleepTimerEndMs(prefs, 0L)
            sleepTimerPill.visibility = View.GONE
            showAmbientOverlay()
            return
        }
        val remMin = ((remMs + 59_999L) / 60_000L).toInt()
        sleepTimerPill.text = "${remMin}m"
        sleepTimerPill.visibility = View.VISIBLE
    }

    private fun checkAmbientIdle() {
        if (ambientShowing) return
        val idleMins = prefs.getInt(KEY_CONTROL_AMBIENT_IDLE_MINUTES, 0)
        if (idleMins <= 0) return
        val elapsed = System.currentTimeMillis() - lastUserInteractionMs
        if (elapsed >= idleMins * 60_000L) {
            showAmbientOverlay()
        }
    }

    private fun getHiddenPackages(): Set<String> =
        UltraLauncherPrefs.readHiddenPackages(prefs)

    private fun setHiddenPackage(pkg: String, hidden: Boolean) {
        val next = getHiddenPackages().toMutableSet()
        if (hidden) next.add(pkg) else next.remove(pkg)
        UltraLauncherPrefs.writeHiddenPackages(prefs, next)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val url = intent.getStringExtra(MainActivity.EXTRA_OPEN_TV_BROWSER_URL)
            ?: intent.data?.toString()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (!url.isNullOrBlank()) {
            switchTab(2)
            browserController.openUrl(url)
            return
        }
        if (intent.getBooleanExtra(MainActivity.EXTRA_RESET_TO_HOME_TAB, false)) {
            switchTab(0)
        }
    }

    private fun loadAppsAsync() {
        scope.launch {
            val hidden = getHiddenPackages()
            val (newCustomMap, loaded) = withContext(Dispatchers.IO) {
                val repo = (application as? RnaApplication)?.repository
                val rnaApps = repo?.let { runCatching { it.allApps.first() }.getOrDefault(emptyList()) }.orEmpty()
                val customs = repo?.let { runCatching { it.allTvCustomizations.first() }.getOrDefault(emptyList()) }.orEmpty()
                val localCustomMap = customs.associateBy { it.packageName }

                val pm = packageManager
                val seenPkgs = HashSet<String>()
                val items = mutableListOf<UltraAppItem>()

                rnaApps.filter { it.isInstalled && it.isTvEnabled }.forEach { app ->
                    val c = localCustomMap[app.packageName]
                    items.add(
                        UltraAppItem(
                            key = "rna:${app.id}",
                            packageName = app.packageName,
                            title = c?.customTitle?.takeIf { it.isNotBlank() } ?: app.title,
                            isRnaApp = true,
                            rnaApp = app,
                            isFavorite = c?.isFavorite ?: app.isTvFavorite,
                            favoriteOrder = c?.favoriteOrder ?: app.favoriteOrder,
                            allAppsOrder = c?.allAppsOrder ?: app.allAppsOrder,
                            lastUsedMs = recentTimestamps[app.packageName] ?: app.lastLaunchedAt,
                            isHidden = hidden.contains(app.packageName)
                        )
                    )
                    seenPkgs.add(app.packageName)
                }

                val resolveInfos = buildList {
                    addAll(pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0))
                    addAll(pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
                }
                for (ri in resolveInfos) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (pkg == packageName || !seenPkgs.add(pkg)) continue
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    val c = localCustomMap[pkg]
                    items.add(
                        UltraAppItem(
                            key = "pkg:$pkg",
                            packageName = pkg,
                            title = c?.customTitle?.takeIf { it.isNotBlank() } ?: label,
                            isRnaApp = false,
                            isFavorite = c?.isFavorite ?: false,
                            favoriteOrder = c?.favoriteOrder ?: 100,
                            allAppsOrder = c?.allAppsOrder ?: 100,
                            lastUsedMs = recentTimestamps[pkg] ?: 0L,
                            isHidden = hidden.contains(pkg)
                        )
                    )
                }
                localCustomMap to items.sortedWith(compareBy({ it.allAppsOrder }, { it.title.lowercase(Locale.getDefault()) }))
            }

            customMap = newCustomMap
            allApps = loaded
            val visible = loaded.filterNot { it.isHidden }
            favoriteApps = visible.filter { it.isFavorite }.sortedBy { it.favoriteOrder }
                .ifEmpty { visible.take(8) }
            recentApps = visible.filter { it.lastUsedMs > 0L }.sortedByDescending { it.lastUsedMs }.take(10)

            if (TvSmartRecommendationsEngine.isEnabled(this@UltraLiteLauncherActivity)) {
                val topPkgs = TvScreenTimeEngine.getTopPackagesForTimeOfDay(
                    this@UltraLiteLauncherActivity,
                    TvDayTimeBucket.current(),
                    limit = 5
                )
                smartApps = topPkgs.mapNotNull { p -> visible.firstOrNull { it.packageName.equals(p, true) } }
                    .ifEmpty { favoriteApps.take(5) }
            } else {
                smartApps = emptyList()
            }

            homeController.updateData(favoriteApps, recentApps, smartApps, continuePrograms)
            appsController.updateData(loaded)
        }
    }

    private fun loadContinueWatchingAsync() {
        scope.launch {
            continuePrograms = TvWatchNextHelper.loadRealPlayNextPrograms(this@UltraLiteLauncherActivity)
            homeController.updateData(favoriteApps, recentApps, smartApps, continuePrograms)
        }
    }

    private fun toggleFavorite(item: UltraAppItem) {
        scope.launch {
            val repo = (application as RnaApplication).repository
            val existing = customMap[item.packageName]
            val updated = (existing ?: TvAppCustomEntity(packageName = item.packageName)).copy(
                isFavorite = !item.isFavorite
            )
            repo.upsertTvCustomization(updated)
            loadAppsAsync()
        }
    }

    private fun persistFavoritesOrder(ordered: List<UltraAppItem>) {
        scope.launch {
            val repo = (application as RnaApplication).repository
            ordered.forEachIndexed { idx, item ->
                if (item.virtualAction != UltraVirtualAction.NONE) return@forEachIndexed
                val existing = customMap[item.packageName]
                val updated = (existing ?: TvAppCustomEntity(packageName = item.packageName)).copy(
                    isFavorite = true,
                    favoriteOrder = idx
                )
                repo.upsertTvCustomization(updated)
            }
            loadAppsAsync()
        }
    }

    private fun launchApp(item: UltraAppItem) {
        when (item.virtualAction) {
            UltraVirtualAction.RNA_AI -> {
                runCatching { startActivity(Intent(this, RnaAiActivity::class.java)) }
                return
            }
            UltraVirtualAction.FILE_EXPLORER -> {
                runCatching { startActivity(Intent(this, RnaFileExplorerActivity::class.java)) }
                return
            }
            UltraVirtualAction.SCREEN_TIME -> {
                UltraOverlaysAndDialogs.showScreenTimeSummary(this, allApps)
                return
            }
            UltraVirtualAction.ADB_TOOLS -> {
                runCatching { startActivity(Intent(this, RnaAdbToolsActivity::class.java)) }
                return
            }
            UltraVirtualAction.HELP_DOCS -> {
                switchTab(2)
                browserController.openUrl("https://frosty-sys.github.io/rnatv/help/")
                return
            }
            UltraVirtualAction.NONE -> Unit
        }

        recordAppLaunched(item.packageName)
        if (item.isRnaApp && item.rnaApp != null) {
            val intent = Intent(this, WebContainerActivity::class.java).apply {
                WebContainerActivity.markInternalIntent(this)
                putExtra(WebContainerActivity.EXTRA_APP_ID, item.rnaApp.id)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            }
            runCatching { startActivity(intent) }
            return
        }
        val launchIntent = packageManager.getLeanbackLaunchIntentForPackage(item.packageName)
            ?: packageManager.getLaunchIntentForPackage(item.packageName)
        if (launchIntent != null) {
            RnaUpdateManager.applyPluginLaunchExtrasIfNeeded(launchIntent, item.packageName)
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(launchIntent) }
        } else {
            Toast.makeText(this, "Cannot launch ${item.title}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openYoutubeSearch(query: String) {
        val encoded = URLEncoder.encode(query, "UTF-8")
        switchTab(2)
        browserController.openUrl("https://www.youtube.com/results?search_query=$encoded")
    }

    private fun routeBackToComposeLauncher() {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_FORCE_COMPOSE_LAUNCHER, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun loadRecentTimestamps() {
        val raw = prefs.getString(MainViewModel.KEY_RECENT_APPS_TIMESTAMPS_JSON, null) ?: return
        runCatching {
            val obj = JSONObject(raw)
            val map = HashMap<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optLong(k, 0L)
                if (v > 0L) map[k] = v
            }
            recentTimestamps = map
        }
    }

    private fun recordAppLaunched(pkg: String) {
        val now = System.currentTimeMillis()
        val updated = HashMap(recentTimestamps)
        updated[pkg] = now
        recentTimestamps = updated
        val json = JSONObject()
        updated.forEach { (k, v) -> json.put(k, v) }
        prefs.edit().putString(MainViewModel.KEY_RECENT_APPS_TIMESTAMPS_JSON, json.toString()).apply()
    }

    private fun registerUpdateNetworkCallback() {
        if (BuildConfig.IS_FDROID || updateNetCallbackRegistered) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            updateConnectivityManager = cm
            val req = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
            cm.registerNetworkCallback(req, updateNetCallback)
            updateNetCallbackRegistered = true
        }
    }

    private fun unregisterUpdateNetworkCallback() {
        if (!updateNetCallbackRegistered) return
        runCatching { updateConnectivityManager?.unregisterNetworkCallback(updateNetCallback) }
        updateNetCallbackRegistered = false
        updateConnectivityManager = null
    }

    private fun createStyledUpdateDialog(
        title: String,
        message: String,
        cancelable: Boolean,
        buttons: List<Pair<String, () -> Unit>>
    ): Dialog {
        val dlg = Dialog(this, R.style.UltraDialogTheme)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.setCancelable(cancelable)
        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(ultraColor(R.color.ultra_scrim_modal))
            if (cancelable) setOnClickListener { dlg.dismiss() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ultraColor(R.color.ultra_dialog_surface))
                cornerRadius = 28f * resources.displayMetrics.density
                setStroke((1.5f * resources.displayMetrics.density).toInt(), Color.argb(56, 255, 255, 255))
            }
            setPadding(dpPx(24), dpPx(22), dpPx(24), dpPx(20))
            isClickable = true
        }
        panel.addView(TextView(this).apply {
            text = title
            setTextColor(ultraColor(R.color.ultra_on_surface))
            textSize = 19f
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(this@UltraLiteLauncherActivity, bold = true)
            setPadding(0, 0, 0, dpPx(10))
        })
        panel.addView(TextView(this).apply {
            text = message
            setTextColor(ultraColor(R.color.ultra_on_surface_variant))
            textSize = 13.5f
            setLineSpacing(0f, 1.28f)
            setPadding(0, 0, 0, dpPx(18))
        })
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        var lastBtn: View? = null
        buttons.forEachIndexed { idx, (label, action) ->
            val btn = TextView(this).apply {
                text = label
                setTextColor(ultraColor(R.color.ultra_on_surface))
                textSize = 13f
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.ultra_pill_selector)
                setPadding(dpPx(16), dpPx(10), dpPx(16), dpPx(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dpPx(40)
                ).apply { if (idx < buttons.lastIndex) marginEnd = dpPx(8) }
                setOnFocusChangeListener { v, f ->
                    (v as TextView).setTextColor(if (f) ultraColor(R.color.ultra_on_focus_white) else ultraColor(R.color.ultra_on_surface))
                    UltraMotionEngine.animateFocusScale(v, f, 1.04f)
                }
                setOnClickListener {
                    dlg.dismiss()
                    action()
                }
            }
            lastBtn = btn
            btnRow.addView(btn)
        }
        panel.addView(btnRow)
        backdrop.addView(panel, FrameLayout.LayoutParams(dpPx(480), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        dlg.setContentView(backdrop)
        dlg.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        dlg.setOnShowListener {
            UltraMotionEngine.animateModalPopIn(panel)
            lastBtn?.post { lastBtn?.requestFocus() }
        }
        UltraFontApplier.applyRecursively(panel)
        return dlg
    }

    private fun checkPendingBackgroundUpdate() {
        if (BuildConfig.IS_FDROID || isFinishing || isDestroyed) return
        if (updateDialog?.isShowing == true) return
        RnaBackgroundUpdateManager.reloadPendingFromPrefs(this)
        updateUpdatesBadge()
        val pending = RnaBackgroundUpdateManager.pendingUpdate.value ?: return
        val isFail = pending.isChecksumFailed
        val isHashMismatch = isFail && pending.expectedSha.isNotBlank() && pending.actualSha.isNotBlank()
        val title = when {
            isHashMismatch -> "SHA-256 verification failed"
            isFail -> "SHA-256 checksum unavailable"
            else -> "${pending.displayTarget}${if (pending.version.isNotBlank()) " v${pending.version}" else ""} ready"
        }
        val message = if (isFail) {
            when {
                isHashMismatch -> "Expected: ${pending.expectedSha.take(16)}…\nGot: ${pending.actualSha.take(16)}…"
                pending.reason.isNotBlank() -> pending.reason
                else -> pending.apkFile.name
            }
        } else {
            pending.apkFile.name
        }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions += "Cancel" to {
            RnaBackgroundUpdateManager.cancelPendingUpdate(this, deleteFile = true)
            updateUpdatesBadge()
        }
        if (isFail) {
            actions += "Retry Download" to {
                RnaBackgroundUpdateManager.cancelPendingUpdate(this, deleteFile = true)
                updateUpdatesBadge()
                showUpdatesDrawer()
            }
            // SECURITY: Allow Install Anyway STRICTLY when expectedSha is blank (checksum unavailable),
            // NEVER on an actual SHA-256 hash mismatch.
            if (pending.expectedSha.isBlank()) {
                actions += "Install Anyway" to {
                    RnaBackgroundUpdateManager.installPendingUpdate(this)
                    updateUpdatesBadge()
                }
            }
        } else {
            actions += "Install" to {
                RnaBackgroundUpdateManager.installPendingUpdate(this)
                updateUpdatesBadge()
            }
        }
        updateDialog = createStyledUpdateDialog(title, message, cancelable = false, buttons = actions).also { it.show() }
    }

    private fun scheduleUpdateCheck() {
        if (BuildConfig.IS_FDROID || updateCheckRunning) return
        if (!RnaUpdateManager.isUpdateRemindersEnabled(this)) return
        if (updateDialog?.isShowing == true) return
        updateCheckRunning = true
        scope.launch {
            try {
                delay(2_000L)
                if (isFinishing || isDestroyed) return@launch
                val latest = RnaUpdateManager.fetchLatestUpdateInfo(this@UltraLiteLauncherActivity)
                latestUpdateAvailable = latest != null && latest.isNewerThanInstalled
                updateUpdatesBadge()
                if (latest != null && RnaUpdateManager.shouldShowUpdateReminder(this@UltraLiteLauncherActivity, latest)) {
                    val summary = RnaUpdateManager.toPlainSummaryText(latest.firstSentence)
                    updateDialog = createStyledUpdateDialog(
                        title = "Update Available (v${latest.remoteVersionNormalized})",
                        message = summary,
                        cancelable = true,
                        buttons = listOf(
                            "Later" to {
                                RnaUpdateManager.recordRemindMeLater(this@UltraLiteLauncherActivity, latest.remoteVersionNormalized)
                            },
                            "Download Update" to {
                                val fallback = RnaUnifiedApkDownloader.buildReleaseApkFallbackUrl(latest.remoteVersionNormalized)
                                val primary = latest.apkDownloadUrl.ifBlank { fallback }
                                RnaBackgroundUpdateManager.startTvUpdateDownload(
                                    context = this@UltraLiteLauncherActivity,
                                    primaryUrl = primary,
                                    fallbackUrl = if (primary != fallback) fallback else null,
                                    targetFileName = latest.apkAssetName.ifBlank { "RNA-v${latest.remoteVersionNormalized}-github.apk" },
                                    versionLabel = latest.remoteVersionRaw,
                                    expectedSha256Hint = latest.expectedSha256,
                                    checksumsUrlHint = latest.checksumsUrl
                                )
                                showUpdatesDrawer()
                            }
                        )
                    ).also { it.show() }
                }
            } finally {
                updateCheckRunning = false
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showControlPanel()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (overlayHost.visibility == View.VISIBLE) {
                val dismiss = activeOverlayDismiss
                if (dismiss != null) {
                    activeOverlayDismiss = null
                    dismiss.invoke()
                } else {
                    overlayHost.removeAllViews()
                    overlayHost.visibility = View.GONE
                    ambientShowing = false
                    lastFocusedBeforeOverlay?.post { lastFocusedBeforeOverlay?.requestFocus() }
                }
                return true
            }
            if (homeController.exitMoveModeIfActive()) {
                return true
            }
            if (activeTab == 2 && browserController.canGoBack()) {
                browserController.goBack()
                return true
            }
            if (activeTab != 0) {
                switchTab(0)
                return true
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
