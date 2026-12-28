/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.osfans.trime.data.db.ClipboardHelper
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.ime.core.TrimeInputMethodService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import splitties.dimensions.dp
import splitties.systemservices.inputMethodManager

class ClipTagActivity : Activity() {
    companion object {
        const val EXTRA_BEAN_ID = "clip_tag_bean_id"
        const val EXTRA_BEAN_IDS = "clip_tag_bean_ids"
        const val EXTRA_TAB = "clip_tag_tab"
        const val EXTRA_RETURN_TO_EDIT_ID = "clip_tag_return_edit_id"

        fun launch(
            context: Context,
            beanId: Int,
            returnTab: Int,
            returnToEditBeanId: Int = -1,
        ) {
            val intent = Intent(context, ClipTagActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_BEAN_ID, beanId)
                putExtra(EXTRA_TAB, returnTab)
                putExtra(EXTRA_RETURN_TO_EDIT_ID, returnToEditBeanId)
            }
            context.startActivity(intent)
        }

        fun launchBatch(context: Context, beanIds: IntArray, returnTab: Int) {
            val intent = Intent(context, ClipTagActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_BEAN_IDS, beanIds)
                putExtra(EXTRA_TAB, returnTab)
            }
            context.startActivity(intent)
        }
    }

    private val scope: CoroutineScope = MainScope()
    private var beanId: Int = -1
    private var batchBeanIds: IntArray? = null
    private var returnTab: Int = 0
    private var returnToEditBeanId: Int = -1
    private var navigatingToChild = false
    private var closedCleanly = false

    private val selectedTags = mutableListOf<String>()
    private var allExistingTags: List<String> = emptyList()

    private lateinit var newTagInput: EditText
    private lateinit var selectedChipsRow: LinearLayout
    private lateinit var autoTagInfo: TextView
    private lateinit var existingChipsRow: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipPanelStyle.configureFloatingWindow(this)
        ClipPanelStyle.registerSystemBack(this) { closeAndReturnToParent() }

        beanId = intent.getIntExtra(EXTRA_BEAN_ID, -1)
        batchBeanIds = intent.getIntArrayExtra(EXTRA_BEAN_IDS)
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)
        returnToEditBeanId = intent.getIntExtra(EXTRA_RETURN_TO_EDIT_ID, -1)

        val isBatch = batchBeanIds != null && batchBeanIds!!.isNotEmpty()
        val title = ClipPanelStyle.makeTitle(
            this,
            if (isBatch) "批量添加标签（已选 ${batchBeanIds!!.size} 条）" else "管理手动标签",
        )
        val hintLabel = ClipPanelStyle.makeSubLabel(
            this,
            if (isBatch) "输入新标签点「+ 添加」或点下方已有标签" else "手动标签与自动标签分离，绝不互相覆盖",
        )

        newTagInput = ClipPanelStyle.makeEditText(this, "输入新标签名…", singleLine = true).apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    addTypedTags()
                    true
                } else {
                    false
                }
            }
        }
        val addTagBtn = ClipPanelStyle.makeActionBtn(this, "+ 添加", primary = true).apply {
            setOnClickListener { addTypedTags() }
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(newTagInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                addTagBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(6)
                },
            )
        }

        val selectedLabel = ClipPanelStyle.makeSubLabel(this, "已选手动标签（点击可移除）：")
        selectedChipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val selectedScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(selectedChipsRow)
        }

        autoTagInfo = ClipPanelStyle.makeSubLabel(this, "").apply {
            visibility = View.GONE
        }

        val quickLabel = ClipPanelStyle.makeSubLabel(this, "已有标签（点击添加/切换）：")
        existingChipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(existingChipsRow)
        }

        val rulesBtn = ClipPanelStyle.makeActionBtn(this, "自动规则").apply {
            setOnClickListener {
                navigatingToChild = true
                ClipAutoTagRulesActivity.launch(this@ClipTagActivity, returnTab, returnToEditBeanId = returnToEditBeanId)
                finish()
            }
        }
        val cancelBtn = ClipPanelStyle.makeActionBtn(this, "取消").apply {
            setOnClickListener { closeAndReturnToParent() }
        }
        val saveBtn = ClipPanelStyle.makeActionBtn(this, "保存", primary = true).apply {
            setOnClickListener { saveAndClose() }
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(rulesBtn)
            addView(View(this@ClipTagActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(cancelBtn)
            addView(
                saveBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(8)
                },
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(
                hintLabel,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(3) },
            )
            addView(
                inputRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
            )
            addView(
                selectedLabel,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
            )
            addView(
                selectedScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(4) },
            )
            addView(
                autoTagInfo,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) },
            )
            addView(
                quickLabel,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
            )
            addView(
                chipScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(4) },
            )
            addView(
                btnRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(12) },
            )
        }

        setContentView(
            ClipPanelStyle.wrapInFloatingCard(this, content) {
                closeAndReturnToParent()
            },
        )
        loadData()
        newTagInput.requestFocus()
        newTagInput.post { inputMethodManager.showSoftInput(newTagInput, 0) }
    }

    private fun addTypedTags() {
        val raw = newTagInput.text?.toString() ?: ""
        val parsed = DatabaseBean.parseTagString(raw)
        if (parsed.isEmpty()) return
        parsed.forEach { t ->
            if (selectedTags.none { it.equals(t, ignoreCase = true) }) {
                selectedTags.add(t)
            }
        }
        newTagInput.setText("")
        renderChips()
    }

    private fun renderChips() {
        selectedChipsRow.removeAllViews()
        if (selectedTags.isEmpty()) {
            selectedChipsRow.addView(ClipPanelStyle.makeSubLabel(this, "（尚未选择标签）"))
        } else {
            selectedTags.forEach { tag ->
                val chip = ClipPanelStyle.makeChip(this, "#$tag ✕", active = true).apply {
                    setOnClickListener {
                        selectedTags.removeAll { it.equals(tag, ignoreCase = true) }
                        renderChips()
                    }
                }
                selectedChipsRow.addView(
                    chip,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { rightMargin = dp(6) },
                )
            }
        }

        existingChipsRow.removeAllViews()
        if (allExistingTags.isEmpty()) {
            existingChipsRow.addView(ClipPanelStyle.makeSubLabel(this, "（暂无历史标签）"))
        } else {
            allExistingTags.forEach { tag ->
                val isSelected = selectedTags.any { it.equals(tag, ignoreCase = true) }
                val chip = ClipPanelStyle.makeChip(this, "#$tag", active = isSelected).apply {
                    setOnClickListener {
                        if (isSelected) {
                            selectedTags.removeAll { it.equals(tag, ignoreCase = true) }
                        } else {
                            selectedTags.add(tag)
                        }
                        renderChips()
                    }
                }
                existingChipsRow.addView(
                    chip,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { rightMargin = dp(6) },
                )
            }
        }
    }

    private fun loadData() {
        scope.launch {
            if (batchBeanIds == null && beanId >= 0) {
                val bean = ClipboardHelper.get(beanId)
                selectedTags.clear()
                selectedTags.addAll(bean?.manualTagList() ?: emptyList())

                val autoTags = bean?.autoTagList() ?: emptyList()
                if (autoTags.isNotEmpty()) {
                    autoTagInfo.text = "自动标签（独立保存）：" + autoTags.joinToString(" ") { "#$it" }
                    autoTagInfo.visibility = View.VISIBLE
                }
            }
            allExistingTags = ClipboardHelper.getAllTags()
            renderChips()
        }
    }

    private fun saveAndClose() {
        addTypedTags()
        val finalTags = selectedTags.toList()
        scope.launch {
            val batch = batchBeanIds
            if (batch != null && batch.isNotEmpty()) {
                ClipboardHelper.addManualTagsToIds(batch.toList(), finalTags)
            } else if (beanId >= 0) {
                ClipboardHelper.updateManualTags(beanId, finalTags)
            }
            closeAndReturnToParent()
        }
    }

    private fun closeAndReturnToParent() {
        if (closedCleanly) return
        closedCleanly = true
        if (returnToEditBeanId >= 0) {
            navigatingToChild = true
            ClipEditActivity.launchClipboard(this, returnToEditBeanId, returnTab)
        } else {
            ClipboardSearchState.requestReopenTab(returnTab, focusBeanId = beanId)
            TrimeInputMethodService.notifySubActivityClosed()
        }
        finish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        closeAndReturnToParent()
    }

    override fun onStop() {
        super.onStop()
        if (!navigatingToChild && !closedCleanly) {
            closeAndReturnToParent()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
