package com.meloa.music.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meloa.music.data.loudness.LoudnessScanProgress
import com.meloa.music.data.loudness.LoudnessScanScheduler
import com.meloa.music.data.loudness.LoudnessStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Backs the "Analyze now" row: scan progress and how many songs have a measured loudness. */
@HiltViewModel
class LoudnessScanViewModel @Inject constructor(
    private val scheduler: LoudnessScanScheduler,
    store: LoudnessStore,
) : ViewModel() {

    val progress: StateFlow<LoudnessScanProgress?> = scheduler.progress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val measuredCount: StateFlow<Int> = store.measuredCount

    init {
        viewModelScope.launch(Dispatchers.IO) { store.load() }
    }

    fun scanNow() = scheduler.scanNow()
}
