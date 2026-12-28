/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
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
    }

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

    private val sortOrderFlow = MutableStateFlow(ClipSortOrder.NEWEST)
    private val selectedTagsFlow = MutableStateFlow<Set<String>>(emptySet())

    private var dataJob: Job? = null
    private var restoredScrollTab0 = false
    private var restoredScrollTab1 = false
    private var pendingFocusBeanId: Int = focusBeanId

    private lateinit var tagChipsRow: LinearLayout
    private var lastKnownTags: List<String> = emptyList()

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

    private fun makeAdapter(): ClipboardAdapter = object : ClipboardAdapter(scope) {
        override fun onPaste(bean: DatabaseBean) {
            val text = bean.text ?: return
            commitAndMaybeReturn(text)
        }

        override fun onEditTags(id: Int) {
            ClipTagActivity.launch(context, id, activeTab())
        }

        override fun onPin(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.pin(id) }
        }

        override fun onUnpin(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.unpin(id) }
        }

        override fun onMoveUp(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.moveByDelta(id, -1) }
        }

        override fun onMoveDown(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.moveByDelta(id, 1) }
        }

        override fun onMoveToTop(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.moveToTop(id) }
        }

        override fun onEnterBatch(id: Int) {
            enterBatchMode(initialId = id)
        }

        override fun onSelectionChanged() {
            updateBatchBarState()
        }

        override fun onEdit(id: Int) {
            ClipEditActivity.launchClipboard(context, id, activeTab())
        }

        override fun onShare(bean: DatabaseBean) {
            val text = bean.text ?: return
            launchTextSharing(text)
        }

        override fun onSegment(bean: DatabaseBean) {
            val text = bean.text ?: return
            windowManager.attachWindow(
                SegmentsWindow(di, text, sourceBeanId = bean.id, sourceTab = activeTab()),
            )
        }

        override fun onDelete(id: Int) {
            service.lifecycleScope.launch { ClipboardHelper.delete(id) }
        }
    }

    private val clipboardBeansAdapter by lazy { makeAdapter() }
    private val tagBeansAdapter by lazy { makeAdapter() }

    private val clipboardPage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = LinearLayoutManager(context)
                adapter = clipboardBeansAdapter
                addOnScrollListener(scrollSaver(0))
            }
        }
    }

    private val tagPageUi by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = LinearLayoutManager(context)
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
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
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
            (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(pos, off)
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

    private fun chipRipple(fill: Int, borderColor: Int? = null): RippleDrawable {
        val c = scope.colors.keyTextColor
        val ripple = Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
        val r = context.dp(4f)
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(fill)
            if (borderColor != null) {
                setStroke(context.dp(1), borderColor)
            }
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), bg, mask)
    }

    private fun rebuildTagChips(allTags: List<String>, selected: Set<String>) {
        if (!::tagChipsRow.isInitialized) return
        tagChipsRow.removeAllViews()

        val allChip = TextView(context).apply {
            text = if (allTags.isEmpty()) "暂无标签" else "全部"
            textSize = 12f
            setPadding(context.dp(9), context.dp(4), context.dp(9), context.dp(4))
            val active = selected.isEmpty()
            setTextColor(
                if (active) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            background = chipRipple(
                if (active) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                if (active) scope.colors.labelColor else null,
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
            val chip = TextView(context).apply {
                text = "#$tag"
                textSize = 12f
                setPadding(context.dp(9), context.dp(4), context.dp(9), context.dp(4))
                setTextColor(
                    if (active) scope.colors.hilitedCandidateTextColor else scope.colors.keyTextColor,
                )
                background = chipRipple(
                    if (active) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                    if (active) scope.colors.labelColor else null,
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
        val rulesChip = TextView(context).apply {
            text = "⚙ 自动规则"
            textSize = 12f
            setPadding(context.dp(9), context.dp(4), context.dp(9), context.dp(4))
            setTextColor(scope.colors.labelColor)
            background = chipRipple(scope.colors.offKeyBackColor)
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

    private fun enterBatchMode(initialId: Int? = null) {
        val adapter = activeAdapter()
        adapter.setBatchMode(true)
        if (initialId != null) {
            adapter.toggleSelect(initialId)
        }
        clipboardLayout.setBarVisible(clipboardLayout.batchBar, true)
        clipboardLayout.batchPasteOptionsBar.visibility = View.GONE
        updateBatchBarState()
    }

    private fun exitBatchMode() {
        clipboardBeansAdapter.setBatchMode(false)
        tagBeansAdapter.setBatchMode(false)
        if (::clipboardLayout.isInitialized) {
            clipboardLayout.setBarVisible(clipboardLayout.batchBar, false)
            clipboardLayout.setBarVisible(clipboardLayout.batchPasteOptionsBar, false)
        }
    }

    private fun updateBatchBarState() {
        if (!::clipboardLayout.isInitialized) return
        val adapter = activeAdapter()
        val count = adapter.selectedCount()
        clipboardLayout.batchDeleteBtn.text = if (count > 0) "删除($count)" else "删除"
        clipboardLayout.batchPasteBtn.text = if (count > 0) "粘贴($count)" else "粘贴"
        val selectedIds = adapter.getSelectedIds().toSet()
        val allPinned = selectedIds.isNotEmpty() && adapter.currentList
            .filter { it.id in selectedIds }
            .all { it.pinned }
        clipboardLayout.batchPinBtn.text = if (allPinned) "取消置顶" else "置顶"
    }

    private fun performBatchPaste(separator: String) {
        val ids = activeAdapter().getSelectedIds()
        if (ids.isEmpty()) return
        service.lifecycleScope.launch {
            val beans = ClipboardHelper.getByIds(ids)
            val byId = beans.associateBy { it.id }
            val orderedTexts = ids.mapNotNull { byId[it]?.text }
            val merged = orderedTexts.joinToString(separator)
            exitBatchMode()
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
                        exitBatchMode()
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

        // 顶部栏：搜索 | 撤销 | 重做 | 退格 | 换行
        titleUi.apply {
            tabLayout.onConfigureTab(viewPager) { tabUi, position ->
                configureTab(tabUi, position)
            }
            searchButton.setOnClickListener {
                ClipboardSearchState.launch(context, activeTab())
            }
            undoButton.setOnClickListener {
                sendCtrlKey(KeyEvent.KEYCODE_Z, shift = false)
            }
            redoButton.setOnClickListener {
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

        // 右侧竖列工具栏：固定窗口 | 回顶部 | 排序 | 批量 | 清空
        railLockBtn.onClick = {
            isWindowLocked = !isWindowLocked
            statePrefs.edit().putBoolean(KEY_WINDOW_LOCKED, isWindowLocked).apply()
            setWindowLocked(isWindowLocked, animate = true)
        }
        railTopBtn.onClick = {
            activeRecycler().smoothScrollToPosition(0)
            statePrefs.edit()
                .putInt(if (activeTab() == 0) KEY_SCROLL_POS_0 else KEY_SCROLL_POS_1, 0)
                .putInt(if (activeTab() == 0) KEY_SCROLL_OFF_0 else KEY_SCROLL_OFF_1, 0)
                .apply()
        }
        railSortBtn.onClick = {
            cycleSortOrder()
        }
        railBatchBtn.onClick = {
            if (activeAdapter().batchMode) {
                exitBatchMode()
            } else {
                enterBatchMode()
            }
        }
        railClearBtn.onClick = {
            promptDeleteAll {
                ClipboardHelper.deleteAll(ClipboardHelper.haveUnpinned())
            }
        }

        // 批量粘贴分隔符快捷栏
        pasteSpaceBtn.setOnClickListener { performBatchPaste(" ") }
        pasteNewlineBtn.setOnClickListener { performBatchPaste("\n") }
        pasteJoinBtn.setOnClickListener { performBatchPaste("") }
        pasteRegexBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            ClipBatchPasteActivity.launch(context, ids.toIntArray(), activeTab())
        }

        // 批量操作栏：全选 | 加标签 | 置顶 | 粘贴 | 删除 | 完成
        batchSelectAllBtn.setOnClickListener {
            val adapter = activeAdapter()
            val allIds = adapter.currentList.map { it.id }
            if (adapter.selectedCount() >= allIds.size && allIds.isNotEmpty()) {
                adapter.setSelectedIds(emptyList())
            } else {
                adapter.setSelectedIds(allIds)
            }
            updateBatchBarState()
        }

        batchTagBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            ClipTagActivity.launchBatch(context, ids.toIntArray(), activeTab())
        }

        batchPinBtn.setOnClickListener {
            val adapter = activeAdapter()
            val ids = adapter.getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            val idSet = ids.toSet()
            val allPinned = adapter.currentList.filter { it.id in idSet }.all { it.pinned }
            service.lifecycleScope.launch {
                if (allPinned) {
                    ClipboardHelper.unpinAll(ids)
                } else {
                    ClipboardHelper.pinAll(ids)
                }
                exitBatchMode()
            }
        }

        batchPasteBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            val show = batchPasteOptionsBar.visibility != View.VISIBLE
            setBarVisible(batchPasteOptionsBar, show)
        }

        batchDeleteBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            val dialog = AlertDialog.Builder(context)
                .setTitle("批量删除")
                .setMessage("确认删除选中的 ${ids.size} 条记录？")
                .setPositiveButton(R.string.ok) { _, _ ->
                    service.lifecycleScope.launch {
                        ClipboardHelper.deleteByIds(ids)
                        exitBatchMode()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .create()
            service.showDialog(dialog)
        }

        batchDoneBtn.setOnClickListener {
            exitBatchMode()
        }
    }

    private fun cycleSortOrder() {
        val next = sortOrderFlow.value.next()
        sortOrderFlow.value = next
        statePrefs.edit().putInt(KEY_SORT_ORDER, next.ordinal).apply()
    }

    private fun launchTextSharing(text: String) {
        val target = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(target, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        service.startActivity(chooser)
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
        (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(idx, context.dp(12))
        rv.postDelayed({ adapter.setFocusedBean(-1) }, 1800L)
        return true
    }

    override fun onAttached() {
        wasAttached = true
        restoredScrollTab0 = false
        restoredScrollTab1 = false
        val startTab = if (initialTab in 0..1) initialTab else statePrefs.getInt(KEY_LAST_TAB, 0).coerceIn(0, 1)
        clipboardLayout.viewPager.setCurrentItem(startTab, false)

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

                clipboardBeansAdapter.submitList(mainList) {
                    if (activeTab() == 0 && applyFocusScroll(clipboardPage.recyclerView, clipboardBeansAdapter, mainList)) {
                        restoredScrollTab0 = true
                    } else if (!restoredScrollTab0) {
                        restoredScrollTab0 = true
                        restoreScrollState(0, clipboardPage.recyclerView)
                    }
                }
                tagBeansAdapter.submitList(tagList) {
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
        exitBatchMode()
        clipboardBeansAdapter.dismissPopupMenu()
        tagBeansAdapter.dismissPopupMenu()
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
