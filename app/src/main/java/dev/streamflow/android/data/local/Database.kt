package dev.streamflow.android.data.local

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.streamflow.android.data.local.dao.*
import dev.streamflow.android.data.local.entity.*

@Database(
    entities = [
        WatchHistoryEntity::class,
        LocalSubscriptionEntity::class,
        LocalPlaylistEntity::class,
        LocalPlaylistVideoEntity::class,
        DownloadEntity::class,
        SearchHistoryEntity::class,
        BlockedChannelEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class StreamFlowDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun playlistDao(): LocalPlaylistDao
    abstract fun downloadDao(): DownloadDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun blockedChannelDao(): BlockedChannelDao

    companion object {
        /** v2 added the `blocked_channels` table; preserve all user data on upgrade. */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `blocked_channels` (
                        `channelId` TEXT NOT NULL,
                        `channelName` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `blockedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`channelId`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
