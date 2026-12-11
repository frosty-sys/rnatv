package com.frostysys.ui.tv

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.frostysys.RnaHomeInterceptorService
import com.frostysys.ui.theme.AmberAccent
import com.frostysys.ui.theme.CyanPrimary
import com.frostysys.ui.theme.EmeraldSuccess
import com.frostysys.ui.theme.VioletSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

const val RNA_SCREEN_TIME_PACKAGE_NAME = "com.frostysys.rnatv.screentime"
const val KEY_SHOW_SCREEN_TIME_AS_APP = "show_screen_time_as_app"
const val KEY_CUSTOM_DISPLAY_DPI = "custom_display_dpi"
const val KEY_CUSTOM_DISPLAY_WIDTH = "custom_display_width"
const val KEY_CUSTOM_DISPLAY_HEIGHT = "custom_display_height"

object TvCustomDisplayPrefs {
    const val MIN_DPI = 160
    const val MAX_DPI = 320

    private val _customDpi = MutableStateFlow(0) // 0 = system default
    val customDpi: StateFlow<Int> = _customDpi.asStateFlow()

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getInt(KEY_CUSTOM_DISPLAY_DPI, 0)
        _customDpi.value = if (saved in MIN_DPI..MAX_DPI) saved else 0
    }

    fun setCustomDpi(context: Context, dpi: Int) {
        val normalized = if (dpi == 0) 0 else dpi.coerceIn(MIN_DPI, MAX_DPI)
        val prefs = context.getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_CUSTOM_DISPLAY_DPI, normalized).apply()
        _customDpi.value = normalized
    }

    fun getSavedResolution(context: Context): Pair<Int, Int> {
        val prefs = context.getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        val w = prefs.getInt(KEY_CUSTOM_DISPLAY_WIDTH, 1920).coerceIn(640, 3840)
        val h = prefs.getInt(KEY_CUSTOM_DISPLAY_HEIGHT, 1080).coerceIn(360, 2160)
        return Pair(w, h)
    }

    fun saveResolution(context: Context, width: Int, height: Int) {
        val prefs = context.getSharedPreferences(RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_CUSTOM_DISPLAY_WIDTH, width.coerceIn(640, 3840))
            .putInt(KEY_CUSTOM_DISPLAY_HEIGHT, height.coerceIn(360, 2160))
            .apply()
    }
}

data class TvAppUsageRecord(
    val packageName: String,
    val label: String,
    val foregroundMs: Long,
    val launchCount: Int
)

data class TvUsageSummary(
    val totalMs: Long,
    val totalLaunches: Int,
    val mostUsedLabel: String,
    val records: List<TvAppUsageRecord>
)

object TvScreenTimeEngine {
    suspend fun queryUsageSummary(context: Context, days: Int): TvUsageSummary = withContext(Dispatchers.IO) {
        if (!KeyRemapperBridge.hasUsageStatsPermission(context)) {
            return@withContext TvUsageSummary(0L, 0, "—", emptyList())
        }
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return@withContext TvUsageSummary(0L, 0, "—", emptyList())
        val pm = context.packageManager

        val endMs = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            if (days <= 1) {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            } else {
                add(Calendar.DAY_OF_YEAR, -(days - 1))
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
        }
        val startMs = cal.timeInMillis

        val timeMap = linkedMapOf<String, Long>()
        val stats = runCatching {
            usm.queryUsageStats(
                if (days <= 1) UsageStatsManager.INTERVAL_DAILY else UsageStatsManager.INTERVAL_WEEKLY,
                startMs,
                endMs
            )
        }.getOrNull().orEmpty()

        stats.forEach { st ->
            val pkg = st.packageName ?: return@forEach
            if (pkg == "android" || pkg == "com.android.systemui") return@forEach
            val fg = st.totalTimeInForeground
            if (fg > 0L) {
                timeMap[pkg] = (timeMap[pkg] ?: 0L) + fg
            }
        }

        // Count real app launches using UsageEvents
        val launchMap = linkedMapOf<String, Int>()
        runCatching {
            val events = usm.queryEvents(startMs, endMs)
            val ev = UsageEvents.Event()
            var lastPkg = ""
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                @Suppress("DEPRECATION")
                val isResume = ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                if (isResume) {
                    val pkg = ev.packageName ?: continue
                    if (pkg != "android" && pkg != "com.android.systemui" && pkg != lastPkg) {
                        launchMap[pkg] = (launchMap[pkg] ?: 0) + 1
                        lastPkg = pkg
                    }
                }
            }
        }

