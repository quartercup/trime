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
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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

    private val textColumn = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(4), ctx.dp(6))
        addView(
            textView,
            LinearLayout.LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        addView(
            metaView,
            LinearLayout.LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ctx.dp(3)
            },
        )
    }

    // 置顶：箭头上面一个横杠
    val pinBtn = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_clip_pin_top_24)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = ctx.dp(5)
        setPadding(p, p, p, p)
        isClickable = true
    }

    // 编辑/预览：铅笔样式
    val editBtn = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_baseline_edit_24)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = ctx.dp(5)
        setPadding(p, p, p, p)
        isClickable = true
    }

    private val actionGroup = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val s = ctx.dp(26)
        addView(pinBtn, LinearLayout.LayoutParams(s, s))
        addView(
            editBtn,
            LinearLayout.LayoutParams(s, s).apply {
                leftMargin = ctx.dp(2)
            },
        )
    }

    private val rowLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            checkBadge,
            LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply {
                leftMargin = ctx.dp(6)
            },
        )
        addView(
            textColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        addView(
            actionGroup,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = ctx.dp(4)
            },
        )
    }

    override val root = GestureFrame(ctx).apply {
        isClickable = true
        minimumHeight = dp(38)
        add(rowLayout, lParams(matchParent, wrapContent))
        layoutParams = lParams(matchParent, wrapContent)
    }

    private fun cardRipple(fill: Int, borderColor: Int? = null): RippleDrawable {
        val c = scope.colors.keyTextColor
        val ripple = Color.argb(56, Color.red(c), Color.green(c), Color.blue(c))
        val radius = ctx.dp(4f)
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fill)
            if (borderColor != null) {
                setStroke(ctx.dp(1.5f).toInt().coerceAtLeast(1), borderColor)
            }
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), bg, mask)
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

    fun setBean(
        text: String,
        charCount: Int,
        timeMs: Long,
        manualTags: List<String>,
        autoTags: List<String>,
        pinned: Boolean,
        batchMode: Boolean = false,
        selected: Boolean = false,
        focused: Boolean = false,
    ) {
        textView.text = text
        textView.setTextColor(scope.colors.keyTextColor)

        val timeText = ClipTimeUtils.formatConcise(timeMs)
        val metaText = buildString {
            append("${charCount}字 · $timeText")
            val merged = (manualTags.map { "#$it" } + autoTags.filterNot { a ->
                manualTags.any { it.equals(a, ignoreCase = true) }
            }.map { "·#$it" })
            if (merged.isNotEmpty()) {
                append("  ")
                append(merged.joinToString(" "))
            }
        }
        metaView.text = metaText
        metaView.setTextColor(scope.colors.offKeyTextColor)
        metaView.alpha = 0.70f

        if (batchMode) {
            actionGroup.visibility = View.GONE
            checkBadge.visibility = View.VISIBLE
            checkBadge.text = if (selected) "✓" else "○"
            checkBadge.setTextColor(
                if (selected) scope.colors.hilitedCandidateTextColor else scope.colors.offKeyTextColor,
            )
            root.background = cardRipple(
                if (selected) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                if (selected) scope.colors.labelColor else null,
            )
        } else {
            actionGroup.visibility = View.VISIBLE
            checkBadge.visibility = View.GONE
            root.background = cardRipple(
                if (focused) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                if (focused) scope.colors.labelColor else null,
            )

            pinBtn.setImageResource(R.drawable.ic_clip_pin_top_24)
            pinBtn.setColorFilter(
                if (pinned) scope.colors.labelColor else scope.colors.offKeyTextColor,
            )
            pinBtn.alpha = if (pinned) 0.95f else 0.35f
            pinBtn.background = iconRipple()

            editBtn.setColorFilter(scope.colors.offKeyTextColor)
            editBtn.alpha = 0.50f
            editBtn.background = iconRipple()
        }
    }

    fun refreshColors() {
        textView.setTextColor(scope.colors.keyTextColor)
        metaView.setTextColor(scope.colors.offKeyTextColor)
        root.background = cardRipple(scope.colors.keyBackColor)
    }
}
