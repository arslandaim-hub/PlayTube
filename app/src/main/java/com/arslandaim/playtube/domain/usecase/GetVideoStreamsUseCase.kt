/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.repository.VideoRepository
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class GetVideoStreamsUseCase @Inject constructor(
    private val repository: VideoRepository
) {
    suspend operator fun invoke(videoId: String, forceRefresh: Boolean = false): Result<StreamBundle> {
        return try {
            Result.success(repository.getStreamBundle(videoId, forceRefresh))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Result.failure(e)
        }
    }

    suspend fun fetchFastPlayable(videoId: String, forceRefresh: Boolean = false): Result<StreamBundle> {
        return try {
            Result.success(repository.getFastPlayableStreamBundle(videoId, forceRefresh))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Result.failure(e)
        }
    }

    suspend fun cacheEnriched(videoId: String, bundle: StreamBundle) {
        repository.cacheEnrichedStreamBundle(videoId, bundle)
    }
}
