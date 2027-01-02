package com.frostysys.ui.tv.ultralite

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import com.frostysys.R
import com.frostysys.data.TvAppCustomEntity
import com.frostysys.ui.tv.KEY_CONTROL_APP_ICON_SHAPE
import com.frostysys.ui.tv.RnaAdbEngine
import com.frostysys.ui.tv.TvAppIconShape
import com.frostysys.ui.tv.UltraIconLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure Android View modal dialogs for App Management:
 * - Long-Press Context Menu with live shaped icon header, vector icons, Force Stop (ADB), Uninstall,
 *   and `ignoredFirstOkUp` key-up guard
 * - App Details Dialog
 * - Expanded Customize Dialog with live shaped preview & tile accent color swatches
 * - Add Apps to Home Favorites Dialog
 */
object UltraAppDialogs {

    private val TILE_ACCENT_SWATCHES = listOf(
        "#FF263159",
        "#FF303F9F",
        "#FF2D2654",
        "#FF1F3847",
        "#FF1E3A36",
        "#FF3A2A35",
        "#FF4A3620"
    )

    private fun createStyledModal(
        activity: Activity,
        widthDp: Int,
        heightDp: Int = ViewGroup.LayoutParams.WRAP_CONTENT
    ): Pair<Dialog, LinearLayout> {
        val dlg = Dialog(activity, R.style.UltraDialogTheme)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val backdrop = FrameLayout(activity).apply {
            setBackgroundColor(activity.ultraColor(R.color.ultra_scrim_modal))
            setOnClickListener { dlg.dismiss() }
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.ultra_dialog_bg)
            setPadding(activity.dpPx(24), activity.dpPx(22), activity.dpPx(24), activity.dpPx(20))
            isClickable = true
        }
        val lp = FrameLayout.LayoutParams(
            activity.dpPx(widthDp),
            if (heightDp > 0) activity.dpPx(heightDp) else ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        backdrop.addView(panel, lp)
        dlg.setContentView(backdrop)
        dlg.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        dlg.setOnShowListener { UltraMotionEngine.animateModalPopIn(panel) }
        return dlg to panel
    }

    private fun buildAppHeader(activity: Activity, item: UltraAppItem): View {
        val prefs = activity.getSharedPreferences(com.frostysys.RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
        val shape = TvAppIconShape.fromId(prefs.getString(KEY_CONTROL_APP_ICON_SHAPE, TvAppIconShape.CIRCLE.id))
        val pkgInfo = if (!item.isRnaApp && item.virtualAction == UltraVirtualAction.NONE) {
            runCatching { activity.packageManager.getPackageInfo(item.packageName, 0) }.getOrNull()
        } else null
        val versionStr = pkgInfo?.versionName?.let { "v$it" } ?: if (item.isRnaApp) "Web App" else "Built-in"

        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, activity.dpPx(14))
        }
        val preview = UltraShapedAppIconView(activity).apply {
            setShape(if (shape.isWideBanner) TvAppIconShape.SQUIRCLE else shape)
            setTileFillColor(resolveAccentForShape(activity, item.packageName))
            layoutParams = LinearLayout.LayoutParams(activity.dpPx(48), activity.dpPx(48)).apply {
                marginEnd = activity.dpPx(12)
            }
        }
        val img = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        preview.addView(img)
        if (item.virtualAction == UltraVirtualAction.NONE) {
            UltraIconLoader.loadInto(activity, img, item.packageName, activity.dpPx(48), activity.dpPx(48), preferBanner = false)
        } else {
            img.setImageResource(R.drawable.ic_ultra_apps)
            img.scaleType = ImageView.ScaleType.CENTER_INSIDE
            img.setPadding(activity.dpPx(10), activity.dpPx(10), activity.dpPx(10), activity.dpPx(10))
            img.setColorFilter(activity.ultraColor(R.color.ultra_on_surface), PorterDuff.Mode.SRC_IN)
        }
        row.addView(preview)

