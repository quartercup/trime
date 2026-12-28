/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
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
        const val EXTRA_TAB = "clip_tag_tab"

        fun launch(context: Context, beanId: Int, returnTab: Int) {
            val intent = Intent(context, ClipTagActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_BEAN_ID, beanId)
                putExtra(EXTRA_TAB, returnTab)
            }
            context.startActivity(intent)
        }
    }

    private val scope: CoroutineScope = MainScope()
    private var beanId: Int = -1
    private var returnTab: Int = 0
    private lateinit var editText: EditText
    private lateinit var existingChipsRow: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes.gravity = Gravity.TOP
        beanId = intent.getIntExtra(EXTRA_BEAN_ID, -1)
        returnTab = intent.getIntExtra(EXTRA_TAB, 0)

        val hintLabel = TextView(this).apply {
            text = "编辑标签（多个标签用逗号或空格分隔）"
            textSize = 13f
        }

        editText = EditText(this).apply {
            hint = "如：工作, 快递, 账号"
            isSingleLine = true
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

        existingChipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(existingChipsRow)
        }

        val cancelBtn = Button(this).apply {
            text = "取消"
            setOnClickListener {
                ClipboardSearchState.requestReopenTab(returnTab)
                finish()
            }
        }
        val saveBtn = Button(this).apply {
            text = "保存"
            setOnClickListener { saveAndClose() }
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(cancelBtn)
            addView(saveBtn)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16)
            setPadding(p, p, p, dp(8))
            addView(hintLabel)
            addView(
                editText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) },
            )
            addView(
                chipScroll,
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
                ).apply { topMargin = dp(8) },
            )
        }

        setContentView(container)
        loadData()
        editText.requestFocus()
        editText.post {
            inputMethodManager.showSoftInput(editText, 0)
        }
    }

    private fun loadData() {
        scope.launch {
            val bean = ClipboardHelper.get(beanId)
            val currentTags = bean?.tagList() ?: emptyList()
            val formatted = currentTags.joinToString(", ")
            editText.setText(formatted)
            editText.setSelection(formatted.length)

            val allTags = ClipboardHelper.getAllTags()
            existingChipsRow.removeAllViews()
            allTags.forEach { tag ->
                val chip = TextView(this@ClipTagActivity).apply {
                    text = "#$tag"
                    textSize = 12.5f
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(12f)
                        setColor(Color.argb(40, 140, 140, 140))
                    }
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
        val formatted = DatabaseBean.formatTagList(DatabaseBean.parseTagString(editText.text?.toString()))
        scope.launch {
            if (beanId >= 0) {
                ClipboardHelper.updateTags(beanId, formatted)
            }
            ClipboardSearchState.requestReopenTab(returnTab)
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
