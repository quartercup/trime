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
    val timeFilterChip: TextView
    val tagFilterChip: TextView
    val sortChip: TextView

    val viewPager = ViewPager2(context)

    // 右侧竖列工具栏：固定窗口 | 一键回顶部 | 排序 | 批量管理 | 清空
    val rightRail: LinearLayout
    val railLockBtn: GestureFrame
    val railTopBtn: GestureFrame
    val railSortBtn: GestureFrame
    val railBatchBtn: GestureFrame
    val railClearBtn: GestureFrame

    // 批量粘贴分隔符快捷栏
    val batchPasteOptionsBar: LinearLayout
    val pasteSpaceBtn: TextView
    val pasteNewlineBtn: TextView
    val pasteJoinBtn: TextView
    val pasteRegexBtn: TextView

    val batchBar: LinearLayout
    val batchSelectAllBtn: TextView
    val batchTagBtn: TextView
    val batchPinBtn: TextView
    val batchPasteBtn: TextView
    val batchDeleteBtn: TextView
    val batchDoneBtn: TextView

    private var lockedState: Boolean = false

    private fun makeChip(): TextView = TextView(context).apply {
        textSize = 11.5f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
    }

    private fun makeBatchBtn(label: String): TextView = TextView(context).apply {
        text = label
        textSize = 11.5f
        gravity = Gravity.CENTER
        maxLines = 1
        isClickable = true
    }

    private fun makeRailIconBtn(iconRes: Int): GestureFrame =
        GestureFrame(context).apply {
            add(
                ImageView(context).apply {
                    setImageResource(iconRes)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    tag = "icon"
                },
                lParams(context.dp(19), context.dp(19)) {
                    gravity = Gravity.CENTER
                },
            )
        }

    private fun pillRipple(fill: Int, radiusDp: Float = 4f): RippleDrawable {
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
        timeFilterChip = makeChip()
        tagFilterChip = makeChip()
        sortChip = makeChip()
        statusBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
            listOf(searchChip, timeFilterChip, tagFilterChip, sortChip).forEachIndexed { idx, chip ->
                addView(
                    chip,
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx > 0) leftMargin = context.dp(6)
                    },
                )
            }
        }

        railLockBtn = makeRailIconBtn(R.drawable.ic_baseline_lock_open_24)
        railTopBtn = makeRailIconBtn(R.drawable.ic_clip_scroll_top_24)
        railSortBtn = makeRailIconBtn(R.drawable.ic_clip_sort_24)
        railBatchBtn = makeRailIconBtn(R.drawable.ic_clip_batch_24)
        railClearBtn = makeRailIconBtn(R.drawable.ic_baseline_delete_sweep_24)

        val railGap = context.dp(4)
        rightRail = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, context.dp(4), context.dp(4), context.dp(4))
            listOf(
                railLockBtn,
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
            addView(rightRail, LayoutParams(context.dp(44), matchParent))
        }

        pasteSpaceBtn = makeBatchBtn("空格拼接")
        pasteNewlineBtn = makeBatchBtn("换行拼接")
        pasteJoinBtn = makeBatchBtn("直接拼接")
        pasteRegexBtn = makeBatchBtn("正则/自定义…")
        batchPasteOptionsBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            val p = context.dp(4)
            setPadding(p, p, p, 0)
            val gap = context.dp(4)
            listOf(pasteSpaceBtn, pasteNewlineBtn, pasteJoinBtn, pasteRegexBtn).forEachIndexed { idx, btn ->
                addView(
                    btn,
                    LayoutParams(0, matchParent, 1f).apply {
                        if (idx > 0) leftMargin = gap
                    },
                )
            }
        }

        batchSelectAllBtn = makeBatchBtn("全选")
        batchTagBtn = makeBatchBtn("加标签")
        batchPinBtn = makeBatchBtn("置顶")
        batchPasteBtn = makeBatchBtn("粘贴")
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
                batchTagBtn,
                batchPinBtn,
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
        addView(batchPasteOptionsBar, LayoutParams(matchParent, context.dp(34)))
        addView(batchBar, LayoutParams(matchParent, context.dp(38)))

        refreshColors()
    }

    fun setWindowLocked(locked: Boolean, animate: Boolean = false) {
        lockedState = locked
        val iv = railLockBtn.findViewWithTag<ImageView>("icon")
        iv?.setImageResource(
            if (locked) R.drawable.ic_baseline_lock_24 else R.drawable.ic_baseline_lock_open_24,
        )
        railLockBtn.background = pillRipple(
            if (locked) scope.colors.hilitedKeyBackColor else scope.colors.offKeyBackColor,
            4f,
        )
        iv?.setColorFilter(
            if (locked) scope.colors.hilitedCandidateTextColor else scope.colors.keyTextColor,
        )
        if (animate && iv != null) {
            iv.animate().cancel()
            iv.scaleX = 0.78f
            iv.scaleY = 0.78f
            iv.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(130L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.6f))
                .start()
        }
    }

    fun setBarVisible(bar: View, visible: Boolean) {
        bar.animate().cancel()
        if (visible) {
            if (bar.visibility == View.VISIBLE && bar.alpha >= 0.99f) return
            bar.visibility = View.VISIBLE
            bar.alpha = 0f
            bar.translationY = context.dp(10f)
            bar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(130L)
                .setInterpolator(SNAPPY_DECEL)
                .start()
        } else {
            if (bar.visibility != View.VISIBLE) return
            bar.animate()
                .alpha(0f)
                .translationY(context.dp(8f))
                .setDuration(90L)
                .setInterpolator(SNAPPY_DECEL)
                .withEndAction {
                    bar.visibility = View.GONE
                    bar.alpha = 1f
                    bar.translationY = 0f
                }
                .start()
        }
    }

    companion object {
        private val SNAPPY_DECEL = android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)
    }

    fun refreshColors() {
        setBackgroundColor(scope.colors.keyboardBackColor)
        statusBar.setBackgroundColor(scope.colors.offKeyBackColor)
        listOf(searchChip, timeFilterChip, tagFilterChip).forEach {
            it.setTextColor(scope.colors.hilitedCandidateTextColor)
            it.background = pillRipple(scope.colors.hilitedKeyBackColor, 4f)
        }
        sortChip.setTextColor(scope.colors.keyTextColor)
        sortChip.background = pillRipple(scope.colors.keyBackColor, 4f)

        listOf(
            railTopBtn,
            railSortBtn,
            railBatchBtn,
            railClearBtn,
        ).forEach { btn ->
            btn.background = pillRipple(scope.colors.offKeyBackColor, 4f)
            btn.findViewWithTag<ImageView>("icon")?.setColorFilter(scope.colors.keyTextColor)
        }
        setWindowLocked(lockedState)

        batchPasteOptionsBar.setBackgroundColor(scope.colors.offKeyBackColor)
        listOf(pasteSpaceBtn, pasteNewlineBtn, pasteJoinBtn, pasteRegexBtn).forEach { btn ->
            btn.setTextColor(scope.colors.hilitedCandidateTextColor)
            btn.background = pillRipple(scope.colors.hilitedKeyBackColor, 4f)
        }

        batchBar.setBackgroundColor(scope.colors.offKeyBackColor)
        listOf(
            batchSelectAllBtn,
            batchTagBtn,
            batchPinBtn,
            batchPasteBtn,
            batchDeleteBtn,
            batchDoneBtn,
        ).forEach { btn ->
            btn.setTextColor(scope.colors.keyTextColor)
            btn.background = pillRipple(scope.colors.keyBackColor, 4f)
        }
        batchDoneBtn.setTextColor(scope.colors.hilitedCandidateTextColor)
        batchDoneBtn.background = pillRipple(scope.colors.hilitedKeyBackColor, 4f)
    }
}
