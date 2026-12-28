/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.os.Build
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.data.db.DatabaseBean
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.util.DeviceUtils
import com.osfans.trime.util.item
import splitties.resources.styledColor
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

    private var popupMenu: PopupMenu? = null

    var batchMode: Boolean = false
        private set

    var focusedBeanId: Int = -1
        private set

    private val selectedIds = LinkedHashSet<Int>()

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
                text = excerptText(fullText),
                charCount = fullText.length,
                timeMs = bean.time,
                manualTags = bean.manualTagList(),
                autoTags = bean.autoTagList(),
                pinned = bean.pinned,
                batchMode = batchMode,
                selected = bean.id in selectedIds,
                focused = !batchMode && bean.id == focusedBeanId,
            )
            pinBtn.setOnClickListener {
                if (bean.pinned) onUnpin(bean.id) else onPin(bean.id)
            }
            editBtn.setOnClickListener {
                onEdit(bean.id)
            }
            root.setOnClickListener {
                if (batchMode) {
                    toggleSelect(bean.id)
                    onSelectionChanged()
                } else {
                    onPaste(bean)
                }
            }
            root.setOnLongClickListener {
                if (batchMode) {
                    toggleSelect(bean.id)
                    onSelectionChanged()
                    return@setOnLongClickListener true
                }
                val popup = PopupMenu(ctx, it)
                val menu = popup.menu
                val iconTint = ctx.styledColor(android.R.attr.colorControlNormal)

                menu.item(R.string.edit, R.drawable.ic_baseline_edit_24, iconTint) {
                    onEdit(bean.id)
                }
                menu.add("编辑标签").setOnMenuItemClickListener {
                    onEditTags(bean.id)
                    true
                }
                if (bean.pinned) {
                    menu.item(R.string.simple_key_unpin, R.drawable.ic_clip_pin_top_24, iconTint) {
                        onUnpin(bean.id)
                    }
                } else {
                    menu.item(R.string.simple_key_pin, R.drawable.ic_clip_pin_top_24, iconTint) {
                        onPin(bean.id)
                    }
                }
                menu.add("上移一位").setOnMenuItemClickListener {
                    onMoveUp(bean.id)
                    true
                }
                menu.add("下移一位").setOnMenuItemClickListener {
                    onMoveDown(bean.id)
                    true
                }
                menu.add("移到最前").setOnMenuItemClickListener {
                    onMoveToTop(bean.id)
                    true
                }
                menu.add("批量选择").setOnMenuItemClickListener {
                    onEnterBatch(bean.id)
                    true
                }
                menu.item(R.string.word_segment, R.drawable.ic_baseline_view_comfy_24, iconTint) {
                    onSegment(bean)
                }
                menu.item(R.string.share, R.drawable.ic_baseline_share_24, iconTint) {
                    onShare(bean)
                }
                menu.item(R.string.delete, R.drawable.ic_baseline_delete_24, iconTint) {
                    onDelete(bean.id)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !DeviceUtils.isSamsungOneUI) {
                    popup.setForceShowIcon(true)
                }
                popup.setOnDismissListener { p ->
                    if (p === popupMenu) popupMenu = null
                }
                popupMenu?.dismiss()
                popupMenu = popup
                popup.show()
                true
            }
        }
    }

    abstract fun onPaste(bean: DatabaseBean)

    abstract fun onEditTags(id: Int)

    open fun onPin(id: Int) {}

    open fun onUnpin(id: Int) {}

    open fun onMoveUp(id: Int) {}

    open fun onMoveDown(id: Int) {}

    open fun onMoveToTop(id: Int) {}

    open fun onEnterBatch(id: Int) {}

    open fun onSelectionChanged() {}

    abstract fun onEdit(id: Int)

    abstract fun onShare(bean: DatabaseBean)

    abstract fun onSegment(bean: DatabaseBean)

    abstract fun onDelete(id: Int)

    fun dismissPopupMenu() {
        popupMenu?.dismiss()
        popupMenu = null
    }

    fun refreshColors() {
        notifyDataSetChanged()
    }
}
