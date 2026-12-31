package com.game100.app.history

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface SignalDao {
    @Insert
    suspend fun insert(signal: SignalEntity): Long

    @Query("SELECT * FROM signals ORDER BY createdAtEpochMs DESC")
    suspend fun all(): List<SignalEntity>

    @Query("UPDATE signals SET status = :status, stopLoss = :stopLoss WHERE pair = :pair AND createdAtEpochMs = :createdAt")
    suspend fun updateStatus(pair: String, createdAt: Long, status: String, stopLoss: Double)

    @Query("UPDATE signals SET status = :status WHERE id = :id")
    suspend fun setResult(id: Long, status: String)

    @Query("DELETE FROM signals WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM signals")
    suspend fun clear()
}
