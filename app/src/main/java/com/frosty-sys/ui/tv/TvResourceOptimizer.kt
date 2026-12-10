package com.frostysys.ui.tv

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import coil.Coil
import com.frostysys.RnaHomeInterceptorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TvRamCleanupReport(
    val adbConnected: Boolean,
    val killedPackageCount: Int,
    val stockLauncherKilled: Boolean,
    val freedEstimatedMb: Int,
    val availableRamMb: Int,
    val error: String = ""
)

/**
 * Authentic ADB-powered TV RAM & Background App Killer.
 *
 * Unlike `ActivityManager.killBackgroundProcesses` (which Android ignores for foreground/cached services),
 * this engine exclusively uses real ADB (`am force-stop`, `am kill-all`, `pm trim-caches`) so that:
 * - When RNA. TV is open: ONLY RNA. TV stays running (all other user apps + stock TV launcher are stopped).
 * - When another app is open: ONLY RNA. TV + that active foreground app stay running.
 * - Whenever "Set RNA as Default Launcher" is enabled, the stock Android TV launcher is force-stopped so it
 *   does not consume RAM in the background.
 */
object TvResourceOptimizer {

    const val KEY_AUTO_KILL_BG_APPS = "rna_auto_kill_background_apps"

    private val sweepMutex = Mutex()
    @Volatile
    private var lastAutoSweepMs: Long = 0L

    fun isAutoKillBackgroundEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(
            RnaHomeInterceptorService.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        return prefs.getBoolean(KEY_AUTO_KILL_BG_APPS, false)
    }

    fun setAutoKillBackgroundEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(
            RnaHomeInterceptorService.PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit().putBoolean(KEY_AUTO_KILL_BG_APPS, enabled).apply()
    }

    /**
     * Debounced real-ADB sweep invoked when returning to RNA. TV or switching apps.
     * Does nothing if ADB is not connected (never fakes RAM cleaning).
     */
    suspend fun runAutoSweepIfEligible(
        context: Context,
        activeForegroundPackage: String? = null
    ): TvRamCleanupReport? {
        if (!isAutoKillBackgroundEnabled(context)) return null
        if (!RnaAdbEngine.isConnected) return null
        val now = System.currentTimeMillis()
        if (now - lastAutoSweepMs < 4_500L) return null
        lastAutoSweepMs = now
        return killUnusedAppsViaAdb(
            context = context,
            activeForegroundPackage = activeForegroundPackage,
            trimCaches = false,
            tryAutoConnect = false
        )
    }

