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
import com.osfans.trime.data.db.ClipTimeUtils
import com.osfans.trime.ime.core.TrimeInputMethodService
import kotlinx.coroutines.flow.MutableStateFlow
import splitties.dimensions.dp
import splitties.systemservices.inputMethodManager

object ClipboardSearchState {
    data class TimeFilter(
        val startMs: Long? = null,
        val endMs: Long? = null,
        val label: String = "",
    )

    val query = MutableStateFlow("")
    val timeFilter = MutableStateFlow(TimeFilter())

    @Volatile
    private var pendingReopenTab: Int? = null

    @Volatile
    private var pendingFocusBeanId: Int = -1

    @Volatile
    private var pendingPasteText: String? = null

    fun clearTimeFilter() {
        timeFilter.value = TimeFilter()
    }

    fun hasPendingReopen(): Boolean = pendingReopenTab != null

    fun requestReopenTab(tab: Int, focusBeanId: Int = -1) {
        pendingReopenTab = tab
        pendingFocusBeanId = focusBeanId
    }

    fun consumeReopenRequest(): Pair<Int, Int>? {
        val tab = pendingReopenTab ?: return null
        val focus = pendingFocusBeanId
        pendingReopenTab = null
        pendingFocusBeanId = -1
        return tab to focus
    }

    fun setPendingPasteText(text: String) {
        pendingPasteText = text
    }

    fun consumePendingPasteText(): String? {
        val t = pendingPasteText
        pendingPasteText = null
        return t
    }

    fun launch(context: Context, tab: Int) {
        val intent = Intent(context, ClipSearchActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(ClipSearchActivity.EXTRA_TAB, tab)
            putExtra(ClipSearchActivity.EXTRA_QUERY, query.value)
        }
        context.startActivity(intent)
    }
}

class ClipSearchActivity : Activity() {
    companion object {
        const val EXTRA_TAB = "clip_search_tab"
        const val EXTRA_QUERY = "clip_search_query"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }

    private lateinit var editText: EditText
    private lateinit var startInput: EditText
    private lateinit var endInput: EditText
    private lateinit var presetRow: LinearLayout
    private var returnTab: Int = 0
    private var selectedPreset: Int = 0
    private var closedCleanly = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipPanelStyle.configureFloatingWindow(this)
        ClipPanelStyle.registerSystemBack(this) { closeAndReturnToClipboard() }
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)
        val initialQuery = intent.getStringExtra(EXTRA_QUERY) ?: ""

        val title = ClipPanelStyle.makeTitle(this, "查找剪贴板")
        val hintSub = ClipPanelStyle.makeSubLabel(
            this,
            "支持模糊关键词、#标签、具体时间(12/28、14:35、Mon)或范围(12/20..12/28)",
        )

        editText = ClipPanelStyle.makeEditText(this, "输入关键词 / #标签 / 日期…", singleLine = true).apply {
            setText(initialQuery)
            setSelection(initialQuery.length)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    applyAndClose()
                    true
                } else {
                    false
                }
            }
        }

        val timeTitle = ClipPanelStyle.makeSubLabel(this, "按时间筛选")
        presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val presetScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(presetRow)
        }

        startInput = ClipPanelStyle.makeEditText(this, "起始(如 12/20)", singleLine = true)
        endInput = ClipPanelStyle.makeEditText(this, "结束(如 12/28)", singleLine = true)
        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(startInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                ClipPanelStyle.makeSubLabel(this@ClipSearchActivity, " ~ ").apply {
                    setPadding(dp(4), 0, dp(4), 0)
                },
            )
            addView(endInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }

        rebuildPresets()

        val clearBtn = ClipPanelStyle.makeActionBtn(this, "清空").apply {
            setOnClickListener {
                ClipboardSearchState.query.value = ""
                ClipboardSearchState.clearTimeFilter()
                closeAndReturnToClipboard()
            }
        }
        val cancelBtn = ClipPanelStyle.makeActionBtn(this, "取消").apply {
            setOnClickListener { closeAndReturnToClipboard() }
        }
        val searchBtn = ClipPanelStyle.makeActionBtn(this, "查找", primary = true).apply {
            setOnClickListener { applyAndClose() }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(clearBtn)
            addView(View(this@ClipSearchActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(cancelBtn)
            addView(
                searchBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(8)
                },
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(
                hintSub,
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
                timeTitle,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10) },
            )
            addView(
                presetScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) },
            )
            addView(
                rangeRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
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
                closeAndReturnToClipboard()
            },
        )
        editText.requestFocus()
        editText.post { inputMethodManager.showSoftInput(editText, 0) }
    }

    private fun rebuildPresets() {
        presetRow.removeAllViews()
        val labels = listOf("不限", "今天", "昨天", "近7天", "近30天")
        labels.forEachIndexed { idx, label ->
            val chip = ClipPanelStyle.makeChip(this, label, active = selectedPreset == idx).apply {
                setOnClickListener {
                    selectedPreset = idx
                    startInput.setText("")
                    endInput.setText("")
                    rebuildPresets()
                }
            }
            presetRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(6) },
            )
        }
    }

    private fun applyAndClose() {
        val q = editText.text?.toString()?.trim() ?: ""
        ClipboardSearchState.query.value = q

        val now = System.currentTimeMillis()
        val sText = startInput.text?.toString()?.trim() ?: ""
        val eText = endInput.text?.toString()?.trim() ?: ""

        val tf = when {
            sText.isNotEmpty() || eText.isNotEmpty() -> {
                val sMs = ClipTimeUtils.parseDateOrTimeBound(sText, isEnd = false, nowMs = now)
                val eMs = ClipTimeUtils.parseDateOrTimeBound(eText, isEnd = true, nowMs = now)
                val lbl = when {
                    sText.isNotEmpty() && eText.isNotEmpty() -> "$sText~$eText"
                    sText.isNotEmpty() -> "${sText}起"
                    else -> "至$eText"
                }
                ClipboardSearchState.TimeFilter(sMs, eMs, lbl)
            }
            selectedPreset == 1 -> ClipboardSearchState.TimeFilter(
                ClipTimeUtils.startOfToday(now),
                ClipTimeUtils.endOfToday(now),
                "今天",
            )
            selectedPreset == 2 -> ClipboardSearchState.TimeFilter(
                ClipTimeUtils.parseDateOrTimeBound("昨天", isEnd = false, nowMs = now),
                ClipTimeUtils.parseDateOrTimeBound("昨天", isEnd = true, nowMs = now),
                "昨天",
            )
            selectedPreset == 3 -> ClipboardSearchState.TimeFilter(
                now - 7L * DAY_MS,
                null,
                "近7天",
            )
            selectedPreset == 4 -> ClipboardSearchState.TimeFilter(
                now - 30L * DAY_MS,
                null,
                "近30天",
            )
            else -> ClipboardSearchState.TimeFilter()
        }
        ClipboardSearchState.timeFilter.value = tf
        closeAndReturnToClipboard()
    }

    private fun closeAndReturnToClipboard() {
        if (closedCleanly) return
        closedCleanly = true
        ClipboardSearchState.requestReopenTab(returnTab)
        TrimeInputMethodService.notifySubActivityClosed()
        finish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        closeAndReturnToClipboard()
    }

    override fun onStop() {
        super.onStop()
        if (!closedCleanly) {
            closeAndReturnToClipboard()
        }
    }
}
