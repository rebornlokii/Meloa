package com.meloa.music.data.provider

import com.meloa.music.data.model.Album
import com.meloa.music.data.model.Artist
import com.meloa.music.data.model.Playlist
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import timber.log.Timber

enum class MornyeCatalogKind {
    SONGS, ALBUMS, ARTISTS, PLAYLISTS;

    companion object {
        fun fromItemType(value: String): MornyeCatalogKind? {
            val type = value.trim().lowercase()
            return when {
                type.contains("album") || type.contains("release") -> ALBUMS
                type.contains("artist") || type == "user" -> ARTISTS
                type.contains("playlist") -> PLAYLISTS
                type.isBlank() || type.contains("track") || type.contains("song") -> SONGS
                else -> null
            }
        }
    }
}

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
    @SerialName("image_url") val imageUrl: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("track_number") val trackNumber: Int = 0,
    @SerialName("total_tracks") val totalTracks: Int = 0,
    @SerialName("disc_number") val discNumber: Int? = null,
    @SerialName("release_date") val releaseDate: String = "",
    val explicit: Boolean = false,
    val isrc: String = "",
    @SerialName("provider_id") val providerId: String = "",
    @SerialName("item_type") val itemType: String = "track",
    @SerialName("preview_url") val previewUrl: String = "",
    @SerialName("spotify_id") val spotifyId: String = "",
)

data class MornyeCollection(
    val providerId: String,
    val kind: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val description: String = "",
    val tracks: List<MornyeTrack> = emptyList(),
    val albums: List<MornyeTrack> = emptyList(),
)

