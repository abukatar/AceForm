package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [SwingAnalysisEntity::class, TrainingDrillEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AceFormDatabase : RoomDatabase() {
    abstract fun swingDao(): SwingDao

    companion object {
        @Volatile
        private var INSTANCE: AceFormDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE swing_analyses ADD COLUMN phaseTimestampsMsJson TEXT NOT NULL DEFAULT '[]'"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE swing_analyses ADD COLUMN isBaselineAnchor INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE swing_analyses ADD COLUMN checkpointsJson TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    "ALTER TABLE swing_analyses ADD COLUMN anchorComparisonNote TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        fun getInstance(context: Context): AceFormDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AceFormDatabase::class.java,
                    "aceform_coach.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
