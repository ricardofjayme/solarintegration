package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [SolarReadingEntity::class, EnergyPeriodEntity::class, DailyHistoryEntity::class],
  version = 3,
  exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun solarReadingDao(): SolarReadingDao

  abstract fun energyPeriodDao(): EnergyPeriodDao

  abstract fun dailyHistoryDao(): DailyHistoryDao

  companion object {
    @Volatile private var instance: AppDatabase? = null

    private val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `energy_periods` (
              `periodKey` TEXT NOT NULL,
              `granularity` TEXT NOT NULL,
              `dateIso` TEXT NOT NULL,
              `hoymilesKwh` REAL NOT NULL,
              `hyxiKwh` REAL NOT NULL,
              `totalKwh` REAL NOT NULL,
              `hoymilesAvailable` INTEGER NOT NULL,
              `hyxiAvailable` INTEGER NOT NULL,
              `updatedAtMillis` INTEGER NOT NULL,
              PRIMARY KEY(`periodKey`)
            )
            """.trimIndent()
          )
        }
      }

    private val MIGRATION_2_3 =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `daily_history` (
              `date` TEXT NOT NULL,
              `hoymilesKwh` REAL NOT NULL,
              `hyxiKwh` REAL NOT NULL,
              `totalKwh` REAL NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              PRIMARY KEY(`date`)
            )
            """.trimIndent()
          )
        }
      }

    fun getInstance(context: Context): AppDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "solar_sync_db",
              )
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
