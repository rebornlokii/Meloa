package com.meloa.music

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.meloa.music.data.diagnostics.AdvancedPerformanceDiagnosticsController
import com.meloa.music.data.media.SongMetadataEditor
import com.meloa.music.data.preferences.UserPreferencesRepository
import com.meloa.music.data.playlist.M3uSyncCoordinator
import com.meloa.music.data.repository.ArtistImageRepository
import com.meloa.music.presentation.viewmodel.LibraryStateHolder
import com.meloa.music.presentation.viewmodel.ThemeStateHolder
import com.meloa.music.utils.AlbumArtCacheManager
import com.meloa.music.utils.FolderArtworkSettingsCoordinator
import com.meloa.music.utils.AppLocaleManager
import com.meloa.music.utils.CrashHandler
import com.meloa.music.utils.MediaMetadataRetrieverPool
import com.meloa.music.utils.PhoneOrientationPolicy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class MeloaMusicApplication : Application(), ImageLoaderFactory, Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var imageLoader: dagger.Lazy<ImageLoader>

    @Inject
    lateinit var navidromeCoilFetcherFactory: dagger.Lazy<com.meloa.music.data.image.NavidromeCoilFetcher.Factory>

    @Inject
    lateinit var jellyfinCoilFetcherFactory: dagger.Lazy<com.meloa.music.data.image.JellyfinCoilFetcher.Factory>

    @Inject
    lateinit var localArtworkCoilFetcherFactory: dagger.Lazy<com.meloa.music.data.image.LocalArtworkCoilFetcher.Factory>

    @Inject
    lateinit var themeStateHolder: dagger.Lazy<ThemeStateHolder>

    @Inject
    lateinit var artistImageRepository: dagger.Lazy<ArtistImageRepository>

    @Inject
    lateinit var libraryStateHolder: dagger.Lazy<LibraryStateHolder>

    @Inject
    lateinit var userPreferencesRepository: dagger.Lazy<UserPreferencesRepository>

    @Inject
    lateinit var folderArtworkSettingsCoordinator: dagger.Lazy<FolderArtworkSettingsCoordinator>

    @Inject
    lateinit var syncManager: dagger.Lazy<com.meloa.music.data.worker.SyncManager>

    @Inject
    lateinit var advancedPerformanceDiagnosticsController: dagger.Lazy<AdvancedPerformanceDiagnosticsController>

    @Inject
    lateinit var m3uSyncCoordinator: dagger.Lazy<M3uSyncCoordinator>

    @Inject
    lateinit var updateCheckScheduler: dagger.Lazy<com.meloa.music.data.update.UpdateCheckScheduler>

    @Inject
    lateinit var songMetadataEditor: dagger.Lazy<SongMetadataEditor>

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "meloa_music_channel"
    }

    private val appLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            libraryStateHolder.get().restoreAfterTrimIfNeeded()
            m3uSyncCoordinator.get().onAppForeground()
            advancedPerformanceDiagnosticsController.get().onAppForeground()
            // Gives songs cut off by an interrupted tag save (a failed write-back, or the app
            // being killed mid-write) their edited audio back, and lists the ones the app can no
            // longer write to so the player can ask the user for access.
            startupScope.launch { songMetadataEditor.get().resumeInterruptedWriteBacks() }
        }

        override fun onResume(owner: LifecycleOwner) {
            // Image access can change while system settings is open, without restarting us.
            startupScope.launch { folderArtworkSettingsCoordinator.get().reconcile() }
        }

        override fun onStop(owner: LifecycleOwner) {
            advancedPerformanceDiagnosticsController.get().onAppBackground()
        }
    }@Inject
lateinit var loudnessScanScheduler: dagger.Lazy<com.meloa.music.data.loudness.LoudnessScanScheduler>



    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(base))
    }

    override fun onCreate() {
        super.onCreate(); com.meloa.music.utils.OnDemandIpadicTokenizer.initialize(this)

        if (BuildConfig.BUILD_TYPE != "benchmark") {
            CrashHandler.install(this)
        }

        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        } else {
            Timber.plant(ReleaseTree())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Meloa Music playback",
                NotificationManager.IMPORTANCE_LOW
            )
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)

        registerActivityLifecycleCallbacks(PhoneOrientationPolicy)

        syncManager.get().start()

        m3uSyncCoordinator.get().start()

        updateCheckScheduler.get().start(); loudnessScanScheduler.get().start()

        advancedPerformanceDiagnosticsController.get().start(startupScope)

        startupScope.launch {
            val savedLimit = runCatching {
                userPreferencesRepository.get().albumArtCacheLimitMbFlow.first()
            }.getOrNull()
            if (savedLimit != null) {
                AlbumArtCacheManager.configuredCacheLimitMb = savedLimit.toLong()
            }
        }

        // Collected rather than read once: the preference can also change underneath us, most
        // notably when a backup restore writes it straight into DataStore. A stale mirror would
        // leave the toggle reporting one thing while artwork resolution did another.
        startupScope.launch {
            userPreferencesRepository.get().useFolderAlbumArtFlow.collect {
                folderArtworkSettingsCoordinator.get().reconcile()
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return imageLoader.get().newBuilder()
            .components {
                add(com.meloa.music.data.image.SharedCloudArtworkStringMapper(packageName))
                add(com.meloa.music.data.image.SharedCloudArtworkUriMapper(packageName))
                add(localArtworkCoilFetcherFactory.get())
                add(navidromeCoilFetcherFactory.get())
                add(jellyfinCoilFetcherFactory.get())
            }
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)

        imageLoader.get().memoryCache?.trimMemory(level)

        if (
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            themeStateHolder.get().trimMemory(level)
        }

        if (
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            artistImageRepository.get().clearCache()
            MediaMetadataRetrieverPool.clear()
        }

        libraryStateHolder.get().trimMemory(level)

        if (
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            imageLoader.get().memoryCache?.clear()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

}
