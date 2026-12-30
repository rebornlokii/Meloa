package com.meloa.music.presentation.viewmodel

import androidx.compose.runtime.Immutable
import com.meloa.music.data.model.Album
import com.meloa.music.data.model.Artist
import com.meloa.music.data.model.FolderSource
import com.meloa.music.data.model.MusicFolder
import com.meloa.music.data.model.Song
import com.meloa.music.data.model.SearchResultItem
import com.meloa.music.data.model.SortOption
import com.meloa.music.data.model.SearchFilterType
import com.meloa.music.data.model.SearchHistoryItem
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Immutable
data class HomeCollageSettings(
    val pattern: com.meloa.music.data.preferences.CollagePattern =
        com.meloa.music.data.preferences.CollagePattern.default,
    val autoRotate: Boolean = false,
    val motion: com.meloa.music.data.preferences.CollageMotion =
        com.meloa.music.data.preferences.CollageMotion.default,
    val spacing: com.meloa.music.data.preferences.CollageSpacing =
        com.meloa.music.data.preferences.CollageSpacing.default,
)

@Immutable
data class PlayerUiState(
    val currentPlaybackQueue: ImmutableList<Song> = persistentListOf(),
    /** Empty until playback names its queue; the UI then falls back to a localized label. */
    val currentQueueSourceName: String = "",
    /** Page the queue was started from, so the player can link back to it. */
    val currentQueueSource: PlaybackQueueSource? = null,
    val searchResults: ImmutableList<SearchResultItem> = persistentListOf(),
    val musicFolders: ImmutableList<MusicFolder> = persistentListOf(),
    val sortOption: SortOption = SortOption.SongDefaultOrder,
    val isLoadingInitialSongs: Boolean = false,
    val isLoadingLibrary: Boolean = false,
    val filteredSongs: ImmutableList<Song> = persistentListOf(),
    val isFiltering: Boolean = false,
    val showDismissUndoBar: Boolean = false,
    val dismissedSong: Song? = null,
    val dismissedQueue: ImmutableList<Song> = persistentListOf(),
    val dismissedQueueName: String = "",
    val dismissedPosition: Long = 0L,
    val currentFolder: MusicFolder? = null,
    val currentFolderPath: String? = null,
    val folderSource: FolderSource = FolderSource.INTERNAL,
    val folderSourceRootPath: String = "",
    val isSdCardAvailable: Boolean = false,
    val lavaLampColors: ImmutableList<androidx.compose.ui.graphics.Color> = persistentListOf(),
    val undoBarVisibleDuration: Long = 4000L,
    val isFolderFilterActive: Boolean = false,
    val isFoldersPlaylistView: Boolean = false,
    val preparingSongId: String? = null,
    val isLoadingLibraryCategories: Boolean = false,
    val isAlbumsListView: Boolean = false,
    val isPlaylistsGridView: Boolean = false,
    val currentFavoriteSortOption: SortOption = SortOption.LikedSongDateLiked,
    val currentAlbumSortOption: SortOption = SortOption.AlbumTitleAZ,
    val currentArtistSortOption: SortOption = SortOption.ArtistNameAZ,
    val currentFolderSortOption: SortOption = SortOption.FolderNameAZ,
    val currentFolderSongSortOption: SortOption = SortOption.FolderSongTitleAZ,
    val folderBackGestureNavigationEnabled: Boolean = true,
    val currentSongSortOption: SortOption = SortOption.SongTitleAZ,
    val searchHistory: ImmutableList<SearchHistoryItem> = persistentListOf(),
    val searchQuery: String = "",
    val isSyncingLibrary: Boolean = false,
    val selectedSearchFilter: SearchFilterType = SearchFilterType.ALL,
    val currentStorageFilter: com.meloa.music.data.model.StorageFilter = com.meloa.music.data.model.StorageFilter.ALL,
    val hideLocalMedia: Boolean = false,
    val showQueueItemUndoBar: Boolean = false,
    val lastRemovedQueueSong: Song? = null,
    val lastRemovedQueueIndex: Int = -1
)
