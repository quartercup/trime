/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.db

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object ClipTimeUtils {
    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val MONTH_MS = 30L * DAY_MS
    private const val YEAR_MS = 365L * DAY_MS

    /**
     * 可读性优先的简洁时间格式：
     * - 一天内（当天或24小时内且同日）：HH:mm, EEE（例：14:35, Mon）
     * - 一月内（<=30天）：M/d HH:mm, EEE（例：12/28 14:35, Mon）
     * - 一年内（<=365天）：M/d, EEE（例：8/15, Fri）
     * - 超过一年：yyyy/M/d, EEE（例：2025/8/15, Fri）
     */
    fun formatConcise(timeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diff = (nowMs - timeMs).coerceAtLeast(0L)
        val date = Date(timeMs)
        val calItem = Calendar.getInstance().apply { timeInMillis = timeMs }
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val sameDay = calItem.get(Calendar.YEAR) == calNow.get(Calendar.YEAR) &&
            calItem.get(Calendar.DAY_OF_YEAR) == calNow.get(Calendar.DAY_OF_YEAR)

        val pattern = when {
            sameDay || diff < DAY_MS && calItem.get(Calendar.DAY_OF_YEAR) == calNow.get(Calendar.DAY_OF_YEAR) ->
                "HH:mm, EEE"
            diff <= MONTH_MS ->
                "M/d HH:mm, EEE"
            diff <= YEAR_MS ->
                "M/d, EEE"
            else ->
                "yyyy/M/d, EEE"
        }
        return SimpleDateFormat(pattern, Locale.ENGLISH).format(date)
    }

    /** 完整时间字符串（用于搜索匹配具体时间/日期/星期） */
    fun searchableTimeString(timeMs: Long): String {
        val date = Date(timeMs)
        val a = SimpleDateFormat("yyyy/M/d yyyy/MM/dd yyyy-MM-dd M/d MM/dd HH:mm EEE", Locale.ENGLISH).format(date)
        return a.lowercase(Locale.ENGLISH)
    }

    /**
     * 解析单个时间范围表达式，例如：
     * - 12/20..12/28, 12/20~12/28, 2026/12/01..2026/12/28
     * - 2026-12-01~2026-12-28
     * - 10:00..12:30（按当天时间段）
     * 返回 Pair(startMs, endMs) 或 null（非范围表达式）
     */
    fun parseRangeToken(token: String, nowMs: Long = System.currentTimeMillis()): Pair<Long, Long>? {
        val sep = when {
            ".." in token -> ".."
            "~" in token -> "~"
            "—" in token -> "—"
            else -> return null
        }
        val parts = token.split(sep, limit = 2)
        if (parts.size != 2) return null
        val start = parseDateOrTimeBound(parts[0].trim(), isEnd = false, nowMs = nowMs) ?: return null
        val end = parseDateOrTimeBound(parts[1].trim(), isEnd = true, nowMs = nowMs) ?: return null
        return if (start <= end) start to end else end to start
    }

    /**
     * 解析具体日期或时间边界（用于搜索框时间范围或时间选择器输入）
     * 支持：yyyy/M/d, yyyy-M-d, M/d, M-d, yyyy/M/d HH:mm, M/d HH:mm, HH:mm, 今天, 昨天
     */
    fun parseDateOrTimeBound(raw: String, isEnd: Boolean, nowMs: Long = System.currentTimeMillis()): Long? {
        val s = raw.trim().lowercase(Locale.ENGLISH)
        if (s.isEmpty()) return null
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }

        if (s == "今天" || s == "today") {
            return setDayBound(cal, isEnd)
        }
        if (s == "昨天" || s == "yesterday") {
            cal.add(Calendar.DAY_OF_YEAR, -1)
            return setDayBound(cal, isEnd)
        }

        // HH:mm
        Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(s)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: return null
            if (h !in 0..23 || min !in 0..59) return null
            cal.set(Calendar.HOUR_OF_DAY, h)
            cal.set(Calendar.MINUTE, min)
            cal.set(Calendar.SECOND, if (isEnd) 59 else 0)
            cal.set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            return cal.timeInMillis
        }

        // yyyy/M/d [HH:mm] or yyyy-M-d [HH:mm]
        Regex("""^(\d{4})[/-](\d{1,2})[/-](\d{1,2})(?:\s+(\d{1,2}):(\d{2}))?$""").matchEntire(s)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val d = m.groupValues[3].toIntOrNull() ?: return null
            if (mo !in 1..12 || d !in 1..31) return null
            cal.set(Calendar.YEAR, y)
            cal.set(Calendar.MONTH, mo - 1)
            cal.set(Calendar.DAY_OF_MONTH, d)
            val hStr = m.groupValues[4]
            val minStr = m.groupValues[5]
            return if (hStr.isNotEmpty() && minStr.isNotEmpty()) {
                cal.set(Calendar.HOUR_OF_DAY, hStr.toInt().coerceIn(0, 23))
                cal.set(Calendar.MINUTE, minStr.toInt().coerceIn(0, 59))
                cal.set(Calendar.SECOND, if (isEnd) 59 else 0)
                cal.set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
                cal.timeInMillis
            } else {
                setDayBound(cal, isEnd)
            }
        }

        // M/d [HH:mm] or M-d [HH:mm]
        Regex("""^(\d{1,2})[/-](\d{1,2})(?:\s+(\d{1,2}):(\d{2}))?$""").matchEntire(s)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return null
            val d = m.groupValues[2].toIntOrNull() ?: return null
            if (mo !in 1..12 || d !in 1..31) return null
            cal.set(Calendar.MONTH, mo - 1)
            cal.set(Calendar.DAY_OF_MONTH, d)
            val hStr = m.groupValues[3]
            val minStr = m.groupValues[4]
            return if (hStr.isNotEmpty() && minStr.isNotEmpty()) {
                cal.set(Calendar.HOUR_OF_DAY, hStr.toInt().coerceIn(0, 23))
                cal.set(Calendar.MINUTE, minStr.toInt().coerceIn(0, 59))
                cal.set(Calendar.SECOND, if (isEnd) 59 else 0)
                cal.set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
                cal.timeInMillis
            } else {
                setDayBound(cal, isEnd)
            }
        }

        return null
    }

    private fun setDayBound(cal: Calendar, isEnd: Boolean): Long {
        if (isEnd) {
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
        } else {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun startOfToday(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return setDayBound(cal, isEnd = false)
    }

    fun endOfToday(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return setDayBound(cal, isEnd = true)
    }

    fun matchesTimeToken(timeMs: Long, token: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val t = token.trim().lowercase(Locale.ENGLISH)
        if (t.isEmpty()) return false
        parseRangeToken(t, nowMs)?.let { (s, e) ->
            return timeMs in s..e
        }
        if (t == "今天" || t == "today") {
            val s = parseDateOrTimeBound("今天", isEnd = false, nowMs = nowMs) ?: return false
            val e = parseDateOrTimeBound("今天", isEnd = true, nowMs = nowMs) ?: return false
            return timeMs in s..e
        }
        if (t == "昨天" || t == "yesterday") {
            val s = parseDateOrTimeBound("昨天", isEnd = false, nowMs = nowMs) ?: return false
            val e = parseDateOrTimeBound("昨天", isEnd = true, nowMs = nowMs) ?: return false
            return timeMs in s..e
        }
        return searchableTimeString(timeMs).contains(t)
    }
}
