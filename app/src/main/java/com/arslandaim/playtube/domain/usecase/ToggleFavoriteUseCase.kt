/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class ToggleFavoriteUseCase @Inject constructor(
    private val repository: LibraryRepository,
    private val updateUserInterestsUseCase: UpdateUserInterestsUseCase
) {
    suspend operator fun invoke(
        favorite: FavoriteEntity,
        uploaderUrl: String? = null,
        category: String? = null,
        tags: List<String> = emptyList(),
        relatedVideos: List<VideoItem> = emptyList(),
        recordForRecommendations: Boolean = true
    ) {
        val isFavorite = repository.isFavorite(favorite.videoId).first()
        if (isFavorite) {
            repository.removeFromFavorites(favorite)
        } else {
            repository.addToFavorites(favorite)
            if (recordForRecommendations) {
                updateUserInterestsUseCase.recordVideoEngagement(
                    VideoEngagementSignal(
                        videoId = favorite.videoId,
                        title = favorite.title,
                        category = category,
                        tags = tags,
                        uploaderName = favorite.uploaderName,
                        uploaderUrl = uploaderUrl,
                        relatedVideos = relatedVideos,
                        isFavoriteBoost = true
                    )
                )
            }
        }
    }
}
