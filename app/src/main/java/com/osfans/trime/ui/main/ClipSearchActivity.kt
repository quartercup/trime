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
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import kotlinx.coroutines.flow.MutableStateFlow
import splitties.dimensions.dp
import splitties.systemservices.inputMethodManager

object ClipboardSearchState {
    val query = MutableStateFlow("")

    @Volatile
    private var pendingReopenTab: Int? = null

    fun requestReopenTab(tab: Int) {
        pendingReopenTab = tab
    }

    fun consumeReopenTab(): Int? {
        val tab = pendingReopenTab
        pendingReopenTab = null
        return tab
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
    }

    private lateinit var editText: EditText
    private var returnTab: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes.gravity = Gravity.TOP
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)
        val initialQuery = intent.getStringExtra(EXTRA_QUERY) ?: ""

        editText = EditText(this).apply {
            hint = "输入关键词查找剪贴板…"
            setText(initialQuery)
            setSelection(initialQuery.length)
            isSingleLine = true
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

        val clearBtn = Button(this).apply {
            text = "清空"
            setOnClickListener {
                ClipboardSearchState.query.value = ""
                ClipboardSearchState.requestReopenTab(returnTab)
                finish()
            }
        }

        val searchBtn = Button(this).apply {
            text = "查找"
            setOnClickListener { applyAndClose() }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(clearBtn)
            addView(searchBtn)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16)
            setPadding(p, p, p, dp(8))
            addView(
                editText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                btnRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        setContentView(container)
        editText.requestFocus()
        editText.post {
            inputMethodManager.showSoftInput(editText, 0)
        }
    }

    private fun applyAndClose() {
        ClipboardSearchState.query.value = editText.text?.toString()?.trim() ?: ""
        ClipboardSearchState.requestReopenTab(returnTab)
        finish()
    }

    override fun onStop() {
        super.onStop()
        finish()
    }
}
