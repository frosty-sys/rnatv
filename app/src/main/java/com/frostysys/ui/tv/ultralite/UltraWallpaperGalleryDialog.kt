package com.frostysys.ui.tv.ultralite

import android.app.Activity
import android.app.Dialog
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.frostysys.R
import com.frostysys.ui.tv.KEY_ACTIVE_LIVE_WALLPAPER_URI
import com.frostysys.ui.tv.KEY_WALLPAPER_MODE_TYPE
import com.frostysys.ui.tv.RnaWallpaperRepository
import com.frostysys.ui.tv.ensureBundledLiveWallpapersExtracted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pure Kotlin + Android Views Wallpaper Gallery (ZERO Jetpack Compose):
 * - Tabs: Local, Online Gallery, Live Video
 * - 3-column 16:9 RecyclerView with async decoded thumbnails + LruCache<String, Bitmap>
 * - Online Gallery fetch/download via RnaWallpaperRepository
 * - Delete/Omit support for downloaded/custom entries
 * - Cancels all coroutine jobs & evicts bitmaps cleanly on dismiss
 */
class UltraWallpaperGalleryDialog(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val onApplied: () -> Unit
) {
    private enum class Tab(val label: String) {
        LOCAL("Local"),
        ONLINE("Online Gallery"),
        LIVE("Live Video")
    }

    private data class CardItem(
        val id: String,
        val title: String,
        val fileName: String,
        val uri: String,
        val isSelected: Boolean,
        val isDownloaded: Boolean,
        val isBundled: Boolean,
        val isLive: Boolean,
        val canDelete: Boolean
    )

    private val jobs = mutableListOf<Job>()
    private val thumbCache = object : LruCache<String, Bitmap>(12 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private var activeTab = Tab.LOCAL
    private lateinit var dlg: Dialog
    private lateinit var statusView: TextView
    private lateinit var gridRv: RecyclerView
    private val tabViews = mutableMapOf<Tab, TextView>()
    private lateinit var adapter: ThumbAdapter

    fun show() {
        dlg = Dialog(activity, R.style.UltraDialogTheme)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val dm = activity.resources.displayMetrics
        val panelW = (dm.widthPixels * 0.90f).toInt().coerceAtMost(activity.dpPx(1060))
        val panelH = (dm.heightPixels * 0.86f).toInt().coerceAtMost(activity.dpPx(640))

        val backdrop = FrameLayout(activity).apply {
            setBackgroundColor(activity.ultraColor(R.color.ultra_scrim_modal))
            setOnClickListener { dlg.dismiss() }
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(activity.ultraColor(R.color.ultra_dialog_surface), 28f, Color.argb(56, 255, 255, 255), 1.5f)
            setPadding(activity.dpPx(24), activity.dpPx(20), activity.dpPx(24), activity.dpPx(18))
            isClickable = true
        }

        // Header + Close
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, activity.dpPx(12))
        }
        header.addView(TextView(activity).apply {
            text = "Wallpapers"
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 22f
            tag = "font_display"
            typeface = UltraFontApplier.displayTypeface(activity, bold = true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val closeBtn = TextView(activity).apply {
            text = "Close"
            setTextColor(activity.ultraColor(R.color.ultra_on_surface))
            textSize = 13f
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.ultra_pill_selector)
            setPadding(activity.dpPx(18), dpPx(9), activity.dpPx(18), dpPx(9))
            setOnFocusChangeListener { v, f ->
                (v as TextView).setTextColor(if (f) activity.ultraColor(R.color.ultra_on_focus_white) else activity.ultraColor(R.color.ultra_on_surface))
                UltraMotionEngine.animateFocusScale(v, f, 1.04f)
            }
            setOnClickListener { dlg.dismiss() }
        }
        header.addView(closeBtn)
        panel.addView(header)

        // Tabs Row
        val tabsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, activity.dpPx(10))
        }
        Tab.entries.forEach { tab ->
            val tv = TextView(activity).apply {
                text = tab.label
                textSize = 13f
                isFocusable = true
                isClickable = true
                gravity = Gravity.CENTER
                tag = "font_display"
                typeface = UltraFontApplier.displayTypeface(activity, bold = true)
                setPadding(dpPx(18), dpPx(9), dpPx(18), dpPx(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dpPx(8) }
                setOnFocusChangeListener { _, _ -> updateTabStyles() }
                setOnClickListener {
                    activeTab = tab
                    updateTabStyles()
                    loadActiveTab()
                }
            }
            tabViews[tab] = tv
            tabsRow.addView(tv)
        }
        statusView = TextView(activity).apply {
            textColor(R.color.ultra_outline)
            textSize = 12f
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabsRow.addView(statusView)
        panel.addView(tabsRow)

        // 3-Column 16:9 Grid
        adapter = ThumbAdapter()
        gridRv = RecyclerView(activity).apply {
            layoutManager = GridLayoutManager(activity, 3)
            adapter = this@UltraWallpaperGalleryDialog.adapter
            clipToPadding = false
            setPadding(dpPx(2), dpPx(4), dpPx(2), dpPx(8))
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        panel.addView(gridRv)

        backdrop.addView(panel, FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER))
        dlg.setContentView(backdrop)
        dlg.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        dlg.setOnShowListener {
            UltraMotionEngine.animateModalPopIn(panel)
            tabViews[Tab.LOCAL]?.post { tabViews[Tab.LOCAL]?.requestFocus() }
        }
        dlg.setOnDismissListener {
            jobs.forEach { it.cancel() }
            jobs.clear()
            thumbCache.evictAll()
        }

        updateTabStyles()
        UltraFontApplier.applyRecursively(panel)
        dlg.show()
        loadActiveTab()
    }

    private fun updateTabStyles() {
        tabViews.forEach { (tab, tv) ->
            val selected = tab == activeTab
            val focused = tv.isFocused
            tv.background = when {
                focused -> roundRect(activity.ultraColor(R.color.ultra_focus_white), 999f)
                selected -> roundRect(activity.ultraColor(R.color.ultra_primary_container), 999f, activity.ultraColor(R.color.ultra_primary), 1f)
                else -> roundRect(activity.ultraColor(R.color.ultra_card_surface), 999f, Color.argb(40, 255, 255, 255), 1f)
            }
            tv.setTextColor(
                when {
                    focused -> activity.ultraColor(R.color.ultra_on_focus_white)
                    selected -> activity.ultraColor(R.color.ultra_on_primary_container)
                    else -> activity.ultraColor(R.color.ultra_on_surface)
                }
            )
        }
    }

    private fun loadActiveTab() {
        val activeUri = UltraLauncherPrefs.readWallpaperUri(prefs, RnaWallpaperRepository.DEFAULT_WALLPAPER_URI)
        val mode = prefs.getString(KEY_WALLPAPER_MODE_TYPE, "STATIC") ?: "STATIC"
        val activeLiveUri = prefs.getString(KEY_ACTIVE_LIVE_WALLPAPER_URI, "").orEmpty()

        when (activeTab) {
            Tab.LOCAL -> {
                val entries = RnaWallpaperRepository.wallpapers.value
                val items = entries.map { wp ->
                    CardItem(
                        id = "local:${wp.fileName}",
                        title = wp.fileName.substringBeforeLast('.').replace('_', ' '),
                        fileName = wp.fileName,
                        uri = wp.uri,
                        isSelected = mode == "STATIC" && wp.uri == activeUri,
                        isDownloaded = true,
                        isBundled = wp.isBundled,
                        isLive = false,
                        canDelete = !wp.isBundled || wp.isCustom
                    )
                }
                statusView.text = "${items.size} local"
                adapter.submit(items)
            }
            Tab.ONLINE -> {
                statusView.text = "Loading…"
                adapter.submit(emptyList())
                jobs += scope.launch {
                    val res = RnaWallpaperRepository.fetchRemoteGalleryItems(activity)
                    res.onSuccess { remote ->
                        val items = remote.map { r ->
                            val effectiveUri = r.localFileUri ?: r.remoteUrl
                            CardItem(
                                id = "online:${r.fileName}",
                                title = r.fileName.substringBeforeLast('.').replace('_', ' '),
                                fileName = r.fileName,
                                uri = effectiveUri,
                                isSelected = mode == "STATIC" && (effectiveUri == activeUri || (r.isBundled && activeUri.endsWith(r.fileName))),
                                isDownloaded = r.isInstalled,
                                isBundled = r.isBundled,
                                isLive = false,
                                canDelete = r.isInstalled && !r.isBundled
                            )
                        }
                        statusView.text = "${items.size} available"
                        adapter.submit(items)
                    }.onFailure {
                        statusView.text = "Offline"
                        Toast.makeText(activity, "Could not load online gallery", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Tab.LIVE -> {
                statusView.text = "Loading…"
                adapter.submit(emptyList())
                jobs += scope.launch {
                    val files = runCatching { ensureBundledLiveWallpapersExtracted(activity) }.getOrDefault(emptyList())
                    val items = files.map { f ->
                        val uri = Uri.fromFile(f).toString()
                        CardItem(
                            id = "live:${f.name}",
                            title = f.nameWithoutExtension.replace('_', ' '),
                            fileName = f.name,
                            uri = uri,
                            isSelected = mode == "LIVE" && activeLiveUri == uri,
                            isDownloaded = true,
                            isBundled = true,
                            isLive = true,
                            canDelete = false
                        )
                    }
                    statusView.text = "${items.size} live"
                    adapter.submit(items)
                }
            }
        }
    }

    private fun handleItemClick(item: CardItem) {
        if (item.isLive) {
            prefs.edit()
                .putString(KEY_WALLPAPER_MODE_TYPE, "LIVE")
                .putString(KEY_ACTIVE_LIVE_WALLPAPER_URI, item.uri)
                .apply()
            onApplied()
            dlg.dismiss()
            return
        }
        if (item.isDownloaded) {
            prefs.edit().putString(KEY_WALLPAPER_MODE_TYPE, "STATIC").apply()
            UltraLauncherPrefs.writeWallpaperUri(prefs, item.uri)
            onApplied()
            dlg.dismiss()
            return
        }
        statusView.text = "Downloading ${item.title}…"
        jobs += scope.launch {
            val ok = RnaWallpaperRepository.downloadSingleWallpaper(activity, item.fileName)
            if (ok) {
                Toast.makeText(activity, "Downloaded ${item.title}", Toast.LENGTH_SHORT).show()
                loadActiveTab()
            } else {
                statusView.text = "Download failed"
                Toast.makeText(activity, "Download failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleItemDelete(item: CardItem) {
        RnaWallpaperRepository.deleteAndOmitWallpaper(activity, item.fileName, item.uri)
        thumbCache.remove(item.uri)
        Toast.makeText(activity, "Removed ${item.title}", Toast.LENGTH_SHORT).show()
        loadActiveTab()
    }

    private fun dpPx(dp: Int): Int = activity.dpPx(dp)

    private fun TextView.textColor(colorRes: Int) {
        setTextColor(activity.ultraColor(colorRes))
    }

    private fun roundRect(
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeDp: Float = 0f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fillColor)
        cornerRadius = radiusDp * activity.resources.displayMetrics.density
        if (strokeDp > 0f && strokeColor != Color.TRANSPARENT) {
            setStroke((strokeDp * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1), strokeColor)
        }
    }

    private inner class ThumbAdapter : RecyclerView.Adapter<ThumbAdapter.VH>() {
        private var items: List<CardItem> = emptyList()

        fun submit(next: List<CardItem>) {
            items = next
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = FrameLayout(activity).apply {
                isFocusable = true
                isClickable = true
                clipChildren = true
                clipToPadding = true
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dpPx(148)
                ).apply {
                    setMargins(dpPx(6), dpPx(6), dpPx(6), dpPx(6))
                }
                background = roundRect(activity.ultraColor(R.color.ultra_card_surface), 16f, Color.argb(40, 255, 255, 255), 1f)
            }
            val img = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val scrim = View(activity).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, Color.argb(200, 10, 12, 20))
                )
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpPx(56), Gravity.BOTTOM)
            }
            val title = TextView(activity).apply {
                setTextColor(Color.WHITE)
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                typeface = UltraFontApplier.bodyTypeface(activity, bold = true)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                ).apply {
                    marginStart = dpPx(10)
                    marginEnd = dpPx(10)
                    bottomMargin = dpPx(8)
                }
            }
            val badge = TextView(activity).apply {
                textSize = 10.5f
                setTextColor(Color.WHITE)
                background = roundRect(Color.argb(190, 24, 28, 42), 999f)
                setPadding(dpPx(8), dpPx(3), dpPx(8), dpPx(3))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    topMargin = dpPx(8)
                    marginEnd = dpPx(8)
                }
            }
            val delHint = TextView(activity).apply {
                text = "✕"
                textSize = 11f
                setTextColor(activity.ultraColor(R.color.ultra_coral))
                gravity = Gravity.CENTER
                isFocusable = false
                background = roundRect(Color.argb(190, 24, 28, 42), 999f)
                layoutParams = FrameLayout.LayoutParams(dpPx(26), dpPx(26), Gravity.TOP or Gravity.START).apply {
                    topMargin = dpPx(8)
                    marginStart = dpPx(8)
                }
                visibility = View.GONE
            }
            card.addView(img)
            card.addView(scrim)
            card.addView(title)
            card.addView(badge)
            card.addView(delHint)
            return VH(card, img, title, badge, delHint)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.boundUri = item.uri
            holder.title.text = item.title
            holder.badge.text = when {
                item.isSelected -> "✓ Active"
                item.isLive -> "Live"
                !item.isDownloaded -> "Download"
                item.isBundled -> "Bundled"
                else -> "Local"
            }
            holder.badge.setTextColor(
                if (item.isSelected) activity.ultraColor(R.color.ultra_emerald)
                else Color.WHITE
            )
            holder.delHint.visibility = if (item.canDelete) View.VISIBLE else View.GONE
            holder.delHint.setOnClickListener { handleItemDelete(item) }

            holder.card.background = roundRect(
                activity.ultraColor(R.color.ultra_card_surface),
                16f,
                if (item.isSelected) activity.ultraColor(R.color.ultra_primary) else Color.argb(40, 255, 255, 255),
                if (item.isSelected) 2.5f else 1f
            )
            holder.card.setOnFocusChangeListener { v, f ->
                v.background = roundRect(
                    activity.ultraColor(R.color.ultra_card_surface),
                    16f,
                    when {
                        f -> Color.WHITE
                        item.isSelected -> activity.ultraColor(R.color.ultra_primary)
                        else -> Color.argb(40, 255, 255, 255)
                    },
                    if (f || item.isSelected) 3f else 1f
                )
                UltraMotionEngine.animateFocusScale(v, f, 1.04f)
            }
            holder.card.setOnClickListener { handleItemClick(item) }
            holder.card.setOnLongClickListener {
                if (item.canDelete) {
                    handleItemDelete(item)
                    true
                } else false
            }

            if (item.isLive) {
                holder.img.setImageDrawable(null)
                holder.img.setBackgroundColor(activity.ultraColor(R.color.ultra_surface_container_high))
                return
            }

            val cached = thumbCache.get(item.uri)
            if (cached != null) {
                holder.img.setImageBitmap(cached)
            } else {
                holder.img.setImageDrawable(null)
                holder.loadJob?.cancel()
                val targetUri = item.uri
                holder.loadJob = scope.launch {
                    val bmp = withContext(Dispatchers.IO) { decodeThumbnail(targetUri, 360, 202) }
                    if (bmp != null) {
                        thumbCache.put(targetUri, bmp)
                        if (holder.boundUri == targetUri) {
                            holder.img.setImageBitmap(bmp)
                        }
                    }
                }
                holder.loadJob?.let { jobs += it }
            }
        }

        override fun onViewRecycled(holder: VH) {
            holder.loadJob?.cancel()
            holder.loadJob = null
            holder.boundUri = ""
            super.onViewRecycled(holder)
        }

        inner class VH(
            val card: FrameLayout,
            val img: ImageView,
            val title: TextView,
            val badge: TextView,
            val delHint: TextView
        ) : RecyclerView.ViewHolder(card) {
            var boundUri: String = ""
            var loadJob: Job? = null
        }
    }

    private fun decodeThumbnail(uriStr: String, reqW: Int, reqH: Int): Bitmap? = runCatching {
        val bytes: ByteArray? = when {
            uriStr.startsWith("file:///android_asset/") -> {
                val assetPath = uriStr.removePrefix("file:///android_asset/")
                activity.assets.open(assetPath).use { it.readBytes() }
            }
            uriStr.startsWith("file://") -> {
                val f = File(Uri.parse(uriStr).path ?: return null)
                if (f.exists()) f.readBytes() else null
            }
            uriStr.startsWith("content://") -> {
                activity.contentResolver.openInputStream(Uri.parse(uriStr))?.use { it.readBytes() }
            }
            uriStr.startsWith("https://") || uriStr.startsWith("http://") -> {
                val conn = (URL(uriStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                }
                try {
                    if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() } else null
                } finally {
                    conn.disconnect()
                }
            }
            else -> null
        }
        if (bytes == null || bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > reqW * 2 && bounds.outHeight / sample > reqH * 2) {
            sample *= 2
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }.getOrNull()
}
