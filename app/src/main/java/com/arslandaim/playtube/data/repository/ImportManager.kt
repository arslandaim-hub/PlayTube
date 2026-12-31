/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import android.net.Uri
import com.arslandaim.playtube.domain.repository.DataManagerRepository
import com.arslandaim.playtube.domain.repository.ImportProgress
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.PlayTubeError
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImportManager internal constructor(
    private val dataManagerRepository: DataManagerRepository,
    dispatcher: CoroutineDispatcher
) {
    @Inject
    constructor(dataManagerRepository: DataManagerRepository) : this(
        dataManagerRepository = dataManagerRepository,
        dispatcher = Dispatchers.Main
    )

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress = _importProgress.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessage = _snackbarMessage.asSharedFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing = _isProcessing.asStateFlow()

    private val scope = CoroutineScope(dispatcher + SupervisorJob())
    private var activeJob: Job? = null

    fun importHistory(uri: Uri) {
        if (!_isProcessing.compareAndSet(expect = false, update = true)) return

        activeJob = scope.launch {
            try {
                dataManagerRepository.importTakeoutHistory(uri).collectLatest { progress ->
                    _importProgress.value = progress
                    if (progress is ImportProgress.Success) {
                        _snackbarMessage.tryEmit("Successfully imported ${progress.importedCount} videos")
                    } else if (progress is ImportProgress.Error) {
                        _snackbarMessage.tryEmit("Error: ${progress.message}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { PTLog.w("ImportManager", "History import failed: ${e.message}") }
                val msg = PlayTubeError.fromThrowable(e).getMessage()
                _importProgress.value = ImportProgress.Error(msg)
                _snackbarMessage.tryEmit(msg)
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun importSubscriptions(uri: Uri) {
        runSubscriptionImport(
            logLabel = "Subscriptions",
            importFlow = { dataManagerRepository.importTakeoutSubscriptions(uri) }
        )
    }

    fun importNewPipeSubscriptions(uri: Uri) {
        runSubscriptionImport(
            logLabel = "NewPipe subscriptions",
            importFlow = { dataManagerRepository.importNewPipeSubscriptions(uri) }
        )
    }

    private fun runSubscriptionImport(
        logLabel: String,
        importFlow: () -> kotlinx.coroutines.flow.Flow<ImportProgress>
    ) {
        if (!_isProcessing.compareAndSet(expect = false, update = true)) return

        activeJob = scope.launch {
            try {
                importFlow().collectLatest { progress ->
                    _importProgress.value = progress
                    if (progress is ImportProgress.Success) {
                        _snackbarMessage.tryEmit("Successfully imported ${progress.importedCount} channels")
                    } else if (progress is ImportProgress.Error) {
                        _snackbarMessage.tryEmit(progress.message)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { PTLog.w("ImportManager", "$logLabel import failed: ${e.message}") }
                val msg = PlayTubeError.fromThrowable(e).getMessage()
                _importProgress.value = ImportProgress.Error(msg)
                _snackbarMessage.tryEmit(msg)
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun clearProgress() {
        if (!_isProcessing.value) {
            _importProgress.value = null
        }
    }
}
