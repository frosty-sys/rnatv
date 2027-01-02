package com.frostysys.ui.tv.ultralite

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.frostysys.BuildConfig
import com.frostysys.R
import com.frostysys.ui.tv.ApkDownloadStatus
import com.frostysys.ui.tv.RnaBackgroundUpdateManager
import com.frostysys.ui.tv.RnaControllerNetworkBridge
import com.frostysys.ui.tv.RnaQrCodeGenerator
import com.frostysys.ui.tv.RnaUpdateManager
import com.frostysys.util.RnaUnifiedApkDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Slide-in translucent side drawers (460dp) matching the full Compose launcher:
 * - Left: Devices & Web Companion Remote drawer (QR code, pairing PIN, pending approval,
 *         connected controllers with disconnect, Wi-Fi/Bluetooth shortcuts)
 * - Right: Updates & RNA Plugin status drawer (distinguishes Not Installed vs Up to date vs Update Available)
 */
object UltraSideDrawers {

    fun showDevicesDrawer(
        activity: Activity,
        overlayHost: FrameLayout,
        scope: CoroutineScope,
        onDismiss: () -> Unit
    ) {
        val jobs = mutableListOf<Job>()
        val cleanup: () -> Unit = {
            jobs.forEach { it.cancel() }
            jobs.clear()
        }

        showDrawerShell(
            activity = activity,
            overlayHost = overlayHost,
            fromLeft = true,
            title = "Devices & Remote",
            onCloseExtra = cleanup,
            onDismiss = onDismiss
        ) { body ->
            val ip = findLocalIpv4()
            val port = RnaControllerNetworkBridge.WEB_COMPANION_PORT

            // QR Code + Web Companion Card
            val qrCard = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.ultra_card_selector)
                setPadding(activity.dpPx(14), activity.dpPx(14), activity.dpPx(14), activity.dpPx(14))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = activity.dpPx(12) }
            }
            val qrImg = ImageView(activity).apply {
                contentDescription = "Web Companion QR code"
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(activity.ultraColor(R.color.ultra_white))
                setPadding(activity.dpPx(6), activity.dpPx(6), activity.dpPx(6), activity.dpPx(6))
                layoutParams = LinearLayout.LayoutParams(activity.dpPx(104), activity.dpPx(104)).apply {
                    marginEnd = activity.dpPx(14)
                }
            }
            val qrMeta = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val qrUrlText = TextView(activity).apply {
                text = if (ip != null) "http://$ip:$port" else "Offline"
                setTextColor(activity.ultraColor(R.color.ultra_cyan))
                textSize = 12.5f
                tag = "font_mono"
            }
            val pinLabel = TextView(activity).apply {
                text = "PAIRING PIN"
                setTextColor(activity.ultraColor(R.color.ultra_outline))
                textSize = 10.5f
                setPadding(0, activity.dpPx(8), 0, activity.dpPx(2))
            }
            val pinValue = TextView(activity).apply {
                text = RnaControllerNetworkBridge.pinCodeSlot1.value
                setTextColor(activity.ultraColor(R.color.ultra_primary))
                textSize = 20f
                tag = "font_mono"
            }
            qrMeta.addView(TextView(activity).apply {
                text = "WEB COMPANION"
                setTextColor(activity.ultraColor(R.color.ultra_on_surface))
                textSize = 12f
                tag = "font_display"
                typeface = UltraFontApplier.displayTypeface(activity, bold = true)
            })
            qrMeta.addView(qrUrlText)
            qrMeta.addView(pinLabel)
            qrMeta.addView(pinValue)
            qrCard.addView(qrImg)
            qrCard.addView(qrMeta)
            body.addView(qrCard)

            body.addView(infoBlock(activity, "Status", if (ip != null) "Ready on LAN" else "Offline", R.color.ultra_emerald))

            // Pending Pairing Approval Container (live)
            val pendingHolder = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            body.addView(pendingHolder)

            // Connected Controllers Container (live)
            body.addView(TextView(activity).apply {
                text = "Connected Controllers"
                setTextColor(activity.ultraColor(R.color.ultra_on_surface_variant))
                textSize = 12.5f
                tag = "font_display"
                typeface = UltraFontApplier.displayTypeface(activity, bold = true)
                setPadding(activity.dpPx(4), activity.dpPx(8), 0, activity.dpPx(6))
            })
            val controllersHolder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(controllersHolder)

            var selectedSlot = 1
            val slotRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = activity.dpPx(10) }
            }
            val slot1Btn = makeDrawerBtn(activity, "Slot 1") {}.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = activity.dpPx(6)
                }
            }
            val slot2Btn = makeDrawerBtn(activity, "Slot 2") {}.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = activity.dpPx(6)
                }
            }
            fun updatePinAndQr() {
                val pin = if (selectedSlot == 2) {
                    RnaControllerNetworkBridge.pinCodeSlot2.value
                } else {
                    RnaControllerNetworkBridge.pinCodeSlot1.value
                }
                pinValue.text = pin
                val activeIp = findLocalIpv4()
                val fullUrl = if (activeIp != null) "http://$activeIp:$port/?pin=$pin" else null
                qrUrlText.text = if (activeIp != null) "http://$activeIp:$port" else "Offline"
                slot1Btn.alpha = if (selectedSlot == 1) 1f else 0.65f
                slot2Btn.alpha = if (selectedSlot == 2) 1f else 0.65f
                if (fullUrl != null) {
                    jobs += scope.launch {
                        val bmp = withContext(Dispatchers.Default) {
                            renderQrBitmap(activity, fullUrl, sizePx = 280)
                        }
                        if (bmp != null) {
                            qrImg.setImageBitmap(bmp)
                            qrImg.visibility = View.VISIBLE
                        }
                    }
                } else {
                    qrImg.setImageDrawable(null)
                    qrImg.visibility = View.GONE
                }
            }
            slot1Btn.setOnClickListener {
                selectedSlot = 1
                updatePinAndQr()
            }
            slot2Btn.setOnClickListener {
                selectedSlot = 2
                RnaControllerNetworkBridge.openSlot2PairingWithNewPin()
                updatePinAndQr()
            }
            slotRow.addView(slot1Btn)
            slotRow.addView(slot2Btn)
            body.addView(slotRow)

            // Quick Connectivity Shortcuts
            val shortcutsRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = activity.dpPx(6) }
            }
            val wifiBtn = makeDrawerBtn(activity, "Wi-Fi Settings") {
                runCatching { activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = activity.dpPx(6)
                }
            }
            val btBtn = makeDrawerBtn(activity, "Bluetooth") {
                runCatching { activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = activity.dpPx(6)
                }
            }
            shortcutsRow.addView(wifiBtn)
            shortcutsRow.addView(btBtn)
            body.addView(shortcutsRow)

            val manageRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = activity.dpPx(6) }
            }
            val rotateBtn = makeDrawerBtn(activity, "Rotate PIN") {
                RnaControllerNetworkBridge.regeneratePinForSlot(activity, selectedSlot)
                updatePinAndQr()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = activity.dpPx(6)
                }
            }
            val revokeBtn = makeDrawerBtn(activity, "Revoke All") {
                RnaControllerNetworkBridge.revokeAllPairedDevices(activity)
                Toast.makeText(activity, "Paired devices revoked", Toast.LENGTH_SHORT).show()
                updatePinAndQr()
            }.apply {
                setTextColor(activity.ultraColor(R.color.ultra_coral))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = activity.dpPx(6)
                }
            }
            manageRow.addView(rotateBtn)
            manageRow.addView(revokeBtn)
            body.addView(manageRow)

            // Observe Pairing PINs & render QR Bitmap
            jobs += scope.launch {
                RnaControllerNetworkBridge.pinCodeSlot1.collectLatest {
                    if (selectedSlot == 1) updatePinAndQr()
                }
            }
            jobs += scope.launch {
                RnaControllerNetworkBridge.pinCodeSlot2.collectLatest {
                    if (selectedSlot == 2) updatePinAndQr()
                }
            }

            // Observe Pending Pairing Approval
            jobs += scope.launch {
                RnaControllerNetworkBridge.pendingPairingApproval.collectLatest { req ->
                    pendingHolder.removeAllViews()
                    if (req == null) {
                        pendingHolder.visibility = View.GONE
                    } else {
                        pendingHolder.visibility = View.VISIBLE
                        val card = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            setBackgroundResource(R.drawable.ultra_card_selector)
                            setPadding(activity.dpPx(14), activity.dpPx(12), activity.dpPx(14), activity.dpPx(12))
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = activity.dpPx(10) }
                        }
                        card.addView(TextView(activity).apply {
                            text = "Pairing Request"
                            setTextColor(activity.ultraColor(R.color.ultra_amber))
                            textSize = 13f
                            tag = "font_display"
                            typeface = UltraFontApplier.displayTypeface(activity, bold = true)
                        })
                        card.addView(TextView(activity).apply {
                            text = "${req.deviceName} (${req.ipAddress}) • Slot ${req.targetSlot}"
                            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
                            textSize = 12.5f
                            setPadding(0, activity.dpPx(4), 0, activity.dpPx(8))
                        })
                        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                        val approveBtn = makeDrawerBtn(activity, "Approve") {
                            RnaControllerNetworkBridge.resolvePendingPairing(req.id, approved = true)
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginEnd = activity.dpPx(6)
                            }
                        }
                        val rejectBtn = makeDrawerBtn(activity, "Reject") {
                            RnaControllerNetworkBridge.resolvePendingPairing(req.id, approved = false)
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginStart = activity.dpPx(6)
                            }
                        }
                        btnRow.addView(approveBtn)
                        btnRow.addView(rejectBtn)
                        card.addView(btnRow)
                        pendingHolder.addView(card)
                        UltraFontApplier.applyRecursively(card)
                    }
                }
            }

            // Observe Connected Controllers
            jobs += scope.launch {
                RnaControllerNetworkBridge.connectedControllers.collectLatest { list ->
                    controllersHolder.removeAllViews()
                    if (list.isEmpty()) {
                        controllersHolder.addView(infoBlock(activity, "Controllers", "None connected", R.color.ultra_outline))
                    } else {
                        list.forEach { ctrl ->
                            val card = LinearLayout(activity).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setBackgroundResource(R.drawable.ultra_card_selector)
                                setPadding(activity.dpPx(14), activity.dpPx(10), activity.dpPx(14), activity.dpPx(10))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = activity.dpPx(8) }
                            }
                            val textCol = LinearLayout(activity).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            }
                            textCol.addView(TextView(activity).apply {
                                text = "P${ctrl.slot} • ${ctrl.deviceName}"
                                setTextColor(activity.ultraColor(R.color.ultra_on_surface))
                                textSize = 13f
                                tag = "font_display"
                                typeface = UltraFontApplier.displayTypeface(activity, bold = true)
                            })
                            textCol.addView(TextView(activity).apply {
                                text = "${ctrl.ipAddress} • ${ctrl.mode.label}"
                                setTextColor(activity.ultraColor(R.color.ultra_outline))
                                textSize = 11.5f
                                tag = "font_mono"
                            })
                            val discBtn = TextView(activity).apply {
                                text = "Disconnect"
                                setTextColor(activity.ultraColor(R.color.ultra_coral))
                                textSize = 11.5f
                                isFocusable = true
                                isClickable = true
                                setBackgroundResource(R.drawable.ultra_pill_selector)
                                setPadding(activity.dpPx(12), activity.dpPx(6), activity.dpPx(12), activity.dpPx(6))
                                setOnFocusChangeListener { v, f ->
                                    (v as TextView).setTextColor(
                                        if (f) activity.ultraColor(R.color.ultra_on_focus_white)
                                        else activity.ultraColor(R.color.ultra_coral)
                                    )
                                }
                                setOnClickListener {
                                    RnaControllerNetworkBridge.disconnectController(ctrl.deviceId)
                                }
                            }
                            card.addView(textCol)
                            card.addView(discBtn)
                            controllersHolder.addView(card)
                            UltraFontApplier.applyRecursively(card)
                        }
                    }
                }
            }
        }
    }

    fun showUpdatesDrawer(
        activity: Activity,
        overlayHost: FrameLayout,
        scope: CoroutineScope,
        onDismiss: () -> Unit
    ) {
        val jobs = mutableListOf<Job>()
        val cleanup: () -> Unit = {
            jobs.forEach { it.cancel() }
            jobs.clear()
        }

        showDrawerShell(
            activity = activity,
            overlayHost = overlayHost,
            fromLeft = false,
            title = "Updates",
            onCloseExtra = cleanup,
            onDismiss = onDismiss
        ) { body ->
            val tvInfoCard = infoBlock(activity, "RNA. TV", "v${BuildConfig.VERSION_NAME}", R.color.ultra_primary)
            val pluginInfoCard = infoBlock(activity, "RNA Plugin", "Checking...", R.color.ultra_amber)
            body.addView(tvInfoCard)
            body.addView(pluginInfoCard)

            val resultView = TextView(activity).apply {
                text = if (BuildConfig.IS_FDROID) "F-Droid builds update via F-Droid." else "Checking latest release..."
                setTextColor(activity.ultraColor(R.color.ultra_on_surface_variant))
                textSize = 13f
                setPadding(activity.dpPx(4), activity.dpPx(6), activity.dpPx(4), activity.dpPx(10))
            }
            body.addView(resultView)

            val tvProgressHolder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val tvActionsHolder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val changelogHolder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val pluginProgressHolder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val pluginActionsHolder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

            body.addView(tvProgressHolder)
            body.addView(tvActionsHolder)
            body.addView(changelogHolder)
            body.addView(pluginProgressHolder)
            body.addView(pluginActionsHolder)

            if (!BuildConfig.IS_FDROID) {
                var remindersEnabled = RnaUpdateManager.isUpdateRemindersEnabled(activity)
                lateinit var reminderBtn: TextView
                reminderBtn = makeDrawerBtn(activity, "Update Reminders: ${if (remindersEnabled) "ON" else "OFF"}") {
                    remindersEnabled = !remindersEnabled
                    RnaUpdateManager.setUpdateRemindersEnabled(activity, remindersEnabled)
                    reminderBtn.text = "Update Reminders: ${if (remindersEnabled) "ON" else "OFF"}"
                }

                fun renderDownloadStatus(
                    holder: LinearLayout,
                    status: ApkDownloadStatus,
                    isPlugin: Boolean
                ) {
                    holder.removeAllViews()
                    when (status) {
                        ApkDownloadStatus.Idle -> Unit
                        is ApkDownloadStatus.Downloading -> {
                            val card = LinearLayout(activity).apply {
                                orientation = LinearLayout.VERTICAL
                                setBackgroundResource(R.drawable.ultra_card_selector)
                                setPadding(activity.dpPx(14), activity.dpPx(12), activity.dpPx(14), activity.dpPx(12))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = activity.dpPx(10) }
                            }
                            val pct = (status.progressFraction * 100f).toInt().coerceIn(0, 100)
                            val label = status.statusLabel.ifBlank {
                                if (status.totalMb > 0f) {
                                    String.format("%.1f / %.1f MB (%d%%)", status.downloadedMb, status.totalMb, pct)
                                } else {
                                    String.format("%.1f MB downloaded", status.downloadedMb)
                                }
                            }
                            card.addView(TextView(activity).apply {
                                text = label
                                setTextColor(activity.ultraColor(R.color.ultra_on_surface))
                                textSize = 12.5f
                                tag = "font_mono"
                            })
                            card.addView(ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                                max = 100
                                isIndeterminate = status.totalMb <= 0f
                                progress = pct
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    activity.dpPx(6)
                                ).apply {
                                    topMargin = activity.dpPx(8)
                                    bottomMargin = activity.dpPx(8)
                                }
                            })
                            card.addView(makeDrawerBtn(activity, "Cancel") {
                                if (isPlugin) RnaBackgroundUpdateManager.cancelPluginDownload()
                                else RnaBackgroundUpdateManager.cancelTvDownload()
                            })
                            holder.addView(card)
                            UltraFontApplier.applyRecursively(card)
                        }
                        is ApkDownloadStatus.Completed -> {
                            val card = LinearLayout(activity).apply {
                                orientation = LinearLayout.VERTICAL
                                setBackgroundResource(R.drawable.ultra_card_selector)
                                setPadding(activity.dpPx(14), activity.dpPx(12), activity.dpPx(14), activity.dpPx(12))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = activity.dpPx(10) }
                            }
                            card.addView(TextView(activity).apply {
                                text = "${if (isPlugin) "RNA Plugin" else "RNA. TV"} ready (${status.apkFile.name})"
                                setTextColor(activity.ultraColor(R.color.ultra_emerald))
                                textSize = 12.5f
                            })
                            card.addView(makeDrawerBtn(activity, "Install") {
                                RnaBackgroundUpdateManager.installPendingUpdate(activity)
                            })
                            holder.addView(card)
                            UltraFontApplier.applyRecursively(card)
                        }
                        is ApkDownloadStatus.ChecksumFailed -> {
                            val isMismatch = status.expectedSha.isNotBlank() && status.actualSha.isNotBlank()
                            val card = LinearLayout(activity).apply {
                                orientation = LinearLayout.VERTICAL
                                setBackgroundResource(R.drawable.ultra_card_selector)
                                setPadding(activity.dpPx(14), activity.dpPx(12), activity.dpPx(14), activity.dpPx(12))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = activity.dpPx(10) }
                            }
                            card.addView(TextView(activity).apply {
                                text = if (isMismatch) "SHA-256 verification failed" else "SHA-256 checksum unavailable"
                                setTextColor(activity.ultraColor(R.color.ultra_coral))
                                textSize = 13f
                                tag = "font_display"
                                typeface = UltraFontApplier.displayTypeface(activity, bold = true)
                            })
                            val detail = when {
                                isMismatch -> "Expected: ${status.expectedSha.take(16)}…\nGot: ${status.actualSha.take(16)}…"
                                status.reason.isNotBlank() -> status.reason
                                else -> "Checksum file could not be reached."
                            }
                            card.addView(TextView(activity).apply {
                                text = detail
                                setTextColor(activity.ultraColor(R.color.ultra_on_surface_variant))
                                textSize = 12f
                                tag = "font_mono"
                                setPadding(0, activity.dpPx(6), 0, activity.dpPx(8))
                            })
                            card.addView(makeDrawerBtn(activity, "Cancel") {
                                RnaBackgroundUpdateManager.cancelPendingUpdate(activity, deleteFile = true)
                            })
                            // SECURITY: Never allow Install Anyway on actual SHA-256 hash mismatch.
                            if (status.expectedSha.isBlank()) {
                                card.addView(makeDrawerBtn(activity, "Install Anyway") {
                                    RnaBackgroundUpdateManager.installPendingUpdate(activity)
                                })
                            }
                            holder.addView(card)
                            UltraFontApplier.applyRecursively(card)
                        }
                        is ApkDownloadStatus.Error -> {
                            holder.addView(infoBlock(activity, "Download Error", status.message, R.color.ultra_coral))
                        }
                    }
                }

                jobs += scope.launch {
                    RnaBackgroundUpdateManager.tvStatus.collectLatest { st ->
                        renderDownloadStatus(tvProgressHolder, st, isPlugin = false)
                    }
                }
                jobs += scope.launch {
                    RnaBackgroundUpdateManager.pluginStatus.collectLatest { st ->
                        renderDownloadStatus(pluginProgressHolder, st, isPlugin = true)
                    }
                }

                lateinit var runCheck: () -> Unit
                runCheck = {
                    resultView.text = "Checking latest release..."
                    tvActionsHolder.removeAllViews()
                    changelogHolder.removeAllViews()
                    pluginActionsHolder.removeAllViews()
                    val plugVal = pluginInfoCard.getChildAt(1) as? TextView
                    plugVal?.text = "Checking..."
                    jobs += scope.launch {
                        val tvUpdate = runCatching { RnaUpdateManager.fetchLatestUpdateInfo(activity) }.getOrNull()
                        if (tvUpdate != null && tvUpdate.isNewerThanInstalled) {
                            resultView.text = "New RNA. TV v${tvUpdate.remoteVersionNormalized} available."
                            val fallbackUrl = RnaUnifiedApkDownloader.buildReleaseApkFallbackUrl(tvUpdate.remoteVersionNormalized)
                            val primaryUrl = tvUpdate.apkDownloadUrl.ifBlank { fallbackUrl }
                            val dlBtn = makeDrawerBtn(activity, "Download RNA. TV v${tvUpdate.remoteVersionNormalized}") {
                                RnaBackgroundUpdateManager.startTvUpdateDownload(
                                    context = activity,
                                    primaryUrl = primaryUrl,
                                    fallbackUrl = if (primaryUrl != fallbackUrl) fallbackUrl else null,
                                    targetFileName = tvUpdate.apkAssetName.ifBlank { "RNA-v${tvUpdate.remoteVersionNormalized}-github.apk" },
                                    versionLabel = tvUpdate.remoteVersionRaw,
                                    expectedSha256Hint = tvUpdate.expectedSha256,
                                    checksumsUrlHint = tvUpdate.checksumsUrl
                                )
                            }
                            tvActionsHolder.addView(dlBtn)

                            if (tvUpdate.fullChangelog.isNotBlank()) {
                                var expanded = false
                                val notesTv = TextView(activity).apply {
                                    text = tvUpdate.fullChangelog
                                    setTextColor(activity.ultraColor(R.color.ultra_on_surface_variant))
                                    textSize = 12f
                                    visibility = View.GONE
                                    setPadding(activity.dpPx(10), activity.dpPx(8), activity.dpPx(10), activity.dpPx(10))
                                    setBackgroundResource(R.drawable.ultra_card_selector)
                                }
                                val toggleNotes = makeDrawerBtn(activity, "Show Changelog") {}
                                toggleNotes.setOnClickListener {
                                    expanded = !expanded
                                    notesTv.visibility = if (expanded) View.VISIBLE else View.GONE
                                    toggleNotes.text = if (expanded) "Hide Changelog" else "Show Changelog"
                                }
                                changelogHolder.addView(toggleNotes)
                                changelogHolder.addView(notesTv)
                            }
                        } else if (tvUpdate != null) {
                            resultView.text = "RNA. TV is up to date."
                        } else {
                            resultView.text = "Could not reach GitHub Releases."
                        }

                        val installedPluginVer = RnaUpdateManager.getInstalledPluginVersion(activity)
                        val plugStatus = runCatching { RnaUpdateManager.fetchPluginStoreStatus(activity) }.getOrNull()
                        when {
                            installedPluginVer == null -> {
                                plugVal?.text = "Not Installed"
                                plugVal?.setTextColor(activity.ultraColor(R.color.ultra_outline))
                                if (plugStatus != null && plugStatus.apkDownloadUrl.isNotBlank()) {
                                    pluginActionsHolder.addView(makeDrawerBtn(activity, "Install RNA Plugin v${plugStatus.remoteVersion}") {
                                        RnaBackgroundUpdateManager.startPluginUpdateDownload(
                                            context = activity,
                                            preferredUrl = plugStatus.apkDownloadUrl,
                                            preferredAssetName = plugStatus.apkAssetName,
                                            versionLabel = plugStatus.remoteVersion,
                                            expectedSha256Hint = plugStatus.expectedSha256,
                                            checksumsUrlHint = plugStatus.checksumsUrl
                                        )
                                    })
                                }
                            }
                            plugStatus?.updateAvailable == true -> {
                                plugVal?.text = "v$installedPluginVer → v${plugStatus.remoteVersion}"
                                plugVal?.setTextColor(activity.ultraColor(R.color.ultra_amber))
                                pluginActionsHolder.addView(makeDrawerBtn(activity, "Update Plugin v${plugStatus.remoteVersion}") {
                                    RnaBackgroundUpdateManager.startPluginUpdateDownload(
                                        context = activity,
                                        preferredUrl = plugStatus.apkDownloadUrl,
                                        preferredAssetName = plugStatus.apkAssetName,
                                        versionLabel = plugStatus.remoteVersion,
                                        expectedSha256Hint = plugStatus.expectedSha256,
                                        checksumsUrlHint = plugStatus.checksumsUrl
                                    )
                                })
                            }
                            plugStatus != null && plugStatus.apkDownloadUrl.isNotBlank() -> {
                                plugVal?.text = "Up to date (v$installedPluginVer)"
                                plugVal?.setTextColor(activity.ultraColor(R.color.ultra_emerald))
                            }
                            else -> {
                                plugVal?.text = "Installed v$installedPluginVer"
                                plugVal?.setTextColor(activity.ultraColor(R.color.ultra_on_surface_variant))
                            }
                        }
                        UltraFontApplier.applyRecursively(body)
                    }
                }

                body.addView(makeDrawerBtn(activity, "Check Now") { runCheck() })
                body.addView(reminderBtn)
                runCheck()
            }
        }
    }

    private fun renderQrBitmap(activity: Activity, payload: String, sizePx: Int): Bitmap? = runCatching {
        val qr = RnaQrCodeGenerator.encode(payload)
        val quiet = 2
        val totalModules = qr.size + quiet * 2
        val scale = (sizePx / totalModules).coerceAtLeast(1)
        val dim = totalModules * scale
        val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        val white = activity.ultraColor(R.color.ultra_white)
        val dark = activity.ultraColor(R.color.ultra_qr_module)
        val pixels = IntArray(dim * dim) { white }
        for (my in 0 until qr.size) {
            for (mx in 0 until qr.size) {
                if (!qr.get(mx, my)) continue
                val px0 = (mx + quiet) * scale
                val py0 = (my + quiet) * scale
                for (dy in 0 until scale) {
                    val rowOff = (py0 + dy) * dim + px0
                    for (dx in 0 until scale) {
                        pixels[rowOff + dx] = dark
                    }
                }
            }
        }
        bmp.setPixels(pixels, 0, dim, 0, 0, dim, dim)
        bmp
    }.getOrNull()

    private fun showDrawerShell(
        activity: Activity,
        overlayHost: FrameLayout,
        fromLeft: Boolean,
        title: String,
        onCloseExtra: () -> Unit = {},
        onDismiss: () -> Unit,
        populate: (LinearLayout) -> Unit
    ) {
        overlayHost.removeAllViews()
        overlayHost.visibility = View.VISIBLE

        val scrim = View(activity).apply {
            setBackgroundColor(activity.ultraColor(R.color.ultra_scrim_drawer))
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(activity.ultraColor(R.color.ultra_drawer_surface))
            setPadding(activity.dpPx(28), activity.dpPx(28), activity.dpPx(28), activity.dpPx(24))
            isClickable = true
        }
        val closeAction = {
            onCloseExtra()
            UltraMotionEngine.animateDrawerOut(panel, toLeft = fromLeft) {
                overlayHost.removeAllViews()
                overlayHost.visibility = View.GONE
                onDismiss()
            }
        }
        scrim.setOnClickListener { closeAction() }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, activity.dpPx(18))
        }
        header.addView(TextView(activity).apply {
            text = title
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 22f
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(context, bold = true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val closeBtn = TextView(activity).apply {
            text = "Close"
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 12.5f
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.ultra_pill_selector)
            setPadding(activity.dpPx(16), activity.dpPx(8), activity.dpPx(16), activity.dpPx(8))
            setOnFocusChangeListener { v, f ->
                (v as TextView).setTextColor(
                    if (f) activity.ultraColor(R.color.ultra_on_focus_white)
                    else activity.ultraColor(R.color.ultra_on_surface)
                )
            }
            setOnClickListener { closeAction() }
        }
        header.addView(closeBtn)
        panel.addView(header)

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        populate(body)
        scroll.addView(body)
        panel.addView(scroll)

        overlayHost.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlayHost.addView(
            panel,
            FrameLayout.LayoutParams(
                activity.dpPx(460),
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (fromLeft) Gravity.START else Gravity.END
            )
        )
        UltraFontApplier.applyRecursively(panel)
        UltraMotionEngine.animateDrawerIn(panel, fromLeft = fromLeft)
        closeBtn.post { closeBtn.requestFocus() }
    }

    private fun infoBlock(activity: Activity, k: String, v: String, accentColorRes: Int): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.ultra_card_selector)
            setPadding(activity.dpPx(16), activity.dpPx(14), activity.dpPx(16), activity.dpPx(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpPx(10) }
            addView(TextView(activity).apply {
                text = k
                setTextColor(activity.ultraColor(R.color.ultra_on_surface_variant))
                textSize = 13.5f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(activity).apply {
                text = v
                setTextColor(activity.ultraColor(accentColorRes))
                textSize = 13f
                tag = "font_mono"
            })
        }

    private fun makeDrawerBtn(activity: Activity, label: String, onClick: () -> Unit): TextView =
        TextView(activity).apply {
            text = label
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 13f
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.ultra_pill_selector)
            setPadding(activity.dpPx(16), activity.dpPx(11), activity.dpPx(16), activity.dpPx(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = activity.dpPx(8) }
            setOnFocusChangeListener { v, f ->
                (v as TextView).setTextColor(
                    if (f) activity.ultraColor(R.color.ultra_on_focus_white)
                    else activity.ultraColor(R.color.ultra_on_surface)
                )
            }
            setOnClickListener { onClick() }
        }

    private fun findLocalIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList()
            ?.flatMap { it.inetAddresses.toList() }
            ?.firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
            ?.hostAddress
    }.getOrNull()
}
