/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.DownloadEntity
import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.data.local.HistoryEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.local.DownloadStatus
import com.arslandaim.playtube.data.local.PlaylistFavoriteEntity
import com.arslandaim.playtube.data.local.PlaylistFavoriteDao
import com.arslandaim.playtube.domain.usecase.CancelDownloadUseCase
import com.arslandaim.playtube.domain.usecase.DeleteDownloadUseCase
import com.arslandaim.playtube.domain.usecase.GetDownloadsUseCase
import com.arslandaim.playtube.domain.usecase.GetFavoritesUseCase
import com.arslandaim.playtube.domain.usecase.GetHistoryUseCase
import com.arslandaim.playtube.domain.usecase.GetSubscriptionsUseCase
import com.arslandaim.playtube.domain.usecase.PauseDownloadUseCase
import com.arslandaim.playtube.domain.usecase.ResumeDownloadUseCase
import com.arslandaim.playtube.domain.usecase.SaveToPublicStorageUseCase
import com.arslandaim.playtube.domain.usecase.SyncSubscriptionMetadataUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
import com.arslandaim.playtube.utils.VideoUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val getDownloadsUseCase: GetDownloadsUseCase,
    private val getHistoryUseCase: GetHistoryUseCase,
    private val getFavoritesUseCase: GetFavoritesUseCase,
    private val getSubscriptionsUseCase: GetSubscriptionsUseCase,
    private val deleteDownloadUseCase: DeleteDownloadUseCase,
    private val cancelDownloadUseCase: CancelDownloadUseCase,
    private val pauseDownloadUseCase: PauseDownloadUseCase,
    private val resumeDownloadUseCase: ResumeDownloadUseCase,
    private val saveToPublicStorageUseCase: SaveToPublicStorageUseCase,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val toggleSubscriptionUseCase: ToggleSubscriptionUseCase,
    private val syncSubscriptionMetadataUseCase: SyncSubscriptionMetadataUseCase,
    private val playlistFavoriteDao: PlaylistFavoriteDao,
    private val libraryRepository: com.arslandaim.playtube.domain.repository.LibraryRepository,
    private val videoRepository: com.arslandaim.playtube.domain.repository.VideoRepository,
    private val preferencesManager: com.arslandaim.playtube.data.local.PreferencesManager,
    private val notificationWorkScheduler: com.arslandaim.playtube.workers.NotificationWorkScheduler
) : ViewModel() {

    private val attemptedFavoriteEnrichmentIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    val downloads: StateFlow<List<DownloadEntity>> = getDownloadsUseCase()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedVideoIds: StateFlow<Set<String>> = downloads
        .map { list -> 
            list.filter { it.status == DownloadStatus.COMPLETED }
                .map { it.videoId }
                .toSet() 
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val history: StateFlow<List<HistoryEntity>> = getHistoryUseCase()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favorites: StateFlow<List<FavoriteEntity>> = combine(
        getFavoritesUseCase(),
        history
    ) { favs, historyList ->
        val historyDurationById = HashMap<String, Long>(historyList.size)
        for (item in historyList) {
            if (item.durationMs > 0L) {
                historyDurationById[item.videoId] = item.durationMs / 1000L
            }
        }
        favs.map { fav ->
            if (fav.duration <= 0L) {
                val fallbackDuration = historyDurationById[fav.videoId]
                    ?: videoRepository.getCachedVideoDuration(fav.videoId)
                if (fallbackDuration != null && fallbackDuration > 0L) {
                    fav.copy(duration = fallbackDuration)
                } else {
                    fav
                }
            } else {
                fav
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subscriptions: StateFlow<List<SubscriptionEntity>> = getSubscriptionsUseCase()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isSubscriptionNotificationsEnabled: StateFlow<Boolean> =
        preferencesManager.isSubscriptionNotificationsEnabled
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val playlists: StateFlow<List<PlaylistFavoriteEntity>> = playlistFavoriteDao.getAllPlaylistFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localPlaylists: StateFlow<List<com.arslandaim.playtube.data.local.LocalPlaylistEntity>> = libraryRepository.getLocalPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedVideoIds: StateFlow<Set<String>> = libraryRepository.getAllSavedVideoIds()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _subscriptionSearchQuery = MutableStateFlow("")
    val subscriptionSearchQuery: StateFlow<String> = _subscriptionSearchQuery.asStateFlow()

    private val _offlineSearchQuery = MutableStateFlow("")
    val offlineSearchQuery: StateFlow<String> = _offlineSearchQuery.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    val filteredDownloads: StateFlow<List<DownloadEntity>> = combine(
        downloads,
        _offlineSearchQuery
    ) { list, query ->
        if (query.isBlank()) list
        else list.filter { it.title.contains(query, ignoreCase = true) || it.uploaderName.contains(query, ignoreCase = true) }
    }.flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val storageUsage: StateFlow<StorageInfo> = downloads
        .map { list ->
            val totalBytes = list.sumOf { it.downloadedSize }
            val totalSpace = runCatching {
                android.os.Environment.getDataDirectory().totalSpace
            }.getOrDefault(0L)
            val progressFraction = if (totalSpace > 0L) {
                (totalBytes.toFloat() / totalSpace.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            StorageInfo(
                usedBytes = totalBytes,
                usedText = VideoUtils.formatSize(totalBytes),
                progressFraction = progressFraction
            )
        }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StorageInfo())

    val filteredSubscriptions: StateFlow<List<SubscriptionEntity>> = combine(
        subscriptions,
        _subscriptionSearchQuery
    ) { subs, query ->
        if (query.isBlank()) subs
        else subs.filter { it.name.contains(query, ignoreCase = true) }
    }.flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        syncSubscriptions()
        enrichLegacyFavoriteMetadata()
    }

    private fun enrichLegacyFavoriteMetadata() {
        viewModelScope.launch(Dispatchers.IO) {
            val semaphore = kotlinx.coroutines.sync.Semaphore(3)
            getFavoritesUseCase().collect { favs ->
                val pending = favs
                    .filter { fav ->
                        (fav.duration <= 0L || fav.viewCount <= 0L || fav.uploadDate.isNullOrBlank()) &&
                            !attemptedFavoriteEnrichmentIds.contains(fav.videoId)
                    }
                    .take(25)
                    .filter { attemptedFavoriteEnrichmentIds.add(it.videoId) }

                if (pending.isEmpty()) return@collect

                kotlinx.coroutines.coroutineScope {
                    pending.forEach { fav ->
                        launch {
                            semaphore.acquire()
                            try {
                                val bundle = kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                                    videoRepository.getCachedStreamBundle(fav.videoId)
                                        ?: videoRepository.getStreamBundle(fav.videoId)
                                } ?: return@launch

                                val resolvedDuration = if (fav.duration > 0L) fav.duration else (bundle.durationMs / 1000L).coerceAtLeast(0L)
                                val resolvedViewCount = if (fav.viewCount > 0L) fav.viewCount else bundle.viewCount.coerceAtLeast(0L)
                                val resolvedUploadDate = fav.uploadDate?.takeIf { it.isNotBlank() } ?: bundle.uploadDate?.takeIf { it.isNotBlank() }

                                if (resolvedDuration != fav.duration ||
                                    resolvedViewCount != fav.viewCount ||
                                    resolvedUploadDate != fav.uploadDate
                                ) {
                                    libraryRepository.updateFavoriteMetadata(
                                        videoId = fav.videoId,
                                        duration = resolvedDuration,
                                        viewCount = resolvedViewCount,
                                        uploadDate = resolvedUploadDate
                                    )
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // Best-effort metadata backfill for previously liked videos
                            } finally {
                                semaphore.release()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun syncSubscriptions() {
        viewModelScope.launch {
            runCatching {
                syncSubscriptionMetadataUseCase()
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Subscription metadata sync failed: ${e.message}")
            }
        }
    }

    fun onSubscriptionSearchQueryChange(query: String) {
        _subscriptionSearchQuery.value = query
    }

    fun onOfflineSearchQueryChange(query: String) {
        _offlineSearchQuery.value = query
    }

    fun clearWatchedDownloads() {
        viewModelScope.launch {
            runCatching {
                val watchedIds = history.value
                    .filter { it.durationMs > 0 && it.progressMs.toFloat() / it.durationMs > 0.9f }
                    .map { it.videoId }
                    .toSet()

                var count = 0
                downloads.value.forEach { download ->
                    if (watchedIds.contains(download.videoId) && download.status == DownloadStatus.COMPLETED) {
                        deleteDownloadUseCase(download.videoId)
                        count++
                    }
                }
                if (count > 0) {
                    _snackbarMessage.emit("Cleaned up $count watched download(s)")
                } else {
                    _snackbarMessage.emit("No watched downloads to clean up")
                }
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Failed to clean up downloads: ${e.message}")
                _snackbarMessage.emit("Couldn't clean up watched downloads")
            }
        }
    }

    fun deleteDownload(videoId: String) {
        viewModelScope.launch {
            runCatching {
                deleteDownloadUseCase(videoId)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Failed to delete download $videoId: ${e.message}")
                _snackbarMessage.emit("Couldn't delete download")
            }
        }
    }

    fun cancelDownload(videoId: String) {
        viewModelScope.launch {
            runCatching {
                cancelDownloadUseCase(videoId)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Failed to cancel download $videoId: ${e.message}")
                _snackbarMessage.emit("Couldn't cancel download")
            }
        }
    }

    fun pauseDownload(videoId: String) {
        viewModelScope.launch {
            runCatching {
                pauseDownloadUseCase(videoId)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Failed to pause download $videoId: ${e.message}")
                _snackbarMessage.emit("Couldn't pause download")
            }
        }
    }

    fun resumeDownload(videoId: String) {
        viewModelScope.launch {
            runCatching {
                resumeDownloadUseCase(videoId)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Failed to resume download $videoId: ${e.message}")
                _snackbarMessage.emit("Couldn't resume download")
            }
        }
    }

    fun saveToPublicStorage(videoId: String) {
        viewModelScope.launch {
            saveToPublicStorageUseCase(videoId)
                .onSuccess { _snackbarMessage.emit("Saved to gallery") }
                .onFailure {
                    com.arslandaim.playtube.utils.PTLog.w("LibraryViewModel", "Failed to save $videoId to gallery: ${it.message}")
                    _snackbarMessage.emit(com.arslandaim.playtube.utils.PlayTubeError.fromThrowable(it).getMessage())
                }
        }
    }

    fun removeFavorite(favorite: FavoriteEntity) {
        viewModelScope.launch {
            runCatching { toggleFavoriteUseCase(favorite) }
        }
    }

    fun removeFromHistory(videoId: String) {
        viewModelScope.launch {
            runCatching { libraryRepository.removeFromHistory(videoId) }
        }
    }

    fun toggleSubscription(subscription: SubscriptionEntity) {
        viewModelScope.launch {
            runCatching { toggleSubscriptionUseCase(subscription) }
        }
    }

    fun setSubscriptionNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSubscriptionNotificationsEnabled(enabled)
            val interval = preferencesManager.subscriptionCheckIntervalMinutes.first()
            notificationWorkScheduler.scheduleSubscriptionCheck(
                enabled = enabled,
                intervalMinutes = interval,
                updateExisting = false
            )
        }
    }

    fun toggleChannelNotifications(subscription: SubscriptionEntity) {
        viewModelScope.launch {
            val newEnabled = !subscription.notificationsEnabled
            libraryRepository.setChannelNotificationsEnabled(subscription.channelId, newEnabled)
            if (newEnabled) {
                val globalEnabled = preferencesManager.isSubscriptionNotificationsEnabled.first()
                if (!globalEnabled) {
                    preferencesManager.setSubscriptionNotificationsEnabled(true)
                }
                val interval = preferencesManager.subscriptionCheckIntervalMinutes.first()
                notificationWorkScheduler.scheduleSubscriptionCheck(
                    enabled = true,
                    intervalMinutes = interval,
                    updateExisting = false
                )
            }
            _snackbarMessage.emit(
                if (newEnabled) "Notifications enabled for ${subscription.name}"
                else "Notifications muted for ${subscription.name}"
            )
        }
    }

    fun createLocalPlaylist(name: String) {
        viewModelScope.launch {
            runCatching { libraryRepository.createLocalPlaylist(name) }
        }
    }

    fun deleteLocalPlaylist(playlist: com.arslandaim.playtube.data.local.LocalPlaylistEntity) {
        viewModelScope.launch {
            runCatching { libraryRepository.deleteLocalPlaylist(playlist) }
        }
    }
}

data class StorageInfo(
    val usedBytes: Long = 0,
    val usedText: String = "0 B",
    val progressFraction: Float = 0f
)
