package com.sszsj.plusone.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FreebieDao {

    @Query("SELECT * FROM freebies ORDER BY (endAt IS NULL) ASC, endAt ASC")
    fun observeAll(): Flow<List<FreebieEntity>>

    @Query("SELECT * FROM freebies WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): FreebieEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<FreebieEntity>)

    @Query("UPDATE freebies SET claimStatus = :status WHERE id = :id")
    suspend fun setClaimStatus(id: String, status: String)

    @Query("SELECT id AS id, claimStatus AS claimStatus FROM freebies")
    suspend fun claimStates(): List<ClaimStateRow>

    @Query("DELETE FROM freebies")
    suspend fun clear()

    @Query("DELETE FROM freebies WHERE endAt IS NOT NULL AND endAt < :threshold")
    suspend fun deleteEndedBefore(threshold: Long)

    @Query("SELECT COUNT(*) FROM freebies")
    suspend fun count(): Int

    /**
     * 整体替换：本地状态先取出来、按 id 合并回去，再落库。
     * 用整体替换而不是 upsert，是为了让"服务端已删除的条目"也真的消失。
     */
    @Transaction
    suspend fun replaceAll(items: List<FreebieEntity>) {
        val kept = claimStates().associate { it.id to it.claimStatus }
        val merged = items.map { fresh ->
            val local = kept[fresh.id]
            if (local != null) fresh.copy(claimStatus = local) else fresh
        }
        clear()
        insertAll(merged)
    }
}
