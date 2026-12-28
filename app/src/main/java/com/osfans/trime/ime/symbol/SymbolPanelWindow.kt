/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.symbol

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.data.SymbolHistory
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.data.theme.model.LiquidKeyboard
import com.osfans.trime.ime.core.AutoScaleTextView
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.ime.keyboard.KeyboardWindow
import com.osfans.trime.ime.window.BoardWindow
import com.osfans.trime.ime.window.BoardWindowManager
import com.osfans.trime.ime.window.ResidentWindow
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent

/**
 * 独立符号面板（像素级对齐版）：
 * - 左侧竖向分类栏（宽度 68dp）与左下「返回」按钮严格同宽对齐
 * - 右侧符号网格使用统一间距 ItemDecoration（外边缘零冗余留白，常规 4 列 / 网址邮箱 2 列，零空洞），
 *   底部 4 枚功能键（锁定 | 上翻 | 下翻 | 退格）与上方 4 列符号严格垂直对齐
 */
class SymbolPanelWindow(di: DI) :
    BoardWindow.NoBarBoardWindow(di),
    ResidentWindow {

    companion object : ResidentWindow.Key {
        private const val HISTORY_FILE = "symbol_only_history"
        private const val DEFAULT_COLUMNS = 4
        private const val WIDE_COLUMNS = 2
        private val WIDE_CATEGORY_IDS = setOf("sym_net", "sym_mail")
    }

    override val key: ResidentWindow.Key
        get() = SymbolPanelWindow

    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val windowManager: BoardWindowManager by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    private val history = SymbolHistory(120, HISTORY_FILE)
    private var isLocked = false
    private var selectedTabIndex = 1 // 默认进「中文」
    private var activeColumns = DEFAULT_COLUMNS

    private data class SymbolCategory(
        val id: String,
        val label: String,
        val isHistory: Boolean = false,
        val items: List<String> = emptyList(),
    )

    private var categories: List<SymbolCategory> = emptyList()
    private var currentItems: List<String> = emptyList()

    private lateinit var rootLayout: LinearLayout
    private lateinit var tabRail: RecyclerView
    private lateinit var gridView: RecyclerView
    private lateinit var gridLayoutManager: GridLayoutManager
    private lateinit var spacingDecoration: GridSpacingDecoration
    private lateinit var lockIcon: ImageView
    private lateinit var lockBtn: GestureFrame
    private lateinit var returnBtn: GestureFrame
    private lateinit var upBtn: GestureFrame
    private lateinit var downBtn: GestureFrame
    private lateinit var bsBtn: GestureFrame

    private val tabAdapter = TabRailAdapter()
    private val gridAdapter = SymbolGridAdapter()

    private class GridSpacingDecoration(
        var spanCount: Int,
        private val spacing: Int,
    ) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(
            outRect: Rect,
            view: View,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) {
            val pos = parent.getChildAdapterPosition(view)
            if (pos == RecyclerView.NO_POSITION || spanCount <= 0) return
            val col = pos % spanCount
            outRect.left = col * spacing / spanCount
            outRect.right = spacing - (col + 1) * spacing / spanCount
            outRect.top = if (pos >= spanCount) spacing else 0
            outRect.bottom = 0
        }
    }

    private fun buildCategories(): List<SymbolCategory> {
        val list = mutableListOf<SymbolCategory>()
        list += SymbolCategory(id = "sym_history", label = "常用", isHistory = true)
        scope.theme.liquidKeyboard.keyboards
            .filter { it.id.startsWith("sym_") }
            .forEach { kb ->
                list += SymbolCategory(
                    id = kb.id,
                    label = kb.name,
                    items = kb.keys.map(LiquidKeyboard.KeyItem::text),
                )
            }
        return list
    }

    private fun roundedRipple(fillColor: Int, rippleColor: Int, radiusPx: Float): RippleDrawable {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), bg, mask)
    }

    override fun onCreateView(): View {
        categories = buildCategories()
        val pad = context.dp(6)
        val gap = context.dp(5)
        val railWidth = context.dp(68)

        gridLayoutManager = GridLayoutManager(context, DEFAULT_COLUMNS)
        spacingDecoration = GridSpacingDecoration(DEFAULT_COLUMNS, gap)

        tabRail = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = tabAdapter
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            val railPad = context.dp(4)
            setPadding(railPad, railPad, railPad, railPad)
        }

        gridView = RecyclerView(context).apply {
            layoutManager = gridLayoutManager
            adapter = gridAdapter
            addItemDecoration(spacingDecoration)
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, 0)
        }

        val middleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            add(
                tabRail,
                LinearLayout.LayoutParams(railWidth, matchParent).apply {
                    rightMargin = gap
                },
            )
            add(
                gridView,
                LinearLayout.LayoutParams(0, matchParent, 1f),
            )
        }

        val bottomBar = createBottomBar(railWidth, gap)

        rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(scope.colors.keyboardBackColor)
            add(middleRow, LinearLayout.LayoutParams(matchParent, 0, 1f))
            add(
                bottomBar,
                LinearLayout.LayoutParams(matchParent, context.dp(44)).apply {
                    topMargin = gap
                },
            )
        }

        selectTab(selectedTabIndex.coerceIn(0, (categories.size - 1).coerceAtLeast(0)))
        refreshColors()
        return rootLayout
    }

    private fun createBottomBar(railWidth: Int, gap: Int): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        returnBtn = GestureFrame(context).apply {
            add(
                TextView(context).apply {
                    text = "返回"
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTextColor(scope.colors.keyTextColor)
                    tag = "text"
                },
                lParams(matchParent, matchParent),
            )
            onClick = { windowManager.navigateBack() }
        }

        lockIcon = ImageView(context).apply {
            setImageResource(if (isLocked) R.drawable.ic_baseline_lock_24 else R.drawable.ic_baseline_lock_open_24)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        lockBtn = GestureFrame(context).apply {
            add(
                lockIcon,
                lParams(context.dp(20), context.dp(20)) {
                    gravity = Gravity.CENTER
                },
            )
            onClick = {
                isLocked = !isLocked
                updateLockAppearance()
            }
        }

        upBtn = makeIconButton(R.drawable.ic_baseline_expand_less_24) {
            if (gridView.canScrollVertically(-1)) {
                gridView.smoothScrollBy(0, -context.dp(130))
            } else if (categories.isNotEmpty()) {
                val prev = (selectedTabIndex - 1 + categories.size) % categories.size
                selectTab(prev)
            }
        }

        downBtn = makeIconButton(R.drawable.ic_baseline_expand_more_24) {
            if (gridView.canScrollVertically(1)) {
                gridView.smoothScrollBy(0, context.dp(130))
            } else if (categories.isNotEmpty()) {
                val next = (selectedTabIndex + 1) % categories.size
                selectTab(next)
            }
        }

        bsBtn = makeIconButton(R.drawable.ic_baseline_backspace_24) {
            service.markPanelBackspace()
            commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_DEL, 0)
        }.apply {
            isRepeatable = true
        }

        // 左侧「锁定」与左侧分类栏严格同宽，右侧 4 枚功能键（上翻 | 下翻 | 返回 | 退格）与上方 4 列符号严格对齐
        bar.add(
            lockBtn,
            LinearLayout.LayoutParams(railWidth, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = gap
            },
        )
        val rightActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(upBtn, downBtn, returnBtn, bsBtn).forEachIndexed { idx, btn ->
                add(
                    btn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (idx > 0) leftMargin = gap
                    },
                )
            }
        }
        bar.add(rightActions, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        return bar
    }

    private fun makeIconButton(iconRes: Int, action: () -> Unit): GestureFrame =
        GestureFrame(context).apply {
            add(
                ImageView(context).apply {
                    setImageResource(iconRes)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    tag = "icon"
                },
                lParams(context.dp(20), context.dp(20)) {
                    gravity = Gravity.CENTER
                },
            )
            onClick = action
        }

    private fun rippleTint(): Int {
        val c = scope.colors.keyTextColor
        return Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun updateLockAppearance() {
        if (!::lockIcon.isInitialized || !::lockBtn.isInitialized) return
        val radius = context.dp(6f)
        lockIcon.setImageResource(
            if (isLocked) R.drawable.ic_baseline_lock_24 else R.drawable.ic_baseline_lock_open_24,
        )
        lockIcon.setColorFilter(
            if (isLocked) scope.colors.hilitedCandidateTextColor else scope.colors.keyTextColor,
        )
        lockBtn.background = roundedRipple(
            if (isLocked) scope.colors.hilitedKeyBackColor else scope.colors.offKeyBackColor,
            rippleTint(),
            radius,
        )
    }

    private fun selectTab(index: Int) {
        if (categories.isEmpty()) return
        val safeIdx = index.coerceIn(0, categories.size - 1)
        selectedTabIndex = safeIdx
        val cat = categories[safeIdx]
        val cols = if (cat.id in WIDE_CATEGORY_IDS) WIDE_COLUMNS else DEFAULT_COLUMNS
        if (cols != activeColumns) {
            activeColumns = cols
            gridLayoutManager.spanCount = cols
            spacingDecoration.spanCount = cols
            gridView.invalidateItemDecorations()
        }
        currentItems = if (cat.isHistory) {
            history.load()
            history.toOrderedList()
        } else {
            cat.items
        }
        tabAdapter.notifyDataSetChanged()
        gridAdapter.notifyDataSetChanged()
        gridView.scrollToPosition(0)
        tabRail.post { tabRail.scrollToPosition(safeIdx) }
    }

    fun selectCategoryByQuery(query: String): Boolean {
        if (categories.isEmpty()) {
            categories = buildCategories()
        }
        val idx = when (query.lowercase()) {
            "sym", "symbol", "symbols", "符号" -> categories.indexOfFirst { !it.isHistory }.takeIf { it >= 0 } ?: 0
            "常用", "history" -> 0
            else -> categories.indexOfFirst { it.id == query || it.label == query }
        }
        if (idx < 0) return false
        selectedTabIndex = idx
        if (::tabRail.isInitialized && ::gridView.isInitialized) {
            selectTab(idx)
        }
        return true
    }

    fun matchesQuery(query: String): Boolean {
        val q = query.lowercase()
        if (q in setOf("sym", "symbol", "symbols", "符号")) return true
        val list = if (categories.isNotEmpty()) categories else buildCategories()
        return list.any { !it.isHistory && (it.id.lowercase() == q || it.label == query) }
    }

    override fun onAttached() {
        val newCats = buildCategories()
        if (newCats.size != categories.size || newCats.map { it.id } != categories.map { it.id }) {
            categories = newCats
        }
        selectTab(selectedTabIndex.coerceIn(0, (categories.size - 1).coerceAtLeast(0)))
    }

    override fun onDetached() {}

    override fun refreshColors() {
        if (!::rootLayout.isInitialized) return
        rootLayout.setBackgroundColor(scope.colors.keyboardBackColor)
        val radius = context.dp(6f)
        tabRail.background = roundedRipple(scope.colors.offKeyBackColor, Color.TRANSPARENT, radius)
        val actionBg = scope.colors.offKeyBackColor
        val ripple = rippleTint()
        listOf(returnBtn, upBtn, downBtn, bsBtn).forEach { btn ->
            btn.background = roundedRipple(actionBg, ripple, radius)
            btn.findViewWithTag<TextView>("text")?.setTextColor(scope.colors.keyTextColor)
            btn.findViewWithTag<ImageView>("icon")?.setColorFilter(scope.colors.keyTextColor)
        }
        updateLockAppearance()
        tabAdapter.notifyDataSetChanged()
        gridAdapter.notifyDataSetChanged()
    }

    private inner class TabRailAdapter : RecyclerView.Adapter<TabRailAdapter.VH>() {
        inner class VH(
            val container: GestureFrame,
            val label: TextView,
            val indicator: View,
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val label = TextView(parent.context).apply {
                textSize = 14f
                gravity = Gravity.CENTER
                maxLines = 1
            }
            val indicator = View(parent.context)
            val container = GestureFrame(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(matchParent, context.dp(38)).apply {
                    bottomMargin = context.dp(3)
                }
                add(label, lParams(matchParent, matchParent))
                add(
                    indicator,
                    lParams(context.dp(24), context.dp(3)) {
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        bottomMargin = context.dp(3)
                    },
                )
            }
            return VH(container, label, indicator)
        }

        override fun getItemCount(): Int = categories.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val cat = categories[position]
            val active = position == selectedTabIndex
            val radius = context.dp(5f)
            holder.label.text = cat.label
            holder.label.setTextColor(
                if (active) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            holder.container.background = roundedRipple(
                if (active) scope.colors.hilitedKeyBackColor else Color.TRANSPARENT,
                rippleTint(),
                radius,
            )
            holder.indicator.visibility = if (active) View.VISIBLE else View.INVISIBLE
            holder.indicator.setBackgroundColor(scope.colors.labelColor)
            holder.container.onClick = { selectTab(position) }
        }
    }

    private inner class SymbolGridAdapter : RecyclerView.Adapter<SymbolGridAdapter.VH>() {
        inner class VH(
            val frame: GestureFrame,
            val text: AutoScaleTextView,
        ) : RecyclerView.ViewHolder(frame)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = AutoScaleTextView(parent.context).apply {
                isClickable = false
                isFocusable = false
                background = null
                gravity = Gravity.CENTER
                scaleMode = AutoScaleTextView.Mode.Proportional
                textSize = 18f
                setPadding(context.dp(6), context.dp(2), context.dp(6), context.dp(2))
            }
            val frame = GestureFrame(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(matchParent, context.dp(44))
                add(tv, lParams(matchParent, matchParent))
            }
            return VH(frame, tv)
        }

        override fun getItemCount(): Int = currentItems.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val sym = currentItems[position]
            val radius = context.dp(6f)
            holder.text.text = sym
            holder.text.textSize = when {
                sym.length >= 8 -> 13f
                sym.length >= 4 -> 14.5f
                sym.length >= 2 -> 16f
                else -> 19f
            }
            holder.text.setTextColor(scope.colors.keyTextColor)
            holder.frame.background = roundedRipple(
                scope.colors.keyBackColor,
                rippleTint(),
                radius,
            )
            holder.frame.onClick = {
                service.commitText(sym)
                if (categories.getOrNull(selectedTabIndex)?.isHistory != true) {
                    history.insert(sym)
                    history.save()
                }
                if (!isLocked) {
                    windowManager.attachWindow(KeyboardWindow, recordHistory = false)
                }
            }
        }
    }
}
