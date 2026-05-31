package com.study.clock.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [ConcentrationRecord::class], version = 2, exportSchema = false)
abstract class HomeworkDatabase : RoomDatabase() {
    abstract fun concentrationDao(): ConcentrationDao

    companion object {
        @Volatile
        private var INSTANCE: HomeworkDatabase? = null

        fun getDatabase(context: Context): HomeworkDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    HomeworkDatabase::class.java,
                    "homework_database"
                ).fallbackToDestructiveMigration().build()
                INSTANCE = instance
                instance
            }
        }
    }
}
