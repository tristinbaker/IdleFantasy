package com.fantasyidler.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.data.model.CloudSyncState
import com.fantasyidler.repository.CloudSyncApi
import com.fantasyidler.repository.CloudSyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Settings > Cloud save sync, plus the app-wide conflict dialog and download banners. */
@HiltViewModel
class CloudSyncViewModel @Inject constructor(
    private val repo: CloudSyncRepository,
) : ViewModel() {

    val state: StateFlow<CloudSyncState> = repo.state
    val conflict: StateFlow<CloudSyncRepository.Conflict?> = repo.conflict
    val busy: StateFlow<Boolean> = repo.busy
    val events: SharedFlow<CloudSyncRepository.Event> = repo.events
    val needsAttention: StateFlow<Boolean> = repo.state
        .map(CloudSyncRepository::needsAttention)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _hasBackup = MutableStateFlow(false)
    val hasBackup: StateFlow<Boolean> = _hasBackup

    private val _pairCode = MutableStateFlow<CloudSyncApi.PairCode?>(null)
    val pairCode: StateFlow<CloudSyncApi.PairCode?> = _pairCode

    init {
        refreshBackup()
    }

    fun refreshBackup() {
        viewModelScope.launch { _hasBackup.value = repo.hasBackup() }
    }

    fun turnOn(onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repo.turnOn()); refreshBackup() }
    }

    fun link(code: String, onDone: (CloudSyncRepository.LinkResult) -> Unit) {
        viewModelScope.launch { onDone(repo.link(code)); refreshBackup() }
    }

    fun requestPairCode(onFailed: () -> Unit) {
        viewModelScope.launch {
            val code = repo.createPairCode()
            if (code == null) onFailed() else _pairCode.value = code
        }
    }

    fun dismissPairCode() {
        _pairCode.value = null
    }

    fun syncNow(onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repo.syncNow()); refreshBackup() }
    }

    fun turnOff(deleteFromServer: Boolean, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repo.turnOff(deleteFromServer)) }
    }

    fun undoLastDownload(onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repo.undoLastDownload()); refreshBackup() }
    }

    fun setServer(url: String, onDone: (CloudSyncRepository.ServerResult) -> Unit) {
        viewModelScope.launch { onDone(repo.setServer(url)) }
    }

    fun resolveConflict(keepCloud: Boolean) {
        viewModelScope.launch { repo.resolveConflict(keepCloud); refreshBackup() }
    }

    companion object {
        /** XXXX-XXXX-XXXX-XXXX-XXXX for reading out or writing down. */
        fun groupedKey(key: String): String = key.chunked(4).joinToString("-")
    }
}
