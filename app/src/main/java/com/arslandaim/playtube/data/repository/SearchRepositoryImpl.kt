/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.PlaylistItem
import com.arslandaim.playtube.domain.model.UploadDateFilter
import com.arslandaim.playtube.domain.model.DurationFilter
import com.arslandaim.playtube.domain.model.SearchTypeFilter
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import javax.inject.Inject

class SearchRepositoryImpl @Inject constructor(
    private val initializer: NewPipeInitializer
) : SearchRepository {
    override suspend fun search(
        query: String,
        sort: SearchSort,
        uploadDate: UploadDateFilter,
        duration: DurationFilter,
        type: SearchTypeFilter
    ): PaginatedList<SearchItem> {
        initializer.ensureInitialized()
        return withContext(Dispatchers.IO) {
            try {
                val youtubeService = ServiceList.YouTube

                val sortFilter = sort.value
                val contentFilters = mutableListOf<String>()
                
                // Base filter: respect explicit type filter, or use "videos" when sorting/filtering video-only criteria
                if (type != SearchTypeFilter.ALL) {
                    contentFilters.add(type.value)
                } else if (sort == SearchSort.UPLOAD_DATE || duration != DurationFilter.ALL || uploadDate != UploadDateFilter.ALL) {
                    contentFilters.add("videos")
                } else {
                    contentFilters.add("all")
                }

                // Add upload date filter if not ALL
                if (uploadDate != UploadDateFilter.ALL) {
                    contentFilters.add(uploadDate.value)
                }

                // Add duration filter if not ALL
                if (duration != DurationFilter.ALL) {
                    contentFilters.add(duration.value)
                }
                
                PTLog.d("SearchRepository", "Searching for: $query with sort: $sortFilter, filters: $contentFilters")
                
                val extractor = youtubeService.getSearchExtractor(
                    query,
                    contentFilters,
                    sortFilter
                )
                extractor.fetchPage()

                val page = extractor.initialPage
                val items = page.items.mapNotNull { item ->
                    when (item) {
                        is StreamInfoItem -> SearchItem.Video(mapToVideoItem(item))
                        is ChannelInfoItem -> SearchItem.Channel(
                            id = item.url, // Usually full URL in NewPipe
                            name = item.name ?: "Unknown Channel",
                            thumbnailUrl = item.thumbnails?.firstOrNull()?.url,
                            subscriberCount = item.subscriberCount,
                            description = item.description
                        )
                        is PlaylistInfoItem -> SearchItem.Playlist(
                            PlaylistItem(
                                id = VideoUtils.extractPlaylistId(item.url),
                                title = item.name ?: "Unknown Playlist",
                                thumbnailUrl = item.thumbnails?.firstOrNull()?.url ?: "",
                                uploaderName = item.uploaderName ?: "Unknown Channel",
                                uploaderUrl = item.uploaderUrl,
                                streamCount = item.streamCount
                            )
                        )
                        else -> null
                    }
                }

                PaginatedList(items, if (page.hasNextPage()) page.nextPage else null)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                PTLog.w("SearchRepository", "Search failed for '$query': ${e.message}")
                throw e
            }
        }
    }

    override suspend fun fetchNextPage(
        query: String,
        sort: SearchSort,
        uploadDate: UploadDateFilter,
        duration: DurationFilter,
        type: SearchTypeFilter,
        page: Page
    ): PaginatedList<SearchItem> {
        initializer.ensureInitialized()
        return withContext(Dispatchers.IO) {
            try {
                val youtubeService = ServiceList.YouTube

                val sortFilter = sort.value
                val contentFilters = mutableListOf<String>()
                
                if (type != SearchTypeFilter.ALL) {
                    contentFilters.add(type.value)
                } else if (sort == SearchSort.UPLOAD_DATE || duration != DurationFilter.ALL || uploadDate != UploadDateFilter.ALL) {
                    contentFilters.add("videos")
                } else {
                    contentFilters.add("all")
                }

                if (uploadDate != UploadDateFilter.ALL) {
                    contentFilters.add(uploadDate.value)
                }

                if (duration != DurationFilter.ALL) {
                    contentFilters.add(duration.value)
                }
                
                PTLog.d("SearchRepository", "Fetching next page for: $query with filters: $contentFilters")
                
                val extractor = youtubeService.getSearchExtractor(
                    query,
                    contentFilters,
                    sortFilter
                )
                val nextPage = extractor.getPage(page)
                
                val items = nextPage.items.mapNotNull { item ->
                    when (item) {
                        is StreamInfoItem -> SearchItem.Video(mapToVideoItem(item))
                        is ChannelInfoItem -> SearchItem.Channel(
                            id = item.url,
                            name = item.name ?: "Unknown Channel",
                            thumbnailUrl = item.thumbnails?.firstOrNull()?.url,
                            subscriberCount = item.subscriberCount,
                            description = item.description
                        )
                        is PlaylistInfoItem -> SearchItem.Playlist(
                            PlaylistItem(
                                id = VideoUtils.extractPlaylistId(item.url),
                                title = item.name ?: "Unknown Playlist",
                                thumbnailUrl = item.thumbnails?.firstOrNull()?.url ?: "",
                                uploaderName = item.uploaderName ?: "Unknown Channel",
                                uploaderUrl = item.uploaderUrl,
                                streamCount = item.streamCount
                            )
                        )
                        else -> null
                    }
                }

                PaginatedList(items, if (nextPage.hasNextPage()) nextPage.nextPage else null)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                PTLog.w("SearchRepository", "Next search page failed for '$query': ${e.message}")
                throw e
            }
        }
    }

    private fun mapToVideoItem(item: StreamInfoItem): VideoItem {
        val videoId = VideoUtils.extractVideoId(item.url)
        val uploadDate = item.textualUploadDate ?: item.uploadDate?.offsetDateTime()?.toLocalDate()?.toString() ?: ""
        val rawUploadDate = item.uploadDate?.instant?.toEpochMilli() ?: VideoUtils.parseTextualUploadDate(item.textualUploadDate)
        val streamType = item.streamType
        val isLive = streamType == StreamType.LIVE_STREAM ||
            streamType == StreamType.AUDIO_LIVE_STREAM ||
            streamType?.name == "LIVE"
        val isShort = !isLive && VideoUtils.isShort(item)
        val thumbnailUrl = if (isShort) {
            item.thumbnails.maxByOrNull { it.width }?.url?.takeIf { it.isNotBlank() }
                ?: VideoUtils.getThumbnailForList(videoId)
        } else {
            VideoUtils.getThumbnailForList(videoId)
        }
        
        return VideoItem(
            id = videoId,
            title = item.name ?: "Unknown Title",
            thumbnailUrl = thumbnailUrl,
            uploaderName = item.uploaderName ?: "Unknown Channel",
            uploaderUrl = item.uploaderUrl ?: "",
            uploaderThumbnailUrl = item.uploaderAvatars?.firstOrNull()?.url,
            viewCount = item.viewCount,
            subscriberCount = null,
            duration = item.duration,
            uploadDate = uploadDate,
            rawUploadDate = rawUploadDate,
            isShort = isShort,
            isLive = isLive
        )
    }

    override suspend fun getSearchSuggestions(query: String): List<String> {
        initializer.ensureInitialized()
        return withContext(Dispatchers.IO) {
            try {
                val youtubeService = ServiceList.YouTube
                youtubeService.suggestionExtractor.suggestionList(query)
            } catch (e: Exception) {
                e.printStackTrace()
                emptyList()
            }
        }
    }
}
