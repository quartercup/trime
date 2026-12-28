/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.segments

import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import com.google.android.flexbox.AlignItems
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayoutManager
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.clipboard.ClipboardWindow
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.window.BoardWindow
import com.osfans.trime.ime.window.BoardWindowManager
import com.osfans.trime.util.NativeTokenizer
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp

class SegmentsWindow(
    di: DI,
    private val source: String,
    private val sourceBeanId: Int = -1,
    private val sourceTab: Int = 0,
) : BoardWindow.BarBoardWindow(di) {
    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val theme: Theme get() = scope.theme
    private val windowManager: BoardWindowManager by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    override val title: String by lazy {
        context.getString(R.string.word_segment)
    }

    private val adapter by lazy {
        SegmentsAdapter(scope, { onSelectionChanged() }, source)
    }

    private val touchListener by lazy {
        DragSelectTouchListener(context, adapter) {
            onSelectionChanged()
        }
    }

    private fun sendCtrlKey(keyCode: Int, shift: Boolean = false) {
        val ic = service.currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    private val ui by lazy {
        SegmentsUi(context, scope).apply {
            recyclerView.apply {
                layoutManager = FlexboxLayoutManager(context).apply {
                    flexDirection = FlexDirection.ROW
                    flexWrap = FlexWrap.WRAP
                    alignItems = AlignItems.FLEX_START
                }
                adapter = this@SegmentsWindow.adapter
            }
            undoButton.onClick = {
                service.currentInputConnection?.finishComposingText()
                sendCtrlKey(KeyEvent.KEYCODE_Z, shift = false)
            }
            redoButton.onClick = {
                service.currentInputConnection?.finishComposingText()
                sendCtrlKey(KeyEvent.KEYCODE_Z, shift = true)
            }
            backspaceButton.onClick = {
                service.currentInputConnection?.finishComposingText()
                service.markPanelBackspace()
                commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_DEL, 0)
            }
            enterButton.onClick = {
                service.currentInputConnection?.finishComposingText()
                commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_ENTER, 0)
            }
        }
    }

    private val toolbarButtons by lazy {
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            val size = theme.style.run { candidateViewHeight + commentHeight }
            val w = dp(36)
            val h = dp((size - 4).coerceAtLeast(30))
            val buttons = listOf(ui.undoButton, ui.redoButton, ui.backspaceButton, ui.enterButton)
            buttons.forEachIndexed { idx, button ->
                addView(
                    button,
                    LinearLayout.LayoutParams(w, h).apply {
                        if (idx > 0) leftMargin = dp(2)
                    },
                )
            }
        }
    }

    override fun onCreateBarView(): View = toolbarButtons

    override fun onBackClick(): Boolean {
        service.currentInputConnection?.finishComposingText()
        if (sourceBeanId >= 0) {
            windowManager.attachWindow(
                ClipboardWindow(di, initialTab = sourceTab, focusBeanId = sourceBeanId),
                recordHistory = false,
            )
            return true
        }
        return false
    }

    override fun onSystemBack(): Boolean = onBackClick()

    private fun onSelectionChanged() {
        val joined = adapter.joinedSegments
        service.updateComposingText(joined)
    }

    private var viewCreated = false

    override fun onCreateView(): View {
        viewCreated = true
        return ui.root
    }

    override fun refreshColors() {
        if (!viewCreated) return
        ui.refreshColors()
        (ui.recyclerView.adapter as? SegmentsAdapter)?.notifyDataSetChanged()
    }

    override fun onAttached() {
        val segments = NativeTokenizer.tokenize(source)
        service.lifecycleScope.launch {
            adapter.submitList(segments)
        }
        ui.recyclerView.addOnItemTouchListener(touchListener)
    }

    override fun onDetached() {
        ui.recyclerView.removeOnItemTouchListener(touchListener)
        service.currentInputConnection?.finishComposingText()
    }
}
