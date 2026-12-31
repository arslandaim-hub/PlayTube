/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.arslandaim.playtube.data.local.ChannelAffinityDao
import com.arslandaim.playtube.data.local.DownloadDao
import com.arslandaim.playtube.data.local.FavoriteDao
import com.arslandaim.playtube.data.local.HistoryDao
import com.arslandaim.playtube.data.local.NotificationStateDao
import com.arslandaim.playtube.data.local.PlayTubeDatabase
import com.arslandaim.playtube.data.local.PlaylistFavoriteDao
import com.arslandaim.playtube.data.local.RelatedGraphDao
import com.arslandaim.playtube.data.local.SearchHistoryDao
import com.arslandaim.playtube.data.local.ShortsInterestDao
import com.arslandaim.playtube.data.local.SubscriptionDao
import com.arslandaim.playtube.data.local.UserInterestDao
import com.arslandaim.playtube.data.local.BlacklistDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    internal fun addColumnIfMissing(
        db: SupportSQLiteDatabase,
        table: String,
        column: String,
        columnDefinition: String
    ) {
        val existingColumns = mutableSetOf<String>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) {
                    existingColumns.add(cursor.getString(nameIdx))
                }
            }
        }
        if (column !in existingColumns) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $columnDefinition")
        }
    }

    internal fun createAllTablesIfNotExists(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `downloads` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `filePath` TEXT NOT NULL, `totalSize` INTEGER NOT NULL, `downloadedSize` INTEGER NOT NULL, `status` TEXT NOT NULL, `quality` TEXT, `format` TEXT, `videoUrl` TEXT, `audioUrl` TEXT, `playlistId` TEXT, `playlistTitle` TEXT, `subtitlePath` TEXT, `subtitleLanguage` TEXT, PRIMARY KEY(`videoId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `progressMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_timestamp` ON `history` (`timestamp`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `favorites` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `duration` INTEGER NOT NULL DEFAULT 0, `viewCount` INTEGER NOT NULL DEFAULT 0, `uploadDate` TEXT, PRIMARY KEY(`videoId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_timestamp` ON `favorites` (`timestamp`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `subscriptions` (`channelId` TEXT NOT NULL, `name` TEXT NOT NULL, `thumbnailUrl` TEXT, `subscriberCount` INTEGER, `notificationsEnabled` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`channelId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`query`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_search_history_timestamp` ON `search_history` (`timestamp`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `playlist_favorites` (`playlistId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`playlistId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `user_interests` (`keyword` TEXT NOT NULL, `weight` REAL NOT NULL, `lastUpdated` INTEGER NOT NULL, PRIMARY KEY(`keyword`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `blacklist` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT, `thumbnailUrl` TEXT, `createdAt` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_playlist_videos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, `videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `duration` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, FOREIGN KEY(`playlistId`) REFERENCES `local_playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_playlist_videos_playlistId` ON `local_playlist_videos` (`playlistId`)")
        // Deduplicate any pre-unique-index rows so CREATE UNIQUE INDEX never throws SQLiteConstraintException
        db.execSQL(
            "DELETE FROM `local_playlist_videos` WHERE `id` NOT IN (" +
                "SELECT MIN(`id`) FROM `local_playlist_videos` GROUP BY `playlistId`, `videoId`" +
            ")"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_local_playlist_videos_playlistId_videoId` ON `local_playlist_videos` (`playlistId`, `videoId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `feed_cache` (`feedKey` TEXT NOT NULL, `videos` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`feedKey`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `download_missions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `quality` TEXT NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `outputFilePath` TEXT, `creationTime` INTEGER NOT NULL, `videoUrl` TEXT, `audioUrl` TEXT, `format` TEXT, `subtitleUrl` TEXT, `subtitlePath` TEXT, `subtitleLanguage` TEXT)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `download_chunks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `missionId` INTEGER NOT NULL, `chunkIndex` INTEGER NOT NULL, `startByte` INTEGER NOT NULL, `endByte` INTEGER NOT NULL, `bytesDownloaded` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `type` TEXT NOT NULL, FOREIGN KEY(`missionId`) REFERENCES `download_missions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_chunks_missionId` ON `download_chunks` (`missionId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `shorts_interests` (`keyword` TEXT NOT NULL, `weight` REAL NOT NULL, `lastUpdated` INTEGER NOT NULL, PRIMARY KEY(`keyword`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `channel_notification_state` (`channelId` TEXT NOT NULL, `lastSeenPublishedAt` INTEGER NOT NULL, `lastSeenVideoId` TEXT, `lastCheckedAt` INTEGER NOT NULL, PRIMARY KEY(`channelId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `notified_videos` (`videoId` TEXT NOT NULL, `channelId` TEXT NOT NULL, `notifiedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notified_videos_notifiedAt` ON `notified_videos` (`notifiedAt`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `related_graph_edges` (`edgeKey` TEXT NOT NULL, `sourceVideoId` TEXT NOT NULL, `candidateVideoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `uploaderUrl` TEXT, `uploaderThumbnailUrl` TEXT, `viewCount` INTEGER NOT NULL, `uploadDate` TEXT, `duration` INTEGER NOT NULL, `inferredTopic` TEXT, `edgeWeight` REAL NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`edgeKey`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_graph_edges_candidateVideoId` ON `related_graph_edges` (`candidateVideoId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_graph_edges_timestamp` ON `related_graph_edges` (`timestamp`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `channel_affinity` (`channelKey` TEXT NOT NULL, `channelId` TEXT, `channelName` TEXT NOT NULL, `thumbnailUrl` TEXT, `affinityScore` REAL NOT NULL, `watchCount` INTEGER NOT NULL, `avgCompletionRatio` REAL NOT NULL, `dominantTopic` TEXT, `dismissCount` INTEGER NOT NULL, `lastWatchedAt` INTEGER NOT NULL, PRIMARY KEY(`channelKey`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_channel_affinity_affinityScore` ON `channel_affinity` (`affinityScore`)")
    }

    internal fun ensureAllLegacyColumnsPresent(db: SupportSQLiteDatabase) {
        // downloads (v1..v16 additions)
        addColumnIfMissing(db, "downloads", "quality", "TEXT")
        addColumnIfMissing(db, "downloads", "format", "TEXT")
        addColumnIfMissing(db, "downloads", "videoUrl", "TEXT")
        addColumnIfMissing(db, "downloads", "audioUrl", "TEXT")
        addColumnIfMissing(db, "downloads", "playlistId", "TEXT")
        addColumnIfMissing(db, "downloads", "playlistTitle", "TEXT")
        addColumnIfMissing(db, "downloads", "subtitlePath", "TEXT")
        addColumnIfMissing(db, "downloads", "subtitleLanguage", "TEXT")

        // history
        addColumnIfMissing(db, "history", "progressMs", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "history", "durationMs", "INTEGER NOT NULL DEFAULT 0")

        // favorites (v21 additions)
        addColumnIfMissing(db, "favorites", "duration", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "favorites", "viewCount", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "favorites", "uploadDate", "TEXT")

        // subscriptions (v18 addition + legacy nullable cols)
        addColumnIfMissing(db, "subscriptions", "thumbnailUrl", "TEXT")
        addColumnIfMissing(db, "subscriptions", "subscriberCount", "INTEGER")
        addColumnIfMissing(db, "subscriptions", "notificationsEnabled", "INTEGER NOT NULL DEFAULT 1")

        // local_playlists & local_playlist_videos
        addColumnIfMissing(db, "local_playlists", "description", "TEXT")
        addColumnIfMissing(db, "local_playlists", "thumbnailUrl", "TEXT")
        addColumnIfMissing(db, "local_playlists", "createdAt", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "local_playlist_videos", "duration", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "local_playlist_videos", "addedAt", "INTEGER NOT NULL DEFAULT 0")

        // download_missions (v1..v16 additions)
        addColumnIfMissing(db, "download_missions", "outputFilePath", "TEXT")
        addColumnIfMissing(db, "download_missions", "creationTime", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "download_missions", "videoUrl", "TEXT")
        addColumnIfMissing(db, "download_missions", "audioUrl", "TEXT")
        addColumnIfMissing(db, "download_missions", "format", "TEXT")
        addColumnIfMissing(db, "download_missions", "subtitleUrl", "TEXT")
        addColumnIfMissing(db, "download_missions", "subtitlePath", "TEXT")
        addColumnIfMissing(db, "download_missions", "subtitleLanguage", "TEXT")

        // download_chunks
        addColumnIfMissing(db, "download_chunks", "bytesDownloaded", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "download_chunks", "isCompleted", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "download_chunks", "type", "TEXT NOT NULL DEFAULT 'VIDEO'")
    }

    internal fun buildAllMigrations(): Array<Migration> {
        val migration15To16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "downloads", "subtitlePath", "TEXT")
                addColumnIfMissing(db, "downloads", "subtitleLanguage", "TEXT")
                addColumnIfMissing(db, "download_missions", "subtitleUrl", "TEXT")
                addColumnIfMissing(db, "download_missions", "subtitlePath", "TEXT")
                addColumnIfMissing(db, "download_missions", "subtitleLanguage", "TEXT")
            }
        }

        val migration16To17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `shorts_history` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `uploaderUrl` TEXT, `timestamp` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `watchTimeMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_shorts_history_timestamp` ON `shorts_history` (`timestamp`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `shorts_interests` (`keyword` TEXT NOT NULL, `weight` REAL NOT NULL, `lastUpdated` INTEGER NOT NULL, PRIMARY KEY(`keyword`))")
            }
        }

        val migration17To18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "subscriptions", "notificationsEnabled", "INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE TABLE IF NOT EXISTS `channel_notification_state` (`channelId` TEXT NOT NULL, `lastSeenPublishedAt` INTEGER NOT NULL, `lastSeenVideoId` TEXT, `lastCheckedAt` INTEGER NOT NULL, PRIMARY KEY(`channelId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `notified_videos` (`videoId` TEXT NOT NULL, `channelId` TEXT NOT NULL, `notifiedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notified_videos_notifiedAt` ON `notified_videos` (`notifiedAt`)")
            }
        }

        val migration18To19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_shorts_history_timestamp`")
                db.execSQL("DROP TABLE IF EXISTS `shorts_history`")
            }
        }

        val migration19To20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `related_graph_edges` (`edgeKey` TEXT NOT NULL, `sourceVideoId` TEXT NOT NULL, `candidateVideoId` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `uploaderName` TEXT NOT NULL, `uploaderUrl` TEXT, `uploaderThumbnailUrl` TEXT, `viewCount` INTEGER NOT NULL, `uploadDate` TEXT, `duration` INTEGER NOT NULL, `inferredTopic` TEXT, `edgeWeight` REAL NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`edgeKey`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_graph_edges_candidateVideoId` ON `related_graph_edges` (`candidateVideoId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_graph_edges_timestamp` ON `related_graph_edges` (`timestamp`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `channel_affinity` (`channelKey` TEXT NOT NULL, `channelId` TEXT, `channelName` TEXT NOT NULL, `thumbnailUrl` TEXT, `affinityScore` REAL NOT NULL, `watchCount` INTEGER NOT NULL, `avgCompletionRatio` REAL NOT NULL, `dominantTopic` TEXT, `dismissCount` INTEGER NOT NULL, `lastWatchedAt` INTEGER NOT NULL, PRIMARY KEY(`channelKey`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_channel_affinity_affinityScore` ON `channel_affinity` (`affinityScore`)")
            }
        }

        val migration20To21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "favorites", "duration", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "favorites", "viewCount", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "favorites", "uploadDate", "TEXT")
            }
        }

        val migration21To22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_history` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT, `album` TEXT, `albumId` TEXT, `thumbnailUrl` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, `skipCount` INTEGER NOT NULL, `avgCompletionRatio` REAL NOT NULL, `moodTag` TEXT, `lastPlayedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_history_lastPlayedAt` ON `music_history` (`lastPlayedAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_likes` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT, `album` TEXT, `albumId` TEXT, `thumbnailUrl` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `isLiked` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_likes_isLiked_updatedAt` ON `music_likes` (`isLiked`, `updatedAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_artist_affinity` (`artistKey` TEXT NOT NULL, `artistId` TEXT, `artistName` TEXT NOT NULL, `thumbnailUrl` TEXT, `affinityScore` REAL NOT NULL, `playCount` INTEGER NOT NULL, `skipCount` INTEGER NOT NULL, `likeCount` INTEGER NOT NULL, `dominantMood` TEXT, `lastListenedAt` INTEGER NOT NULL, PRIMARY KEY(`artistKey`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_artist_affinity_affinityScore` ON `music_artist_affinity` (`affinityScore`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_co_play_graph` (`edgeKey` TEXT NOT NULL, `sourceVideoId` TEXT NOT NULL, `candidateVideoId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT, `album` TEXT, `albumId` TEXT, `thumbnailUrl` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `weight` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`edgeKey`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_co_play_graph_candidateVideoId` ON `music_co_play_graph` (`candidateVideoId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_co_play_graph_updatedAt` ON `music_co_play_graph` (`updatedAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT, `thumbnailUrl` TEXT, `remoteBrowseId` TEXT, `isAlbum` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_playlist_tracks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, `videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT, `album` TEXT, `albumId` TEXT, `thumbnailUrl` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `position` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_music_playlist_tracks_playlistId_videoId` ON `music_playlist_tracks` (`playlistId`, `videoId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_playlist_tracks_playlistId_position` ON `music_playlist_tracks` (`playlistId`, `position`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_downloads` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT, `album` TEXT, `albumId` TEXT, `thumbnailUrl` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `filePath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `bitrateKbps` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `downloadedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_downloads_status_downloadedAt` ON `music_downloads` (`status`, `downloadedAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `music_search_history` (`query` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`query`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_music_search_history_timestamp` ON `music_search_history` (`timestamp`)")
            }
        }

        val legacyMigrations = (1..14).map { startVersion ->
            object : Migration(startVersion, 21) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    createAllTablesIfNotExists(db)
                    ensureAllLegacyColumnsPresent(db)
                    db.execSQL("DROP INDEX IF EXISTS `index_shorts_history_timestamp`")
                    db.execSQL("DROP TABLE IF EXISTS `shorts_history`")
                }
            } as Migration
        }
        return (legacyMigrations + migration15To16 + migration16To17 + migration17To18 + migration18To19 + migration19To20 + migration20To21 + migration21To22).toTypedArray()
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PlayTubeDatabase {
        return Room.databaseBuilder(
            context,
            PlayTubeDatabase::class.java,
            "playtube_db"
        )
        .addMigrations(*buildAllMigrations())
        .fallbackToDestructiveMigrationOnDowngrade(false)
        .build()
    }

    @Provides
    fun provideDownloadDao(database: PlayTubeDatabase): DownloadDao {
        return database.downloadDao()
    }

    @Provides
    fun provideHistoryDao(database: PlayTubeDatabase): HistoryDao {
        return database.historyDao()
    }

    @Provides
    fun provideFavoriteDao(database: PlayTubeDatabase): FavoriteDao {
        return database.favoriteDao()
    }

    @Provides
    fun providePlaylistFavoriteDao(database: PlayTubeDatabase): PlaylistFavoriteDao {
        return database.playlistFavoriteDao()
    }

    @Provides
    fun provideSubscriptionDao(database: PlayTubeDatabase): SubscriptionDao {
        return database.subscriptionDao()
    }

    @Provides
    fun provideSearchHistoryDao(database: PlayTubeDatabase): SearchHistoryDao {
        return database.searchHistoryDao()
    }

    @Provides
    fun provideUserInterestDao(database: PlayTubeDatabase): UserInterestDao {
        return database.userInterestDao()
    }

    @Provides
    fun provideBlacklistDao(database: PlayTubeDatabase): BlacklistDao {
        return database.blacklistDao()
    }

    @Provides
    fun provideLocalPlaylistDao(database: PlayTubeDatabase): com.arslandaim.playtube.data.local.LocalPlaylistDao {
        return database.localPlaylistDao()
    }

    @Provides
    fun provideFeedCacheDao(database: PlayTubeDatabase): com.arslandaim.playtube.data.local.FeedCacheDao {
        return database.feedCacheDao()
    }

    @Provides
    fun provideMissionDao(database: PlayTubeDatabase): com.arslandaim.playtube.data.local.MissionDao {
        return database.missionDao()
    }

    @Provides
    fun provideShortsInterestDao(database: PlayTubeDatabase): ShortsInterestDao {
        return database.shortsInterestDao()
    }

    @Provides
    fun provideNotificationStateDao(database: PlayTubeDatabase): NotificationStateDao {
        return database.notificationStateDao()
    }

    @Provides
    fun provideRelatedGraphDao(database: PlayTubeDatabase): RelatedGraphDao {
        return database.relatedGraphDao()
    }

    @Provides
    fun provideChannelAffinityDao(database: PlayTubeDatabase): ChannelAffinityDao {
        return database.channelAffinityDao()
    }

    @Provides
    fun provideMusicDao(database: PlayTubeDatabase): com.arslandaim.playtube.data.local.music.MusicDao {
        return database.musicDao()
    }
}
