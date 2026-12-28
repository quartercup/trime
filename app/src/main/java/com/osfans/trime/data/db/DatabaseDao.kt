/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class ClipSortOrder(val label: String) {
    NEWEST("最新优先"),
    OLDEST("最早优先"),
    LONGEST("字数多→少"),
    ALPHA("名称 A→Z"),
    ;

    fun next(): ClipSortOrder = entries[(ordinal + 1) % entries.size]
}

@Dao
interface DatabaseDao {
    @Insert
    suspend fun insert(bean: DatabaseBean): Long

    @Update
    suspend fun update(bean: DatabaseBean)

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET text=:newText WHERE id=:id")
    suspend fun updateText(
        id: Int,
        newText: String,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET pinned=:pinned WHERE id=:id")
    suspend fun updatePinned(
        id: Int,
        pinned: Boolean,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET pinned=:pinned WHERE id IN (:ids)")
    suspend fun updatePinnedByIds(
        ids: List<Int>,
        pinned: Boolean,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET time=:timestamp WHERE id=:id")
    suspend fun updateTime(
        id: Int,
        timestamp: Long,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET tags=:tags WHERE id=:id")
    suspend fun updateTags(
        id: Int,
        tags: String,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET manual_tags=:manualTags, tags=:legacyTags WHERE id=:id")
    suspend fun updateManualTags(
        id: Int,
        manualTags: String,
        legacyTags: String,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET auto_tags=:autoTags, tags=:legacyTags WHERE id=:id")
    suspend fun updateAutoTags(
        id: Int,
        autoTags: String,
        legacyTags: String,
    )

    @Query("UPDATE ${DatabaseBean.TABLE_NAME} SET text=:newText, auto_tags=:autoTags, tags=:legacyTags WHERE id=:id")
    suspend fun updateTextAndAutoTags(
        id: Int,
        newText: String,
        autoTags: String,
        legacyTags: String,
    )

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} ORDER BY pinned DESC, time DESC")
    fun observeAllNewest(): Flow<List<DatabaseBean>>

    @Delete
    suspend fun delete(bean: DatabaseBean)

    @Query("DELETE FROM ${DatabaseBean.TABLE_NAME} WHERE text=:text")
    suspend fun delete(text: String)

    @Query("DELETE FROM ${DatabaseBean.TABLE_NAME} WHERE id=:id")
    suspend fun delete(id: Int)

    @Query("DELETE FROM ${DatabaseBean.TABLE_NAME} WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Int>)

    @Delete
    suspend fun delete(beans: List<DatabaseBean>)

    @Query("DELETE FROM ${DatabaseBean.TABLE_NAME}")
    suspend fun deleteAll()

    @Query("DELETE FROM ${DatabaseBean.TABLE_NAME} WHERE NOT pinned")
    suspend fun deleteAllUnpinned()

    @Query("DELETE FROM ${DatabaseBean.TABLE_NAME} WHERE time<:timestamp AND pinned=0")
    suspend fun deletedUnpinnedEarlierThan(timestamp: Long)

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} ORDER BY pinned DESC, time DESC")
    fun allBeans(): PagingSource<Int, DatabaseBean>

    @Query(
        "SELECT * FROM ${DatabaseBean.TABLE_NAME} " +
            "WHERE (:query = '' OR text LIKE '%' || :query || '%') " +
            "ORDER BY pinned DESC, time DESC",
    )
    fun queryNewest(query: String): PagingSource<Int, DatabaseBean>

    @Query(
        "SELECT * FROM ${DatabaseBean.TABLE_NAME} " +
            "WHERE (:query = '' OR text LIKE '%' || :query || '%') " +
            "ORDER BY pinned DESC, time ASC",
    )
    fun queryOldest(query: String): PagingSource<Int, DatabaseBean>

    @Query(
        "SELECT * FROM ${DatabaseBean.TABLE_NAME} " +
            "WHERE (:query = '' OR text LIKE '%' || :query || '%') " +
            "ORDER BY pinned DESC, LENGTH(text) DESC, time DESC",
    )
    fun queryLongest(query: String): PagingSource<Int, DatabaseBean>

    @Query(
        "SELECT * FROM ${DatabaseBean.TABLE_NAME} " +
            "WHERE (:query = '' OR text LIKE '%' || :query || '%') " +
            "ORDER BY pinned DESC, text ASC",
    )
    fun queryAlpha(query: String): PagingSource<Int, DatabaseBean>

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} ORDER BY pinned DESC, time DESC")
    suspend fun getAllOrderedNewest(): List<DatabaseBean>

    @Query(
        "SELECT id FROM ${DatabaseBean.TABLE_NAME} " +
            "WHERE (:query = '' OR text LIKE '%' || :query || '%') " +
            "ORDER BY pinned DESC, time DESC",
    )
    suspend fun getFilteredIds(query: String): List<Int>

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} WHERE id IN (:ids) ORDER BY pinned DESC, time DESC")
    suspend fun getByIds(ids: List<Int>): List<DatabaseBean>

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} WHERE id=:id LIMIT 1")
    suspend fun get(id: Int): DatabaseBean?

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} WHERE rowId=:rowId LIMIT 1")
    suspend fun get(rowId: Long): DatabaseBean?

    @Query("SELECT EXISTS(SELECT 1 FROM ${DatabaseBean.TABLE_NAME} WHERE pinned=0)")
    suspend fun haveUnpinned(): Boolean

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} WHERE pinned=0")
    suspend fun getAllUnpinned(): List<DatabaseBean>

    @Query("SELECT * FROM ${DatabaseBean.TABLE_NAME} WHERE text=:text LIMIT 1")
    suspend fun find(text: String): DatabaseBean?

    @Query("SELECT COUNT(*) FROM ${DatabaseBean.TABLE_NAME}")
    suspend fun itemCount(): Int
}
