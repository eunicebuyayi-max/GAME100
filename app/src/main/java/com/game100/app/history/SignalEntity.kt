package com.game100.app.history

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "signals")
data class SignalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pair: String,
    val direction: String,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val takeProfit2: Double,
    val rangeTop: Double,
    val rangeBottom: Double,
    val rangeMiddle: Double,
    val sweepWick: Double,
    val score: Int,
    val status: String = "ACTIVE",
    val createdAtEpochMs: Long
)
