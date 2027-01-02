package com.frostysys.util

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.frostysys.BuildConfig
import com.frostysys.ui.tv.ApkDownloadStatus
import com.frostysys.ui.tv.RnaUpdateManager
import com.frostysys.ui.tv.hasActiveInternetConnection
import com.frostysys.ui.tv.openResilientConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Unified APK downloader shared across TV background updates, Mobile Companion updates,
 * RNA Plugin downloads, and curated TV App Store downloads.
 *
 * Guarantees:
 * - Never hashes truncated or corrupted files (checks Content-Length + ZIP AndroidManifest.xml first).
 * - Automatic HTTP Range resume retries (up to 3 attempts, 1s/2s/4s exponential backoff).
 * - Classifies incomplete transfers as network interruptions, never SHA-256 checksum mismatches.
 */
object RnaUnifiedApkDownloader {

    private const val TAG = "RnaUnifiedApkDownloader"
    private const val MIN_APK_BYTES = 10_000L
    private const val MAX_RESUME_ATTEMPTS = 3
    private val BACKOFF_MS = longArrayOf(1000L, 2000L, 4000L)

    data class Request(
        val context: Context,
        val urlsToTry: List<String>,
        val originalReleaseUrl: String,
        val targetFileName: String,
        val expectedPackageName: String,
        val requireUpgradeVersion: Boolean = true,
        val isStoreApk: Boolean = false,
        val expectedSha256Hint: String = "",
        val checksumsUrlHint: String = "",
        val missingMessage: String = "No app file found on server",
        val restrictToTrustedHosts: Boolean = true
    )

    sealed class Outcome {
        data class Ready(
            val apkFile: File,
            val sizeMb: Float,
            val expectedSha256: String,
            val actualSha256: String
        ) : Outcome()

        data class ChecksumUnavailable(
            val apkFile: File,
            val sizeMb: Float,
            val expectedSha256: String,
            val actualSha256: String,
            val reason: String
        ) : Outcome()

        data class Failed(
            val reason: String,
            val expectedSha256: String = "",
            val actualSha256: String = "",
            val isChecksumMismatch: Boolean = false
        ) : Outcome()

        data object Cancelled : Outcome()
    }

    fun buildReleaseApkFallbackUrl(remoteVersion: String): String {
        val clean = RnaUpdateManager.normalizeVersionString(remoteVersion)
            .ifBlank { BuildConfig.VERSION_NAME }
        return "https://github.com/${RnaUpdateManager.GITHUB_REPO}/releases/download/v$clean/RNA-v$clean-github.apk"
    }

