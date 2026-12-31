package com.game100.app.history

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [SignalEntity::class], version = 1, exportSchema = false)
abstract class SignalDatabase : RoomDatabase() {
    abstract fun signalDao(): SignalDao

    companion object {
        @Volatile private var INSTANCE: SignalDatabase? = null
        fun get(context: Context): SignalDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, SignalDatabase::class.java, "game100-signals.db")
                .build().also { INSTANCE = it }
        }
    }
}
