/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.symbol

import android.content.res.ColorStateList
import android.graphics.Color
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
 * 独立符号面板（参考 demo.mp4 / ss_1.jpg）：
 * - 左侧竖向可滚动分类栏（常用 + 中文 / 英文 / 网络 / 邮箱 / 数学 / 序号 / 箭头 / 希腊 / 特殊）
 * - 右侧 4 列上下滚动符号网格（长项自适应跨 2~3 列，不截断）
 * - 底部 5 键固定操作栏：返回 | 锁定 | 上翻(∧) | 下翻(∨) | 退格(可连删、原生防回弹)
 */
class SymbolPanelWindow(di: DI) :
    BoardWindow.NoBarBoardWindow(di),
    ResidentWindow {

    companion object : ResidentWindow.Key {
        private const val HISTORY_FILE = "symbol_only_history"
        private const val GRID_COLUMNS = 4
    }

    override val key: ResidentWindow.Key
        get() = SymbolPanelWindow

    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val windowManager: BoardWindowManager by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    private val history = SymbolHistory(120, HISTORY_FILE)
    private var isLocked = false
    private var selectedTabIndex = 1 // 默认进「中文」而非空历史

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
    private lateinit var lockIcon: ImageView
    private lateinit var lockBtn: GestureFrame
    private lateinit var returnBtn: GestureFrame
    private lateinit var upBtn: GestureFrame
    private lateinit var downBtn: GestureFrame
    private lateinit var bsBtn: GestureFrame

    private val tabAdapter = TabRailAdapter()
    private val gridAdapter = SymbolGridAdapter()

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

    private fun itemSpanSize(text: String): Int = when {
        text.length >= 10 -> 2
        text.length >= 5 -> 2
        else -> 1
    }.coerceAtMost(GRID_COLUMNS)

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
        val gap = context.dp(4)
        val outerPad = context.dp(4)

        val gridLayoutManager = GridLayoutManager(context, GRID_COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    val item = currentItems.getOrNull(position) ?: return 1
                    return itemSpanSize(item)
                }
            }
        }

        tabRail = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = tabAdapter
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, gap / 2, 0, gap / 2)
        }

        gridView = RecyclerView(context).apply {
            layoutManager = gridLayoutManager
            adapter = gridAdapter
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(gap / 2, gap / 2, gap / 2, gap / 2)
        }

        val middleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            add(
                tabRail,
                LinearLayout.LayoutParams(context.dp(68), matchParent).apply {
                    rightMargin = gap
                },
            )
            add(
                gridView,
                LinearLayout.LayoutParams(0, matchParent, 1f),
            )
        }

        val bottomBar = createBottomBar(gap)

        rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(outerPad, outerPad, outerPad, outerPad)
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

    private fun createBottomBar(gap: Int): LinearLayout {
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
            onClick = { windowManager.attachWindow(KeyboardWindow) }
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

        listOf(returnBtn, lockBtn, upBtn, downBtn, bsBtn).forEachIndexed { idx, btn ->
            bar.add(
                btn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx > 0) leftMargin = gap
                },
            )
        }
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
            scope.colors.hilitedKeyBackColor,
            radius,
        )
    }

    private fun selectTab(index: Int) {
        if (categories.isEmpty()) return
        val safeIdx = index.coerceIn(0, categories.size - 1)
        selectedTabIndex = safeIdx
        val cat = categories[safeIdx]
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
        if (newCats.size != categories.size) {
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
        val ripple = scope.colors.hilitedKeyBackColor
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
                layoutParams = ViewGroup.MarginLayoutParams(matchParent, context.dp(40)).apply {
                    val m = context.dp(2)
                    setMargins(m, m, m, m)
                }
                add(label, lParams(matchParent, matchParent))
                add(
                    indicator,
                    lParams(context.dp(28), context.dp(3)) {
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        bottomMargin = context.dp(4)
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
                scope.colors.hilitedKeyBackColor,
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
                layoutParams = ViewGroup.MarginLayoutParams(matchParent, context.dp(44)).apply {
                    val m = context.dp(2)
                    setMargins(m, m, m, m)
                }
                add(tv, lParams(matchParent, matchParent))
            }
            return VH(frame, tv)
        }

        override fun getItemCount(): Int = currentItems.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val sym = currentItems[position]
            val radius = context.dp(5f)
            holder.text.text = sym
            holder.text.textSize = when {
                sym.length >= 6 -> 13f
                sym.length >= 3 -> 15f
                else -> 19f
            }
            holder.text.setTextColor(scope.colors.keyTextColor)
            holder.frame.background = roundedRipple(
                scope.colors.keyBackColor,
                scope.colors.hilitedKeyBackColor,
                radius,
            )
            holder.frame.onClick = {
                service.commitText(sym)
                if (categories.getOrNull(selectedTabIndex)?.isHistory != true) {
                    history.insert(sym)
                    history.save()
                }
                if (!isLocked) {
                    windowManager.attachWindow(KeyboardWindow)
                }
            }
        }
    }
}
