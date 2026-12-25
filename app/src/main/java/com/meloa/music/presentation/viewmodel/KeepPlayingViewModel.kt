package com.meloa.music.presentation.viewmodel

import androidx.lifecycle.ViewModel
import com.meloa.music.data.keepplaying.KeepPlayingController
import com.meloa.music.data.model.Song
import com.meloa.music.data.playlist.nlp.MixReason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Keep playing and Start radio for the queue sheet and the song options. */
@HiltViewModel
class KeepPlayingViewModel @Inject constructor(
    private val keepPlayingController: KeepPlayingController,
) : ViewModel() {

    /** Queued songs that Keep playing or a radio added. */
    val addedMediaIds: StateFlow<Set<String>> = keepPlayingController.addedMediaIds

    /** Why Keep playing added [songId]; null when it did not add it. */
    fun reasonsFor(songId: String): List<MixReason>? = keepPlayingController.reasonsFor(songId)

    /** Makes the next queue that starts with [song] a radio: similar songs keep being added. */
    fun beginRadio(song: Song) {
        keepPlayingController.beginRadio(song.id)
    }

    /** Removes the upcoming songs Keep playing added and stops adding more to this queue. */
    fun clearAddedSongs() {
        keepPlayingController.clearAddedSongs()
    }
}
