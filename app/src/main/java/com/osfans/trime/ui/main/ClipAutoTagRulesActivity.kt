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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.osfans.trime.data.db.AutoTagRule
import com.osfans.trime.data.db.AutoTagRuleManager
import com.osfans.trime.data.db.ClipboardHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import splitties.dimensions.dp

class ClipAutoTagRulesActivity : Activity() {
    companion object {
        const val EXTRA_TAB = "auto_tag_rules_tab"
        const val EXTRA_RETURN_TO_EDIT_ID = "auto_tag_return_edit_id"

        fun launch(context: Context, returnTab: Int, returnToEditBeanId: Int = -1) {
            val intent = Intent(context, ClipAutoTagRulesActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_TAB, returnTab)
                putExtra(EXTRA_RETURN_TO_EDIT_ID, returnToEditBeanId)
            }
            context.startActivity(intent)
        }
    }

    private val scope: CoroutineScope = MainScope()
    private var returnTab: Int = 1
    private var returnToEditBeanId: Int = -1
    private var closedCleanly = false
    private var rules: MutableList<AutoTagRule> = mutableListOf()
    private var editingRuleId: String? = null

    private lateinit var rulesContainer: LinearLayout
    private lateinit var tagInput: EditText
    private lateinit var regexInput: EditText
    private lateinit var sourceInput: EditText
    private lateinit var formSaveBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipPanelStyle.configureFloatingWindow(this)
        ClipPanelStyle.registerSystemBack(this) { closeAndReturn() }
        returnTab = intent.getIntExtra(EXTRA_TAB, 1)
        returnToEditBeanId = intent.getIntExtra(EXTRA_RETURN_TO_EDIT_ID, -1)
        AutoTagRuleManager.init(this)
        rules = AutoTagRuleManager.loadRules().toMutableList()

        val title = ClipPanelStyle.makeTitle(this, "自动标签规则（正则 + 来源）")
        val sub = ClipPanelStyle.makeSubLabel(
            this,
            "自动规则仅写入 auto_tags，绝不覆盖手动标签",
        )

        val reapplyBtn = ClipPanelStyle.makeActionBtn(this, "重跑全部历史", primary = true).apply {
            setOnClickListener {
                scope.launch {
                    val count = ClipboardHelper.reapplyAutoTagsToAll()
                    Toast.makeText(this@ClipAutoTagRulesActivity, "已更新 $count 条记录的自动标签", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val resetBtn = ClipPanelStyle.makeActionBtn(this, "恢复默认").apply {
            setOnClickListener {
                rules = AutoTagRuleManager.resetDefaults().toMutableList()
                clearForm()
                renderRules()
            }
        }
        val topActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(reapplyBtn)
            addView(
                resetBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(8)
                },
            )
        }

        rulesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val rulesScroll = ScrollView(this).apply {
            addView(rulesContainer)
        }

        val formTitle = ClipPanelStyle.makeSubLabel(this, "新增 / 编辑规则（正则与来源可任填一项或同时满足）")
        tagInput = ClipPanelStyle.makeEditText(this, "标签名（如：链接 / 微信 / 验证码）", singleLine = true)
        regexInput = ClipPanelStyle.makeEditText(this, "内容正则（留空则不限内容）", singleLine = true)
        sourceInput = ClipPanelStyle.makeEditText(this, "来源包名或关键词（如 com.tencent.mm，留空不限）", singleLine = true)

        formSaveBtn = ClipPanelStyle.makeActionBtn(this, "添加规则", primary = true).apply {
            setOnClickListener { saveFormRule() }
        }
        val clearFormBtn = ClipPanelStyle.makeActionBtn(this, "清空表单").apply {
            setOnClickListener { clearForm() }
        }
        val doneBtn = ClipPanelStyle.makeActionBtn(this, "完成").apply {
            setOnClickListener { closeAndReturn() }
        }
        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(formSaveBtn)
            addView(
                clearFormBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(6)
                },
            )
            addView(View(this@ClipAutoTagRulesActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(doneBtn)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(
                sub,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(2)
                },
            )
            addView(
                topActions,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                },
            )
            addView(
                rulesScroll,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)).apply {
                    topMargin = dp(8)
                },
            )
            addView(
                formTitle,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                },
            )
            addView(
                tagInput,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5)
                },
            )
            addView(
                regexInput,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5)
                },
            )
            addView(
                sourceInput,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5)
                },
            )
            addView(
                footerRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                },
            )
        }

        setContentView(
            ClipPanelStyle.wrapInFloatingCard(this, content) {
                closeAndReturn()
            },
        )
        renderRules()
    }

    private fun renderRules() {
        rulesContainer.removeAllViews()
        rules.forEachIndexed { idx, rule ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ClipPanelStyle.roundBg(this@ClipAutoTagRulesActivity, ClipPanelStyle.BG_SURFACE, 4f, ClipPanelStyle.BORDER)
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val header = TextView(this@ClipAutoTagRulesActivity).apply {
                    text = "#${rule.tag}" + if (rule.enabled) "" else "（已停用）"
                    textSize = 13f
                    setTextColor(if (rule.enabled) ClipPanelStyle.TEXT_PRIMARY else ClipPanelStyle.TEXT_SECONDARY)
                }
                val detail = TextView(this@ClipAutoTagRulesActivity).apply {
                    val parts = buildList {
                        if (rule.regex.isNotBlank()) add("正则: ${rule.regex}")
                        if (rule.sourcePattern.isNotBlank()) add("来源: ${rule.sourcePattern}")
                    }
                    text = parts.joinToString(" | ")
                    textSize = 11f
                    maxLines = 2
                    setTextColor(ClipPanelStyle.TEXT_SECONDARY)
                }
                addView(header)
                addView(detail)
            }

            val toggleChip = ClipPanelStyle.makeChip(
                this,
                if (rule.enabled) "开" else "关",
                active = rule.enabled,
            ).apply {
                setOnClickListener {
                    rules[idx] = rule.copy(enabled = !rule.enabled)
                    AutoTagRuleManager.saveRules(rules)
                    renderRules()
                }
            }

            val editChip = ClipPanelStyle.makeChip(this, "改").apply {
                setOnClickListener {
                    editingRuleId = rule.id
                    tagInput.setText(rule.tag)
                    regexInput.setText(rule.regex)
                    sourceInput.setText(rule.sourcePattern)
                    formSaveBtn.text = "保存修改"
                }
            }

            val delChip = ClipPanelStyle.makeChip(this, "删", subtle = true).apply {
                setTextColor(ClipPanelStyle.DANGER)
                setOnClickListener {
                    rules.removeAt(idx)
                    AutoTagRuleManager.saveRules(rules)
                    if (editingRuleId == rule.id) clearForm()
                    renderRules()
                }
            }

            card.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(
                toggleChip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(4)
                },
            )
            card.addView(
                editChip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(4)
                },
            )
            card.addView(
                delChip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(4)
                },
            )

            rulesContainer.addView(
                card,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) topMargin = dp(5)
                },
            )
        }
    }

    private fun saveFormRule() {
        val tag = tagInput.text?.toString()?.trim()?.removePrefix("#") ?: ""
        val regex = regexInput.text?.toString()?.trim() ?: ""
        val source = sourceInput.text?.toString()?.trim() ?: ""
        if (tag.isEmpty()) {
            Toast.makeText(this, "请输入标签名", Toast.LENGTH_SHORT).show()
            return
        }
        if (regex.isEmpty() && source.isEmpty()) {
            Toast.makeText(this, "请至少填写正则或来源规则之一", Toast.LENGTH_SHORT).show()
            return
        }
        if (regex.isNotEmpty()) {
            try {
                Regex(regex)
            } catch (e: Exception) {
                Toast.makeText(this, "正则语法错误：${e.message}", Toast.LENGTH_SHORT).show()
                return
            }
        }
        val editId = editingRuleId
        if (editId != null) {
            val idx = rules.indexOfFirst { it.id == editId }
            if (idx >= 0) {
                rules[idx] = rules[idx].copy(tag = tag, regex = regex, sourcePattern = source)
            }
        } else {
            rules.add(AutoTagRule(tag = tag, regex = regex, sourcePattern = source, enabled = true))
        }
        AutoTagRuleManager.saveRules(rules)
        clearForm()
        renderRules()
    }

    private fun clearForm() {
        editingRuleId = null
        tagInput.setText("")
        regexInput.setText("")
        sourceInput.setText("")
        formSaveBtn.text = "添加规则"
    }

    private fun closeAndReturn() {
        if (closedCleanly) return
        closedCleanly = true
        if (returnToEditBeanId >= 0) {
            ClipEditActivity.launchClipboard(this, returnToEditBeanId, returnTab)
        } else {
            ClipboardSearchState.requestReopenTab(returnTab)
            com.osfans.trime.ime.core.TrimeInputMethodService.notifySubActivityClosed()
        }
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
