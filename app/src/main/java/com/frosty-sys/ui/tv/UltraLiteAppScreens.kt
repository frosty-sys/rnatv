package com.frostysys.ui.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.frostysys.ui.theme.AmberAccent
import com.frostysys.ui.theme.BodyFontFamily
import com.frostysys.ui.theme.CoralAccent
import com.frostysys.ui.theme.CyanPrimary
import com.frostysys.ui.theme.DisplayFontFamily
import com.frostysys.ui.theme.EmeraldSuccess
import com.frostysys.ui.theme.MonoFontFamily
import com.frostysys.ui.theme.VioletSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

// Dedicated pure-Foundation obsidian palette for Ultra Performance screens.
// Zero Material 3 Surface/Card/Button/Switch wrappers, zero elevation shadows, zero gradient shaders.
private val UltraBg = Color(0xFF070A12)
private val UltraPanel = Color(0xFF101522)
private val UltraPanelAlt = Color(0xFF171E30)
private val UltraBorder = Color(0xFF263046)
private val UltraText = Color(0xFFF4F6FB)
private val UltraTextMuted = Color(0xFF94A3B8)
private val UltraDarkText = Color(0xFF070A12)
private val UltraShape = RoundedCornerShape(10.dp)
private val UltraCardShape = RoundedCornerShape(12.dp)

@Composable
private fun UltraTextLabel(
    text: String,
    color: Color = UltraText,
    fontSize: Float = 13.5f,
    fontWeight: FontWeight = FontWeight.Medium,
    useDisplay: Boolean = false,
    useMono: Boolean = false,
    maxLines: Int = 1,
    modifier: Modifier = Modifier
) {
    BasicText(
        text = text,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            color = color,
            fontSize = fontSize.sp,
            fontWeight = fontWeight,
            fontFamily = when {
                useMono -> MonoFontFamily
                useDisplay -> DisplayFontFamily
                else -> BodyFontFamily
            }
        ),
        modifier = modifier
    )
}

@Composable
private fun UltraFlatIconBtn(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    accent: Color = CyanPrimary,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    testTag: String
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .ultraGpuFocusScale(focused, 1.04f)
            .size(40.dp)
            .clip(UltraShape)
            .background(
                when {
                    focused -> Color.White
                    active -> accent
                    else -> UltraPanelAlt
                }
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) accent else UltraBorder,
                shape = UltraShape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused || active) UltraDarkText else UltraText,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun UltraFlatPillBtn(
    label: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    accent: Color = CyanPrimary,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    testTag: String
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .ultraGpuFocusScale(focused, 1.03f)
            .height(40.dp)
            .clip(UltraShape)
            .background(
                when {
                    focused -> Color.White
                    selected -> accent
                    else -> UltraPanelAlt
                }
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) accent else if (selected) accent else UltraBorder,
                shape = UltraShape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (focused || selected) UltraDarkText else accent,
                modifier = Modifier.size(17.dp)
            )
        }
        UltraTextLabel(
            text = label,
            color = if (focused || selected) UltraDarkText else UltraText,
            fontSize = 13f,
            fontWeight = FontWeight.Bold,
            useDisplay = true
        )
    }
}

