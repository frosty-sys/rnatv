package com.frostysys.ui.tv

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import coil.Coil
import com.frostysys.RnaHomeInterceptorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TvRamCleanupReport(
    val killedPackageCount: Int,
    val freedEstimatedMb: Int,
    val availableRamMb: Int
)

/**
 * Lightweight TV resource optimizer & background app process cleaner for Performance / Ultra modes.
 * Uses Android's standard KILL_BACKGROUND_PROCESSES API to safely terminate idle non-system,
 * non-foreground, non-IME background app processes and trims in-memory image caches.
 */
object TvResourceOptimizer {
    const val KEY_AUTO_KILL_BG_APPS = "rna_auto_kill_background_apps"
    @Volatile
    private var lastAutoSweepMs: Long = 0L

    fun isAutoKillBackgroundEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(
            RnaHomeInterceptorService.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        // Enabled by default whenever Performance or Ultra mode is active unless user explicitly turns it off
        return prefs.getBoolean(KEY_AUTO_KILL_BG_APPS, true)
    }

    fun setAutoKillBackgroundEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(
            RnaHomeInterceptorService.PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit().putBoolean(KEY_AUTO_KILL_BG_APPS, enabled).apply()
    }

    /**
     * Gentle debounced sweep invoked when returning to the Home launcher in Performance / Ultra modes.
     */
    suspend fun runAutoSweepIfEligible(context: Context): TvRamCleanupReport? {
        if (!TvPerformanceMode.isEnabled && !TvPerformanceMode.isUltraMode) return null
        if (!isAutoKillBackgroundEnabled(context)) return null
        val now = System.currentTimeMillis()
        if (now - lastAutoSweepMs < 25_000L) return null
        lastAutoSweepMs = now
        return killUnusedBackgroundApps(context, trimImageCaches = TvPerformanceMode.isUltraMode)
    }

    /**
     * Kills unused background app processes and optionally trims image caches to free TV RAM.
     */
    suspend fun killUnusedBackgroundApps(
        context: Context,
        trimImageCaches: Boolean = true
    ): TvRamCleanupReport = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return@withContext TvRamCleanupReport(0, 0, 0)

        val beforeMem = ActivityManager.MemoryInfo()
        runCatching { am.getMemoryInfo(beforeMem) }

        val protectedPackages = buildProtectedPackageSet(appCtx)
        val candidatePackages = linkedSetOf<String>()

        // 1. Running app processes currently in background (importance > FOREGROUND_SERVICE)
        runCatching {
            am.runningAppProcesses?.forEach { proc ->
                if (proc.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED ||
                    proc.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE
                ) {
                    proc.pkgList?.forEach { pkg ->
                        if (pkg.isNotBlank() && pkg !in protectedPackages) {
                            candidatePackages.add(pkg)
                        }
                    }
                }
            }
        }

        // 2. Installed non-core user apps (Android 6–15 safe: killBackgroundProcesses is a no-op if not running)
        runCatching {
            val pm = appCtx.packageManager
            val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            installed.forEach { info ->
                val pkg = info.packageName
                if (pkg.isBlank() || pkg in protectedPackages) return@forEach
                val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val isUpdatedSystem = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                val isPersistent = (info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
                if (!isPersistent && (!isSystem || isUpdatedSystem)) {
                    candidatePackages.add(pkg)
                }
            }
        }

        var killedCount = 0
        candidatePackages.forEach { pkg ->
            runCatching {
                am.killBackgroundProcesses(pkg)
                killedCount++
            }
        }

        if (trimImageCaches) {
            runCatching {
                Coil.imageLoader(appCtx).memoryCache?.clear()
            }
            if (TvPerformanceMode.isUltraMode) {
                // Keep icon bitmaps cached for fast grid display, trim bulky wide banners when unused
                if (TvAppRamCache.bannerBitmaps.size > 24) {
                    TvAppRamCache.bannerBitmaps.clear()
                }
            }
        }

        val afterMem = ActivityManager.MemoryInfo()
        runCatching { am.getMemoryInfo(afterMem) }
        val deltaMb = ((afterMem.availMem - beforeMem.availMem) / (1024L * 1024L)).toInt().coerceAtLeast(0)
        val availMb = (afterMem.availMem / (1024L * 1024L)).toInt().coerceAtLeast(0)

        TvRamCleanupReport(
            killedPackageCount = killedCount,
            freedEstimatedMb = deltaMb,
            availableRamMb = availMb
        )
    }

    private fun buildProtectedPackageSet(context: Context): Set<String> {
        val set = hashSetOf(
            context.packageName,
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.tv.settings",
            "com.android.providers.settings",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            "com.google.android.tts",
            "com.google.android.googlequicksearchbox",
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
