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
 * - 顶栏（复用候选栏高度）：`常用 | Emoji | 颜文字` 三同级主切换
 * - 中间自由上下滚动网格：内置 Unicode 16.0 全量 Emoji 并按本机 `Paint.hasGlyph()` 过滤零豆腐块；
 *   右上悬浮半透明 `⌫` 胶囊（可长按连删 + 原生防回弹）
 * - 底部操作与分类栏：`返回`（一键回全键盘）+ 9 大分类横向胶囊 Tab
 */
class EmojiPanelWindow(di: DI) :
    BoardWindow.BarBoardWindow(di),
    ResidentWindow {

    companion object : ResidentWindow.Key {
        private const val HISTORY_FILE = "emoji_only_history"
        private const val EMOJI_COLUMNS = 8
        private const val KAO_COLUMNS = 4
        private const val PLACEHOLDER = ""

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

    override val flushBottom = true

    override val key: ResidentWindow.Key
        get() = EmojiPanelWindow

    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val windowManager: BoardWindowManager by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    private val history = SymbolHistory(120, HISTORY_FILE)

    private enum class Mode { RECENT, EMOJI, KAOMOJI }

    private data class SubCategory(
        val id: String,
        val label: String,
        val items: List<String> = emptyList(),
    )

    private var mode: Mode = Mode.EMOJI
    private var emojiCategories: List<SubCategory> = emptyList()
    private var kaoCategories: List<SubCategory> = emptyList()
    private var selectedEmojiTab = 0 // 默认进「表情」
    private var selectedKaoTab = 0
    private var currentItems: List<String> = emptyList()

    private lateinit var topBar: LinearLayout
    private lateinit var topRecentText: TextView
    private lateinit var topRecentIndicator: View
    private lateinit var topEmojiText: TextView
    private lateinit var topEmojiIndicator: View
    private lateinit var topKaoText: TextView
    private lateinit var topKaoIndicator: View

    private lateinit var rootLayout: LinearLayout
    private lateinit var gridView: RecyclerView
    private lateinit var floatingBsBtn: GestureFrame
    private lateinit var floatingBsIcon: ImageView
    private lateinit var bottomBar: LinearLayout
    private lateinit var returnBtn: GestureFrame
    private lateinit var returnText: TextView
    private lateinit var subTabBar: RecyclerView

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

    private fun rippleTint(): Int {
        val c = scope.colors.keyTextColor
        return Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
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

    private fun createTopTab(
        title: String,
        targetMode: Mode,
        onInit: (TextView, View) -> Unit,
    ): GestureFrame {
        val tv = TextView(context).apply {
            text = title
            textSize = 15f
            gravity = Gravity.CENTER
        }
        val indicator = View(context)
        onInit(tv, indicator)
        return GestureFrame(context).apply {
            add(tv, lParams(matchParent, matchParent))
            add(
                indicator,
                lParams(context.dp(36), context.dp(3)) {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = context.dp(2)
                },
            )
            onClick = { switchMode(targetMode) }
        }
    }

    override fun onCreateBarView(): View {
        val recentTab = createTopTab("常用", Mode.RECENT) { tv, ind ->
            topRecentText = tv
            topRecentIndicator = ind
        }
        val emojiTab = createTopTab("Emoji", Mode.EMOJI) { tv, ind ->
            topEmojiText = tv
            topEmojiIndicator = ind
        }
        val kaoTab = createTopTab("颜文字", Mode.KAOMOJI) { tv, ind ->
            topKaoText = tv
            topKaoIndicator = ind
        }

        topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            add(recentTab, LinearLayout.LayoutParams(0, matchParent, 1f))
            add(emojiTab, LinearLayout.LayoutParams(0, matchParent, 1f))
            add(kaoTab, LinearLayout.LayoutParams(0, matchParent, 1f))
        }
        updateTopBarColors()
        return topBar
    }

    override fun onCreateView(): View {
        buildCategories()
        val gap = context.dp(4)

        val gridLayoutManager = GridLayoutManager(context, EMOJI_COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    if (mode == Mode.EMOJI) return 1
                    val item = currentItems.getOrNull(position) ?: return 1
                    val cpCount = item.codePointCount(0, item.length)
                    if (mode == Mode.RECENT) {
                        return when {
                            cpCount >= 6 -> 4
                            cpCount >= 3 && item.any { it.code < 0x2000 } -> 2
                            else -> 1
                        }.coerceAtMost(EMOJI_COLUMNS)
                    }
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
                FrameLayout.LayoutParams(context.dp(40), context.dp(32)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = context.dp(6)
                    rightMargin = context.dp(4)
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
            onClick = { windowManager.navigateBack() }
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
            setPadding(context.dp(6), context.dp(4), context.dp(6), context.dp(4))
            add(
                returnBtn,
                LinearLayout.LayoutParams(context.dp(52), matchParent).apply {
                    rightMargin = context.dp(6)
                },
            )
            add(subTabBar, LinearLayout.LayoutParams(0, matchParent, 1f))
        }

        rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(scope.colors.keyboardBackColor)
            add(gridContainer, LinearLayout.LayoutParams(matchParent, 0, 1f))
            add(bottomBar, LinearLayout.LayoutParams(matchParent, context.dp(38)))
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

    private fun subCategoriesForMode(): List<SubCategory> = when (mode) {
        Mode.RECENT -> emptyList()
        Mode.EMOJI -> emojiCategories
        Mode.KAOMOJI -> kaoCategories
    }

    private fun withTopRightPlaceholder(rawItems: List<String>, cols: Int): List<String> {
        if (rawItems.isEmpty() || cols <= 1) return rawItems
        val out = ArrayList<String>(rawItems.size + 1)
        var rowSpan = 0
        var inserted = false
        for (item in rawItems) {
            val span = if (mode == Mode.EMOJI) {
                1
            } else {
                val cpCount = item.codePointCount(0, item.length)
                if (mode == Mode.RECENT) {
                    when {
                        cpCount >= 6 -> 4
                        cpCount >= 3 && item.any { it.code < 0x2000 } -> 2
                        else -> 1
                    }.coerceAtMost(cols)
                } else {
                    (if (cpCount >= 9) 2 else 1).coerceAtMost(cols)
                }
            }
            if (!inserted && rowSpan + span >= cols) {
                // 在第一行最右上角留出 1 格空位给悬浮退格键，避免挡住表情
                out.add(PLACEHOLDER)
                inserted = true
            }
            out.add(item)
            if (!inserted) {
                rowSpan += span
            }
        }
        return out
    }

    private fun applySelection() {
        val lm = gridView.layoutManager as? GridLayoutManager
        val cols = if (mode == Mode.KAOMOJI) KAO_COLUMNS else EMOJI_COLUMNS
        lm?.spanCount = cols

        val rawItems = when (mode) {
            Mode.RECENT -> {
                history.load()
                history.toOrderedList().ifEmpty { DEFAULT_RECENT_EMOJIS }
            }
            Mode.EMOJI -> {
                val safe = selectedEmojiTab.coerceIn(0, (emojiCategories.size - 1).coerceAtLeast(0))
                selectedEmojiTab = safe
                emojiCategories.getOrNull(safe)?.items ?: emptyList()
            }
            Mode.KAOMOJI -> {
                val safe = selectedKaoTab.coerceIn(0, (kaoCategories.size - 1).coerceAtLeast(0))
                selectedKaoTab = safe
                kaoCategories.getOrNull(safe)?.items ?: emptyList()
            }
        }
        currentItems = withTopRightPlaceholder(rawItems, cols)

        updateTopBarColors()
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
            q in setOf("recent", "emoji_history", "常用") -> {
                mode = Mode.RECENT
            }
            q in setOf("emoji", "表情") -> {
                mode = Mode.EMOJI
                selectedEmojiTab = 0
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
        if (q in setOf("recent", "emoji_history", "emoji", "表情", "kaomoji", "yanwenzi", "颜文字", "颜文")) {
            return true
        }
        if (emojiCategories.isEmpty() && kaoCategories.isEmpty()) buildCategories()
        return emojiCategories.any { it.id.lowercase() == q || it.label == query } ||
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
        val indicatorColor = scope.colors.labelColor

        topRecentText.setTextColor(if (mode == Mode.RECENT) activeColor else inactiveColor)
        topRecentIndicator.visibility = if (mode == Mode.RECENT) View.VISIBLE else View.INVISIBLE
        topRecentIndicator.setBackgroundColor(indicatorColor)

        topEmojiText.setTextColor(if (mode == Mode.EMOJI) activeColor else inactiveColor)
        topEmojiIndicator.visibility = if (mode == Mode.EMOJI) View.VISIBLE else View.INVISIBLE
        topEmojiIndicator.setBackgroundColor(indicatorColor)

        topKaoText.setTextColor(if (mode == Mode.KAOMOJI) activeColor else inactiveColor)
        topKaoIndicator.visibility = if (mode == Mode.KAOMOJI) View.VISIBLE else View.INVISIBLE
        topKaoIndicator.setBackgroundColor(indicatorColor)
    }

    override fun refreshColors() {
        if (!::rootLayout.isInitialized) return
        rootLayout.setBackgroundColor(scope.colors.keyboardBackColor)
        bottomBar.setBackgroundColor(scope.colors.offKeyBackColor)
        returnText.setTextColor(scope.colors.keyTextColor)
        returnBtn.applyFastRippleSurface(
            scope.colors.keyBackColor,
            scope.colors.keyTextColor,
            context.dp(4f),
        )
        val bsBg = Color.argb(
            215,
            Color.red(scope.colors.keyBackColor),
            Color.green(scope.colors.keyBackColor),
            Color.blue(scope.colors.keyBackColor),
        )
        floatingBsBtn.applyFastRippleSurface(bsBg, scope.colors.keyTextColor, context.dp(16f))
        floatingBsIcon.setColorFilter(scope.colors.keyTextColor)
        updateTopBarColors()
        subTabAdapter.notifyDataSetChanged()
        gridAdapter.notifyDataSetChanged()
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

        override fun getItemCount(): Int = subCategoriesForMode().size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val list = subCategoriesForMode()
            val cat = list[position]
            val active = if (mode == Mode.EMOJI) {
                selectedEmojiTab == position
            } else {
                selectedKaoTab == position
            }
            holder.label.text = cat.label
            holder.label.setTextColor(
                if (active) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            holder.container.applyFastRippleSurface(
                if (active) scope.colors.hilitedKeyBackColor else Color.TRANSPARENT,
                scope.colors.keyTextColor,
                context.dp(4f),
            )
            holder.container.onClick = {
                if (mode == Mode.EMOJI) {
                    selectedEmojiTab = position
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
            if (item.isEmpty()) {
                lp.height = context.dp(40)
                lp.setMargins(0, 0, 0, 0)
                holder.frame.layoutParams = lp
                holder.text.text = ""
                holder.frame.background = null
                holder.frame.isEnabled = false
                holder.frame.onClick = null
                return
            }
            holder.frame.isEnabled = true
            val isKaoCard = mode == Mode.KAOMOJI ||
                (mode == Mode.RECENT && item.codePointCount(0, item.length) >= 3 && item.any { it.code < 0x2000 })
            if (!isKaoCard) {
                lp.height = context.dp(40)
                lp.setMargins(0, 0, 0, 0)
                holder.text.textSize = 23f
                holder.text.setPadding(0, 0, 0, 0)
                holder.frame.applyFastRippleSurface(
                    Color.TRANSPARENT,
                    scope.colors.keyTextColor,
                    context.dp(4f),
                )
            } else {
                val m = context.dp(2)
                lp.height = context.dp(44)
                lp.setMargins(m, m, m, m)
                holder.text.textSize = 14f
                holder.text.setPadding(context.dp(6), context.dp(2), context.dp(6), context.dp(2))
                holder.frame.applyFastRippleSurface(
                    scope.colors.keyBackColor,
                    scope.colors.keyTextColor,
                    context.dp(4f),
                )
            }
            holder.frame.layoutParams = lp
            holder.text.text = item
            holder.text.setTextColor(scope.colors.keyTextColor)
            holder.frame.onClick = {
                service.commitText(item)
                if (mode != Mode.RECENT) {
                    history.insert(item)
                    history.save()
                }
            }
        }
    }
}
