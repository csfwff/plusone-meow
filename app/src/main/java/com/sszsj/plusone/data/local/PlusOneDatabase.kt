package com.sszsj.plusone.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [FreebieEntity::class], version = 1, exportSchema = false)
abstract class PlusOneDatabase : RoomDatabase() {

    abstract fun freebieDao(): FreebieDao

    companion object {
        @Volatile
        private var instance: PlusOneDatabase? = null

        fun get(context: Context): PlusOneDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                PlusOneDatabase::class.java,
                "plusone.db",
            ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
        }
    }
}
