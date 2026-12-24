package com.meloa.music.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meloa.music.data.provider.MornyeAuthCallbackParser
import com.meloa.music.data.provider.MornyePendingAuth
import com.meloa.music.data.provider.MornyeProviderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

data class MornyeVerificationUiState(
    val loading: Boolean = true,
    val pending: MornyePendingAuth? = null,
    val completing: Boolean = false,
    val complete: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class MornyeVerificationViewModel @Inject constructor(
    private val repository: MornyeProviderRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MornyeVerificationUiState())
    val state: StateFlow<MornyeVerificationUiState> = _state.asStateFlow()
    private var providerId: String = ""
    private var startJob: Job? = null

    fun start(id: String) {
        if (providerId == id && (
                _state.value.loading || _state.value.pending != null || _state.value.complete
                )
        ) {
            return
        }
        providerId = id
        startJob?.cancel()
        _state.value = MornyeVerificationUiState()
        startJob = viewModelScope.launch {
            runCatching { repository.pendingAuth(id) }
                .onSuccess { pending ->
                    if (_state.value.completing || _state.value.complete) return@onSuccess
                    if (pending == null) {
                        // A usable stored session means there is nothing left to ask the user.
                        repository.markVerified(id)
                        _state.update { it.copy(loading = false, pending = null, complete = true) }
                    } else {
                        _state.update { it.copy(loading = false, pending = pending) }
                    }
                }
                .onFailure { error ->
                    if (_state.value.completing || _state.value.complete) return@onFailure
                    Timber.w(error, "Verification could not be started")
                    val disabled = error is IllegalArgumentException && error.message == "This music service is turned off."
                    _state.update {
                        it.copy(
                            loading = false,
                            error = if (disabled) {
                                "Turn on this music service in Accounts, then try again."
                            } else {
                                "Sign-in couldn't be started. Check your connection and try again."
                            },
                        )
                    }
                }
        }
    }

    fun onCallback(raw: String) {
        if (_state.value.completing || _state.value.complete) return
        val callback = MornyeAuthCallbackParser.parse(raw)
        if (callback == null) {
            _state.update { it.copy(error = "That confirmation link is incomplete or has expired.") }
            return
        }
        _state.update { it.copy(completing = true, error = null) }
        viewModelScope.launch {
            runCatching { repository.completeVerification(providerId, callback) }
                .onSuccess {
                    _state.update { it.copy(completing = false, complete = true) }
                    repository.refresh()
                }
                .onFailure { error ->
                    Timber.w(error, "Verification callback could not be completed")
                    _state.update {
                        it.copy(
                            completing = false,
                            error = "Sign-in couldn't be completed. Please start again.",
                        )
                    }
                }
        }
    }
}
