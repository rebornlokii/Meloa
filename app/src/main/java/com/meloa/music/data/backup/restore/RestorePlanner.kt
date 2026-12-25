package com.meloa.music.data.backup.restore

import android.content.Context
import android.net.Uri
import com.meloa.music.R
import com.meloa.music.data.backup.format.BackupReader
import com.meloa.music.data.backup.model.BackupSection
import com.meloa.music.data.backup.model.ModuleRestoreDetail
import com.meloa.music.data.backup.model.RestoreIssue
import com.meloa.music.data.backup.model.RestorePlan
import com.meloa.music.data.backup.module.BackupModuleHandler
import com.meloa.music.utils.userText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RestorePlanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupReader: BackupReader,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>
) {
    /**
     * Reads the backup manifest and builds a RestorePlan showing what modules
     * are available, their sizes, and what will be overwritten.
     */
    suspend fun buildRestorePlan(uri: Uri): Result<RestorePlan> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = backupReader.readManifest(uri).getOrThrow()

            val availableModules = manifest.modules.keys.mapNotNull { key ->
                BackupSection.fromKey(key)
            }.toSet()

            val moduleDetails = mutableMapOf<BackupSection, ModuleRestoreDetail>()
            availableModules.forEach { section ->
                val info = manifest.modules[section.key]
                moduleDetails[section] = ModuleRestoreDetail(
                    entryCount = info?.entryCount ?: 0,
                    sizeBytes = info?.sizeBytes ?: 0,
                    willOverwrite = true
                )
            }

            val warnings = mutableListOf<RestoreIssue>()
            if (manifest.schemaVersion < 3) {
                warnings.add(
                    RestoreIssue(
                        userText(R.string.backup_warning_legacy_schema, manifest.schemaVersion)
                    )
                )
            }

            RestorePlan(
                manifest = manifest,
                backupUri = uri.toString(),
                availableModules = availableModules,
                selectedModules = availableModules,
                moduleDetails = moduleDetails,
                warnings = warnings
            )
        }
    }
}
