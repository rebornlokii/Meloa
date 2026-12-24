package com.meloa.music.data.provider

import android.content.Context
import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.ReturnCode
import com.meloa.music.data.database.OfflineTrackEntity
import com.meloa.music.data.offline.CloudOfflineRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import timber.log.Timber

@Singleton
class MornyeNativeDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backend: MornyeBackend,
    private val providers: MornyeProviderRepository,
    private val catalog: MornyeCatalogRepository,
) {
    suspend fun download(
        entity: OfflineTrackEntity,
        onProgress: (received: Long, total: Long?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val providerId = MornyeSongUri.providerId(entity.sourceUri)
        val trackId = MornyeSongUri.trackId(entity.sourceUri)
        val track = catalog.cachedTrack(entity.sourceUri) ?: catalog.track(providerId, trackId)
        val nativeDirectory = backend.downloadDirectory.apply { mkdirs() }
        val output = File(nativeDirectory, "${entity.downloadId}.${entity.attemptId}.download")

        val result = backend.call { manager ->
            val provider = MornyeProviderJson.providers(manager.installed())
                .firstOrNull { it.id == providerId }
                ?: throw IOException("This music service is unavailable")
            val quality = selectedQuality(provider)
            val request = buildJsonObject {
                put("isrc", track.isrc)
                put("service", providerId)
                put("download_provider", if (provider.hasDownloads) providerId else "")
                put("provider_track_id", track.id)
                put("spotify_id", track.spotifyId)
                put("track_name", track.name)
                put("artist_name", track.artists)
                put("album_name", track.albumName)
                put("album_artist", track.albumArtist)
                put("cover_url", track.coverUrl.ifBlank { track.images })
                put("cover_max_dimension", 1200)
                put("output_dir", nativeDirectory.absolutePath)
                put("output_path", output.absolutePath)
                put("quality", quality)
                put("embed_metadata", true)
                put("embed_replaygain", true)
                put("post_processing_enabled", true)
                put("track_number", track.trackNumber)
                put("disc_number", track.discNumber ?: 0)
                put("release_date", track.releaseDate)
                put("item_id", entity.downloadId)
                put("duration_ms", track.durationMs)
                put("source", "mornye")
                put("explicit", track.explicit)
                put("use_extensions", true)
                put("use_fallback", true)
            }.toString()

            val environment = manager.environment()
            val ffmpeg = environment.ffmpegCommands()
            val downloadState = environment.downloadState()
            val running = AtomicBoolean(true)
            val pump = Thread({
                runCatching {
                    while (running.get()) {
                        pumpFfmpeg(ffmpeg, ffmpeg.waitPending(0))
                        publishNativeProgress(downloadState.allProgress(), entity.downloadId, onProgress)
                        Thread.sleep(200)
                    }
                    pumpFfmpeg(ffmpeg, ffmpeg.waitPending(0))
                }.onFailure { Timber.w(it, "Native download support pump stopped") }
            }, "mornye-download-${entity.downloadId.take(8)}")
            pump.isDaemon = true
            pump.start()
            try {
                manager.downloadByStrategy(request)
            } finally {
                running.set(false)
                pump.join(2_000)
                downloadState.close()
                ffmpeg.close()
                environment.close()
            }
        }

        val root = MornyeProviderJson.json.parseToJsonElement(result).jsonObject
        if (root["success"]?.jsonPrimitive?.booleanOrNull != true) {
            val kind = root["error_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val message = if (kind == "verification_required") {
                "Sign in to the music service and try again."
            } else {
                "Download couldn't be completed. Check the account and try again."
            }
            throw IOException(message)
        }
        val source = root["file_path"]?.jsonPrimitive?.contentOrNull
            ?.let(::File)
            ?.takeIf { it.isFile && it.length() > 0L }
            ?: throw IOException("The music service returned an empty download")
        val finalized = finalizeAudio(source, root)
        val extension = finalOutputExtension(root, source, finalized != source && finalized.extension == "flac")
        val destination = CloudOfflineRepository.downloadDirectory(context)
            .resolve("${CloudOfflineRepository.attemptFileStem(entity.downloadId, entity.attemptId)}.$extension")
        destination.delete()
        if (!finalized.renameTo(destination)) {
            finalized.copyTo(destination, overwrite = true)
            finalized.delete()
        }
        if (source != finalized && source.exists()) source.delete()
        if (output.exists() && output != destination) output.delete()
        onProgress(destination.length(), destination.length())
        destination
    }

    suspend fun cancel(downloadId: String) = backend.cancelDownload(downloadId)

    private fun selectedQuality(provider: MornyeProvider): String {
        if (!provider.hasDownloads) return "best"
        val saved = providers.state.value.quality(provider.id)
        val effective = if (saved in provider.qualityChoices) saved else provider.qualityChoices.firstOrNull()
        return effective?.let(provider::qualityOption)
            ?: provider.qualityOptions.firstOrNull()?.id
            ?: "best"
    }

    private fun finalizeAudio(input: File, result: JsonObject): File {
        val decryption = result["decryption"] as? JsonObject
        val legacyKey = result["decryption_key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val strategy = decryption?.get("strategy")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (decryption != null && strategy.isNotBlank() && strategy.lowercase() !in MOV_KEY_STRATEGIES) {
            throw IOException("Downloaded audio couldn't be prepared for playback")
        }
        val key = when {
            decryption == null -> legacyKey
            strategy.isBlank() || strategy.lowercase() in MOV_KEY_STRATEGIES ->
                decryption["key"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null } ?: legacyKey
            else -> throw IOException("Downloaded audio couldn't be prepared for playback")
        }
        val convert = result["requires_container_conversion"]?.jsonPrimitive?.booleanOrNull == true
        if (key.isBlank() && !convert) return input

        val extension = finalOutputExtension(result, input, convert)
        val output = File(input.parentFile, "${input.nameWithoutExtension}.final.$extension")
        val arguments = buildList {
            add("-y")
            if (key.isNotBlank()) {
                val inputFormat = decryption?.get("input_format")?.jsonPrimitive?.contentOrNull
                    ?.trim()?.ifBlank { "mov" } ?: "mov"
                add("-f")
                add(inputFormat)
                add("-decryption_key")
                add(key)
            }
            add("-i")
            add(input.absolutePath)
            add("-map")
            add("0:a:0")
            if (convert) {
                add("-map_metadata")
                add("0")
                add("-c:a")
                add("flac")
            } else {
                add("-c")
                add("copy")
            }
            add(output.absolutePath)
        }.toTypedArray()
        val session = FFmpegKit.executeWithArguments(arguments)
        if (!ReturnCode.isSuccess(session.returnCode) || !output.isFile || output.length() <= 0L) {
            output.delete()
            throw IOException("Downloaded audio couldn't be prepared for playback")
        }
        return output
    }

    /** Mirrors the native result contract: actual extension, requested output, container, then path. */
    private fun finalOutputExtension(result: JsonObject, input: File, converted: Boolean): String {
        if (converted) return "flac"
        fun field(name: String) = result[name]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val container = field("actual_container").trimStart('.').lowercase()
            .takeIf { it in KNOWN_CONTAINERS }.orEmpty()
        val decryption = result["decryption"] as? JsonObject
        val candidates = listOf(
            field("actual_extension"),
            field("output_extension"),
            decryption?.get("output_extension")?.jsonPrimitive?.contentOrNull.orEmpty(),
            container,
            File(field("file_path")).extension,
            input.extension,
        )
        val extension = candidates
            .map { it.trim().trimStart('.').lowercase() }
            .firstOrNull { it.isNotBlank() && !it.contains('/') && !it.contains('\\') && it != "download" }
            ?.sanitizeExtension()
            .orEmpty()
            .ifBlank { container.ifBlank { "m4a" } }
        val normalized = if (extension == "flac" && container.isNotBlank()) container else extension
        return if (normalized == "mp4") "m4a" else normalized
    }

    private fun pumpFfmpeg(commands: com.mornye.backend.FfmpegCommands, raw: String) {
        val pending = runCatching {
            MornyeProviderJson.json.decodeFromString<List<NativeFfmpegCommand>>(raw)
        }.getOrDefault(emptyList())
        for (command in pending) {
            val session = FFmpegKit.executeWithArguments(command.arguments.toTypedArray())
            val success = ReturnCode.isSuccess(session.returnCode)
            commands.complete(
                command.commandId,
                success,
                session.output.orEmpty().take(16_384),
                if (success) "" else "Audio preparation failed",
            )
        }
    }

    private fun publishNativeProgress(
        raw: String,
        itemId: String,
        onProgress: (Long, Long?) -> Unit,
    ) {
        val item = runCatching {
            MornyeProviderJson.json.parseToJsonElement(raw).jsonObject["items"]
                ?.jsonObject?.get(itemId)?.jsonObject
        }.getOrNull() ?: return
        val received = item["bytes_received"]?.jsonPrimitive?.longOrNull ?: return
        val total = item["bytes_total"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L }
        onProgress(received, total)
    }

    private fun String.sanitizeExtension(): String = lowercase()
        .filter { it.isLetterOrDigit() }
        .take(8)
        .ifBlank { "m4a" }

    companion object {
        private val MOV_KEY_STRATEGIES = setOf(
            "ffmpeg.mov_key",
            "ffmpeg_mov_key",
            "mov_decryption_key",
            "mp4_decryption_key",
            "ffmpeg.mp4_decryption_key",
        )
        private val KNOWN_CONTAINERS = setOf(
            "flac", "m4a", "mp4", "mp3", "opus", "ogg", "aac", "wav", "aiff", "aif", "aifc",
        )
    }

    @Serializable
    private data class NativeFfmpegCommand(
        @SerialName("command_id") val commandId: String,
        val arguments: List<String> = emptyList(),
        @SerialName("output_path") val outputPath: String = "",
    )
}
