/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.db

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.annotation.Keep
import androidx.room.Room
import androidx.room.withTransaction
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.util.WeakHashSet
import com.osfans.trime.util.matchesAny
import com.osfans.trime.util.removeRegexSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import splitties.systemservices.clipboardManager
import timber.log.Timber

object ClipboardHelper :
    ClipboardManager.OnPrimaryClipChangedListener,
    CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.Default) {
    private lateinit var clbDb: Database
    private lateinit var clbDao: DatabaseDao

    @Volatile
    var lastActivePackage: String = ""

    fun interface OnClipboardUpdateListener {
        fun onUpdate(bean: DatabaseBean)
    }

    private val mutex = Mutex()

    var itemCount: Int = 0
        private set

    private suspend fun updateItemCount() {
        itemCount = clbDao.itemCount()
    }

    private val onUpdateListeners = WeakHashSet<OnClipboardUpdateListener>()

    fun addOnUpdateListener(listener: OnClipboardUpdateListener) {
        onUpdateListeners.add(listener)
    }

    fun removeOnUpdateListener(listener: OnClipboardUpdateListener) {
        onUpdateListeners.remove(listener)
    }

    private val clipPref = AppPrefs.defaultInstance().clipboard

    private val enabledPref = clipPref.clipboardListening

    @Keep
    private val enabledListener = PreferenceDelegate.OnChangeListener<Boolean> { _, value ->
        if (value) {
            clipboardManager.addPrimaryClipChangedListener(this)
        } else {
            clipboardManager.removePrimaryClipChangedListener(this)
        }
    }

    private val limitPref = clipPref.clipboardLimit

    @Keep
    private val limitListener = PreferenceDelegate.OnChangeListener<Int> { _, _ ->
        launch { removeOutdated() }
    }

    private val compareRules: Set<Regex> by lazy {
        val rules by clipPref.clipboardCompareRules
        rules
            .split('\n')
            .map { Regex(it.trim()) }
            .toSet()
    }

    private val outputRules: Set<Regex> by lazy {
        val rules by clipPref.clipboardOutputRules
        rules
            .split('\n')
            .map { Regex(it) }
            .toSet()
    }

    var lastBean: DatabaseBean? = null

    private fun updateLastBean(bean: DatabaseBean) {
        lastBean = bean
        onUpdateListeners.forEach { it.onUpdate(bean) }
    }

    fun init(context: Context) {
        AutoTagRuleManager.init(context)
        clipboardManager.addPrimaryClipChangedListener(this)
        clbDb =
            Room
                .databaseBuilder(context, Database::class.java, "clipboard.db")
                .addMigrations(Database.MIGRATION_3_4, Database.MIGRATION_4_5, Database.MIGRATION_5_6)
                .build()
        clbDao = clbDb.databaseDao()
        enabledListener.onChange(enabledPref.key, enabledPref.getValue())
        enabledPref.registerOnChangeListener(enabledListener)
        limitListener.onChange(limitPref.key, limitPref.getValue())
        limitPref.registerOnChangeListener(limitListener)
        launch { updateItemCount() }
    }

    suspend fun get(id: Int) = clbDao.get(id)

    suspend fun haveUnpinned() = clbDao.haveUnpinned()

    fun allBeans() = clbDao.allBeans()

    fun observeAllNewest() = clbDao.observeAllNewest()

    suspend fun updateManualTags(id: Int, manualTags: List<String>) {
        val bean = clbDao.get(id) ?: return
        val formattedManual = DatabaseBean.formatTagList(manualTags)
        val merged = DatabaseBean.formatTagList(manualTags + bean.autoTagList())
        clbDao.updateManualTags(id, formattedManual, merged)
    }

    suspend fun updateTags(id: Int, tags: String) {
        updateManualTags(id, DatabaseBean.parseTagString(tags))
    }

    suspend fun addManualTagsToIds(ids: List<Int>, tagsToAdd: List<String>) {
        if (ids.isEmpty() || tagsToAdd.isEmpty()) return
        clbDb.withTransaction {
            ids.forEach { id ->
                val bean = clbDao.get(id) ?: return@forEach
                val nextManual = (bean.manualTagList() + tagsToAdd).distinct()
                val formattedManual = DatabaseBean.formatTagList(nextManual)
                val merged = DatabaseBean.formatTagList(nextManual + bean.autoTagList())
                clbDao.updateManualTags(id, formattedManual, merged)
            }
        }
    }

    suspend fun removeTagFromItem(id: Int, tag: String, isAuto: Boolean) {
        val bean = clbDao.get(id) ?: return
        if (isAuto) {
            val nextAuto = bean.autoTagList().filterNot { it.equals(tag, ignoreCase = true) }
            val formattedAuto = DatabaseBean.formatTagList(nextAuto)
            val merged = DatabaseBean.formatTagList(bean.manualTagList() + nextAuto)
            clbDao.updateAutoTags(id, formattedAuto, merged)
        } else {
            val nextManual = bean.manualTagList().filterNot { it.equals(tag, ignoreCase = true) }
            updateManualTags(id, nextManual)
        }
    }

    suspend fun renameManualTagOnItem(id: Int, oldTag: String, newTag: String) {
        val clean = newTag.trim().removePrefix("#")
        if (clean.isEmpty()) return
        val bean = clbDao.get(id) ?: return
        val nextManual = bean.manualTagList().map {
            if (it.equals(oldTag, ignoreCase = true)) clean else it
        }.distinct()
        updateManualTags(id, nextManual)
    }

    /** 仅重新计算 auto_tags，绝不覆盖用户的 manual_tags */
    suspend fun reapplyAutoTagsToAll(): Int {
        val all = clbDao.getAllOrderedNewest()
        var updated = 0
        clbDb.withTransaction {
            all.forEach { bean ->
                val computed = AutoTagRuleManager.evaluate(bean.text ?: "", bean.source)
                val formattedAuto = DatabaseBean.formatTagList(computed)
                if (formattedAuto != bean.autoTags) {
                    val merged = DatabaseBean.formatTagList(bean.manualTagList() + computed)
                    clbDao.updateAutoTags(bean.id, formattedAuto, merged)
                    updated++
                }
            }
        }
        return updated
    }

    suspend fun getAllTags(): List<String> =
        clbDao.getAllOrderedNewest()
            .flatMap { it.tagList() }
            .distinct()

    fun filterAndSort(
        all: List<DatabaseBean>,
        query: String,
        selectedTags: Set<String>,
        sort: ClipSortOrder,
        requireTagged: Boolean = false,
        startTimeMs: Long? = null,
        endTimeMs: Long? = null,
    ): List<DatabaseBean> {
        val nowMs = System.currentTimeMillis()
        val tokens = query.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        val filtered = all.filter { bean ->
            if (startTimeMs != null && bean.time < startTimeMs) return@filter false
            if (endTimeMs != null && bean.time > endTimeMs) return@filter false

            val beanTags = bean.tagList()
            if (requireTagged && selectedTags.isEmpty() && beanTags.isEmpty()) {
                return@filter false
            }
            if (selectedTags.isNotEmpty() && !selectedTags.all { t -> beanTags.any { it.equals(t, ignoreCase = true) } }) {
                return@filter false
            }
            if (tokens.isEmpty()) return@filter true

            val textLower = (bean.text ?: "").lowercase()
            val manualLower = bean.manualTagList().map { it.lowercase() }
            val autoLower = bean.autoTagList().map { it.lowercase() }
            val allTagsLower = beanTags.map { it.lowercase() }

            tokens.all { rawToken ->
                val token = rawToken.lowercase()
                when {
                    token.startsWith("#auto:") && token.length > 6 -> {
                        val q = token.substring(6)
                        autoLower.any { it.contains(q) || isSubsequence(q, it) }
                    }
                    token.startsWith("#manual:") && token.length > 8 -> {
                        val q = token.substring(8)
                        manualLower.any { it.contains(q) || isSubsequence(q, it) }
                    }
                    token.startsWith("#") && token.length > 1 -> {
                        val tagQuery = token.substring(1)
                        allTagsLower.any { it.contains(tagQuery) || isSubsequence(tagQuery, it) }
                    }
                    ClipTimeUtils.parseRangeToken(token, nowMs) != null -> {
                        ClipTimeUtils.matchesTimeToken(bean.time, token, nowMs)
                    }
                    else -> {
                        textLower.contains(token) ||
                            allTagsLower.any { it.contains(token) } ||
                            ClipTimeUtils.matchesTimeToken(bean.time, token, nowMs) ||
                            isSubsequence(token, textLower)
                    }
                }
            }
        }

        return when (sort) {
            ClipSortOrder.NEWEST -> filtered.sortedWith(
                compareByDescending<DatabaseBean> { it.pinned }.thenByDescending { it.time },
            )
            ClipSortOrder.OLDEST -> filtered.sortedWith(
                compareByDescending<DatabaseBean> { it.pinned }.thenBy { it.time },
            )
            ClipSortOrder.LONGEST -> filtered.sortedWith(
                compareByDescending<DatabaseBean> { it.pinned }
                    .thenByDescending { it.text?.length ?: 0 }
                    .thenByDescending { it.time },
            )
            ClipSortOrder.ALPHA -> filtered.sortedWith(
                compareByDescending<DatabaseBean> { it.pinned }
                    .thenBy { (it.text ?: "").lowercase() },
            )
        }
    }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        if (needle.isEmpty()) return true
        if (needle.length > haystack.length) return false
        var ni = 0
        for (i in haystack.indices) {
            if (haystack[i] == needle[ni]) {
                ni++
                if (ni == needle.length) return true
            }
        }
        return false
    }

    fun queryBeans(query: String, sort: ClipSortOrder) = when (sort) {
        ClipSortOrder.NEWEST -> clbDao.queryNewest(query)
        ClipSortOrder.OLDEST -> clbDao.queryOldest(query)
        ClipSortOrder.LONGEST -> clbDao.queryLongest(query)
        ClipSortOrder.ALPHA -> clbDao.queryAlpha(query)
    }

    suspend fun getFilteredIds(query: String): List<Int> = clbDao.getFilteredIds(query)

    suspend fun getByIds(ids: List<Int>): List<DatabaseBean> =
        if (ids.isEmpty()) emptyList() else clbDao.getByIds(ids)

    suspend fun pin(id: Int) = clbDao.updatePinned(id, true)

    suspend fun unpin(id: Int) = clbDao.updatePinned(id, false)

    suspend fun pinAll(ids: List<Int>) {
        if (ids.isNotEmpty()) clbDao.updatePinnedByIds(ids, true)
    }

    suspend fun unpinAll(ids: List<Int>) {
        if (ids.isNotEmpty()) clbDao.updatePinnedByIds(ids, false)
    }

    suspend fun deleteByIds(ids: List<Int>) {
        if (ids.isNotEmpty()) {
            clbDao.deleteByIds(ids)
            updateItemCount()
        }
    }

    suspend fun moveToTop(id: Int) {
        val all = clbDao.getAllOrderedNewest()
        val maxTime = all.maxOfOrNull { it.time } ?: System.currentTimeMillis()
        clbDao.updateTime(id, maxOf(System.currentTimeMillis(), maxTime + 1))
    }

    suspend fun moveByDelta(id: Int, delta: Int) {
        val all = clbDao.getAllOrderedNewest()
        val idx = all.indexOfFirst { it.id == id }
        if (idx < 0) return
        val targetIdx = idx + delta
        if (targetIdx !in all.indices) return
        val cur = all[idx]
        val other = all[targetIdx]
        if (cur.pinned != other.pinned) return
        clbDb.withTransaction {
            val tCur = cur.time
            val tOther = other.time
            if (tCur == tOther) {
                clbDao.updateTime(cur.id, if (delta < 0) tOther + 1 else tOther - 1)
            } else {
                clbDao.updateTime(cur.id, tOther)
                clbDao.updateTime(other.id, tCur)
            }
        }
    }

    suspend fun updateText(
        id: Int,
        text: String,
    ) {
        val existing = clbDao.get(id)
        val source = existing?.source ?: ""
        val autoTags = AutoTagRuleManager.evaluate(text, source)
        val formattedAuto = DatabaseBean.formatTagList(autoTags)
        val merged = DatabaseBean.formatTagList((existing?.manualTagList() ?: emptyList()) + autoTags)
        lastBean?.let {
            if (id == it.id) updateLastBean(it.copy(text = text, autoTags = formattedAuto, tags = merged))
        }
        clbDao.updateTextAndAutoTags(id, text, formattedAuto, merged)
    }

    suspend fun delete(id: Int) {
        clbDao.delete(id)
        updateItemCount()
    }

    suspend fun deleteAll(skipUnpinned: Boolean = true) {
        if (skipUnpinned) {
            clbDao.deleteAllUnpinned()
        } else {
            clbDao.deleteAll()
        }
        updateItemCount()
    }

    private var lastClipTimestamp = -1L
    private var lastClipHash = 0

    override fun onPrimaryClipChanged() {
        val clip = clipboardManager.primaryClip ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val timestamp = clip.description.timestamp
            if (timestamp == lastClipTimestamp) return
            lastClipTimestamp = timestamp
        } else {
            val timestamp = System.currentTimeMillis()
            val hash = clip.hashCode()
            if (timestamp - lastClipTimestamp < 100L && hash == lastClipHash) return
            lastClipTimestamp = timestamp
            lastClipHash = hash
        }
        launch {
            mutex.withLock {
                val srcPkg = lastActivePackage
                val rawBean = DatabaseBean.fromClipData(clip, srcPkg) ?: return@withLock
                val text = rawBean.text
                if (text.isNullOrBlank()) return@withLock
                if (text.matchesAny(outputRules) ||
                    text.removeRegexSet(compareRules).isEmpty()
                ) {
                    return@withLock
                }
                val autoTags = AutoTagRuleManager.evaluate(text, srcPkg)
                val formattedAuto = DatabaseBean.formatTagList(autoTags)
                val bean = rawBean.copy(
                    autoTags = formattedAuto,
                    tags = formattedAuto,
                )
                try {
                    clbDao.find(text)?.let { existing ->
                        val merged = DatabaseBean.formatTagList(existing.manualTagList() + autoTags)
                        val updated = existing.copy(time = bean.time, autoTags = formattedAuto, tags = merged)
                        updateLastBean(updated)
                        clbDao.updateTime(existing.id, bean.time)
                        clbDao.updateAutoTags(existing.id, formattedAuto, merged)
                        return@withLock
                    }
                    val insertedBean =
                        clbDb.withTransaction {
                            val rowId = clbDao.insert(bean)
                            removeOutdated()
                            updateItemCount()
                            clbDao.get(rowId) ?: bean
                        }
                    updateLastBean(insertedBean)
                    updateItemCount()
                } catch (exception: Exception) {
                    Timber.w("Failed to update clipboard database: $exception")
                    updateLastBean(bean)
                }
            }
        }
    }

    private suspend fun removeOutdated() {
        // 定制版：剪贴板存储条数无上限，不自动淘汰历史记录
    }
}
