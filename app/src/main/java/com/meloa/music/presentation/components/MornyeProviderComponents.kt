package com.meloa.music.presentation.components

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.meloa.music.data.provider.HostQuality
import com.meloa.music.data.provider.MornyeProvider
import com.meloa.music.data.provider.MornyeProviderRepository
import com.meloa.music.data.provider.MornyeProviderUiState
import com.meloa.music.data.provider.MornyeProviderSetting
import com.meloa.music.presentation.provider.MornyeVerificationActivity
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

fun LazyListScope.mornyeProviderAccountItems(
    state: MornyeProviderUiState,
    locale: Locale,
    onManage: (MornyeProvider) -> Unit,
    onShowAll: () -> Unit,
) {
    val connected = state.providers.filter { it.id in state.verifiedProviderIds }
    val suggested = state.suggestedProviders(locale).filterNot { it.id in state.verifiedProviderIds }
    if (state.loading) {
        item(key = "mornye_loading") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
        }
    }
    if (connected.isNotEmpty()) {
        item(key = "mornye_connected_header") {
            Text(
                "Connected music services",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
        items(connected, key = { "connected_${it.id}" }) { provider ->
            MornyeProviderCard(provider, "Verified", onManage)
        }
    }
    if (suggested.isNotEmpty()) {
        item(key = "mornye_available_header") {
            Text(
                "More music services",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
        items(suggested.take(6), key = { "available_${it.id}" }) { provider ->
            MornyeProviderCard(
                provider = provider,
                status = if (provider.catalogOnly) "Catalog only" else "Streaming & downloads",
                onClick = onManage,
            )
        }
        item(key = "mornye_all_sources") {
            TextButton(onClick = onShowAll, modifier = Modifier.fillMaxWidth()) {
                Text("All music sources")
            }
        }
    }
    state.friendlyError?.let { message ->
        item(key = "mornye_error") {
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MornyeProviderCard(
    provider: MornyeProvider,
    status: String,
    onClick: (MornyeProvider) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable { onClick(provider) },
        shape = RoundedCornerShape(24.dp),
    ) {
        ListItem(
            headlineContent = { Text(provider.displayName, fontWeight = FontWeight.SemiBold) },
            supportingContent = { Text(status) },
            leadingContent = { MornyeProviderIcon(provider) },
        )
    }
}

@Composable
fun MornyeProviderIcon(provider: MornyeProvider, modifier: Modifier = Modifier.size(44.dp)) {
    AsyncImage(
        model = "file:///android_asset/${provider.iconAsset}",
        contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(12.dp)),
        contentScale = ContentScale.Crop,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MornyeProviderManagementSheet(
    provider: MornyeProvider,
    state: MornyeProviderUiState,
    repository: MornyeProviderRepository,
    onDismiss: () -> Unit,
    onBrowse: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember(provider.id) { mutableStateOf<Map<String, JsonElement>>(emptyMap()) }
    val choices = provider.qualityChoices
    val selectedQuality = state.quality(provider.id).takeIf { it in choices } ?: choices.firstOrNull()

    LaunchedEffect(provider.id) {
        settings = runCatching { repository.friendlySettings(provider.id) }.getOrDefault(emptyMap())
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MornyeProviderIcon(provider, Modifier.size(52.dp))
                    Spacer(Modifier.size(14.dp))
                    Column {
                        Text(provider.displayName, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            if (provider.catalogOnly) "Catalog only · another service supplies playback"
                            else "Search, streaming and downloads",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (provider.supportsHomeFeed && provider.enabled && onBrowse != null) {
                item {
                    OutlinedButton(
                        onClick = onBrowse,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Browse ${provider.displayName}")
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Use this music source", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (provider.catalogOnly) "Used for search and matching"
                            else "Included in search and downloads",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = provider.enabled,
                        onCheckedChange = { enabled -> scope.launch { repository.setEnabled(provider.id, enabled) } },
                    )
                }
            }
            if (choices.isNotEmpty()) {
                item {
                    Text("Audio quality", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { quality ->
                            FilterChip(
                                selected = quality == selectedQuality,
                                onClick = { repository.setQuality(provider.id, quality) },
                                label = { Text(quality.uiLabel) },
                            )
                        }
                    }
                }
            }
            provider.friendlySettings.forEach { setting ->
                item {
                    FriendlyProviderSetting(
                        setting = setting,
                        value = settings[setting.key],
                        onChange = { value ->
                            settings = settings + (setting.key to value)
                            scope.launch { repository.updateFriendlySetting(provider.id, setting.key, value) }
                        },
                    )
                }
            }
            if (provider.supportsVerification) {
                item {
                    HorizontalDivider()
                    if (provider.enabled) {
                        OutlinedButton(
                            onClick = {
                                context.startActivity(
                                    Intent(context, MornyeVerificationActivity::class.java).apply {
                                        putExtra(MornyeVerificationActivity.EXTRA_PROVIDER_ID, provider.id)
                                        putExtra(MornyeVerificationActivity.EXTRA_PROVIDER_NAME, provider.displayName)
                                    },
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (state.isVerified(provider.id)) "Verify account again" else "Verify account")
                        }
                    } else {
                        Text(
                            "Turn on this music source to verify your account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (state.isVerified(provider.id)) {
                item {
                    TextButton(
                        onClick = { scope.launch { repository.resetAccount(provider.id) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Sign out and clear saved session") }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun FriendlyProviderSetting(
    setting: MornyeProviderSetting,
    value: JsonElement?,
    onChange: (JsonElement) -> Unit,
) {
    if (setting.key == "preferExplicit") {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Prefer explicit versions")
                Text(
                    "Choose the original version when clean and explicit editions both exist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = value?.jsonPrimitive?.booleanOrNull
                    ?: setting.default?.jsonPrimitive?.booleanOrNull ?: true,
                onCheckedChange = { onChange(com.meloa.music.data.provider.MornyeProviderJson.primitive(it)) },
            )
        }
        return
    }

    val options = setting.options
    val current = value?.jsonPrimitive?.contentOrNull
        ?: setting.default?.jsonPrimitive?.contentOrNull.orEmpty()
    Text(if (setting.key == "lang") "Music languages" else "Country or region")
    if (options.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { option ->
                        FilterChip(
                            selected = option.equals(current, ignoreCase = true),
                            onClick = {
                                onChange(com.meloa.music.data.provider.MornyeProviderJson.primitive(option))
                            },
                            label = { Text(regionLabel(option)) },
                        )
                    }
                }
            }
        }
    } else {
        OutlinedTextField(
            value = current,
            onValueChange = {
                onChange(com.meloa.music.data.provider.MornyeProviderJson.primitive(it))
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (setting.key == "lang") "Languages" else "Region") },
            singleLine = true,
        )
    }
}

private fun regionLabel(value: String): String {
    val locale = Locale.forLanguageTag(value.replace("_", "-"))
    return locale.displayCountry.takeIf { it.isNotBlank() && it != value }
        ?: value.uppercase(Locale.getDefault())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllMusicSourcesSheet(
    providers: List<MornyeProvider>,
    onDismiss: () -> Unit,
    onSelect: (MornyeProvider) -> Unit,
    onEditPriority: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val filtered = providers.filter {
        query.isBlank() || it.displayName.contains(query, ignoreCase = true)
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            item {
                Text("All music sources", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Search services") },
                    singleLine = true,
                )
                TextButton(onClick = onEditPriority, modifier = Modifier.fillMaxWidth()) {
                    Text("Preferred download order")
                }
                Spacer(Modifier.height(8.dp))
            }
            listOf(
                "Streaming & downloads" to filtered.filter { it.hasDownloads },
                "Catalogues" to filtered.filter { it.catalogOnly },
            ).forEach { (title, entries) ->
                if (entries.isNotEmpty()) {
                    item {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    items(entries, key = { it.id }) { provider ->
                        ListItem(
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { onSelect(provider) },
                            headlineContent = { Text(provider.displayName) },
                            supportingContent = {
                                if (provider.catalogOnly) Text("Catalog only · playback uses another service")
                            },
                            leadingContent = { MornyeProviderIcon(provider) },
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MornyeDownloadPrioritySheet(
    state: MornyeProviderUiState,
    repository: MornyeProviderRepository,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ordered = state.downloadPriority.mapNotNull(state::provider)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            item {
                Text("Preferred download order", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Meloa tries these services from top to bottom when a catalogue track needs a playable source.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            items(ordered, key = { it.id }) { provider ->
                val index = ordered.indexOf(provider)
                ListItem(
                    headlineContent = { Text(provider.displayName) },
                    leadingContent = { MornyeProviderIcon(provider) },
                    trailingContent = {
                        Row {
                            IconButton(
                                enabled = index > 0,
                                onClick = {
                                    repository.moveDownloadPriority(provider.id, -1)
                                    scope.launch {
                                        repository.setDownloadPriority(
                                            repository.state.value.downloadPriority,
                                        )
                                    }
                                },
                            ) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up") }
                            IconButton(
                                enabled = index < ordered.lastIndex,
                                onClick = {
                                    repository.moveDownloadPriority(provider.id, 1)
                                    scope.launch {
                                        repository.setDownloadPriority(
                                            repository.state.value.downloadPriority,
                                        )
                                    }
                                },
                            ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down") }
                        }
                    },
                )
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }
}
