/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.window

import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import androidx.transition.Transition
import androidx.transition.TransitionManager
import androidx.transition.TransitionSet
import com.osfans.trime.R
import com.osfans.trime.ime.broadcast.InputBroadcaster
import com.osfans.trime.ime.keyboard.KeyboardWindow
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import timber.log.Timber

class BoardWindowManager(override val di: DI) : DIAware {
    private val context by instance<ContextThemeWrapper>()
    private val broadcaster by instance<InputBroadcaster>()
    private val keyboardWindow by instance<KeyboardWindow>()

    private sealed class NavNode {
        data class Keyboard(val keyboardId: String) : NavNode()
        data class Window(val key: ResidentWindow.Key) : NavNode()
    }

    private val navStack = ArrayDeque<NavNode>()

    fun pushNavKeyboard(keyboardId: String) {
        if (keyboardId.isEmpty()) return
        val node = NavNode.Keyboard(keyboardId)
        if (navStack.lastOrNull() != node) {
            navStack.addLast(node)
            while (navStack.size > 12) navStack.removeFirst()
        }
    }

    private fun pushNavWindow(key: ResidentWindow.Key) {
        val node = NavNode.Window(key)
        if (navStack.lastOrNull() != node) {
            navStack.addLast(node)
            while (navStack.size > 12) navStack.removeFirst()
        }
    }

    fun clearNavHistory() {
        navStack.clear()
    }

    fun navigateBack() {
        val prev = navStack.removeLastOrNull()
        when (prev) {
            is NavNode.Keyboard -> {
                if (currentWindow !== keyboardWindow) {
                    attachWindow(KeyboardWindow, recordHistory = false)
                }
                keyboardWindow.switchKeyboard(prev.keyboardId, recordHistory = false)
            }
            is NavNode.Window -> {
                attachWindow(prev.key, recordHistory = false)
            }
            null -> {
                if (currentWindow !== keyboardWindow) {
                    attachWindow(KeyboardWindow, recordHistory = false)
                } else {
                    val cur = keyboardWindow.currentKeyboardIdValue()
                    if (cur.isNotEmpty() && cur != "default" && cur != "letter") {
                        keyboardWindow.switchKeyboard("default", recordHistory = false)
                    }
                }
            }
        }
    }

    private val cachedResidentWindows = mutableMapOf<ResidentWindow.Key, Pair<BoardWindow, View?>>()

    private var currentWindow: BoardWindow? = null
    private var currentView: View? = null

    var onWindowChanged: ((BoardWindow) -> Unit)? = null

    fun shouldInterceptSystemBack(): Boolean {
        val win = currentWindow ?: return false
        if (win !== keyboardWindow) return true
        val cur = keyboardWindow.currentKeyboardIdValue()
        return cur.isNotEmpty() && cur != "default" && cur != "letter"
    }

    fun handleSystemBack(): Boolean {
        val win = currentWindow ?: return false
        if (win.onSystemBack()) return true
        if (win !== keyboardWindow) {
            navigateBack()
            return true
        }
        val cur = keyboardWindow.currentKeyboardIdValue()
        if (cur.isNotEmpty() && cur != "default" && cur != "letter") {
            navigateBack()
            return true
        }
        return false
    }

    private fun prepareAnimation(
        exitAnimation: Transition?,
        enterAnimation: Transition?,
        remove: View,
        add: View,
    ) {
        enterAnimation?.addTarget(add)
        exitAnimation?.addTarget(remove)
        TransitionManager.beginDelayedTransition(
            view,
            TransitionSet().apply {
                enterAnimation?.let { addTransition(it) }
                exitAnimation?.let { addTransition(it) }
                duration = 100
            },
        )
    }

    fun <R> cacheResidentWindow(
        window: R,
        createView: Boolean = false,
    ) where R : BoardWindow, R : ResidentWindow {
        if (window.key in cachedResidentWindows) {
            if (cachedResidentWindows[window.key]!!.first === window) {
                Timber.d("Skip adding resident window $window")
            } else {
                throw IllegalStateException("${window.key} is already occupied")
            }
        }
        broadcaster.addReceiver(window)
        val view = if (createView) window.onCreateView() else null
        cachedResidentWindows[window.key] = window to view
    }

    fun attachWindow(windowKey: ResidentWindow.Key, recordHistory: Boolean = true) {
        cachedResidentWindows[windowKey]?.let { (window, _) ->
            attachWindow(window, recordHistory)
        } ?: throw IllegalStateException("$windowKey is not a known resident window key")
    }

    fun attachWindow(window: BoardWindow, recordHistory: Boolean = true) {
        if (window === currentWindow) {
            Timber.d("Skip attaching $window")
            return
        }
        if (recordHistory && currentWindow != null) {
            when (val old = currentWindow!!) {
                is KeyboardWindow -> pushNavKeyboard(old.currentKeyboardIdValue())
                is ResidentWindow -> pushNavWindow(old.key)
                else -> Unit
            }
        }
        val newView =
            if (window is ResidentWindow) {
                cachedResidentWindows[window.key]?.second ?: window
                    .onCreateView()
                    .also { cachedResidentWindows[window.key] = window to it }
            } else {
                broadcaster.addReceiver(window)
                window.onCreateView()
            }
        if (currentWindow != null) {
            val oldWindow = currentWindow!!
            val oldView = currentView!!
            oldView.animate().cancel()
            oldWindow.onDetached()
            view.removeView(oldView)
            broadcaster.onWindowDetached(oldWindow)
            Timber.d("Detach $oldWindow")
            if (oldWindow !is ResidentWindow) {
                broadcaster.removeReceiver(oldWindow)
            }
        }
        if (window is ResidentWindow) {
            window.beforeAttached()
        }
        view.apply { add(newView, lParams(matchParent, matchParent)) }
        newView.animate().cancel()
        if (currentWindow != null) {
            newView.alpha = 0f
            newView.translationY = context.resources.displayMetrics.density * 8f
            newView.scaleX = 0.985f
            newView.scaleY = 0.985f
            newView.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(135L)
                .setInterpolator(SNAPPY_DECEL)
                .start()
        } else {
            newView.alpha = 1f
            newView.translationY = 0f
            newView.scaleX = 1f
            newView.scaleY = 1f
        }
        currentView = newView
        Timber.d("Attach $window")
        window.onAttached()
        currentWindow = window
        broadcaster.onWindowAttached(window)
        onWindowChanged?.invoke(window)
    }

    /** Restyles the window currently on screen after a scheme switch. */
    fun refreshColors() {
        currentWindow?.refreshColors()
    }

    val view: FrameLayout by lazy { context.frameLayout(R.id.input_window) }

    fun isAttached(window: BoardWindow) = currentWindow === window

    companion object {
        private val SNAPPY_DECEL = android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)
    }
}
