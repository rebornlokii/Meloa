package com.meloa.music.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meloa.music.data.model.Album
import com.meloa.music.data.model.Song
import com.meloa.music.data.offline.CloudOfflineRepository
import com.meloa.music.data.provider.MornyeCatalogRepository
import com.meloa.music.data.provider.MornyeProviderRepository
import com.meloa.music.data.provider.toAlbum
import com.meloa.music.data.provider.toSong
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

data class MornyeCollectionUiState(
    val loading: Boolean = true,
    val providerId: String = "",
    val kind: String = "",
    val resourceId: String = "",
    val title: String = "",
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val description: String = "",
    val providerName: String = "",
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class MornyeCollectionViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: MornyeCatalogRepository,
    private val providers: MornyeProviderRepository,
    private val offline: CloudOfflineRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MornyeCollectionUiState())
    val state: StateFlow<MornyeCollectionUiState> = _state.asStateFlow()

    private val providerId: String = savedStateHandle.get<String>("providerId").orEmpty()
    private val kind: String = savedStateHandle.get<String>("kind").orEmpty()
    private val resourceId: String = savedStateHandle.get<String>("resourceId").orEmpty()

    init {
        load()
    }

    fun retry() = load()

    private fun load() {
        if (providerId.isBlank() || kind.isBlank() || resourceId.isBlank()) {
            _state.value = MornyeCollectionUiState(
                loading = false,
                providerId = providerId,
                kind = kind,
                resourceId = resourceId,
                error = "This collection couldn't be opened.",
            )
            return
        }
        _state.update {
            it.copy(
                loading = true,
                providerId = providerId,
                kind = kind,
                resourceId = resourceId,
                error = null,
            )
        }
        viewModelScope.launch {
            runCatching { catalog.collection(providerId, kind, resourceId) }
                .onSuccess { collection ->
                    val songs = collection.tracks
                        .filter { it.id.isNotBlank() }
                        .map { it.toSong(providerId) }
                    val albums = collection.albums.map { it.toAlbum(providerId) }
                    _state.value = MornyeCollectionUiState(
                        loading = false,
                        providerId = providerId,
                        kind = kind,
                        resourceId = resourceId,
                        title = collection.title,
                        subtitle = collection.subtitle,
                        artworkUrl = collection.artworkUrl,
                        description = collection.description,
                        providerName = providers.state.value.provider(providerId)?.displayName.orEmpty(),
                        songs = songs,
                        albums = albums,
                    )
                }
                .onFailure { error ->
                    Timber.w(error, "Music service collection unavailable")
                    _state.update {
                        it.copy(
                            loading = false,
                            error = "This collection couldn't be opened. Check your connection and try again.",
                        )
                    }
                }
        }
    }

    suspend fun downloadAll(): Int = runCatching {
        offline.enqueueAll(_state.value.songs)
    }.getOrDefault(0)
}
