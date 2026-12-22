package com.meloa.music.data.provider

import com.meloa.music.data.model.SearchFilterType
import com.meloa.music.data.model.SearchResultItem
import com.meloa.music.data.model.Song
import java.net.URLEncoder
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import timber.log.Timber

@Serializable
data class MornyeTrack(
    val id: String,
    val name: String = "",
    val artists: String = "",
    @SerialName("album_name") val albumName: String = "",
    @SerialName("album_id") val albumId: String = "",
    @SerialName("artist_id") val artistId: String = "",
    @SerialName("album_artist") val albumArtist: String = "",
    @SerialName("cover_url") val coverUrl: String = "",
    val images: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("track_number") val trackNumber: Int = 0,
    @SerialName("disc_number") val discNumber: Int? = null,
    @SerialName("release_date") val releaseDate: String = "",
    val explicit: Boolean = false,
    val isrc: String = "",
    @SerialName("provider_id") val providerId: String = "",
    @SerialName("item_type") val itemType: String = "track",
    @SerialName("preview_url") val previewUrl: String = "",
    @SerialName("spotify_id") val spotifyId: String = "",
)

/** Converts native provider metadata into Meloa's existing Song/Search models. */
@Singleton
class MornyeCatalogRepository @Inject constructor(
    private val backend: MornyeBackend,
    private val providers: MornyeProviderRepository,
) {
    private val trackCache = java.util.concurrent.ConcurrentHashMap<String, MornyeTrack>()

    fun search(query: String, filter: SearchFilterType): Flow<List<SearchResultItem>> = flow {
        if (query.isBlank() || filter !in setOf(SearchFilterType.ALL, SearchFilterType.SONGS)) {
            emit(emptyList())
            return@flow
        }
        val ordered = providers.state.value.providers
            .filter { it.enabled && it.hasMetadata }
            .sortedByDescending { it.id in providers.state.value.verifiedProviderIds }
        val results = LinkedHashMap<String, SearchResultItem>()
        emit(results.values.toList())
        for (provider in ordered) {
            val tracks = runCatching {
                backend.call { manager ->
                    MornyeProviderJson.json.decodeFromString<List<MornyeTrack>>(
                        manager.searchMetadataProvider(provider.id, query, 8, 10_000uL),
                    )
                }
            }.onFailure { Timber.w(it, "Search unavailable from %s", provider.id) }
                .getOrDefault(emptyList())
            tracks.forEach { track ->
                val song = track.toSong(provider.id)
                trackCache[song.contentUriString] = track.copy(providerId = provider.id)
                results.putIfAbsent(song.contentUriString, SearchResultItem.SongItem(song))
            }
            emit(results.values.toList())
        }
    }

    fun cachedTrack(sourceUri: String): MornyeTrack? = trackCache[sourceUri]

    suspend fun track(providerId: String, trackId: String): MornyeTrack = backend.call { manager ->
        val raw = manager.getProviderMetadataJson(providerId, "track", trackId, null)
        val root = MornyeProviderJson.json.parseToJsonElement(raw)
        val trackJson = root.asObject()["track"] ?: root
        MornyeProviderJson.json.decodeFromJsonElement(MornyeTrack.serializer(), trackJson)
            .copy(providerId = providerId)
            .also { trackCache[MornyeSongUri.create(providerId, trackId)] = it }
    }

    suspend fun homeFeed(providerId: String): JsonElement = backend.call {
        MornyeProviderJson.json.parseToJsonElement(it.getExtensionHomeFeedJson(providerId, null))
    }

    suspend fun collection(providerId: String, kind: String, id: String): JsonElement = backend.call {
        require(kind in setOf("album", "artist", "playlist")) { "Unsupported collection" }
        MornyeProviderJson.json.parseToJsonElement(
            it.getProviderMetadataJson(providerId, kind, id, null),
        )
    }

    suspend fun handleUrl(url: String): JsonElement = backend.call {
        MornyeProviderJson.json.parseToJsonElement(it.handleUrlJson(url))
    }
}

private fun JsonElement.asObject() = this as? kotlinx.serialization.json.JsonObject
    ?: kotlinx.serialization.json.JsonObject(emptyMap())

fun MornyeTrack.toSong(providerId: String): Song {
    val sourceUri = MornyeSongUri.create(providerId, id)
    val artistName = artists.ifBlank { albumArtist }
    val albumIdentity = albumId.ifBlank { albumName }
    return Song(
        id = stableMornyeId(sourceUri).toString(),
        title = name,
        artist = artistName,
        artistId = stableMornyeId("artist:$providerId:${artistId.ifBlank { artistName }}"),
        album = albumName,
        albumId = stableMornyeId("album:$providerId:$albumIdentity"),
        albumArtist = albumArtist.ifBlank { null },
        path = sourceUri,
        contentUriString = sourceUri,
        albumArtUriString = coverUrl.ifBlank { images }.ifBlank { null },
        duration = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = releaseDate.take(4).toIntOrNull() ?: 0,
        mimeType = null,
        bitrate = null,
        sampleRate = null,
    )
}

object MornyeSongUri {
    private const val SCHEME = "mornye"
    fun create(providerId: String, trackId: String): String =
        "$SCHEME://$providerId/${URLEncoder.encode(trackId, Charsets.UTF_8.name())}"

    fun isMornye(uri: String): Boolean = uri.startsWith("$SCHEME://")
    fun providerId(uri: String): String = uri.removePrefix("$SCHEME://").substringBefore('/')
    fun trackId(uri: String): String = java.net.URLDecoder.decode(
        uri.removePrefix("$SCHEME://").substringAfter('/', ""),
        Charsets.UTF_8.name(),
    )
}

/** Stable negative IDs cannot collide with MediaStore's positive local IDs. */
fun stableMornyeId(value: String): Long {
    val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    var result = 0L
    repeat(8) { index -> result = (result shl 8) or (bytes[index].toLong() and 0xff) }
    return (result and Long.MAX_VALUE).let { if (it == 0L) -1L else -it }
}
