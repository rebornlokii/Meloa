package com.meloa.music.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meloa.music.data.provider.MornyeCatalogKind
import com.meloa.music.data.provider.MornyeCatalogRepository
import com.meloa.music.data.provider.MornyeProviderRepository
import com.meloa.music.data.provider.MornyeTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

data class MornyeBrowseItemUi(
    val kind: MornyeCatalogKind,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val track: MornyeTrack,
)

data class MornyeBrowseSectionUi(
    val title: String,
    val items: List<MornyeBrowseItemUi>,
)

data class MornyeBrowseUiState(
    val loading: Boolean = true,
    val providerId: String = "",
    val providerName: String = "",
    val greeting: String = "",
    val sections: List<MornyeBrowseSectionUi> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class MornyeBrowseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: MornyeCatalogRepository,
    private val providers: MornyeProviderRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MornyeBrowseUiState())
    val state: StateFlow<MornyeBrowseUiState> = _state.asStateFlow()

    private val providerId: String = savedStateHandle.get<String>("providerId").orEmpty()

    init {
        load()
    }

    fun retry() = load()

    private fun load() {
        if (providerId.isBlank()) {
            _state.value = MornyeBrowseUiState(
                loading = false,
                error = "This music service couldn't be opened.",
            )
            return
        }
        val provider = providers.state.value.provider(providerId)
        _state.update {
            it.copy(
                loading = true,
                providerId = providerId,
                providerName = provider?.displayName.orEmpty(),
                error = null,
            )
        }
        viewModelScope.launch {
            runCatching { catalog.homeFeed(providerId) }
                .onSuccess { feed ->
                    val sections = feed.sections.mapIndexed { index, section ->
                        MornyeBrowseSectionUi(
                            title = section.title.ifBlank { "For you" },
                            items = section.items.mapNotNull { track ->
                                val kind = MornyeCatalogKind.fromItemType(track.itemType) ?: return@mapNotNull null
                                val artwork = track.coverUrl
                                    .ifBlank { track.images }
                                    .ifBlank { track.imageUrl }
                                    .takeIf { it.isNotBlank() }
                                val subtitle = when (kind) {
                                    MornyeCatalogKind.SONGS -> track.artists.ifBlank { "Song" }
                                    MornyeCatalogKind.ALBUMS -> listOf(
                                        track.artists,
                                        track.releaseDate.take(4),
                                    ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Album" }
                                    MornyeCatalogKind.ARTISTS -> "Artist"
                                    MornyeCatalogKind.PLAYLISTS -> "Playlist"
                                }
                                MornyeBrowseItemUi(
                                    kind = kind,
                                    title = track.name.ifBlank { "Untitled" },
                                    subtitle = subtitle,
                                    artworkUrl = artwork,
                                    track = track,
                                )
                            },
                        )
                    }.filter { it.items.isNotEmpty() }
                    _state.update {
                        it.copy(
                            loading = false,
                            providerName = providers.state.value.provider(providerId)?.displayName
                                ?: it.providerName,
                            greeting = feed.greeting,
                            sections = sections,
                            error = null,
                        )
                    }
                }
                .onFailure { error ->
                    Timber.w(error, "Music service home feed unavailable")
                    _state.update {
                        it.copy(
                            loading = false,
                            error = "This music service couldn't be loaded right now. Check your connection and try again.",
                        )
                    }
                }
        }
    }
}
