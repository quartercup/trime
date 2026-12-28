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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.keyboard.GestureFrame
import splitties.dimensions.dp
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent

@SuppressLint("ViewConstructor")
class ClipboardLayout(context: Context, private val scope: ThemeScope) : LinearLayout(context) {

    val titleUi = ClipboardTitleUi(context, scope)

    val statusBar: LinearLayout
    val searchChip: TextView
    val sortChip: TextView
    val tagFilterChip: TextView

    val viewPager = ViewPager2(context)

    // 右侧竖列工具栏（参考用户构图：退格、换行、回到顶部、排序、批量、清空）
    val rightRail: LinearLayout
    val railBackspaceBtn: GestureFrame
    val railEnterBtn: GestureFrame
    val railTopBtn: GestureFrame
    val railSortBtn: GestureFrame
    val railBatchBtn: GestureFrame
    val railClearBtn: GestureFrame

    val batchBar: LinearLayout
    val batchSelectAllBtn: TextView
    val batchPinBtn: TextView
    val batchUnpinBtn: TextView
    val batchPasteBtn: TextView
    val batchDeleteBtn: TextView
    val batchDoneBtn: TextView

    private fun makeChip(): TextView = TextView(context).apply {
        textSize = 11.5f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
    }

    private fun makeBatchBtn(label: String): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        maxLines = 1
        isClickable = true
    }

    private fun makeRailIconBtn(iconRes: Int, repeatable: Boolean = false): GestureFrame =
        GestureFrame(context).apply {
            isRepeatable = repeatable
            add(
                ImageView(context).apply {
                    setImageResource(iconRes)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    tag = "icon"
                },
                lParams(context.dp(18), context.dp(18)) {
                    gravity = Gravity.CENTER
                },
            )
        }

    private fun makeRailTextBtn(label: String): GestureFrame =
        GestureFrame(context).apply {
            add(
                TextView(context).apply {
                    text = label
                    textSize = 15f
                    gravity = Gravity.CENTER
                    tag = "text"
                },
                lParams(matchParent, matchParent),
            )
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
        tagFilterChip = makeChip()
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
                tagFilterChip,
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = context.dp(6)
                },
            )
            addView(
                sortChip,
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

        railBackspaceBtn = makeRailIconBtn(R.drawable.ic_baseline_backspace_24, repeatable = true)
        railEnterBtn = makeRailTextBtn("↵")
        railTopBtn = makeRailIconBtn(R.drawable.ic_baseline_expand_less_24)
        railSortBtn = makeRailIconBtn(R.drawable.ic_round_view_list_24)
        railBatchBtn = makeRailIconBtn(R.drawable.ic_baseline_select_all_24)
        railClearBtn = makeRailIconBtn(R.drawable.ic_baseline_delete_sweep_24)

        val railGap = context.dp(4)
        rightRail = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, context.dp(4), context.dp(4), context.dp(4))
            listOf(
                railBackspaceBtn,
                railEnterBtn,
                railTopBtn,
                railSortBtn,
                railBatchBtn,
                railClearBtn,
            ).forEachIndexed { idx, btn ->
                addView(
                    btn,
                    LayoutParams(matchParent, 0, 1f).apply {
                        if (idx > 0) topMargin = railGap
                    },
                )
            }
        }

        val middleRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(viewPager, LayoutParams(0, matchParent, 1f))
            addView(rightRail, LayoutParams(context.dp(46), matchParent))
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
        addView(middleRow, LayoutParams(matchParent, 0, 1f))
        addView(batchBar, LayoutParams(matchParent, context.dp(40)))

        refreshColors()
    }

    fun refreshColors() {
        setBackgroundColor(scope.colors.keyboardBackColor)
        statusBar.setBackgroundColor(scope.colors.offKeyBackColor)
        searchChip.setTextColor(scope.colors.hilitedCandidateTextColor)
        searchChip.background = pillRipple(scope.colors.hilitedKeyBackColor, 10f)
        tagFilterChip.setTextColor(scope.colors.hilitedCandidateTextColor)
        tagFilterChip.background = pillRipple(scope.colors.hilitedKeyBackColor, 10f)
        sortChip.setTextColor(scope.colors.keyTextColor)
        sortChip.background = pillRipple(scope.colors.keyBackColor, 10f)

        listOf(
            railBackspaceBtn,
            railEnterBtn,
            railTopBtn,
            railSortBtn,
            railBatchBtn,
            railClearBtn,
        ).forEach { btn ->
            btn.background = pillRipple(scope.colors.offKeyBackColor, 6f)
            btn.findViewWithTag<ImageView>("icon")?.setColorFilter(scope.colors.keyTextColor)
            btn.findViewWithTag<TextView>("text")?.setTextColor(scope.colors.keyTextColor)
        }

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
