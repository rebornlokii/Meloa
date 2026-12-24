package com.meloa.music.data.provider

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import timber.log.Timber

data class MornyeProviderUiState(
    val loading: Boolean = true,
    val providers: List<MornyeProvider> = emptyList(),
    val verifiedProviderIds: Set<String> = emptySet(),
    val qualities: Map<String, HostQuality> = emptyMap(),
    val downloadPriority: List<String> = emptyList(),
    val updating: Boolean = false,
    val friendlyError: String? = null,
) {
    fun provider(id: String): MornyeProvider? = providers.firstOrNull { it.id == id }
    fun isVerified(id: String): Boolean = id in verifiedProviderIds
    fun quality(id: String): HostQuality = qualities[id] ?: HostQuality.HIGH

    /** Region-aware suggestions; the searchable source sheet still contains every service. */
    fun suggestedProviders(locale: Locale): List<MornyeProvider> {
        val korean = locale.language.equals("ko", ignoreCase = true) ||
            locale.country.equals("KR", ignoreCase = true)
        return providers.filter { provider ->
            when (provider.id) {
                "bugs-music", "melon-music", "genie-music" -> korean ||
                    provider.id in verifiedProviderIds
                "jiosaavn" -> true
                else -> true
            }
        }
    }
}

@Singleton
class MornyeProviderRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backend: MornyeBackend,
) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences("mornye_provider_ui", Context.MODE_PRIVATE)
    private val accountPreferences: SharedPreferences =
        context.getSharedPreferences("mornye_account_state", Context.MODE_PRIVATE)
    private val started = AtomicBoolean(false)
    private val _state = MutableStateFlow(MornyeProviderUiState())
    val state: StateFlow<MornyeProviderUiState> = _state.asStateFlow()

    init {
        _state.update {
            it.copy(
                verifiedProviderIds = accountPreferences.getStringSet(KEY_VERIFIED, emptySet()).orEmpty(),
                qualities = readQualities(),
                downloadPriority = readDownloadPriority(),
            )
        }
    }

    /** Seeds bundled services once, then performs silent verified updates off the UI thread. */
    fun start(scope: CoroutineScope) {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            refresh()
            runCatching { backend.refreshRegistry() }
                .onFailure { Timber.w(it, "Silent music service update unavailable") }
            refresh()
        }
    }

    suspend fun refresh() {
        runCatching {
            backend.call { manager -> MornyeProviderJson.providers(manager.installed()) }
        }.onSuccess { providers ->
            val downloadableIds = providers.filter { it.hasDownloads }.map { it.id }
            val priority = _state.value.downloadPriority.filter { it in downloadableIds } +
                downloadableIds.filterNot { it in _state.value.downloadPriority }
            backend.call { manager ->
                manager.setProviderPriority("download", priority)
                manager.setFallbackProviders(priority)
            }
            _state.update {
                it.copy(
                    loading = false,
                    providers = providers.sortedBy { provider ->
                        PROVIDER_ORDER.indexOf(provider.id).let { index ->
                            if (index < 0) Int.MAX_VALUE else index
                        }
                    },
                    friendlyError = null,
                )
            }
        }.onFailure { error ->
            Timber.w(error, "Music services could not be initialized")
            _state.update {
                it.copy(
                    loading = false,
                    friendlyError = "Music services couldn't be opened. Please try again.",
                )
            }
        }
    }

    suspend fun setEnabled(providerId: String, enabled: Boolean) = mutation {
        backend.call { it.setEnabled(providerId, enabled) }
    }

    fun setQuality(providerId: String, quality: HostQuality) {
        preferences.edit().putString("$KEY_QUALITY$providerId", quality.name).apply()
        _state.update { it.copy(qualities = readQualities()) }
    }

    suspend fun setDownloadPriority(providerIds: List<String>) = mutation {
        val ordered = providerIds.distinct()
        backend.call { manager ->
            manager.setProviderPriority("download", ordered)
            manager.setFallbackProviders(ordered)
        }
        preferences.edit().putString(KEY_DOWNLOAD_PRIORITY, ordered.joinToString(",")).apply()
        _state.update { it.copy(downloadPriority = ordered) }
    }

    fun moveDownloadPriority(providerId: String, delta: Int) {
        val current = _state.value.downloadPriority.toMutableList()
        val index = current.indexOf(providerId)
        val destination = (index + delta).coerceIn(0, current.lastIndex)
        if (index < 0 || destination == index) return
        val moved = current.removeAt(index)
        current.add(destination, moved)
        _state.update { it.copy(downloadPriority = current) }
        preferences.edit().putString(KEY_DOWNLOAD_PRIORITY, current.joinToString(",")).apply()
    }

    suspend fun friendlySettings(providerId: String): Map<String, JsonElement> = backend.call { manager ->
        val provider = MornyeProviderJson.providers(manager.installed()).firstOrNull { it.id == providerId }
        val allowed = provider?.friendlySettings?.map { it.key }?.toSet().orEmpty()
        MornyeProviderJson.settings(manager.environment().use { it.settings(providerId) })
            .filterKeys { it in allowed }
    }

    suspend fun updateFriendlySetting(providerId: String, key: String, value: JsonElement) = mutation {
        require(key in ALLOWED_SETTINGS) { "Unsupported provider preference" }
        backend.call { manager ->
            val settings = manager.environment().use {
                MornyeProviderJson.settings(it.settings(providerId))
            }.toMutableMap()
            settings[key] = value
            manager.updateSettings(providerId, JsonObject(settings).toString())
        }
    }

    /**
     * Returns the pending browser challenge, or null when the provider is already signed in.
     * Signed-session preflight returns no challenge for a usable stored session.
     */
    suspend fun pendingAuth(providerId: String): MornyePendingAuth? = backend.call { manager ->
        val provider = MornyeProviderJson.providers(manager.installed())
            .firstOrNull { it.id == providerId }
            ?: error("Unknown music service")
        require(provider.enabled) { "This music service is turned off." }
        val raw = manager.getExtensionPendingAuthJson(providerId)
        if (raw.isBlank() || raw.trim() == "null") return@call null
        val pending = MornyeProviderJson.json.decodeFromString<MornyePendingAuth>(raw)
        require(pending.extensionId.isBlank() || pending.extensionId == providerId) {
            "Verification session does not match this service"
        }
        require(pending.authUrl.startsWith("https://")) { "Unsafe verification address" }
        pending.copy(
            state = pending.state.ifBlank {
                extractState(pending.authUrl) ?: extractState(pending.callbackUrl).orEmpty()
            },
        )
    }

    /** Marks an account verified after native confirmation or a reusable existing session. */
    fun markVerified(providerId: String) {
        val verified = _state.value.verifiedProviderIds + providerId
        accountPreferences.edit().putStringSet(KEY_VERIFIED, verified).apply()
        _state.update { it.copy(verifiedProviderIds = verified) }
    }

    /** Completes both signed-session grants and ordinary OAuth authorization-code callbacks. */
    suspend fun completeVerification(providerId: String, callback: MornyeAuthCallback) {
        backend.call { manager ->
            manager.environment().use { environment ->
                if (callback.sessionGrant) {
                    val owner = environment.resolveCallbackState(callback.state)
                    require(owner == providerId) { "Verification session does not match this service" }
                    environment.setSessionGrant(owner, callback.credential)
                    val result = manager.invokeAction(owner, "completeGrant")
                    requireActionSucceeded(result)
                } else {
                    val owner = environment.consumeCallbackState(callback.state)
                    require(owner == providerId) { "Verification session does not match this service" }
                    environment.setAuthCode(owner, callback.credential)
                    val action = if (owner == "spotify-web") "completeSpotifyLogin" else "completeGrant"
                    requireActionSucceeded(manager.invokeAction(owner, action))
                }
            }
        }
        markVerified(providerId)
    }

    suspend fun resetAccount(providerId: String) = mutation {
        backend.resetBundledProvider(providerId)
        val verified = _state.value.verifiedProviderIds - providerId
        accountPreferences.edit().putStringSet(KEY_VERIFIED, verified).apply()
        _state.update { it.copy(verifiedProviderIds = verified) }
    }

    private suspend fun mutation(block: suspend () -> Unit) {
        _state.update { it.copy(updating = true, friendlyError = null) }
        try {
            block()
            refresh()
        } catch (error: Exception) {
            Timber.w(error, "Music service preference update failed")
            _state.update {
                it.copy(friendlyError = "That change couldn't be saved. Please try again.")
            }
        } finally {
            _state.update { it.copy(updating = false) }
        }
    }

    private fun readDownloadPriority(): List<String> {
        val saved = preferences.getString(KEY_DOWNLOAD_PRIORITY, null)
            ?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        return (saved + DEFAULT_PRIORITY).distinct()
    }

    private fun readQualities(): Map<String, HostQuality> = buildMap {
        BUNDLED_PROVIDER_IDS.forEach { id ->
            val saved = preferences.getString("$KEY_QUALITY$id", null)
            val quality = saved?.let { runCatching { HostQuality.valueOf(it) }.getOrNull() }
                ?: HostQuality.HIGH
            put(id, quality)
        }
    }

    private fun requireActionSucceeded(raw: String) {
        val result = runCatching {
            MornyeProviderJson.json.parseToJsonElement(raw).jsonObject
        }.getOrNull() ?: error("Verification could not be completed")
        val succeeded = result["success"]?.jsonPrimitive?.booleanOrNull == true ||
            result["ok"]?.jsonPrimitive?.booleanOrNull == true
        require(succeeded) { "Verification could not be completed" }
    }

    private fun extractState(url: String, depth: Int = 0): String? {
        if (url.isBlank() || depth > 3) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val fragmentQuery = uri.rawFragment?.let { it.substringAfter('?', it) }
        val query = queryParameters(uri.rawQuery) + queryParameters(fragmentQuery)
        query["state"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        for (key in NESTED_CALLBACK_KEYS) {
            query[key]?.let { nested -> extractState(nested, depth + 1)?.let { return it } }
        }
        return null
    }

    private fun queryParameters(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&').mapNotNull { part ->
            val split = part.indexOf('=')
            if (split <= 0) return@mapNotNull null
            val key = part.substring(0, split).decodePercent()
            val value = part.substring(split + 1).decodePercent()
            if (key.isBlank()) null else key to value
        }.toMap()
    }

    private fun String.decodePercent(): String = runCatching {
        URLDecoder.decode(replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(this)

    companion object {
        private const val KEY_VERIFIED = "verified"
        private const val KEY_QUALITY = "quality_"
        private const val KEY_DOWNLOAD_PRIORITY = "download_priority"
        private val NESTED_CALLBACK_KEYS = listOf("cb", "callback", "callback_url", "redirect_uri")
        private val ALLOWED_SETTINGS = setOf(
            "storefront", "homeCountry", "countryCode", "lang", "preferExplicit",
        )
        private val BUNDLED_PROVIDER_IDS = listOf(
            "apple-music", "tidal-web", "qobuz-web", "amazon", "deezer",
            "ytmusic-spotiflac", "soundcloud", "jiosaavn", "beatport", "spotify-web",
            "bugs-music", "melon-music", "genie-music",
        )
        private val PROVIDER_ORDER = BUNDLED_PROVIDER_IDS
        private val DEFAULT_PRIORITY = listOf(
            "apple-music", "tidal-web", "qobuz-web", "amazon", "deezer", "beatport",
            "ytmusic-spotiflac", "jiosaavn", "soundcloud",
        )
    }
}