/** Converts native provider metadata into Meloa's existing Song/Search models. */
@Singleton
class MornyeCatalogRepository @Inject constructor(
    private val backend: MornyeBackend,
    private val providers: MornyeProviderRepository,
) {
    private val trackCache = java.util.concurrent.ConcurrentHashMap<String, MornyeTrack>()

    fun search(query: String, filter: SearchFilterType): Flow<List<SearchResultItem>> = flow {
        if (query.isBlank() || filter == SearchFilterType.LYRICS) {
            emit(emptyList())
            return@flow
        }
        val state = providers.state.value
        val ordered = state.providers
            .filter { it.enabled && it.supportsCustomSearch }
            .sortedWith(
                compareBy<MornyeProvider> { it.catalogOnly }
                    .thenByDescending { it.id in state.verifiedProviderIds }
            )
        val requestedKinds: List<MornyeCatalogKind?> = when (filter) {
            SearchFilterType.ALL -> listOf(null)
            SearchFilterType.SONGS -> listOf(MornyeCatalogKind.SONGS)
            SearchFilterType.ALBUMS -> listOf(MornyeCatalogKind.ALBUMS)
            SearchFilterType.ARTISTS -> listOf(MornyeCatalogKind.ARTISTS)
            SearchFilterType.PLAYLISTS -> listOf(MornyeCatalogKind.PLAYLISTS)
            SearchFilterType.LYRICS -> emptyList()
        }
        val results = LinkedHashMap<String, SearchResultItem>()
        emit(emptyList())
        for (provider in ordered) {
            for (requested in requestedKinds) {
                if (requested != null && !provider.supportsSearchKind(requested)) continue
                val filterId = requested?.let { provider.searchFilterId(it) }
                val options = buildJsonObject {
                    if (filterId != null) put("filter", filterId)
                    put("limit", searchLimit(requested))
                    put("offset", 0)
                }.toString()
                val entries = runCatching {
                    backend.call { manager ->
                        MornyeProviderJson.json.decodeFromString<List<MornyeTrack>>(
                            manager.customSearchJson(provider.id, query, options, null)
                        )
                    }
                }.onFailure { Timber.w(it, "Search unavailable from %s", provider.id) }
                    .getOrDefault(emptyList())
                for (entry in entries) {
                    val actualKind = MornyeCatalogKind.fromItemType(entry.itemType)
                    if (requested != null && actualKind != null && actualKind != requested) continue
                    val kind = requested ?: actualKind ?: continue
                    val normalized = entry.copy(
                        providerId = provider.id,
                        itemType = when (kind) {
                            MornyeCatalogKind.SONGS -> "track"
                            MornyeCatalogKind.ALBUMS -> "album"
                            MornyeCatalogKind.ARTISTS -> "artist"
                            MornyeCatalogKind.PLAYLISTS -> "playlist"
                        },
                    )
                    val key: String
                    val item: SearchResultItem = when (kind) {
                        MornyeCatalogKind.SONGS -> {
                            if (normalized.id.isBlank()) continue
                            val song = normalized.toSong(provider.id)
                            trackCache[song.contentUriString] = normalized
                            key = "song:${song.contentUriString}"
                            SearchResultItem.SongItem(song)
                        }
                        MornyeCatalogKind.ALBUMS -> {
                            if (normalized.id.isBlank()) continue
                            key = "album:${provider.id}:${normalized.id}"
                            SearchResultItem.AlbumItem(normalized.toAlbum(provider.id))
                        }
                        MornyeCatalogKind.ARTISTS -> {
                            if (normalized.id.isBlank()) continue
                            key = "artist:${provider.id}:${normalized.id}"
                            SearchResultItem.ArtistItem(normalized.toArtist(provider.id))
                        }
                        MornyeCatalogKind.PLAYLISTS -> {
                            if (normalized.id.isBlank()) continue
                            key = "playlist:${provider.id}:${normalized.id}"
                            SearchResultItem.PlaylistItem(normalized.toPlaylist(provider.id))
                        }
                    }
                    results.putIfAbsent(key, item)
                }
                emit(results.values.toList())
            }
        }
    }

    fun cachedTrack(sourceUri: String): MornyeTrack? = trackCache[sourceUri]

    suspend fun track(providerId: String, trackId: String): MornyeTrack = backend.call { manager ->
        val raw = manager.getProviderMetadataJson(providerId, "track", trackId, null)
        val root = MornyeProviderJson.json.parseToJsonElement(raw)
        val trackJson = root.asObject()["track"] ?: root
        parseEntry(trackJson, providerId, "track", fallbackId = trackId)
            .also { trackCache[MornyeSongUri.create(providerId, trackId)] = it }
    }

    suspend fun homeFeed(providerId: String): JsonElement = backend.call {
        MornyeProviderJson.json.parseToJsonElement(it.getExtensionHomeFeedJson(providerId, null))
    }

    suspend fun collection(providerId: String, kind: String, id: String): MornyeCollection =
        backend.call { manager ->
            require(kind in COLLECTION_KINDS) { "Unsupported collection" }
            val raw = manager.getProviderMetadataJson(providerId, kind, id, null)
            parseCollection(providerId, kind, id, MornyeProviderJson.json.parseToJsonElement(raw).asObject())
        }

    suspend fun handleUrl(url: String): JsonElement = backend.call {
        MornyeProviderJson.json.parseToJsonElement(it.handleUrlJson(url))
    }

    private fun parseCollection(
        providerId: String,
        kind: String,
        fallbackId: String,
        root: JsonObject,
    ): MornyeCollection {
        val infoKey = when (kind) {
            "album" -> "album_info"
            "playlist" -> "playlist_info"
            else -> "artist_info"
        }
        val infoObject = root[infoKey].asObject()
        val info = parseEntry(infoObject, providerId, kind, fallbackId)
        val tracksKey = if (kind == "artist") "top_tracks" else "track_list"
        val tracks = parseEntries(root[tracksKey], providerId, "track").map { track ->
            track.copy(providerId = providerId, itemType = "track")
        }
        tracks.forEach { track ->
            if (track.id.isNotBlank()) {
                trackCache[MornyeSongUri.create(providerId, track.id)] = track
            }
        }
        val albums = if (kind == "artist") {
            (parseEntries(root["albums"], providerId, "album") +
                parseEntries(root["releases"], providerId, "album"))
                .filter { it.id.isNotBlank() }
                .distinctBy { it.id }
        } else {
            emptyList()
        }
        val subtitle = when (kind) {
            "album" -> listOf(info.artists, info.releaseDate.take(4))
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            "playlist" -> infoObject["owner"].asObject().string("name").ifBlank { "Playlist" }
            else -> "Artist"
        }
        return MornyeCollection(
            providerId = providerId,
            kind = kind,
            title = info.name.ifBlank {
                when (kind) {
                    "album" -> "Album"
                    "playlist" -> "Playlist"
                    else -> "Artist"
                }
            },
            subtitle = subtitle,
            artworkUrl = info.artworkUrl(),
            description = infoObject.string("description").ifBlank {
                infoObject.string("editorial_notes")
            },
            tracks = tracks,
            albums = albums,
        )
    }

    private fun parseEntries(element: JsonElement?, providerId: String, defaultType: String): List<MornyeTrack> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            parseEntry(item, providerId, defaultType, fallbackId = "")
                .takeIf { it.id.isNotBlank() }
        }
    }

    private fun parseEntry(
        element: JsonElement?,
        providerId: String,
        defaultType: String,
        fallbackId: String,
    ): MornyeTrack {
        val obj = element.asObject()
        val decoded = runCatching {
            MornyeProviderJson.json.decodeFromJsonElement(MornyeTrack.serializer(), element ?: obj)
        }.getOrNull() ?: MornyeTrack(id = fallbackId)
        val rawType = obj.string("item_type")
        return decoded.copy(
            id = decoded.id.ifBlank { fallbackId },
            providerId = providerId,
            itemType = rawType.ifBlank { defaultType },
        )
    }

    private fun searchLimit(kind: MornyeCatalogKind?): Int = when (kind) {
        MornyeCatalogKind.SONGS -> 12
        MornyeCatalogKind.ALBUMS -> 8
        MornyeCatalogKind.ARTISTS -> 6
        MornyeCatalogKind.PLAYLISTS -> 6
        null -> 12
    }

    companion object {
        private val COLLECTION_KINDS = setOf("album", "artist", "playlist")
    }
}