        val meta = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        meta.addView(TextView(activity).apply {
            text = item.title
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 17f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(activity, bold = true)
        })
        meta.addView(TextView(activity).apply {
            text = "${item.packageName} • $versionStr"
            setTextColor(activity.ultraColor(R.color.ultra_text_secondary))
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            tag = "font_mono"
        })
        row.addView(meta)
        return row
    }

    fun showContextMenu(
        activity: Activity,
        item: UltraAppItem,
        scope: CoroutineScope? = null,
        onOpen: () -> Unit,
        onToggleFavorite: () -> Unit,
        onMove: () -> Unit,
        onCustomize: () -> Unit,
        onDetails: () -> Unit,
        onToggleHidden: () -> Unit
    ) {
        val (dlg, panel) = createStyledModal(activity, 400)
        var ignoreFirstOkUp = true
        dlg.setOnKeyListener { _, keyCode, event ->
            if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
                event.action == KeyEvent.ACTION_UP && ignoreFirstOkUp
            ) {
                ignoreFirstOkUp = false
                return@setOnKeyListener true
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                ignoreFirstOkUp = false
            }
            false
        }

        panel.addView(buildAppHeader(activity, item))

        val isAndroidApp = !item.isRnaApp && item.virtualAction == UltraVirtualAction.NONE
        val actions = mutableListOf<Triple<String, Int, () -> Unit>>(
            Triple("Open", R.drawable.ic_ultra_apps) { dlg.dismiss(); onOpen() },
            Triple(if (item.isFavorite) "Remove from Home" else "Add to Home", R.drawable.ic_ultra_home) { dlg.dismiss(); onToggleFavorite() },
            Triple("Move / Reorder", R.drawable.ic_ultra_tune) { dlg.dismiss(); onMove() },
            Triple("Customize", R.drawable.ic_ultra_wallpaper) { dlg.dismiss(); onCustomize() },
            Triple("App Details", R.drawable.ic_ultra_search) { dlg.dismiss(); onDetails() },
            Triple(if (item.isHidden) "Unhide App" else "Hide App", R.drawable.ic_ultra_settings) { dlg.dismiss(); onToggleHidden() }
        )
        if (isAndroidApp) {
            actions.add(Triple("Android App Info", R.drawable.ic_ultra_settings) {
                dlg.dismiss()
                runCatching {
                    activity.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${item.packageName}")
                        }
                    )
                }
            })
            if (RnaAdbEngine.isConnected && scope != null) {
                actions.add(Triple("Force Stop (ADB)", R.drawable.ic_ultra_tune) {
                    dlg.dismiss()
                    scope.launch {
                        val res = RnaAdbEngine.forceStopPackage(item.packageName)
                        Toast.makeText(
                            activity,
                            if (res.success) "Force stopped ${item.title}" else res.error.ifBlank { "Force stop failed" },
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                })
            }
            actions.add(Triple("Uninstall App", R.drawable.ic_ultra_back) {
                dlg.dismiss()
                runCatching {
                    activity.startActivity(
                        Intent(Intent.ACTION_DELETE, Uri.parse("package:${item.packageName}"))
                    )
                }
            })
        }

        var firstBtn: View? = null
        actions.forEach { (label, iconRes, action) ->
            val danger = label.startsWith("Uninstall")
            val row = makeModalRow(activity, label, iconRes = iconRes, danger = danger) { action() }
            if (firstBtn == null) firstBtn = row
            panel.addView(row)
        }
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
        firstBtn?.post { firstBtn?.requestFocus() }
    }

    fun showDetailsDialog(activity: Activity, item: UltraAppItem) {
        val (dlg, panel) = createStyledModal(activity, 460)
        panel.addView(buildAppHeader(activity, item))

        val pm = activity.packageManager
        val pkgInfo = if (!item.isRnaApp && item.virtualAction == UltraVirtualAction.NONE) {
            runCatching { pm.getPackageInfo(item.packageName, 0) }.getOrNull()
        } else null
        val versionStr = pkgInfo?.versionName ?: if (item.isRnaApp) "Web App" else "Built-in"
        val lastUsedStr = if (item.lastUsedMs > 0L) {
            SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault()).format(Date(item.lastUsedMs))
        } else "Never"

        listOf(
            "Package" to item.packageName,
            "Version" to versionStr,
            "Pinned" to if (item.isFavorite) "Yes" else "No",
            "Last Opened" to lastUsedStr
        ).forEach { (k, v) ->
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(activity.dpPx(4), activity.dpPx(6), activity.dpPx(4), activity.dpPx(6))
            }
            line.addView(TextView(activity).apply {
                text = k
                setTextColor(activity.ultraColor(R.color.ultra_outline))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(activity.dpPx(120), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            line.addView(TextView(activity).apply {
                text = v
                setTextColor(activity.ultraColor(R.color.ultra_on_surface))
                textSize = 13f
                tag = "font_mono"
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            panel.addView(line)
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, activity.dpPx(16), 0, 0)
        }
        if (!item.isRnaApp && item.virtualAction == UltraVirtualAction.NONE) {
            val uninstallBtn = makeModalPill(activity, "Uninstall", danger = true) {
                dlg.dismiss()
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${item.packageName}")))
                }
            }
            (uninstallBtn.layoutParams as LinearLayout.LayoutParams).marginEnd = activity.dpPx(10)
            btnRow.addView(uninstallBtn)
        }
        val closeBtn = makeModalPill(activity, "Close") { dlg.dismiss() }
        btnRow.addView(closeBtn)
        panel.addView(btnRow)

        UltraFontApplier.applyRecursively(panel)
        dlg.show()
        closeBtn.post { closeBtn.requestFocus() }
    }

    fun showCustomizeDialog(
        activity: Activity,
        item: UltraAppItem,
        existing: TvAppCustomEntity?,
        onSave: (TvAppCustomEntity, Boolean) -> Unit
    ) {
        val (dlg, panel) = createStyledModal(activity, 500)
        panel.addView(modalTitle(activity, "Customize App"))

        // Live preview tile + title input
        var selectedAccentHex = existing?.customColorHex?.takeIf { it.isNotBlank() } ?: TILE_ACCENT_SWATCHES.first()
        val previewTile = UltraShapedAppIconView(activity).apply {
            setShape(TvAppIconShape.SQUIRCLE)
            setTileFillColor(runCatching { Color.parseColor(selectedAccentHex) }.getOrDefault(resolveAccentForShape(activity, item.packageName)))
            layoutParams = LinearLayout.LayoutParams(activity.dpPx(58), activity.dpPx(58)).apply {
                marginEnd = activity.dpPx(14)
            }
        }
        val previewImg = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        previewTile.addView(previewImg)
        if (item.virtualAction == UltraVirtualAction.NONE) {
            UltraIconLoader.loadInto(activity, previewImg, item.packageName, activity.dpPx(58), activity.dpPx(58), preferBanner = false)
        }

        val nameInput = EditText(activity).apply {
            setText(existing?.customTitle ?: item.title)
            hint = item.title
            setHintTextColor(activity.ultraColor(R.color.ultra_outline))
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 14f
            isSingleLine = true
            setBackgroundResource(R.drawable.ultra_card_selector)
            setPadding(activity.dpPx(14), activity.dpPx(12), activity.dpPx(14), activity.dpPx(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpPx(14) }
        }
        topRow.addView(previewTile)
        topRow.addView(nameInput)
        panel.addView(topRow)

        // Tile accent color swatches
        val swatchRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpPx(14) }
        }
        val swatchViews = mutableListOf<Pair<String, View>>()
        fun refreshSwatches() {
            swatchViews.forEach { (hex, v) ->
                val sel = hex.equals(selectedAccentHex, ignoreCase = true)
                val dp = activity.resources.displayMetrics.density
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(runCatching { Color.parseColor(hex) }.getOrDefault(Color.DKGRAY))
                    setStroke(
                        ((if (sel || v.isFocused) 3f else 1f) * dp).toInt(),
                        if (sel || v.isFocused) Color.WHITE else Color.argb(60, 255, 255, 255)
                    )
                }
            }
        }
        TILE_ACCENT_SWATCHES.forEach { hex ->
            val sw = View(activity).apply {
                isFocusable = true
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(activity.dpPx(34), activity.dpPx(34)).apply {
                    marginEnd = activity.dpPx(8)
                }
                setOnFocusChangeListener { v, f ->
                    refreshSwatches()
                    UltraMotionEngine.animateFocusScale(v, f, 1.15f)
                }
                setOnClickListener {
                    selectedAccentHex = hex
                    previewTile.setTileFillColor(runCatching { Color.parseColor(hex) }.getOrDefault(Color.DKGRAY))
                    refreshSwatches()
                }
            }
            swatchViews.add(hex to sw)
            swatchRow.addView(sw)
        }
        refreshSwatches()
        panel.addView(swatchRow)

        var fav = existing?.isFavorite ?: item.isFavorite
        var hidden = item.isHidden

        lateinit var favRow: View
        lateinit var hideRow: View
        favRow = makeModalRow(activity, "Favorite on Home: ${if (fav) "ON" else "OFF"}", iconRes = R.drawable.ic_ultra_home) {
            fav = !fav
            (favRow.tag as? TextView)?.text = "Favorite on Home: ${if (fav) "ON" else "OFF"}"
        }
        hideRow = makeModalRow(activity, "Hidden: ${if (hidden) "ON" else "OFF"}", iconRes = R.drawable.ic_ultra_settings) {
            hidden = !hidden
            (hideRow.tag as? TextView)?.text = "Hidden: ${if (hidden) "ON" else "OFF"}"
        }
        panel.addView(favRow)
        panel.addView(hideRow)

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, activity.dpPx(16), 0, 0)
        }
        val cancelBtn = makeModalPill(activity, "Cancel") { dlg.dismiss() }
        (cancelBtn.layoutParams as LinearLayout.LayoutParams).marginEnd = activity.dpPx(10)
        val saveBtn = makeModalPill(activity, "Save") {
            val newTitle = nameInput.text?.toString()?.trim()?.takeIf { it.isNotBlank() && it != item.title }
            val updated = (existing ?: TvAppCustomEntity(packageName = item.packageName)).copy(
                customTitle = newTitle,
                isFavorite = fav,
                customColorHex = selectedAccentHex
            )
            onSave(updated, hidden)
            dlg.dismiss()
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn)
        panel.addView(btnRow)

        UltraFontApplier.applyRecursively(panel)
        dlg.show()
        saveBtn.post { saveBtn.requestFocus() }
    }

    fun showAddAppsToHomeDialog(
        activity: Activity,
        allApps: List<UltraAppItem>,
        onToggleFavorite: (UltraAppItem) -> Unit
    ) {
        val (dlg, panel) = createStyledModal(activity, 560, 480)
        panel.addView(modalTitle(activity, "Add Apps to Home"))

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val localState = allApps.associate { it.packageName to it.isFavorite }.toMutableMap()

        var firstRow: View? = null
        allApps.filter { it.virtualAction == UltraVirtualAction.NONE }.forEach { item ->
            var pinned = localState[item.packageName] == true
            lateinit var row: View
            row = makeModalRow(activity, "${if (pinned) "✓  " else "+  "}${item.title}", iconRes = R.drawable.ic_ultra_apps) {
                pinned = !pinned
                localState[item.packageName] = pinned
                (row.tag as? TextView)?.text = "${if (pinned) "✓  " else "+  "}${item.title}"
                onToggleFavorite(item)
            }
            if (firstRow == null) firstRow = row
            list.addView(row)
        }
        scroll.addView(list)
        panel.addView(scroll)

        val closeBtn = makeModalPill(activity, "Done") { dlg.dismiss() }
        panel.addView(
            closeBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, activity.dpPx(42)).apply {
                gravity = Gravity.END
                topMargin = activity.dpPx(12)
            }
        )
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
        firstRow?.post { firstRow?.requestFocus() }
    }

    private fun modalTitle(ctx: Context, title: String) = TextView(ctx).apply {
        text = title
        setTextColor(ctx.ultraColor(R.color.ultra_on_surface))
        textSize = 19f
        tag = "font_display"
        typeface = UltraFontApplier.displayTypeface(ctx, bold = true)
        setPadding(ctx.dpPx(4), 0, 0, ctx.dpPx(12))
    }

    private fun makeModalRow(
        ctx: Context,
        label: String,
        @DrawableRes iconRes: Int = 0,
        danger: Boolean = false,
        onClick: () -> Unit
    ): LinearLayout {
        val defaultFg = if (danger) ctx.ultraColor(R.color.ultra_coral) else ctx.ultraColor(R.color.ultra_on_surface)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.ultra_card_selector)
            setPadding(ctx.dpPx(14), ctx.dpPx(11), ctx.dpPx(14), ctx.dpPx(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = ctx.dpPx(7) }
        }
        val icon = if (iconRes != 0) {
            ImageView(ctx).apply {
                setImageResource(iconRes)
                setColorFilter(defaultFg, PorterDuff.Mode.SRC_IN)
                layoutParams = LinearLayout.LayoutParams(ctx.dpPx(18), ctx.dpPx(18)).apply {
                    marginEnd = ctx.dpPx(12)
                }
            }.also { row.addView(it) }
        } else null
        val tv = TextView(ctx).apply {
            text = label
            setTextColor(defaultFg)
            textSize = 13.5f
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(ctx, bold = false)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(tv)
        row.tag = tv
        row.setOnFocusChangeListener { v, f ->
            val fg = if (f) ctx.ultraColor(R.color.ultra_on_focus_white) else defaultFg
            tv.setTextColor(fg)
            icon?.setColorFilter(fg, PorterDuff.Mode.SRC_IN)
            UltraMotionEngine.animateFocusScale(v, f, 1.03f)
        }
        row.setOnClickListener { onClick() }
        return row
    }

    private fun makeModalPill(ctx: Context, label: String, danger: Boolean = false, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            val defaultColor = if (danger) ctx.ultraColor(R.color.ultra_coral) else ctx.ultraColor(R.color.ultra_on_surface)
            setTextColor(defaultColor)
            textSize = 13f
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(ctx, bold = true)
            setBackgroundResource(R.drawable.ultra_pill_selector)
            setPadding(ctx.dpPx(20), ctx.dpPx(10), ctx.dpPx(20), ctx.dpPx(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ctx.dpPx(42)
            )
            setOnFocusChangeListener { v, f ->
                (v as TextView).setTextColor(if (f) v.ultraColor(R.color.ultra_on_focus_white) else defaultColor)
                UltraMotionEngine.animateFocusScale(v, f, 1.06f)
            }
            setOnClickListener { onClick() }
        }
}
