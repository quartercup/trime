/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.R
import com.osfans.trime.data.db.ClipSortOrder
import com.osfans.trime.data.db.ClipboardHelper
import com.osfans.trime.data.db.CollectionHelper
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.InputTabLayout
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.KeyboardWindow
import com.osfans.trime.ime.segments.SegmentsWindow
import com.osfans.trime.ime.window.BoardWindow
import com.osfans.trime.ime.window.BoardWindowManager
import com.osfans.trime.ui.main.ClipEditActivity
import com.osfans.trime.ui.main.ClipboardSearchState
import com.osfans.trime.util.AppUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.recyclerview.verticalLayoutManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ClipboardWindow(di: DI, private val initialTab: Int = 0) : BoardWindow.BarBoardWindow(di) {

    private val service: TrimeInputMethodService by instance()
    private val windowManager: BoardWindowManager by instance()
    private val scope: ThemeScope by instance()
    private val theme: Theme get() = scope.theme

    private lateinit var clipboardLayout: ClipboardLayout
    private lateinit var clipboardPagesAdapter: ClipboardPagesAdapter
    private var wasAttached = false

    private val prefs = AppPrefs.defaultInstance().clipboard
    private val clipboardReturnAfterPaste by prefs.clipboardReturnAfterPaste

    private val sortOrderFlow = MutableStateFlow(ClipSortOrder.NEWEST)

    private var clipboardBeansSubmitJob: Job? = null
    private var collectionBeansSubmitJob: Job? = null
    private var statusBarJob: Job? = null

    private fun activeTab(): Int =
        if (::clipboardLayout.isInitialized) clipboardLayout.viewPager.currentItem else initialTab

    private fun activeAdapter(): ClipboardAdapter =
        if (activeTab() == 0) clipboardBeansAdapter else collectionBeansAdapter

    private val clipboardBeansAdapter by lazy {
        object : ClipboardAdapter(scope) {
            override fun onPaste(bean: DatabaseBean) {
                val text = bean.text ?: return
                service.commitText(text)
                if (clipboardReturnAfterPaste) {
                    windowManager.attachWindow(KeyboardWindow, recordHistory = false)
                }
            }

            override fun onPreview(bean: DatabaseBean) {
                showPreviewDialog(bean, isClipboard = true)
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

            override fun onCollect(bean: DatabaseBean) {
                service.lifecycleScope.launch {
                    CollectionHelper.addNewBean(bean.text ?: "")
                }
            }

            override fun onDelete(id: Int) {
                service.lifecycleScope.launch { ClipboardHelper.delete(id) }
            }

            override val enableCollection: Boolean = true
        }
    }

    private val collectionBeansAdapter by lazy {
        object : ClipboardAdapter(scope) {
            override fun onPaste(bean: DatabaseBean) {
                val text = bean.text ?: return
                service.commitText(text)
                if (clipboardReturnAfterPaste) {
                    windowManager.attachWindow(KeyboardWindow, recordHistory = false)
                }
            }

            override fun onPreview(bean: DatabaseBean) {
                showPreviewDialog(bean, isClipboard = false)
            }

            override fun onPin(id: Int) {
                service.lifecycleScope.launch { CollectionHelper.pin(id) }
            }

            override fun onUnpin(id: Int) {
                service.lifecycleScope.launch { CollectionHelper.unpin(id) }
            }

            override fun onMoveUp(id: Int) {
                service.lifecycleScope.launch { CollectionHelper.moveByDelta(id, -1) }
            }

            override fun onMoveDown(id: Int) {
                service.lifecycleScope.launch { CollectionHelper.moveByDelta(id, 1) }
            }

            override fun onMoveToTop(id: Int) {
                service.lifecycleScope.launch { CollectionHelper.moveToTop(id) }
            }

            override fun onEnterBatch(id: Int) {
                enterBatchMode(initialId = id)
            }

            override fun onSelectionChanged() {
                updateBatchBarState()
            }

            override fun onEdit(id: Int) {
                AppUtils.launchClipEdit(context, id, ClipEditActivity.FROM_COLLECTION)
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
                service.lifecycleScope.launch { CollectionHelper.delete(id) }
            }

            override val enableCollection: Boolean = false
        }
    }

    private val clipboardPage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = verticalLayoutManager()
                adapter = clipboardBeansAdapter
            }
        }
    }

    private val collectionPage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = verticalLayoutManager()
                adapter = collectionBeansAdapter
            }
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
        collectionBeansAdapter.setBatchMode(false)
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

    private fun updateStatusBar(query: String, sort: ClipSortOrder) {
        if (!::clipboardLayout.isInitialized) return
        val hasQuery = query.isNotEmpty()
        val hasCustomSort = sort != ClipSortOrder.NEWEST
        clipboardLayout.statusBar.visibility = if (hasQuery || hasCustomSort) View.VISIBLE else View.GONE
        clipboardLayout.searchChip.visibility = if (hasQuery) View.VISIBLE else View.GONE
        if (hasQuery) {
            clipboardLayout.searchChip.text = "🔍 $query  ✕"
        }
        clipboardLayout.sortChip.visibility = if (hasCustomSort || hasQuery) View.VISIBLE else View.GONE
        clipboardLayout.sortChip.text = "排序: ${sort.label}"
    }

    private fun showPreviewDialog(bean: DatabaseBean, isClipboard: Boolean) {
        val fullText = bean.text ?: ""
        val timeStr = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(bean.time))
        val pinBadge = if (bean.pinned) " · 已置顶" else ""
        val title = "预览（${fullText.length} 字 · $timeStr$pinBadge）"

        val tv = TextView(context).apply {
            text = fullText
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
                val from = if (isClipboard) ClipEditActivity.FROM_CLIPBOARD else ClipEditActivity.FROM_COLLECTION
                AppUtils.launchClipEdit(context, bean.id, from)
            }
            .setNegativeButton(if (bean.pinned) "取消置顶" else "置顶") { _, _ ->
                service.lifecycleScope.launch {
                    if (isClipboard) {
                        if (bean.pinned) ClipboardHelper.unpin(bean.id) else ClipboardHelper.pin(bean.id)
                    } else {
                        if (bean.pinned) CollectionHelper.unpin(bean.id) else CollectionHelper.pin(bean.id)
                    }
                }
            }
            .create()
        service.showDialog(dialog)
    }

    override fun onCreateView() = ClipboardLayout(context, scope).apply {
        clipboardLayout = this
        clipboardPagesAdapter = object : ClipboardPagesAdapter() {
            override fun getItemCount(): Int = 2
            override fun onCreatePage(position: Int): ClipboardPageUi = when (position) {
                0 -> clipboardPage
                else -> collectionPage
            }
        }
        viewPager.apply {
            adapter = clipboardPagesAdapter
            registerOnPageChangeCallback(
                object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageSelected(position: Int) {
                        exitBatchMode()
                    }
                },
            )
        }

        searchChip.setOnClickListener {
            ClipboardSearchState.query.value = ""
        }
        sortChip.setOnClickListener {
            sortOrderFlow.value = sortOrderFlow.value.next()
        }

        titleUi.apply {
            tabLayout.onConfigureTab(viewPager) { tabUi, position ->
                configureTab(tabUi, position)
            }
            searchButton.setOnClickListener {
                ClipboardSearchState.launch(context, activeTab())
            }
            sortButton.setOnClickListener {
                sortOrderFlow.value = sortOrderFlow.value.next()
            }
            batchButton.setOnClickListener {
                if (activeAdapter().batchMode) {
                    exitBatchMode()
                } else {
                    enterBatchMode()
                }
            }
            deleteAllButton.setOnClickListener {
                val currentItem = viewPager.currentItem
                when (currentItem) {
                    0 -> promptDeleteAll {
                        ClipboardHelper.deleteAll(ClipboardHelper.haveUnpinned())
                    }
                    else -> promptDeleteAll {
                        CollectionHelper.deleteAll(CollectionHelper.haveUnpinned())
                    }
                }
            }
        }

        batchSelectAllBtn.setOnClickListener {
            val adapter = activeAdapter()
            val isClip = activeTab() == 0
            val query = ClipboardSearchState.query.value
            service.lifecycleScope.launch {
                val allIds = if (isClip) {
                    ClipboardHelper.getFilteredIds(query)
                } else {
                    CollectionHelper.getFilteredIds(query)
                }
                if (adapter.selectedCount() >= allIds.size && allIds.isNotEmpty()) {
                    adapter.setSelectedIds(emptyList())
                } else {
                    adapter.setSelectedIds(allIds)
                }
                updateBatchBarState()
            }
        }

        batchPinBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            val isClip = activeTab() == 0
            service.lifecycleScope.launch {
                if (isClip) ClipboardHelper.pinAll(ids) else CollectionHelper.pinAll(ids)
                exitBatchMode()
            }
        }

        batchUnpinBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            val isClip = activeTab() == 0
            service.lifecycleScope.launch {
                if (isClip) ClipboardHelper.unpinAll(ids) else CollectionHelper.unpinAll(ids)
                exitBatchMode()
            }
        }

        batchPasteBtn.setOnClickListener {
            val ids = activeAdapter().getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            val isClip = activeTab() == 0
            service.lifecycleScope.launch {
                val beans = if (isClip) ClipboardHelper.getByIds(ids) else CollectionHelper.getByIds(ids)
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
            val isClip = activeTab() == 0
            val dialog = AlertDialog.Builder(context)
                .setTitle("批量删除")
                .setMessage("确认删除选中的 ${ids.size} 条记录？")
                .setPositiveButton(R.string.ok) { _, _ ->
                    service.lifecycleScope.launch {
                        if (isClip) ClipboardHelper.deleteByIds(ids) else CollectionHelper.deleteByIds(ids)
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
        val label =
            when (position) {
                0 -> R.string.clipboard
                else -> R.string.collection
            }
        tabUi.label.apply {
            setText(label)
            textSize = theme.style.candidateTextSize
            setTypeface(theme.fonts.candidate, Typeface.BOLD)
            setTextColor(scope.colors.keyTextColor)
        }
    }

    override fun onAttached() {
        wasAttached = true
        clipboardLayout.viewPager.setCurrentItem(initialTab, false)

        val queryAndSort = combine(ClipboardSearchState.query, sortOrderFlow) { q, s -> q to s }

        statusBarJob = service.lifecycleScope.launch {
            queryAndSort.collect { (q, s) ->
                updateStatusBar(q, s)
            }
        }

        clipboardBeansSubmitJob = service.lifecycleScope.launch {
            queryAndSort.flatMapLatest { (q, s) ->
                Pager(PagingConfig(pageSize = 20)) { ClipboardHelper.queryBeans(q, s) }.flow
            }.collect {
                clipboardBeansAdapter.submitData(it)
            }
        }

        collectionBeansSubmitJob = service.lifecycleScope.launch {
            queryAndSort.flatMapLatest { (q, s) ->
                Pager(PagingConfig(pageSize = 20)) { CollectionHelper.queryBeans(q, s) }.flow
            }.collect {
                collectionBeansAdapter.submitData(it)
            }
        }
    }

    override fun onDetached() {
        exitBatchMode()
        clipboardBeansAdapter.dismissPopupMenu()
        collectionBeansAdapter.dismissPopupMenu()
        statusBarJob?.cancel()
        clipboardBeansSubmitJob?.cancel()
        collectionBeansSubmitJob?.cancel()
    }

    override fun refreshColors() {
        if (!wasAttached) return
        clipboardLayout.refreshColors()
        clipboardLayout.titleUi.refreshColors()
        clipboardLayout.titleUi.tabLayout.reconfigureTabs { tabUi, position ->
            configureTab(tabUi, position)
        }
        clipboardBeansAdapter.refreshColors()
        collectionBeansAdapter.refreshColors()
    }

    override fun onCreateBarView(): View = clipboardLayout.titleUi.root
}
