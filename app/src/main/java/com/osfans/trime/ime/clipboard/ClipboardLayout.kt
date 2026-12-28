/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.data.theme.ThemeScope
import splitties.dimensions.dp
import splitties.views.dsl.core.matchParent

@SuppressLint("ViewConstructor")
class ClipboardLayout(context: Context, private val scope: ThemeScope) : LinearLayout(context) {

    val titleUi = ClipboardTitleUi(context, scope)

    val statusBar: LinearLayout
    val searchChip: TextView
    val sortChip: TextView

    val viewPager = ViewPager2(context)

    val batchBar: LinearLayout
    val batchSelectAllBtn: TextView
    val batchPinBtn: TextView
    val batchUnpinBtn: TextView
    val batchPasteBtn: TextView
    val batchDeleteBtn: TextView
    val batchDoneBtn: TextView

    private fun makeChip(): TextView = TextView(context).apply {
        textSize = 12f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
    }

    private fun makeBatchBtn(label: String): TextView = TextView(context).apply {
        text = label
        textSize = 12.5f
        gravity = Gravity.CENTER
        maxLines = 1
        isClickable = true
    }

    private fun pillRipple(fill: Int, radiusDp: Float): RippleDrawable {
        val c = scope.colors.keyTextColor
        val ripple = Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
        val r = context.dp(radiusDp)
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(fill)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), bg, mask)
    }

    init {
        orientation = VERTICAL

        searchChip = makeChip()
        sortChip = makeChip()
        statusBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
            addView(
                searchChip,
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = context.dp(6)
                },
            )
            addView(
                sortChip,
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

        batchSelectAllBtn = makeBatchBtn("全选")
        batchPinBtn = makeBatchBtn("置顶")
        batchUnpinBtn = makeBatchBtn("取消置顶")
        batchPasteBtn = makeBatchBtn("合并粘贴")
        batchDeleteBtn = makeBatchBtn("删除")
        batchDoneBtn = makeBatchBtn("完成")

        batchBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            val p = context.dp(4)
            setPadding(p, p, p, p)
            val gap = context.dp(4)
            listOf(
                batchSelectAllBtn,
                batchPinBtn,
                batchUnpinBtn,
                batchPasteBtn,
                batchDeleteBtn,
                batchDoneBtn,
            ).forEachIndexed { idx, btn ->
                addView(
                    btn,
                    LayoutParams(0, matchParent, 1f).apply {
                        if (idx > 0) leftMargin = gap
                    },
                )
            }
        }

        addView(statusBar, LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(viewPager, LayoutParams(matchParent, 0, 1f))
        addView(batchBar, LayoutParams(matchParent, context.dp(40)))

        refreshColors()
    }

    fun refreshColors() {
        statusBar.setBackgroundColor(scope.colors.offKeyBackColor)
        searchChip.setTextColor(scope.colors.hilitedCandidateTextColor)
        searchChip.background = pillRipple(scope.colors.hilitedKeyBackColor, 10f)
        sortChip.setTextColor(scope.colors.keyTextColor)
        sortChip.background = pillRipple(scope.colors.keyBackColor, 10f)

        batchBar.setBackgroundColor(scope.colors.offKeyBackColor)
        listOf(
            batchSelectAllBtn,
            batchPinBtn,
            batchUnpinBtn,
            batchPasteBtn,
            batchDeleteBtn,
            batchDoneBtn,
        ).forEach { btn ->
            btn.setTextColor(scope.colors.keyTextColor)
            btn.background = pillRipple(scope.colors.keyBackColor, 6f)
        }
        batchDoneBtn.setTextColor(scope.colors.hilitedCandidateTextColor)
        batchDoneBtn.background = pillRipple(scope.colors.hilitedKeyBackColor, 6f)
    }
}
