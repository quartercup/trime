/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.keyboard.FastRippleTextView
import com.osfans.trime.ime.keyboard.GestureFrame
import splitties.dimensions.dp
import splitties.views.dsl.core.matchParent

@SuppressLint("ViewConstructor")
class ClipboardLayout(context: Context, private val scope: ThemeScope) : LinearLayout(context) {

    val titleUi = ClipboardTitleUi(context, scope)

    val statusBar: LinearLayout
    val searchChip: FastRippleTextView
    val timeFilterChip: FastRippleTextView
    val tagFilterChip: FastRippleTextView
    val sortChip: FastRippleTextView

    val viewPager = ViewPager2(context)

    // 右侧竖列工具栏（与底部批量栏像素级对齐底部，不被挤压）：
    // 搜索 | 排序方式 | 多选 | 视图 | 回到顶部 | 锁 | 删除（红+防误触）
    val rightRail: LinearLayout
    val railSearchBtn: GestureFrame
    val railSortBtn: GestureFrame
    val railBatchBtn: GestureFrame
    val railViewBtn: GestureFrame
    val railTopBtn: GestureFrame
    val railLockBtn: GestureFrame
    val railClearBtn: GestureFrame

    // 批量粘贴分隔符快捷栏（放在左侧列底部，不挤走右侧工具栏）
    val batchPasteOptionsBar: LinearLayout
    val pasteSpaceBtn: FastRippleTextView
    val pasteNewlineBtn: FastRippleTextView
    val pasteJoinBtn: FastRippleTextView
    val pasteRegexBtn: FastRippleTextView

    // 批量操作栏（贴底，位于左侧列底部，去掉「完成」按钮，点灭右侧多选即可退出）
    val batchBar: LinearLayout
    val batchSelectAllBtn: FastRippleTextView
    val batchTagBtn: FastRippleTextView
    val batchPinBtn: FastRippleTextView
    val batchPasteBtn: FastRippleTextView
    val batchDeleteBtn: FastRippleTextView

    private var lockedState: Boolean = false
    private var batchActiveState: Boolean = false
    private var spanCountState: Int = 1

    private fun makeChip(): FastRippleTextView = FastRippleTextView(context).apply {
        textSize = 11.5f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
    }

    private fun makeBatchBtn(label: String): FastRippleTextView = FastRippleTextView(context).apply {
        text = label
        textSize = 11.5f
        gravity = Gravity.CENTER
        maxLines = 1
        isClickable = true
    }

    private fun makeRailIconBtn(iconRes: Int): GestureFrame =
        GestureFrame(context).apply {
            addView(
                ImageView(context).apply {
                    setImageResource(iconRes)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    tag = "icon"
                },
                FrameLayout.LayoutParams(context.dp(18), context.dp(18), Gravity.CENTER),
            )
        }

