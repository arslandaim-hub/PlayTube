/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.repository.UpdateInfo
import com.arslandaim.playtube.domain.repository.UpdateRepository
import com.arslandaim.playtube.workers.NotificationWorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updateRepository: UpdateRepository,
    private val preferencesManager: PreferencesManager,
    private val notificationWorkScheduler: NotificationWorkScheduler
) : ViewModel() {

    val updateInfo: StateFlow<UpdateInfo> = updateRepository.updateInfo
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UpdateInfo())

    val isAutoUpdateEnabled: StateFlow<Boolean> = preferencesManager.isAutoUpdateEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _isUpdatePopupDismissed = MutableStateFlow(false)
    val isUpdatePopupDismissed: StateFlow<Boolean> = _isUpdatePopupDismissed.asStateFlow()

    val shouldShowUpdatePopup: StateFlow<Boolean> = combine(
        isAutoUpdateEnabled,
        updateInfo,
        _isUpdatePopupDismissed
    ) { autoEnabled, info, dismissed ->
        autoEnabled && info.hasUpdate && !dismissed
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        viewModelScope.launch {
            isAutoUpdateEnabled.collectLatest { enabled ->
                if (enabled) {
                    updateRepository.checkForUpdates()
                }
            }
        }
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoUpdateEnabled(enabled)
            notificationWorkScheduler.scheduleUpdateCheck(enabled)
            if (enabled) {
                _isUpdatePopupDismissed.value = false
                updateRepository.checkForUpdates()
            }
        }
    }

    fun dismissUpdatePopup() {
        _isUpdatePopupDismissed.value = true
    }

    fun openUpdateDialogFromNotification() {
        _isUpdatePopupDismissed.value = false
        viewModelScope.launch {
            if (!updateInfo.value.hasUpdate) {
                updateRepository.checkForUpdates()
            }
        }
    }
}
