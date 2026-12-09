package com.frostysys.ui.tabs

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frostysys.ui.theme.BodyFontFamily
import com.frostysys.ui.theme.DisplayFontFamily
import com.frostysys.ui.theme.EmeraldSuccess
import com.frostysys.ui.theme.MonoFontFamily
import com.frostysys.ui.tv.AdbAiShellSuggestion
import com.frostysys.ui.tv.AdbCommandResult
import com.frostysys.ui.tv.AdbConnectionStatus
import com.frostysys.ui.tv.BridgeTvAppInfo
import com.frostysys.ui.tv.DiscoveredAdbService
import com.frostysys.ui.tv.MobileAdbInteractionMode
import com.frostysys.ui.tv.RnaAdbAiAssistant
import com.frostysys.ui.tv.RnaAdbEngine
import com.frostysys.ui.tv.RnaControllerNetworkBridge
import com.frostysys.ui.tv.TvAdbBridgeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class MobileAdbTab(val label: String, val icon: ImageVector) {
    TOOLS("Tools", Icons.Default.Build),
    APPS("Apps", Icons.Default.Apps),
    SHELL("Shell & AI", Icons.Default.Terminal),
    SYSTEM("System", Icons.Default.Tune)
}

@Composable
internal fun MobileAdbScreen(
    palette: MobilePalette,
    savedTvIp: String,
    isTvCompanionConnected: Boolean,
    onClose: () -> Unit
) {
    BackHandler(enabled = true) { onClose() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val directState by RnaAdbEngine.connectionState.collectAsState()
    var interactionMode by remember { mutableStateOf(RnaAdbEngine.getMobileInteractionMode(context)) }
    var useAdbForRemote by remember { mutableStateOf(RnaAdbEngine.isMobileRemoteUsingAdb(context)) }

    var tvIpInput by remember(savedTvIp) {
        mutableStateOf(
            savedTvIp.ifBlank { RnaAdbEngine.getLastHost(context) }
        )
    }
    var adbPortInput by remember {
        mutableStateOf(RnaAdbEngine.getLastPort(context).takeIf { it in 1..65535 }?.toString() ?: "5555")
    }

    var bridgeStatus by remember { mutableStateOf(TvAdbBridgeStatus()) }
    var isRefreshingBridge by remember { mutableStateOf(false) }
    var isScanningMdns by remember { mutableStateOf(false) }
    var discoveredServices by remember { mutableStateOf<List<DiscoveredAdbService>>(emptyList()) }
    var showSetupGuide by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(MobileAdbTab.TOOLS) }

    // Tools state
    var isCapturingScreenshot by remember { mutableStateOf(false) }
    var screenshotBytes by remember { mutableStateOf<ByteArray?>(null) }
    var screenshotBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isTransferring by remember { mutableStateOf(false) }
    var transferLabel by remember { mutableStateOf("") }
    var transferProgress by remember { mutableFloatStateOf(0f) }
    var quickRemoteText by remember { mutableStateOf("") }

    // Apps state
    var tvApps by remember { mutableStateOf<List<BridgeTvAppInfo>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(false) }
    var appSearchQuery by remember { mutableStateOf("") }
    var appFilterIndex by remember { mutableIntStateOf(0) } // 0=All, 1=User, 2=System, 3=Disabled
    var selectedApp by remember { mutableStateOf<BridgeTvAppInfo?>(null) }
    var isRunningAppAction by remember { mutableStateOf(false) }

    // Shell & AI state
    var shellInput by remember { mutableStateOf("") }
    var shellOutput by remember { mutableStateOf("Ready. Select a quick command, type a shell command, or ask ADB AI.") }
    var isRunningShell by remember { mutableStateOf(false) }
    var showAiDialog by remember { mutableStateOf(false) }
    var aiPrompt by remember { mutableStateOf("") }
    var isAskingAi by remember { mutableStateOf(false) }
    var aiSuggestion by remember { mutableStateOf<AdbAiShellSuggestion?>(null) }

    // System state
    var isRunningSystemCmd by remember { mutableStateOf(false) }
    var showRebootConfirm by remember { mutableStateOf(false) }

    val directConnected = directState.status == AdbConnectionStatus.CONNECTED
    val bridgeReady = bridgeStatus.reachable && bridgeStatus.bridgeAllowed && bridgeStatus.tvAdbConnected
    val useBridgeActive = when (interactionMode) {
        MobileAdbInteractionMode.TV_BRIDGE -> true
        MobileAdbInteractionMode.DIRECT_PHONE -> false
        MobileAdbInteractionMode.AUTO -> bridgeReady || !directConnected
    }
    val hasActiveTransport = if (useBridgeActive) bridgeReady else directConnected
    val activeTransportLabel = when {
        useBridgeActive && bridgeReady -> "TV BRIDGE"
        !useBridgeActive && directConnected -> "DIRECT ADB"
        directConnected -> "DIRECT ADB"
        bridgeReady -> "TV BRIDGE"
        else -> "OFFLINE"
    }

    fun refreshBridgeStatus() {
        val ip = tvIpInput.trim()
        if (ip.isBlank()) {
            bridgeStatus = TvAdbBridgeStatus(reachable = false, message = "Pair your TV first or enter its IP")
            return
        }
        scope.launch {
            isRefreshingBridge = true
            bridgeStatus = RnaControllerNetworkBridge.queryTvAdbBridgeStatus(ip)
            isRefreshingBridge = false
        }
    }

    LaunchedEffect(tvIpInput, isTvCompanionConnected) {
        if (tvIpInput.isNotBlank()) {
            refreshBridgeStatus()
        }
    }

    suspend fun runAdbShellRouted(command: String): AdbCommandResult {
        val ip = tvIpInput.trim()
        return when (interactionMode) {
            MobileAdbInteractionMode.TV_BRIDGE -> {
                if (ip.isBlank()) AdbCommandResult(false, "", "Enter TV IP or pair your TV first")
                else RnaControllerNetworkBridge.executeTvAdbBridgeShell(ip, command)
            }
            MobileAdbInteractionMode.DIRECT_PHONE -> {
                RnaAdbEngine.executeShell(command)
            }
            MobileAdbInteractionMode.AUTO -> {
                if (bridgeReady && ip.isNotBlank()) {
                    RnaControllerNetworkBridge.executeTvAdbBridgeShell(ip, command)
                } else if (directConnected) {
                    RnaAdbEngine.executeShell(command)
                } else if (ip.isNotBlank()) {
                    RnaControllerNetworkBridge.executeTvAdbBridgeShell(ip, command)
                } else {
                    AdbCommandResult(false, "", "Connect TV Bridge or Direct Phone ADB first")
                }
            }
        }
    }

    fun loadTvApps() {
        scope.launch {
            isLoadingApps = true
            val ip = tvIpInput.trim()
            val loaded = if (useBridgeActive && ip.isNotBlank() && bridgeStatus.reachable) {
                RnaControllerNetworkBridge.fetchTvAppsViaBridge(ip)
            } else if (directConnected) {
                withContext(Dispatchers.IO) {
                    val allRes = RnaAdbEngine.executeShell("pm list packages", timeoutMs = 15_000L)
                    val userRes = RnaAdbEngine.executeShell("pm list packages -3", timeoutMs = 10_000L)
                    val disabledRes = RnaAdbEngine.executeShell("pm list packages -d", timeoutMs = 10_000L)
                    val userSet = userRes.output.lines()
                        .map { it.removePrefix("package:").trim() }
                        .filter { it.isNotBlank() }
                        .toSet()
                    val disabledSet = disabledRes.output.lines()
                        .map { it.removePrefix("package:").trim() }
                        .filter { it.isNotBlank() }
                        .toSet()
                    allRes.output.lines()
                        .map { it.removePrefix("package:").trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .map { pkg ->
                            val shortName = pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                            BridgeTvAppInfo(
                                packageName = pkg,
                                label = shortName,
                                versionName = "",
                                versionCode = 0L,
                                isSystem = pkg !in userSet,
                                isEnabled = pkg !in disabledSet
                            )
                        }
                        .sortedBy { it.label.lowercase() }
                }
            } else {
                emptyList()
            }
            tvApps = loaded
            isLoadingApps = false
            if (loaded.isEmpty()) {
                Toast.makeText(context, "Connect TV Bridge or Direct ADB to load TV apps", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun executeShellCommandUi(command: String) {
        val clean = command.trim()
        if (clean.isBlank()) return
        scope.launch {
            isRunningShell = true
            val res = runAdbShellRouted(clean)
            val block = buildString {
                append("$ ").append(clean).append('\n')
                if (res.output.isNotBlank()) append(res.output.trim()).append('\n')
                if (res.error.isNotBlank()) append("[ERR] ").append(res.error.trim()).append('\n')
                if (res.output.isBlank() && res.error.isBlank()) {
                    append(if (res.success) "(OK)" else "(Failed)").append('\n')
                }
            }
            shellOutput = block + "\n" + shellOutput.take(4000)
            isRunningShell = false
        }
    }

    fun handlePickedUriTransfer(uri: Uri, autoInstallApk: Boolean) {
        scope.launch {
            val meta = queryUriMeta(context, uri)
            val fileName = meta.first.ifBlank { if (autoInstallApk) "app.apk" else "file.bin" }
            val totalBytes = meta.second
            if (totalBytes <= 0L) {
                Toast.makeText(context, "Could not read selected file", Toast.LENGTH_SHORT).show()
                return@launch
            }
            isTransferring = true
            transferLabel = if (autoInstallApk) "Installing $fileName..." else "Sending $fileName..."
            transferProgress = 0.05f

            val res = withContext(Dispatchers.IO) {
                val inputStream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
                    ?: return@withContext AdbCommandResult(false, "", "Failed to open file stream")
                inputStream.use { stream ->
                    val ip = tvIpInput.trim()
                    if (useBridgeActive && ip.isNotBlank() && bridgeStatus.reachable) {
                        RnaControllerNetworkBridge.pushFileToTvViaBridge(
                            tvIp = ip,
                            fileName = fileName,
                            inputStream = stream,
                            totalBytes = totalBytes,
                            autoInstallApk = autoInstallApk,
                            onProgress = { p -> transferProgress = p }
                        )
                    } else if (directConnected) {
                        if (autoInstallApk) {
                            RnaAdbEngine.installApkStream(
                                inputStream = stream,
                                totalBytes = totalBytes,
                                fileName = fileName,
                                onProgress = { p -> transferProgress = p }
                            )
                        } else {
                            val safeName = fileName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
                            RnaAdbEngine.pushStream(
                                inputStream = stream,
                                totalBytes = totalBytes,
                                remotePath = "/sdcard/Download/$safeName",
                                onProgress = { p -> transferProgress = p }
                            )
                        }
                    } else {
                        AdbCommandResult(false, "", "Connect TV Bridge or Direct ADB first")
                    }
                }
            }
            isTransferring = false
            transferProgress = 0f
            val msg = if (res.success) {
                if (autoInstallApk) "Installed $fileName on TV" else "Sent $fileName to TV Downloads"
            } else {
                res.error.ifBlank { "Transfer failed" }
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    val sendFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) handlePickedUriTransfer(uri, autoInstallApk = false)
    }

    val installApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) handlePickedUriTransfer(uri, autoInstallApk = true)
    }

    Scaffold(
        containerColor = palette.canvas,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("mobile_adb_back_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = palette.textPrimary
                            )
                        }
                        Text(
                            text = "ADB Settings",
                            color = palette.textPrimary,
                            fontFamily = DisplayFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 21.sp,
                            letterSpacing = (-0.4).sp
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = palette.surface,
                        border = BorderStroke(
                            1.dp,
                            if (hasActiveTransport) EmeraldSuccess.copy(alpha = 0.55f) else palette.border
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (hasActiveTransport) EmeraldSuccess else palette.textMuted)
                            )
                            Text(
                                text = activeTransportLabel,
                                color = if (hasActiveTransport) EmeraldSuccess else palette.textSecondary,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.9.sp
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Mode Selector Pills (Auto / TV Bridge / Direct)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modes = listOf(
                        MobileAdbInteractionMode.AUTO to "Auto",
                        MobileAdbInteractionMode.TV_BRIDGE to "TV Bridge",
                        MobileAdbInteractionMode.DIRECT_PHONE to "Direct ADB"
                    )
                    modes.forEach { (mode, shortLabel) ->
                        val selected = interactionMode == mode
                        Surface(
                            onClick = {
                                interactionMode = mode
                                RnaAdbEngine.setMobileInteractionMode(context, mode)
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) palette.accent else palette.surface,
                            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .testTag("mobile_adb_mode_${mode.id.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                Text(
                                    text = shortLabel,
                                    color = if (selected) palette.onAccent else palette.textSecondary,
                                    fontFamily = BodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Connection Status & Controls Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (useBridgeActive) {
                                        if (bridgeReady) "RNA TV Bridge Connected" else "RNA TV Bridge"
                                    } else {
                                        if (directConnected) "Direct ADB (${directState.host}:${directState.port})" else "Direct Phone ADB"
                                    },
                                    color = palette.textPrimary,
                                    fontFamily = BodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = if (useBridgeActive) {
                                        when {
                                            bridgeReady -> "${bridgeStatus.tvModel.ifBlank { tvIpInput }} · Android ${bridgeStatus.tvAndroidVersion}"
                                            bridgeStatus.reachable && !bridgeStatus.tvAdbConnected -> "Open ADB app on TV & tap Connect"
                                            else -> bridgeStatus.message.ifBlank { "Tap Refresh to check TV bridge" }
                                        }
                                    } else {
                                        directState.statusMessage
                                    },
                                    color = palette.textSecondary,
                                    fontFamily = BodyFontFamily,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Surface(
                                onClick = { showSetupGuide = !showSetupGuide },
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                modifier = Modifier.testTag("mobile_adb_guide_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.HelpOutline,
                                        contentDescription = "Setup Guide",
                                        tint = palette.accent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Guide",
                                        color = palette.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        imageVector = if (showSetupGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }

                        if (showSetupGuide) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "RNA TV Bridge (Easiest)",
                                        color = palette.accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp
                                    )
                                    Text(
                                        text = "1. Open the ADB app on your TV and connect once.\n2. Pair your phone with RNA. TV.\n3. Phone automatically routes all ADB tools through TV.",
                                        color = palette.textSecondary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp
                                    )
                                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 2.dp))
                                    Text(
                                        text = "Direct Phone ADB",
                                        color = EmeraldSuccess,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp
                                    )
                                    Text(
                                        text = "• Android 11+ TV: Enable Wireless Debugging on TV, tap Scan or enter TV IP & Port, then tap Connect and approve the TV prompt.\n• Android 6–10 TV: Enable USB Debugging (port 5555), enter TV IP, and tap Connect.",
                                        color = palette.textSecondary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }

                        // Endpoint row + actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = tvIpInput,
                                onValueChange = { tvIpInput = it },
                                singleLine = true,
                                placeholder = { Text("TV IP (e.g. 192.168.1.5)", color = palette.textMuted, fontSize = 12.sp) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = palette.textPrimary,
                                    unfocusedTextColor = palette.textPrimary,
                                    focusedBorderColor = palette.accent,
                                    unfocusedBorderColor = palette.borderStrong,
                                    cursorColor = palette.accent
                                ),
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    fontFamily = MonoFontFamily,
                                    fontSize = 13.sp
                                ),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("mobile_adb_ip_input")
                            )

                            if (interactionMode != MobileAdbInteractionMode.TV_BRIDGE) {
                                OutlinedTextField(
                                    value = adbPortInput,
                                    onValueChange = { adbPortInput = it.filter(Char::isDigit).take(5) },
                                    singleLine = true,
                                    placeholder = { Text("5555", color = palette.textMuted, fontSize = 12.sp) },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = palette.textPrimary,
                                        unfocusedTextColor = palette.textPrimary,
                                        focusedBorderColor = palette.accent,
                                        unfocusedBorderColor = palette.borderStrong,
                                        cursorColor = palette.accent
                                    ),
                                    textStyle = androidx.compose.ui.text.TextStyle(
                                        fontFamily = MonoFontFamily,
                                        fontSize = 13.sp
                                    ),
                                    modifier = Modifier
                                        .weight(0.75f)
                                        .testTag("mobile_adb_port_input")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (interactionMode != MobileAdbInteractionMode.DIRECT_PHONE) {
                                OutlinedButton(
                                    onClick = { refreshBridgeStatus() },
                                    enabled = !isRefreshingBridge,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, palette.borderStrong),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("mobile_adb_refresh_bridge_btn")
                                ) {
                                    if (isRefreshingBridge) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = palette.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Check Bridge", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            if (interactionMode != MobileAdbInteractionMode.TV_BRIDGE) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            isScanningMdns = true
                                            val found = RnaAdbEngine.discoverWirelessAdbServices(context, timeoutMs = 2_800L)
                                                .filter { !it.isPairingService }
                                            discoveredServices = found
                                            isScanningMdns = false
                                            if (found.isNotEmpty()) {
                                                tvIpInput = found.first().host
                                                adbPortInput = found.first().port.toString()
                                                Toast.makeText(context, "Found ${found.first().host}:${found.first().port}", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "No Wireless ADB broadcast found", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    enabled = !isScanningMdns,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, palette.borderStrong),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.testTag("mobile_adb_scan_btn")
                                ) {
                                    if (isScanningMdns) {
                                        CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(16.dp))
                                    } else {
                                        Icon(Icons.Default.WifiFind, contentDescription = "Scan", tint = palette.accent, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(5.dp))
                                    Text("Scan", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }

                                Button(
                                    onClick = {
                                        if (directConnected) {
                                            RnaAdbEngine.disconnect()
                                        } else {
                                            val host = tvIpInput.trim()
                                            val port = adbPortInput.toIntOrNull() ?: 5555
                                            scope.launch {
                                                val res = RnaAdbEngine.connect(context, host, port, isLocalTv = false)
                                                Toast.makeText(
                                                    context,
                                                    if (res.success) "Connected to $host:$port" else res.error.ifBlank { "Connection failed" },
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (directConnected) palette.danger else palette.accent,
                                        contentColor = if (directConnected) Color.White else palette.onAccent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("mobile_adb_connect_btn")
                                ) {
                                    Icon(
                                        imageVector = if (directConnected) Icons.Default.LinkOff else Icons.Default.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (directConnected) "Disconnect" else "Connect",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        if (discoveredServices.isNotEmpty() && interactionMode != MobileAdbInteractionMode.TV_BRIDGE) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                discoveredServices.forEach { svc ->
                                    Surface(
                                        onClick = {
                                            tvIpInput = svc.host
                                            adbPortInput = svc.port.toString()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = palette.surfaceElevated,
                                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f))
                                    ) {
                                        Text(
                                            text = "${svc.host}:${svc.port}",
                                            color = palette.accent,
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Feature Tabs Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MobileAdbTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        Surface(
                            onClick = {
                                activeTab = tab
                                if (tab == MobileAdbTab.APPS && tvApps.isEmpty() && hasActiveTransport) {
                                    loadTvApps()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) palette.surfaceElevated else palette.surface,
                            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("mobile_adb_tab_${tab.name.lowercase()}")
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp)
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) palette.accent else palette.textSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    color = if (selected) palette.textPrimary else palette.textSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Active Tab Content
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        MobileAdbTab.TOOLS -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (isTransferring) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = palette.surface,
                                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = transferLabel,
                                                color = palette.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp
                                            )
                                            LinearProgressIndicator(
                                                progress = { transferProgress.coerceIn(0f, 1f) },
                                                color = palette.accent,
                                                trackColor = palette.surfaceElevated,
                                                strokeCap = StrokeCap.Round,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(7.dp)
                                            )
                                        }
                                    }
                                }

                                // Quick Action Grid: Send File, Install APK, Screenshot
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MobileAdbActionCard(
                                        palette = palette,
                                        title = "Send File",
                                        icon = Icons.Default.CloudUpload,
                                        accent = palette.accent,
                                        enabled = !isTransferring,
                                        testTag = "mobile_adb_send_file_btn",
                                        modifier = Modifier.weight(1f),
                                        onClick = { sendFileLauncher.launch(arrayOf("*/*")) }
                                    )
                                    MobileAdbActionCard(
                                        palette = palette,
                                        title = "Install APK",
                                        icon = Icons.Default.InstallMobile,
                                        accent = EmeraldSuccess,
                                        enabled = !isTransferring,
                                        testTag = "mobile_adb_install_apk_btn",
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            installApkLauncher.launch(
                                                arrayOf("application/vnd.android.package-archive", "*/*")
                                            )
                                        }
                                    )
                                    MobileAdbActionCard(
                                        palette = palette,
                                        title = if (isCapturingScreenshot) "Capturing..." else "Screenshot",
                                        icon = Icons.Default.CameraAlt,
                                        accent = Color(0xFFA78BFA),
                                        enabled = !isCapturingScreenshot,
                                        testTag = "mobile_adb_screenshot_btn",
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            scope.launch {
                                                isCapturingScreenshot = true
                                                val ip = tvIpInput.trim()
                                                val bytes = if (useBridgeActive && ip.isNotBlank() && bridgeStatus.reachable) {
                                                    RnaControllerNetworkBridge.captureTvScreenshotViaBridge(ip)
                                                } else if (directConnected) {
                                                    RnaAdbEngine.captureScreenshotPng()
                                                } else null
                                                isCapturingScreenshot = false
                                                if (bytes != null && bytes.isNotEmpty()) {
                                                    screenshotBytes = bytes
                                                    screenshotBitmap = withContext(Dispatchers.Default) {
                                                        runCatching {
                                                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                                        }.getOrNull()
                                                    }
                                                } else {
                                                    Toast.makeText(context, "Screenshot failed — check ADB connection", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    )
                                }

                                // Screenshot Preview Card
                                screenshotBitmap?.let { bmp ->
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = palette.surface,
                                        border = BorderStroke(1.dp, palette.border),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "TV Screenshot",
                                                    color = palette.textPrimary,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Button(
                                                        onClick = {
                                                            val bytes = screenshotBytes ?: return@Button
                                                            scope.launch {
                                                                val saved = savePngToPhoneGallery(context, bytes)
                                                                Toast.makeText(
                                                                    context,
                                                                    if (saved) "Saved to Pictures/RNA_TV" else "Save failed",
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.buttonColors(
                                                            containerColor = EmeraldSuccess,
                                                            contentColor = Color(0xFF041019)
                                                        ),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                        modifier = Modifier.testTag("mobile_adb_save_screenshot_btn")
                                                    ) {
                                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                                        Spacer(Modifier.width(5.dp))
                                                        Text("Save", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            screenshotBytes = null
                                                            screenshotBitmap = null
                                                        },
                                                        modifier = Modifier.size(36.dp)
                                                    ) {
                                                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = palette.textSecondary)
                                                    }
                                                }
                                            }
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = "Captured TV screenshot",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(16f / 9f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color.Black)
                                            )
                                        }
                                    }
                                }

                                // ADB TV Remote Mode Toggle + Quick ADB Remote Pad
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = palette.surface,
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.SettingsRemote,
                                                    contentDescription = null,
                                                    tint = palette.accent,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Text(
                                                    text = "Use ADB for TV Remote",
                                                    color = palette.textPrimary,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp
                                                )
                                            }
                                            Switch(
                                                checked = useAdbForRemote,
                                                onCheckedChange = { next ->
                                                    useAdbForRemote = next
                                                    RnaAdbEngine.setMobileRemoteUsingAdb(context, next)
                                                },
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = palette.onAccent,
                                                    checkedTrackColor = palette.accent
                                                ),
                                                modifier = Modifier.testTag("mobile_adb_remote_toggle")
                                            )
                                        }

                                        // Quick ADB D-Pad & Media Keys
                                        fun sendAdbKey(keyCode: Int) {
                                            scope.launch {
                                                runAdbShellRouted("input keyevent $keyCode")
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // D-Pad cluster
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                RemoteMiniKey(palette, Icons.Default.KeyboardArrowUp, "Up") {
                                                    sendAdbKey(KeyEvent.KEYCODE_DPAD_UP)
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    RemoteMiniKey(palette, Icons.Default.KeyboardArrowLeft, "Left") {
                                                        sendAdbKey(KeyEvent.KEYCODE_DPAD_LEFT)
                                                    }
                                                    Surface(
                                                        onClick = { sendAdbKey(KeyEvent.KEYCODE_DPAD_CENTER) },
                                                        shape = CircleShape,
                                                        color = palette.accent,
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Text("OK", color = palette.onAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                        }
                                                    }
                                                    RemoteMiniKey(palette, Icons.Default.KeyboardArrowRight, "Right") {
                                                        sendAdbKey(KeyEvent.KEYCODE_DPAD_RIGHT)
                                                    }
                                                }
                                                RemoteMiniKey(palette, Icons.Default.KeyboardArrowDown, "Down") {
                                                    sendAdbKey(KeyEvent.KEYCODE_DPAD_DOWN)
                                                }
                                            }

                                            // Nav + Volume cluster
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    RemoteMiniKey(palette, Icons.AutoMirrored.Filled.ArrowBack, "Back") {
                                                        sendAdbKey(KeyEvent.KEYCODE_BACK)
                                                    }
                                                    RemoteMiniKey(palette, Icons.Default.Home, "Home") {
                                                        sendAdbKey(KeyEvent.KEYCODE_HOME)
                                                    }
                                                    RemoteMiniKey(palette, Icons.Default.PowerSettingsNew, "Power", tint = palette.danger) {
                                                        sendAdbKey(KeyEvent.KEYCODE_POWER)
                                                    }
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    RemoteMiniKey(palette, Icons.Default.VolumeDown, "Vol -") {
                                                        sendAdbKey(KeyEvent.KEYCODE_VOLUME_DOWN)
                                                    }
                                                    RemoteMiniKey(palette, Icons.Default.VolumeOff, "Mute") {
                                                        sendAdbKey(KeyEvent.KEYCODE_VOLUME_MUTE)
                                                    }
                                                    RemoteMiniKey(palette, Icons.Default.VolumeUp, "Vol +") {
                                                        sendAdbKey(KeyEvent.KEYCODE_VOLUME_UP)
                                                    }
                                                }
                                            }
                                        }

                                        // Send Text via ADB
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = quickRemoteText,
                                                onValueChange = { quickRemoteText = it },
                                                singleLine = true,
                                                placeholder = { Text("Type text onto TV via ADB...", color = palette.textMuted, fontSize = 12.5.sp) },
                                                colors = OutlinedTextFieldDefaults.colors(
                                                    focusedTextColor = palette.textPrimary,
                                                    unfocusedTextColor = palette.textPrimary,
                                                    focusedBorderColor = palette.accent,
                                                    unfocusedBorderColor = palette.borderStrong
                                                ),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                onClick = {
                                                    val txt = quickRemoteText
                                                    if (txt.isNotBlank()) {
                                                        quickRemoteText = ""
                                                        val escaped = txt
                                                            .replace("\\", "\\\\")
                                                            .replace(" ", "%s")
                                                            .replace("\"", "\\\"")
                                                            .replace("'", "\\'")
                                                            .replace("&", "\\&")
                                                            .replace(";", "\\;")
                                                        scope.launch { runAdbShellRouted("input text \"$escaped\"") }
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = palette.accent,
                                                    contentColor = palette.onAccent
                                                ),
                                                modifier = Modifier.height(52.dp)
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send text", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        MobileAdbTab.APPS -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = appSearchQuery,
                                        onValueChange = { appSearchQuery = it },
                                        singleLine = true,
                                        leadingIcon = {
                                            Icon(Icons.Default.Search, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                                        },
                                        placeholder = { Text("Search TV apps...", color = palette.textMuted, fontSize = 13.sp) },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = palette.textPrimary,
                                            unfocusedTextColor = palette.textPrimary,
                                            focusedBorderColor = palette.accent,
                                            unfocusedBorderColor = palette.borderStrong
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        onClick = { loadTvApps() },
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.surfaceElevated,
                                        border = BorderStroke(1.dp, palette.border),
                                        modifier = Modifier.size(52.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (isLoadingApps) {
                                                CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(20.dp))
                                            } else {
                                                Icon(Icons.Default.Refresh, contentDescription = "Refresh apps", tint = palette.accent)
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("All", "User", "System", "Disabled").forEachIndexed { idx, label ->
                                        val selected = appFilterIndex == idx
                                        Surface(
                                            onClick = { appFilterIndex = idx },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) palette.accent else palette.surface,
                                            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                                                Text(
                                                    text = label,
                                                    color = if (selected) palette.onAccent else palette.textSecondary,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 12.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                val filtered = remember(tvApps, appSearchQuery, appFilterIndex) {
                                    val q = appSearchQuery.trim().lowercase()
                                    tvApps.filter { app ->
                                        val matchFilter = when (appFilterIndex) {
                                            1 -> !app.isSystem
                                            2 -> app.isSystem
                                            3 -> !app.isEnabled
                                            else -> true
                                        }
                                        val matchQuery = q.isEmpty() ||
                                            app.label.lowercase().contains(q) ||
                                            app.packageName.lowercase().contains(q)
                                        matchFilter && matchQuery
                                    }
                                }

                                if (filtered.isEmpty() && !isLoadingApps) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Button(
                                            onClick = { loadTvApps() },
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.accent,
                                                contentColor = palette.onAccent
                                            )
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Load TV Apps", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        contentPadding = PaddingValues(bottom = 16.dp)
                                    ) {
                                        items(filtered, key = { it.packageName }) { app ->
                                            Surface(
                                                onClick = { selectedApp = app },
                                                shape = RoundedCornerShape(16.dp),
                                                color = palette.surface,
                                                border = BorderStroke(1.dp, palette.border),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(38.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .background(palette.surfaceElevated),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Android,
                                                                contentDescription = null,
                                                                tint = if (app.isEnabled) palette.accent else palette.textMuted,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = app.label,
                                                                color = palette.textPrimary,
                                                                fontWeight = FontWeight.SemiBold,
                                                                fontSize = 14.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                text = app.packageName,
                                                                color = palette.textMuted,
                                                                fontFamily = MonoFontFamily,
                                                                fontSize = 11.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }

                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = if (!app.isEnabled) palette.danger.copy(alpha = 0.16f) else palette.surfaceElevated
                                                    ) {
                                                        Text(
                                                            text = when {
                                                                !app.isEnabled -> "DISABLED"
                                                                app.isSystem -> "SYS"
                                                                else -> "USER"
                                                            },
                                                            color = if (!app.isEnabled) palette.danger else palette.textSecondary,
                                                            fontFamily = MonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 10.sp,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        MobileAdbTab.SHELL -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Quick Presets Row
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RnaAdbAiAssistant.quickPresets.forEach { preset ->
                                        Surface(
                                            onClick = {
                                                shellInput = preset.command
                                                executeShellCommandUi(preset.command)
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            color = palette.surface,
                                            border = BorderStroke(1.dp, palette.border)
                                        ) {
                                            Text(
                                                text = preset.title,
                                                color = palette.textPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                            )
                                        }
                                    }
                                }

                                // Command Input + Run + Ask ADB AI
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = shellInput,
                                        onValueChange = { shellInput = it },
                                        singleLine = true,
                                        placeholder = { Text("pm list packages, wm density...", color = palette.textMuted, fontSize = 12.5.sp) },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = palette.textPrimary,
                                            unfocusedTextColor = palette.textPrimary,
                                            focusedBorderColor = palette.accent,
                                            unfocusedBorderColor = palette.borderStrong
                                        ),
                                        textStyle = androidx.compose.ui.text.TextStyle(
                                            fontFamily = MonoFontFamily,
                                            fontSize = 13.sp
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("mobile_adb_shell_input")
                                    )
                                    Button(
                                        onClick = { executeShellCommandUi(shellInput) },
                                        enabled = !isRunningShell && shellInput.isNotBlank(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = palette.onAccent
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        modifier = Modifier
                                            .height(52.dp)
                                            .testTag("mobile_adb_shell_run_btn")
                                    ) {
                                        if (isRunningShell) {
                                            CircularProgressIndicator(strokeWidth = 2.dp, color = palette.onAccent, modifier = Modifier.size(18.dp))
                                        } else {
                                            Icon(Icons.Default.PlayArrow, contentDescription = "Run", modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { showAiDialog = true },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF7C3AED),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("mobile_adb_ask_ai_btn")
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Ask ADB AI", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { shellOutput = "" },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, palette.borderStrong)
                                    ) {
                                        Text("Clear", color = palette.textSecondary, fontSize = 13.sp)
                                    }
                                }

                                // Monospace Terminal Output
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF060911),
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(12.dp)
                                    ) {
                                        Text(
                                            text = shellOutput.ifBlank { "$ _" },
                                            color = Color(0xFF86EFAC),
                                            fontFamily = MonoFontFamily,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }

                        MobileAdbTab.SYSTEM -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                fun runSysAction(label: String, cmd: String) {
                                    scope.launch {
                                        isRunningSystemCmd = true
                                        val res = runAdbShellRouted(cmd)
                                        isRunningSystemCmd = false
                                        Toast.makeText(
                                            context,
                                            if (res.success) "$label applied" else res.error.ifBlank { "Action failed" },
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }

                                // Default Home Launcher
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = palette.surface,
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("Default TV Home App", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    runSysAction(
                                                        "RNA. TV Default Home",
                                                        "cmd package set-home-activity com.frostysys.rnatv/com.frostysys.MainActivity && cmd role add-role-holder android.app.role.HOME com.frostysys.rnatv 2>/dev/null; echo OK"
                                                    )
                                                },
                                                enabled = !isRunningSystemCmd,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Set RNA. TV", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    runSysAction(
                                                        "Stock TV Home",
                                                        "pm enable com.google.android.tvlauncher 2>/dev/null; pm enable com.google.android.leanbacklauncher 2>/dev/null; cmd package set-home-activity com.google.android.tvlauncher/.MainActivity 2>/dev/null || cmd package set-home-activity com.google.android.leanbacklauncher/.MainActivity 2>/dev/null; echo OK"
                                                    )
                                                },
                                                enabled = !isRunningSystemCmd,
                                                shape = RoundedCornerShape(12.dp),
                                                border = BorderStroke(1.dp, palette.borderStrong),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Restore Stock", color = palette.textPrimary, fontSize = 12.5.sp)
                                            }
                                        }
                                    }
                                }

                                // Animation Speeds
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = palette.surface,
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("TV Animation Speed", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            listOf("Off (0x)" to "0.0", "Fast (0.5x)" to "0.5", "Normal (1x)" to "1.0").forEach { (lbl, scale) ->
                                                OutlinedButton(
                                                    onClick = {
                                                        runSysAction(
                                                            "Animations $lbl",
                                                            "settings put global window_animation_scale $scale && settings put global transition_animation_scale $scale && settings put global animator_duration_scale $scale && echo OK"
                                                        )
                                                    },
                                                    enabled = !isRunningSystemCmd,
                                                    shape = RoundedCornerShape(12.dp),
                                                    border = BorderStroke(1.dp, palette.borderStrong),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(lbl, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Display DPI
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = palette.surface,
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("TV Display Density (DPI)", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            listOf("240" to "wm density 240", "320" to "wm density 320", "Reset" to "wm density reset").forEach { (lbl, cmd) ->
                                                OutlinedButton(
                                                    onClick = { runSysAction("DPI $lbl", cmd) },
                                                    enabled = !isRunningSystemCmd,
                                                    shape = RoundedCornerShape(12.dp),
                                                    border = BorderStroke(1.dp, palette.borderStrong),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(lbl, color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Maintenance
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = palette.surface,
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("Maintenance", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { runSysAction("Cache Trim", "pm trim-caches 999999999999 && echo OK") },
                                                enabled = !isRunningSystemCmd,
                                                shape = RoundedCornerShape(12.dp),
                                                border = BorderStroke(1.dp, palette.borderStrong),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Default.CleaningServices, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Trim Caches", color = palette.textPrimary, fontSize = 12.5.sp)
                                            }
                                            Button(
                                                onClick = { showRebootConfirm = true },
                                                enabled = !isRunningSystemCmd,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Reboot TV", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // TV App Action Dialog
    selectedApp?.let { app ->
        AlertDialog(
            onDismissRequest = { if (!isRunningAppAction) selectedApp = null },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            shape = RoundedCornerShape(22.dp),
            title = {
                Column {
                    Text(app.label, fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Text(app.packageName, fontFamily = MonoFontFamily, fontSize = 11.5.sp, color = palette.textMuted)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fun performAction(actionKey: String, directBlock: suspend () -> AdbCommandResult, successToast: String) {
                        scope.launch {
                            isRunningAppAction = true
                            val ip = tvIpInput.trim()
                            val res = if (useBridgeActive && ip.isNotBlank() && bridgeStatus.reachable) {
                                RnaControllerNetworkBridge.performTvAppActionViaBridge(ip, app.packageName, actionKey, app.isSystem)
                            } else {
                                directBlock()
                            }
                            isRunningAppAction = false
                            selectedApp = null
                            Toast.makeText(
                                context,
                                if (res.success) successToast else res.error.ifBlank { "Action failed" },
                                Toast.LENGTH_SHORT
                            ).show()
                            if (res.success && (actionKey == "DISABLE" || actionKey == "ENABLE" || actionKey == "UNINSTALL")) {
                                loadTvApps()
                            }
                        }
                    }

                    MobileAppActionDialogRow(palette, "Launch on TV", Icons.Default.PlayArrow, EmeraldSuccess, !isRunningAppAction) {
                        performAction("LAUNCH", { RnaAdbEngine.launchPackage(app.packageName) }, "Launched ${app.label}")
                    }
                    MobileAppActionDialogRow(
                        palette,
                        if (app.isEnabled) "Disable App" else "Enable App",
                        Icons.Default.StopCircle,
                        Color(0xFFFBBF24),
                        !isRunningAppAction
                    ) {
                        if (app.isEnabled) {
                            performAction("DISABLE", { RnaAdbEngine.disablePackage(app.packageName) }, "Disabled ${app.label}")
                        } else {
                            performAction("ENABLE", { RnaAdbEngine.enablePackage(app.packageName) }, "Enabled ${app.label}")
                        }
                    }
                    MobileAppActionDialogRow(palette, "Force Stop", Icons.Default.Close, palette.accent, !isRunningAppAction) {
                        performAction("FORCE_STOP", { RnaAdbEngine.forceStopPackage(app.packageName) }, "Force stopped ${app.label}")
                    }
                    MobileAppActionDialogRow(palette, "Uninstall", Icons.Default.Delete, palette.danger, !isRunningAppAction) {
                        performAction("UNINSTALL", { RnaAdbEngine.uninstallPackage(app.packageName, app.isSystem) }, "Uninstalled ${app.label}")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedApp = null }, enabled = !isRunningAppAction) {
                    Text("Close", color = palette.textSecondary)
                }
            }
        )
    }

    // ADB AI Dialog
    if (showAiDialog) {
        AlertDialog(
            onDismissRequest = { if (!isAskingAi) showAiDialog = false },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            shape = RoundedCornerShape(22.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFA78BFA))
                    Text("ADB Shell AI", fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = aiPrompt,
                        onValueChange = { aiPrompt = it },
                        placeholder = { Text("e.g. disable bloatware, set 0.5x animations, show Wi-Fi IP...", color = palette.textMuted, fontSize = 12.5.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = Color(0xFFA78BFA),
                            unfocusedBorderColor = palette.borderStrong
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            scope.launch {
                                isAskingAi = true
                                aiSuggestion = RnaAdbAiAssistant.generateAdbCommands(context, aiPrompt)
                                isAskingAi = false
                            }
                        },
                        enabled = !isAskingAi && aiPrompt.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED), contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isAskingAi) {
                            CircularProgressIndicator(strokeWidth = 2.dp, color = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Thinking...")
                        } else {
                            Text("Generate Command", fontWeight = FontWeight.Bold)
                        }
                    }

                    aiSuggestion?.let { s ->
                        if (!s.error.isNullOrBlank()) {
                            Text(s.error, color = palette.danger, fontSize = 12.5.sp)
                        } else {
                            if (s.explanation.isNotBlank()) {
                                Text(s.explanation, color = palette.textPrimary, fontSize = 13.sp)
                            }
                            s.commands.forEach { cmd ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF060911),
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = cmd,
                                            color = Color(0xFF86EFAC),
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Button(
                                            onClick = {
                                                shellInput = cmd
                                                showAiDialog = false
                                                executeShellCommandUi(cmd)
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = Color(0xFF041019)),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Run", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAiDialog = false }, enabled = !isAskingAi) {
                    Text("Close", color = palette.textSecondary)
                }
            }
        )
    }

    if (showRebootConfirm) {
        AlertDialog(
            onDismissRequest = { showRebootConfirm = false },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Reboot TV?", fontWeight = FontWeight.Bold) },
            text = { Text("Your Android TV will restart immediately.") },
            confirmButton = {
                Button(
                    onClick = {
                        showRebootConfirm = false
                        scope.launch { runAdbShellRouted("reboot") }
                        Toast.makeText(context, "Reboot command sent", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White)
                ) {
                    Text("Reboot", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRebootConfirm = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun MobileAdbActionCard(
    palette: MobilePalette,
    title: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier
            .heightIn(min = 92.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
            }
            Text(
                text = title,
                color = palette.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RemoteMiniKey(
    palette: MobilePalette,
    icon: ImageVector,
    contentDescription: String,
    tint: Color = palette.textPrimary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.size(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun MobileAppActionDialogRow(
    palette: MobilePalette,
    label: String,
    icon: ImageVector,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
            Text(label, color = palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}

private fun queryUriMeta(context: Context, uri: Uri): Pair<String, Long> {
    var name = ""
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = c.getString(nameIdx).orEmpty()
                if (sizeIdx >= 0) size = c.getLong(sizeIdx)
            }
        }
    }
    if (size <= 0L) {
        runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length > 0L) size = afd.length
            }
        }
    }
    return name to size
}

private suspend fun savePngToPhoneGallery(context: Context, pngBytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
    val fileName = "RNA_TV_${System.currentTimeMillis()}.png"
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RNA_TV")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
            resolver.openOutputStream(uri)?.use { out ->
                out.write(pngBytes)
                out.flush()
            } ?: return@withContext false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "RNA_TV")
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { it.write(pngBytes) }
            true
        }
    } catch (_: Exception) {
        false
    }
}