// =============================================================================
// 1. ULTRA PERFORMANCE BROWSER TAB (Zero M3 chrome, fast hardware WebView)
// =============================================================================

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun UltraLiteBrowserTab(
    initialUrl: String,
    isFullScreen: Boolean,
    onToggleFullScreen: (Boolean) -> Unit,
    launcherTopBarFocusRequester: FocusRequester,
    firstToolbarFocusRequester: FocusRequester,
    onExitToHomeTab: () -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val startUrl = remember(initialUrl) {
        initialUrl.trim().ifBlank { "https://www.google.com" }
    }
    var urlInput by remember(startUrl) { mutableStateOf(startUrl) }
    var activeUrl by remember(startUrl) { mutableStateOf(startUrl) }
    var isLoading by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun navigateTo(raw: String) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return
        val resolved = when {
            cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) -> cleaned
            cleaned.contains('.') && !cleaned.contains(' ') -> "https://$cleaned"
            else -> "https://www.google.com/search?q=${Uri.encode(cleaned)}"
        }
        urlInput = resolved
        activeUrl = resolved
        webViewRef?.loadUrl(resolved)
        keyboardController?.hide()
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else if (isFullScreen) {
            onToggleFullScreen(false)
        } else {
            onExitToHomeTab()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(UltraBg)
            .testTag("ultra_lite_browser_root")
    ) {
        if (!isFullScreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(UltraPanel)
                    .border(1.dp, UltraBorder)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                            runCatching { launcherTopBarFocusRequester.requestFocus() }.isSuccess
                        } else false
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UltraFlatIconBtn(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    onClick = { webViewRef?.takeIf { it.canGoBack() }?.goBack() },
                    modifier = Modifier.focusRequester(firstToolbarFocusRequester),
                    testTag = "ultra_browser_back"
                )
                UltraFlatIconBtn(
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Forward",
                    onClick = { webViewRef?.takeIf { it.canGoForward() }?.goForward() },
                    testTag = "ultra_browser_forward"
                )
                UltraFlatIconBtn(
                    icon = Icons.Default.Refresh,
                    contentDescription = "Reload",
                    onClick = { webViewRef?.reload() },
                    testTag = "ultra_browser_reload"
                )
                UltraFlatIconBtn(
                    icon = Icons.Default.Home,
                    contentDescription = "Home",
                    onClick = { navigateTo("https://www.google.com") },
                    testTag = "ultra_browser_home"
                )

                var addrFocused by remember { mutableStateOf(false) }
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(UltraShape)
                        .background(UltraBg)
                        .border(
                            width = if (addrFocused) 2.dp else 1.dp,
                            color = if (addrFocused) CyanPrimary else UltraBorder,
                            shape = UltraShape
                        )
                        .padding(horizontal = 12.dp)
                ) {
                    BasicTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        cursorBrush = SolidColor(CyanPrimary),
                        textStyle = TextStyle(
                            color = UltraText,
                            fontFamily = MonoFontFamily,
                            fontSize = 13.sp
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigateTo(urlInput) }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { addrFocused = it.isFocused }
                            .testTag("ultra_browser_url_input")
                    )
                }

                UltraFlatIconBtn(
                    icon = Icons.Default.Fullscreen,
                    contentDescription = "Fullscreen",
                    onClick = { onToggleFullScreen(true) },
                    testTag = "ultra_browser_fullscreen"
                )
                UltraFlatIconBtn(
                    icon = Icons.Default.Close,
                    contentDescription = "Exit Browser",
                    accent = CoralAccent,
                    onClick = onExitToHomeTab,
                    testTag = "ultra_browser_exit"
                )
            }
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(CyanPrimary)
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(AndroidColor.parseColor("#070A12"))
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = false
                            displayZoomControls = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mediaPlaybackRequiresUserGesture = false
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                isLoading = true
                                if (!url.isNullOrBlank()) urlInput = url
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                if (!url.isNullOrBlank()) urlInput = url
                            }
                        }
                        webChromeClient = WebChromeClient()
                        loadUrl(activeUrl)
                        webViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            if (isFullScreen) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    UltraFlatIconBtn(
                        icon = Icons.Default.FullscreenExit,
                        contentDescription = "Exit Fullscreen",
                        onClick = { onToggleFullScreen(false) },
                        testTag = "ultra_browser_exit_fullscreen"
                    )
                }
            }
        }
    }
}

// =============================================================================
// 2. ULTRA PERFORMANCE RNA AI SCREEN (Pure Foundation, Zero M3 Expressive)
// =============================================================================

