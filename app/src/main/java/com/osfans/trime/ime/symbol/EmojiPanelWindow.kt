/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.symbol

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import org.json.JSONArray
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent

/**
 * 独立 Emoji + 颜文字面板：
 * - 顶栏（复用候选栏高度）：`Emoji | 颜文字` 主切换
 * - 常用 Emoji 快捷横栏（Emoji 模式下常驻顶部，实时记录最近使用）
 * - 中间自由上下滚动网格：内置 Unicode 16.0 全量 Emoji 并按本机 `Paint.hasGlyph()` 过滤零豆腐块；
 *   右上悬浮半透明 `⌫` 胶囊（可长按连删 + 原生防回弹）
 * - 底部操作与分类栏：`返回`（一键回全键盘）+ `★`（完整常用记录）+ 9 大分类横向胶囊 Tab
 */
class EmojiPanelWindow(di: DI) :
    BoardWindow.BarBoardWindow(di),
    ResidentWindow {

    companion object : ResidentWindow.Key {
        private const val HISTORY_FILE = "emoji_only_history"
        private const val EMOJI_COLUMNS = 8
        private const val KAO_COLUMNS = 4
        private const val RECENT_STRIP_MAX = 24

        private val DEFAULT_RECENT_EMOJIS = listOf(
            "😂", "😭", "🥰", "😊", "🤣", "👍", "🙏", "❤️",
            "🔥", "😅", "🤔", "😎", "🥺", "✨", "🎉", "👌",
        )

        private val LEGACY_QUERY_ALIAS = mapOf(
            "emoji_face" to "emoji_smileys",
            "黄脸" to "emoji_smileys",
            "emoji_hand" to "emoji_people",
            "手势" to "emoji_people",
            "emoji_animal" to "emoji_animals",
            "emoji_food" to "emoji_food",
            "emoji_obj" to "emoji_objects",
        )

        @Volatile
        private var cachedCatalog: List<CatalogCategory>? = null
    }

    private data class CatalogCategory(
        val id: String,
        val label: String,
        val items: List<String>,
    )

    override val showTitle = false

    override val key: ResidentWindow.Key
        get() = EmojiPanelWindow

    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val windowManager: BoardWindowManager by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    private val history = SymbolHistory(120, HISTORY_FILE)

    private enum class Mode { EMOJI, KAOMOJI }

    private data class SubCategory(
        val id: String,
        val label: String,
        val isHistory: Boolean = false,
        val items: List<String> = emptyList(),
    )

    private var mode: Mode = Mode.EMOJI
    private var emojiCategories: List<SubCategory> = emptyList()
    private var kaoCategories: List<SubCategory> = emptyList()
    private var selectedEmojiTab = 1 // 默认进「表情」
    private var selectedKaoTab = 0
    private var currentItems: List<String> = emptyList()
    private var recentStripItems: List<String> = emptyList()

    private lateinit var topBar: LinearLayout
    private lateinit var topEmojiText: TextView
    private lateinit var topEmojiIndicator: View
    private lateinit var topKaoText: TextView
    private lateinit var topKaoIndicator: View

    private lateinit var rootLayout: LinearLayout
    private lateinit var recentStripBar: LinearLayout
    private lateinit var recentLabel: TextView
    private lateinit var recentStripView: RecyclerView
    private lateinit var gridView: RecyclerView
    private lateinit var floatingBsBtn: GestureFrame
    private lateinit var floatingBsIcon: ImageView
    private lateinit var bottomBar: LinearLayout
    private lateinit var returnBtn: GestureFrame
    private lateinit var returnText: TextView
    private lateinit var starBtn: GestureFrame
    private lateinit var starIcon: ImageView
    private lateinit var subTabBar: RecyclerView

    private val recentStripAdapter = RecentStripAdapter()
    private val gridAdapter = EmojiGridAdapter()
    private val subTabAdapter = SubTabAdapter()

    private fun loadBuiltInCatalog(): List<CatalogCategory> {
        cachedCatalog?.let { return it }
        val loaded = runCatching {
            val raw = context.assets.open("emoji_catalog.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            val paint = Paint()
            val canCheckGlyph = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.getString("id")
                    val label = obj.getString("label")
                    val itemsArr = obj.getJSONArray("items")
                    val filtered = ArrayList<String>(itemsArr.length())
                    for (j in 0 until itemsArr.length()) {
                        val emoji = itemsArr.getString(j)
                        if (!canCheckGlyph || paint.hasGlyph(emoji)) {
                            filtered.add(emoji)
                        }
                    }
                    if (filtered.isNotEmpty()) {
                        add(CatalogCategory(id = id, label = label, items = filtered))
                    }
                }
            }
        }.getOrElse { emptyList() }
        if (loaded.isNotEmpty()) {
            cachedCatalog = loaded
        }
        return loaded
    }

    private fun buildCategories() {
        val keyboards = scope.theme.liquidKeyboard.keyboards
        val emojiList = mutableListOf<SubCategory>()
        emojiList += SubCategory(id = "emoji_history", label = "常用", isHistory = true)

        val builtIn = loadBuiltInCatalog()
        if (builtIn.isNotEmpty()) {
            builtIn.forEach { cat ->
                emojiList += SubCategory(cat.id, cat.label, items = cat.items)
            }
        } else {
            keyboards.filter { it.id.startsWith("emoji_") }.forEach { kb ->
                emojiList += SubCategory(kb.id, kb.name, items = kb.keys.map(LiquidKeyboard.KeyItem::text))
            }
        }
        emojiCategories = emojiList

        val kaoList = mutableListOf<SubCategory>()
        keyboards.filter { it.id == "yanwenzi" || it.id.startsWith("kao_") }.forEach { kb ->
            kaoList += SubCategory(kb.id, kb.name, items = kb.keys.map(LiquidKeyboard.KeyItem::text))
        }
        kaoCategories = kaoList
    }

    private fun refreshRecentStripItems() {
        history.load()
        val saved = history.toOrderedList()
        recentStripItems = if (saved.size >= 12) {
            saved.take(RECENT_STRIP_MAX)
        } else {
            val merged = LinkedHashSet<String>(RECENT_STRIP_MAX)
            merged.addAll(saved)
            merged.addAll(DEFAULT_RECENT_EMOJIS)
            merged.take(RECENT_STRIP_MAX)
        }
        if (::recentStripBar.isInitialized) {
            recentStripBar.visibility =
                if (mode == Mode.EMOJI && selectedEmojiTab != 0) View.VISIBLE else View.GONE
            recentStripAdapter.notifyDataSetChanged()
        }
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

    override fun onCreateBarView(): View {
        topEmojiText = TextView(context).apply {
            text = "Emoji"
            textSize = 15f
            gravity = Gravity.CENTER
        }
        topEmojiIndicator = View(context)
        val emojiTab = GestureFrame(context).apply {
            add(topEmojiText, lParams(matchParent, matchParent))
            add(
                topEmojiIndicator,
                lParams(context.dp(36), context.dp(3)) {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = context.dp(2)
                },
            )
            onClick = { switchMode(Mode.EMOJI) }
        }

        topKaoText = TextView(context).apply {
            text = "颜文字"
            textSize = 15f
            gravity = Gravity.CENTER
        }
        topKaoIndicator = View(context)
        val kaoTab = GestureFrame(context).apply {
            add(topKaoText, lParams(matchParent, matchParent))
            add(
                topKaoIndicator,
                lParams(context.dp(36), context.dp(3)) {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = context.dp(2)
                },
            )
            onClick = { switchMode(Mode.KAOMOJI) }
        }

        topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            add(emojiTab, LinearLayout.LayoutParams(0, matchParent, 1f))
            add(kaoTab, LinearLayout.LayoutParams(0, matchParent, 1f))
        }
        updateTopBarColors()
        return topBar
    }

    override fun onCreateView(): View {
        buildCategories()
        val gap = context.dp(4)

        recentLabel = TextView(context).apply {
            text = "常用"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(context.dp(8), 0, context.dp(6), 0)
        }
        recentStripView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = recentStripAdapter
            itemAnimator = null
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        recentStripBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(2), context.dp(2), context.dp(4), context.dp(2))
            add(recentLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, matchParent))
            add(recentStripView, LinearLayout.LayoutParams(0, matchParent, 1f))
        }

        val gridLayoutManager = GridLayoutManager(context, EMOJI_COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    if (mode == Mode.EMOJI) return 1
                    val item = currentItems.getOrNull(position) ?: return 1
                    val cpCount = item.codePointCount(0, item.length)
                    return when {
                        cpCount >= 9 -> 2
                        else -> 1
                    }.coerceAtMost(KAO_COLUMNS)
                }
            }
        }

        gridView = RecyclerView(context).apply {
            layoutManager = gridLayoutManager
            adapter = gridAdapter
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(gap, gap, gap, gap)
        }

        floatingBsIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_baseline_backspace_24)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        floatingBsBtn = GestureFrame(context).apply {
            isRepeatable = true
            elevation = context.dp(3f)
            add(
                floatingBsIcon,
                lParams(context.dp(19), context.dp(19)) {
                    gravity = Gravity.CENTER
                },
            )
            onClick = {
                service.markPanelBackspace()
                commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_DEL, 0)
            }
        }

        val gridContainer = FrameLayout(context).apply {
            add(gridView, lParams(matchParent, matchParent))
            add(
                floatingBsBtn,
                FrameLayout.LayoutParams(context.dp(46), context.dp(32)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = context.dp(6)
                    rightMargin = context.dp(6)
                },
            )
        }

        returnText = TextView(context).apply {
            text = "返回"
            textSize = 13.5f
            gravity = Gravity.CENTER
            maxLines = 1
        }
        returnBtn = GestureFrame(context).apply {
            add(returnText, lParams(matchParent, matchParent))
            onClick = { windowManager.attachWindow(KeyboardWindow) }
        }

        starIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_baseline_star_24)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        starBtn = GestureFrame(context).apply {
            add(
                starIcon,
                lParams(context.dp(19), context.dp(19)) {
                    gravity = Gravity.CENTER
                },
            )
            onClick = {
                mode = Mode.EMOJI
                selectedEmojiTab = 0
                applySelection()
            }
        }

        subTabBar = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = subTabAdapter
            itemAnimator = null
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }

        bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(6), context.dp(3), context.dp(6), context.dp(3))
            add(
                returnBtn,
                LinearLayout.LayoutParams(context.dp(50), matchParent).apply {
                    rightMargin = context.dp(4)
                },
            )
            add(
                starBtn,
                LinearLayout.LayoutParams(context.dp(38), matchParent).apply {
                    rightMargin = context.dp(4)
                },
            )
            add(subTabBar, LinearLayout.LayoutParams(0, matchParent, 1f))
        }

        rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(scope.colors.keyboardBackColor)
            add(recentStripBar, LinearLayout.LayoutParams(matchParent, context.dp(38)))
            add(gridContainer, LinearLayout.LayoutParams(matchParent, 0, 1f))
            add(bottomBar, LinearLayout.LayoutParams(matchParent, context.dp(40)))
        }

        applySelection()
        refreshColors()
        return rootLayout
    }

    private fun switchMode(newMode: Mode) {
        if (mode == newMode) return
        mode = newMode
        applySelection()
    }

    private fun nonStarCategories(): List<SubCategory> =
        if (mode == Mode.EMOJI) emojiCategories.filter { !it.isHistory } else kaoCategories

    private fun applySelection() {
        val lm = gridView.layoutManager as? GridLayoutManager
        lm?.spanCount = if (mode == Mode.EMOJI) EMOJI_COLUMNS else KAO_COLUMNS

        if (mode == Mode.EMOJI) {
            val safe = selectedEmojiTab.coerceIn(0, (emojiCategories.size - 1).coerceAtLeast(0))
            selectedEmojiTab = safe
            val cat = emojiCategories.getOrNull(safe)
            currentItems = when {
                cat == null -> emptyList()
                cat.isHistory -> {
                    history.load()
                    history.toOrderedList().ifEmpty { DEFAULT_RECENT_EMOJIS }
                }
                else -> cat.items
            }
        } else {
            val safe = selectedKaoTab.coerceIn(0, (kaoCategories.size - 1).coerceAtLeast(0))
            selectedKaoTab = safe
            currentItems = kaoCategories.getOrNull(safe)?.items ?: emptyList()
        }

        refreshRecentStripItems()
        updateTopBarColors()
        updateStarAppearance()
        subTabAdapter.notifyDataSetChanged()
        gridAdapter.notifyDataSetChanged()
        gridView.scrollToPosition(0)
    }

    fun selectCategoryByQuery(query: String): Boolean {
        if (emojiCategories.isEmpty() && kaoCategories.isEmpty()) {
            buildCategories()
        }
        val q = LEGACY_QUERY_ALIAS[query.lowercase()] ?: LEGACY_QUERY_ALIAS[query] ?: query.lowercase()
        when {
            q in setOf("emoji", "表情") -> {
                mode = Mode.EMOJI
                selectedEmojiTab = emojiCategories.indexOfFirst { !it.isHistory }.takeIf { it >= 0 } ?: 0
            }
            q in setOf("kaomoji", "yanwenzi", "颜文字", "颜文") -> {
                mode = Mode.KAOMOJI
                selectedKaoTab = 0
            }
            else -> {
                val eIdx = emojiCategories.indexOfFirst { it.id.lowercase() == q || it.label == query }
                if (eIdx >= 0) {
                    mode = Mode.EMOJI
                    selectedEmojiTab = eIdx
                } else {
                    val kIdx = kaoCategories.indexOfFirst { it.id.lowercase() == q || it.label == query }
                    if (kIdx >= 0) {
                        mode = Mode.KAOMOJI
                        selectedKaoTab = kIdx
                    } else {
                        return false
                    }
                }
            }
        }
        if (::gridView.isInitialized) {
            applySelection()
        }
        return true
    }

    fun matchesQuery(query: String): Boolean {
        val q = LEGACY_QUERY_ALIAS[query.lowercase()] ?: LEGACY_QUERY_ALIAS[query] ?: query.lowercase()
        if (q in setOf("emoji", "表情", "kaomoji", "yanwenzi", "颜文字", "颜文")) return true
        if (emojiCategories.isEmpty() && kaoCategories.isEmpty()) buildCategories()
        return emojiCategories.any { !it.isHistory && (it.id.lowercase() == q || it.label == query) } ||
            kaoCategories.any { it.id.lowercase() == q || it.label == query }
    }

    override fun onAttached() {
        buildCategories()
        applySelection()
    }

    override fun onDetached() {}

    private fun updateTopBarColors() {
        if (!::topBar.isInitialized) return
        val activeColor = scope.colors.hilitedCandidateTextColor
        val inactiveColor = scope.colors.offKeyTextColor
        topEmojiText.setTextColor(if (mode == Mode.EMOJI) activeColor else inactiveColor)
        topEmojiIndicator.visibility = if (mode == Mode.EMOJI) View.VISIBLE else View.INVISIBLE
        topEmojiIndicator.setBackgroundColor(scope.colors.labelColor)
        topKaoText.setTextColor(if (mode == Mode.KAOMOJI) activeColor else inactiveColor)
        topKaoIndicator.visibility = if (mode == Mode.KAOMOJI) View.VISIBLE else View.INVISIBLE
        topKaoIndicator.setBackgroundColor(scope.colors.labelColor)
    }

    private fun updateStarAppearance() {
        if (!::starBtn.isInitialized) return
        val active = mode == Mode.EMOJI && selectedEmojiTab == 0
        val radius = context.dp(10f)
        starIcon.setColorFilter(
            if (active) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
        )
        starBtn.background = roundedRipple(
            if (active) scope.colors.hilitedKeyBackColor else Color.TRANSPARENT,
            scope.colors.hilitedKeyBackColor,
            radius,
        )
    }

    override fun refreshColors() {
        if (!::rootLayout.isInitialized) return
        rootLayout.setBackgroundColor(scope.colors.keyboardBackColor)
        recentStripBar.setBackgroundColor(scope.colors.offKeyBackColor)
        recentLabel.setTextColor(scope.colors.offKeyTextColor)
        bottomBar.setBackgroundColor(scope.colors.offKeyBackColor)
        returnText.setTextColor(scope.colors.keyTextColor)
        returnBtn.background = roundedRipple(
            scope.colors.keyBackColor,
            scope.colors.hilitedKeyBackColor,
            context.dp(8f),
        )
        val bsBg = Color.argb(
            215,
            Color.red(scope.colors.keyBackColor),
            Color.green(scope.colors.keyBackColor),
            Color.blue(scope.colors.keyBackColor),
        )
        floatingBsBtn.background = roundedRipple(bsBg, scope.colors.hilitedKeyBackColor, context.dp(16f))
        floatingBsIcon.setColorFilter(scope.colors.keyTextColor)
        updateTopBarColors()
        updateStarAppearance()
        recentStripAdapter.notifyDataSetChanged()
        subTabAdapter.notifyDataSetChanged()
        gridAdapter.notifyDataSetChanged()
    }

    private inner class RecentStripAdapter : RecyclerView.Adapter<RecentStripAdapter.VH>() {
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
                textSize = 20f
                scaleMode = AutoScaleTextView.Mode.Proportional
            }
            val frame = GestureFrame(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(context.dp(36), matchParent)
                add(tv, lParams(matchParent, matchParent))
            }
            return VH(frame, tv)
        }

        override fun getItemCount(): Int = recentStripItems.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = recentStripItems[position]
            holder.text.text = item
            holder.text.setTextColor(scope.colors.keyTextColor)
            holder.frame.background = roundedRipple(
                Color.TRANSPARENT,
                scope.colors.hilitedKeyBackColor,
                context.dp(8f),
            )
            holder.frame.onClick = {
                service.commitText(item)
                history.insert(item)
                history.save()
                refreshRecentStripItems()
            }
        }
    }

    private inner class SubTabAdapter : RecyclerView.Adapter<SubTabAdapter.VH>() {
        inner class VH(
            val container: GestureFrame,
            val label: TextView,
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                textSize = 13.5f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(context.dp(10), 0, context.dp(10), 0)
            }
            val frame = GestureFrame(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    matchParent,
                ).apply {
                    rightMargin = context.dp(4)
                }
                add(tv, lParams(matchParent, matchParent))
            }
            return VH(frame, tv)
        }

        override fun getItemCount(): Int = nonStarCategories().size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val list = nonStarCategories()
            val cat = list[position]
            val active = if (mode == Mode.EMOJI) {
                emojiCategories.getOrNull(selectedEmojiTab)?.id == cat.id
            } else {
                selectedKaoTab == position
            }
            holder.label.text = cat.label
            holder.label.setTextColor(
                if (active) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            holder.container.background = roundedRipple(
                if (active) scope.colors.hilitedKeyBackColor else Color.TRANSPARENT,
                scope.colors.hilitedKeyBackColor,
                context.dp(10f),
            )
            holder.container.onClick = {
                if (mode == Mode.EMOJI) {
                    val fullIdx = emojiCategories.indexOfFirst { it.id == cat.id }
                    if (fullIdx >= 0) selectedEmojiTab = fullIdx
                } else {
                    selectedKaoTab = position
                }
                applySelection()
            }
        }
    }

    private inner class EmojiGridAdapter : RecyclerView.Adapter<EmojiGridAdapter.VH>() {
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
            }
            val frame = GestureFrame(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(matchParent, context.dp(42))
                add(tv, lParams(matchParent, matchParent))
            }
            return VH(frame, tv)
        }

        override fun getItemCount(): Int = currentItems.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = currentItems[position]
            val lp = holder.frame.layoutParams as ViewGroup.MarginLayoutParams
            if (mode == Mode.EMOJI) {
                lp.height = context.dp(40)
                lp.setMargins(0, 0, 0, 0)
                holder.text.textSize = 23f
                holder.text.setPadding(0, 0, 0, 0)
                holder.frame.background = roundedRipple(
                    Color.TRANSPARENT,
                    scope.colors.hilitedKeyBackColor,
                    context.dp(8f),
                )
            } else {
                val m = context.dp(2)
                lp.height = context.dp(44)
                lp.setMargins(m, m, m, m)
                holder.text.textSize = 14f
                holder.text.setPadding(context.dp(6), context.dp(2), context.dp(6), context.dp(2))
                holder.frame.background = roundedRipple(
                    scope.colors.keyBackColor,
                    scope.colors.hilitedKeyBackColor,
                    context.dp(6f),
                )
            }
            holder.frame.layoutParams = lp
            holder.text.text = item
            holder.text.setTextColor(scope.colors.keyTextColor)
            holder.frame.onClick = {
                service.commitText(item)
                val isHistory = mode == Mode.EMOJI && selectedEmojiTab == 0
                if (!isHistory) {
                    history.insert(item)
                    history.save()
                    if (mode == Mode.EMOJI) {
                        refreshRecentStripItems()
                    }
                }
            }
        }
    }
}
