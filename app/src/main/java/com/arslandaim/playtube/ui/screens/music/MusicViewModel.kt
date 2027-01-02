/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity
import com.arslandaim.playtube.data.repository.MusicBackupManager
import com.arslandaim.playtube.data.repository.MusicBackupProgress
import com.arslandaim.playtube.data.repository.MusicBackupSummary
import com.arslandaim.playtube.data.repository.MusicDownloadManager
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicCollectionDetail
import com.arslandaim.playtube.domain.model.music.MusicCollectionItem
import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicMoodChip
import com.arslandaim.playtube.domain.model.music.MusicMoodPresets
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
import com.arslandaim.playtube.domain.model.music.MusicSearchResult
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.music.MusicRecommendationEngine
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.ui.screens.music.player.MusicPlaybackManager
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class MusicSectionTab {
    HOME,
    EXPLORE,
    LIBRARY
}

sealed interface MusicDetailSource {
    data class Remote(val item: MusicCollectionItem) : MusicDetailSource
    data class LocalPlaylist(val playlistId: Long) : MusicDetailSource
    data object LikedSongs : MusicDetailSource
    data object DownloadedSongs : MusicDetailSource
    data object RecentHistory : MusicDetailSource
}

@Immutable
data class MusicDetailUiState(
    val source: MusicDetailSource,
    val title: String,
    val subtitle: String = "",
    val description: String? = null,
    val thumbnailUrl: String = "",
    val type: MusicCollectionType = MusicCollectionType.PLAYLIST,
    val tracks: List<MusicTrack> = emptyList(),
    val relatedCollections: List<MusicCollectionItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val isSavedToLibrary: Boolean = false,
    val localPlaylistId: Long? = null
)

