/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

object CollectionHelper : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.Default) {
    private lateinit var cltDb: Database
    private lateinit var cltDao: DatabaseDao

    private val mutex = Mutex()

    private var lastBean: DatabaseBean? = null

    fun init(context: Context) {
        cltDb =
            Room
                .databaseBuilder(context, Database::class.java, "collection.db")
                .addMigrations(Database.MIGRATION_3_4, Database.MIGRATION_4_5, Database.MIGRATION_5_6)
                .build()
        cltDao = cltDb.databaseDao()
    }

    suspend fun insert(bean: DatabaseBean) = cltDao.insert(bean)

    suspend fun get(id: Int) = cltDao.get(id)

    suspend fun haveUnpinned() = cltDao.haveUnpinned()

    fun allBeans() = cltDao.allBeans()

    fun queryBeans(query: String, sort: ClipSortOrder) = when (sort) {
        ClipSortOrder.NEWEST -> cltDao.queryNewest(query)
        ClipSortOrder.OLDEST -> cltDao.queryOldest(query)
        ClipSortOrder.LONGEST -> cltDao.queryLongest(query)
        ClipSortOrder.ALPHA -> cltDao.queryAlpha(query)
    }

    suspend fun getFilteredIds(query: String): List<Int> = cltDao.getFilteredIds(query)

    suspend fun getByIds(ids: List<Int>): List<DatabaseBean> =
        if (ids.isEmpty()) emptyList() else cltDao.getByIds(ids)

    suspend fun pin(id: Int) = cltDao.updatePinned(id, true)

    suspend fun unpin(id: Int) = cltDao.updatePinned(id, false)

    suspend fun pinAll(ids: List<Int>) {
        if (ids.isNotEmpty()) cltDao.updatePinnedByIds(ids, true)
    }

    suspend fun unpinAll(ids: List<Int>) {
        if (ids.isNotEmpty()) cltDao.updatePinnedByIds(ids, false)
    }

    suspend fun deleteByIds(ids: List<Int>) {
        if (ids.isNotEmpty()) cltDao.deleteByIds(ids)
    }

    suspend fun moveToTop(id: Int) {
        val all = cltDao.getAllOrderedNewest()
        val maxTime = all.maxOfOrNull { it.time } ?: System.currentTimeMillis()
        cltDao.updateTime(id, maxOf(System.currentTimeMillis(), maxTime + 1))
    }

    suspend fun moveByDelta(id: Int, delta: Int) {
        val all = cltDao.getAllOrderedNewest()
        val idx = all.indexOfFirst { it.id == id }
        if (idx < 0) return
        val targetIdx = idx + delta
        if (targetIdx !in all.indices) return
        val cur = all[idx]
        val other = all[targetIdx]
        if (cur.pinned != other.pinned) return
        cltDb.withTransaction {
            val tCur = cur.time
            val tOther = other.time
            if (tCur == tOther) {
                cltDao.updateTime(cur.id, if (delta < 0) tOther + 1 else tOther - 1)
            } else {
                cltDao.updateTime(cur.id, tOther)
                cltDao.updateTime(other.id, tCur)
            }
        }
    }

    suspend fun delete(id: Int) = cltDao.delete(id)

    suspend fun deleteAll(skipPinned: Boolean = true) {
        if (skipPinned) {
            cltDao.deleteAllUnpinned()
        } else {
            cltDao.deleteAll()
        }
    }

    suspend fun updateText(
        id: Int,
        text: String,
    ) {
        lastBean?.let {
            if (id == it.id) lastBean = it.copy(text = text)
        }
        cltDao.updateText(id, text)
    }

    fun addNewBean(text: String) {
        launch {
            mutex.withLock {
                val bean = DatabaseBean(text = text)
                if (bean.text.isNullOrBlank()) return@withLock
                try {
                    cltDao.find(text)?.let {
                        lastBean = it.copy(time = bean.time)
                        cltDao.updateTime(it.id, bean.time)
                        return@withLock
                    }
                    val insertedBean = cltDb.withTransaction {
                        val rowId = cltDao.insert(bean)
                        cltDao.get(rowId) ?: bean
                    }
                    lastBean = insertedBean
                } catch (e: Exception) {
                    Timber.w("Failed to update collection database: $e")
                    lastBean = bean
                }
            }
        }
    }
}
