/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import splitties.dimensions.dp

object ClipPanelStyle {
    const val BG_CARD = 0xFF232528.toInt()
    const val BG_SURFACE = 0xFF2E3136.toInt()
    const val BG_SURFACE_ALT = 0xFF363A40.toInt()
    const val BORDER = 0xFF434850.toInt()
    const val TEXT_PRIMARY = 0xFFECEFF4.toInt()
    const val TEXT_SECONDARY = 0xFFA5ADB8.toInt()
    const val ACCENT = 0xFF6CB4EE.toInt()
    const val ACCENT_BG = 0xFF28435C.toInt()
    const val DANGER = 0xFFE57373.toInt()

    fun configureFloatingWindow(activity: Activity) {
        activity.window.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.TOP)
        }
    }

    fun registerSystemBack(activity: Activity, onBack: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                ) {
                    onBack()
                }
            }
        }
    }

    fun wrapInFloatingCard(
        activity: Activity,
        content: View,
        onOutsideClick: () -> Unit,
    ): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(activity, BG_CARD, 8f, BORDER)
            val p = activity.dp(14)
            setPadding(p, activity.dp(12), p, activity.dp(12))
            isClickable = true
            addView(
                content,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        return FrameLayout(activity).apply {
            setOnClickListener { onOutsideClick() }
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.TOP
                val h = activity.dp(12)
                setMargins(h, activity.dp(42), h, activity.dp(12))
            }
            addView(card, lp)
            card.alpha = 0f
            card.translationY = activity.dp(14f)
            card.scaleX = 0.97f
            card.scaleY = 0.97f
            card.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(145L)
                .setInterpolator(android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f))
                .start()
        }
    }

    fun roundBg(ctx: Context, fill: Int, radiusDp: Float = 5f, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.dp(radiusDp)
            setColor(fill)
            if (strokeColor != null) {
                setStroke(ctx.dp(1), strokeColor)
            }
        }

    fun rippleBg(ctx: Context, fill: Int, radiusDp: Float = 4f, strokeColor: Int? = null): RippleDrawable {
        val ripple = Color.argb(56, 255, 255, 255)
        val bg = roundBg(ctx, fill, radiusDp, strokeColor)
        val mask = roundBg(ctx, Color.WHITE, radiusDp, null)
        return RippleDrawable(ColorStateList.valueOf(ripple), bg, mask)
    }

    fun makeTitle(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 15.5f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(TEXT_PRIMARY)
    }

    fun makeSubLabel(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 11.5f
        setTextColor(TEXT_SECONDARY)
    }

    fun makeEditText(ctx: Context, hintText: String, singleLine: Boolean = true): EditText = EditText(ctx).apply {
        hint = hintText
        setHintTextColor(0xFF7B838E.toInt())
        setTextColor(TEXT_PRIMARY)
        textSize = 14f
        isSingleLine = singleLine
        background = roundBg(ctx, BG_SURFACE, 5f, BORDER)
        val hp = ctx.dp(10)
        val vp = ctx.dp(8)
        setPadding(hp, vp, hp, vp)
    }

    fun makeActionBtn(
        ctx: Context,
        label: String,
        primary: Boolean = false,
        danger: Boolean = false,
    ): TextView = TextView(ctx).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        isClickable = true
        val hp = ctx.dp(12)
        val vp = ctx.dp(7)
        setPadding(hp, vp, hp, vp)
        when {
            primary -> {
                setTextColor(Color.WHITE)
                background = rippleBg(ctx, ACCENT_BG, 4f, ACCENT)
            }
            danger -> {
                setTextColor(DANGER)
                background = rippleBg(ctx, BG_SURFACE, 4f, DANGER)
            }
            else -> {
                setTextColor(TEXT_PRIMARY)
                background = rippleBg(ctx, BG_SURFACE, 4f, BORDER)
            }
        }
    }

    fun makeChip(
        ctx: Context,
        label: String,
        active: Boolean = false,
        subtle: Boolean = false,
    ): TextView = TextView(ctx).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        isClickable = true
        setPadding(ctx.dp(9), ctx.dp(4), ctx.dp(9), ctx.dp(4))
        when {
            active -> {
                setTextColor(Color.WHITE)
                background = rippleBg(ctx, ACCENT_BG, 4f, ACCENT)
            }
            subtle -> {
                setTextColor(TEXT_SECONDARY)
                background = rippleBg(ctx, BG_SURFACE, 4f, BORDER)
            }
            else -> {
                setTextColor(TEXT_PRIMARY)
                background = rippleBg(ctx, BG_SURFACE_ALT, 4f, BORDER)
            }
        }
    }
}