    suspend fun downloadAndVerify(
        req: Request,
        onStatus: suspend (ApkDownloadStatus) -> Unit,
        onPhaseText: ((String) -> Unit)? = null
    ): Outcome = withContext(Dispatchers.IO) {
        if (BuildConfig.IS_FDROID) {
            val msg = "Unavailable in F-Droid build"
            onPhaseText?.invoke(msg)
            onStatus(ApkDownloadStatus.Error(msg))
            return@withContext Outcome.Failed(msg)
        }
        if (!hasActiveInternetConnection(req.context)) {
            val msg = "No internet connection"
            onPhaseText?.invoke(msg)
            onStatus(ApkDownloadStatus.Error(msg))
            return@withContext Outcome.Failed(msg)
        }

        val resolvedAssetName = req.targetFileName.ifBlank {
            RnaApkVerifier.extractAssetBasename(req.originalReleaseUrl).ifBlank { "update.apk" }
        }
        onPhaseText?.invoke("Downloading $resolvedAssetName...")
        onStatus(ApkDownloadStatus.Downloading(0f, 0f, 0f, 0.02f, "Downloading $resolvedAssetName..."))

        val distinctUrls = req.urlsToTry
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        var lastError = req.missingMessage

        for (candidateUrl in distinctUrls) {
            if (!coroutineContext.isActive) return@withContext Outcome.Cancelled
            if (req.restrictToTrustedHosts && !RnaApkVerifier.isTrustedReleaseUrl(candidateUrl)) {
                lastError = "Blocked untrusted download URL"
                Log.w(TAG, "Blocked untrusted URL: $candidateUrl")
                continue
            }

            val destFile = RnaApkVerifier.stagedApkFile(req.context, resolvedAssetName)
            val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
            if (tmpFile.exists()) runCatching { tmpFile.delete() }

            var downloadedBytes = 0L
            var totalBytes = -1L
            var completedTransfer = false

            for (attempt in 0..MAX_RESUME_ATTEMPTS) {
                if (!coroutineContext.isActive) {
                    runCatching { if (tmpFile.exists()) tmpFile.delete() }
                    return@withContext Outcome.Cancelled
                }

                var conn: HttpURLConnection? = null
                try {
                    val resumeOffset = if (tmpFile.exists()) tmpFile.length() else 0L
                    conn = openResilientConnection(candidateUrl, connectTimeoutMs = 15_000, readTimeoutMs = 25_000)
                    if (resumeOffset > 0L) {
                        conn.setRequestProperty("Range", "bytes=$resumeOffset-")
                    }
                    val code = conn.responseCode
                    val contentType = conn.contentType?.lowercase(Locale.US).orEmpty()

                    if (contentType.contains("text/html")) {
                        lastError = "Server returned HTML instead of an APK"
                        break
                    }

                    val appendMode: Boolean
                    if (resumeOffset > 0L && code == HttpURLConnection.HTTP_PARTIAL) {
                        appendMode = true
                        val contentRange = conn.getHeaderField("Content-Range")
                        val parsedTotal = parseTotalFromContentRange(contentRange)
                        if (parsedTotal > 0L) totalBytes = parsedTotal
                        downloadedBytes = resumeOffset
                    } else if (code == HttpURLConnection.HTTP_OK) {
                        appendMode = false
                        downloadedBytes = 0L
                        totalBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            conn.contentLengthLong
                        } else {
                            conn.contentLength.toLong()
                        }
                        if (tmpFile.exists()) runCatching { tmpFile.delete() }
                    } else if (code == 416 && totalBytes > 0L && resumeOffset >= totalBytes) {
                        completedTransfer = true
                        downloadedBytes = resumeOffset
                        break
                    } else {
                        lastError = "Download failed (HTTP $code)"
                        if (code in 400..499 && code != 408 && code != 429) break
                        if (attempt < MAX_RESUME_ATTEMPTS) {
                            onPhaseText?.invoke("Retrying download (${attempt + 1}/$MAX_RESUME_ATTEMPTS)...")
                            delay(BACKOFF_MS[attempt.coerceAtMost(BACKOFF_MS.lastIndex)])
                            continue
                        }
                        break
                    }

                    var lastEmitMs = 0L
                    var verifiedMagic = appendMode && downloadedBytes >= 4L
                    conn.inputStream.use { input ->
                        if (!verifiedMagic) {
                            val magic = ByteArray(4)
                            var mOff = 0
                            while (mOff < 4) {
                                val r = input.read(magic, mOff, 4 - mOff)
                                if (r <= 0) break
                                mOff += r
                            }
                            if (mOff == 4 &&
                                magic[0] == 0x50.toByte() &&
                                magic[1] == 0x4B.toByte() &&
                                magic[2] == 0x03.toByte() &&
                                magic[3] == 0x04.toByte()
                            ) {
                                verifiedMagic = true
                                FileOutputStream(tmpFile, false).use { out ->
                                    out.write(magic, 0, 4)
                                    downloadedBytes = 4L
                                    downloadedBytes = pumpStream(input, out, downloadedBytes, totalBytes) { dlMb, remMb, totMb, frac ->
                                        val now = SystemClock.elapsedRealtime()
                                        if (now - lastEmitMs >= 100L || (totalBytes > 0L && downloadedBytes >= totalBytes)) {
                                            lastEmitMs = now
                                            onStatus(ApkDownloadStatus.Downloading(dlMb, remMb, totMb, frac))
                                        }
                                    }
                                    out.flush()
                                }
                            } else {
                                lastError = "Downloaded file is not a valid APK."
                                break
                            }
                        } else {
                            FileOutputStream(tmpFile, true).use { out ->
                                downloadedBytes = pumpStream(input, out, downloadedBytes, totalBytes) { dlMb, remMb, totMb, frac ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastEmitMs >= 100L || (totalBytes > 0L && downloadedBytes >= totalBytes)) {
                                        lastEmitMs = now
                                        onStatus(ApkDownloadStatus.Downloading(dlMb, remMb, totMb, frac))
                                    }
                                }
                                out.flush()
                            }
                        }
                    }

                    if (!coroutineContext.isActive) {
                        runCatching { if (tmpFile.exists()) tmpFile.delete() }
                        return@withContext Outcome.Cancelled
                    }

                    // U-2: Strict Content-Length verification BEFORE hashing
                    if (totalBytes > 0L && downloadedBytes != totalBytes) {
                        val dlMb = downloadedBytes.toFloat() / (1024f * 1024f)
                        val totMb = totalBytes.toFloat() / (1024f * 1024f)
                        lastError = String.format(Locale.US, "Download interrupted: %.1f / %.1f MB — Retry", dlMb, totMb)
                        Log.w(TAG, "Truncated download ($downloadedBytes/$totalBytes) on attempt ${attempt + 1}")
                        if (attempt < MAX_RESUME_ATTEMPTS) {
                            onPhaseText?.invoke("Resuming download (${attempt + 1}/$MAX_RESUME_ATTEMPTS)...")
                            onStatus(
                                ApkDownloadStatus.Downloading(
                                    dlMb, (totMb - dlMb).coerceAtLeast(0f), totMb,
                                    (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.99f),
                                    "Resuming download..."
                                )
                            )
                            delay(BACKOFF_MS[attempt.coerceAtMost(BACKOFF_MS.lastIndex)])
                            continue
                        }
                        break
                    }

                    if (downloadedBytes >= MIN_APK_BYTES) {
                        completedTransfer = true
                        break
                    } else {
                        lastError = "Download interrupted: incomplete APK (${downloadedBytes} bytes) — Retry"
                        break
                    }
                } catch (e: IOException) {
                    val dlMb = downloadedBytes.toFloat() / (1024f * 1024f)
                    val totMb = if (totalBytes > 0L) totalBytes.toFloat() / (1024f * 1024f) else 0f
                    lastError = if (totMb > 0f) {
                        String.format(Locale.US, "Download interrupted: %.1f / %.1f MB — Retry", dlMb, totMb)
                    } else {
                        "Download interrupted: ${e.message ?: e.javaClass.simpleName} — Retry"
                    }
                    Log.w(TAG, "IO failure on attempt ${attempt + 1} for $candidateUrl", e)
                    if (attempt < MAX_RESUME_ATTEMPTS) {
                        onPhaseText?.invoke("Resuming download (${attempt + 1}/$MAX_RESUME_ATTEMPTS)...")
                        delay(BACKOFF_MS[attempt.coerceAtMost(BACKOFF_MS.lastIndex)])
                        continue
                    }
                } catch (e: Exception) {
                    lastError = "Download failed: ${e.message ?: e.javaClass.simpleName}"
                    Log.w(TAG, "Unexpected download failure for $candidateUrl", e)
                    break
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }

            if (!completedTransfer) {
                runCatching { if (tmpFile.exists()) tmpFile.delete() }
                continue
            }

            // U-2: Validate full ZIP structure containing AndroidManifest.xml BEFORE hashing
            val validZip = try {
                ZipFile(tmpFile).use { it.getEntry("AndroidManifest.xml") != null }
            } catch (e: Exception) {
                Log.w(TAG, "ZIP validation failed for ${tmpFile.name}", e)
                false
            }
            if (!validZip) {
                runCatching { tmpFile.delete() }
                lastError = "Download interrupted: corrupt APK archive — Retry"
                continue
            }

            if (destFile.exists()) runCatching { destFile.delete() }
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                runCatching { tmpFile.delete() }
            }

