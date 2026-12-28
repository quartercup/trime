/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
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
    val sortButton = ToolButton(ctx, R.drawable.ic_round_view_list_24, scope)
    val batchButton = ToolButton(ctx, R.drawable.ic_baseline_select_all_24, scope)
    val deleteAllButton = ToolButton(ctx, R.drawable.ic_baseline_delete_sweep_24, scope)

    private val size = theme.style.run { candidateViewHeight + commentHeight }
    private val btnSize = (size - 2).coerceAtLeast(32)

    private val actionRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val s = ctx.dp(btnSize)
        addView(searchButton, LinearLayout.LayoutParams(s, s))
        addView(sortButton, LinearLayout.LayoutParams(s, s))
        addView(batchButton, LinearLayout.LayoutParams(s, s))
        addView(deleteAllButton, LinearLayout.LayoutParams(s, s))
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

    fun refreshColors() {
        searchButton.refreshColors()
        sortButton.refreshColors()
        batchButton.refreshColors()
        deleteAllButton.refreshColors()
    }
}
