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
import kotlinx.serialization.Transient
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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
    /** Nested tracks carried by home-feed chart/virtual albums. */
    @Transient val virtualTracks: List<MornyeTrack> = emptyList(),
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

data class MornyeHomeFeed(
    val greeting: String = "",
    val sections: List<MornyeHomeSection> = emptyList(),
)

data class MornyeHomeSection(
    val title: String = "",
    val uri: String = "",
    val items: List<MornyeTrack> = emptyList(),
)

/** Converts native provider metadata into Meloa's existing Song/Search models. */
@Singleton
class MornyeCatalogRepository @Inject constructor(
    private val backend: MornyeBackend,
    private val providers: MornyeProviderRepository,
) {
    private val trackCache = java.util.concurrent.ConcurrentHashMap<String, MornyeTrack>()
    private val virtualCollections = java.util.concurrent.ConcurrentHashMap<String, MornyeCollection>()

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

    suspend fun homeFeed(providerId: String): MornyeHomeFeed = backend.call { manager ->
        parseHomeFeed(manager.getExtensionHomeFeedJson(providerId, null), providerId)
    }

    private fun parseHomeFeed(raw: String, providerId: String): MornyeHomeFeed {
        val root = runCatching {
            MornyeProviderJson.json.parseToJsonElement(raw)
        }.getOrNull() ?: return MornyeHomeFeed()
        val rootObject = root as? JsonObject
        if (rootObject != null) {
            val success = rootObject["success"]?.let {
                runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull()
            }
            if (success == false) {
                error(rootObject.string("error").ifBlank { "This music service isn't available right now." })
            }
        }
        val sections = mutableListOf<MornyeHomeSection>()
        val sectionArray = rootObject?.get("sections") as? JsonArray
        if (sectionArray != null) {
            for (element in sectionArray) {
                val sectionObject = element as? JsonObject ?: continue
                val items = parseHomeItems(sectionObject["items"], providerId)
                if (items.isEmpty()) continue
                items.forEach {
                    cacheTrack(providerId, it)
                    registerVirtualCollection(it, providerId)
                }
                sections += MornyeHomeSection(
                    title = sectionObject.string("title").ifBlank { sectionObject.string("name") },
                    uri = sectionObject.string("uri"),
                    items = items,
                )
            }
        }
        if (sections.isEmpty()) {
            val looseItems = if (rootObject != null) {
                parseHomeItems(rootObject["items"] ?: root, providerId)
            } else {
                parseHomeItems(root, providerId)
            }
            looseItems.forEach {
                cacheTrack(providerId, it)
                registerVirtualCollection(it, providerId)
            }
            if (looseItems.isNotEmpty()) sections += MornyeHomeSection(items = looseItems)
        }
        return MornyeHomeFeed(
            greeting = rootObject?.string("greeting").orEmpty(),
            sections = sections,
        )
    }

    private fun parseHomeItems(element: JsonElement?, providerId: String): List<MornyeTrack> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val objectValue = item as? JsonObject ?: return@mapNotNull null
            val entry = if (
                objectValue["id"] == null &&
                objectValue["name"] == null &&
                objectValue["title"] == null
            ) {
                objectValue["data"] as? JsonObject ?: objectValue
            } else {
                objectValue
            }
            parseHomeEntry(entry, providerId).takeIf {
                it.id.isNotBlank() && it.name.isNotBlank()
            }
        }
    }

    private fun parseHomeEntry(obj: JsonObject, providerId: String): MornyeTrack {
        val albumObject = obj["album"] as? JsonObject
        val artistObject = obj["artist"] as? JsonObject
        val albumArtistObject = obj["album_artist"] as? JsonObject
        val uri = obj.string("uri")
        val rawType = listOf("item_type", "type", "kind").firstNotNullOfOrNull { key ->
            obj.string(key).takeIf { it.isNotBlank() }
        }
        val id = listOf("id", "track_id", "album_id", "artist_id", "playlist_id")
            .firstNotNullOfOrNull { key -> obj.string(key).takeIf { it.isNotBlank() } }
            ?: uri.substringAfterLast(':').substringAfterLast('/')
        val itemType = rawType ?: when {
            uri.contains(":album:") || uri.startsWith("spotify:album") -> "album"
            uri.contains(":artist:") -> "artist"
            uri.contains(":playlist:") -> "playlist"
            else -> "track"
        }
        val normalizedKind = MornyeCatalogKind.fromItemType(itemType)
        val virtualTracks = if (
            obj["tracks"] is JsonArray &&
            normalizedKind != null &&
            normalizedKind != MornyeCatalogKind.SONGS
        ) {
            parseEntries(obj["tracks"], providerId, "track")
                .filter { it.id.isNotBlank() }
                .map { it.copy(providerId = providerId, itemType = "track") }
        } else {
            emptyList()
        }
        val cover = listOf(
            obj.string("cover_url"),
            obj.string("image_url"),
            obj.string("cover"),
            imageUrlText(obj["images"]),
            imageUrlText(obj["image"]),
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val artists = jsonLabel(obj["artists"])
            .ifBlank { artistObject?.string("name").orEmpty() }
            .ifBlank { obj.string("artist_name") }
            .ifBlank { obj.string("artist") }
        val albumArtist = albumArtistObject?.string("name").orEmpty()
            .ifBlank { obj.string("album_artist") }
        return MornyeTrack(
            id = id,
            name = obj.string("name").ifBlank { obj.string("title") },
            artists = artists,
            albumName = obj.string("album_name")
                .ifBlank { albumObject?.string("name").orEmpty() }
                .ifBlank { obj.string("album") },
            albumId = obj.string("album_id").ifBlank { albumObject?.string("id").orEmpty() },
            artistId = obj.string("artist_id").ifBlank { artistObject?.string("id").orEmpty() },
            albumArtist = albumArtist,
            coverUrl = cover,
            images = cover,
            imageUrl = cover,
            durationMs = obj.longValue("duration_ms").takeIf { it > 0 }
                ?: obj.longValue("duration"),
            trackNumber = obj.intValue("track_number"),
            totalTracks = obj.intValue("total_tracks"),
            discNumber = obj.intOrNull("disc_number"),
            releaseDate = obj.string("release_date").ifBlank { obj.string("year") },
            explicit = obj["explicit"]?.let {
                runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull()
            } ?: false,
            isrc = obj.string("isrc"),
            providerId = providerId,
            itemType = itemType,
            previewUrl = obj.string("preview_url"),
            spotifyId = obj.string("spotify_id"),
            virtualTracks = virtualTracks,
        )
    }

    private fun registerVirtualCollection(track: MornyeTrack, providerId: String) {
        if (track.virtualTracks.isEmpty()) return
        val kind = when (MornyeCatalogKind.fromItemType(track.itemType)) {
            MornyeCatalogKind.ALBUMS -> "album"
            MornyeCatalogKind.PLAYLISTS -> "playlist"
            MornyeCatalogKind.ARTISTS -> "artist"
            else -> return
        }
        val id = track.id.takeIf { it.isNotBlank() } ?: return
        track.virtualTracks.forEach { cacheTrack(providerId, it) }
        virtualCollections[virtualCollectionKey(providerId, kind, id)] = MornyeCollection(
            providerId = providerId,
            kind = kind,
            title = track.name,
            subtitle = track.artists,
            artworkUrl = track.artworkUrl(),
            description = "",
            tracks = track.virtualTracks,
        )
    }

    private fun cacheTrack(providerId: String, track: MornyeTrack) {
        if (track.id.isNotBlank()) {
            trackCache[MornyeSongUri.create(providerId, track.id)] = track
        }
    }

    private fun virtualCollectionKey(providerId: String, kind: String, id: String): String =
        "$providerId:$kind:$id"

    suspend fun collection(providerId: String, kind: String, id: String): MornyeCollection {
        virtualCollections[virtualCollectionKey(providerId, kind, id)]?.let { return it }
        return backend.call { manager ->
            require(kind in COLLECTION_KINDS) { "Unsupported collection" }
            val raw = manager.getProviderMetadataJson(providerId, kind, id, null)
            parseCollection(providerId, kind, id, MornyeProviderJson.json.parseToJsonElement(raw).asObject())
        }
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

private fun JsonObject.intOrNull(name: String): Int? =
    this[name]?.let { value -> runCatching { value.jsonPrimitive.intOrNull }.getOrNull() }

private fun JsonObject.intValue(name: String): Int = intOrNull(name) ?: 0

private fun JsonObject.longValue(name: String): Long =
    this[name]?.let { value -> runCatching { value.jsonPrimitive.longOrNull }.getOrNull() } ?: 0L

private fun jsonLabel(element: JsonElement?): String = when (element) {
    is JsonPrimitive -> element.contentOrNull.orEmpty()
    is JsonArray -> element.mapNotNull { item ->
        when (item) {
            is JsonPrimitive -> item.contentOrNull
            is JsonObject -> item.string("name")
            else -> null
        }
    }.filter { it.isNotBlank() }.joinToString(", ")
    is JsonObject -> element.string("name")
    else -> ""
}

private fun imageUrlText(element: JsonElement?): String = when (element) {
    is JsonPrimitive -> element.contentOrNull.orEmpty()
    is JsonArray -> element.firstNotNullOfOrNull { item ->
        when (item) {
            is JsonPrimitive -> item.contentOrNull?.takeIf { it.isNotBlank() }
            is JsonObject -> item.string("url")
                .ifBlank { item.string("src") }
                .takeIf { it.isNotBlank() }
            else -> null
        }
    }.orEmpty()
    is JsonObject -> element.string("url").ifBlank { element.string("src") }
    else -> ""
}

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
