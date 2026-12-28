/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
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
        set(value) {
            field = value
            invalidate()
        }
    var underlineColor: Int = Color.WHITE
        set(value) {
            field = value
            indicatorPaint.color = value
            invalidate()
        }

    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val indicatorRect = RectF()
    private var indicatorPos: Int = 0
    private var indicatorOffset: Float = 0f

    inner class TabUi : Ui {
        override val ctx: Context = this@InputTabLayout.context

        var position: Int = -1

        val label = textView {
            setPadding(dp(4), 0, dp(4), dp(3))
        }

        override val root = view(::GestureFrame) {
            add(
                label,
                lParams {
                    gravity = gravityCenter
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
                pager.setCurrentItem(i, true)
            }
        }
        val callback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                indicatorPos = position
                indicatorOffset = positionOffset
                if (showUnderline) invalidate()
            }

            override fun onPageSelected(position: Int) {
                activateTab(position)
            }
        }
        onPageChangeCallback = callback
        pager.registerOnPageChangeCallback(callback)
        if (pager.currentItem in tabs.indices) {
            indicatorPos = pager.currentItem
            indicatorOffset = 0f
            activateTab(pager.currentItem)
        }
    }

    /** Re-runs [setup] on the existing tabs, e.g. to re-apply scheme colors. */
    fun reconfigureTabs(setup: (TabUi, Int) -> Unit) {
        tabs.forEach { tabUi ->
            setup(tabUi, tabUi.position)
            tabUi.setActive(tabUi.position == selected)
        }
        invalidate()
    }

    private fun activateTab(index: Int) {
        if (index == selected) return
        if (selected in tabs.indices) {
            tabs[selected].setActive(false)
        }
        if (index in tabs.indices) {
            tabs[index].setActive(true)
            selected = index
            indicatorPos = index
            indicatorOffset = 0f
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!showUnderline || tabs.isEmpty()) return
        val pos = indicatorPos.coerceIn(0, tabs.lastIndex)
        val curView = tabs[pos].root
        val curCenter = (curView.left + curView.right) * 0.5f
        val center = if (pos + 1 in tabs.indices && indicatorOffset > 0f) {
            val nextView = tabs[pos + 1].root
            val nextCenter = (nextView.left + nextView.right) * 0.5f
            curCenter + (nextCenter - curCenter) * indicatorOffset
        } else {
            curCenter
        }
        val halfW = dp(13f)
        val barH = dp(2.5f)
        val bottom = height - dp(2f)
        indicatorRect.set(center - halfW, bottom - barH, center + halfW, bottom)
        indicatorPaint.color = underlineColor
        val r = barH * 0.5f
        canvas.drawRoundRect(indicatorRect, r, r, indicatorPaint)
    }
}
