package com.meloa.music.presentation.share

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import com.meloa.music.R
import com.meloa.music.data.model.Song
import com.meloa.music.presentation.components.SegmentedActionItem
import com.meloa.music.presentation.components.SongShareCardBottomSheet

/**
 * Song options row: opens Meloa's share card sheet for [song]. [isCurrentSong] is asked on tap,
 * so the card says "Now playing" only for the song that is playing then.
 */
@Composable
fun SongShareCardButton(song: Song, isCurrentSong: () -> Boolean, modifier: Modifier = Modifier) {
    var showCard by remember(song) { mutableStateOf(false) }
    var playingSong by remember(song) { mutableStateOf(false) }
    SegmentedActionItem(
        label = stringResource(R.string.song_share_card_action),
        icon = rememberVectorPainter(Icons.Rounded.Image),
        onClick = {
            playingSong = isCurrentSong()
            showCard = true
        },
        modifier = modifier,
    )
    if (showCard) {
        SongShareCardBottomSheet(
            song = song,
            onDismiss = { showCard = false },
            isCurrentSong = playingSong,
        )
    }
}
