package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SipAccountEntity::class,
        CallLogEntity::class,
        SipContactEntity::class,
        CallRecordingEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class VoxSipDatabase : RoomDatabase() {
    abstract fun sipAccountDao(): SipAccountDao
    abstract fun callLogDao(): CallLogDao
    abstract fun sipContactDao(): SipContactDao
    abstract fun callRecordingDao(): CallRecordingDao

    companion object {
        @Volatile
        private var INSTANCE: VoxSipDatabase? = null

        fun getInstance(context: Context): VoxSipDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VoxSipDatabase::class.java,
                    "rm_caller.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
