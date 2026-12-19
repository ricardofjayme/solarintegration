package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [SolarReadingEntity::class, EnergyPeriodEntity::class, DailyHistoryEntity::class],
  version = 5,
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

    private val MIGRATION_3_4 =
      object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE `daily_history` ADD COLUMN `livoltekKwh` REAL NOT NULL DEFAULT 0.0")
          db.execSQL("ALTER TABLE `daily_history` ADD COLUMN `livoltekCharges` INTEGER NOT NULL DEFAULT 0")
          db.execSQL("ALTER TABLE `energy_periods` ADD COLUMN `livoltekKwh` REAL NOT NULL DEFAULT 0.0")
          db.execSQL("ALTER TABLE `energy_periods` ADD COLUMN `livoltekCharges` INTEGER NOT NULL DEFAULT 0")
          db.execSQL("ALTER TABLE `energy_periods` ADD COLUMN `livoltekAvailable` INTEGER NOT NULL DEFAULT 0")
        }
      }

    private val MIGRATION_4_5 =
      object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE `daily_history` ADD COLUMN `tuyaImportKwh` REAL NOT NULL DEFAULT 0.0")
          db.execSQL("ALTER TABLE `daily_history` ADD COLUMN `tuyaExportKwh` REAL NOT NULL DEFAULT 0.0")
          db.execSQL("ALTER TABLE `energy_periods` ADD COLUMN `tuyaImportKwh` REAL NOT NULL DEFAULT 0.0")
          db.execSQL("ALTER TABLE `energy_periods` ADD COLUMN `tuyaExportKwh` REAL NOT NULL DEFAULT 0.0")
          db.execSQL("ALTER TABLE `energy_periods` ADD COLUMN `tuyaAvailable` INTEGER NOT NULL DEFAULT 0")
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
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