            val finalMb = (destFile.length().toFloat() / (1024f * 1024f)).coerceAtLeast(0.01f)
            val derivedNames = RnaApkVerifier.deriveCanonicalReleaseAssetNames(
                context = req.context,
                apkFile = destFile,
                expectedPackageName = req.expectedPackageName
            )
            val sha256Disabled = if (req.isStoreApk) false else RnaUpdateManager.isSha256CheckDisabled(req.context)
            val fallbackSums = buildList {
                add(RnaApkVerifier.WEBSITE_CHECKSUMS_URL)
                if (req.checksumsUrlHint.isNotBlank()) add(req.checksumsUrlHint)
                RnaApkVerifier.deriveChecksumsUrl(candidateUrl)?.let { add(it) }
            }.distinct()

            val lookupAssetName = resolvedAssetName.takeIf {
                !it.equals("rna.apk", ignoreCase = true) && !it.equals("plugin.apk", ignoreCase = true)
            } ?: derivedNames.firstOrNull() ?: resolvedAssetName

            val resolution = if (sha256Disabled || (req.isStoreApk && req.expectedSha256Hint.isBlank())) {
                RnaApkVerifier.ChecksumResolution()
            } else {
                RnaApkVerifier.resolveAuthoritativeExpectedSha256Detailed(
                    originalReleaseUrl = req.originalReleaseUrl,
                    assetFileName = lookupAssetName,
                    expectedSha256Hint = req.expectedSha256Hint,
                    fallbackSumsUrls = fallbackSums,
                    candidateAssetNames = derivedNames,
                    onPhase = { phase ->
                        onPhaseText?.invoke(phase)
                        // Emit asynchronously via non-suspending callback not allowed here; emit below
                    }
                )
            }
            if (!sha256Disabled && (!req.isStoreApk || req.expectedSha256Hint.isNotBlank())) {
                onStatus(ApkDownloadStatus.Downloading(finalMb, 0f, finalMb, 0.99f, "Verifying SHA-256 checksum..."))
            }

