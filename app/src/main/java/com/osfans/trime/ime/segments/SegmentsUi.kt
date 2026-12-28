/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.segments

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.ImageView
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.keyboard.GestureFrame
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.matchConstraints
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.recyclerview.recyclerView

class SegmentsUi(override val ctx: Context, private val scope: ThemeScope) : Ui {
    val recyclerView = recyclerView {
        itemAnimator = null
    }

    // 顶部工具栏四个图标：撤销、重做（复用全键盘工具栏素材）、退格、换行
    val undoButton = makeIconAction(iconicsName = "cmd_reply")
    val redoButton = makeIconAction(iconicsName = "cmd_share")
    val backspaceButton = makeIconAction(resId = R.drawable.ic_baseline_backspace_24, repeatable = true)
    val enterButton = makeIconAction(resId = R.drawable.ic_clip_return_24)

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
                        sizeDp = 18
                    },
                )
            } else if (resId != 0) {
                setImageResource(resId)
            }
        }
        addView(
            iv,
            android.widget.FrameLayout.LayoutParams(ctx.dp(19), ctx.dp(19), Gravity.CENTER),
        )
    }

    private fun iconRipple(): RippleDrawable {
        val c = scope.colors.keyTextColor
        val ripple = Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.dp(4f)
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), null, mask)
    }

    override val root = constraintLayout {
        add(
            recyclerView,
            lParams(matchParent, matchConstraints) {
                topOfParent(dp(4))
                bottomOfParent(dp(4))
                centerHorizontally(dp(8))
            },
        )
    }

    init {
        refreshColors()
    }

    /** Restyles the toolbar buttons after a scheme switch. */
    fun refreshColors() {
        val tint = scope.colors.candidateTextColor
        val r = ctx.dp(4f)
        listOf(undoButton, redoButton, backspaceButton, enterButton).forEach { btn ->
            btn.applyFastRippleSurface(Color.TRANSPARENT, scope.colors.keyTextColor, r)
            btn.findViewWithTag<ImageView>("icon")?.imageTintList = ColorStateList.valueOf(tint)
        }
    }
}
