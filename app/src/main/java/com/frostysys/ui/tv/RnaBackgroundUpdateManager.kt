package com.frostysys.ui.tv

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frostysys.BuildConfig
import com.frostysys.ui.theme.DisplayFontFamily
import com.frostysys.ui.theme.MonoFontFamily
import com.frostysys.util.RnaApkVerifier
import com.frostysys.util.RnaUnifiedApkDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Application-scoped background updater for RNA. TV & RNA Plugin APKs.
 * Downloads survive drawer closure / backgrounding, persist pending READY or CHECKSUM_FAILED state
 * in SharedPreferences, and never pop installers over other apps while in the background.
 */
object RnaBackgroundUpdateManager {

    private const val PREF_NAME = "rna_background_updates"
    const val KEY_PENDING_PATH = "pending_update_path"
    const val KEY_PENDING_STATE = "pending_update_state"
    const val KEY_PENDING_TARGET = "pending_update_target"
    const val KEY_PENDING_VERSION = "pending_update_version"
    const val KEY_PENDING_EXPECTED_SHA = "pending_update_expected_sha"
    const val KEY_PENDING_ACTUAL_SHA = "pending_update_actual_sha"
    const val KEY_PENDING_REASON = "pending_update_reason"
    const val KEY_PENDING_SIZE_MB = "pending_update_size_mb"

    const val STATE_READY = "READY"
    const val STATE_CHECKSUM_FAILED = "CHECKSUM_FAILED"
    const val TARGET_TV = "TV"
    const val TARGET_PLUGIN = "PLUGIN"