        val allPkgs = (timeMap.keys + launchMap.keys)
        val records = allPkgs.mapNotNull { pkg ->
            val fg = timeMap[pkg] ?: 0L
            val launches = launchMap[pkg] ?: 0
            if (fg < 1_000L && launches == 0) return@mapNotNull null
            val label = runCatching {
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString()
            }.getOrDefault(pkg.substringAfterLast('.'))
            TvAppUsageRecord(pkg, label, fg, launches)
        }.sortedByDescending { it.foregroundMs }

        val totalMs = records.sumOf { it.foregroundMs }
        val totalLaunches = records.sumOf { it.launchCount }
        val mostUsed = records.firstOrNull()?.label ?: "—"

        TvUsageSummary(
            totalMs = totalMs,
            totalLaunches = totalLaunches,
            mostUsedLabel = mostUsed,
            records = records
        )
    }

    fun formatDuration(ms: Long): String {
        val totalMin = (ms / 60_000L).toInt()
        val hrs = totalMin / 60
        val mins = totalMin % 60
        return when {
            hrs > 0 -> "${hrs}h ${mins}m"
            totalMin > 0 -> "${totalMin}m"
            ms >= 1_000L -> "${(ms / 1_000L)}s"
            else -> "0m"
        }
    }
}

@Composable
fun TvScreenTimeDashboardDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedDays by remember { mutableIntStateOf(1) } // 1 = Today, 7 = 7 Days
    var hasPermission by remember { mutableStateOf(KeyRemapperBridge.hasUsageStatsPermission(context)) }
    var summary by remember { mutableStateOf(TvUsageSummary(0L, 0, "—", emptyList())) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val todayFocus = remember { FocusRequester() }

    LaunchedEffect(selectedDays, refreshTick) {
        hasPermission = KeyRemapperBridge.hasUsageStatsPermission(context)
        if (hasPermission) {
            summary = TvScreenTimeEngine.queryUsageSummary(context, selectedDays)
        }
    }

    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { todayFocus.requestFocus() }
    }

    BackHandler { onDismiss() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(Color(0xFF151C32), Color(0xFF070A12))))
                .testTag("tv_screen_time_dialog")
        ) {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xF5121728)),
                border = BorderStroke(1.5.dp, CyanPrimary.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .fillMaxHeight(0.86f)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(26.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = "Screen Time",
                                tint = CyanPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = "Screen Time",
                                color = Color.White,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvDpadDialogButton(
                                text = "Today",
                                icon = Icons.Default.AccessTime,
                                containerColor = if (selectedDays == 1) CyanPrimary else Color(0xFF232B42),
                                contentColor = if (selectedDays == 1) Color(0xFF0E121D) else Color.White,
                                onClick = { selectedDays = 1 },
                                modifier = Modifier.focusRequester(todayFocus),
                                testTag = "screentime_today_btn"
                            )
                            TvDpadDialogButton(
                                text = "7 Days",
                                icon = Icons.Default.BarChart,
                                containerColor = if (selectedDays == 7) CyanPrimary else Color(0xFF232B42),
                                contentColor = if (selectedDays == 7) Color(0xFF0E121D) else Color.White,
                                onClick = { selectedDays = 7 },
                                testTag = "screentime_week_btn"
                            )
                            TvDpadDialogButton(
                                text = "Refresh",
                                icon = Icons.Default.Refresh,
                                containerColor = Color(0xFF232B42),
                                contentColor = CyanPrimary,
                                onClick = { refreshTick++ }
                            )
                            TvDpadDialogButton(
                                text = "Close",
                                icon = Icons.Default.Close,
                                containerColor = Color(0xFF252B3F),
                                contentColor = Color.White,
                                onClick = onDismiss,
                                testTag = "screentime_close_btn"
                            )
                        }
                    }

                    if (!hasPermission) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Text(
                                    text = "Usage Access Required",
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                TvDpadDialogButton(
                                    text = "Grant Usage Access",
                                    icon = Icons.Default.AccessTime,
                                    containerColor = CyanPrimary,
                                    contentColor = Color(0xFF0E121D),
                                    onClick = {
                                        KeyRemapperBridge.requestUsageStatsPermission(context)
                                        scope.launch {
                                            delay(1500L)
                                            refreshTick++
                                        }
                                    },
                                    testTag = "screentime_grant_btn"
                                )
                            }
                        }
                    } else {
                        // KPI Row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ScreenTimeKpiCard(
                                label = if (selectedDays == 1) "Today" else "Past 7 Days",
                                value = TvScreenTimeEngine.formatDuration(summary.totalMs),
                                accent = CyanPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            ScreenTimeKpiCard(
                                label = "Most Used",
                                value = summary.mostUsedLabel,
                                accent = EmeraldSuccess,
                                modifier = Modifier.weight(1f)
                            )
                            ScreenTimeKpiCard(
                                label = "App Opens",
                                value = summary.totalLaunches.toString(),
                                accent = VioletSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (summary.records.isEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                Text("No app usage recorded yet", color = Color(0xFF8C95B5), fontSize = 15.sp)
                            }
                        } else {
                            val maxMs = summary.records.maxOfOrNull { it.foregroundMs }?.coerceAtLeast(1L) ?: 1L
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(summary.records, key = { it.packageName }) { rec ->
                                    val frac = (rec.foregroundMs.toFloat() / maxMs.toFloat()).coerceIn(0.03f, 1f)
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color(0xFF1A2136),
                                        border = BorderStroke(1.dp, Color(0x22FFFFFF)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = rec.label,
                                                    color = Color.White,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "${TvScreenTimeEngine.formatDuration(rec.foregroundMs)} • ${rec.launchCount} opens",
                                                    color = CyanPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            LinearProgressIndicator(
                                                progress = { frac },
                                                color = CyanPrimary,
                                                trackColor = Color(0xFF28324F),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(4.dp))
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenTimeKpiCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF1A2136),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Text(label, color = Color(0xFF9EA6C4), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = value,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Custom Display Resolution & DPI (160 to 320) dialog.
 */
@Composable
fun TvCustomDisplayDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedRes = remember { TvCustomDisplayPrefs.getSavedResolution(context) }
    val currentDpi = remember {
        val saved = TvCustomDisplayPrefs.customDpi.value
        if (saved in TvCustomDisplayPrefs.MIN_DPI..TvCustomDisplayPrefs.MAX_DPI) saved
        else context.resources.displayMetrics.densityDpi.coerceIn(TvCustomDisplayPrefs.MIN_DPI, TvCustomDisplayPrefs.MAX_DPI)
    }

    var widthPx by remember { mutableIntStateOf(savedRes.first) }
    var heightPx by remember { mutableIntStateOf(savedRes.second) }
    var dpiVal by remember { mutableIntStateOf(currentDpi) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { firstFocus.requestFocus() }
    }

    BackHandler { onDismiss() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(Color(0xFF151C32), Color(0xFF070A12))))
                .testTag("tv_custom_display_dialog")
        ) {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xF5121728)),
                border = BorderStroke(1.5.dp, CyanPrimary.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .fillMaxHeight(0.80f)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(26.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DisplaySettings,
                                contentDescription = "Resolution & DPI",
                                tint = CyanPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = "Resolution & DPI",
                                color = Color.White,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        TvDpadDialogButton(
                            text = "Close",
                            icon = Icons.Default.Close,
                            containerColor = Color(0xFF252B3F),
                            contentColor = Color.White,
                            onClick = onDismiss,
                            testTag = "display_close_btn"
                        )
                    }

                    // DPI Section (160 - 320, any integer)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF1A2136),
                        border = BorderStroke(1.dp, CyanPrimary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Display DPI (160–320)", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "$dpiVal DPI",
                                    color = CyanPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                DisplayChipBtn("-10", Modifier.focusRequester(firstFocus)) {
                                    dpiVal = (dpiVal - 10).coerceIn(TvCustomDisplayPrefs.MIN_DPI, TvCustomDisplayPrefs.MAX_DPI)
                                }
                                DisplayChipBtn("-1") {
                                    dpiVal = (dpiVal - 1).coerceIn(TvCustomDisplayPrefs.MIN_DPI, TvCustomDisplayPrefs.MAX_DPI)
                                }
                                DisplayChipBtn("+1") {
                                    dpiVal = (dpiVal + 1).coerceIn(TvCustomDisplayPrefs.MIN_DPI, TvCustomDisplayPrefs.MAX_DPI)
                                }
                                DisplayChipBtn("+10") {
                                    dpiVal = (dpiVal + 10).coerceIn(TvCustomDisplayPrefs.MIN_DPI, TvCustomDisplayPrefs.MAX_DPI)
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                listOf(160, 200, 240, 280, 320).forEach { preset ->
                                    DisplayChipBtn(
                                        label = "$preset",
                                        selected = dpiVal == preset
                                    ) { dpiVal = preset }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TvDpadDialogButton(
                                    text = "Apply DPI",
                                    icon = Icons.Default.Check,
                                    containerColor = CyanPrimary,
                                    contentColor = Color(0xFF0E121D),
                                    onClick = {
                                        TvCustomDisplayPrefs.setCustomDpi(context, dpiVal)
                                        if (RnaAdbEngine.isConnected) {
                                            scope.launch(Dispatchers.IO) {
                                                RnaAdbEngine.executeShell("wm density $dpiVal")
                                            }
                                        }
                                        Toast.makeText(context, "DPI set to $dpiVal", Toast.LENGTH_SHORT).show()
                                    },
                                    testTag = "display_apply_dpi_btn"
                                )
                                TvDpadDialogButton(
                                    text = "Reset DPI",
                                    icon = Icons.Default.RestartAlt,
                                    containerColor = Color(0xFF252D46),
                                    contentColor = Color.White,
                                    onClick = {
                                        TvCustomDisplayPrefs.setCustomDpi(context, 0)
                                        if (RnaAdbEngine.isConnected) {
                                            scope.launch(Dispatchers.IO) {
                                                RnaAdbEngine.executeShell("wm density reset")
                                            }
                                        }
                                        Toast.makeText(context, "DPI reset", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }

                    // Resolution Section (Presets + Custom WxH)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF1A2136),
                        border = BorderStroke(1.dp, Color(0x28FFFFFF)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.AspectRatio, null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                                    Text("Resolution", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    text = "${widthPx} × ${heightPx}",
                                    color = EmeraldSuccess,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    Pair(1280, 720),
                                    Pair(1600, 900),
                                    Pair(1920, 1080),
                                    Pair(2560, 1440),
                                    Pair(3840, 2160)
                                ).forEach { (w, h) ->
                                    DisplayChipBtn(
                                        label = "${w}×${h}",
                                        selected = widthPx == w && heightPx == h
                                    ) {
                                        widthPx = w
                                        heightPx = h
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("W:", color = Color(0xFF9EA6C4), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                DisplayChipBtn("-80") { widthPx = (widthPx - 80).coerceIn(640, 3840) }
                                DisplayChipBtn("+80") { widthPx = (widthPx + 80).coerceIn(640, 3840) }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("H:", color = Color(0xFF9EA6C4), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                DisplayChipBtn("-45") { heightPx = (heightPx - 45).coerceIn(360, 2160) }
                                DisplayChipBtn("+45") { heightPx = (heightPx + 45).coerceIn(360, 2160) }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TvDpadDialogButton(
                                    text = "Apply Resolution",
                                    icon = Icons.Default.Check,
                                    containerColor = EmeraldSuccess,
                                    contentColor = Color(0xFF071A12),
                                    onClick = {
                                        TvCustomDisplayPrefs.saveResolution(context, widthPx, heightPx)
                                        if (RnaAdbEngine.isConnected) {
                                            scope.launch(Dispatchers.IO) {
                                                RnaAdbEngine.executeShell("wm size ${widthPx}x${heightPx}")
                                            }
                                            Toast.makeText(context, "Resolution set to ${widthPx}×${heightPx}", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Connect ADB to apply system resolution", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    testTag = "display_apply_res_btn"
                                )
                                TvDpadDialogButton(
                                    text = "Reset Resolution",
                                    icon = Icons.Default.RestartAlt,
                                    containerColor = Color(0xFF252D46),
                                    contentColor = Color.White,
                                    onClick = {
                                        if (RnaAdbEngine.isConnected) {
                                            scope.launch(Dispatchers.IO) {
                                                RnaAdbEngine.executeShell("wm size reset")
                                            }
                                            Toast.makeText(context, "Resolution reset", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Connect ADB to reset resolution", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayChipBtn(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = when {
            focused -> Color.White
            selected -> CyanPrimary.copy(alpha = 0.25f)
            else -> Color(0xFF252E47)
        },
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) CyanPrimary else if (selected) CyanPrimary else Color(0x28FFFFFF)
        ),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .focusable()
    ) {
        Text(
            text = label,
            color = when {
                focused -> Color(0xFF0E121D)
                selected -> CyanPrimary
                else -> Color.White
            },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}