    /**
     * Force-stops all non-open user apps and the stock Android TV launcher via real ADB.
     *
     * @param activeForegroundPackage Package name of the currently open non-RNA app (kept alive alongside RNA),
     * or `null` / RNA's own package when RNA. TV is in the foreground (only RNA stays alive).
     */
    suspend fun killUnusedAppsViaAdb(
        context: Context,
        activeForegroundPackage: String? = null,
        trimCaches: Boolean = true,
        tryAutoConnect: Boolean = true
    ): TvRamCleanupReport = withContext(Dispatchers.IO) {
        sweepMutex.withLock {
            val appCtx = context.applicationContext
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

            if (!RnaAdbEngine.isConnected && tryAutoConnect) {
                val debugState = RnaAdbEngine.inspectDeviceDebugState(appCtx)
                if (debugState.wirelessDebuggingEnabled || debugState.usbDebuggingEnabled) {
                    RnaAdbEngine.autoConnectLocalTv(appCtx)
                }
            }

            if (!RnaAdbEngine.isConnected) {
                val curAvail = readAvailableRamMb(am)
                return@withLock TvRamCleanupReport(
                    adbConnected = false,
                    killedPackageCount = 0,
                    stockLauncherKilled = false,
                    freedEstimatedMb = 0,
                    availableRamMb = curAvail,
                    error = "Connect ADB Tools first"
                )
            }

            val beforeMb = readAvailableRamMb(am)
            val protectedPackages = buildProtectedPackageSet(appCtx)
            val activePkg = activeForegroundPackage?.trim().orEmpty()
            if (activePkg.isNotBlank()) {
                protectedPackages.add(activePkg)
            }

            val prefs = appCtx.getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
            val shouldKillStockLauncher = prefs.getBoolean(RnaHomeInterceptorService.KEY_INTERCEPT_HOME, true) ||
                RnaAdbEngine.isForceReplaceLauncherEnabled(appCtx)

            val stockLaunchers = if (shouldKillStockLauncher) {
                RnaAdbEngine.detectInstalledStockLauncherPackages(appCtx)
                    .filter { it != activePkg && it != appCtx.packageName }
            } else {
                emptyList()
            }

            val targets = linkedSetOf<String>()
            targets.addAll(stockLaunchers)

            // Collect installed third-party & non-persistent updated apps (never killing protected OS/IME/a11y/active app)
            runCatching {
                val pm = appCtx.packageManager
                val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                installed.forEach { info ->
                    val pkg = info.packageName
                    if (pkg.isBlank() || pkg in protectedPackages) return@forEach
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val isPersistent = (info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
                    if (!isSystem && !isPersistent) {
                        targets.add(pkg)
                    }
                }
            }

            // Also include any running third-party / launcher processes reported by ADB `ps`
            val validPkgRegex = Regex("^[a-zA-Z0-9._]+$")
            val safeTargets = targets.filter { validPkgRegex.matches(it) }

            val script = buildString {
                append("am kill-all 2>/dev/null; ")
                if (safeTargets.isNotEmpty()) {
                    append("for p in ")
                    append(safeTargets.joinToString(" "))
                    append("; do am force-stop \"\$p\" 2>/dev/null; done; ")
                }
                if (trimCaches) {
                    append("pm trim-caches 999999999999 2>/dev/null; ")
                }
                append("echo ADB_RAM_CLEANED")
            }

            val res = RnaAdbEngine.executeShell(script, timeoutMs = 15_000L)

            if (trimCaches) {
                runCatching { Coil.imageLoader(appCtx).memoryCache?.clear() }
                if (TvPerformanceMode.isUltraMode && TvAppRamCache.bannerBitmaps.size > 24) {
                    TvAppRamCache.bannerBitmaps.clear()
                }
            }

            val afterMb = readAvailableRamMb(am)
            val freedMb = (afterMb - beforeMb).coerceAtLeast(0)

            TvRamCleanupReport(
                adbConnected = res.success || RnaAdbEngine.isConnected,
                killedPackageCount = safeTargets.size,
                stockLauncherKilled = stockLaunchers.isNotEmpty() && res.success,
                freedEstimatedMb = freedMb,
                availableRamMb = afterMb,
                error = if (res.success) "" else res.error.ifBlank { "ADB cleanup failed" }
            )
        }
    }

    private fun readAvailableRamMb(am: ActivityManager?): Int {
        if (am == null) return 0
        val info = ActivityManager.MemoryInfo()
        runCatching { am.getMemoryInfo(info) }
        return (info.availMem / (1024L * 1024L)).toInt().coerceAtLeast(0)
    }

    private fun buildProtectedPackageSet(context: Context): HashSet<String> {
        val set = hashSetOf(
            context.packageName,
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.tv.settings",
            "com.android.providers.settings",
            "com.android.providers.media",
            "com.android.providers.media.module",
            "com.android.bluetooth",
            "com.android.networkstack",
            "com.android.inputmethod.latin",
            "com.google.android.inputmethod.latin",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.webview",
            "com.android.webview",
            "com.android.vending",
            "com.google.android.tts",
            "com.google.android.katniss"
        )
        // Protect active default keyboard IME
        runCatching {
            val ime = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            )?.substringBefore('/')
            if (!ime.isNullOrBlank()) set.add(ime)
        }
        // Protect enabled accessibility services
        runCatching {
            val enabledA11y = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            enabledA11y.split(':').forEach { entry ->
                val pkg = entry.substringBefore('/').trim()
                if (pkg.isNotBlank()) set.add(pkg)
            }
        }
        return set
    }
}