            val verify = if (req.isStoreApk) {
                RnaApkVerifier.verifyDownloadedStoreApk(
                    context = req.context,
                    apkFile = destFile,
                    expectedSha256Hex = resolution.expectedSha256.takeIf { it.isNotBlank() }
                )
            } else {
                RnaApkVerifier.verifyUpdateApk(
                    context = req.context,
                    apkFile = destFile,
                    expectedPackageName = req.expectedPackageName,
                    requireUpgradeVersion = req.requireUpgradeVersion,
                    expectedSha256Hex = resolution.expectedSha256.takeIf { it.isNotBlank() },
                    requireChecksum = !sha256Disabled
                )
            }

            if (!verify.ok && verify.checksumFailed && verify.checksumUnavailable) {
                val diagReason = buildString {
                    append(verify.reason.ifBlank { "SHA-256 checksum unavailable" })
                    if (resolution.diagnostic.isNotBlank()) {
                        append(" (").append(resolution.diagnostic).append(")")
                    }
                }
                onPhaseText?.invoke("SHA-256 checksum unavailable")
                onStatus(
                    ApkDownloadStatus.ChecksumFailed(
                        apkFile = destFile,
                        expectedSha = verify.expectedSha256,
                        actualSha = verify.actualSha256,
                        reason = diagReason,
                        downloadedMb = finalMb
                    )
                )
                return@withContext Outcome.ChecksumUnavailable(
                    apkFile = destFile,
                    sizeMb = finalMb,
                    expectedSha256 = verify.expectedSha256,
                    actualSha256 = verify.actualSha256,
                    reason = diagReason
                )
            }

            if (!verify.ok) {
                val reason = verify.reason.ifBlank { "Update verification failed" }
                onPhaseText?.invoke(reason)
                onStatus(ApkDownloadStatus.Error(reason))
                return@withContext Outcome.Failed(
                    reason = reason,
                    expectedSha256 = verify.expectedSha256,
                    actualSha256 = verify.actualSha256,
                    isChecksumMismatch = verify.checksumMismatch
                )
            }

            onPhaseText?.invoke("Ready: ${destFile.name}")
            onStatus(ApkDownloadStatus.Completed(destFile, finalMb))
            return@withContext Outcome.Ready(
                apkFile = destFile,
                sizeMb = finalMb,
                expectedSha256 = verify.expectedSha256,
                actualSha256 = verify.actualSha256
            )
        }

        onPhaseText?.invoke(lastError)
        onStatus(ApkDownloadStatus.Error(lastError))
        Outcome.Failed(lastError)
    }

    private suspend fun pumpStream(
        input: java.io.InputStream,
        out: FileOutputStream,
        initialBytes: Long,
        totalBytes: Long,
        onProgress: suspend (dlMb: Float, remMb: Float, totMb: Float, frac: Float) -> Unit
    ): Long {
        var total = initialBytes
        val buf = ByteArray(32 * 1024)
        var r: Int
        while (input.read(buf).also { r = it } != -1 && coroutineContext.isActive) {
            out.write(buf, 0, r)
            total += r
            val dlMb = total.toFloat() / (1024f * 1024f)
            val totMb = if (totalBytes > 0L) totalBytes.toFloat() / (1024f * 1024f) else (dlMb + 2.0f)
            val remMb = (totMb - dlMb).coerceAtLeast(0f)
            val frac = if (totalBytes > 0L) {
                (total.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.99f)
            } else {
                (dlMb / totMb).coerceIn(0.08f, 0.92f)
            }
            onProgress(dlMb, remMb, totMb, frac)
        }
        return total
    }

    private fun parseTotalFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash + 1 >= header.length) return -1L
        val totalPart = header.substring(slash + 1).trim()
        return totalPart.toLongOrNull() ?: -1L
    }
}