@Composable
internal fun UltraLiteRnaAiScreen(
    prefs: SharedPreferences,
    allApps: List<UnifiedLauncherApp>,
    initialTab: Int = 0,
    onLaunchAppByPackageOrName: (String) -> Unit,
    onOpenUrlInRnaBrowser: (String) -> Unit,
    onLaunchLiveVoiceAssistant: () -> Unit,
    onStartAutonomousAgentWithGoal: (String) -> Unit,
    onExitApp: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    var customSettings by remember { mutableStateOf(loadRnaAiSettings(prefs)) }
    var savedSessions by remember { mutableStateOf(loadRnaAiChatSessions(prefs)) }
    val historySyncVersion by RnaAiHistorySync.version.collectAsState()
    LaunchedEffect(historySyncVersion) {
        if (historySyncVersion > 0L) {
            savedSessions = loadRnaAiChatSessions(prefs)
        }
    }
    var activeSessionId by remember {
        mutableStateOf(savedSessions.firstOrNull()?.id ?: "chat_${System.currentTimeMillis()}")
    }
    var isIncognito by remember { mutableStateOf(false) }
    var incognitoMessages by remember { mutableStateOf<List<RnaAiChatMessage>>(emptyList()) }
    var activeSection by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var inputText by remember { mutableStateOf("") }
    var isThinking by remember { mutableStateOf(false) }
    var showHistoryPanel by remember { mutableStateOf(false) }
    var showFallbackManagerDialog by remember { mutableStateOf(false) }

    val routerConfigVersion by RnaFreeAiRouter.configVersion.collectAsState()
    val liveModelBadge by RnaFreeAiRouter.activeProviderAndModelBadge.collectAsState()
    val activeModelBadge = remember(routerConfigVersion, liveModelBadge) {
        liveModelBadge.ifBlank { RnaFreeAiRouter.getActiveCompactModelBadge(context) }
    }

    val activeMessages = remember(isIncognito, incognitoMessages, savedSessions, activeSessionId) {
        if (isIncognito) incognitoMessages
        else savedSessions.firstOrNull { it.id == activeSessionId }?.messages.orEmpty()
    }
    val listState = rememberLazyListState()
    val inputFocus = remember { FocusRequester() }
    val historyFirstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        RnaGoogleSttController.preWarm(context)
        RnaTtsController.preWarm(context)
        RnaFreeAiRouter.preWarmProviderCatalogs(context)
    }

    LaunchedEffect(activeMessages.size) {
        if (activeMessages.isNotEmpty()) {
            runCatching { listState.scrollToItem(activeMessages.lastIndex) }
        }
    }

    fun appendMessage(msg: RnaAiChatMessage) {
        if (isIncognito) {
            incognitoMessages = incognitoMessages + msg
            return
        }
        val now = System.currentTimeMillis()
        val idx = savedSessions.indexOfFirst { it.id == activeSessionId }
        val updated = if (idx >= 0) {
            val cur = savedSessions[idx]
            val title = if (cur.title == "New Chat" && msg.role == "user") msg.text.take(30) else cur.title
            savedSessions.toMutableList().apply {
                removeAt(idx)
                add(0, cur.copy(title = title, updatedAt = now, messages = cur.messages + msg, lastModelUsed = msg.modelUsedBadge ?: cur.lastModelUsed))
            }
        } else {
            val title = if (msg.role == "user") msg.text.take(30).ifBlank { "Chat" } else "Chat"
            listOf(RnaAiChatSession(activeSessionId, title, now, listOf(msg), msg.modelUsedBadge)) + savedSessions
        }
        savedSessions = updated
        saveRnaAiChatSessions(prefs, updated)
    }

    fun sendQuery(raw: String) {
        val q = raw.trim()
        if (q.isEmpty() || isThinking) return
        inputText = ""
        activeSection = 0
        keyboardController?.hide()
        val userMsg = RnaAiChatMessage(id = "u_${System.currentTimeMillis()}", role = "user", text = q)
        val snapshot = activeMessages + userMsg
        appendMessage(userMsg)
        isThinking = true
        scope.launch {
            val res = generateRnaAiChatResponse(context, snapshot, allApps, customSettings)
            isThinking = false
            appendMessage(
                RnaAiChatMessage(
                    id = "a_${System.currentTimeMillis()}",
                    role = "ai",
                    text = res.replyText,
                    actionSummary = res.toolsSummary,
                    modelUsedBadge = res.modelUsedBadge
                )
            )
            if (!res.openBrowserUrl.isNullOrBlank()) {
                onOpenUrlInRnaBrowser(res.openBrowserUrl)
            } else if (!res.openAppTarget.isNullOrBlank()) {
                onLaunchAppByPackageOrName(res.openAppTarget)
            } else if (!res.agentGoal.isNullOrBlank()) {
                onStartAutonomousAgentWithGoal(res.agentGoal)
            }
        }
    }

    BackHandler {
        when {
            showFallbackManagerDialog -> showFallbackManagerDialog = false
            showHistoryPanel -> showHistoryPanel = false
            activeSection != 0 -> activeSection = 0
            else -> onExitApp()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(UltraBg)
            .testTag("ultra_lite_rna_ai_root")
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left Flat Rail
            Column(
                modifier = Modifier
                    .width(240.dp)
                    .fillMaxHeight()
                    .background(UltraPanel)
                    .border(1.dp, UltraBorder)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UltraTextLabel("RNA AI", color = CyanPrimary, fontSize = 18f, fontWeight = FontWeight.Bold, useDisplay = true)
                    UltraFlatIconBtn(
                        icon = Icons.Default.Close,
                        contentDescription = "Exit AI",
                        accent = CoralAccent,
                        onClick = onExitApp,
                        testTag = "ultra_ai_exit_btn"
                    )
                }

                UltraFlatPillBtn(
                    label = "New Chat",
                    icon = Icons.Default.Add,
                    accent = EmeraldSuccess,
                    onClick = {
                        isIncognito = false
                        activeSessionId = "chat_${System.currentTimeMillis()}"
                        activeSection = 0
                        inputFocus.safeRequestFocus()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "ultra_ai_new_chat_btn"
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    UltraFlatPillBtn(
                        label = "Chat",
                        selected = activeSection == 0,
                        onClick = { activeSection = 0 },
                        modifier = Modifier.weight(1f),
                        testTag = "ultra_ai_tab_chat"
                    )
                    UltraFlatPillBtn(
                        label = "Explore",
                        selected = activeSection == 1,
                        onClick = { activeSection = 1 },
                        modifier = Modifier.weight(1f),
                        testTag = "ultra_ai_tab_explore"
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    UltraFlatPillBtn(
                        label = "Voice",
                        icon = Icons.Default.Mic,
                        accent = VioletSecondary,
                        onClick = onLaunchLiveVoiceAssistant,
                        modifier = Modifier.weight(1f),
                        testTag = "ultra_ai_live_voice"
                    )
                    UltraFlatPillBtn(
                        label = "Settings",
                        icon = Icons.Default.Settings,
                        selected = activeSection == 2,
                        onClick = { activeSection = 2 },
                        modifier = Modifier.weight(1f),
                        testTag = "ultra_ai_tab_settings"
                    )
                }

                UltraFlatPillBtn(
                    label = "History",
                    icon = Icons.Default.History,
                    accent = CyanPrimary,
                    selected = showHistoryPanel,
                    onClick = { showHistoryPanel = !showHistoryPanel },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "ultra_ai_history_btn"
                )

                UltraFlatPillBtn(
                    label = if (isIncognito) "Private: ON" else "Private Chat",
                    icon = Icons.Default.VisibilityOff,
                    accent = AmberAccent,
                    selected = isIncognito,
                    onClick = {
                        isIncognito = !isIncognito
                        if (isIncognito) incognitoMessages = emptyList()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "ultra_ai_incognito_btn"
                )

                Spacer(modifier = Modifier.weight(1f))
            }

            // Right Stage
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UltraTextLabel(
                        text = when (activeSection) {
                            1 -> "Explore"
                            2 -> "AI Settings"
                            else -> if (isIncognito) "Private Chat" else "Conversation"
                        },
                        fontSize = 20f,
                        fontWeight = FontWeight.Bold,
                        useDisplay = true
                    )
                    UltraFlatPillBtn(
                        label = activeModelBadge,
                        icon = Icons.Default.AutoAwesome,
                        accent = CyanPrimary,
                        onClick = { showFallbackManagerDialog = true },
                        testTag = "ultra_ai_model_badge_btn"
                    )
                }

                when (activeSection) {
                    0 -> {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(top = 4.dp, bottom = 4.dp, end = 64.dp)
                            ) {
                                if (activeMessages.isEmpty()) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(UltraCardShape)
                                                .background(UltraPanel)
                                                .border(1.dp, UltraBorder, UltraCardShape)
                                                .padding(20.dp)
                                        ) {
                                            UltraTextLabel(
                                                text = "Ask anything, open apps, or control your TV.",
                                                color = UltraTextMuted,
                                                fontSize = 15f,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                } else {
                                    items(activeMessages, key = { it.id }) { msg ->
                                        val isUser = msg.role == "user"
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(UltraCardShape)
                                                .background(if (isUser) UltraPanelAlt else UltraPanel)
                                                .border(
                                                    1.dp,
                                                    if (isUser) CyanPrimary.copy(alpha = 0.45f) else UltraBorder,
                                                    UltraCardShape
                                                )
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                UltraTextLabel(
                                                    text = if (isUser) "YOU" else (msg.modelUsedBadge ?: activeModelBadge),
                                                    color = if (isUser) CyanPrimary else EmeraldSuccess,
                                                    fontSize = 11f,
                                                    fontWeight = FontWeight.Bold,
                                                    useMono = true
                                                )
                                                if (!isUser) {
                                                    UltraFlatIconBtn(
                                                        icon = Icons.Default.VolumeUp,
                                                        contentDescription = "Read aloud",
                                                        onClick = { RnaTtsController.speak(context, msg.text) },
                                                        testTag = "ultra_ai_speak_${msg.id}"
                                                    )
                                                }
                                            }
                                            if (isUser) {
                                                UltraTextLabel(
                                                    text = msg.text,
                                                    color = UltraText,
                                                    fontSize = 14.5f,
                                                    maxLines = 200
                                                )
                                            } else {
                                                RnaMarkdownBlockView(
                                                    markdown = msg.text,
                                                    textColor = UltraText,
                                                    headingColor = Color.White,
                                                    accentColor = CyanPrimary,
                                                    fontSize = 14.5.sp,
                                                    lineHeight = 21.sp,
                                                    blockSpacing = 6.dp
                                                )
                                            }
                                        }
                                    }
                                }
                                if (isThinking) {
                                    item {
                                        UltraTextLabel("Thinking...", color = CyanPrimary, fontSize = 13.5f, useMono = true)
                                    }
                                }
                            }

                            TvRightSideScrollArrows(
                                listState = listState,
                                accentColor = CyanPrimary,
                                upTestTag = "ultra_ai_scroll_up_btn",
                                downTestTag = "ultra_ai_scroll_down_btn",
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 4.dp)
                            )
                        }

                        // Flat Prompt Input Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            var boxFocused by remember { mutableStateOf(false) }
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .clip(UltraCardShape)
                                    .background(UltraPanel)
                                    .border(
                                        width = if (boxFocused) 2.dp else 1.dp,
                                        color = if (boxFocused) CyanPrimary else UltraBorder,
                                        shape = UltraCardShape
                                    )
                                    .padding(horizontal = 14.dp)
                            ) {
                                if (inputText.isEmpty()) {
                                    UltraTextLabel("Type a message...", color = UltraTextMuted, fontSize = 14f)
                                }
                                BasicTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    singleLine = true,
                                    cursorBrush = SolidColor(CyanPrimary),
                                    textStyle = TextStyle(color = UltraText, fontFamily = BodyFontFamily, fontSize = 14.sp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(onSend = { sendQuery(inputText) }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(inputFocus)
                                        .onFocusChanged { boxFocused = it.isFocused }
                                        .testTag("ultra_ai_input")
                                )
                            }
                            UltraFlatPillBtn(
                                label = "Send",
                                icon = Icons.AutoMirrored.Filled.Send,
                                accent = CyanPrimary,
                                selected = true,
                                onClick = { sendQuery(inputText) },
                                testTag = "ultra_ai_send_btn"
                            )
                        }
                    }

                    1 -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(EXPLORE_PROMPTS) { item ->
                                var cardFocused by remember { mutableStateOf(false) }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .ultraGpuFocusScale(cardFocused, 1.015f)
                                        .clip(UltraCardShape)
                                        .background(if (cardFocused) Color.White else UltraPanel)
                                        .border(1.dp, if (cardFocused) CyanPrimary else UltraBorder, UltraCardShape)
                                        .onFocusChanged { cardFocused = it.isFocused }
                                        .clickable { sendQuery(item.prompt) }
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    UltraTextLabel(
                                        text = item.category,
                                        color = if (cardFocused) UltraDarkText else CyanPrimary,
                                        fontSize = 10.5f,
                                        fontWeight = FontWeight.Bold,
                                        useMono = true
                                    )
                                    UltraTextLabel(
                                        text = item.title,
                                        color = if (cardFocused) UltraDarkText else UltraText,
                                        fontSize = 15f,
                                        fontWeight = FontWeight.Bold,
                                        useDisplay = true
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                UltraFlatPillBtn(
                                    label = "Manage Providers & Models ($activeModelBadge)",
                                    icon = Icons.Default.Tune,
                                    accent = CyanPrimary,
                                    onClick = { showFallbackManagerDialog = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "ultra_ai_manage_models_btn"
                                )
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("Balanced", "Concise", "Detailed", "Friendly").forEach { tone ->
                                        UltraFlatPillBtn(
                                            label = tone,
                                            selected = customSettings.chatbotTone.equals(tone, true),
                                            onClick = {
                                                val updated = customSettings.copy(chatbotTone = tone)
                                                customSettings = updated
                                                saveRnaAiSettings(prefs, updated)
                                            },
                                            testTag = "ultra_ai_tone_$tone"
                                        )
                                    }
                                }
                            }
                            item {
                                UltraFlatPillBtn(
                                    label = if (customSettings.agentAutoScreenshot) "Agent Auto-Vision: ON" else "Agent Auto-Vision: OFF",
                                    icon = Icons.Default.AutoAwesome,
                                    selected = customSettings.agentAutoScreenshot,
                                    onClick = {
                                        val updated = customSettings.copy(agentAutoScreenshot = !customSettings.agentAutoScreenshot)
                                        customSettings = updated
                                        saveRnaAiSettings(prefs, updated)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "ultra_ai_vision_toggle"
                                )
                            }
                            item {
                                val nextYtBehavior = when (customSettings.youtubeLinkBehavior) {
                                    YT_BEHAVIOR_YOUTUBE_APP -> YT_BEHAVIOR_BROWSER_ONLY
                                    YT_BEHAVIOR_BROWSER_ONLY -> YT_BEHAVIOR_ASK_DIALOG
                                    else -> YT_BEHAVIOR_YOUTUBE_APP
                                }
                                val ytLabel = when (customSettings.youtubeLinkBehavior) {
                                    YT_BEHAVIOR_YOUTUBE_APP -> "YouTube Links: YouTube App"
                                    YT_BEHAVIOR_BROWSER_ONLY -> "YouTube Links: RNA Browser"
                                    else -> "YouTube Links: Ask Every Time"
                                }
                                UltraFlatPillBtn(
                                    label = ytLabel,
                                    icon = Icons.Default.PlayArrow,
                                    selected = true,
                                    onClick = {
                                        val updated = customSettings.copy(youtubeLinkBehavior = nextYtBehavior)
                                        customSettings = updated
                                        saveRnaAiSettings(prefs, updated)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "ultra_ai_yt_behavior_toggle"
                                )
                            }
                        }
                    }
                }
            }

            // Right-Side History Panel
            if (showHistoryPanel) {
                LaunchedEffect(Unit) {
                    historyFirstFocus.safeRequestFocus()
                }
                Column(
                    modifier = Modifier
                        .width(290.dp)
                        .fillMaxHeight()
                        .background(UltraPanel)
                        .border(1.dp, UltraBorder)
                        .padding(16.dp)
                        .testTag("ultra_ai_history_panel"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UltraTextLabel("History", color = UltraText, fontSize = 17f, fontWeight = FontWeight.Bold, useDisplay = true)
                        UltraFlatIconBtn(
                            icon = Icons.Default.Close,
                            contentDescription = "Close History",
                            accent = CyanPrimary,
                            onClick = { showHistoryPanel = false },
                            modifier = if (savedSessions.isEmpty()) Modifier.focusRequester(historyFirstFocus) else Modifier,
                            testTag = "ultra_ai_history_close_btn"
                        )
                    }
                    if (savedSessions.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            UltraTextLabel("No history yet", color = UltraTextMuted, fontSize = 13f)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(savedSessions, key = { _, s -> s.id }) { index, session ->
                                val selected = !isIncognito && session.id == activeSessionId
                                var rowFocused by remember { mutableStateOf(false) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(UltraShape)
                                        .background(
                                            when {
                                                rowFocused -> Color.White
                                                selected -> UltraPanelAlt
                                                else -> UltraBg
                                            }
                                        )
                                        .border(1.dp, if (selected) CyanPrimary else UltraBorder, UltraShape)
                                        .then(if (index == 0) Modifier.focusRequester(historyFirstFocus) else Modifier)
                                        .onFocusChanged { rowFocused = it.isFocused }
                                        .clickable {
                                            isIncognito = false
                                            activeSessionId = session.id
                                            activeSection = 0
                                            showHistoryPanel = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    UltraTextLabel(
                                        text = session.title,
                                        color = if (rowFocused) UltraDarkText else UltraText,
                                        fontSize = 13f,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showFallbackManagerDialog) {
            FreeAiFallbackManagerDialog(
                context = context,
                onDismiss = { showFallbackManagerDialog = false }
            )
        }
    }
}

// =============================================================================
// 3. ULTRA PERFORMANCE FILE EXPLORER (Pure Foundation, Zero M3 Expressive)
// =============================================================================

@Composable
internal fun UltraLiteFileExplorerScreen(
    initialPath: String? = null,
    initialCategory: String? = null,
    pickerMode: FileExplorerPickerMode = FileExplorerPickerMode.NONE,
    onFilePicked: ((File) -> Unit)? = null,
    onSelectWallpaperImage: ((String) -> Unit)? = null,
    onSelectLiveWallpaperVideo: ((String) -> Unit)? = null,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storageRoot = remember { Environment.getExternalStorageDirectory() }
    var hasStoragePerm by remember { mutableStateOf(hasFullStorageAccess(context)) }

    val defaultDir = remember(initialPath, initialCategory, pickerMode) {
        when {
            !initialPath.isNullOrBlank() && File(initialPath).isDirectory -> File(initialPath)
            pickerMode == FileExplorerPickerMode.IMAGES_FOR_WALLPAPER || initialCategory == "IMAGES" ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).takeIf { it.exists() } ?: storageRoot
            pickerMode == FileExplorerPickerMode.VIDEOS_FOR_LIVE_WALLPAPER || initialCategory == "VIDEO" ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).takeIf { it.exists() } ?: storageRoot
            initialCategory == "DOWNLOADS" ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).takeIf { it.exists() } ?: storageRoot
            initialCategory == "AUDIO" ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).takeIf { it.exists() } ?: storageRoot
            else -> storageRoot
        }
    }

    var currentDir by remember { mutableStateOf(defaultDir) }
    var fileList by remember { mutableStateOf<List<File>>(emptyList()) }
    var activeVideoFile by remember { mutableStateOf<File?>(null) }
    var activeAudioFile by remember { mutableStateOf<File?>(null) }
    var activeImageFile by remember { mutableStateOf<File?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val quickFolders = remember {
        listOf(
            Triple("Internal", Icons.Default.Storage, storageRoot),
            Triple("Downloads", Icons.Default.Download, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)),
            Triple("Movies", Icons.Default.Movie, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)),
            Triple("Music", Icons.Default.AudioFile, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)),
            Triple("Pictures", Icons.Default.Image, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)),
            Triple("Documents", Icons.Default.InsertDriveFile, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
        )
    }

    LaunchedEffect(currentDir.absolutePath, refreshTick, hasStoragePerm) {
        fileList = withContext(Dispatchers.IO) {
            runCatching {
                currentDir.listFiles()
                    ?.filter { !it.name.startsWith(".") }
                    ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase(Locale.US) }))
                    ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }

    fun openFileItem(file: File) {
        if (file.isDirectory) {
            currentDir = file
            return
        }
        val ext = file.extension.lowercase(Locale.US)
        if (pickerMode == FileExplorerPickerMode.IMAGES_FOR_WALLPAPER && onSelectWallpaperImage != null) {
            onSelectWallpaperImage(Uri.fromFile(file).toString())
            onClose()
            return
        }
        if (pickerMode == FileExplorerPickerMode.VIDEOS_FOR_LIVE_WALLPAPER && onSelectLiveWallpaperVideo != null) {
            onSelectLiveWallpaperVideo(Uri.fromFile(file).toString())
            onClose()
            return
        }
        if (onFilePicked != null) {
            onFilePicked(file)
            return
        }
        when (ext) {
            "mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "3gp" -> activeVideoFile = file
            "mp3", "wav", "flac", "aac", "ogg", "m4a", "opus" -> activeAudioFile = file
            "jpg", "jpeg", "png", "webp", "bmp", "gif" -> activeImageFile = file
            "apk" -> launchPackageInstallerForApk(context, file)
            "rna" -> launchRnaPackageInstaller(context, file)
            else -> launchOpenWithChooser(context, file)
        }
    }

    BackHandler {
        when {
            activeVideoFile != null -> activeVideoFile = null
            activeAudioFile != null -> activeAudioFile = null
            activeImageFile != null -> activeImageFile = null
            currentDir.absolutePath != storageRoot.absolutePath && currentDir.parentFile != null -> {
                currentDir = currentDir.parentFile!!
            }
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(UltraBg)
            .testTag("ultra_lite_file_explorer_root")
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left Storage Rail
            Column(
                modifier = Modifier
                    .width(220.dp)
                    .fillMaxHeight()
                    .background(UltraPanel)
                    .border(1.dp, UltraBorder)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UltraTextLabel("Files", color = CyanPrimary, fontSize = 18f, fontWeight = FontWeight.Bold, useDisplay = true)
                    UltraFlatIconBtn(
                        icon = Icons.Default.Close,
                        contentDescription = "Close",
                        accent = CoralAccent,
                        onClick = onClose,
                        testTag = "ultra_files_close_btn"
                    )
                }

                quickFolders.forEach { (label, icon, dir) ->
                    UltraFlatPillBtn(
                        label = label,
                        icon = icon,
                        selected = currentDir.absolutePath == dir.absolutePath,
                        onClick = {
                            if (dir.exists()) currentDir = dir
                            else Toast.makeText(context, "$label folder unavailable", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "ultra_files_nav_${label.lowercase()}"
                    )
                }
            }

            // Right File Browser Stage
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UltraFlatIconBtn(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Up",
                        onClick = {
                            val parent = currentDir.parentFile
                            if (parent != null && currentDir.absolutePath != storageRoot.absolutePath) {
                                currentDir = parent
                            } else {
                                onClose()
                            }
                        },
                        testTag = "ultra_files_up_btn"
                    )
                    UltraTextLabel(
                        text = currentDir.absolutePath.removePrefix(storageRoot.absolutePath).ifBlank { "/Internal Storage" },
                        color = UltraText,
                        fontSize = 15f,
                        fontWeight = FontWeight.Bold,
                        useMono = true,
                        modifier = Modifier.weight(1f)
                    )
                    UltraFlatIconBtn(
                        icon = Icons.Default.Refresh,
                        contentDescription = "Refresh",
                        onClick = {
                            hasStoragePerm = hasFullStorageAccess(context)
                            refreshTick++
                        },
                        testTag = "ultra_files_refresh_btn"
                    )
                }

                if (!hasStoragePerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    UltraFlatPillBtn(
                        label = "Grant All Files Access",
                        icon = Icons.Default.Storage,
                        accent = AmberAccent,
                        selected = true,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        testTag = "ultra_files_grant_perm_btn"
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (fileList.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(UltraCardShape)
                                    .background(UltraPanel)
                                    .border(1.dp, UltraBorder, UltraCardShape)
                                    .padding(20.dp)
                            ) {
                                UltraTextLabel("Folder is empty", color = UltraTextMuted, fontSize = 14f)
                            }
                        }
                    } else {
                        itemsIndexed(fileList, key = { _, f -> f.absolutePath }) { idx, item ->
                            var focused by remember { mutableStateOf(false) }
                            val ext = item.extension.lowercase(Locale.US)
                            val rowIcon = when {
                                item.isDirectory -> Icons.Default.Folder
                                ext in setOf("mp4", "mkv", "webm", "avi", "mov") -> Icons.Default.Movie
                                ext in setOf("mp3", "wav", "flac", "aac", "ogg", "m4a") -> Icons.Default.MusicNote
                                ext in setOf("jpg", "jpeg", "png", "webp") -> Icons.Default.Image
                                ext == "apk" -> Icons.Default.Android
                                else -> Icons.Default.InsertDriveFile
                            }
                            val iconTint = when {
                                item.isDirectory -> AmberAccent
                                ext in setOf("mp4", "mkv", "webm", "avi", "mov") -> CyanPrimary
                                ext in setOf("mp3", "wav", "flac", "aac", "ogg", "m4a") -> EmeraldSuccess
                                ext == "apk" -> VioletSecondary
                                else -> UltraTextMuted
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .ultraGpuFocusScale(focused, 1.015f)
                                    .clip(UltraShape)
                                    .background(if (focused) Color.White else UltraPanel)
                                    .border(1.dp, if (focused) CyanPrimary else UltraBorder, UltraShape)
                                    .onFocusChanged { focused = it.isFocused }
                                    .clickable { openFileItem(item) }
                                    .padding(horizontal = 14.dp, vertical = 11.dp)
                                    .testTag("ultra_file_item_$idx"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = rowIcon,
                                        contentDescription = null,
                                        tint = if (focused) UltraDarkText else iconTint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    UltraTextLabel(
                                        text = item.name,
                                        color = if (focused) UltraDarkText else UltraText,
                                        fontSize = 14f,
                                        fontWeight = if (item.isDirectory) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    UltraTextLabel(
                                        text = if (item.isDirectory) "DIR" else "${(item.length() / 1024L).coerceAtLeast(1L)} KB",
                                        color = if (focused) UltraDarkText else UltraTextMuted,
                                        fontSize = 11.5f,
                                        useMono = true
                                    )
                                    if (!item.isDirectory) {
                                        UltraFlatIconBtn(
                                            icon = Icons.Default.DeleteOutline,
                                            contentDescription = "Delete",
                                            accent = CoralAccent,
                                            onClick = {
                                                scope.launch(Dispatchers.IO) {
                                                    item.delete()
                                                    withContext(Dispatchers.Main) { refreshTick++ }
                                                }
                                            },
                                            testTag = "ultra_file_del_$idx"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        activeVideoFile?.let { vf ->
            BuiltInVideoPlayerOverlay(file = vf, onClose = { activeVideoFile = null })
        }
        activeAudioFile?.let { af ->
            UltraLiteAudioPlayerOverlay(file = af, onClose = { activeAudioFile = null })
        }
        activeImageFile?.let { imf ->
            BuiltInImageViewerOverlay(file = imf, onClose = { activeImageFile = null })
        }
    }
}

// =============================================================================
// 4. ULTRA PERFORMANCE AUDIO PLAYER OVERLAY (Pure Flat, Zero Glow, Icon-Only)
// =============================================================================

@Composable
internal fun UltraLiteAudioPlayerOverlay(
    file: File,
    onClose: () -> Unit
) {
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(1) }
    var isLooping by remember { mutableStateOf(false) }
    var isPrepared by remember(file.absolutePath) { mutableStateOf(false) }
    val playBtnFocus = remember { FocusRequester() }

    val mediaPlayer = remember(file.absolutePath) {
        MediaPlayer().apply {
            setOnErrorListener { _, _, _ ->
                isPrepared = false
                isPlaying = false
                true
            }
            runCatching {
                setDataSource(file.absolutePath)
                prepare()
                isPrepared = true
                durationMs = duration.coerceAtLeast(1)
                start()
                isPlaying = true
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(40L)
        playBtnFocus.safeRequestFocus()
    }

    DisposableEffect(mediaPlayer) {
        onDispose {
            isPrepared = false
            runCatching { if (mediaPlayer.isPlaying) mediaPlayer.stop() }
            runCatching { mediaPlayer.release() }
        }
    }

    LaunchedEffect(mediaPlayer, isPlaying, isPrepared) {
        while (isPlaying && isPrepared) {
            runCatching { if (mediaPlayer.isPlaying) currentPosMs = mediaPlayer.currentPosition }
            delay(250L)
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xE8060910))
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK) {
                        onClose()
                        true
                    } else false
                }
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .clip(UltraCardShape)
                    .background(UltraPanel)
                    .border(1.dp, UltraBorder, UltraCardShape)
                    .padding(24.dp)
                    .testTag("ultra_audio_player_card"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UltraTextLabel(
                        text = if (isPlaying) "NOW PLAYING" else "PAUSED",
                        color = if (isPlaying) EmeraldSuccess else UltraTextMuted,
                        fontSize = 11.5f,
                        fontWeight = FontWeight.Bold,
                        useMono = true
                    )
                    UltraFlatIconBtn(
                        icon = Icons.Default.Close,
                        contentDescription = "Close",
                        accent = CoralAccent,
                        onClick = onClose,
                        testTag = "ultra_audio_close"
                    )
                }

                UltraTextLabel(
                    text = file.nameWithoutExtension.ifBlank { file.name },
                    color = UltraText,
                    fontSize = 20f,
                    fontWeight = FontWeight.Bold,
                    useDisplay = true,
                    maxLines = 2
                )

                // Flat Seekbar
                val progress = (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                var barFocused by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { barFocused = it.isFocused }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && isPrepared) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            val next = (currentPosMs - 10_000).coerceAtLeast(0)
                                            runCatching { mediaPlayer.seekTo(next); currentPosMs = next }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            val next = (currentPosMs + 10_000).coerceAtMost(durationMs)
                                            runCatching { mediaPlayer.seekTo(next); currentPosMs = next }
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                            .focusable()
                            .padding(vertical = 8.dp)
                            .testTag("ultra_audio_seekbar")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (barFocused) 10.dp else 6.dp)
                                .clip(CircleShape)
                                .background(UltraPanelAlt)
                                .border(if (barFocused) 1.5.dp else 0.dp, if (barFocused) Color.White else Color.Transparent, CircleShape)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(if (barFocused) EmeraldSuccess else CyanPrimary)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        UltraTextLabel(formatDurationMs(currentPosMs.toLong()), color = CyanPrimary, fontSize = 12f, useMono = true)
                        UltraTextLabel(formatDurationMs(durationMs.toLong()), color = UltraTextMuted, fontSize = 12f, useMono = true)
                    }
                }

                // Icon-only transport row (no "Pause" text, zero glow)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UltraFlatIconBtn(
                        icon = Icons.Default.Replay10,
                        contentDescription = "Rewind 10s",
                        onClick = {
                            if (isPrepared) {
                                val next = (currentPosMs - 10_000).coerceAtLeast(0)
                                runCatching { mediaPlayer.seekTo(next); currentPosMs = next }
                            }
                        },
                        testTag = "ultra_audio_rw"
                    )
                    UltraFlatIconBtn(
                        icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        accent = EmeraldSuccess,
                        active = true,
                        onClick = {
                            if (isPrepared) {
                                runCatching {
                                    if (mediaPlayer.isPlaying) {
                                        mediaPlayer.pause()
                                        isPlaying = false
                                    } else {
                                        mediaPlayer.start()
                                        isPlaying = true
                                    }
                                }
                            }
                        },
                        modifier = Modifier.focusRequester(playBtnFocus),
                        testTag = "ultra_audio_play_pause"
                    )
                    UltraFlatIconBtn(
                        icon = Icons.Default.Forward10,
                        contentDescription = "Forward 10s",
                        onClick = {
                            if (isPrepared) {
                                val next = (currentPosMs + 10_000).coerceAtMost(durationMs)
                                runCatching { mediaPlayer.seekTo(next); currentPosMs = next }
                            }
                        },
                        testTag = "ultra_audio_ff"
                    )
                    UltraFlatIconBtn(
                        icon = Icons.Default.Repeat,
                        contentDescription = "Loop",
                        accent = AmberAccent,
                        active = isLooping,
                        onClick = {
                            isLooping = !isLooping
                            runCatching { mediaPlayer.isLooping = isLooping }
                        },
                        testTag = "ultra_audio_loop"
                    )
                }
            }
        }
    }
}
