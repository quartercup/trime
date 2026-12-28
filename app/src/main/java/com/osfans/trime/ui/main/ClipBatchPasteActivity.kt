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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.osfans.trime.data.db.ClipboardHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import splitties.dimensions.dp
import splitties.systemservices.inputMethodManager

class ClipBatchPasteActivity : Activity() {
    companion object {
        const val EXTRA_BEAN_IDS = "batch_paste_ids"
        const val EXTRA_TAB = "batch_paste_tab"

        fun launch(context: Context, ids: IntArray, returnTab: Int) {
            val intent = Intent(context, ClipBatchPasteActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_BEAN_IDS, ids)
                putExtra(EXTRA_TAB, returnTab)
            }
            context.startActivity(intent)
        }
    }

    private val scope: CoroutineScope = MainScope()
    private var returnTab: Int = 0
    private var texts: List<String> = emptyList()
    private var closedCleanly = false

    private lateinit var sepInput: EditText
    private lateinit var regexPatternInput: EditText
    private lateinit var regexReplaceInput: EditText
    private lateinit var previewView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipPanelStyle.configureFloatingWindow(this)
        ClipPanelStyle.registerSystemBack(this) { closeAndReturn() }
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)
        val ids = intent.getIntArrayExtra(EXTRA_BEAN_IDS)?.toList() ?: emptyList()

        val title = ClipPanelStyle.makeTitle(this, "批量粘贴（自定义分隔符 / 正则）")
        val sepLabel = ClipPanelStyle.makeSubLabel(this, "分隔符（支持 \\n 换行、\\t 制表符、空格或任意字符）")
        sepInput = ClipPanelStyle.makeEditText(this, "如：\\n 或 , 或 |", singleLine = true).apply {
            setText("\\n")
        }

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            listOf("空格" to " ", "换行" to "\\n", "逗号" to ", ", "分号" to "; ", "无" to "").forEach { (lbl, v) ->
                val chip = ClipPanelStyle.makeChip(this@ClipBatchPasteActivity, lbl).apply {
                    setOnClickListener {
                        sepInput.setText(v)
                        sepInput.setSelection(v.length)
                        updatePreview()
                    }
                }
                addView(
                    chip,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { rightMargin = dp(6) },
                )
            }
        }

        val regexLabel = ClipPanelStyle.makeSubLabel(this, "单条正则替换（可选，粘贴前对每条内容执行替换）")
        regexPatternInput = ClipPanelStyle.makeEditText(this, "匹配正则（留空跳过）", singleLine = true)
        regexReplaceInput = ClipPanelStyle.makeEditText(this, "替换为（支持 $1 等分组）", singleLine = true)
        val regexRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(regexPatternInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                regexReplaceInput,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = dp(6)
                },
            )
        }

        val previewLabel = ClipPanelStyle.makeSubLabel(this, "实时预览：")
        previewView = TextView(this).apply {
            textSize = 12.5f
            maxLines = 4
            setTextColor(ClipPanelStyle.TEXT_SECONDARY)
            background = ClipPanelStyle.roundBg(this@ClipBatchPasteActivity, ClipPanelStyle.BG_SURFACE, 4f, ClipPanelStyle.BORDER)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updatePreview()
            }
            override fun afterTextChanged(s: Editable?) {}
        }
        sepInput.addTextChangedListener(watcher)
        regexPatternInput.addTextChangedListener(watcher)
        regexReplaceInput.addTextChangedListener(watcher)

        val cancelBtn = ClipPanelStyle.makeActionBtn(this, "取消").apply {
            setOnClickListener { closeAndReturn() }
        }
        val pasteBtn = ClipPanelStyle.makeActionBtn(this, "立即粘贴", primary = true).apply {
            setOnClickListener {
                val result = buildOutput()
                if (result.isNotEmpty()) {
                    ClipboardSearchState.setPendingPasteText(result)
                }
                closeAndReturn()
            }
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(cancelBtn)
            addView(
                pasteBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(8)
                },
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(
                sepLabel,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                },
            )
            addView(
                sepInput,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                },
            )
            addView(
                quickRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6)
                },
            )
            addView(
                regexLabel,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                },
            )
            addView(
                regexRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                },
            )
            addView(
                previewLabel,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                },
            )
            addView(
                previewView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                },
            )
            addView(
                btnRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                },
            )
        }

        setContentView(
            ClipPanelStyle.wrapInFloatingCard(this, content) {
                closeAndReturn()
            },
        )

        scope.launch {
            val beans = ClipboardHelper.getByIds(ids)
            val byId = beans.associateBy { it.id }
            texts = ids.mapNotNull { byId[it]?.text }
            updatePreview()
        }
        sepInput.requestFocus()
        sepInput.post { inputMethodManager.showSoftInput(sepInput, 0) }
    }

    private fun unescape(raw: String): String = raw
        .replace("\\n", "\n")
        .replace("\\t", "\t")
        .replace("\\r", "\r")

    private fun buildOutput(): String {
        val sep = unescape(sepInput.text?.toString() ?: "")
        val pat = regexPatternInput.text?.toString() ?: ""
        val rep = unescape(regexReplaceInput.text?.toString() ?: "")
        val transformed = if (pat.isNotEmpty()) {
            try {
                val regex = Regex(pat)
                texts.map { regex.replace(it, rep) }
            } catch (_: Exception) {
                texts
            }
        } else {
            texts
        }
        return transformed.joinToString(sep)
    }

    private fun updatePreview() {
        val out = buildOutput()
        previewView.text = if (out.isEmpty()) "（无内容）" else out.take(240)
    }

    private fun closeAndReturn() {
        if (closedCleanly) return
        closedCleanly = true
        ClipboardSearchState.requestReopenTab(returnTab)
        com.osfans.trime.ime.core.TrimeInputMethodService.notifySubActivityClosed()
        finish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        closeAndReturn()
    }

    override fun onStop() {
        super.onStop()
        if (!closedCleanly) {
            closeAndReturn()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
