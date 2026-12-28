/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.ui.ToolButton
import com.osfans.trime.ime.core.InputTabLayout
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

    val tabLayout = InputTabLayout(ctx)

    val searchButton = ToolButton(ctx, R.drawable.ic_baseline_search_24, scope)

    val undoButton = makeTextAction("撤销")
    val redoButton = makeTextAction("重做")

    private val size = theme.style.run { candidateViewHeight + commentHeight }
    private val btnSize = (size - 2).coerceAtLeast(32)

    private fun makeTextAction(label: String): TextView = TextView(ctx).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        maxLines = 1
        isClickable = true
        setPadding(ctx.dp(8), 0, ctx.dp(8), 0)
    }

    private fun pillRipple(): RippleDrawable {
        val c = scope.colors.keyTextColor
        val ripple = Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.dp(8f)
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), null, mask)
    }

    private val actionRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val s = ctx.dp(btnSize)
        addView(searchButton, LinearLayout.LayoutParams(s, s))
        addView(undoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, s))
        addView(redoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, s))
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
        searchButton.refreshColors()
        listOf(undoButton, redoButton).forEach {
            it.setTextColor(scope.colors.keyTextColor)
            it.background = pillRipple()
        }
    }
}
