// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.data.db

import android.content.ClipData
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

@Entity(tableName = DatabaseBean.TABLE_NAME)
data class DatabaseBean(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val text: String? = null,
    val html: String? = null,
    val type: BeanType = BeanType.TEXT,
    val time: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    val tags: String = "",
    @ColumnInfo(name = "auto_tags")
    val autoTags: String = "",
    @ColumnInfo(name = "manual_tags")
    val manualTags: String = "",
    val source: String = "",
) {
    fun autoTagList(): List<String> = parseTagString(autoTags)

    fun manualTagList(): List<String> {
        val m = parseTagString(manualTags)
        if (m.isNotEmpty()) return m
        // Fallback for legacy rows where only `tags` was populated
        return if (autoTags.isBlank() && tags.isNotBlank()) parseTagString(tags) else emptyList()
    }

    fun tagList(): List<String> = (manualTagList() + autoTagList()).distinct()

    companion object {
        const val TABLE_NAME = "t_data"

        fun parseTagString(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(',', '，', ' ', ';', '；', '\n')
                .map { it.trim().removePrefix("#") }
                .filter { it.isNotEmpty() }
                .distinct()
        }

        fun formatTagList(tags: Collection<String>): String =
            tags.map { it.trim().removePrefix("#") }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")

        fun fromClipData(clipData: ClipData, sourcePackage: String = ""): DatabaseBean? {
            val str = clipData.getItemAt(0).text?.toString() ?: return null
            return DatabaseBean(text = str, source = sourcePackage)
        }

        fun fromInputConnection(inputConnection: InputConnection): DatabaseBean? {
            val str = inputConnection.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString() ?: return null
            return DatabaseBean(text = str)
        }
    }

    enum class BeanType {
        TEXT,
        HTML,
    }

    class Converters {
        @TypeConverter
        fun beanTypeToInt(beanType: BeanType?): Int? = beanType?.ordinal

        @TypeConverter
        fun intToBeanType(ordinal: Int?): BeanType? = ordinal?.let { BeanType.entries[it] }
    }
}
