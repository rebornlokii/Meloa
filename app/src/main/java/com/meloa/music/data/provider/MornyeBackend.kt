package com.meloa.music.data.provider

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mornye.backend.ExtensionManager
import com.mornye.backend.ExtensionRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Single process owner for the blocking UniFFI manager.
 *
 * Every native operation is serialized on Dispatchers.IO. Source packages and encrypted provider
 * data live in separate, absolute directories, as required by the native manager.
 */
@Singleton
class MornyeBackend @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val operation = Mutex()
    private var manager: ExtensionManager? = null

    private val sourceDirectory by lazy {
        File(context.noBackupFilesDir, "mornye/sources").absoluteFile
    }
    private val dataDirectory by lazy {
        File(context.noBackupFilesDir, "mornye/data").absoluteFile
    }
    private val bundleDirectory by lazy {
        File(context.cacheDir, "mornye/bundles").absoluteFile
    }
    private val registryDirectory by lazy {
        File(context.cacheDir, "mornye/registry").absoluteFile
    }
    val downloadDirectory: File by lazy {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        File(root, "Mornye").absoluteFile
    }

    suspend fun <T> call(block: (ExtensionManager) -> T): T = operation.withLock {
        withContext(Dispatchers.IO) {
            block(ensureManager())
        }
    }

    /** Cancellation is deliberately outside the operation mutex so active downloads can stop. */
    suspend fun cancelDownload(itemId: String) = withContext(Dispatchers.IO) {
        manager?.environment()?.use { environment ->
            environment.downloadState().use { it.cancelDownload(itemId) }
        }
        Unit
    }

    private fun ensureManager(): ExtensionManager {
        manager?.let { return it }
        sourceDirectory.mkdirs()
        dataDirectory.mkdirs()
        downloadDirectory.mkdirs()
        val created = ExtensionManager.withLyricsSettings(
            sourceDirectory.absolutePath,
            dataDirectory.absolutePath,
            masterKey(),
            HOST_RUNTIME_VERSION,
            30_000uL,
            "[]",
            "{}",
        )
        created.environment().use { environment ->
            environment.setAllowedDownloadDirectories(
                listOf(
                    downloadDirectory.absolutePath,
                    File(context.filesDir, "cloud_downloads").absolutePath,
                ),
            )
            environment.setAllowPrivateNetwork(false)
            environment.setNetworkCompatibilityOptions(false, false)
            environment.setRuntimeState("{\"d\":\"${runtimeHint()}\",\"s\":{}}")
        }
        created.setFallbackProviders(DEFAULT_DOWNLOAD_ORDER)
        created.setProviderPriority("download", DEFAULT_DOWNLOAD_ORDER)
        created.loadAll()
        seedBundledPackages(created)
        manager = created
        return created
    }

    private fun seedBundledPackages(manager: ExtensionManager) {
        val installed = MornyeProviderJson.allProviders(manager.installed())
            .associateBy { it.id }
        for (bundle in bundledPackages()) {
            val current = installed[bundle.id]
            if (current != null && !isNewerProviderVersion(bundle.version, current.version)) {
                continue
            }
            val packageFile = copyVerifiedBundle(bundle)
            runCatching {
                if (current == null) manager.install(packageFile.absolutePath)
                else manager.upgrade(packageFile.absolutePath)
            }.onFailure { error ->
                // One incompatible service must not prevent the other bundled services loading.
                Timber.w(error, "Unable to seed bundled provider %s", bundle.id)
            }
        }
    }

    private fun bundledPackages(): List<BundledPackage> {
        val registry = context.assets.open("extensions/registry.json").bufferedReader().use {
            MornyeProviderJson.registry(it.readText())
        }.associateBy { it.id }
        return BUNDLED_ASSETS.mapNotNull { (id, assetName) ->
            val entry = registry[id]
            if (id == "utilities") {
                BundledPackage(id, assetName, "1.1.8", UTILITIES_SHA256)
            } else if (entry != null) {
                BundledPackage(id, assetName, entry.version, entry.sha256)
            } else {
                null
            }
        }
    }

    private fun copyVerifiedBundle(bundle: BundledPackage): File {
        bundleDirectory.mkdirs()
        val output = File(bundleDirectory, bundle.assetName)
        val digest = MessageDigest.getInstance("SHA-256")
        context.assets.open("extensions/packages/${bundle.assetName}").use { input ->
            output.outputStream().buffered().use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    stream.write(buffer, 0, read)
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        check(actual.equals(bundle.sha256, ignoreCase = true)) {
            "Bundled music service failed integrity verification"
        }
        return output
    }

    /** Clears one provider's private account data and restores its verified bundled package. */
    suspend fun resetBundledProvider(extensionId: String): Unit = call { manager ->
        val bundle = bundledPackages().firstOrNull { it.id == extensionId }
            ?: error("Unknown bundled music service")
        manager.remove(extensionId)
        manager.install(copyVerifiedBundle(bundle).absolutePath)
        Unit
    }

    /** Refreshes verified registry packages and upgrades only to newer versions. */
    suspend fun refreshRegistry(extraRegistries: List<String> = emptyList()): Int = call { manager ->
        val installed = MornyeProviderJson.allProviders(manager.installed()).associateBy { it.id }
        registryDirectory.mkdirs()
        ExtensionRepository(manager, registryDirectory.absolutePath).use { repository ->
            val registries = (listOf(DEFAULT_REGISTRY) + extraRegistries).distinct()
            repository.setRegistryUrls(registries)
            val entries = MornyeProviderJson.registry(repository.catalog(true))
            var upgraded = 0
            for (entry in entries) {
                val current = installed[entry.id] ?: continue
                if (!isNewerProviderVersion(entry.version, current.version)) continue
                runCatching {
                    val packagePath = repository.download(
                        entry.id,
                        bundleDirectory.absolutePath,
                        entry.registryUrl.ifBlank { DEFAULT_REGISTRY },
                    )
                    manager.upgrade(packagePath)
                    upgraded += 1
                }.onFailure { Timber.w(it, "Silent provider update skipped for %s", entry.id) }
            }
            upgraded
        }
    }

    private fun masterKey(): String {
        val preferences = securePreferences()
        val existing = preferences.getString(KEY_MASTER, null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP).also {
            preferences.edit().putString(KEY_MASTER, it).apply()
        }
    }

    private fun runtimeHint(): String {
        val preferences = securePreferences()
        val existing = preferences.getString(KEY_RUNTIME_HINT, null)
        if (existing?.length == 32) return existing
        val value = ByteArray(16).also(SecureRandom()::nextBytes)
            .joinToString("") { "%02x".format(it) }
        preferences.edit().putString(KEY_RUNTIME_HINT, value).apply()
        return value
    }

    private fun securePreferences() = EncryptedSharedPreferences.create(
        context,
        "mornye_native_keys",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private data class BundledPackage(
        val id: String,
        val assetName: String,
        val version: String,
        val sha256: String,
    )

    companion object {
        const val HOST_RUNTIME_VERSION = "5.5.5"
        private const val KEY_MASTER = "master_key"
        private const val KEY_RUNTIME_HINT = "runtime_hint"
        private const val DEFAULT_REGISTRY =
            "https://raw.githubusercontent.com/mornyeapp/Mornye-Extension/main/registry.json"
        private const val UTILITIES_SHA256 =
            "6b6cb717386d4e326f9108bc565418e614fa343477c3d77f58c831b4b9eb8ff9"

        private val BUNDLED_ASSETS = linkedMapOf(
            "spotify-web" to "spotify-web.sflx",
            "amazon" to "amzn.sflx",
            "apple-music" to "apple-music.sflx",
            "soundcloud" to "soundcloud.sflx",
            "ytmusic-spotiflac" to "ytmusic-spotiflac.sflx",
            "deezer" to "deezer.sflx",
            "qobuz-web" to "qobuz-web.sflx",
            "tidal-web" to "tidal-web.sflx",
            "bugs-music" to "bugs-music.sflx",
            "melon-music" to "melon-music.sflx",
            "genie-music" to "genie-music.sflx",
            "jiosaavn" to "jiosaavn.sflx",
            "beatport" to "beatport.sflx",
            "jellyfin" to "jellyfin.sflx",
            "utilities" to "utilities.sflx",
        )

        private val DEFAULT_DOWNLOAD_ORDER = listOf(
            "apple-music",
            "tidal-web",
            "qobuz-web",
            "amazon",
            "deezer",
            "beatport",
            "ytmusic-spotiflac",
            "jiosaavn",
            "soundcloud",
            "jellyfin",
        )
    }
}
