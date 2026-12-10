package com.frostysys

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.frostysys.ui.tv.RnaAdbEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class RnaScreenRecordingState(
    val isRecording: Boolean = false,
    val elapsedSeconds: Int = 0,
    val showTimerBadge: Boolean = true,
    val usingAdb: Boolean = false
)

/**
 * Coordinates system-wide Android TV screen recording triggered via the Button Remapper.
 * - Uses native ADB `screenrecord` directly when TV ADB is connected (zero OS prompt, works across all apps).
 * - Automatically falls back to `MediaProjection` + `MediaRecorder` foreground service when ADB is not connected.
 * - Always saves finished MP4 recordings into the device's `Downloads` folder.
 */
object RnaScreenRecorderManager {

    private const val PREFS_NAME = "rna_screen_recorder_prefs"
    private const val KEY_SHOW_TIMER_BADGE = "show_timer_badge"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(RnaScreenRecordingState())
    val state: StateFlow<RnaScreenRecordingState> = _state.asStateFlow()

    val isRecordingNow: Boolean
        get() = _state.value.isRecording

    @Volatile private var activeAdbPid: String = ""
    @Volatile private var activeAdbRemotePath: String = ""
    @Volatile private var pendingShowTimerBadge: Boolean = true
    private var timerJob: Job? = null

    fun getDefaultShowTimerBadge(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_TIMER_BADGE, true)
    }

    fun setDefaultShowTimerBadge(context: Context, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_TIMER_BADGE, show)
            .apply()
    }

    fun startRecording(context: Context, showTimerBadge: Boolean) {
        if (_state.value.isRecording) return
        val appCtx = context.applicationContext
        setDefaultShowTimerBadge(appCtx, showTimerBadge)
        pendingShowTimerBadge = showTimerBadge

        if (RnaAdbEngine.isConnected) {
            scope.launch {
                val fileName = "RNA_Rec_${System.currentTimeMillis()}.mp4"
                val remotePath = "/data/local/tmp/$fileName"
                val startRes = RnaAdbEngine.startRemoteScreenRecording(remotePath)
                if (startRes.success) {
                    activeAdbPid = startRes.output.trim()
                    activeAdbRemotePath = remotePath
                    markRecordingStarted(showTimerBadge = showTimerBadge, usingAdb = true)
                } else {
                    // Fallback to MediaProjection if ADB screenrecord fails on this device
                    launchMediaProjectionPrompt(appCtx)
                }
            }
        } else {
            launchMediaProjectionPrompt(appCtx)
        }
    }

    private fun launchMediaProjectionPrompt(context: Context) {
        mainHandler.post {
            val intent = Intent(context, RnaScreenRecordPermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(RnaScreenRecordPermissionActivity.EXTRA_SHOW_TIMER_BADGE, pendingShowTimerBadge)
            }
            runCatching { context.startActivity(intent) }.onFailure {
                showToast(context, "Unable to open screen recording permission")
            }
        }
    }

    fun stopRecording(context: Context) {
        val current = _state.value
        if (!current.isRecording) return
        val appCtx = context.applicationContext

        if (current.usingAdb) {
            val pid = activeAdbPid
            val remotePath = activeAdbRemotePath
            activeAdbPid = ""
            activeAdbRemotePath = ""
            markRecordingStopped()

            scope.launch {
                RnaAdbEngine.stopRemoteScreenRecording(pid)
                val tmpFile = File(appCtx.cacheDir, "rna_adb_rec_${System.currentTimeMillis()}.mp4")
                val pullRes = FileOutputStream(tmpFile).use { fos ->
                    RnaAdbEngine.pullStream(remotePath, fos)
                }
                RnaAdbEngine.executeShell("rm -f \"$remotePath\"")
                if (pullRes.success && tmpFile.exists() && tmpFile.length() > 0L) {
                    val savedName = saveMp4FileToDownloads(appCtx, tmpFile)
                    runCatching { tmpFile.delete() }
                    if (savedName != null) {
                        showToast(appCtx, "Screen recording saved to Downloads/$savedName")
                    } else {
                        showToast(appCtx, "Failed to save recording to Downloads")
                    }
                } else {
                    runCatching { tmpFile.delete() }
                    showToast(appCtx, "Screen recording could not be saved")
                }
            }
        } else {
            val stopIntent = Intent(appCtx, RnaScreenRecordService::class.java).apply {
                action = RnaScreenRecordService.ACTION_STOP
            }
            runCatching { appCtx.startService(stopIntent) }
        }
    }

    internal fun markRecordingStarted(showTimerBadge: Boolean, usingAdb: Boolean) {
        timerJob?.cancel()
        _state.value = RnaScreenRecordingState(
            isRecording = true,
            elapsedSeconds = 0,
            showTimerBadge = showTimerBadge,
            usingAdb = usingAdb
        )
        timerJob = scope.launch {
            while (_state.value.isRecording) {
                delay(1000L)
                if (_state.value.isRecording) {
                    _state.value = _state.value.copy(elapsedSeconds = _state.value.elapsedSeconds + 1)
                }
            }
        }
    }

    internal fun markRecordingStopped() {
        timerJob?.cancel()
        timerJob = null
        _state.value = RnaScreenRecordingState(
            isRecording = false,
            elapsedSeconds = 0,
            showTimerBadge = _state.value.showTimerBadge,
            usingAdb = false
        )
    }

    internal fun showToast(context: Context, message: String) {
        mainHandler.post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }

    suspend fun savePngBytesToDownloads(context: Context, pngBytes: ByteArray): String? = withContext(Dispatchers.IO) {
        val fileName = "RNA_Screenshot_${System.currentTimeMillis()}.png"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/png")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(pngBytes)
                    out.flush()
                } ?: return@withContext null
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                fileName
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { it.write(pngBytes) }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("image/png"), null)
                fileName
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveMp4FileToDownloads(context: Context, sourceMp4: File): String? = withContext(Dispatchers.IO) {
        val fileName = "RNA_Rec_${System.currentTimeMillis()}.mp4"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceMp4).use { fis -> fis.copyTo(out, 32 * 1024) }
                    out.flush()
                } ?: return@withContext null
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                fileName
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileInputStream(sourceMp4).use { fis ->
                    FileOutputStream(outFile).use { fos -> fis.copyTo(fos, 32 * 1024) }
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("video/mp4"), null)
                fileName
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Transparent helper Activity that obtains Android `MediaProjection` permission when ADB is not connected,
 * then hands the token straight to [RnaScreenRecordService].
 */
class RnaScreenRecordPermissionActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SHOW_TIMER_BADGE = "extra_show_timer_badge"
    }

    private var showTimerBadge: Boolean = true

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val svcIntent = Intent(this, RnaScreenRecordService::class.java).apply {
                action = RnaScreenRecordService.ACTION_START
                putExtra(RnaScreenRecordService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(RnaScreenRecordService.EXTRA_RESULT_DATA, data)
                putExtra(RnaScreenRecordService.EXTRA_SHOW_TIMER_BADGE, showTimerBadge)
            }
            ContextCompat.startForegroundService(this, svcIntent)
        } else {
            RnaScreenRecorderManager.showToast(this, "Screen recording cancelled")
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showTimerBadge = intent.getBooleanExtra(EXTRA_SHOW_TIMER_BADGE, true)
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr == null) {
            RnaScreenRecorderManager.showToast(this, "Screen recording is unavailable on this device")
            finish()
            return
        }
        runCatching {
            captureLauncher.launch(mgr.createScreenCaptureIntent())
        }.onFailure {
            RnaScreenRecorderManager.showToast(this, "Screen recording prompt unavailable")
            finish()
        }
    }
}

/**
 * Foreground MediaProjection service recording the Android TV screen directly to `Downloads`.
 */
class RnaScreenRecordService : Service() {

