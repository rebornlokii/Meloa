package com.meloa.music.data.service.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.meloa.music.data.service.AutoPlayStarter
import com.meloa.music.data.service.AutoPlayTrigger

/**
 * Quick Settings tile that plays music without opening the app, and pauses it when tapped
 * while music plays. Unlike [ShuffleAllTileService] and [LastPlaylistTileService], which open
 * the app, it drives [com.meloa.music.data.service.MusicService] directly; what it
 * starts is set in Settings > Playback > Quick Settings tile.
 */
class PlayMusicTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        AutoPlayStarter.start(this, AutoPlayTrigger.QS_TILE)
    }
}
