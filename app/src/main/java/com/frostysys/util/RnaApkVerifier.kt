package com.frostysys.util

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Verifies downloaded update & plugin APKs staged in app-private storage (`filesDir/updates/`):
 * - Enforces atomic `.tmp -> .apk` staging inside `context.filesDir/updates/`.
 * - Checks expected package name (`com.frostysys.rnatv` or `com.frostysys.rnaplugin`).
 * - Enforces anti-downgrade against the target package's OWN installed versionCode (never cross-comparing).
 * - Verifies signing certificate SHA-256 against the installed target package, or installed RNA TV
 *   when installing RNA Plugin for the first time (API 23–36).
 * - Verifies against `SHA256SUMS.txt` using basename normalization over strict HTTPS with manual
 *   redirect host validation.
 * - Deletes the staged APK immediately on corrupt/package/cert/downgrade/SHA-256 mismatch failures,
 *   while keeping the staged APK on disk only when the SHA-256 checksum could not be fetched
 *   (after package name, versionCode, and signing certificate have already passed) so the UI can
 *   prompt Cancel vs. optional Advanced Install Anyway.
 */
object RnaApkVerifier {

    const val RNA_TV_PACKAGE = "com.frostysys.rnatv"
    const val RNA_PLUGIN_PACKAGE = "com.frostysys.rnaplugin"
    const val WEBSITE_CHECKSUMS_URL = "https://frosty-sys.github.io/rnatv/update/SHA256SUMS.txt"

    private const val TAG = "RnaApkVerifier"
    private const val MAX_CHECKSUMS_BYTES = 256 * 1024
    private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")

    private val ipv4FirstDns = Dns { hostname ->
        val addresses = Dns.SYSTEM.lookup(hostname)
        addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
    }

