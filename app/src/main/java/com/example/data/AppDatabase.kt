package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ThreadMetaEntity::class,
        MessageReactionEntity::class,
        AppSettingsEntity::class,
        ScheduledSmsEntity::class,
        QuickReplyEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN vaultPinHash TEXT")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN vaultPinSalt TEXT")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN vaultFailedAttempts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN vaultLockoutUntil INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN hideLockedNotifications INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN requestDeliveryReports INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE thread_meta ADD COLUMN preferredSimSubId INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scheduled_sms` (
                        `id` TEXT NOT NULL,
                        `addressKey` TEXT NOT NULL,
                        `rawAddress` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `scheduledAtMs` INTEGER NOT NULL,
                        `subscriptionId` INTEGER,
                        `status` TEXT NOT NULL,
                        `errorDetail` TEXT,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quick_replies` (
                        `id` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "popmsg_database"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
