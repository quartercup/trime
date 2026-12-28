/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.content.Context
import android.widget.FrameLayout
import androidx.recyclerview.widget.DefaultItemAnimator
import com.osfans.trime.ime.symbol.SpacesItemDecoration
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.view
import splitties.views.dsl.recyclerview.recyclerView

class ClipboardPageUi(override val ctx: Context) : Ui {
    val recyclerView = recyclerView {
        addItemDecoration(SpacesItemDecoration(dp(4)))
        itemAnimator = DefaultItemAnimator().apply {
            addDuration = 120L
            removeDuration = 110L
            moveDuration = 140L
            changeDuration = 110L
            supportsChangeAnimations = false
        }
    }

    override val root = view(::FrameLayout) {
        add(recyclerView, lParams(matchParent, matchParent))
    }
}
