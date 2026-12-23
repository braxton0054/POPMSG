package com.example.online.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Completely separate Room database for Online Chat & P2P File Sharing.
 * Keeps SMS customization storage (`popmsg_database`) strictly untouched.
 */
@Database(
    entities = [
        OnlineProfileEntity::class,
        OnlineContactEntity::class,
        OnlineConversationEntity::class,
        OnlineMessageEntity::class,
        OnlineCallLogEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class OnlineDatabase : RoomDatabase() {
    abstract fun onlineDao(): OnlineDao

    companion object {
        @Volatile
        private var INSTANCE: OnlineDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `online_call_logs` (
                        `callId` TEXT NOT NULL,
                        `peerUserId` TEXT NOT NULL,
                        `peerDisplayName` TEXT NOT NULL,
                        `peerPhoneNumber` TEXT NOT NULL,
                        `isOutgoing` INTEGER NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `recordingPath` TEXT,
                        `isSeen` INTEGER NOT NULL,
                        PRIMARY KEY(`callId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_call_logs_startedAt` ON `online_call_logs` (`startedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_call_logs_outcome` ON `online_call_logs` (`outcome`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_call_logs_isSeen` ON `online_call_logs` (`isSeen`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE online_conversations ADD COLUMN disappearAfterSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE online_messages ADD COLUMN replyToMessageId TEXT")
                db.execSQL("ALTER TABLE online_messages ADD COLUMN replyToPreview TEXT")
                db.execSQL("ALTER TABLE online_messages ADD COLUMN expiresAtMs INTEGER")
                db.execSQL("ALTER TABLE online_messages ADD COLUMN audioDurationSec INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): OnlineDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OnlineDatabase::class.java,
                    "online_chat_database"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
