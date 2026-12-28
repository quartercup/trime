/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.InputTabLayout
import com.osfans.trime.ime.keyboard.GestureFrame
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.wrapContent

class ClipboardTitleUi(override val ctx: Context, private val scope: ThemeScope) : Ui {
    private val theme: Theme get() = scope.theme

    val tabLayout = InputTabLayout(ctx).apply {
        showUnderline = true
        underlineColor = Color.WHITE
    }

    // 顶部栏仅保留 4 键：撤回 | 重做 | 退格 | 换行（拉开间距，统一极速水波纹）
    val undoButton = makeIconAction(iconicsName = "cmd_reply")
    val redoButton = makeIconAction(iconicsName = "cmd_share")
    val backspaceButton = makeIconAction(resId = R.drawable.ic_baseline_backspace_24, repeatable = true)
    val enterButton = makeIconAction(resId = R.drawable.ic_clip_return_24)

    private val size = theme.style.run { candidateViewHeight + commentHeight }
    private val btnWidth = 36
    private val btnHeight = (size - 4).coerceAtLeast(28)

    private fun makeIconAction(
        resId: Int = 0,
        iconicsName: String? = null,
        repeatable: Boolean = false,
    ): GestureFrame = GestureFrame(ctx).apply {
        isRepeatable = repeatable
        val iv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            tag = "icon"
            if (iconicsName != null) {
                setImageDrawable(
                    IconicsDrawable(ctx, iconicsName).apply {
                        sizeDp = 17
                    },
                )
            } else if (resId != 0) {
                setImageResource(resId)
            }
        }
        addView(
            iv,
            FrameLayout.LayoutParams(ctx.dp(18), ctx.dp(18), Gravity.CENTER),
        )
    }

    private val actionRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val w = ctx.dp(btnWidth)
        val h = ctx.dp(btnHeight)
        val gap = ctx.dp(6)
        listOf(undoButton, redoButton, backspaceButton, enterButton).forEachIndexed { idx, btn ->
            addView(
                btn,
                LinearLayout.LayoutParams(w, h).apply {
                    if (idx > 0) leftMargin = gap
                },
            )
        }
    }

    override val root = constraintLayout {
        add(
            tabLayout,
            lParams(wrapContent, dp(size)) {
                startOfParent()
                centerVertically()
            },
        )
        add(
            actionRow,
            lParams(wrapContent, dp(size)) {
                centerVertically()
                endOfParent()
            },
        )
    }

    init {
        refreshColors()
    }

    fun refreshColors() {
        val tint = scope.colors.candidateTextColor
        val r = ctx.dp(4f)
        listOf(undoButton, redoButton, backspaceButton, enterButton).forEach { btn ->
            btn.applyFastRippleSurface(Color.TRANSPARENT, scope.colors.keyTextColor, r)
            btn.findViewWithTag<ImageView>("icon")?.imageTintList = ColorStateList.valueOf(tint)
        }
    }
}
