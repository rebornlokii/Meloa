package com.meloa.music.data.provider

import android.content.Context
import android.net.Uri
import com.meloa.music.data.database.OfflineTrackEntity
import com.meloa.music.data.offline.CloudOfflineRepository
import com.meloa.music.data.offline.OfflineDownloadStatus
import com.meloa.music.data.stream.CloudStreamSecurity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Resolves provider tracks for Media3 while keeping durable mornye:// URIs in the queue. */
@Singleton
class MornyeStreamResolver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backend: MornyeBackend,
    private val providers: MornyeProviderRepository,
    private val downloads: MornyeNativeDownloadManager,
) {
    private val resolving = Mutex()

    suspend fun resolve(sourceUri: String): Uri = resolving.withLock {
        val providerId = MornyeSongUri.providerId(sourceUri)
        val trackId = MornyeSongUri.trackId(sourceUri)
        if (providerId.isBlank() || trackId.isBlank()) throw IOException("Invalid provider track")

        if (providerId == "jiosaavn") {
            resolveDirectStream(providerId, trackId)?.let { return@withLock it }
        }

        // Providers whose public contract resolves audio inside download() use the same verified
        // native pipeline for first playback. The completed file is then a reusable playback cache.
        playbackCache(sourceUri)?.let { return@withLock Uri.fromFile(it) }
        val now = System.currentTimeMillis()
        val entity = OfflineTrackEntity(
            downloadId = playbackDownloadId(sourceUri),
            attemptId = PLAYBACK_ATTEMPT,
            songId = "",
            sourceUri = sourceUri,
            provider = providerId,
            title = "",
            mimeType = null,
            localPath = null,
            state = OfflineDownloadStatus.DOWNLOADING.storageValue,
            createdAt = now,
            updatedAt = now,
        )
        val file = downloads.download(entity) { _, _ -> }
        trimPlaybackCache()
        Uri.fromFile(file)
    }

    private suspend fun resolveDirectStream(providerId: String, trackId: String): Uri? =
        withContext(Dispatchers.IO) {
            val provider = providers.state.value.provider(providerId) ?: return@withContext null
            val quality = provider.qualityOption(providers.state.value.quality(providerId)) ?: "best"
            val raw = backend.call { manager ->
                manager.call(
                    providerId,
                    "getDownloadUrl",
                    "[${MornyeProviderJson.primitive(trackId)},${MornyeProviderJson.primitive(quality)},{}]",
                    null,
                    30_000uL,
                )
            }
            val result = MornyeProviderJson.json.parseToJsonElement(raw).jsonObject
            val url = result["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val safe = CloudStreamSecurity.isSafeRemoteStreamUrl(
                url,
                allowedHostSuffixes = setOf("saavncdn.com", "jiosaavn.com"),
            )
            if (safe) Uri.parse(url) else null
        }

    private fun playbackCache(sourceUri: String): File? {
        val prefix = "${playbackDownloadId(sourceUri)}.$PLAYBACK_ATTEMPT."
        return CloudOfflineRepository.downloadDirectory(context).listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.name.startsWith(prefix) }
            ?.maxByOrNull { it.lastModified() }
            ?.also { it.setLastModified(System.currentTimeMillis()) }
    }

    private fun trimPlaybackCache() {
        val files = CloudOfflineRepository.downloadDirectory(context).listFiles()
            ?.filter { it.name.contains(".$PLAYBACK_ATTEMPT.") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        var retained = 0L
        files.forEach { file ->
            retained += file.length()
            if (retained > MAX_PLAYBACK_CACHE_BYTES) file.delete()
        }
    }

    private fun playbackDownloadId(sourceUri: String) =
        CloudOfflineRepository.downloadId("playback:$sourceUri")

    companion object {
        private const val PLAYBACK_ATTEMPT = "playback"
        private const val MAX_PLAYBACK_CACHE_BYTES = 2L * 1024L * 1024L * 1024L
    }
}
