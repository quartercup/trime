/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.util.alpha
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.view
import splitties.views.gravityCenter

class InputTabLayout(context: Context) : LinearLayout(context) {
    var showUnderline: Boolean = false
    var underlineColor: Int = Color.WHITE

    inner class TabUi : Ui {
        override val ctx: Context = this@InputTabLayout.context

        var position: Int = -1

        val label = textView {
            setPadding(dp(4), 0, dp(4), dp(3))
        }

        private val indicator = View(ctx).apply {
            visibility = View.INVISIBLE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = ctx.dp(1.5f)
                setColor(underlineColor)
            }
        }

        override val root = view(::GestureFrame) {
            add(
                label,
                lParams {
                    gravity = gravityCenter
                },
            )
            add(
                indicator,
                FrameLayout.LayoutParams(dp(26), dp(2.5f).toInt().coerceAtLeast(2)).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(2)
                },
            )
        }

        fun setLabel(str: String) {
            label.text = str
        }

        fun setActive(active: Boolean) {
            val color = label.currentTextColor
                .alpha(if (active) 1f else 0.48f)
            label.setTextColor(color)
            (indicator.background as? GradientDrawable)?.setColor(underlineColor)
            indicator.visibility = if (active && showUnderline) View.VISIBLE else View.INVISIBLE
        }
    }

    private var tabs: Array<TabUi> = arrayOf()
    private var selected = -1

    private var onPageChangeCallback: ViewPager2.OnPageChangeCallback? = null

    fun onConfigureTab(pager: ViewPager2, setup: (TabUi, Int) -> Unit) {
        onPageChangeCallback?.let { pager.unregisterOnPageChangeCallback(it) }
        tabs.forEach { removeView(it.root) }
        selected = -1
        val adapter = pager.adapter
        if (adapter == null) return
        val adapterCount = adapter.itemCount
        if (adapterCount <= 0) return
        tabs = Array(adapterCount) {
            TabUi().apply {
                position = it
                setup(this, it)
                setActive(false)
            }
        }
        tabs.forEachIndexed { i, tabUi ->
            add(
                tabUi.root,
                lParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT) {
                    gravity = Gravity.CENTER_VERTICAL
                    setMargins(dp(4), 0, dp(4), 0)
                },
            )
            tabUi.root.setOnClickListener {
                pager.setCurrentItem(i, false)
            }
        }
        val callback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                activateTab(position)
            }
        }
        onPageChangeCallback = callback
        pager.registerOnPageChangeCallback(callback)
        if (pager.currentItem in tabs.indices) {
            activateTab(pager.currentItem)
        }
    }

    /** Re-runs [setup] on the existing tabs, e.g. to re-apply scheme colors. */
    fun reconfigureTabs(setup: (TabUi, Int) -> Unit) {
        tabs.forEach { tabUi ->
            setup(tabUi, tabUi.position)
            tabUi.setActive(tabUi.position == selected)
        }
    }

    private fun activateTab(index: Int) {
        if (index == selected) return
        if (selected in tabs.indices) {
            tabs[selected].setActive(false)
        }
        if (index in tabs.indices) {
            tabs[index].setActive(true)
            selected = index
        }
    }
}
