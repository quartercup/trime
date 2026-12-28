/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.osfans.trime.R
import com.osfans.trime.data.db.ClipTimeUtils
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.keyboard.GestureFrame
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.wrapContent

class ClipboardBeanUi(
    override val ctx: Context,
    private val scope: ThemeScope,
) : Ui {
    private val theme: Theme get() = scope.theme

    val checkBadge = TextView(ctx).apply {
        text = "✓"
        textSize = 13f
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    val textView = TextView(ctx).apply {
        minLines = 1
        maxLines = 4
        textSize = 13.5f
        typeface = theme.fonts.key
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(scope.colors.keyTextColor)
    }

    val metaView = TextView(ctx).apply {
        textSize = 10.5f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(scope.colors.offKeyTextColor)
    }

    private fun makeActionIcon(resId: Int): Pair<GestureFrame, ImageView> {
        val iv = ImageView(ctx).apply {
            setImageResource(resId)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        val frame = GestureFrame(ctx).apply {
            addView(iv, FrameLayout.LayoutParams(ctx.dp(16), ctx.dp(16), Gravity.CENTER))
        }
        return frame to iv
    }

    private val pinPair = makeActionIcon(R.drawable.ic_clip_pin_top_24)
    val pinBtn: GestureFrame = pinPair.first
    private val pinIcon: ImageView = pinPair.second

    private val editPair = makeActionIcon(R.drawable.ic_baseline_edit_24)
    val editBtn: GestureFrame = editPair.first
    private val editIcon: ImageView = editPair.second

    private val segmentPair = makeActionIcon(R.drawable.ic_baseline_view_comfy_24)
    val segmentBtn: GestureFrame = segmentPair.first
    private val segmentIcon: ImageView = segmentPair.second

    private val actionGroup = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val s = ctx.dp(25)
        addView(pinBtn, LinearLayout.LayoutParams(s, s))
        addView(editBtn, LinearLayout.LayoutParams(s, s).apply { leftMargin = ctx.dp(1) })
        addView(segmentBtn, LinearLayout.LayoutParams(s, s).apply { leftMargin = ctx.dp(1) })
    }

    private val topContentRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            checkBadge,
            LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply {
                rightMargin = ctx.dp(4)
            },
        )
        addView(
            textView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
    }

    private val bottomMetaRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            metaView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
    }

    private val cardBody = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(5), ctx.dp(5))
        addView(topContentRow, LinearLayout.LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(
            bottomMetaRow,
            LinearLayout.LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ctx.dp(2)
            },
        )
    }

    // 单列时 actionGroup 放在右侧居中；多列时移至 bottomMetaRow 避免挤压正文宽度
    private val singleColRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(cardBody, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(
            actionGroup,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = ctx.dp(3)
            },
        )
    }

    private var currentSpanCount = 1

    override val root = GestureFrame(ctx).apply {
        isClickable = true
        minimumHeight = dp(38)
        add(singleColRow, lParams(matchParent, wrapContent))
        layoutParams = lParams(matchParent, wrapContent)
    }

    private fun applySpanLayout(spanCount: Int) {
        if (currentSpanCount == spanCount) return
        currentSpanCount = spanCount
        (actionGroup.parent as? ViewGroup)?.removeView(actionGroup)
        val iconBtnSize = when (spanCount) {
            3 -> ctx.dp(20)
            2 -> ctx.dp(22)
            else -> ctx.dp(25)
        }
        val iconSize = when (spanCount) {
            3 -> ctx.dp(13)
            2 -> ctx.dp(14)
            else -> ctx.dp(16)
        }
        listOf(pinPair, editPair, segmentPair).forEach { (frame, iv) ->
            frame.layoutParams = LinearLayout.LayoutParams(iconBtnSize, iconBtnSize)
            iv.layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
        }
        if (spanCount == 1) {
            textView.maxLines = 4
            textView.textSize = 13.5f
            cardBody.setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(4), ctx.dp(6))
            singleColRow.addView(
                actionGroup,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = ctx.dp(3)
                },
            )
        } else {
            textView.maxLines = if (spanCount == 3) 3 else 4
            textView.textSize = if (spanCount == 3) 12f else 12.5f
            cardBody.setPadding(ctx.dp(6), ctx.dp(5), ctx.dp(5), ctx.dp(4))
            bottomMetaRow.addView(
                actionGroup,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
    }

    fun setBean(
        text: String,
        charCount: Int,
        timeMs: Long,
        manualTags: List<String>,
        autoTags: List<String>,
        pinned: Boolean,
        spanCount: Int = 1,
        batchMode: Boolean = false,
        selected: Boolean = false,
        focused: Boolean = false,
    ) {
        applySpanLayout(spanCount)

        textView.text = text
        textView.setTextColor(scope.colors.keyTextColor)

        val timeText = ClipTimeUtils.formatConcise(timeMs)
        val metaText = if (spanCount >= 3) {
            "${charCount}字"
        } else {
            buildString {
                append("${charCount}字 · $timeText")
                val merged = (manualTags.map { "#$it" } + autoTags.filterNot { a ->
                    manualTags.any { it.equals(a, ignoreCase = true) }
                }.map { "·#$it" })
                if (merged.isNotEmpty()) {
                    append("  ")
                    append(merged.joinToString(" "))
                }
            }
        }
        metaView.text = metaText
        metaView.setTextColor(scope.colors.offKeyTextColor)
        metaView.alpha = 0.70f

        val cardRadius = ctx.dp(4f)
        val rippleColor = scope.colors.keyTextColor
        val strokeW = ctx.dp(1.5f).toInt().coerceAtLeast(1)

        if (batchMode) {
            actionGroup.visibility = View.GONE
            checkBadge.visibility = View.VISIBLE
            checkBadge.text = if (selected) "✓" else "○"
            checkBadge.setTextColor(
                if (selected) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            root.applyFastRippleSurface(
                fillColor = if (selected) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                rippleBaseColor = rippleColor,
                cornerRadiusPx = cardRadius,
                borderColor = if (selected) scope.colors.labelColor else null,
                borderWidthPx = if (selected) strokeW else 0,
            )
        } else {
            actionGroup.visibility = View.VISIBLE
            checkBadge.visibility = View.GONE
            root.applyFastRippleSurface(
                fillColor = if (focused) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                rippleBaseColor = rippleColor,
                cornerRadiusPx = cardRadius,
                borderColor = if (focused) scope.colors.labelColor else null,
                borderWidthPx = if (focused) strokeW else 0,
            )

            pinIcon.setColorFilter(
                if (pinned) scope.colors.labelColor else scope.colors.offKeyTextColor,
            )
            pinIcon.alpha = if (pinned) 0.95f else 0.48f
            pinBtn.applyFastRippleSurface(Color.TRANSPARENT, rippleColor, cardRadius)

            editIcon.setColorFilter(scope.colors.offKeyTextColor)
            editIcon.alpha = 0.56f
            editBtn.applyFastRippleSurface(Color.TRANSPARENT, rippleColor, cardRadius)

            segmentIcon.setColorFilter(scope.colors.offKeyTextColor)
            segmentIcon.alpha = 0.56f
            segmentBtn.applyFastRippleSurface(Color.TRANSPARENT, rippleColor, cardRadius)
        }
    }

    fun refreshColors() {
        textView.setTextColor(scope.colors.keyTextColor)
        metaView.setTextColor(scope.colors.offKeyTextColor)
        root.applyFastRippleSurface(scope.colors.keyBackColor, scope.colors.keyTextColor, ctx.dp(4f))
    }
}
