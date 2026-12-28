/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.osfans.trime.data.db.ClipTimeUtils
import com.osfans.trime.data.db.ClipboardHelper
import com.osfans.trime.data.db.CollectionHelper
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.ime.core.TrimeInputMethodService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import splitties.dimensions.dp
import splitties.systemservices.inputMethodManager
import timber.log.Timber

class ClipEditActivity : Activity() {
    private val scope: CoroutineScope = MainScope()
    private var beanId: Int = -1
    private var clipType: String? = null
    private var returnTab: Int = 0
    private var currentBean: DatabaseBean? = null
    private var navigatingToChild = false
    private var closedCleanly = false

    private lateinit var metaView: TextView
    private lateinit var editText: EditText
    private lateinit var tagsRow: LinearLayout
    private lateinit var inlineTagRow: LinearLayout
    private lateinit var inlineTagInput: EditText
    private lateinit var inlineConfirmBtn: TextView
    private var renamingOldTag: String? = null // null 表示新增标签模式，非 null 表示重命名模式

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipPanelStyle.configureFloatingWindow(this)
        ClipPanelStyle.registerSystemBack(this) { closeAndReturn() }

        val titleView = ClipPanelStyle.makeTitle(this, "预览与编辑")
        metaView = ClipPanelStyle.makeSubLabel(this, "")

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(
                metaView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) },
            )
        }

        editText = ClipPanelStyle.makeEditText(this, "输入剪贴板内容…", singleLine = false).apply {
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            isVerticalScrollBarEnabled = true
            addTextChangedListener(
                object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        updateMetaText(s?.length ?: 0)
                    }
                    override fun afterTextChanged(s: Editable?) {}
                },
            )
        }

        val tagHint = ClipPanelStyle.makeSubLabel(this, "标签预览（点 + 直接添加，长按标签可编辑或删除）")
        tagsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tagScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tagsRow)
        }

        // 内联添加 / 重命名标签输入行
        inlineTagInput = ClipPanelStyle.makeEditText(this, "输入标签名…", singleLine = true).apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    confirmInlineTagAction()
                    true
                } else {
                    false
                }
            }
        }
        inlineConfirmBtn = ClipPanelStyle.makeActionBtn(this, "添加", primary = true).apply {
            setOnClickListener { confirmInlineTagAction() }
        }
        val inlineCancelBtn = ClipPanelStyle.makeActionBtn(this, "取消").apply {
            setOnClickListener {
                renamingOldTag = null
                inlineTagRow.visibility = View.GONE
            }
        }
        inlineTagRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(inlineTagInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                inlineConfirmBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(6)
                },
            )
            addView(
                inlineCancelBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(4)
                },
            )
        }

        val manageTagsBtn = ClipPanelStyle.makeActionBtn(this, "编辑标签").apply {
            setOnClickListener {
                if (beanId >= 0) {
                    navigatingToChild = true
                    ClipTagActivity.launch(
                        this@ClipEditActivity,
                        beanId,
                        returnTab,
                        returnToEditBeanId = beanId,
                    )
                    finish()
                }
            }
        }
        val cancelBtn = ClipPanelStyle.makeActionBtn(this, "取消").apply {
            setOnClickListener { closeAndReturn() }
        }
        val saveBtn = ClipPanelStyle.makeActionBtn(this, "保存", primary = true).apply {
            setOnClickListener { finishEditing() }
        }

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(manageTagsBtn)
            addView(View(this@ClipEditActivity), LinearLayout.LayoutParams(0, 1, 1f))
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
            addView(headerRow)
            addView(
                editText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10) },
            )
            addView(
                tagHint,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10) },
            )
            addView(
                tagScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) },
            )
            addView(
                inlineTagRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
            )
            addView(
                footerRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(12) },
            )
        }

        setContentView(
            ClipPanelStyle.wrapInFloatingCard(this, content) {
                closeAndReturn()
            },
        )
        processIntent(intent)
        editText.requestFocus()
        editText.post { inputMethodManager.showSoftInput(editText, 0) }
    }

    private fun updateMetaText(charCount: Int) {
        val bean = currentBean
        val timePart = bean?.let { ClipTimeUtils.formatConcise(it.time) } ?: ""
        val srcPart = bean?.source?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
        metaView.text = "${charCount}字" + (if (timePart.isNotEmpty()) " · $timePart" else "") + srcPart
    }

    private fun renderTags(bean: DatabaseBean) {
        tagsRow.removeAllViews()

        // 直接添加标签按钮（始终置前）
        val addChip = ClipPanelStyle.makeChip(this, "+ 添加标签").apply {
            setTextColor(ClipPanelStyle.ACCENT)
            setOnClickListener {
                renamingOldTag = null
                inlineTagInput.hint = "输入新标签（逗号/空格可一次添多个）"
                inlineTagInput.setText("")
                inlineConfirmBtn.text = "添加"
                inlineTagRow.visibility = View.VISIBLE
                inlineTagInput.requestFocus()
                inlineTagInput.post { inputMethodManager.showSoftInput(inlineTagInput, 0) }
            }
        }
        tagsRow.addView(
            addChip,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = dp(6) },
        )

        val manual = bean.manualTagList()
        val auto = bean.autoTagList().filterNot { a -> manual.any { it.equals(a, ignoreCase = true) } }
        manual.forEach { tag ->
            val chip = ClipPanelStyle.makeChip(this, "#$tag", active = true).apply {
                setOnLongClickListener { v ->
                    showTagPopup(v, tag, isAuto = false)
                    true
                }
            }
            tagsRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(6) },
            )
        }
        auto.forEach { tag ->
            val chip = ClipPanelStyle.makeChip(this, "·#$tag", subtle = true).apply {
                setOnLongClickListener { v ->
                    showTagPopup(v, tag, isAuto = true)
                    true
                }
            }
            tagsRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(6) },
            )
        }
    }

    private fun showTagPopup(anchor: View, tag: String, isAuto: Boolean) {
        val popup = PopupMenu(this, anchor)
        if (!isAuto) {
            popup.menu.add("编辑标签名").setOnMenuItemClickListener {
                renamingOldTag = tag
                inlineTagInput.hint = "输入新标签名…"
                inlineTagInput.setText(tag)
                inlineTagInput.setSelection(tag.length)
                inlineConfirmBtn.text = "确定"
                inlineTagRow.visibility = View.VISIBLE
                inlineTagInput.requestFocus()
                inlineTagInput.post { inputMethodManager.showSoftInput(inlineTagInput, 0) }
                true
            }
        } else {
            popup.menu.add("管理自动标签规则").setOnMenuItemClickListener {
                navigatingToChild = true
                ClipAutoTagRulesActivity.launch(this, returnTab, returnToEditBeanId = beanId)
                finish()
                true
            }
        }
        popup.menu.add("删除标签").setOnMenuItemClickListener {
            scope.launch {
                ClipboardHelper.removeTagFromItem(beanId, tag, isAuto = isAuto)
                reloadBeanTags()
            }
            true
        }
        popup.show()
    }

    private fun confirmInlineTagAction() {
        val raw = inlineTagInput.text?.toString()?.trim() ?: return
        if (raw.isEmpty() || beanId < 0) return
        val old = renamingOldTag
        scope.launch {
            if (old != null) {
                ClipboardHelper.renameManualTagOnItem(beanId, old, raw)
            } else {
                val parsed = DatabaseBean.parseTagString(raw)
                if (parsed.isNotEmpty()) {
                    ClipboardHelper.addManualTagsToIds(listOf(beanId), parsed)
                }
            }
            renamingOldTag = null
            inlineTagInput.setText("")
            inlineTagRow.visibility = View.GONE
            reloadBeanTags()
        }
    }

    private suspend fun reloadBeanTags() {
        val updated = ClipboardHelper.get(beanId) ?: return
        currentBean = updated
        renderTags(updated)
    }

    private fun finishEditing() {
        val str = editText.editableText.toString()
        scope.launch {
            when (clipType) {
                FROM_CLIPBOARD -> ClipboardHelper.updateText(beanId, str)
                FROM_COLLECTION -> CollectionHelper.updateText(beanId, str)
                else -> {}
            }
            closeAndReturn()
        }
    }

    private fun closeAndReturn() {
        if (closedCleanly) return
        closedCleanly = true
        if (clipType == FROM_CLIPBOARD) {
            ClipboardSearchState.requestReopenTab(returnTab, focusBeanId = beanId)
            TrimeInputMethodService.notifySubActivityClosed()
        }
        finish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        closeAndReturn()
    }

    private fun setBean(bean: DatabaseBean) {
        currentBean = bean
        beanId = bean.id
        val txt = bean.text ?: ""
        editText.setText(txt)
        editText.setSelection(txt.length)
        updateMetaText(txt.length)
        renderTags(bean)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        navigatingToChild = false
        closedCleanly = false
        processIntent(intent)
    }

    private fun processIntent(intent: Intent) {
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)
        scope.launch {
            intent.run {
                val clipType = intent.getStringExtra(CLIP_TYPE) ?: return@launch
                val beanId = getIntExtra(BEAN_ID, -1)
                Timber.d("processIntent: id=$beanId, type=$clipType")
                when (clipType) {
                    FROM_CLIPBOARD -> ClipboardHelper.get(beanId)
                    FROM_COLLECTION -> CollectionHelper.get(beanId)
                    else -> null
                }?.also {
                    this@ClipEditActivity.clipType = clipType
                    setBean(it)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!navigatingToChild && !closedCleanly) {
            closeAndReturn()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        const val BEAN_ID = "id"
        const val CLIP_TYPE = "clip_type"
        const val EXTRA_TAB = "clip_edit_tab"
        const val FROM_CLIPBOARD = "from_clipboard"
        const val FROM_COLLECTION = "from_collection"

        fun launchClipboard(context: Context, beanId: Int, returnTab: Int) {
            val intent = Intent(context, ClipEditActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(BEAN_ID, beanId)
                putExtra(CLIP_TYPE, FROM_CLIPBOARD)
                putExtra(EXTRA_TAB, returnTab)
            }
            context.startActivity(intent)
        }
    }
}
