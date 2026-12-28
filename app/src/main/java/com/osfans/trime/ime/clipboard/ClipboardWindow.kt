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
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.R
import com.osfans.trime.data.db.ClipSortOrder
import com.osfans.trime.data.db.ClipboardHelper
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.InputTabLayout
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.KeyboardWindow
import com.osfans.trime.ime.segments.SegmentsWindow
import com.osfans.trime.ime.window.BoardWindow
import com.osfans.trime.ime.window.BoardWindowManager
import com.osfans.trime.ui.main.ClipEditActivity
import com.osfans.trime.ui.main.ClipTagActivity
import com.osfans.trime.ui.main.ClipboardSearchState
import com.osfans.trime.util.AppUtils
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ClipboardWindow(di: DI, private val initialTab: Int = -1) : BoardWindow.BarBoardWindow(di) {

    companion object {
        private const val STATE_PREFS = "clipboard_custom_state"
        private const val KEY_LAST_TAB = "last_tab"
        private const val KEY_SCROLL_POS_0 = "scroll_pos_0"
        private const val KEY_SCROLL_OFF_0 = "scroll_off_0"
        private const val KEY_SCROLL_POS_1 = "scroll_pos_1"
        private const val KEY_SCROLL_OFF_1 = "scroll_off_1"
        private const val KEY_SORT_ORDER = "sort_order"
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

    private val prefs = AppPrefs.defaultInstance().clipboard
    private val clipboardReturnAfterPaste by prefs.clipboardReturnAfterPaste

    private val sortOrderFlow = MutableStateFlow(ClipSortOrder.NEWEST)
    private val selectedTagsFlow = MutableStateFlow<Set<String>>(emptySet())

    private var dataJob: Job? = null
    private var restoredScrollTab0 = false
    private var restoredScrollTab1 = false

    private lateinit var tagChipsRow: LinearLayout
    private var lastKnownTags: List<String> = emptyList()

    private fun activeTab(): Int =
        if (::clipboardLayout.isInitialized) clipboardLayout.viewPager.currentItem else 0

    private fun activeAdapter(): ClipboardAdapter =
        if (activeTab() == 0) clipboardBeansAdapter else tagBeansAdapter

    private fun activeRecycler(): RecyclerView =
        if (activeTab() == 0) clipboardPage.recyclerView else tagListView

    private fun makeAdapter(): ClipboardAdapter = object : ClipboardAdapter(scope) {
        override fun onPaste(bean: DatabaseBean) {
            val text = bean.text ?: return
            service.commitText(text)
            if (clipboardReturnAfterPaste) {
                windowManager.attachWindow(KeyboardWindow, recordHistory = false)
            }
        }

        override fun onPreview(bean: DatabaseBean) {
            showPreviewDialog(bean)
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
            AppUtils.launchClipEdit(context, id, ClipEditActivity.FROM_CLIPBOARD)
        }

        override fun onShare(bean: DatabaseBean) {
            val text = bean.text ?: return
            launchTextSharing(text)
        }

        override fun onSegment(bean: DatabaseBean) {
            val text = bean.text ?: return
            windowManager.attachWindow(SegmentsWindow(di, text))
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
        val r = context.dp(12f)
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
            text = if (allTags.isEmpty()) "暂无标签（长按条目添加）" else "全部标签"
            textSize = 12f
            setPadding(context.dp(10), context.dp(4), context.dp(10), context.dp(4))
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
            ).apply { rightMargin = context.dp(6) },
        )

        allTags.forEach { tag ->
            val active = selected.any { it.equals(tag, ignoreCase = true) }
            val chip = TextView(context).apply {
                text = "#$tag"
                textSize = 12f
                setPadding(context.dp(10), context.dp(4), context.dp(10), context.dp(4))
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
                ).apply { rightMargin = context.dp(6) },
            )
        }
    }

    private fun enterBatchMode(initialId: Int? = null) {
        val adapter = activeAdapter()
        adapter.setBatchMode(true)
        if (initialId != null) {
            adapter.toggleSelect(initialId)
        }
        clipboardLayout.batchBar.visibility = View.VISIBLE
        updateBatchBarState()
    }

    private fun exitBatchMode() {
        clipboardBeansAdapter.setBatchMode(false)
        tagBeansAdapter.setBatchMode(false)
        if (::clipboardLayout.isInitialized) {
            clipboardLayout.batchBar.visibility = View.GONE
        }
    }

    private fun updateBatchBarState() {
        if (!::clipboardLayout.isInitialized) return
        val count = activeAdapter().selectedCount()
        clipboardLayout.batchDeleteBtn.text = if (count > 0) "删除($count)" else "删除"
        clipboardLayout.batchPasteBtn.text = if (count > 0) "粘贴($count)" else "合并粘贴"
    }

    private fun updateStatusBar(query: String, tags: Set<String>, sort: ClipSortOrder) {
        if (!::clipboardLayout.isInitialized) return
        val hasQuery = query.isNotEmpty()
        val hasTags = tags.isNotEmpty()
        val hasCustomSort = sort != ClipSortOrder.NEWEST
        clipboardLayout.statusBar.visibility =
            if (hasQuery || hasTags || hasCustomSort) View.VISIBLE else View.GONE
        clipboardLayout.searchChip.visibility = if (hasQuery) View.VISIBLE else View.GONE
        if (hasQuery) {
            clipboardLayout.searchChip.text = "🔍 $query ✕"
        }
        clipboardLayout.tagFilterChip.visibility = if (hasTags) View.VISIBLE else View.GONE
        if (hasTags) {
            clipboardLayout.tagFilterChip.text = tags.joinToString(" ") { "#$it" } + " ✕"
        }
        clipboardLayout.sortChip.visibility = if (hasCustomSort || hasQuery || hasTags) View.VISIBLE else View.GONE
        clipboardLayout.sortChip.text = "排序: ${sort.label}"
    }

    private fun showPreviewDialog(bean: DatabaseBean) {
        val fullText = bean.text ?: ""
        val timeStr = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(bean.time))
        val pinBadge = if (bean.pinned) " · 已置顶" else ""
        val tagInfo = bean.tagList().takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }?.let { "\n标签：$it" } ?: ""
        val title = "预览（${fullText.length} 字 · $timeStr$pinBadge）"

        val tv = TextView(context).apply {
            text = fullText + tagInfo
            textSize = 15f
            setTextIsSelectable(true)
            val p = context.dp(16)
            setPadding(p, context.dp(10), p, context.dp(10))
        }
        val scroll = ScrollView(context).apply {
            addView(tv)
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("粘贴") { _, _ ->
                service.commitText(fullText)
                if (clipboardReturnAfterPaste) {
                    windowManager.attachWindow(KeyboardWindow, recordHistory = false)
                }
            }
            .setNeutralButton("编辑") { _, _ ->
                AppUtils.launchClipEdit(context, bean.id, ClipEditActivity.FROM_CLIPBOARD)
            }
            .setNegativeButton("编辑标签") { _, _ ->
                ClipTagActivity.launch(context, bean.id, activeTab())
            }
            .create()
        service.showDialog(dialog)
    }

    override fun onCreateView() = ClipboardLayout(context, scope).apply {
        clipboardLayout = this
        val savedSortIdx = statePrefs.getInt(KEY_SORT_ORDER, 0)
        sortOrderFlow.value = ClipSortOrder.entries.getOrElse(savedSortIdx) { ClipSortOrder.NEWEST }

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
        tagFilterChip.setOnClickListener {
            selectedTagsFlow.value = emptySet()
        }
        sortChip.setOnClickListener {
            cycleSortOrder()
        }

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
        }

        // 右侧竖列工具栏：退格 | 换行 | 回顶部 | 排序 | 批量 | 清空
        railBackspaceBtn.onClick = {
            service.markPanelBackspace()
            commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_DEL, 0)
        }
        railEnterBtn.onClick = {
            commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_ENTER, 0)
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

        batchPinBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            service.lifecycleScope.launch {
                ClipboardHelper.pinAll(ids)
                exitBatchMode()
            }
        }

        batchUnpinBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            service.lifecycleScope.launch {
                ClipboardHelper.unpinAll(ids)
                exitBatchMode()
            }
        }

        batchPasteBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            service.lifecycleScope.launch {
                val beans = ClipboardHelper.getByIds(ids)
                val merged = beans.mapNotNull { it.text }.joinToString("\n")
                if (merged.isNotEmpty()) {
                    service.commitText(merged)
                }
                exitBatchMode()
                if (clipboardReturnAfterPaste) {
                    windowManager.attachWindow(KeyboardWindow, recordHistory = false)
                }
            }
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

    override fun onAttached() {
        wasAttached = true
        restoredScrollTab0 = false
        restoredScrollTab1 = false
        val startTab = if (initialTab in 0..1) initialTab else statePrefs.getInt(KEY_LAST_TAB, 0).coerceIn(0, 1)
        clipboardLayout.viewPager.setCurrentItem(startTab, false)

        dataJob = service.lifecycleScope.launch {
            combine(
                ClipboardHelper.observeAllNewest(),
                ClipboardSearchState.query,
                selectedTagsFlow,
                sortOrderFlow,
            ) { all, query, tags, sort ->
                Triple(all, query, tags to sort)
            }.collect { (all, query, tagsAndSort) ->
                val (selectedTags, sort) = tagsAndSort
                val (allTags, mainList, tagList) = withContext(Dispatchers.Default) {
                    val discovered = all.flatMap { it.tagList() }.distinct()
                    val list0 = ClipboardHelper.filterAndSort(all, query, selectedTags, sort, requireTagged = false)
                    val list1 = ClipboardHelper.filterAndSort(all, query, selectedTags, sort, requireTagged = true)
                    Triple(discovered, list0, list1)
                }

                lastKnownTags = allTags
                updateStatusBar(query, selectedTags, sort)
                rebuildTagChips(allTags, selectedTags)

                clipboardBeansAdapter.submitList(mainList) {
                    if (!restoredScrollTab0) {
                        restoredScrollTab0 = true
                        restoreScrollState(0, clipboardPage.recyclerView)
                    }
                }
                tagBeansAdapter.submitList(tagList) {
                    if (!restoredScrollTab1) {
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
