package com.study.clock.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE concentration_records ADD COLUMN plannedSeconds INTEGER NOT NULL DEFAULT 0"
        )
        database.execSQL(
            "ALTER TABLE concentration_records ADD COLUMN drowsySeconds INTEGER NOT NULL DEFAULT 0"
        )
        database.execSQL(
            "ALTER TABLE concentration_records ADD COLUMN outOfFrameSeconds INTEGER NOT NULL DEFAULT 0"
        )
    }
}

@Database(entities = [ConcentrationRecord::class], version = 3, exportSchema = false)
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
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
