package com.frostysys.ui.tv.ultralite

import android.content.Context
import android.content.SharedPreferences
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.frostysys.R
import com.frostysys.ui.tv.KEY_CONTROL_APP_ICON_SHAPE
import com.frostysys.ui.tv.TvAppIconShape

/**
 * Pure Android View Apps Grid tab matching GoogleTvAppsTab:
 * - Filter chips (`All`, `Favorites`, `Web Apps`, `RNA Tools`, `Hidden`) with count badges
 * - M3 Tonal Spot active chip colors (`#FF303F9F` / `#FFDEE0FF`)
 * - Sort toggle (`A–Z`, `Recent`, `Installed`)
 * - `+ Create RNA App` & `Search Apps` header actions
 */
class UltraAppsController(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val onLaunchApp: (UltraAppItem) -> Unit,
    private val onAppLongClick: (UltraAppItem, View) -> Unit,
    private val onCreateRnaApp: () -> Unit = {},
    private val onSearchApps: () -> Unit = {}
) {
    private enum class Filter(val label: String) {
        ALL("All"),
        FAVORITES("Favorites"),
        RNA_WEB("Web Apps"),
        TOOLS("RNA Tools"),
        HIDDEN("Hidden")
    }

    private enum class SortMode(val label: String) {
        ALPHA("A–Z"),
        RECENT("Recent"),
        ORDER("Custom")
    }

    private var activeFilter = Filter.ALL
    private var sortMode = SortMode.ORDER
    private var allItems: List<UltraAppItem> = emptyList()
    private var rootLayout: LinearLayout? = null
    private var gridRv: RecyclerView? = null
    private var filterChips = mutableMapOf<Filter, TextView>()
    private var sortBtn: TextView? = null
    private var adapter: UltraAppAdapter? = null

    fun getFirstFocusable(): View? = gridRv

    private fun virtualTools(): List<UltraAppItem> = listOf(
        UltraAppItem("v:ai", "virtual.rna.ai", "RNA AI", false, virtualAction = UltraVirtualAction.RNA_AI),
        UltraAppItem("v:fx", "virtual.rna.files", "File Explorer", false, virtualAction = UltraVirtualAction.FILE_EXPLORER),
        UltraAppItem("v:st", "virtual.rna.screentime", "Screen Time", false, virtualAction = UltraVirtualAction.SCREEN_TIME),
        UltraAppItem("v:adb", "virtual.rna.adb", "ADB Tools", false, virtualAction = UltraVirtualAction.ADB_TOOLS),
        UltraAppItem("v:help", "virtual.rna.help", "Help Docs", false, virtualAction = UltraVirtualAction.HELP_DOCS)
    )

    fun buildView(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(context.dpPx(28), context.dpPx(8), context.dpPx(28), context.dpPx(20))
        }
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, context.dpPx(12))
        }
        filterChips.clear()
        Filter.entries.forEach { f ->
            val chip = TextView(context).apply {
                text = f.label
                textSize = 12f
                isFocusable = true
                isClickable = true
                isSelected = (f == activeFilter)
                gravity = Gravity.CENTER
                tag = "font_display"
                typeface = UltraFontApplier.displayTypeface(context, bold = true)
                setPadding(context.dpPx(14), context.dpPx(8), context.dpPx(14), context.dpPx(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    context.dpPx(38)
                ).apply { marginEnd = context.dpPx(8) }
                setOnFocusChangeListener { v, hasFocus ->
                    styleChip(v as TextView, activeFilter == f, hasFocus)
                    UltraMotionEngine.animateFocusScale(v, hasFocus, 1.05f)
                }
                setOnClickListener {
                    activeFilter = f
                    updateChipStates()
                    applyFilter()
                }
            }
            styleChip(chip, f == activeFilter, false)
            filterChips[f] = chip
            headerRow.addView(chip)
        }

        headerRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        val sBtn = makeActionPill("Sort: ${sortMode.label}") {
            val nextIdx = (sortMode.ordinal + 1) % SortMode.entries.size
            sortMode = SortMode.entries[nextIdx]
            sortBtn?.text = "Sort: ${sortMode.label}"
            applyFilter()
        }
        sortBtn = sBtn
        headerRow.addView(sBtn)

        val searchBtn = makeActionPill("Search") { onSearchApps() }
        headerRow.addView(searchBtn)

        val createBtn = makeActionPill("+ Create App") { onCreateRnaApp() }
        headerRow.addView(createBtn)

        root.addView(headerRow)

        val shape = currentShape()
        val rv = RecyclerView(context).apply {
            setHasFixedSize(true)
            itemAnimator = null
            clipChildren = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setItemViewCacheSize(18)
            layoutManager = GridLayoutManager(context, computeSpan(shape))
            adapter = UltraAppAdapter(
                items = mutableListOf(),
                iconShape = shape,
                isDockMode = false,
                showLabels = true,
                onClick = onLaunchApp,
                onLongClick = onAppLongClick
            ).also { this@UltraAppsController.adapter = it }
        }
        gridRv = rv
        root.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        rootLayout = root
        updateChipStates()
        applyFilter()
        return root
    }

    fun updateData(items: List<UltraAppItem>) {
        allItems = items
        refreshShapeAndData()
    }

    fun refreshShapeAndData() {
        val shape = currentShape()
        (gridRv?.layoutManager as? GridLayoutManager)?.spanCount = computeSpan(shape)
        updateChipStates()
        applyFilter()
    }

    private fun currentShape(): TvAppIconShape =
        TvAppIconShape.fromId(prefs.getString(KEY_CONTROL_APP_ICON_SHAPE, TvAppIconShape.CIRCLE.id))

    private fun computeSpan(shape: TvAppIconShape): Int {
        val widthDp = context.resources.displayMetrics.widthPixels / context.resources.displayMetrics.density
        val usableDp = (widthDp - 56f).coerceAtLeast(360f)
        val cellDp = if (shape.isWideBanner) 182f else 118f
        return (usableDp / cellDp).toInt().coerceIn(3, 9)
    }

    private fun countFor(f: Filter): Int = when (f) {
        Filter.ALL -> virtualTools().size + allItems.count { !it.isHidden }
        Filter.FAVORITES -> allItems.count { it.isFavorite && !it.isHidden }
        Filter.RNA_WEB -> allItems.count { it.isRnaApp && !it.isHidden }
        Filter.TOOLS -> virtualTools().size
        Filter.HIDDEN -> allItems.count { it.isHidden }
    }

    private fun styleChip(chip: TextView, selected: Boolean, focused: Boolean) {
        val dp = context.resources.displayMetrics.density
        chip.background = GradientDrawable().apply {
            cornerRadius = 999f * dp
            when {
                focused -> {
                    setColor(context.ultraColor(R.color.ultra_white))
                    setStroke((2f * dp).toInt(), context.ultraColor(R.color.ultra_white))
                }
                selected -> {
                    setColor(context.ultraColor(R.color.ultra_primary_container))
                    setStroke((1f * dp).toInt(), context.ultraColor(R.color.ultra_primary))
                }
                else -> {
                    setColor(context.ultraColor(R.color.ultra_card_surface))
                    setStroke((1f * dp).toInt(), context.ultraColor(R.color.ultra_outline_variant))
                }
            }
        }
        chip.setTextColor(
            when {
                focused -> context.ultraColor(R.color.ultra_on_focus_white)
                selected -> context.ultraColor(R.color.ultra_on_primary_container)
                else -> context.ultraColor(R.color.ultra_on_surface)
            }
        )
    }

    private fun makeActionPill(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        isFocusable = true
        isClickable = true
        gravity = Gravity.CENTER
        tag = "font_display"
        typeface = UltraFontApplier.displayTypeface(context, bold = true)
        setBackgroundResource(R.drawable.ultra_capsule_btn_selector)
        setTextColor(context.ultraColor(R.color.ultra_on_surface))
        setPadding(context.dpPx(14), context.dpPx(8), context.dpPx(14), context.dpPx(8))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            context.dpPx(38)
        ).apply { marginStart = context.dpPx(6) }
        setOnFocusChangeListener { v, f -> applyUltraCapsuleFocusStyle(v, f) }
        setOnClickListener { onClick() }
    }

    private fun updateChipStates() {
        filterChips.forEach { (f, chip) ->
            val sel = f == activeFilter
            chip.isSelected = sel
            chip.text = "${f.label} (${countFor(f)})"
            styleChip(chip, sel, chip.isFocused)
        }
    }

    private fun applyFilter() {
        val base = when (activeFilter) {
            Filter.ALL -> virtualTools() + allItems.filterNot { it.isHidden }
            Filter.FAVORITES -> allItems.filter { it.isFavorite && !it.isHidden }
            Filter.RNA_WEB -> allItems.filter { it.isRnaApp && !it.isHidden }
            Filter.TOOLS -> virtualTools()
            Filter.HIDDEN -> allItems.filter { it.isHidden }
        }
        val sorted = when (sortMode) {
            SortMode.ALPHA -> base.sortedBy { it.title.lowercase() }
            SortMode.RECENT -> base.sortedByDescending { it.lastUsedMs }
            SortMode.ORDER -> base
        }
        adapter?.submit(sorted, currentShape(), true)
    }
}
