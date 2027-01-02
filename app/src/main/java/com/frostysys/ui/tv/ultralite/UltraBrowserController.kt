package com.frostysys.ui.tv.ultralite

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.http.SslError
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.frostysys.R
import com.frostysys.RnaHomeInterceptorService
import com.frostysys.WebContainerActivity
import com.frostysys.ui.tv.TvBrowserAdBlocker
import com.frostysys.ui.tv.TvBrowserBookmark
import com.frostysys.ui.tv.TvBrowserHistoryStore
import com.frostysys.ui.tv.TvBrowserTabState
import com.frostysys.ui.tv.TvBrowserTabsManager
import com.frostysys.ui.tv.TvProfilePersistenceStore
import com.frostysys.util.RnaWebSecurityPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lazy pure-Android-View Browser tab with 1:1 parity controls:
 * - Multi-tab switcher (up to TvBrowserTabsManager.MAX_TABS = 6) with sleepInactiveTabs
 * - Adblock, Private Mode (guards history recording), Force Dark, Desktop/Mobile UA, Page Zoom (-/+)
 * - Bookmarks picker/toggle & History modal reusing TvBrowserHistoryStore
 * - Reuses centralized RnaWebSecurityPolicy
 */
class UltraBrowserController(
    private val context: Context
) {
    private companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val PREFS_BROWSER_BOOKMARKS = "rna_tv_browser_prefs"
    }

    private var container: LinearLayout? = null
    private var webView: WebView? = null
    private var urlInput: EditText? = null
    private var adBtn: TextView? = null
    private var privateBtn: TextView? = null
    private var tabsBtn: TextView? = null
    private var darkBtn: TextView? = null
    private var uaBtn: TextView? = null
    private var zoomLabel: TextView? = null

    private var isPrivateMode: Boolean = false
    private var isForceDark: Boolean = false
    private var isDesktopMode: Boolean = false
    private var defaultUserAgent: String = ""
    private var pageZoomPercent: Int = 100
    private var tabs: List<TvBrowserTabState> = emptyList()
    private var activeTabId: String = ""
    @Volatile private var currentPageUrl: String = ""

    fun isCreated(): Boolean = container != null

    fun getFirstFocusable(): View? = urlInput ?: container?.let { findFirstFocusable(it) }

    private fun findFirstFocusable(view: View): View? {
        if (view.isFocusable && view.visibility == View.VISIBLE) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findFirstFocusable(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    fun canGoBack(): Boolean = webView?.canGoBack() == true
    fun goBack() { webView?.goBack() }
    fun onResume() { runCatching { webView?.onResume() } }
    fun onPause() { runCatching { webView?.onPause() } }

    @SuppressLint("SetJavaScriptEnabled")
    fun ensureView(): View {
        container?.let { return it }

        if (tabs.isEmpty()) {
            val loaded = TvBrowserTabsManager.loadInitialTabs(
                context = context,
                namespace = activeProfileId(),
                initialUrl = "https://duckduckgo.com"
            )
            tabs = loaded.first
            activeTabId = loaded.second
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.ultraColor(R.color.ultra_surface_dim))
            setPadding(context.dpPx(24), context.dpPx(6), context.dpPx(24), context.dpPx(12))
        }

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.ultra_capsule_bg)
            setPadding(context.dpPx(8), context.dpPx(6), context.dpPx(8), context.dpPx(6))
        }

        val backBtn = makeIconBtn(R.drawable.ic_ultra_back, "Back") {
            webView?.takeIf { it.canGoBack() }?.goBack()
        }
        val reloadBtn = makeTextBtn("↻") { webView?.reload() }
        val homeBtn = makeIconBtn(R.drawable.ic_ultra_home, "Home") {
            openUrl("https://duckduckgo.com")
        }

        val input = EditText(context).apply {
            hint = "Enter URL or search..."
            setHintTextColor(context.ultraColor(R.color.ultra_outline))
            setTextColor(context.ultraColor(R.color.ultra_on_surface))
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            textSize = 13f
            setPadding(context.dpPx(12), context.dpPx(4), context.dpPx(12), context.dpPx(4))
            setOnEditorActionListener { tv, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH) {
                    openUrl(tv.text?.toString().orEmpty())
                    true
                } else false
            }
        }
        urlInput = input

        val goBtn = makeTextBtn("Go") { openUrl(input.text?.toString().orEmpty()) }
        val tabsPill = makeTextBtn("Tabs (${tabs.size})") { showTabsDialog() }.also { tabsBtn = it }

        val shield = makeTextBtn(if (TvBrowserAdBlocker.isGlobalEnabled(context)) "Ad: ON" else "Ad: OFF") {
            val next = !TvBrowserAdBlocker.isGlobalEnabled(context)
            TvBrowserAdBlocker.setGlobalEnabled(context, next)
            adBtn?.text = if (next) "Ad: ON" else "Ad: OFF"
            webView?.reload()
        }.also { adBtn = it }

        val privToggle = makeTextBtn(if (isPrivateMode) "Priv: ON" else "Priv: OFF") {
            isPrivateMode = !isPrivateMode
            privateBtn?.text = if (isPrivateMode) "Priv: ON" else "Priv: OFF"
            privateBtn?.isSelected = isPrivateMode
            if (privateBtn?.isFocused != true) {
                privateBtn?.setTextColor(
                    if (isPrivateMode) context.ultraColor(R.color.ultra_primary)
                    else context.ultraColor(R.color.ultra_on_surface)
                )
            }
            TvBrowserHistoryStore.applyPrivateModeToWebView(webView, isPrivateMode)
        }.also { privateBtn = it }

        bar.addView(backBtn)
        bar.addView(reloadBtn)
        bar.addView(homeBtn)
        bar.addView(input, LinearLayout.LayoutParams(0, context.dpPx(38), 1f))
        bar.addView(goBtn)
        bar.addView(tabsPill)
        bar.addView(shield)
        bar.addView(privToggle)
        col.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = context.dpPx(8)
        })

        // Quick shortcuts + browser controls strip
        val quickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, context.dpPx(8))
        }
        listOf(
            "YouTube" to "https://www.youtube.com/tv",
            "DuckDuckGo" to "https://duckduckgo.com",
            "Wikipedia" to "https://www.wikipedia.org"
        ).forEach { (label, url) ->
            val chip = makeTextBtn(label) { openUrl(url) }
            (chip.layoutParams as LinearLayout.LayoutParams).marginEnd = context.dpPx(6)
            quickRow.addView(chip)
        }

        val darkToggle = makeTextBtn(if (isForceDark) "Dark: ON" else "Dark") {
            isForceDark = !isForceDark
            darkBtn?.text = if (isForceDark) "Dark: ON" else "Dark"
            darkBtn?.isSelected = isForceDark
            if (isForceDark) {
                runCatching { webView?.loadUrl(WebContainerActivity.CSS_FORCE_DARK) }
            } else {
                webView?.reload()
            }
        }.also { darkBtn = it }
        quickRow.addView(darkToggle)

        val desktopToggle = makeTextBtn(if (isDesktopMode) "Desktop" else "Mobile") {
            isDesktopMode = !isDesktopMode
            uaBtn?.text = if (isDesktopMode) "Desktop" else "Mobile"
            uaBtn?.isSelected = isDesktopMode
            webView?.settings?.userAgentString = if (isDesktopMode) DESKTOP_UA else defaultUserAgent.ifBlank { null }
            webView?.reload()
        }.also { uaBtn = it }
        quickRow.addView(desktopToggle)

        val zoomOutBtn = makeTextBtn("−") {
            pageZoomPercent = (pageZoomPercent - 15).coerceAtLeast(75)
            webView?.settings?.textZoom = pageZoomPercent
            zoomLabel?.text = "${pageZoomPercent}%"
        }
        val zText = TextView(context).apply {
            text = "${pageZoomPercent}%"
            setTextColor(context.ultraColor(R.color.ultra_outline))
            textSize = 11.5f
            tag = "font_mono"
            setPadding(context.dpPx(6), 0, context.dpPx(4), 0)
        }.also { zoomLabel = it }
        val zoomInBtn = makeTextBtn("+") {
            pageZoomPercent = (pageZoomPercent + 15).coerceAtMost(175)
            webView?.settings?.textZoom = pageZoomPercent
            zoomLabel?.text = "${pageZoomPercent}%"
        }
        quickRow.addView(zoomOutBtn)
        quickRow.addView(zText)
        quickRow.addView(zoomInBtn)

        val bookmarksBtn = makeTextBtn("Bookmarks") { showBookmarksDialog() }
        val historyBtn = makeTextBtn("History") { showHistoryDialog() }
        quickRow.addView(bookmarksBtn)
        quickRow.addView(historyBtn)
        col.addView(quickRow)

        val startUrl = tabs.firstOrNull { it.id == activeTabId }?.url?.ifBlank { "https://duckduckgo.com" }
            ?: "https://duckduckgo.com"

        val wv: WebView? = runCatching {
            WebView(context).apply {
                setBackgroundColor(Color.BLACK)
                RnaWebSecurityPolicy.configureWebView(
                    webView = this,
                    loadWithOverviewMode = true,
                    useWideViewPort = true,
                    cacheMode = if (isPrivateMode) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                )
                defaultUserAgent = settings.userAgentString.orEmpty()
                settings.textZoom = pageZoomPercent
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        if (!url.isNullOrBlank()) {
                            currentPageUrl = url
                            urlInput?.setText(url)
                            updateActiveTabSnapshot(url, view?.title)
                        }
                    }

                    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                        RnaWebSecurityPolicy.handleSslError(handler)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val target = request?.url?.toString().orEmpty()
                        if (RnaWebSecurityPolicy.isAllowedWebNavigation(
                                url = target,
                                allowVirtualOrigin = false
                            )
                        ) {
                            return false
                        }
                        val safeIntent = RnaWebSecurityPolicy.parseSafeExternalIntent(context, target)
                        if (safeIntent != null) {
                            runCatching { context.startActivity(safeIntent) }
                            return true
                        }
                        if (target.startsWith("intent://", ignoreCase = true)) {
                            val fallbackUrl = RnaWebSecurityPolicy.extractSafeBrowserFallbackUrl(target)
                            if (!fallbackUrl.isNullOrBlank()) {
                                view?.loadUrl(fallbackUrl)
                            }
                        }
                        return true
                    }

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val reqUrl = request?.url?.toString().orEmpty()
                        val pageUrl = currentPageUrl.ifBlank { reqUrl }
                        if (reqUrl.isNotEmpty() &&
                            runCatching {
                                TvBrowserAdBlocker.isActiveForSite(context, pageUrl) &&
                                    TvBrowserAdBlocker.isAdOrTrackerUrl(reqUrl)
                            }.getOrDefault(false)
                        ) {
                            return TvBrowserAdBlocker.emptyBlockedResponse()
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (!url.isNullOrBlank()) {
                            currentPageUrl = url
                            urlInput?.setText(url)
                            updateActiveTabSnapshot(url, view?.title)
                            if (!isPrivateMode) {
                                runCatching {
                                    TvBrowserHistoryStore.recordVisit(context, activeProfileId(), url, view?.title ?: url)
                                }
                            }
                        }
                        if (isForceDark) {
                            runCatching { view?.loadUrl(WebContainerActivity.CSS_FORCE_DARK) }
                        }
                        runCatching {
                            TvBrowserAdBlocker.injectCookieAndNagAutoDismissIfEnabled(context, view, url)
                        }
                    }
                }
                currentPageUrl = startUrl
                loadUrl(startUrl)
            }
        }.getOrNull()

        if (wv != null) {
            webView = wv
            col.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            val fallback = TextView(context).apply {
                text = "Browser is unavailable on this device (WebView missing or disabled)."
                setTextColor(context.ultraColor(R.color.ultra_on_surface_variant))
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(context.dpPx(24), context.dpPx(32), context.dpPx(24), context.dpPx(32))
            }
            col.addView(fallback, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        container = col
        UltraFontApplier.applyRecursively(col)
        return col
    }

    fun openUrl(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val target = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://duckduckgo.com/?q=${URLEncoder.encode(trimmed, "UTF-8")}"
        }
        ensureView()
        webView?.loadUrl(target)
        urlInput?.setText(target)
        updateActiveTabSnapshot(target, null)
    }

    fun destroy() {
        if (isPrivateMode) {
            TvBrowserHistoryStore.applyPrivateModeToWebView(webView, isPrivate = true)
        }
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            runCatching { wv.stopLoading() }
            runCatching { wv.clearHistory() }
            runCatching { wv.destroy() }
        }
        webView = null
        container = null
    }

    private fun activeProfileId(): String {
        val prefs = context.getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        return TvProfilePersistenceStore.readActiveProfileIdWithFallback(prefs)
    }

    private fun updateActiveTabSnapshot(url: String, title: String?) {
        tabs = tabs.map { t ->
            if (t.id == activeTabId) {
                t.copy(
                    url = url,
                    title = title?.takeIf { it.isNotBlank() } ?: t.title,
                    isPrivate = isPrivateMode,
                    lastActiveMs = System.currentTimeMillis()
                )
            } else t
        }
        tabsBtn?.text = "Tabs (${tabs.size})"
    }

    private fun showTabsDialog() {
        val (dlg, panel) = createOverlayModal("Tabs (${tabs.size}/${TvBrowserTabsManager.MAX_TABS})")
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        tabs.forEach { tab ->
            val isActive = tab.id == activeTabId
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.ultra_card_selector)
                setPadding(context.dpPx(14), context.dpPx(10), context.dpPx(10), context.dpPx(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = context.dpPx(6) }
            }
            val selectBtn = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    activeTabId = tab.id
                    tabs = TvBrowserTabsManager.sleepInactiveTabs(tabs, activeTabId)
                    openUrl(tab.url)
                    dlg.dismiss()
                }
            }
            selectBtn.addView(TextView(context).apply {
                text = (if (isActive) "● " else "") + tab.title.ifBlank { tab.url }
                setTextColor(if (isActive) context.ultraColor(R.color.ultra_primary) else context.ultraColor(R.color.ultra_on_surface))
                textSize = 13.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            selectBtn.addView(TextView(context).apply {
                text = tab.url
                setTextColor(context.ultraColor(R.color.ultra_outline))
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(selectBtn)
            if (tabs.size > 1) {
                row.addView(makeTextBtn("✕") {
                    tabs = tabs.filterNot { it.id == tab.id }
                    if (activeTabId == tab.id) {
                        activeTabId = tabs.first().id
                        openUrl(tabs.first().url)
                    }
                    tabsBtn?.text = "Tabs (${tabs.size})"
                    dlg.dismiss()
                    showTabsDialog()
                })
            }
            list.addView(row)
        }

        val scroll = ScrollView(context).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dpPx(260))
        }
        panel.addView(scroll)

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, context.dpPx(12), 0, 0)
        }
        if (tabs.size < TvBrowserTabsManager.MAX_TABS) {
            footer.addView(makeTextBtn("+ New Tab") {
                val created = TvBrowserTabState(url = "https://duckduckgo.com", title = "New Tab", isPrivate = isPrivateMode)
                tabs = TvBrowserTabsManager.sleepInactiveTabs(tabs + created, created.id)
                activeTabId = created.id
                tabsBtn?.text = "Tabs (${tabs.size})"
                openUrl(created.url)
                dlg.dismiss()
            })
        }
        footer.addView(makeTextBtn("Close") { dlg.dismiss() })
        panel.addView(footer)
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
    }

    private fun showBookmarksDialog() {
        val prefs = context.getSharedPreferences(PREFS_BROWSER_BOOKMARKS, Context.MODE_PRIVATE)
        val pid = activeProfileId()
        val key = "bookmarks_$pid"
        val current = loadBookmarks(prefs, key).toMutableList()

        val (dlg, panel) = createOverlayModal("Bookmarks")
        val currUrl = currentPageUrl.trim()
        if (currUrl.startsWith("http")) {
            val isSaved = current.any { it.url.equals(currUrl, ignoreCase = true) }
            val toggleBtn = makeTextBtn(if (isSaved) "Remove Current Page" else "+ Bookmark Current Page") {
                if (isSaved) {
                    current.removeAll { it.url.equals(currUrl, ignoreCase = true) }
                } else {
                    current.add(0, TvBrowserBookmark(webView?.title?.ifBlank { currUrl } ?: currUrl, currUrl))
                }
                saveBookmarks(prefs, key, current)
                dlg.dismiss()
                showBookmarksDialog()
            }
            (toggleBtn.layoutParams as LinearLayout.LayoutParams).bottomMargin = context.dpPx(10)
            panel.addView(toggleBtn)
        }

        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        current.forEach { bm ->
            val row = makeTextBtn("${bm.title}  •  ${bm.url}") {
                openUrl(bm.url)
                dlg.dismiss()
            }.apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    context.dpPx(44)
                ).apply { bottomMargin = context.dpPx(6) }
            }
            list.addView(row)
        }
        val scroll = ScrollView(context).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dpPx(260))
        }
        panel.addView(scroll)
        panel.addView(makeTextBtn("Close") { dlg.dismiss() })
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
    }

    private fun showHistoryDialog() {
        val pid = activeProfileId()
        val entries = TvBrowserHistoryStore.loadHistory(context, pid)
        val (dlg, panel) = createOverlayModal("History")
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
        if (entries.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "No history recorded"
                setTextColor(context.ultraColor(R.color.ultra_outline))
                textSize = 13f
                setPadding(context.dpPx(8), context.dpPx(12), context.dpPx(8), context.dpPx(12))
            })
        } else {
            entries.take(30).forEach { entry ->
                val row = makeTextBtn("${entry.title}  •  ${fmt.format(Date(entry.visitedAt))}") {
                    openUrl(entry.url)
                    dlg.dismiss()
                }.apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        context.dpPx(44)
                    ).apply { bottomMargin = context.dpPx(6) }
                }
                list.addView(row)
            }
        }
        val scroll = ScrollView(context).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dpPx(260))
        }
        panel.addView(scroll)

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, context.dpPx(12), 0, 0)
        }
        if (entries.isNotEmpty()) {
            footer.addView(makeTextBtn("Clear All") {
                TvBrowserHistoryStore.clearAll(context, pid)
                Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
                dlg.dismiss()
            })
        }
        footer.addView(makeTextBtn("Close") { dlg.dismiss() })
        panel.addView(footer)
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
    }

    private fun createOverlayModal(title: String): Pair<Dialog, LinearLayout> {
        val dlg = Dialog(context, R.style.UltraDialogTheme)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(context.ultraColor(R.color.ultra_scrim_modal))
            setOnClickListener { dlg.dismiss() }
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(context.ultraColor(R.color.ultra_dialog_surface))
                cornerRadius = 28f * context.resources.displayMetrics.density
                setStroke((1.5f * context.resources.displayMetrics.density).toInt(), Color.argb(56, 255, 255, 255))
            }
            setPadding(context.dpPx(22), context.dpPx(20), context.dpPx(22), context.dpPx(18))
            isClickable = true
        }
        panel.addView(TextView(context).apply {
            text = title
            setTextColor(context.ultraColor(R.color.ultra_on_surface))
            textSize = 19f
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(context, bold = true)
            setPadding(0, 0, 0, context.dpPx(12))
        })
        backdrop.addView(panel, FrameLayout.LayoutParams(context.dpPx(540), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        dlg.setContentView(backdrop)
        dlg.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        dlg.setOnShowListener { UltraMotionEngine.animateModalPopIn(panel) }
        return dlg to panel
    }

    private fun loadBookmarks(prefs: android.content.SharedPreferences, key: String): List<TvBrowserBookmark> {
        val raw = prefs.getString(key, null)
        if (raw.isNullOrBlank()) {
            return listOf(
                TvBrowserBookmark("DuckDuckGo", "https://duckduckgo.com"),
                TvBrowserBookmark("YouTube", "https://www.youtube.com/tv"),
                TvBrowserBookmark("Wikipedia", "https://www.wikipedia.org"),
                TvBrowserBookmark("GitHub", "https://github.com/frosty-sys/rnatv")
            )
        }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                TvBrowserBookmark(
                    title = obj.optString("title", "Site"),
                    url = obj.optString("url", "https://duckduckgo.com")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveBookmarks(prefs: android.content.SharedPreferences, key: String, list: List<TvBrowserBookmark>) {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("title", b.title)
                put("url", b.url)
            })
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun makeIconBtn(resId: Int, desc: String, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(resId)
            contentDescription = desc
            isFocusable = true
            isClickable = true
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setColorFilter(context.ultraColor(R.color.ultra_on_surface))
            setBackgroundResource(R.drawable.ultra_capsule_btn_selector)
            setPadding(context.dpPx(8), context.dpPx(8), context.dpPx(8), context.dpPx(8))
            layoutParams = LinearLayout.LayoutParams(context.dpPx(38), context.dpPx(36)).apply {
                marginEnd = context.dpPx(4)
            }
            setOnFocusChangeListener { v, f -> applyUltraCapsuleFocusStyle(v, f) }
            setOnClickListener { onClick() }
        }

    private fun makeTextBtn(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(context.ultraColor(R.color.ultra_on_surface))
            textSize = 12f
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(context, bold = true)
            setBackgroundResource(R.drawable.ultra_capsule_btn_selector)
            setPadding(context.dpPx(12), context.dpPx(6), context.dpPx(12), context.dpPx(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, context.dpPx(36)).apply {
                marginStart = context.dpPx(4)
            }
            setOnFocusChangeListener { v, f ->
                applyUltraCapsuleFocusStyle(v, f, isSelected = isSelected)
            }
            setOnClickListener { onClick() }
        }
}
