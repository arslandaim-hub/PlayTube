/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.VideoUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ShortsViewModel @Inject constructor(
    private val videoRepository: VideoRepository
) : ViewModel() {

    private val _shorts = MutableStateFlow<List<VideoItem>>(emptyList())
    val shorts: StateFlow<List<VideoItem>> = _shorts.asStateFlow()

    private val loadedSeeds = mutableSetOf<String>()

    fun initShorts(initialVideoId: String) {
        if (initialVideoId.isNotBlank()) {
            if (loadedSeeds.contains(initialVideoId)) return
            loadedSeeds.add(initialVideoId)

            // Seed with initial item
            val initialItem = VideoItem(
                id = initialVideoId,
                title = "Loading...",
                thumbnailUrl = VideoUtils.getThumbnailForList(initialVideoId),
                uploaderName = "",
                uploaderUrl = null,
                viewCount = 0,
                uploadDate = null,
                duration = 0,
                isShort = true
            )
            _shorts.value = listOf(initialItem)

            // Discover more Shorts asynchronously
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val bundle = videoRepository.getStreamBundle(initialVideoId)
                    val relatedShorts = bundle.relatedVideos.filter { VideoUtils.isShort(it) }
                    if (relatedShorts.isNotEmpty()) {
                        _shorts.value = (_shorts.value + relatedShorts).distinctBy { it.id }
                    } else {
                        val trending = videoRepository.getTrendingVideos().items
                        val trendingShorts = trending.filter { VideoUtils.isShort(it) }
                        if (trendingShorts.isNotEmpty()) {
                            _shorts.value = (_shorts.value + trendingShorts).distinctBy { it.id }
                        }
                    }
                } catch (_: Exception) {
                    // Fallback to trending
                    try {
                        val trending = videoRepository.getTrendingVideos().items
                        val trendingShorts = trending.filter { VideoUtils.isShort(it) }
                        if (trendingShorts.isNotEmpty()) {
                            _shorts.value = (_shorts.value + trendingShorts).distinctBy { it.id }
                        }
                    } catch (_: Exception) {}
                }
            }
        } else {
            // Opened directly from bottom bar "Shorts" tab without a specific video!
            if (_shorts.value.isNotEmpty()) return
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val trending = videoRepository.getTrendingVideos().items
                    val trendingShorts = trending.filter { VideoUtils.isShort(it) }
                    if (trendingShorts.isNotEmpty()) {
                        _shorts.value = trendingShorts
                    } else {
                        val searchResult = videoRepository.getTrendingVideos().items
                        _shorts.value = searchResult.map { it.copy(isShort = true) }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun loadMoreRelated(videoId: String) {
        if (loadedSeeds.contains(videoId)) return
        loadedSeeds.add(videoId)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bundle = videoRepository.getStreamBundle(videoId)
                val relatedShorts = bundle.relatedVideos.filter { VideoUtils.isShort(it) }
                if (relatedShorts.isNotEmpty()) {
                    _shorts.value = (_shorts.value + relatedShorts).distinctBy { it.id }
                }
            } catch (_: Exception) {}
        }
    }
}
