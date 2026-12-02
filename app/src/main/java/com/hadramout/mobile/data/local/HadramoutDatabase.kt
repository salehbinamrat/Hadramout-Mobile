package com.hadramout.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [NetworkEntity::class, RouterEntity::class], version = 1, exportSchema = true)
abstract class HadramoutDatabase : RoomDatabase() {
    abstract fun networks(): NetworkDao
    abstract fun routers(): RouterDao

    companion object {
        @Volatile private var instance: HadramoutDatabase? = null

        fun get(context: Context): HadramoutDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                HadramoutDatabase::class.java,
                "hadramout.db"
            ).build().also { instance = it }
        }
    }
}