    data class PendingUpdate(
        val apkFile: File,
        val state: String,
        val target: String,
        val version: String,
        val expectedSha: String,
        val actualSha: String,
        val reason: String,
        val sizeMb: Float
    ) {
        val isChecksumFailed: Boolean get() = state == STATE_CHECKSUM_FAILED
        val displayTarget: String get() = if (target == TARGET_PLUGIN) "RNA Plugin" else "RNA. TV"
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var foregroundCount = 0

    val isAppInForeground: Boolean
        get() = foregroundCount > 0

    private var tvJob: Job? = null
    private var pluginJob: Job? = null

    private val _tvStatus = MutableStateFlow<ApkDownloadStatus>(ApkDownloadStatus.Idle)
    val tvStatus: StateFlow<ApkDownloadStatus> = _tvStatus.asStateFlow()

    private val _pluginStatus = MutableStateFlow<ApkDownloadStatus>(ApkDownloadStatus.Idle)
    val pluginStatus: StateFlow<ApkDownloadStatus> = _pluginStatus.asStateFlow()

    private val _pluginStatusText = MutableStateFlow("")
    val pluginStatusText: StateFlow<String> = _pluginStatusText.asStateFlow()

    private val _pendingUpdate = MutableStateFlow<PendingUpdate?>(null)
    val pendingUpdate: StateFlow<PendingUpdate?> = _pendingUpdate.asStateFlow()

    private val _bannerDismissedForSession = MutableStateFlow(false)
    val bannerDismissedForSession: StateFlow<Boolean> = _bannerDismissedForSession.asStateFlow()

    fun dismissBannerForSession() {
        _bannerDismissedForSession.value = true
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun init(context: Context) {
        appContext = context.applicationContext
        reloadPendingFromPrefs(context.applicationContext)
    }

    fun onActivityStarted() {
        foregroundCount++
        appContext?.let { reloadPendingFromPrefs(it) }
    }

    fun onActivityStopped() {
        foregroundCount = (foregroundCount - 1).coerceAtLeast(0)
    }

    fun reloadPendingFromPrefs(context: Context) {
        val p = prefs(context)
        val path = p.getString(KEY_PENDING_PATH, "").orEmpty()
        val state = p.getString(KEY_PENDING_STATE, "").orEmpty()
        val target = p.getString(KEY_PENDING_TARGET, "").orEmpty()
        if (path.isBlank() || (state != STATE_READY && state != STATE_CHECKSUM_FAILED)) {
            _pendingUpdate.value = null
            return
        }
        val file = File(path)
        val savedVersion = p.getString(KEY_PENDING_VERSION, "").orEmpty()
        val resolvedTarget = target.ifBlank { TARGET_TV }
        val normalizedSavedVer = RnaUpdateManager.normalizeVersionString(savedVersion)
        val normalizedInstalledVer = RnaUpdateManager.normalizeVersionString(BuildConfig.VERSION_NAME)
        val alreadyInstalledTv = resolvedTarget == TARGET_TV &&
            normalizedSavedVer.isNotBlank() &&
            normalizedSavedVer == normalizedInstalledVer
        if (!file.exists() || file.length() < 10_000L || alreadyInstalledTv) {
            clearPendingPrefs(context)
            _pendingUpdate.value = null
            if (resolvedTarget == TARGET_PLUGIN && _pluginStatus.value !is ApkDownloadStatus.Downloading) {
                _pluginStatus.value = ApkDownloadStatus.Idle
                _pluginStatusText.value = ""
            } else if (resolvedTarget == TARGET_TV && _tvStatus.value !is ApkDownloadStatus.Downloading) {
                _tvStatus.value = ApkDownloadStatus.Idle
            }
            return
        }
        val pending = PendingUpdate(
            apkFile = file,
            state = state,
            target = resolvedTarget,
            version = savedVersion,
            expectedSha = p.getString(KEY_PENDING_EXPECTED_SHA, "").orEmpty(),
            actualSha = p.getString(KEY_PENDING_ACTUAL_SHA, "").orEmpty(),
            reason = p.getString(KEY_PENDING_REASON, "").orEmpty(),
            sizeMb = p.getFloat(KEY_PENDING_SIZE_MB, file.length().toFloat() / (1024f * 1024f))
        )
        _pendingUpdate.value = pending
        val statusObj = if (pending.isChecksumFailed) {
            ApkDownloadStatus.ChecksumFailed(
                apkFile = pending.apkFile,
                expectedSha = pending.expectedSha,
                actualSha = pending.actualSha,
                reason = pending.reason.ifBlank { "SHA-256 checksum unavailable" },
                downloadedMb = pending.sizeMb
            )
        } else {
            ApkDownloadStatus.Completed(pending.apkFile, pending.sizeMb)
        }
        if (pending.target == TARGET_PLUGIN) {
            if (_pluginStatus.value !is ApkDownloadStatus.Downloading) _pluginStatus.value = statusObj
        } else {
            if (_tvStatus.value !is ApkDownloadStatus.Downloading) _tvStatus.value = statusObj
        }
    }

    private fun savePending(context: Context, pending: PendingUpdate) {
        prefs(context).edit()
            .putString(KEY_PENDING_PATH, pending.apkFile.absolutePath)
            .putString(KEY_PENDING_STATE, pending.state)
            .putString(KEY_PENDING_TARGET, pending.target)
            .putString(KEY_PENDING_VERSION, pending.version)
            .putString(KEY_PENDING_EXPECTED_SHA, pending.expectedSha)
            .putString(KEY_PENDING_ACTUAL_SHA, pending.actualSha)
            .putString(KEY_PENDING_REASON, pending.reason)
            .putFloat(KEY_PENDING_SIZE_MB, pending.sizeMb)
            .apply()
        _bannerDismissedForSession.value = false
        _pendingUpdate.value = pending
    }

    private fun clearPendingPrefs(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING_PATH)
            .remove(KEY_PENDING_STATE)
            .remove(KEY_PENDING_TARGET)
            .remove(KEY_PENDING_VERSION)
            .remove(KEY_PENDING_EXPECTED_SHA)
            .remove(KEY_PENDING_ACTUAL_SHA)
            .remove(KEY_PENDING_REASON)
            .remove(KEY_PENDING_SIZE_MB)
            .apply()
    }

    fun cancelPendingUpdate(context: Context, deleteFile: Boolean = true) {
        val current = _pendingUpdate.value
        val path = current?.apkFile?.absolutePath ?: prefs(context).getString(KEY_PENDING_PATH, "").orEmpty()
        if (deleteFile && path.isNotBlank()) {
            runCatching { File(path).takeIf { it.exists() }?.delete() }
        }
        val target = current?.target ?: prefs(context).getString(KEY_PENDING_TARGET, "").orEmpty()
        clearPendingPrefs(context)
        _pendingUpdate.value = null
        if (target == TARGET_PLUGIN) {
            _pluginStatus.value = ApkDownloadStatus.Idle
            _pluginStatusText.value = ""
        } else if (target == TARGET_TV) {
            _tvStatus.value = ApkDownloadStatus.Idle
        }
    }

    fun clearTargetState(context: Context, target: String, deleteFile: File? = null) {
        if (deleteFile != null) {
            runCatching { if (deleteFile.exists()) deleteFile.delete() }
        }
        val current = _pendingUpdate.value
        if (current != null && current.target == target) {
            clearPendingPrefs(context)
            _pendingUpdate.value = null
        }
        if (target == TARGET_PLUGIN) {
            _pluginStatus.value = ApkDownloadStatus.Idle
            _pluginStatusText.value = ""
        } else {
            _tvStatus.value = ApkDownloadStatus.Idle
        }
    }

    fun installPendingUpdate(context: Context): Boolean {
        val pending = _pendingUpdate.value ?: return false
        val launched = promptInstallApkFile(context, pending.apkFile)
        if (launched) {
            clearPendingPrefs(context)
            _pendingUpdate.value = null
        }
        return launched
    }

    fun cancelTvDownload() {
        tvJob?.cancel()
        tvJob = null
        _tvStatus.value = ApkDownloadStatus.Idle
    }

    fun cancelPluginDownload() {
        pluginJob?.cancel()
        pluginJob = null
        _pluginStatus.value = ApkDownloadStatus.Idle
        _pluginStatusText.value = ""
    }

    fun startTvUpdateDownload(
        context: Context,
        primaryUrl: String = "",
        fallbackUrl: String? = null,
        targetFileName: String = "",
        versionLabel: String = "",
        expectedSha256Hint: String = "",
        checksumsUrlHint: String = ""
    ) {
        if (BuildConfig.IS_FDROID) return
        val appCtx = context.applicationContext
        val launchCtx = if (context is android.app.Activity) context else appCtx
        appContext = appCtx
        if (_tvStatus.value is ApkDownloadStatus.Downloading && tvJob?.isActive == true) return
        if (!hasActiveInternetConnection(appCtx)) {
            _tvStatus.value = ApkDownloadStatus.Error("No internet connection")
            return
        }
        // U-1: Purge stale persisted READY/CHECKSUM_FAILED state before starting a fresh download
        clearPendingPrefs(appCtx)
        _pendingUpdate.value = null

        val remoteVer = versionLabel.ifBlank { RnaUpdateManager.cachedUpdateInfo?.remoteVersionNormalized.orEmpty() }
            .ifBlank { BuildConfig.VERSION_NAME }
        val resolvedFallback = fallbackUrl?.takeIf { it.isNotBlank() }
            ?: RnaUnifiedApkDownloader.buildReleaseApkFallbackUrl(remoteVer)
        val resolvedPrimary = primaryUrl.ifBlank { resolvedFallback }
        val resolvedFileName = targetFileName.ifBlank { "RNA-v$remoteVer-github.apk" }

        _tvStatus.value = ApkDownloadStatus.Downloading(0f, 0f, 0f, 0.02f)
        tvJob = appScope.launch {
            val urlsToTry = listOfNotNull(
                resolvedPrimary.takeIf { it.isNotBlank() },
                resolvedFallback.takeIf { it.isNotBlank() && it != resolvedPrimary }
            ).distinct()
            downloadAndVerify(
                context = appCtx,
                launchContext = launchCtx,
                target = TARGET_TV,
                expectedPackageName = appCtx.packageName,
                requireUpgradeVersion = true,
                urlsToTry = urlsToTry,
                originalReleaseUrl = resolvedPrimary,
                targetFileName = resolvedFileName,
                versionLabel = remoteVer,
                expectedSha256Hint = expectedSha256Hint,
                checksumsUrlHint = checksumsUrlHint,
                statusFlow = _tvStatus,
                statusTextFlow = null
            )
        }
    }

    fun startPluginUpdateDownload(
        context: Context,
        preferredUrl: String = "",
        preferredAssetName: String = "",
        versionLabel: String = "",
        expectedSha256Hint: String = "",
        checksumsUrlHint: String = ""
    ) {
        if (BuildConfig.IS_FDROID) return
        val appCtx = context.applicationContext
        val launchCtx = if (context is android.app.Activity) context else appCtx
        appContext = appCtx
        if (_pluginStatus.value is ApkDownloadStatus.Downloading && pluginJob?.isActive == true) return
        if (!hasActiveInternetConnection(appCtx)) {
            _pluginStatusText.value = "No internet connection"
            _pluginStatus.value = ApkDownloadStatus.Error("No internet connection")
            return
        }
        // U-1: Purge stale persisted READY/CHECKSUM_FAILED state before starting a fresh plugin download
        clearPendingPrefs(appCtx)
        _pendingUpdate.value = null
        _pluginStatusText.value = "Preparing download..."
        _pluginStatus.value = ApkDownloadStatus.Downloading(0f, 0f, 0f, 0.02f)
        pluginJob = appScope.launch {
            val feed = if (preferredUrl.isBlank()) RnaUpdateManager.fetchLatestPluginFeed() else null
            val asset = if (preferredUrl.isNotBlank()) {
                Triple(
                    preferredUrl,
                    preferredAssetName.ifBlank { "RNA-Plugin-v0.05-github.apk" },
                    RnaUpdateManager.GITHUB_RELEASES_PAGE_URL
                )
            } else {
                RnaUpdateManager.findPluginApkAssetFromGitHub()
            }
            if (asset == null) {
                val msg = "RNA Plugin APK was not found on GitHub Releases."
                _pluginStatusText.value = msg
                _pluginStatus.value = ApkDownloadStatus.Error(msg)
                return@launch
            }
            val (originalUrl, assetName, _) = asset
            if (!RnaApkVerifier.isTrustedReleaseUrl(originalUrl)) {
                val msg = "Blocked untrusted plugin download URL."
                _pluginStatusText.value = msg
                _pluginStatus.value = ApkDownloadStatus.Error(msg)
                return@launch
            }
            val pagesMirror = "$RNA_APPS_BASE_URL/plugin/plugin.apk"
            val urlsToTry = buildList {
                add(originalUrl)
                if (!originalUrl.equals(pagesMirror, ignoreCase = true)) add(pagesMirror)
            }
            val shaHint = expectedSha256Hint.ifBlank { feed?.expectedSha256.orEmpty() }
            val sumsHint = checksumsUrlHint.ifBlank { feed?.checksumsUrl.orEmpty() }
            val resolvedVersion = versionLabel.ifBlank { feed?.version.orEmpty() }
            downloadAndVerify(
                context = appCtx,
                launchContext = launchCtx,
                target = TARGET_PLUGIN,
                expectedPackageName = RnaUpdateManager.RNA_PLUGIN_PACKAGE,
                requireUpgradeVersion = false,
                urlsToTry = urlsToTry,
                originalReleaseUrl = originalUrl,
                targetFileName = assetName,
                versionLabel = resolvedVersion,
                expectedSha256Hint = shaHint,
                checksumsUrlHint = sumsHint,
                statusFlow = _pluginStatus,
                statusTextFlow = _pluginStatusText
            )
        }
    }

    private suspend fun downloadAndVerify(
        context: Context,
        launchContext: Context,
        target: String,
        expectedPackageName: String,
        requireUpgradeVersion: Boolean,
        urlsToTry: List<String>,
        originalReleaseUrl: String,
        targetFileName: String,
        versionLabel: String,
        expectedSha256Hint: String,
        checksumsUrlHint: String,
        statusFlow: MutableStateFlow<ApkDownloadStatus>,
        statusTextFlow: MutableStateFlow<String>?
    ) {
        val outcome = RnaUnifiedApkDownloader.downloadAndVerify(
            req = RnaUnifiedApkDownloader.Request(
                context = context,
                urlsToTry = urlsToTry,
                originalReleaseUrl = originalReleaseUrl,
                targetFileName = targetFileName,
                expectedPackageName = expectedPackageName,
                requireUpgradeVersion = requireUpgradeVersion,
                isStoreApk = false,
                expectedSha256Hint = expectedSha256Hint,
                checksumsUrlHint = checksumsUrlHint,
                missingMessage = "Download failed",
                restrictToTrustedHosts = true
            ),
            onStatus = { status -> statusFlow.value = status },
            onPhaseText = { phase -> statusTextFlow?.value = phase }
        )

        when (outcome) {
            is RnaUnifiedApkDownloader.Outcome.Ready -> {
                val pending = PendingUpdate(
                    apkFile = outcome.apkFile,
                    state = STATE_READY,
                    target = target,
                    version = versionLabel,
                    expectedSha = outcome.expectedSha256,
                    actualSha = outcome.actualSha256,
                    reason = "",
                    sizeMb = outcome.sizeMb
                )
                savePending(context, pending)
                if (isAppInForeground) {
                    withContext(Dispatchers.Main) {
                        if (promptInstallApkFile(launchContext, outcome.apkFile)) {
                            clearPendingPrefs(context)
                            _pendingUpdate.value = null
                        }
                    }
                }
            }
            is RnaUnifiedApkDownloader.Outcome.ChecksumUnavailable -> {
                val pending = PendingUpdate(
                    apkFile = outcome.apkFile,
                    state = STATE_CHECKSUM_FAILED,
                    target = target,
                    version = versionLabel,
                    expectedSha = outcome.expectedSha256,
                    actualSha = outcome.actualSha256,
                    reason = outcome.reason,
                    sizeMb = outcome.sizeMb
                )
                savePending(context, pending)
            }
            is RnaUnifiedApkDownloader.Outcome.Failed -> {
                withContext(Dispatchers.Main) {
                    if (isAppInForeground) {
                        Toast.makeText(context, outcome.reason, Toast.LENGTH_LONG).show()
                    }
                }
            }
            is RnaUnifiedApkDownloader.Outcome.Cancelled -> Unit
        }
    }
}

/**
 * Persistent in-app overlay banner shown whenever a background download completes or fails SHA-256
 * verification while the app was closed or in the background. Stays visible until Install/Cancel.
 */
@Composable
fun PendingUpdateBannerHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pending by RnaBackgroundUpdateManager.pendingUpdate.collectAsState()
    val dismissed by RnaBackgroundUpdateManager.bannerDismissedForSession.collectAsState()
    val item = pending ?: return
    if (dismissed) return
    val isChecksumFail = item.isChecksumFailed
    val primaryFocus = remember { FocusRequester() }
    var primaryFocused by remember { mutableStateOf(false) }
    var cancelFocused by remember { mutableStateOf(false) }

