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

        fun launch(context: Context, beanId: Int, returnTab: Int) {
            val intent = Intent(context, ClipTagActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_BEAN_ID, beanId)
                putExtra(EXTRA_TAB, returnTab)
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
    private lateinit var editText: EditText
    private lateinit var autoTagInfo: TextView
    private lateinit var existingChipsRow: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipPanelStyle.configureFloatingWindow(this)
        beanId = intent.getIntExtra(EXTRA_BEAN_ID, -1)
        batchBeanIds = intent.getIntArrayExtra(EXTRA_BEAN_IDS)
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)

        val isBatch = batchBeanIds != null && batchBeanIds!!.isNotEmpty()
        val title = ClipPanelStyle.makeTitle(
            this,
            if (isBatch) "批量添加标签（已选 ${batchBeanIds!!.size} 条）" else "管理手动标签",
        )
        val hintLabel = ClipPanelStyle.makeSubLabel(
            this,
            if (isBatch) "输入的标签将追加到所有选中条目（多个用逗号或空格分隔）" else "手动标签与自动标签分离，不会互相覆盖（多个用逗号或空格分隔）",
        )

        editText = ClipPanelStyle.makeEditText(this, "如：工作, 快递, 账号", singleLine = true).apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    saveAndClose()
                    true
                } else {
                    false
                }
            }
        }

        autoTagInfo = ClipPanelStyle.makeSubLabel(this, "").apply {
            visibility = View.GONE
        }

        val quickLabel = ClipPanelStyle.makeSubLabel(this, "点击已有标签快速添加/切换：")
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
                ClipAutoTagRulesActivity.launch(this@ClipTagActivity, returnTab)
                finish()
            }
        }
        val cancelBtn = ClipPanelStyle.makeActionBtn(this, "取消").apply {
            setOnClickListener {
                ClipboardSearchState.requestReopenTab(returnTab, focusBeanId = beanId)
                finish()
            }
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
                editText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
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
                ).apply { topMargin = dp(10) },
            )
            addView(
                chipScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) },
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
                ClipboardSearchState.requestReopenTab(returnTab, focusBeanId = beanId)
                finish()
            },
        )
        loadData()
        editText.requestFocus()
        editText.post { inputMethodManager.showSoftInput(editText, 0) }
    }

    private fun loadData() {
        scope.launch {
            if (batchBeanIds == null && beanId >= 0) {
                val bean = ClipboardHelper.get(beanId)
                val manualTags = bean?.manualTagList() ?: emptyList()
                val formatted = manualTags.joinToString(", ")
                editText.setText(formatted)
                editText.setSelection(formatted.length)

                val autoTags = bean?.autoTagList() ?: emptyList()
                if (autoTags.isNotEmpty()) {
                    autoTagInfo.text = "自动标签（独立保存）：" + autoTags.joinToString(" ") { "#$it" }
                    autoTagInfo.visibility = View.VISIBLE
                }
            }

            val allTags = ClipboardHelper.getAllTags()
            existingChipsRow.removeAllViews()
            allTags.forEach { tag ->
                val chip = ClipPanelStyle.makeChip(this@ClipTagActivity, "#$tag").apply {
                    setOnClickListener {
                        val cur = DatabaseBean.parseTagString(editText.text?.toString()).toMutableList()
                        if (cur.any { it.equals(tag, ignoreCase = true) }) {
                            cur.removeAll { it.equals(tag, ignoreCase = true) }
                        } else {
                            cur.add(tag)
                        }
                        val next = cur.joinToString(", ")
                        editText.setText(next)
                        editText.setSelection(next.length)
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

    private fun saveAndClose() {
        val parsed = DatabaseBean.parseTagString(editText.text?.toString())
        scope.launch {
            val batch = batchBeanIds
            if (batch != null && batch.isNotEmpty()) {
                ClipboardHelper.addManualTagsToIds(batch.toList(), parsed)
            } else if (beanId >= 0) {
                ClipboardHelper.updateManualTags(beanId, parsed)
            }
            ClipboardSearchState.requestReopenTab(returnTab, focusBeanId = beanId)
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
