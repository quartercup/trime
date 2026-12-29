/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.R
import com.osfans.trime.data.db.ClipSortOrder
import com.osfans.trime.data.db.ClipboardHelper
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.InputTabLayout
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.FastRippleTextView
import com.osfans.trime.ime.keyboard.KeyboardWindow
import com.osfans.trime.ime.segments.SegmentsWindow
import com.osfans.trime.ime.window.BoardWindow
import com.osfans.trime.ime.window.BoardWindowManager
import com.osfans.trime.ui.main.ClipAutoTagRulesActivity
import com.osfans.trime.ui.main.ClipBatchPasteActivity
import com.osfans.trime.ui.main.ClipEditActivity
import com.osfans.trime.ui.main.ClipTagActivity
import com.osfans.trime.ui.main.ClipboardSearchState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.core.matchParent

class ClipboardWindow(
    di: DI,
    private val initialTab: Int = -1,
    private val focusBeanId: Int = -1,
) : BoardWindow.BarBoardWindow(di) {

    companion object {
        private const val STATE_PREFS = "clipboard_custom_state"
        private const val KEY_LAST_TAB = "last_tab"
        private const val KEY_SCROLL_POS_0 = "scroll_pos_0"
        private const val KEY_SCROLL_OFF_0 = "scroll_off_0"
        private const val KEY_SCROLL_POS_1 = "scroll_pos_1"
        private const val KEY_SCROLL_OFF_1 = "scroll_off_1"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_WINDOW_LOCKED = "window_locked"
        private const val KEY_SPAN_COUNT = "view_span_count"

        // 跨窗口/失焦持久化多选状态：除非用户主动点灭右侧多选按钮，否则失焦与切走后均保留选中项
        private var persistedBatchMode: Boolean = false
        private val persistedSelectedIds = LinkedHashSet<Int>()
    }

    override val flushBottom: Boolean = true

    private val service: TrimeInputMethodService by instance()
    private val windowManager: BoardWindowManager by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()
    private val scope: ThemeScope by instance()
    private val theme: Theme get() = scope.theme

    private val statePrefs by lazy {
        context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
    }

    private lateinit var clipboardLayout: ClipboardLayout
    private lateinit var clipboardPagesAdapter: RecyclerView.Adapter<PageVH>
    private var wasAttached = false

    private var isWindowLocked: Boolean = false
    private var spanCount: Int = 1

    private val sortOrderFlow = MutableStateFlow(ClipSortOrder.NEWEST)
    private val selectedTagsFlow = MutableStateFlow<Set<String>>(emptySet())

    private var dataJob: Job? = null
    private var restoredScrollTab0 = false
    private var restoredScrollTab1 = false
    private var pendingFocusBeanId: Int = focusBeanId

    private lateinit var tagChipsRow: LinearLayout
    private var lastKnownTags: List<String> = emptyList()

    private var lastClearHintMs: Long = 0L

    private fun activeTab(): Int =
        if (::clipboardLayout.isInitialized) clipboardLayout.viewPager.currentItem else 0

    private fun activeAdapter(): ClipboardAdapter =
        if (activeTab() == 0) clipboardBeansAdapter else tagBeansAdapter

    private fun activeRecycler(): RecyclerView =
        if (activeTab() == 0) clipboardPage.recyclerView else tagListView

    private fun commitAndMaybeReturn(text: String) {
        if (text.isNotEmpty()) {
            service.commitText(text)
        }
        if (!isWindowLocked) {
            windowManager.attachWindow(KeyboardWindow, recordHistory = false)
        }
    }

    override fun onSystemBack(): Boolean {
        // 失焦/侧滑返回保留多选状态，仅当主动点灭右侧多选按钮时才退出多选
        return false
    }

    private fun syncBatchSelectionFrom(source: ClipboardAdapter) {
        persistedSelectedIds.clear()
        persistedSelectedIds.addAll(source.getSelectedIds())
        val other = if (source === clipboardBeansAdapter) tagBeansAdapter else clipboardBeansAdapter
        other.setSelectedIds(persistedSelectedIds)
        updateBatchBarState()
    }

    private fun makeAdapter(): ClipboardAdapter = object : ClipboardAdapter(scope) {
        override fun onPaste(bean: DatabaseBean) {
            val text = bean.text ?: return
            commitAndMaybeReturn(text)
        }

        override fun onPin(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.pin(id) }
        }

        override fun onUnpin(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.unpin(id) }
        }

        override fun onEnterBatch(id: Int) {
            enterBatchMode(initialId = id)
        }

        override fun onSelectionChanged() {
            syncBatchSelectionFrom(this)
        }

        override fun onEdit(id: Int) {
            ClipEditActivity.launchClipboard(context, id, activeTab())
        }

        override fun onSegment(bean: DatabaseBean) {
            val text = bean.text ?: return
            windowManager.attachWindow(
                SegmentsWindow(di, text, sourceBeanId = bean.id, sourceTab = activeTab()),
            )
        }
    }

    private val clipboardBeansAdapter by lazy { makeAdapter() }
    private val tagBeansAdapter by lazy { makeAdapter() }

    private val clipboardPage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = GridLayoutManager(context, spanCount)
                adapter = clipboardBeansAdapter
                addOnScrollListener(scrollSaver(0))
            }
        }
    }

    private val tagPageUi by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = GridLayoutManager(context, spanCount)
                adapter = tagBeansAdapter
                addOnScrollListener(scrollSaver(1))
            }
        }
    }

    private val tagListView: RecyclerView get() = tagPageUi.recyclerView

    private val tagPageContainer by lazy {
        tagChipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(6), context.dp(4), context.dp(6), context.dp(4))
        }
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tagChipsRow)
        }
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(matchParent, matchParent)
            addView(
                chipScroll,
                LinearLayout.LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            addView(
                tagPageUi.root,
                LinearLayout.LayoutParams(matchParent, 0, 1f),
            )
        }
    }

    private class PageVH(val container: View) : RecyclerView.ViewHolder(container)

    private fun scrollSaver(tab: Int) = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                saveScrollState(tab, recyclerView)
            }
        }
    }

    private fun saveScrollState(tab: Int, rv: RecyclerView) {
        val lm = rv.layoutManager as? GridLayoutManager ?: return
        val pos = lm.findFirstVisibleItemPosition()
        if (pos == RecyclerView.NO_POSITION) return
        val top = lm.findViewByPosition(pos)?.top ?: 0
        val posKey = if (tab == 0) KEY_SCROLL_POS_0 else KEY_SCROLL_POS_1
        val offKey = if (tab == 0) KEY_SCROLL_OFF_0 else KEY_SCROLL_OFF_1
        statePrefs.edit().putInt(posKey, pos).putInt(offKey, top).apply()
    }

    private fun restoreScrollState(tab: Int, rv: RecyclerView) {
        val posKey = if (tab == 0) KEY_SCROLL_POS_0 else KEY_SCROLL_POS_1
        val offKey = if (tab == 0) KEY_SCROLL_OFF_0 else KEY_SCROLL_OFF_1
        val pos = statePrefs.getInt(posKey, 0)
        val off = statePrefs.getInt(offKey, 0)
        if (pos > 0 || off != 0) {
            (rv.layoutManager as? GridLayoutManager)?.scrollToPositionWithOffset(pos, off)
        }
    }

    private fun applySpanCount(nextSpan: Int, animate: Boolean = false) {
        spanCount = nextSpan.coerceIn(1, 3)
        statePrefs.edit().putInt(KEY_SPAN_COUNT, spanCount).apply()
        (clipboardPage.recyclerView.layoutManager as? GridLayoutManager)?.spanCount = spanCount
        (tagListView.layoutManager as? GridLayoutManager)?.spanCount = spanCount
        clipboardBeansAdapter.setSpanCount(spanCount)
        tagBeansAdapter.setSpanCount(spanCount)
        if (::clipboardLayout.isInitialized) {
            clipboardLayout.setViewSpanCount(spanCount, animate = animate)
        }
    }

    private fun sendCtrlKey(keyCode: Int, shift: Boolean = false) {
        val ic = service.currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    private fun rebuildTagChips(allTags: List<String>, selected: Set<String>) {
        if (!::tagChipsRow.isInitialized) return
        tagChipsRow.removeAllViews()
        val r = context.dp(4f)
        val rippleColor = scope.colors.keyTextColor
        val strokeW = context.dp(1)

        val allChip = FastRippleTextView(context).apply {
            text = if (allTags.isEmpty()) "暂无标签" else "全部"
            textSize = 12f
            setPadding(context.dp(9), context.dp(4), context.dp(9), context.dp(4))
            val active = selected.isEmpty()
            setTextColor(
                if (active) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            applyFastRippleSurface(
                fillColor = if (active) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                rippleColor = rippleColor,
                cornerRadiusPx = r,
                borderColor = if (active) scope.colors.labelColor else null,
                borderWidthPx = if (active) strokeW else 0,
            )
            setOnClickListener {
                selectedTagsFlow.value = emptySet()
            }
        }
        tagChipsRow.addView(
            allChip,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = context.dp(5) },
        )

        allTags.forEach { tag ->
            val active = selected.any { it.equals(tag, ignoreCase = true) }
            val chip = FastRippleTextView(context).apply {
                text = "#$tag"
                textSize = 12f
                setPadding(context.dp(9), context.dp(4), context.dp(9), context.dp(4))
                setTextColor(
                    if (active) scope.colors.hilitedCandidateTextColor else scope.colors.keyTextColor,
                )
                applyFastRippleSurface(
                    fillColor = if (active) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                    rippleColor = rippleColor,
                    cornerRadiusPx = r,
                    borderColor = if (active) scope.colors.labelColor else null,
                    borderWidthPx = if (active) strokeW else 0,
                )
                setOnClickListener {
                    val next = selectedTagsFlow.value.toMutableSet()
                    val existing = next.firstOrNull { it.equals(tag, ignoreCase = true) }
                    if (existing != null) next.remove(existing) else next.add(tag)
                    selectedTagsFlow.value = next
                }
            }
            tagChipsRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = context.dp(5) },
            )
        }

        // 自动打标规则入口
        val rulesChip = FastRippleTextView(context).apply {
            text = "⚙ 自动规则"
            textSize = 12f
            setPadding(context.dp(9), context.dp(4), context.dp(9), context.dp(4))
            setTextColor(scope.colors.labelColor)
            applyFastRippleSurface(scope.colors.offKeyBackColor, rippleColor, r)
            setOnClickListener {
                ClipAutoTagRulesActivity.launch(context, activeTab())
            }
        }
        tagChipsRow.addView(
            rulesChip,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun enterBatchMode(initialId: Int? = null, animate: Boolean = true) {
        persistedBatchMode = true
        if (initialId != null) {
            if (!persistedSelectedIds.add(initialId)) {
                persistedSelectedIds.remove(initialId)
            }
        }
        clipboardBeansAdapter.setBatchMode(true)
        tagBeansAdapter.setBatchMode(true)
        clipboardBeansAdapter.setSelectedIds(persistedSelectedIds)
        tagBeansAdapter.setSelectedIds(persistedSelectedIds)
        if (::clipboardLayout.isInitialized) {
            clipboardLayout.setBatchActive(true, animate = animate)
            clipboardLayout.setBarVisible(clipboardLayout.batchBar, true, animate = animate)
            clipboardLayout.batchPasteOptionsBar.visibility = View.GONE
            updateBatchBarState()
        }
    }

    private fun exitBatchMode() {
        persistedBatchMode = false
        persistedSelectedIds.clear()
        clipboardBeansAdapter.setBatchMode(false)
        tagBeansAdapter.setBatchMode(false)
        if (::clipboardLayout.isInitialized) {
            clipboardLayout.setBatchActive(false, animate = true)
            clipboardLayout.setBarVisible(clipboardLayout.batchBar, false)
            clipboardLayout.setBarVisible(clipboardLayout.batchPasteOptionsBar, false)
        }
    }

    private fun updateBatchBarState() {
        if (!::clipboardLayout.isInitialized) return
        val adapter = activeAdapter()
        val count = persistedSelectedIds.size
        clipboardLayout.batchDeleteBtn.text = if (count > 0) "删除($count)" else "删除"
        clipboardLayout.batchPasteBtn.text = if (count > 0) "粘贴($count)" else "粘贴"
        val allPinned = persistedSelectedIds.isNotEmpty() && adapter.currentList
            .filter { it.id in persistedSelectedIds }
            .let { matched -> matched.isNotEmpty() && matched.all { it.pinned } }
        clipboardLayout.batchPinBtn.text = if (allPinned) "取消置顶" else "置顶"
    }

    private fun performBatchPaste(separator: String) {
        val ids = persistedSelectedIds.toList()
        if (ids.isEmpty()) return
        service.lifecycleScope.launch {
            val beans = ClipboardHelper.getByIds(ids)
            val byId = beans.associateBy { it.id }
            val orderedTexts = ids.mapNotNull { byId[it]?.text }
            val merged = orderedTexts.joinToString(separator)
            if (::clipboardLayout.isInitialized) {
                clipboardLayout.setBarVisible(clipboardLayout.batchPasteOptionsBar, false)
            }
            commitAndMaybeReturn(merged)
        }
    }

    private fun updateStatusBar(
        query: String,
        timeLabel: String,
        tags: Set<String>,
        sort: ClipSortOrder,
    ) {
        if (!::clipboardLayout.isInitialized) return
        val hasQuery = query.isNotEmpty()
        val hasTime = timeLabel.isNotEmpty()
        val hasTags = tags.isNotEmpty()
        val hasCustomSort = sort != ClipSortOrder.NEWEST
        clipboardLayout.statusBar.visibility =
            if (hasQuery || hasTime || hasTags || hasCustomSort) View.VISIBLE else View.GONE

        clipboardLayout.searchChip.visibility = if (hasQuery) View.VISIBLE else View.GONE
        if (hasQuery) clipboardLayout.searchChip.text = "🔍 $query ✕"

        clipboardLayout.timeFilterChip.visibility = if (hasTime) View.VISIBLE else View.GONE
        if (hasTime) clipboardLayout.timeFilterChip.text = "⏱ $timeLabel ✕"

        clipboardLayout.tagFilterChip.visibility = if (hasTags) View.VISIBLE else View.GONE
        if (hasTags) clipboardLayout.tagFilterChip.text = tags.joinToString(" ") { "#$it" } + " ✕"

        clipboardLayout.sortChip.visibility =
            if (hasCustomSort || hasQuery || hasTime || hasTags) View.VISIBLE else View.GONE
        clipboardLayout.sortChip.text = "排序: ${sort.label}"
    }

    override fun onCreateView() = ClipboardLayout(context, scope).apply {
        clipboardLayout = this
        val savedSortIdx = statePrefs.getInt(KEY_SORT_ORDER, 0)
        sortOrderFlow.value = ClipSortOrder.entries.getOrElse(savedSortIdx) { ClipSortOrder.NEWEST }
        isWindowLocked = statePrefs.getBoolean(KEY_WINDOW_LOCKED, false)
        setWindowLocked(isWindowLocked)

        spanCount = statePrefs.getInt(KEY_SPAN_COUNT, 1).coerceIn(1, 3)
        setViewSpanCount(spanCount)
        clipboardBeansAdapter.setSpanCount(spanCount)
        tagBeansAdapter.setSpanCount(spanCount)

        clipboardPagesAdapter = object : RecyclerView.Adapter<PageVH>() {
            override fun getItemCount(): Int = 2
            override fun getItemViewType(position: Int): Int = position
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
                val view = if (viewType == 0) clipboardPage.root else tagPageContainer
                (view.parent as? ViewGroup)?.removeView(view)
                view.layoutParams = ViewGroup.LayoutParams(matchParent, matchParent)
                return PageVH(view)
            }
            override fun onBindViewHolder(holder: PageVH, position: Int) {}
        }

        viewPager.apply {
            adapter = clipboardPagesAdapter
            registerOnPageChangeCallback(
                object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageSelected(position: Int) {
                        statePrefs.edit().putInt(KEY_LAST_TAB, position).apply()
                        if (persistedBatchMode) updateBatchBarState()
                    }
                },
            )
        }

        searchChip.setOnClickListener {
            ClipboardSearchState.query.value = ""
        }
        timeFilterChip.setOnClickListener {
            ClipboardSearchState.clearTimeFilter()
        }
        tagFilterChip.setOnClickListener {
            selectedTagsFlow.value = emptySet()
        }
        sortChip.setOnClickListener {
            cycleSortOrder()
        }

        // 顶部栏 4 键：撤回 | 重做 | 退格 | 换行
        titleUi.apply {
            tabLayout.onConfigureTab(viewPager) { tabUi, position ->
                configureTab(tabUi, position)
            }
            undoButton.onClick = {
                sendCtrlKey(KeyEvent.KEYCODE_Z, shift = false)
            }
            redoButton.onClick = {
                sendCtrlKey(KeyEvent.KEYCODE_Z, shift = true)
            }
            backspaceButton.onClick = {
                service.markPanelBackspace()
                commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_DEL, 0)
            }
            enterButton.onClick = {
                commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_ENTER, 0)
            }
        }

        // 右侧竖列工具栏：搜索 | 排序方式 | 多选 | 视图 | 回到顶部 | 锁 | 删除（红+长按防手滑）
        railSearchBtn.onClick = {
            ClipboardSearchState.launch(context, activeTab())
        }
        railSortBtn.onClick = {
            cycleSortOrder()
        }
        railBatchBtn.onClick = {
            if (persistedBatchMode) {
                exitBatchMode()
            } else {
                enterBatchMode()
            }
        }
        railViewBtn.onClick = {
            val next = if (spanCount >= 3) 1 else spanCount + 1
            applySpanCount(next, animate = true)
        }
        railTopBtn.onClick = {
            activeRecycler().smoothScrollToPosition(0)
            statePrefs.edit()
                .putInt(if (activeTab() == 0) KEY_SCROLL_POS_0 else KEY_SCROLL_POS_1, 0)
                .putInt(if (activeTab() == 0) KEY_SCROLL_OFF_0 else KEY_SCROLL_OFF_1, 0)
                .apply()
        }
        railLockBtn.onClick = {
            isWindowLocked = !isWindowLocked
            statePrefs.edit().putBoolean(KEY_WINDOW_LOCKED, isWindowLocked).apply()
            setWindowLocked(isWindowLocked, animate = true)
        }
        // 防手滑：单击仅抖动提示，长按才弹出清空确认对话框
        railClearBtn.onClick = {
            shakeClearIcon()
            val now = SystemClock.uptimeMillis()
            if (now - lastClearHintMs >= 1600L) {
                lastClearHintMs = now
                Toast.makeText(context, "防误触：请长按删除按钮以清空剪贴板", Toast.LENGTH_SHORT).show()
            }
        }
        railClearBtn.setOnLongClickListener {
            promptDeleteAll {
                ClipboardHelper.deleteAll(ClipboardHelper.haveUnpinned())
            }
            true
        }

        // 批量粘贴分隔符快捷栏
        pasteSpaceBtn.setOnClickListener { performBatchPaste(" ") }
        pasteNewlineBtn.setOnClickListener { performBatchPaste("\n") }
        pasteJoinBtn.setOnClickListener { performBatchPaste("") }
        pasteRegexBtn.setOnClickListener {
            val ids = persistedSelectedIds.toList()
            if (ids.isEmpty()) return@setOnClickListener
            ClipBatchPasteActivity.launch(context, ids.toIntArray(), activeTab())
        }

        // 批量操作栏（贴底，无完成按钮，点灭多选退出）：全选 | 加标签 | 置顶 | 粘贴 | 删除
        batchSelectAllBtn.setOnClickListener {
            val adapter = activeAdapter()
            val allIds = adapter.currentList.map { it.id }
            val allSelected = allIds.isNotEmpty() && allIds.all { it in persistedSelectedIds }
            if (allSelected) {
                persistedSelectedIds.removeAll(allIds.toSet())
            } else {
                persistedSelectedIds.addAll(allIds)
            }
            clipboardBeansAdapter.setSelectedIds(persistedSelectedIds)
            tagBeansAdapter.setSelectedIds(persistedSelectedIds)
            updateBatchBarState()
        }

        batchTagBtn.setOnClickListener {
            val ids = persistedSelectedIds.toList()
            if (ids.isEmpty()) return@setOnClickListener
            ClipTagActivity.launchBatch(context, ids.toIntArray(), activeTab())
        }

        batchPinBtn.setOnClickListener {
            val adapter = activeAdapter()
            val ids = persistedSelectedIds.toList()
            if (ids.isEmpty()) return@setOnClickListener
            val idSet = ids.toSet()
            val allPinned = adapter.currentList.filter { it.id in idSet }.let { m ->
                m.isNotEmpty() && m.all { it.pinned }
            }
            service.lifecycleScope.launch {
                if (allPinned) {
                    ClipboardHelper.unpinAll(ids)
                } else {
                    ClipboardHelper.pinAll(ids)
                }
            }
        }

        batchPasteBtn.setOnClickListener {
            if (persistedSelectedIds.isEmpty()) return@setOnClickListener
            val show = batchPasteOptionsBar.visibility != View.VISIBLE
            setBarVisible(batchPasteOptionsBar, show)
        }

        batchDeleteBtn.setOnClickListener {
            val ids = persistedSelectedIds.toList()
            if (ids.isEmpty()) return@setOnClickListener
            val dialog = AlertDialog.Builder(context)
                .setTitle("批量删除")
                .setMessage("确认删除选中的 ${ids.size} 条记录？")
                .setPositiveButton(R.string.ok) { _, _ ->
                    service.lifecycleScope.launch {
                        ClipboardHelper.deleteByIds(ids)
                        persistedSelectedIds.removeAll(ids.toSet())
                        clipboardBeansAdapter.setSelectedIds(persistedSelectedIds)
                        tagBeansAdapter.setSelectedIds(persistedSelectedIds)
                        updateBatchBarState()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .create()
            service.showDialog(dialog)
        }
    }

    private fun cycleSortOrder() {
        val next = sortOrderFlow.value.next()
        sortOrderFlow.value = next
        statePrefs.edit().putInt(KEY_SORT_ORDER, next.ordinal).apply()
    }

    private fun promptDeleteAll(action: suspend () -> Unit) {
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.delete_all)
            .setMessage(R.string.ask_to_delete_all)
            .setPositiveButton(R.string.ok) { _, _ ->
                service.lifecycleScope.launch {
                    action()
                }
            }.setNegativeButton(R.string.cancel, null)
            .create()
        service.showDialog(dialog)
    }

    private fun configureTab(
        tabUi: InputTabLayout.TabUi,
        position: Int,
    ) {
        tabUi.label.apply {
            text = if (position == 0) "剪贴板" else "标签"
            textSize = theme.style.candidateTextSize
            setTypeface(theme.fonts.candidate, Typeface.BOLD)
            setTextColor(scope.colors.keyTextColor)
        }
    }

    private fun applyFocusScroll(
        rv: RecyclerView,
        adapter: ClipboardAdapter,
        list: List<DatabaseBean>,
    ): Boolean {
        val targetId = pendingFocusBeanId
        if (targetId < 0) return false
        val idx = list.indexOfFirst { it.id == targetId }
        if (idx < 0) return false
        pendingFocusBeanId = -1
        adapter.setFocusedBean(targetId)
        (rv.layoutManager as? GridLayoutManager)?.scrollToPositionWithOffset(idx, context.dp(12))
        rv.postDelayed({ adapter.setFocusedBean(-1) }, 1800L)
        return true
    }

    override fun onAttached() {
        wasAttached = true
        restoredScrollTab0 = false
        restoredScrollTab1 = false
        val startTab = if (initialTab in 0..1) initialTab else statePrefs.getInt(KEY_LAST_TAB, 0).coerceIn(0, 1)
        clipboardLayout.viewPager.setCurrentItem(startTab, false)

        // 恢复失焦前保留的多选状态与已选项
        if (persistedBatchMode) {
            enterBatchMode(initialId = null, animate = false)
        }

        // 检查是否有待执行的自定义批量粘贴文本
        ClipboardSearchState.consumePendingPasteText()?.let { pendingText ->
            commitAndMaybeReturn(pendingText)
        }

        dataJob = service.lifecycleScope.launch {
            combine(
                ClipboardHelper.observeAllNewest(),
                ClipboardSearchState.query,
                ClipboardSearchState.timeFilter,
                selectedTagsFlow,
                sortOrderFlow,
            ) { all, query, timeFilter, tags, sort ->
                listOf(all, query, timeFilter, tags, sort)
            }.collect { payload ->
                @Suppress("UNCHECKED_CAST")
                val all = payload[0] as List<DatabaseBean>
                val query = payload[1] as String
                val timeFilter = payload[2] as ClipboardSearchState.TimeFilter
                @Suppress("UNCHECKED_CAST")
                val selectedTags = payload[3] as Set<String>
                val sort = payload[4] as ClipSortOrder

                val (allTags, mainList, tagList) = withContext(Dispatchers.Default) {
                    val discovered = all.flatMap { it.tagList() }.distinct()
                    val list0 = ClipboardHelper.filterAndSort(
                        all = all,
                        query = query,
                        selectedTags = selectedTags,
                        sort = sort,
                        requireTagged = false,
                        startTimeMs = timeFilter.startMs,
                        endTimeMs = timeFilter.endMs,
                    )
                    val list1 = ClipboardHelper.filterAndSort(
                        all = all,
                        query = query,
                        selectedTags = selectedTags,
                        sort = sort,
                        requireTagged = true,
                        startTimeMs = timeFilter.startMs,
                        endTimeMs = timeFilter.endMs,
                    )
                    Triple(discovered, list0, list1)
                }

                lastKnownTags = allTags
                updateStatusBar(query, timeFilter.label, selectedTags, sort)
                rebuildTagChips(allTags, selectedTags)

                if (persistedBatchMode) {
                    val existingIds = all.mapTo(HashSet(all.size)) { it.id }
                    if (persistedSelectedIds.retainAll(existingIds)) {
                        clipboardBeansAdapter.setSelectedIds(persistedSelectedIds)
                        tagBeansAdapter.setSelectedIds(persistedSelectedIds)
                    }
                    updateBatchBarState()
                }

                clipboardBeansAdapter.submitList(mainList) {
                    if (persistedBatchMode && activeTab() == 0) updateBatchBarState()
                    if (activeTab() == 0 && applyFocusScroll(clipboardPage.recyclerView, clipboardBeansAdapter, mainList)) {
                        restoredScrollTab0 = true
                    } else if (!restoredScrollTab0) {
                        restoredScrollTab0 = true
                        restoreScrollState(0, clipboardPage.recyclerView)
                    }
                }
                tagBeansAdapter.submitList(tagList) {
                    if (persistedBatchMode && activeTab() == 1) updateBatchBarState()
                    if (activeTab() == 1 && applyFocusScroll(tagListView, tagBeansAdapter, tagList)) {
                        restoredScrollTab1 = true
                    } else if (!restoredScrollTab1) {
                        restoredScrollTab1 = true
                        restoreScrollState(1, tagListView)
                    }
                }
            }
        }
    }

    override fun onDetached() {
        saveScrollState(0, clipboardPage.recyclerView)
        saveScrollState(1, tagListView)
        // 不退出多选模式，失焦后保留原有选项直至主动点灭多选
        dataJob?.cancel()
    }

    override fun refreshColors() {
        if (!wasAttached) return
        clipboardLayout.refreshColors()
        clipboardLayout.titleUi.refreshColors()
        clipboardLayout.titleUi.tabLayout.reconfigureTabs { tabUi, position ->
            configureTab(tabUi, position)
        }
        rebuildTagChips(lastKnownTags, selectedTagsFlow.value)
        clipboardBeansAdapter.refreshColors()
        tagBeansAdapter.refreshColors()
    }

    override fun onCreateBarView(): View = clipboardLayout.titleUi.root
}