    init {
        orientation = HORIZONTAL
        isBaselineAligned = false
        // 统一父容器底边距为 2dp，保证左侧底部批量栏与右侧竖列工具栏底部严格像素级对齐
        setPadding(0, 0, 0, context.dp(2))

        searchChip = makeChip()
        timeFilterChip = makeChip()
        tagFilterChip = makeChip()
        sortChip = makeChip()
        statusBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(context.dp(6), context.dp(3), context.dp(6), context.dp(3))
            listOf(searchChip, timeFilterChip, tagFilterChip, sortChip).forEachIndexed { idx, chip ->
                addView(
                    chip,
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx > 0) leftMargin = context.dp(5)
                    },
                )
            }
        }

        pasteSpaceBtn = makeBatchBtn("空格")
        pasteNewlineBtn = makeBatchBtn("换行")
        pasteJoinBtn = makeBatchBtn("直拼")
        pasteRegexBtn = makeBatchBtn("正则…")
        batchPasteOptionsBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            val gap = context.dp(4)
            setPadding(context.dp(4), context.dp(3), context.dp(4), 0)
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

        batchBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            val gap = context.dp(4)
            // bottomPadding = 0，与 rightRail 共享父容器 2dp 底部贴边，按钮高度对齐右侧单键
            setPadding(context.dp(4), context.dp(3), context.dp(4), 0)
            listOf(
                batchSelectAllBtn,
                batchTagBtn,
                batchPinBtn,
                batchPasteBtn,
                batchDeleteBtn,
            ).forEachIndexed { idx, btn ->
                addView(
                    btn,
                    LayoutParams(0, matchParent, 1f).apply {
                        if (idx > 0) leftMargin = gap
                    },
                )
            }
        }

        val leftColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(statusBar, LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(viewPager, LayoutParams(matchParent, 0, 1f))
            addView(batchPasteOptionsBar, LayoutParams(matchParent, context.dp(32)))
            addView(batchBar, LayoutParams(matchParent, context.dp(32)))
        }

        railSearchBtn = makeRailIconBtn(R.drawable.ic_baseline_search_24)
        railSortBtn = makeRailIconBtn(R.drawable.ic_round_view_list_24)
        railBatchBtn = makeRailIconBtn(R.drawable.ic_clip_double_check_24)
        railViewBtn = makeRailIconBtn(R.drawable.ic_clip_view_1col_24)
        railTopBtn = makeRailIconBtn(R.drawable.ic_clip_pin_top_24)
        railLockBtn = makeRailIconBtn(R.drawable.ic_baseline_lock_open_24)
        railClearBtn = makeRailIconBtn(R.drawable.ic_baseline_delete_sweep_24)

        val railGap = context.dp(3)
        rightRail = LinearLayout(context).apply {
            orientation = VERTICAL
            // bottomPadding = 0，与 batchBar 共享父容器 2dp 底部贴边，严格像素级齐底
            setPadding(0, context.dp(4), context.dp(4), 0)
            listOf(
                railSearchBtn,
                railSortBtn,
                railBatchBtn,
                railViewBtn,
                railTopBtn,
                railLockBtn,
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

        addView(leftColumn, LayoutParams(0, matchParent, 1f))
        addView(rightRail, LayoutParams(context.dp(44), matchParent))

        refreshColors()
    }

    private fun popIcon(btn: GestureFrame) {
        val iv = btn.findViewWithTag<ImageView>("icon") ?: return
        iv.animate().cancel()
        iv.scaleX = 0.78f
        iv.scaleY = 0.78f
        iv.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(125L)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.5f))
            .start()
    }

    fun setWindowLocked(locked: Boolean, animate: Boolean = false) {
        lockedState = locked
        val iv = railLockBtn.findViewWithTag<ImageView>("icon")
        iv?.setImageResource(
            if (locked) R.drawable.ic_baseline_lock_24 else R.drawable.ic_baseline_lock_open_24,
        )
        railLockBtn.applyFastRippleSurface(
            if (locked) scope.colors.hilitedKeyBackColor else scope.colors.offKeyBackColor,
            scope.colors.keyTextColor,
            context.dp(4f),
        )
        iv?.setColorFilter(
            if (locked) scope.colors.hilitedCandidateTextColor else scope.colors.keyTextColor,
        )
        if (animate) popIcon(railLockBtn)
    }

    fun setBatchActive(active: Boolean, animate: Boolean = false) {
        batchActiveState = active
        val iv = railBatchBtn.findViewWithTag<ImageView>("icon")
        railBatchBtn.applyFastRippleSurface(
            if (active) scope.colors.hilitedKeyBackColor else scope.colors.offKeyBackColor,
            scope.colors.keyTextColor,
            context.dp(4f),
        )
        iv?.setColorFilter(
            if (active) scope.colors.hilitedCandidateTextColor else scope.colors.keyTextColor,
        )
        if (animate) popIcon(railBatchBtn)
    }

    fun setViewSpanCount(spanCount: Int, animate: Boolean = false) {
        spanCountState = spanCount.coerceIn(1, 3)
        val iv = railViewBtn.findViewWithTag<ImageView>("icon")
        val iconRes = when (spanCountState) {
            2 -> R.drawable.ic_clip_view_2col_24
            3 -> R.drawable.ic_clip_view_3col_24
            else -> R.drawable.ic_clip_view_1col_24
        }
        iv?.setImageResource(iconRes)
        if (animate) popIcon(railViewBtn)
    }

    fun shakeClearIcon() {
        val iv = railClearBtn.findViewWithTag<ImageView>("icon") ?: return
        iv.animate().cancel()
        val dx = context.dp(3f)
        iv.animate()
            .translationX(-dx)
            .setDuration(38L)
            .withEndAction {
                iv.animate()
                    .translationX(dx)
                    .setDuration(55L)
                    .withEndAction {
                        iv.animate()
                            .translationX(0f)
                            .setDuration(45L)
                            .start()
                    }
                    .start()
            }
            .start()
    }

    fun setBarVisible(bar: View, visible: Boolean, animate: Boolean = true) {
        bar.animate().cancel()
        if (visible) {
            if (bar.visibility == View.VISIBLE && bar.alpha >= 0.99f && bar.translationY == 0f) return
            bar.visibility = View.VISIBLE
            if (!animate) {
                bar.alpha = 1f
                bar.translationY = 0f
                return
            }
            bar.alpha = 0f
            bar.translationY = context.dp(10f)
            bar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(125L)
                .setInterpolator(SNAPPY_DECEL)
                .start()
        } else {
            if (bar.visibility != View.VISIBLE) return
            if (!animate) {
                bar.visibility = View.GONE
                bar.alpha = 1f
                bar.translationY = 0f
                return
            }
            bar.animate()
                .alpha(0f)
                .translationY(context.dp(8f))
                .setDuration(85L)
                .setInterpolator(SNAPPY_DECEL)
                .withEndAction {
                    bar.visibility = View.GONE
                    bar.alpha = 1f
                    bar.translationY = 0f
                }
                .start()
        }
    }

    fun refreshColors() {
        val r = context.dp(4f)
        val rippleColor = scope.colors.keyTextColor
        setBackgroundColor(scope.colors.keyboardBackColor)
        statusBar.setBackgroundColor(scope.colors.offKeyBackColor)
        listOf(searchChip, timeFilterChip, tagFilterChip).forEach {
            it.setTextColor(scope.colors.hilitedCandidateTextColor)
            it.applyFastRippleSurface(scope.colors.hilitedKeyBackColor, rippleColor, r)
        }
        sortChip.setTextColor(scope.colors.keyTextColor)
        sortChip.applyFastRippleSurface(scope.colors.keyBackColor, rippleColor, r)

        listOf(
            railSearchBtn,
            railSortBtn,
            railViewBtn,
            railTopBtn,
        ).forEach { btn ->
            btn.applyFastRippleSurface(scope.colors.offKeyBackColor, rippleColor, r)
            btn.findViewWithTag<ImageView>("icon")?.setColorFilter(scope.colors.keyTextColor)
        }
        // 删除按钮：红色图标 + 红色水波纹提示高危操作
        railClearBtn.applyFastRippleSurface(scope.colors.offKeyBackColor, DANGER_RED, r)
        railClearBtn.findViewWithTag<ImageView>("icon")?.setColorFilter(DANGER_RED)

        setWindowLocked(lockedState)
        setBatchActive(batchActiveState)
        setViewSpanCount(spanCountState)

        batchPasteOptionsBar.setBackgroundColor(scope.colors.keyboardBackColor)
        listOf(pasteSpaceBtn, pasteNewlineBtn, pasteJoinBtn, pasteRegexBtn).forEach { btn ->
            btn.setTextColor(scope.colors.hilitedCandidateTextColor)
            btn.applyFastRippleSurface(scope.colors.hilitedKeyBackColor, rippleColor, r)
        }

        batchBar.setBackgroundColor(scope.colors.keyboardBackColor)
        listOf(
            batchSelectAllBtn,
            batchTagBtn,
            batchPinBtn,
            batchPasteBtn,
            batchDeleteBtn,
        ).forEach { btn ->
            btn.setTextColor(scope.colors.keyTextColor)
            btn.applyFastRippleSurface(scope.colors.keyBackColor, rippleColor, r)
        }
    }

    companion object {
        private val SNAPPY_DECEL = android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)
        private const val DANGER_RED = 0xFFEF5350.toInt()
    }
}
