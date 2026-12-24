package com.meloa.music.data.provider

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A user-facing music service backed by a bundled Mornye extension. */
@Serializable
data class MornyeProvider(
    val id: String,
    @SerialName("display_name") val displayName: String,
    val version: String = "",
    val description: String = "",
    val enabled: Boolean = false,
    val status: String = "disabled",
    @SerialName("error_message") val errorMessage: String = "",
    @SerialName("has_metadata_provider") val hasMetadata: Boolean = false,
    @SerialName("has_download_provider") val hasDownloads: Boolean = false,
    @SerialName("has_lyrics_provider") val hasLyrics: Boolean = false,
    @SerialName("quality_options") val qualityOptions: List<MornyeManifestQualityOption> = emptyList(),
    @SerialName("search_behavior") val searchBehavior: MornyeSearchBehavior? = null,
    val capabilities: Map<String, JsonElement> = emptyMap(),
    val settings: List<MornyeProviderSetting> = emptyList(),
) {
    val catalogOnly: Boolean get() = hasMetadata && !hasDownloads
    val supportsCustomSearch: Boolean get() = searchBehavior?.enabled == true
    val supportsHomeFeed: Boolean
        get() = capabilities["homeFeed"]?.let {
            runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull()
        } == true
    val supportsVerification: Boolean get() = id in VERIFYING_PROVIDERS

    fun searchFilterId(kind: MornyeCatalogKind): String? {
        val filters = searchBehavior?.filters.orEmpty().map { it.id.trim().lowercase() }
        if (filters.isEmpty()) return null
        val matches = when (kind) {
            MornyeCatalogKind.SONGS -> setOf("tracks", "track", "songs", "song")
            MornyeCatalogKind.ALBUMS -> setOf("albums", "album", "releases", "release")
            MornyeCatalogKind.ARTISTS -> setOf("artists", "artist")
            MornyeCatalogKind.PLAYLISTS -> setOf("playlists", "playlist")
        }
        return filters.firstOrNull { it in matches }
    }

    fun supportsSearchKind(kind: MornyeCatalogKind): Boolean =
        supportsCustomSearch && (searchBehavior?.filters.isNullOrEmpty() || searchFilterId(kind) != null)
    val fallbackTier: String
        get() = capabilities["downloadFallbackTier"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val iconAsset: String
        get() = if (id == "ytmusic-spotiflac") {
            "extensions/icons/$id.jpg"
        } else {
            "extensions/icons/$id.png"
        }
    val qualityChoices: List<HostQuality>
        get() = MornyeQualityResolver.availableQualities(
            options = qualityOptions.map { MornyeQualityOption(it.id, it.label, it.kind) },
            capabilities = mapOf("downloadFallbackTier" to fallbackTier),
        )

    fun qualityOption(tier: HostQuality): String? = MornyeQualityResolver.resolve(
        options = qualityOptions.map { MornyeQualityOption(it.id, it.label, it.kind) },
        requested = tier,
        capabilities = mapOf("downloadFallbackTier" to fallbackTier),
    )

    /** Only friendly, non-credential settings are exposed by the host UI. */
    val friendlySettings: List<MornyeProviderSetting>
        get() = settings.filter { it.key in FRIENDLY_SETTING_KEYS }

    companion object {
        private val FRIENDLY_SETTING_KEYS = setOf(
            "storefront",
            "homeCountry",
            "countryCode",
            "lang",
            "preferExplicit",
        )
        private val VERIFYING_PROVIDERS = setOf(
            "amazon",
            "apple-music",
            "beatport",
            "deezer",
            "qobuz-web",
            "tidal-web",
        )
    }
}

@Serializable
data class MornyeSearchBehavior(
    val enabled: Boolean = false,
    val filters: List<MornyeSearchFilter> = emptyList(),
)

@Serializable
data class MornyeSearchFilter(
    val id: String,
    val label: String = "",
)

@Serializable
data class MornyeManifestQualityOption(
    val id: String,
    val label: String = "",
    val description: String = "",
    val kind: String? = null,
)

@Serializable
data class MornyeProviderSetting(
    val key: String,
    val label: String,
    @SerialName("type") val type: String = "string",
    val description: String = "",
    val required: Boolean = false,
    val secret: Boolean = false,
    val default: JsonElement? = null,
    val options: List<String> = emptyList(),
)

@Serializable
data class MornyePendingAuth(
    @SerialName("extension_id") val extensionId: String,
    @SerialName("auth_url") val authUrl: String,
    @SerialName("callback_url") val callbackUrl: String = "",
    val state: String = "",
)

@Serializable
data class MornyeRegistryEntry(
    val id: String,
    val version: String,
    @SerialName("download_url") val downloadUrl: String = "",
    val sha256: String = "",
    @SerialName("min_app_version") val minAppVersion: String = "",
    @SerialName("registry_url") val registryUrl: String = "",
)

@Serializable
private data class RegistryDocument(
    val extensions: List<MornyeRegistryEntry> = emptyList(),
)

internal object MornyeProviderJson {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun allProviders(raw: String): List<MornyeProvider> = runCatching {
        json.decodeFromString<List<MornyeProvider>>(raw)
    }.getOrDefault(emptyList())

    fun providers(raw: String): List<MornyeProvider> = allProviders(raw).filterNot {
        // The runtime helper is internal. Jellyfin remains in the existing native account flow
        // rather than appearing as a second, differently configured Jellyfin account.
        it.id == "utilities" || it.id == "jellyfin"
    }

    fun registry(raw: String): List<MornyeRegistryEntry> = runCatching {
        json.decodeFromString<RegistryDocument>(raw).extensions
    }.getOrDefault(emptyList())

    fun settings(raw: String): Map<String, JsonElement> = runCatching {
        json.parseToJsonElement(raw).jsonObject.toMap()
    }.getOrDefault(emptyMap())

    fun jsonObject(values: Map<String, JsonElement>): String = JsonObject(values).toString()

    fun primitive(value: String): JsonPrimitive = JsonPrimitive(value)
    fun primitive(value: Boolean): JsonPrimitive = JsonPrimitive(value)

    fun booleanSetting(settings: Map<String, JsonElement>, key: String, fallback: Boolean): Boolean =
        settings[key]?.jsonPrimitive?.booleanOrNull ?: fallback

    fun stringSetting(settings: Map<String, JsonElement>, key: String, fallback: String = ""): String =
        settings[key]?.jsonPrimitive?.contentOrNull ?: fallback

    fun stringArray(raw: String): List<String> = runCatching {
        json.parseToJsonElement(raw).jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }
    }.getOrDefault(emptyList())
}

/** Semantic-ish version comparison used to prevent silent registry downgrades. */
internal fun isNewerProviderVersion(candidate: String, installed: String): Boolean {
    fun parts(value: String) = value.split('-', '.', '+')
        .map { part -> part.toLongOrNull() ?: 0L }
    val left = parts(candidate)
    val right = parts(installed)
    val size = maxOf(left.size, right.size)
    for (index in 0 until size) {
        val a = left.getOrElse(index) { 0L }
        val b = right.getOrElse(index) { 0L }
        if (a != b) return a > b
    }
    return false
}