private fun JsonElement?.asObject(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

private fun JsonObject.string(name: String): String =
    this[name]?.let { value -> runCatching { value.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

private fun JsonObject.integer(name: String): Int =
    this[name]?.let { value -> runCatching { value.jsonPrimitive.intOrNull }.getOrNull() } ?: 0

private fun MornyeTrack.artworkUrl(): String? =
    listOf(coverUrl, images, imageUrl).firstOrNull { it.isNotBlank() }?.takeIf { it.isNotBlank() }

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
        albumArtUriString = artworkUrl(),
        duration = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = releaseDate.take(4).toIntOrNull() ?: 0,
        mimeType = null,
        bitrate = null,
        sampleRate = null,
    )
}

fun MornyeTrack.toAlbum(providerId: String): Album = Album(
    id = stableMornyeId("album:$providerId:$id"),
    title = name.ifBlank { "Album" },
    artist = artists.ifBlank { albumArtist },
    year = releaseDate.take(4).toIntOrNull() ?: 0,
    dateAdded = 0L,
    albumArtUriString = artworkUrl(),
    songCount = totalTracks,
    albumArtist = albumArtist.ifBlank { null },
    providerId = providerId,
    remoteId = id,
)

fun MornyeTrack.toArtist(providerId: String): Artist = Artist(
    id = stableMornyeId("artist:$providerId:$id"),
    name = name.ifBlank { artists.ifBlank { "Artist" } },
    songCount = 0,
    imageUrl = artworkUrl(),
    providerId = providerId,
    remoteId = id,
)

fun MornyeTrack.toPlaylist(providerId: String): Playlist = Playlist(
    id = stableMornyeId("playlist:$providerId:$id").toString(),
    name = name.ifBlank { "Playlist" },
    songIds = emptyList(),
    coverImageUri = artworkUrl(),
    source = "MORNYE",
    providerId = providerId,
    remoteId = id,
)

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