    internal val sharedOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }

    internal data class TextFetchResult(
        val body: String? = null,
        val diagnostic: String = ""
    )

    data class ChecksumResolution(
        val expectedSha256: String = "",
        val source: String = "",
        val diagnostic: String = ""
    )

    fun isValidSha256Hex(raw: String?): Boolean {
        val cleaned = raw?.trim()?.removePrefix("sha256:")?.removePrefix("SHA256:")?.lowercase(Locale.US).orEmpty()
        return HEX_64_REGEX.matches(cleaned)
    }

    fun normalizeSha256Digest(raw: String?): String {
        val cleaned = raw?.trim()?.removePrefix("sha256:")?.removePrefix("SHA256:")?.lowercase(Locale.US).orEmpty()
        return if (HEX_64_REGEX.matches(cleaned)) cleaned else ""
    }

    val TRUSTED_RELEASE_HOSTS: Set<String> = setOf(
        "frosty-sys.github.io",
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "raw.githubusercontent.com"
    )

    data class VerificationResult(
        val ok: Boolean,
        val reason: String = "",
        val versionCode: Long = -1L,
        val packageName: String = "",
        val sha256Hex: String = "",
        val checksumFailed: Boolean = false,
        val certFailed: Boolean = false,
        val checksumMismatch: Boolean = false,
        val checksumUnavailable: Boolean = false,
        val expectedSha256: String = "",
        val actualSha256: String = ""
    )

    fun isTrustedReleaseUrl(rawUrl: String): Boolean {
        if (!RnaNetworkPolicy.isStrictHttpsUrl(rawUrl)) return false
        val host = RnaNetworkPolicy.extractLowercaseHost(rawUrl) ?: return false
        return host in TRUSTED_RELEASE_HOSTS
    }

    fun extractAssetBasename(rawPathOrName: String): String {
        val cleaned = rawPathOrName
            .trim()
            .substringBefore('?')
            .substringBefore('#')
            .removePrefix("*")
            .trim()
        val afterSlash = cleaned.substringAfterLast('/').substringAfterLast('\\')
        return afterSlash.removePrefix("./").trim()
    }

    /**
     * Pure-JVM parser for `SHA256SUMS.txt` that matches by normalized basename so entries like
     * `./RNA-Plugin-v0.03-github.apk`, `apks/RNA-v4.1.8-github.apk`, or `*RNA-v4.1.8-github.apk`
     * all resolve reliably.
     */
    fun parseSha256Sums(text: String, assetFileName: String): String? {
        val targetBase = extractAssetBasename(assetFileName)
        if (targetBase.isBlank()) return null
        val hexRegex = Regex("^[0-9a-f]{64}$")
        val cleanedText = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        for (rawLine in cleanedText.lines()) {
            val trimmed = rawLine.removePrefix("\uFEFF").trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val parts = trimmed.split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) continue
            val hash = parts[0].removePrefix("\uFEFF").trim().lowercase(Locale.US)
            if (!hexRegex.matches(hash)) continue
            val entryBase = extractAssetBasename(parts[1])
            if (entryBase.equals(targetBase, ignoreCase = true)) {
                return hash
            }
        }
        return null
    }

    fun deriveChecksumsUrl(releaseDownloadUrl: String): String? {
        if (!RnaNetworkPolicy.isStrictHttpsUrl(releaseDownloadUrl)) return null
        val clean = releaseDownloadUrl.substringBefore('?').substringBefore('#')
        val host = runCatching { URL(clean).host?.lowercase(Locale.US) }.getOrNull() ?: return null
        // CDN redirect targets (objects/release-assets.githubusercontent.com) do NOT host SHA256SUMS.txt
        if (host != "github.com" && host != "frosty-sys.github.io" && host != "raw.githubusercontent.com") {
            return null
        }
        val slash = clean.lastIndexOf('/')
        if (slash <= 8) return null
        val candidate = clean.substring(0, slash + 1) + "SHA256SUMS.txt"
        return candidate.takeIf { isTrustedReleaseUrl(it) }
    }

    fun stagingDir(context: Context): File =
        File(context.filesDir, "updates").apply { if (!exists()) mkdirs() }

    fun stagedApkFile(context: Context, fileName: String): File {
        val safe = extractAssetBasename(fileName)
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "update.apk" }
        val dir = stagingDir(context)
        val file = File(dir, safe)
        return if (file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
            file
        } else {
            File(dir, "update.apk")
        }
    }

    fun computeFileSha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(32 * 1024)
            var n: Int
            while (fis.read(buf).also { n = it } != -1) {
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    internal suspend fun fetchTrustedTextWithDiagnostic(
        startUrl: String,
        maxRetries: Int = 3
    ): TextFetchResult = withContext(Dispatchers.IO) {
        val backoffs = longArrayOf(500L, 1200L, 2500L)
        var lastDiag = "No response"
        for (attempt in 0 until maxRetries) {
            var current = startUrl.trim()
            var retryable = true
            for (hop in 0 until 6) {
                if (!isTrustedReleaseUrl(current)) {
                    val host = RnaNetworkPolicy.extractLowercaseHost(current).orEmpty()
                    lastDiag = "Untrusted redirect host: ${host.ifBlank { current }}"
                    Log.w(TAG, lastDiag)
                    return@withContext TextFetchResult(null, lastDiag)
                }
                val req = Request.Builder()
                    .url(current)
                    .get()
                    .header("Accept", "text/plain, */*")
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "RNA-TV-Launcher/${com.frostysys.BuildConfig.VERSION_NAME}")
                    .build()
                var redirected = false
                try {
                    sharedOkHttpClient.newCall(req).execute().use { resp ->
                        val code = resp.code
                        if (code in 300..399) {
                            val loc = resp.header("Location")
                            if (loc.isNullOrBlank()) {
                                lastDiag = "HTTP $code redirect missing Location"
                                retryable = false
                                return@use
                            }
                            val next = runCatching { URL(URL(current), loc).toString() }.getOrNull()
                            if (next.isNullOrBlank() || !isTrustedReleaseUrl(next)) {
                                val nextHost = RnaNetworkPolicy.extractLowercaseHost(next).orEmpty()
                                lastDiag = "Blocked redirect host: ${nextHost.ifBlank { loc }}"
                                Log.w(TAG, lastDiag)
                                return@withContext TextFetchResult(null, lastDiag)
                            }
                            current = next
                            redirected = true
                            return@use
                        }
                        if (code == 404) {
                            lastDiag = "HTTP 404 (${RnaNetworkPolicy.extractLowercaseHost(current).orEmpty()})"
                            Log.w(TAG, "Checksum file missing: $lastDiag")
                            return@withContext TextFetchResult(null, lastDiag)
                        }
                        if (!resp.isSuccessful) {
                            lastDiag = "HTTP $code (${RnaNetworkPolicy.extractLowercaseHost(current).orEmpty()})"
                            Log.w(TAG, "Checksum fetch non-2xx: $lastDiag")
                            retryable = code >= 500 || code == 429 || code == 408
                            return@use
                        }
                        val source = resp.body.source()
                        val bytes = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var total = 0
                        while (true) {
                            val read = source.read(buf)
                            if (read == -1) break
                            total += read
                            if (total > MAX_CHECKSUMS_BYTES) {
                                lastDiag = "Checksum file exceeded max size ($MAX_CHECKSUMS_BYTES bytes)"
                                Log.w(TAG, lastDiag)
                                return@withContext TextFetchResult(null, lastDiag)
                            }
                            bytes.write(buf, 0, read)
                        }
                        val body = bytes.toString(Charsets.UTF_8.name()).removePrefix("\uFEFF")
                        if (body.isNotBlank()) {
                            return@withContext TextFetchResult(body, "")
                        }
                        lastDiag = "Empty checksum response"
                        retryable = true
                    }
                    if (redirected) continue
                    break
                } catch (e: Exception) {
                    lastDiag = "${e.javaClass.simpleName}: ${e.message ?: "network error"}"
                    Log.w(TAG, "Checksum fetch failed (attempt ${attempt + 1}/$maxRetries) for $current", e)
                    break
                }
            }
            if (!retryable) break
            if (attempt < maxRetries - 1) {
                delay(backoffs.getOrElse(attempt) { 2000L })
            }
        }
        return@withContext TextFetchResult(null, lastDiag)
    }

    /**
     * Fetches expected SHA-256 for [assetFileName] checking the direct Pages mirror first
     * (no CDN redirect), then release-hosted `SHA256SUMS.txt`.
     */
    suspend fun fetchExpectedSha256ForAsset(
        originalReleaseUrl: String,
        assetFileName: String,
        fallbackSumsUrls: List<String> = listOf(WEBSITE_CHECKSUMS_URL),
        candidateAssetNames: List<String> = emptyList()
    ): ChecksumResolution {
        val candidates = buildList {
            // Priority (2): direct GitHub Pages mirror first (no CDN redirect hop)
            add(WEBSITE_CHECKSUMS_URL)
            // Priority (3): release-hosted SHA256SUMS.txt and any explicit hint URLs
            deriveChecksumsUrl(originalReleaseUrl)?.let { add(it) }
            fallbackSumsUrls.forEach { if (it.isNotBlank() && isTrustedReleaseUrl(it)) add(it) }
        }.distinct()

        val nameCandidates = buildList {
            if (assetFileName.isNotBlank()) add(assetFileName)
            extractAssetBasename(originalReleaseUrl).takeIf { it.isNotBlank() }?.let { add(it) }
            candidateAssetNames.forEach { if (it.isNotBlank()) add(it) }
        }.distinctBy { extractAssetBasename(it).lowercase(Locale.US) }

        val diagnostics = mutableListOf<String>()
        for (sumsUrl in candidates) {
            val result = fetchTrustedTextWithDiagnostic(sumsUrl)
            val text = result.body
            if (text.isNullOrBlank()) {
                diagnostics.add("${RnaNetworkPolicy.extractLowercaseHost(sumsUrl) ?: sumsUrl}: ${result.diagnostic}")
                continue
            }
            for (name in nameCandidates) {
                val matched = parseSha256Sums(text, name)
                if (!matched.isNullOrBlank()) {
                    return ChecksumResolution(
                        expectedSha256 = matched,
                        source = RnaNetworkPolicy.extractLowercaseHost(sumsUrl) ?: sumsUrl
                    )
                }
            }
            diagnostics.add("${RnaNetworkPolicy.extractLowercaseHost(sumsUrl) ?: sumsUrl}: asset not listed")
        }
        val combined = diagnostics.joinToString(" | ").ifBlank { "SHA256SUMS.txt unreachable" }
        return ChecksumResolution(expectedSha256 = "", source = "", diagnostic = combined)
    }

    /**
     * Resolves the expected SHA-256 using the U-4 priority chain:
     * 1. Valid 64-hex [expectedSha256Hint] from `update.json` / GitHub `asset.digest`
     * 2. `https://frosty-sys.github.io/rnatv/update/SHA256SUMS.txt` (direct mirror)
     * 3. GitHub Release `SHA256SUMS.txt`
     */
    suspend fun resolveAuthoritativeExpectedSha256Detailed(
        originalReleaseUrl: String,
        assetFileName: String,
        expectedSha256Hint: String = "",
        fallbackSumsUrls: List<String> = listOf(WEBSITE_CHECKSUMS_URL),
        candidateAssetNames: List<String> = emptyList(),
        onPhase: ((String) -> Unit)? = null
    ): ChecksumResolution {
        val hint = normalizeSha256Digest(expectedSha256Hint)
        if (hint.isNotBlank()) {
            onPhase?.invoke("Verifying SHA-256 checksum...")
            return ChecksumResolution(expectedSha256 = hint, source = "release metadata")
        }
        onPhase?.invoke("Downloading SHA-256 checksum...")
        val resolved = fetchExpectedSha256ForAsset(
            originalReleaseUrl = originalReleaseUrl,
            assetFileName = assetFileName,
            fallbackSumsUrls = fallbackSumsUrls,
            candidateAssetNames = candidateAssetNames
        )
        onPhase?.invoke("Verifying SHA-256 checksum...")
        return resolved
    }

    suspend fun resolveAuthoritativeExpectedSha256(
        originalReleaseUrl: String,
        assetFileName: String,
        expectedSha256Hint: String = "",
        fallbackSumsUrls: List<String> = listOf(WEBSITE_CHECKSUMS_URL),
        candidateAssetNames: List<String> = emptyList(),
        onPhase: ((String) -> Unit)? = null
    ): String {
        return resolveAuthoritativeExpectedSha256Detailed(
            originalReleaseUrl = originalReleaseUrl,
            assetFileName = assetFileName,
            expectedSha256Hint = expectedSha256Hint,
            fallbackSumsUrls = fallbackSumsUrls,
            candidateAssetNames = candidateAssetNames,
            onPhase = onPhase
        ).expectedSha256
    }

    /**
     * Derives canonical release APK names (e.g. `RNA-v4.2.4-github.apk` or `RNA-Plugin-v0.04-github.apk`)
     * directly from a downloaded APK's PackageInfo so mirror downloads named `rna.apk` / `plugin.apk`
     * still match `SHA256SUMS.txt`.
     */
    fun deriveCanonicalReleaseAssetNames(
        context: Context,
        apkFile: File,
        expectedPackageName: String
    ): List<String> {
        val info = getArchiveInfoCompat(context.packageManager, apkFile.absolutePath) ?: return emptyList()
        val rawVer = info.versionName?.trim().orEmpty()
        val ver = rawVer.removePrefix("v").removePrefix("V").trim()
        if (ver.isBlank()) return emptyList()
        return if (expectedPackageName == RNA_PLUGIN_PACKAGE) {
            listOf(
                "RNA-Plugin-v$ver-github.apk",
                "RNA-Plugin-$ver-github.apk",
                "RNA-Plugin-v$ver.apk"
            )
        } else {
            listOf(
                "RNA-v$ver-github.apk",
                "RNA-$ver-github.apk",
                "RNA-v$ver.apk",
                "RNA-v$ver-fdroid.apk"
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha256Set(info: PackageInfo): Set<String> {
        val sigBytesList = mutableListOf<ByteArray>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo
            if (si != null) {
                val sigs = if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
                sigs?.forEach { sigBytesList.add(it.toByteArray()) }
            }
        }
        if (sigBytesList.isEmpty()) {
            info.signatures?.forEach { sigBytesList.add(it.toByteArray()) }
        }
        return sigBytesList.mapNotNull { raw ->
            runCatching {
                MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }

    @Suppress("DEPRECATION")
    fun getVersionCodeCompat(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    @Suppress("DEPRECATION")
    private fun getArchiveInfoCompat(pm: PackageManager, apkPath: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return runCatching { pm.getPackageArchiveInfo(apkPath, flags) }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getInstalledInfoCompat(pm: PackageManager, pkgName: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return runCatching { pm.getPackageInfo(pkgName, flags) }.getOrNull()
    }

    /**
     * Pure-JVM decision helper for anti-downgrade check so unit tests can prove RNA Plugin installs
     * never compare against RNA TV's versionCode (e.g., 418).
     */
    fun isVersionAllowed(
        archiveVersionCode: Long,
        installedTargetVersionCode: Long,
        strictlyNewerRequired: Boolean
    ): Boolean {
        if (installedTargetVersionCode <= 0L) return true
        return if (strictlyNewerRequired) {
            archiveVersionCode > installedTargetVersionCode
        } else {
            archiveVersionCode >= installedTargetVersionCode
        }
    }

    fun verifyUpdateApk(
        context: Context,
        apkFile: File,
        expectedPackageName: String,
        requireUpgradeVersion: Boolean,
        expectedSha256Hex: String? = null,
        requireChecksum: Boolean = true
    ): VerificationResult {
        if (!apkFile.exists() || apkFile.length() < 10_000L) {
            runCatching { apkFile.delete() }
            return VerificationResult(false, "Downloaded APK is missing or incomplete (${apkFile.length()} bytes).")
        }

        val pm = context.packageManager
        val archiveInfo = getArchiveInfoCompat(pm, apkFile.absolutePath)
        if (archiveInfo == null) {
            runCatching { apkFile.delete() }
            return VerificationResult(false, "Downloaded APK could not be parsed (corrupt or incomplete file).")
        }

        // 1. Package name check (always against expected target package, never cross-checked!)
        val archivePkg = archiveInfo.packageName.orEmpty()
        if (!archivePkg.equals(expectedPackageName, ignoreCase = false)) {
            runCatching { apkFile.delete() }
            return VerificationResult(false, "APK package mismatch: expected $expectedPackageName, got $archivePkg.")
        }

        val archiveVersionCode = getVersionCodeCompat(archiveInfo)
        val archiveCerts = extractCertSha256Set(archiveInfo)
        val actualSha = runCatching { computeFileSha256Hex(apkFile) }.getOrDefault("").lowercase(Locale.US)
        val cleanExpected = expectedSha256Hex?.trim()?.lowercase(Locale.US).orEmpty()

        if (archiveCerts.isEmpty()) {
            runCatching { apkFile.delete() }
            return VerificationResult(
                ok = false,
                reason = "APK has no valid signing certificate.",
                versionCode = archiveVersionCode,
                packageName = archivePkg,
                sha256Hex = actualSha,
                expectedSha256 = cleanExpected,
                actualSha256 = actualSha
            )
        }

        // 2. Anti-downgrade & signing cert check strictly against target package's OWN installed versionCode
        val installedTargetInfo = getInstalledInfoCompat(pm, expectedPackageName)
        if (installedTargetInfo != null) {
            val installedVersionCode = getVersionCodeCompat(installedTargetInfo)
            if (!isVersionAllowed(archiveVersionCode, installedVersionCode, requireUpgradeVersion)) {
                runCatching { apkFile.delete() }
                val op = if (requireUpgradeVersion) "<=" else "<"
                return VerificationResult(
                    false,
                    "Blocked downgrade/same-version APK for $expectedPackageName ($archiveVersionCode $op $installedVersionCode)."
                )
            }
            val installedCerts = extractCertSha256Set(installedTargetInfo)
            if (installedCerts.isNotEmpty() && archiveCerts.intersect(installedCerts).isEmpty()) {
                runCatching { apkFile.delete() }
                return VerificationResult(
                    ok = false,
                    reason = "APK signing certificate does not match the installed app.",
                    versionCode = archiveVersionCode,
                    packageName = archivePkg,
                    sha256Hex = actualSha,
                    expectedSha256 = cleanExpected,
                    actualSha256 = actualSha
                )
            }
        } else if (expectedPackageName == RNA_PLUGIN_PACKAGE) {
            // First-time RNA Plugin install: check against RNA TV's own signing certificate
            val hostInfo = getInstalledInfoCompat(pm, context.packageName)
            val hostCerts = hostInfo?.let { extractCertSha256Set(it) }.orEmpty()
            if (hostCerts.isNotEmpty() && archiveCerts.intersect(hostCerts).isEmpty()) {
                runCatching { apkFile.delete() }
                return VerificationResult(
                    ok = false,
                    reason = "RNA Plugin signing certificate does not match this RNA. TV build.",
                    versionCode = archiveVersionCode,
                    packageName = archivePkg,
                    sha256Hex = actualSha,
                    expectedSha256 = cleanExpected,
                    actualSha256 = actualSha
                )
            }
        }

        // 3. SHA256SUMS.txt verification:
        //    - Hash mismatch (actual != expected): delete immediately, NO override.
        //    - Hash unavailable (missing/unreachable): keep staged APK for optional Advanced override.
        if (cleanExpected.isBlank()) {
            if (requireChecksum) {
                return VerificationResult(
                    ok = false,
                    reason = "SHA-256 checksum unavailable in SHA256SUMS.txt",
                    versionCode = archiveVersionCode,
                    packageName = archivePkg,
                    sha256Hex = actualSha,
                    checksumFailed = true,
                    checksumUnavailable = true,
                    expectedSha256 = "",
                    actualSha256 = actualSha
                )
            }
        } else if (actualSha.isBlank() || !RnaKeystoreCrypto.constantTimeEquals(actualSha, cleanExpected)) {
            runCatching { apkFile.delete() }
            return VerificationResult(
                ok = false,
                reason = "SHA-256 checksum mismatch — file deleted.",
                versionCode = archiveVersionCode,
                packageName = archivePkg,
                sha256Hex = actualSha,
                checksumFailed = false,
                checksumMismatch = true,
                expectedSha256 = cleanExpected,
                actualSha256 = actualSha
            )
        }

        return VerificationResult(
            ok = true,
            versionCode = archiveVersionCode,
            packageName = archivePkg,
            sha256Hex = actualSha,
            expectedSha256 = cleanExpected,
            actualSha256 = actualSha
        )
    }

    fun verifyDownloadedStoreApk(
        context: Context,
        apkFile: File,
        expectedSha256Hex: String? = null
    ): VerificationResult {
        if (!apkFile.exists() || apkFile.length() < 10_000L) {
            runCatching { apkFile.delete() }
            return VerificationResult(false, "Downloaded APK is missing or incomplete.")
        }
        val archiveInfo = getArchiveInfoCompat(context.packageManager, apkFile.absolutePath)
        if (archiveInfo == null) {
            runCatching { apkFile.delete() }
            return VerificationResult(false, "Downloaded APK could not be parsed.")
        }
        val archiveCerts = extractCertSha256Set(archiveInfo)
        val actualSha = runCatching { computeFileSha256Hex(apkFile) }.getOrDefault("").lowercase(Locale.US)
        val cleanExpected = expectedSha256Hex?.trim()?.lowercase(Locale.US).orEmpty()
        if (archiveCerts.isEmpty()) {
            runCatching { apkFile.delete() }
            return VerificationResult(
                ok = false,
                reason = "APK has no valid signing certificate.",
                versionCode = getVersionCodeCompat(archiveInfo),
                packageName = archiveInfo.packageName.orEmpty(),
                sha256Hex = actualSha,
                expectedSha256 = cleanExpected,
                actualSha256 = actualSha
            )
        }
        if (cleanExpected.isNotBlank()) {
            if (actualSha.isBlank() || !RnaKeystoreCrypto.constantTimeEquals(actualSha, cleanExpected)) {
                runCatching { apkFile.delete() }
                return VerificationResult(
                    ok = false,
                    reason = "SHA-256 checksum mismatch — file deleted.",
                    versionCode = getVersionCodeCompat(archiveInfo),
                    packageName = archiveInfo.packageName.orEmpty(),
                    sha256Hex = actualSha,
                    checksumFailed = false,
                    checksumMismatch = true,
                    expectedSha256 = cleanExpected,
                    actualSha256 = actualSha
                )
            }
        }
        return VerificationResult(
            ok = true,
            versionCode = getVersionCodeCompat(archiveInfo),
            packageName = archiveInfo.packageName.orEmpty(),
            sha256Hex = actualSha,
            expectedSha256 = cleanExpected,
            actualSha256 = actualSha
        )
    }
}