    companion object {
        const val ACTION_START = "com.frostysys.action.START_SCREEN_RECORD"
        const val ACTION_STOP = "com.frostysys.action.STOP_SCREEN_RECORD"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_SHOW_TIMER_BADGE = "extra_show_timer_badge"
        private const val CHANNEL_ID = "rna_screen_record_channel"
        private const val NOTIF_ID = 49291
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var pendingDownloadUri: Uri? = null
    private var pendingPfd: ParcelFileDescriptor? = null
    private var legacyOutFile: File? = null
    private var activeFileName: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val showTimer = intent.getBooleanExtra(EXTRA_SHOW_TIMER_BADGE, true)
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                startProjectionRecording(resultCode, resultData, showTimer)
            }
            ACTION_STOP -> {
                stopAndFinalizeRecording(notifyUser = true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Screen Recording", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("RNA. TV Screen Recording")
            .setContentText("Recording screen...")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun startProjectionRecording(resultCode: Int, data: Intent, showTimerBadge: Boolean) {
        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mgr.getMediaProjection(resultCode, data) ?: run {
                RnaScreenRecorderManager.showToast(this, "Could not start MediaProjection")
                stopSelf()
                return
            }
            mediaProjection = projection

            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            val rawW = dm.widthPixels.coerceAtLeast(640)
            val rawH = dm.heightPixels.coerceAtLeast(360)
            // Keep video dimensions even and <= 1280x720 for universal hardware encoder compatibility on TV boxes
            val scale = minOf(1f, 1280f / maxOf(rawW, rawH).toFloat())
            val videoW = ((rawW * scale).toInt() / 2) * 2
            val videoH = ((rawH * scale).toInt() / 2) * 2
            val dpi = dm.densityDpi.coerceAtLeast(160)

            val fileName = "RNA_Rec_${System.currentTimeMillis()}.mp4"
            activeFileName = fileName

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoEncodingBitRate(4_500_000)
            recorder.setVideoFrameRate(30)
            recorder.setVideoSize(videoW, videoH)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create Downloads file")
                val pfd = contentResolver.openFileDescriptor(uri, "w")
                    ?: throw IllegalStateException("Could not open Downloads descriptor")
                pendingDownloadUri = uri
                pendingPfd = pfd
                recorder.setOutputFile(pfd.fileDescriptor)
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                legacyOutFile = outFile
                recorder.setOutputFile(outFile.absolutePath)
            }

            recorder.prepare()
            mediaRecorder = recorder

            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopAndFinalizeRecording(notifyUser = false)
                    stopSelf()
                }
            }, Handler(Looper.getMainLooper()))

            virtualDisplay = projection.createVirtualDisplay(
                "RNA_TV_ScreenRecord",
                videoW,
                videoH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                null
            )

            recorder.start()
            RnaScreenRecorderManager.markRecordingStarted(showTimerBadge = showTimerBadge, usingAdb = false)
        } catch (e: Exception) {
            stopAndFinalizeRecording(notifyUser = false)
            RnaScreenRecorderManager.showToast(this, "Recording failed: ${e.message ?: "encoder error"}")
            stopSelf()
        }
    }

    private fun stopAndFinalizeRecording(notifyUser: Boolean) {
        val wasRecording = mediaRecorder != null
        runCatching { mediaRecorder?.stop() }
        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { mediaProjection?.stop() }
        mediaProjection = null

        runCatching { pendingPfd?.close() }
        pendingPfd = null

        val uri = pendingDownloadUri
        pendingDownloadUri = null
        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            runCatching { contentResolver.update(uri, values, null, null) }
        }

        val legacy = legacyOutFile
        legacyOutFile = null
        if (legacy != null && legacy.exists()) {
            MediaScannerConnection.scanFile(this, arrayOf(legacy.absolutePath), arrayOf("video/mp4"), null)
        }

        RnaScreenRecorderManager.markRecordingStopped()
        if (notifyUser && wasRecording) {
            RnaScreenRecorderManager.showToast(this, "Screen recording saved to Downloads/$activeFileName")
        }
    }

    override fun onDestroy() {
        stopAndFinalizeRecording(notifyUser = false)
        super.onDestroy()
    }
}
