/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicCoPlayEntity
import com.arslandaim.playtube.data.local.music.MusicDao
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistTrackEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity

@Database(
    entities = [
        DownloadEntity::class,
        HistoryEntity::class,
        FavoriteEntity::class,
        SubscriptionEntity::class,
        SearchHistoryEntity::class,
        PlaylistFavoriteEntity::class,
        UserInterestEntity::class,
        BlacklistEntity::class,
        LocalPlaylistEntity::class,
        LocalPlaylistVideoEntity::class,
        FeedCacheEntity::class,
        DownloadMissionEntity::class,
        DownloadChunkEntity::class,
        ShortsInterestEntity::class,
        ChannelNotificationStateEntity::class,
        NotifiedVideoEntity::class,
        RelatedGraphEntity::class,
        ChannelAffinityEntity::class,
        MusicHistoryEntity::class,
        MusicLikeEntity::class,
        MusicArtistAffinityEntity::class,
        MusicCoPlayEntity::class,
        MusicPlaylistEntity::class,
        MusicPlaylistTrackEntity::class,
        MusicDownloadEntity::class,
        MusicSearchHistoryEntity::class
    ],
    version = 22
)
@TypeConverters(Converters::class)
abstract class PlayTubeDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun missionDao(): MissionDao
    abstract fun historyDao(): HistoryDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun playlistFavoriteDao(): PlaylistFavoriteDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun userInterestDao(): UserInterestDao
    abstract fun blacklistDao(): BlacklistDao
    abstract fun localPlaylistDao(): LocalPlaylistDao
    abstract fun feedCacheDao(): FeedCacheDao
    abstract fun shortsInterestDao(): ShortsInterestDao
    abstract fun notificationStateDao(): NotificationStateDao
    abstract fun relatedGraphDao(): RelatedGraphDao
    abstract fun channelAffinityDao(): ChannelAffinityDao
    abstract fun musicDao(): MusicDao
}
