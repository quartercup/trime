/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.data.theme.ThemeScope
import kotlin.math.min

abstract class ClipboardAdapter(
    private val scope: ThemeScope,
) : ListAdapter<DatabaseBean, ClipboardAdapter.ViewHolder>(diffCallback) {
    companion object {
        private val diffCallback =
            object : DiffUtil.ItemCallback<DatabaseBean>() {
                override fun areItemsTheSame(
                    oldItem: DatabaseBean,
                    newItem: DatabaseBean,
                ): Boolean = oldItem.id == newItem.id

                override fun areContentsTheSame(
                    oldItem: DatabaseBean,
                    newItem: DatabaseBean,
                ): Boolean = oldItem == newItem
            }

        private fun excerptText(
            str: String,
            lines: Int = 4,
            chars: Int = 128,
        ): String = buildString {
            val length = str.length
            var lineBreak = -1
            for (i in 1..lines) {
                val start = lineBreak + 1
                val excerptEnd = min(start + chars, length)
                lineBreak = str.indexOf('\n', start)
                if (lineBreak < 0) {
                    append(str.substring(start, excerptEnd))
                    break
                } else {
                    val end = min(excerptEnd, lineBreak)
                    appendLine(str.substring(start, end))
                }
            }
        }
    }

    var batchMode: Boolean = false
        private set

    var spanCount: Int = 1
        private set

    var focusedBeanId: Int = -1
        private set

    private val selectedIds = LinkedHashSet<Int>()

    fun setSpanCount(span: Int) {
        val next = span.coerceIn(1, 3)
        if (spanCount == next) return
        spanCount = next
        notifyDataSetChanged()
    }

    fun setFocusedBean(id: Int) {
        if (focusedBeanId == id) return
        focusedBeanId = id
        notifyDataSetChanged()
    }

    fun getSelectedIds(): List<Int> = selectedIds.toList()

    fun selectedCount(): Int = selectedIds.size

    fun setBatchMode(enabled: Boolean) {
        batchMode = enabled
        if (!enabled) selectedIds.clear()
        notifyDataSetChanged()
    }

    fun toggleSelect(id: Int) {
        if (!selectedIds.add(id)) {
            selectedIds.remove(id)
        }
        notifyDataSetChanged()
    }

    fun setSelectedIds(ids: Collection<Int>) {
        selectedIds.clear()
        selectedIds.addAll(ids)
        notifyDataSetChanged()
    }

    class ViewHolder(
        val ui: ClipboardBeanUi,
    ) : RecyclerView.ViewHolder(ui.root)

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder = ViewHolder(ClipboardBeanUi(parent.context, scope))

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) {
        val bean = getItem(position) ?: return
        val fullText = bean.text ?: ""
        with(holder.ui) {
            setBean(
                text = excerptText(fullText, lines = if (spanCount >= 3) 3 else 4, chars = if (spanCount >= 2) 64 else 128),
                charCount = fullText.length,
                timeMs = bean.time,
                manualTags = bean.manualTagList(),
                autoTags = bean.autoTagList(),
                pinned = bean.pinned,
                spanCount = spanCount,
                batchMode = batchMode,
                selected = bean.id in selectedIds,
                focused = !batchMode && bean.id == focusedBeanId,
            )
            pinBtn.onClick = {
                if (bean.pinned) onUnpin(bean.id) else onPin(bean.id)
            }
            editBtn.onClick = {
                onEdit(bean.id)
            }
            segmentBtn.onClick = {
                onSegment(bean)
            }
            root.onClick = {
                if (batchMode) {
                    toggleSelect(bean.id)
                    onSelectionChanged()
                } else {
                    onPaste(bean)
                }
            }
            // 长按不再弹出选择器，直接触发多选模式
            root.setOnLongClickListener {
                if (batchMode) {
                    toggleSelect(bean.id)
                    onSelectionChanged()
                } else {
                    onEnterBatch(bean.id)
                }
                true
            }
        }
    }

    abstract fun onPaste(bean: DatabaseBean)

    open fun onPin(id: Int) {}

    open fun onUnpin(id: Int) {}

    open fun onEnterBatch(id: Int) {}

    open fun onSelectionChanged() {}

    abstract fun onEdit(id: Int)

    abstract fun onSegment(bean: DatabaseBean)

    fun refreshColors() {
        notifyDataSetChanged()
    }
}