@HiltViewModel
class MusicViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val recommendationEngine: MusicRecommendationEngine,
    private val downloadManager: MusicDownloadManager,
    private val backupManager: MusicBackupManager,
    private val preferencesManager: PreferencesManager,
    val playbackManager: MusicPlaybackManager
) : ViewModel() {

    val backupProgress: StateFlow<MusicBackupProgress?> = backupManager.progress

    val moodChips: List<MusicMoodChip> = MusicMoodPresets.defaultMoods

    private val _activeTab = MutableStateFlow(MusicSectionTab.HOME)
    val activeTab: StateFlow<MusicSectionTab> = _activeTab.asStateFlow()

    private val _selectedMood = MutableStateFlow<MusicMoodChip?>(null)
    val selectedMood: StateFlow<MusicMoodChip?> = _selectedMood.asStateFlow()

    private val _homeShelves = MutableStateFlow<List<MusicShelf>>(emptyList())
    val homeShelves: StateFlow<List<MusicShelf>> = _homeShelves.asStateFlow()

    private val _isHomeLoading = MutableStateFlow(true)
    val isHomeLoading: StateFlow<Boolean> = _isHomeLoading.asStateFlow()

    private val _isHomeRefreshing = MutableStateFlow(false)
    val isHomeRefreshing: StateFlow<Boolean> = _isHomeRefreshing.asStateFlow()

    private val _homeError = MutableStateFlow<String?>(null)
    val homeError: StateFlow<String?> = _homeError.asStateFlow()

    // --- Explore ---
    private val _exploreShelves = MutableStateFlow<List<MusicShelf>>(emptyList())
    val exploreShelves: StateFlow<List<MusicShelf>> = _exploreShelves.asStateFlow()

    private val _isExploreLoading = MutableStateFlow(false)
    val isExploreLoading: StateFlow<Boolean> = _isExploreLoading.asStateFlow()

    private val _exploreError = MutableStateFlow<String?>(null)
    val exploreError: StateFlow<String?> = _exploreError.asStateFlow()

    // --- Music Search ---
    private val _isSearchOpen = MutableStateFlow(false)
    val isSearchOpen: StateFlow<Boolean> = _isSearchOpen.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchFilter = MutableStateFlow(MusicSearchFilter.ALL)
    val searchFilter: StateFlow<MusicSearchFilter> = _searchFilter.asStateFlow()

    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions: StateFlow<List<String>> = _searchSuggestions.asStateFlow()

    private val _searchResult = MutableStateFlow<MusicSearchResult?>(null)
    val searchResult: StateFlow<MusicSearchResult?> = _searchResult.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _searchError = MutableStateFlow<String?>(null)
    val searchError: StateFlow<String?> = _searchError.asStateFlow()

    val searchHistory: StateFlow<List<MusicSearchHistoryEntity>> =
        musicRepository.observeSearchHistory(20)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Library ---
    val likedTracks: StateFlow<List<MusicLikeEntity>> =
        musicRepository.observeLikedTracks()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Music Settings ---
    private val _isSettingsOpen = MutableStateFlow(false)
    val isSettingsOpen: StateFlow<Boolean> = _isSettingsOpen.asStateFlow()

    val streamingQuality: StateFlow<MusicAudioQuality> = playbackManager.audioQuality

    val downloadQuality: StateFlow<MusicAudioQuality> =
        preferencesManager.musicDownloadQuality
            .map { saved ->
                MusicAudioQuality.entries.firstOrNull { it.name.equals(saved, ignoreCase = true) }
                    ?: MusicAudioQuality.HIGH
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MusicAudioQuality.HIGH)

    val wifiOnlyDownloads: StateFlow<Boolean> =
        preferencesManager.isMusicWifiOnlyDownloads
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val autoplayEnabled: StateFlow<Boolean> = playbackManager.queueManager.isAutoplayEnabled

    val skipSilenceEnabled: StateFlow<Boolean> = playbackManager.skipSilenceEnabled

    val loudnessNormalizationEnabled: StateFlow<Boolean> = playbackManager.loudnessNormalizationEnabled

    val musicHistoryPaused: StateFlow<Boolean> =
        preferencesManager.isMusicHistoryPaused
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val amoledDynamicColorEnabled: StateFlow<Boolean> = playbackManager.amoledDynamicColorEnabled

    private val _audioCacheSizeBytes = MutableStateFlow(0L)
    val audioCacheSizeBytes: StateFlow<Long> = _audioCacheSizeBytes.asStateFlow()

    private val _downloadedStorageBytes = MutableStateFlow(0L)
    val downloadedStorageBytes: StateFlow<Long> = _downloadedStorageBytes.asStateFlow()

    val likedVideoIds: StateFlow<Set<String>> = likedTracks
        .map { list -> list.mapTo(HashSet(list.size)) { it.videoId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val playlists: StateFlow<List<MusicPlaylistEntity>> =
        musicRepository.observePlaylists()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloads: StateFlow<List<MusicDownloadEntity>> =
        downloadManager.observeDownloads()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val completedDownloads: StateFlow<List<MusicDownloadEntity>> =
        downloadManager.observeCompletedDownloads()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadsByVideoId: StateFlow<Map<String, MusicDownloadEntity>> = downloads
        .map { list -> list.associateBy { it.videoId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val recentHistory: StateFlow<List<MusicHistoryEntity>> =
        musicRepository.observeHistory(100)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Detail Navigation Stack ---
    private val detailStack = ArrayDeque<MusicDetailUiState>()
    private val _activeDetail = MutableStateFlow<MusicDetailUiState?>(null)
    val activeDetail: StateFlow<MusicDetailUiState?> = _activeDetail.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private var homeJob: Job? = null
    private var exploreJob: Job? = null
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var detailJob: Job? = null

    init {
        musicRepository.prewarmConnections()
        loadHome(forceRefresh = false)
    }

    fun selectTab(tab: MusicSectionTab) {
        _activeTab.value = tab
        if (tab == MusicSectionTab.EXPLORE && _exploreShelves.value.isEmpty() && !_isExploreLoading.value) {
            loadExplore(forceRefresh = false)
        }
    }

    // --- Music Settings Actions ---

    fun openSettings() {
        _isSettingsOpen.value = true
        refreshStorageStats()
    }

    fun closeSettings() {
        _isSettingsOpen.value = false
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _audioCacheSizeBytes.value = runCatching { playbackManager.getAudioCacheSizeBytes() }.getOrDefault(0L)
            _downloadedStorageBytes.value = runCatching { downloadManager.getTotalDownloadedBytes() }.getOrDefault(0L)
        }
    }

    fun setStreamingQuality(quality: MusicAudioQuality) {
        playbackManager.setAudioQuality(quality)
        emitMessage("Streaming quality set to ${quality.label}")
    }

    fun setDownloadQuality(quality: MusicAudioQuality) {
        viewModelScope.launch {
            preferencesManager.setMusicDownloadQuality(quality.name)
            emitMessage("Download quality set to ${quality.label}")
        }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setMusicWifiOnlyDownloads(enabled)
        }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        playbackManager.setAutoplayEnabled(enabled)
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        playbackManager.setSkipSilenceEnabled(enabled)
    }

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        playbackManager.setLoudnessNormalizationEnabled(enabled)
    }

    fun setMusicHistoryPaused(paused: Boolean) {
        viewModelScope.launch {
            preferencesManager.setMusicHistoryPaused(paused)
            emitMessage(if (paused) "Music listening history paused" else "Music listening history resumed")
        }
    }

    fun setAmoledDynamicColorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setMusicAmoledDynamicColorEnabled(enabled)
        }
    }

    fun clearAudioCache() {
        viewModelScope.launch {
            val freed = runCatching { playbackManager.clearAudioCache() }.getOrDefault(0L)
            refreshStorageStats()
            val formatted = formatStorageSize(freed)
            emitMessage(if (freed > 0L) "Cleared audio cache ($formatted freed)" else "Audio cache cleared")
        }
    }

    fun resetTasteProfile() {
        viewModelScope.launch {
            musicRepository.resetTasteProfile()
            recommendationEngine.invalidateCache()
            loadHome(forceRefresh = true)
            emitMessage("Music taste profile reset")
        }
    }

    fun showFeedback(message: String) {
        emitMessage(message)
    }

    fun selectMood(mood: MusicMoodChip?) {
        val next = if (_selectedMood.value?.id == mood?.id) null else mood
        _selectedMood.value = next
        loadHome(forceRefresh = true)
    }

    fun refreshHome() {
        loadHome(forceRefresh = true, isPullRefresh = true)
    }

    fun loadHome(forceRefresh: Boolean = false, isPullRefresh: Boolean = false) {
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            if (isPullRefresh) {
                _isHomeRefreshing.value = true
            } else {
                _isHomeLoading.value = true
            }
            _homeError.value = null
            try {
                val shelves = recommendationEngine.buildHomeShelves(
                    selectedMood = _selectedMood.value,
                    forceRefresh = forceRefresh
                )
                _homeShelves.value = shelves
                if (shelves.isEmpty()) {
                    _homeError.value = "No music recommendations right now. Try refreshing or searching."
                } else {
                    val topCandidates = shelves.flatMap { it.tracks }.take(2)
                    if (topCandidates.isNotEmpty()) {
                        playbackManager.warmCandidateTracks(topCandidates, maxCount = 2)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e(TAG, "Failed to load Music Home", e)
                _homeError.value = e.message ?: "Failed to load music feed"
            } finally {
                _isHomeLoading.value = false
                _isHomeRefreshing.value = false
            }
        }
    }

    fun loadExplore(forceRefresh: Boolean = false) {
        if (!forceRefresh && _exploreShelves.value.isNotEmpty()) return
        exploreJob?.cancel()
        exploreJob = viewModelScope.launch {
            _isExploreLoading.value = true
            _exploreError.value = null
            try {
                val shelves = musicRepository.fetchExploreShelves()
                _exploreShelves.value = shelves
                if (shelves.isEmpty()) {
                    _exploreError.value = "Unable to load charts and new releases"
                } else {
                    val topCandidate = shelves.flatMap { it.tracks }.take(1)
                    if (topCandidate.isNotEmpty()) {
                        playbackManager.warmCandidateTracks(topCandidate, maxCount = 1)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e(TAG, "Failed to load Music Explore", e)
                _exploreError.value = e.message ?: "Unable to load charts"
            } finally {
                _isExploreLoading.value = false
            }
        }
    }

    // --- Search ---

    fun openSearch() {
        _isSearchOpen.value = true
    }

    fun closeSearch() {
        searchJob?.cancel()
        suggestionJob?.cancel()
        _isSearching.value = false
        _isSearchOpen.value = false
        _searchQuery.value = ""
        _searchSuggestions.value = emptyList()
        _searchResult.value = null
        _searchError.value = null
        _searchFilter.value = MusicSearchFilter.ALL
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            suggestionJob?.cancel()
            _searchSuggestions.value = emptyList()
            _searchResult.value = null
            _searchError.value = null
            return
        }
        suggestionJob?.cancel()
        suggestionJob = viewModelScope.launch {
            delay(220L)
            val suggestions = runCatching {
                musicRepository.fetchSearchSuggestions(query)
            }.getOrDefault(emptyList())
            _searchSuggestions.value = suggestions
        }
    }

    fun submitSearch(query: String = _searchQuery.value, filter: MusicSearchFilter = _searchFilter.value) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        _searchQuery.value = trimmed
        _searchFilter.value = filter
        _searchSuggestions.value = emptyList()

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            _searchError.value = null
            runCatching { musicRepository.saveSearchQuery(trimmed) }
            try {
                val result = musicRepository.searchMusic(trimmed, filter)
                _searchResult.value = result
                val topSearchCandidates = listOfNotNull(result.topResultTrack) + result.tracks.take(1)
                if (topSearchCandidates.isNotEmpty()) {
                    playbackManager.warmCandidateTracks(topSearchCandidates, maxCount = 1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e(TAG, "Music search failed for '$trimmed'", e)
                _searchError.value = e.message ?: "Search failed"
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun selectSearchFilter(filter: MusicSearchFilter) {
        if (_searchFilter.value == filter) return
        _searchFilter.value = filter
        if (_searchQuery.value.isNotBlank()) {
            submitSearch(_searchQuery.value, filter)
        }
    }

    fun deleteSearchHistory(query: String) {
        viewModelScope.launch {
            musicRepository.deleteSearchQuery(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            musicRepository.clearSearchHistory()
            emitMessage("Cleared music search history")
        }
    }

    // --- Detail Screens ---

    fun openCollection(item: MusicCollectionItem) {
        val detail = if (item.tracks.isNotEmpty()) {
            MusicDetailUiState(
                source = MusicDetailSource.Remote(item),
                title = item.title,
                subtitle = item.subtitle,
                thumbnailUrl = item.thumbnailUrl,
                type = item.type,
                tracks = item.tracks,
                isLoading = false
            )
        } else {
            MusicDetailUiState(
                source = MusicDetailSource.Remote(item),
                title = item.title,
                subtitle = item.subtitle,
                thumbnailUrl = item.thumbnailUrl,
                type = item.type,
                isLoading = true
            )
        }
        pushDetail(detail)
        bindDetailSource(detail)
    }

    fun openArtist(artistId: String?, artistName: String) {
        if (!artistId.isNullOrBlank()) {
            openCollection(
                MusicCollectionItem(
                    id = artistId,
                    title = artistName,
                    subtitle = "Artist",
                    thumbnailUrl = "",
                    type = MusicCollectionType.ARTIST
                )
            )
        } else if (artistName.isNotBlank()) {
            _isSearchOpen.value = true
            submitSearch(artistName, MusicSearchFilter.ARTISTS)
        }
    }

    fun openLocalPlaylist(playlist: MusicPlaylistEntity) {
        val detail = MusicDetailUiState(
            source = MusicDetailSource.LocalPlaylist(playlist.id),
            title = playlist.name,
            subtitle = playlist.description.orEmpty(),
            thumbnailUrl = playlist.thumbnailUrl.orEmpty(),
            type = if (playlist.isAlbum) MusicCollectionType.ALBUM else MusicCollectionType.PLAYLIST,
            isLoading = true,
            isSavedToLibrary = true,
            localPlaylistId = playlist.id
        )
        pushDetail(detail)
        bindDetailSource(detail)
    }

    fun openLikedSongs() {
        val detail = MusicDetailUiState(
            source = MusicDetailSource.LikedSongs,
            title = "Liked Music",
            type = MusicCollectionType.PLAYLIST,
            isLoading = true,
            isSavedToLibrary = true
        )
        pushDetail(detail)
        bindDetailSource(detail)
    }

    fun openDownloadedSongs() {
        val detail = MusicDetailUiState(
            source = MusicDetailSource.DownloadedSongs,
            title = "Downloaded Music",
            type = MusicCollectionType.PLAYLIST,
            isLoading = true,
            isSavedToLibrary = true
        )
        pushDetail(detail)
        bindDetailSource(detail)
    }

    fun openRecentHistory() {
        val detail = MusicDetailUiState(
            source = MusicDetailSource.RecentHistory,
            title = "Listening History",
            type = MusicCollectionType.PLAYLIST,
            isLoading = true,
            isSavedToLibrary = true
        )
        pushDetail(detail)
        bindDetailSource(detail)
    }

    fun navigateBackDetail(): Boolean {
        if (detailStack.isEmpty()) return false
        detailJob?.cancel()
        detailStack.removeLast()
        val restored = detailStack.lastOrNull()
        _activeDetail.value = restored
        if (restored != null) {
            bindDetailSource(restored)
        }
        return true
    }

    fun closeAllDetails() {
        detailJob?.cancel()
        detailStack.clear()
        _activeDetail.value = null
    }

    private fun bindDetailSource(state: MusicDetailUiState) {
        detailJob?.cancel()
        when (val source = state.source) {
            is MusicDetailSource.Remote -> {
                val item = source.item
                val needsFetch = state.isLoading || (state.tracks.isEmpty() && state.error == null)
                detailJob = viewModelScope.launch {
                    if (!needsFetch) {
                        if (state.tracks.isNotEmpty()) {
                            playbackManager.warmCandidateTracks(state.tracks, maxCount = 1)
                        }
                        val saved = runCatching {
                            musicRepository.isRemoteCollectionSaved(item.id)
                        }.getOrDefault(state.isSavedToLibrary)
                        updateDetailIfTop(source) { it.copy(isSavedToLibrary = saved) }
                        return@launch
                    }
                    try {
                        val fetched = musicRepository.fetchCollectionDetail(
                            browseId = item.id,
                            fallbackTitle = item.title,
                            fallbackType = item.type
                        )
                        val saved = musicRepository.isRemoteCollectionSaved(item.id)
                        if (fetched != null) {
                            if (fetched.tracks.isNotEmpty()) {
                                playbackManager.warmCandidateTracks(fetched.tracks, maxCount = 1)
                            }
                            updateDetailIfTop(source) {
                                it.copy(
                                    title = fetched.title.ifBlank { item.title },
                                    subtitle = fetched.subtitle.ifBlank { item.subtitle },
                                    description = fetched.description,
                                    thumbnailUrl = fetched.thumbnailUrl.ifBlank { item.thumbnailUrl },
                                    type = fetched.type,
                                    tracks = fetched.tracks,
                                    relatedCollections = fetched.relatedCollections,
                                    isLoading = false,
                                    isSavedToLibrary = saved
                                )
                            }
                        } else {
                            updateDetailIfTop(source) {
                                it.copy(isLoading = false, error = "Could not load tracks")
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        updateDetailIfTop(source) {
                            it.copy(isLoading = false, error = e.message ?: "Failed to load collection")
                        }
                    }
                }
            }

            is MusicDetailSource.LocalPlaylist -> {
                detailJob = viewModelScope.launch {
                    musicRepository.observePlaylistTracks(source.playlistId).collect { entities ->
                        val tracks = entities.map { it.toMusicTrack() }
                        if (tracks.isNotEmpty()) {
                            playbackManager.warmCandidateTracks(tracks, maxCount = 1)
                        }
                        updateDetailIfTop(source) {
                            it.copy(
                                tracks = tracks,
                                thumbnailUrl = it.thumbnailUrl.ifBlank { tracks.firstOrNull()?.thumbnailUrl.orEmpty() },
                                subtitle = "${tracks.size} songs",
                                isLoading = false
                            )
                        }
                    }
                }
            }

            MusicDetailSource.LikedSongs -> {
                detailJob = viewModelScope.launch {
                    musicRepository.observeLikedTracks().collect { entities ->
                        val tracks = entities.map { it.toMusicTrack() }
                        if (tracks.isNotEmpty()) {
                            playbackManager.warmCandidateTracks(tracks, maxCount = 1)
                        }
                        updateDetailIfTop(source) {
                            it.copy(
                                tracks = tracks,
                                thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                                subtitle = "${tracks.size} liked songs",
                                isLoading = false
                            )
                        }
                    }
                }
            }

            MusicDetailSource.DownloadedSongs -> {
                detailJob = viewModelScope.launch {
                    downloadManager.observeCompletedDownloads().collect { entities ->
                        val tracks = entities.map { it.toMusicTrack() }
                        updateDetailIfTop(source) {
                            it.copy(
                                tracks = tracks,
                                thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                                subtitle = "${tracks.size} offline songs",
                                isLoading = false
                            )
                        }
                    }
                }
            }

            MusicDetailSource.RecentHistory -> {
                detailJob = viewModelScope.launch {
                    musicRepository.observeHistory(100).collect { entities ->
                        val tracks = entities.map { it.toMusicTrack() }
                        if (tracks.isNotEmpty()) {
                            playbackManager.warmCandidateTracks(tracks, maxCount = 1)
                        }
                        updateDetailIfTop(source) {
                            it.copy(
                                tracks = tracks,
                                thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                                subtitle = "${tracks.size} recently played",
                                isLoading = false
                            )
                        }
                    }
                }
            }
        }
    }

    private fun pushDetail(state: MusicDetailUiState) {
        detailStack.addLast(state)
        _activeDetail.value = state
    }

    private fun updateDetailIfTop(
        expectedSource: MusicDetailSource,
        transform: (MusicDetailUiState) -> MusicDetailUiState
    ) {
        val top = detailStack.lastOrNull() ?: return
        if (top.source != expectedSource) return
        val updated = transform(top)
        detailStack[detailStack.lastIndex] = updated
        _activeDetail.value = updated
    }

    private fun updateCurrentDetail(transform: (MusicDetailUiState) -> MusicDetailUiState) {
        if (detailStack.isEmpty()) return
        val updated = transform(detailStack.last())
        detailStack[detailStack.lastIndex] = updated
        _activeDetail.value = updated
    }

    // --- Playback Actions ---

    fun playTrack(
        track: MusicTrack,
        queue: List<MusicTrack> = listOf(track),
        startIndex: Int = queue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0),
        shuffle: Boolean = false,
        startRadio: Boolean = queue.size <= 1,
        expandPlayer: Boolean = false
    ) {
        playbackManager.playTrack(
            track = track,
            queue = queue,
            startIndex = startIndex,
            shuffle = shuffle,
            startRadio = startRadio,
            expandPlayer = expandPlayer
        )
    }

    fun playCollection(tracks: List<MusicTrack>, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        val first = if (shuffle) tracks.random() else tracks.first()
        val startIndex = tracks.indexOfFirst { it.videoId == first.videoId }.coerceAtLeast(0)
        playbackManager.playTrack(
            track = first,
            queue = tracks,
            startIndex = startIndex,
            shuffle = shuffle,
            startRadio = false,
            expandPlayer = false
        )
    }

    fun startRadio(track: MusicTrack) {
        playbackManager.startRadioFromTrack(track, expandPlayer = true)
        emitMessage("Starting radio for ${track.title}")
    }

    fun playNext(track: MusicTrack) {
        playbackManager.playNext(track)
        emitMessage("Will play next")
    }

    fun addToQueue(track: MusicTrack) {
        playbackManager.addToQueue(track)
        emitMessage("Added to queue")
    }

    // --- Like / Download / Playlist Actions ---

    fun toggleLike(track: MusicTrack) {
        viewModelScope.launch {
            val current = musicRepository.getLikeStatus(track.videoId)
            val next = if (current == MusicLikeStatus.LIKED) MusicLikeStatus.NONE else MusicLikeStatus.LIKED
            playbackManager.setTrackLikeStatus(track, next)
            emitMessage(if (next == MusicLikeStatus.LIKED) "Added to Liked Music" else "Removed from Liked Music")
        }
    }

    fun dislikeTrack(track: MusicTrack) {
        viewModelScope.launch {
            playbackManager.setTrackLikeStatus(track, MusicLikeStatus.DISLIKED)
            emitMessage("We'll recommend less like this")
        }
    }

    fun downloadTrack(track: MusicTrack) {
        viewModelScope.launch {
            downloadManager.downloadTrack(track)
            emitMessage("Downloading ${track.title}")
        }
    }

    fun downloadTracks(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val existingById = downloads.value.associateBy { it.videoId }
            val pending = tracks
                .distinctBy { it.videoId }
                .filter { track ->
                    val status = existingById[track.videoId]?.status
                    status != MusicDownloadStatus.COMPLETED &&
                        status != MusicDownloadStatus.DOWNLOADING &&
                        status != MusicDownloadStatus.QUEUED
                }
            if (pending.isEmpty()) {
                emitMessage("All songs already downloaded")
                return@launch
            }
            downloadManager.downloadTracks(pending)
            val label = if (pending.size == 1) "song" else "songs"
            emitMessage("Downloading ${pending.size} $label")
        }
    }

    fun removeDownload(videoId: String) {
        viewModelScope.launch {
            downloadManager.cancelOrDeleteDownload(videoId)
            emitMessage("Removed offline download")
        }
    }

    fun createPlaylist(name: String, description: String? = null, initialTrack: MusicTrack? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val id = musicRepository.createPlaylist(trimmed, description?.trim()?.takeIf { it.isNotEmpty() })
            if (initialTrack != null) {
                musicRepository.addTrackToPlaylist(id, initialTrack)
                recommendationEngine.recordSaveOrDownloadSignal(initialTrack)
            }
            emitMessage("Created playlist \"$trimmed\"")
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            musicRepository.renamePlaylist(playlistId, trimmed)
            updateCurrentDetail {
                if (it.localPlaylistId == playlistId) it.copy(title = trimmed) else it
            }
            emitMessage("Renamed playlist")
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            musicRepository.deletePlaylist(playlistId)
            if (_activeDetail.value?.localPlaylistId == playlistId) {
                navigateBackDetail()
            }
            emitMessage("Deleted playlist")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: MusicTrack) {
        viewModelScope.launch {
            musicRepository.addTrackToPlaylist(playlistId, track)
            recommendationEngine.recordSaveOrDownloadSignal(track)
            emitMessage("Saved to playlist")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, videoId: String) {
        viewModelScope.launch {
            musicRepository.removeTrackFromPlaylist(playlistId, videoId)
            emitMessage("Removed from playlist")
        }
    }

    fun saveActiveCollectionToLibrary() {
        val detail = _activeDetail.value ?: return
        val remoteSource = detail.source as? MusicDetailSource.Remote ?: return
        viewModelScope.launch {
            musicRepository.saveRemoteCollection(
                MusicCollectionDetail(
                    id = remoteSource.item.id,
                    title = detail.title,
                    subtitle = detail.subtitle,
                    description = detail.description,
                    thumbnailUrl = detail.thumbnailUrl,
                    type = detail.type,
                    tracks = detail.tracks,
                    relatedCollections = detail.relatedCollections
                )
            )
            updateDetailIfTop(remoteSource) { it.copy(isSavedToLibrary = true) }
            emitMessage("Saved to Music Library")
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            musicRepository.clearHistory()
            recommendationEngine.invalidateCache()
            emitMessage("Cleared music listening history")
        }
    }

    // --- PlayTube Music Backup & Restore ---

    fun createMusicBackup(uri: Uri, includeAudioFiles: Boolean) {
        if (backupProgress.value != null) return
        viewModelScope.launch {
            val result = backupManager.createBackup(uri, includeAudioFiles)
            result.onSuccess { summary ->
                emitMessage(formatBackupSummaryMessage(summary, isRestore = false))
            }.onFailure { err ->
                emitMessage(err.message?.takeIf { it.isNotBlank() } ?: "Failed to create music backup")
            }
        }
    }

    fun restoreMusicBackup(uri: Uri) {
        if (backupProgress.value != null) return
        viewModelScope.launch {
            playbackManager.pause()
            val result = backupManager.restoreBackup(uri)
            result.onSuccess { summary ->
                refreshStorageStats()
                loadHome(forceRefresh = true)
                emitMessage(formatBackupSummaryMessage(summary, isRestore = true))
            }.onFailure { err ->
                emitMessage(err.message?.takeIf { it.isNotBlank() } ?: "Failed to restore music backup")
            }
        }
    }

    private fun formatBackupSummaryMessage(summary: MusicBackupSummary, isRestore: Boolean): String {
        val action = if (isRestore) "Music backup restored" else "Music backup created"
        val parts = buildList {
            if (summary.playlistCount > 0) add("${summary.playlistCount} playlists")
            if (summary.likedCount > 0) add("${summary.likedCount} liked")
            if (summary.audioFileCount > 0) add("${summary.audioFileCount} audio files")
            if (isEmpty() && summary.historyCount > 0) add("${summary.historyCount} history tracks")
        }
        return if (parts.isEmpty()) action else "$action (${parts.joinToString(", ")})"
    }

    private fun emitMessage(text: String) {
        _snackbarMessage.tryEmit(text)
    }

    companion object {
        private const val TAG = "MusicViewModel"

        fun formatStorageSize(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            val gb = mb / 1024.0
            return when {
                gb >= 1.0 -> String.format(java.util.Locale.US, "%.2f GB", gb)
                mb >= 1.0 -> String.format(java.util.Locale.US, "%.1f MB", mb)
                else -> String.format(java.util.Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
            }
        }
    }
}