    LaunchedEffect(item.apkFile.absolutePath, item.state) {
        runCatching { primaryFocus.requestFocus() }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF141620),
            border = BorderStroke(
                1.dp,
                if (isChecksumFail) Color(0xFFF59E0B).copy(alpha = 0.55f) else Color(0x28FFFFFF)
            ),
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
                    ) {
                        RnaBackgroundUpdateManager.dismissBannerForSession()
                        true
                    } else {
                        false
                    }
                }
                .testTag("pending_update_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1A1C28))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = if (isChecksumFail) {
                            "SHA-256 checksum unavailable"
                        } else {
                            "${item.displayTarget}${if (item.version.isNotBlank()) " v${item.version}" else ""} ready"
                        },
                        color = if (isChecksumFail) Color(0xFFF59E0B) else Color.White,
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val detailLine = if (isChecksumFail) {
                        when {
                            item.expectedSha.isNotBlank() && item.actualSha.isNotBlank() ->
                                "exp ${item.expectedSha.take(10)}… · got ${item.actualSha.take(10)}…"
                            item.reason.isNotBlank() -> item.reason
                            else -> item.apkFile.name
                        }
                    } else {
                        String.format(Locale.US, "%s · %.1f MB", item.apkFile.name, item.sizeMb)
                    }
                    Text(
                        text = detailLine,
                        color = Color(0xFF9E9FAF),
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { RnaBackgroundUpdateManager.cancelPendingUpdate(context, deleteFile = true) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (cancelFocused) Color.White else Color(0x28FFFFFF)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (cancelFocused) Color.White else Color.Transparent,
                        contentColor = if (cancelFocused) Color(0xFF10131C) else Color(0xFFCBD5E1)
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .onFocusChanged { cancelFocused = it.isFocused }
                        .testTag("pending_update_cancel_btn")
                ) {
                    Text("Cancel", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                }

                Button(
                    onClick = { RnaBackgroundUpdateManager.installPendingUpdate(context) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (primaryFocused) Color.White else Color(0xFF1C2030),
                        contentColor = if (primaryFocused) Color(0xFF10131C) else Color.White
                    ),
                    border = BorderStroke(1.dp, if (primaryFocused) Color.White else Color(0x28FFFFFF)),
                    modifier = Modifier
                        .height(48.dp)
                        .focusRequester(primaryFocus)
                        .onFocusChanged { primaryFocused = it.isFocused }
                        .testTag("pending_update_install_btn")
                ) {
                    Text(
                        text = if (isChecksumFail) "Install Anyway" else "Install",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                }
            }
        }
    }
}
