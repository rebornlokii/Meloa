package com.meloa.music.presentation.components

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.meloa.music.R
import com.meloa.music.data.model.Song
import com.meloa.music.presentation.share.ShareCard
import com.meloa.music.presentation.share.ShareCardAspect
import com.meloa.music.presentation.share.ShareCardArtwork
import com.meloa.music.presentation.share.ShareCardContent
import com.meloa.music.presentation.share.ShareCardExporter
import com.meloa.music.presentation.share.ShareCardFrame
import com.meloa.music.presentation.share.ShareCardOptions
import com.meloa.music.presentation.share.ShareCardTheme
import com.meloa.music.presentation.share.ShareCardTone
import com.meloa.music.presentation.share.loadShareCardArtwork
import com.meloa.music.presentation.share.shareCardColors
import com.meloa.music.presentation.share.toShareCardSubject
import com.meloa.music.ui.theme.RoundedSans
import dev.shreyaspatil.capturable.capturable
import dev.shreyaspatil.capturable.controller.CaptureController
import dev.shreyaspatil.capturable.controller.rememberCaptureController
import java.io.File
import java.text.Normalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

private enum class SongShareCardFormat {
    SQUARE,
    STORY
}

private fun SongShareCardFormat.toShareCardAspect(): ShareCardAspect = when (this) {
    SongShareCardFormat.SQUARE -> ShareCardAspect.SQUARE
    SongShareCardFormat.STORY -> ShareCardAspect.STORY
}

/**
 * Card styles available in the Meloa share sheet. The first entry is Meloa's own gradient card;
 * the rest reuse the upstream share-card themes.
 */
private enum class SongShareCardStyle(
    val theme: ShareCardTheme?,
    @StringRes val labelRes: Int,
) {
    MELOA(null, R.string.share_card_style_classic),
    ARTWORK(ShareCardTheme.ARTWORK, R.string.share_card_theme_artwork),
    QUOTE(ShareCardTheme.MINIMAL, R.string.share_card_theme_minimal),
    POSTER(ShareCardTheme.POSTER, R.string.share_card_theme_poster),
    POLAROID(ShareCardTheme.POLAROID, R.string.share_card_theme_polaroid),
    BLOCK(ShareCardTheme.BLOCK, R.string.share_card_theme_block),
    RECEIPT(ShareCardTheme.RECEIPT, R.string.share_card_theme_receipt),
}

/** A precomposed square/story pair with a springy crossfade so switching formats feels like a morph. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SongShareCardBottomSheet(
    song: Song,
    onDismiss: () -> Unit,
    dimBackground: Boolean = true,
    isCurrentSong: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appName = stringResource(R.string.app_name)
    val shareChooserTitle = stringResource(R.string.share_card_chooser_title)
    val shareText = stringResource(
        R.string.share_card_share_text,
        song.title,
        song.displayArtist,
        appName
    )
    val savedMessage = stringResource(R.string.share_card_saved)
    val saveFailedMessage = stringResource(R.string.share_card_save_failed)
    val shareFailedMessage = stringResource(R.string.share_card_share_failed)
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val squareCaptureController = rememberCaptureController()
    val storyCaptureController = rememberCaptureController()
    val squareUpstreamLayer = rememberGraphicsLayer()
    val storyUpstreamLayer = rememberGraphicsLayer()
    var selectedFormat by rememberSaveable(song.id) { mutableStateOf(SongShareCardFormat.SQUARE) }
    var selectedStyle by rememberSaveable(song.id) { mutableStateOf(SongShareCardStyle.MELOA) }
    var selectedTone by rememberSaveable(song.id) { mutableStateOf(ShareCardTone.DARK) }
    var showCover by rememberSaveable(song.id) { mutableStateOf(true) }
    var isWorking by remember { mutableStateOf(false) }
    var isMorphing by remember { mutableStateOf(false) }

    val upstreamTheme = selectedStyle.theme
    val artwork by produceState<ShareCardArtwork?>(
        null,
        upstreamTheme != null,
        song.id,
        song.albumArtUriString,
    ) {
        value = if (upstreamTheme == null) {
            null
        } else {
            loadShareCardArtwork(
                context = context,
                artworkUri = song.albumArtUriString,
                fallbackKey = song.title + song.displayArtist,
            )
        }
    }
    val canExport = !isWorking && !isMorphing && (upstreamTheme == null || artwork != null)

    fun selectedController(): CaptureController = when (selectedFormat) {
        SongShareCardFormat.SQUARE -> squareCaptureController
        SongShareCardFormat.STORY -> storyCaptureController
    }

    fun selectFormat(format: SongShareCardFormat) {
        if (selectedFormat != format) {
            isMorphing = true
            selectedFormat = format
        }
    }

    suspend fun captureCardBitmap(): Bitmap = if (upstreamTheme == null) {
        val captured = checkNotNull(selectedController().captureAsync().await()) {
            "Card capture returned no bitmap"
        }
        captured.asAndroidBitmap()
    } else {
        val layer = when (selectedFormat) {
            SongShareCardFormat.SQUARE -> squareUpstreamLayer
            SongShareCardFormat.STORY -> storyUpstreamLayer
        }
        ShareCardExporter.capture(layer)
    }

    fun captureAndShare() {
        if (!canExport) return
        isWorking = true
        scope.launch {
            try {
                val bitmap = captureCardBitmap()
                shareSongCard(context, bitmap, song, selectedFormat, shareChooserTitle, shareText)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                Timber.e(exception, "Failed to share song card for %s", song.id)
                Toast.makeText(context, shareFailedMessage, Toast.LENGTH_LONG).show()
            } finally {
                isWorking = false
            }
        }
    }

    fun captureAndSave() {
        if (!canExport) return
        isWorking = true
        scope.launch {
            try {
                val bitmap = captureCardBitmap()
                saveSongCard(context, bitmap, song, selectedFormat)
                Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                Timber.e(exception, "Failed to save song card for %s", song.id)
                Toast.makeText(context, saveFailedMessage, Toast.LENGTH_LONG).show()
            } finally {
                isWorking = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        scrimColor = if (dimBackground) MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f) else Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.share_card_editor_title),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))

            SongShareCardPreview(
                song = song,
                selectedFormat = selectedFormat,
                selectedStyle = selectedStyle,
                selectedTone = selectedTone,
                showCover = showCover,
                isCurrentSong = isCurrentSong,
                artwork = artwork,
                squareCaptureController = squareCaptureController,
                storyCaptureController = storyCaptureController,
                squareUpstreamLayer = squareUpstreamLayer,
                storyUpstreamLayer = storyUpstreamLayer,
                onMorphingChanged = { isMorphing = it },
            )

            Spacer(Modifier.height(12.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                items(SongShareCardStyle.entries, key = { it.name }) { style ->
                    FilterChip(
                        selected = selectedStyle == style,
                        onClick = { if (!isWorking) selectedStyle = style },
                        label = {
                            Text(
                                text = stringResource(style.labelRes),
                                fontFamily = RoundedSans,
                                fontWeight = if (selectedStyle == style) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        enabled = !isWorking,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            ButtonGroup(
                overflowIndicator = { menuState -> ButtonGroupDefaults.OverflowIndicator(menuState) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                listOf(
                    SongShareCardFormat.SQUARE to R.string.share_card_aspect_square,
                    SongShareCardFormat.STORY to R.string.share_card_aspect_story,
                ).forEachIndexed { index, (format, labelRes) ->
                    customItem(
                        buttonGroupContent = {
                            val selected = selectedFormat == format
                            val interactionSource = remember(format) { MutableInteractionSource() }
                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { checked -> if (checked) selectFormat(format) },
                                modifier = Modifier
                                    .weight(if (selected) 1.15f else 1f)
                                    .animateWidth(interactionSource)
                                    .height(52.dp),
                                shapes = if (index == 0) {
                                    ButtonGroupDefaults.connectedLeadingButtonShapes()
                                } else {
                                    ButtonGroupDefaults.connectedTrailingButtonShapes()
                                },
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                elevation = null,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                enabled = !isWorking && !isMorphing,
                                interactionSource = interactionSource,
                            ) {
                                Icon(
                                    imageVector = if (format == SongShareCardFormat.SQUARE) {
                                        Icons.Rounded.CropSquare
                                    } else {
                                        Icons.Rounded.Smartphone
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = RoundedSans,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        menuContent = { menuState ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(labelRes),
                                        fontFamily = RoundedSans,
                                    )
                                },
                                leadingIcon = {
                                    if (selectedFormat == format) {
                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                },
                                onClick = {
                                    selectFormat(format)
                                    menuState.dismiss()
                                },
                            )
                        },
                    )
                }
            }

            if (upstreamTheme != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val dark = selectedTone == ShareCardTone.DARK
                    FilterChip(
                        selected = dark,
                        onClick = {
                            selectedTone = if (dark) ShareCardTone.LIGHT else ShareCardTone.DARK
                        },
                        label = {
                            Text(
                                text = stringResource(
                                    if (dark) R.string.share_card_tone_dark else R.string.share_card_tone_light
                                ),
                                fontFamily = RoundedSans,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (dark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        enabled = !isWorking,
                    )
                    FilterChip(
                        selected = showCover,
                        onClick = { showCover = !showCover },
                        label = {
                            Text(
                                text = stringResource(R.string.share_card_option_cover),
                                fontFamily = RoundedSans,
                            )
                        },
                        enabled = !isWorking,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = ::captureAndShare,
                    enabled = canExport,
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            Icons.Rounded.IosShare,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.share_card_cd_share),
                            fontFamily = RoundedSans,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            lineHeight = 14.sp,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                FilledTonalButton(
                    onClick = ::captureAndSave,
                    enabled = canExport,
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.share_card_cd_save),
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        lineHeight = 14.sp,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SongShareCardPreview(
    song: Song,
    selectedFormat: SongShareCardFormat,
    selectedStyle: SongShareCardStyle,
    selectedTone: ShareCardTone,
    showCover: Boolean,
    isCurrentSong: Boolean,
    artwork: ShareCardArtwork?,
    squareCaptureController: CaptureController,
    storyCaptureController: CaptureController,
    squareUpstreamLayer: GraphicsLayer,
    storyUpstreamLayer: GraphicsLayer,
    onMorphingChanged: (Boolean) -> Unit,
) {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val maxCardHeight = (screenHeight * 0.36f).coerceIn(220.dp, 380.dp)
    val morphProgress = remember(song.id) { Animatable(0f) }
    val upstreamContent = remember(song.id, isCurrentSong) {
        ShareCardContent.NowPlaying(
            subject = song.toShareCardSubject(),
            isCurrentSong = isCurrentSong,
        )
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(maxCardHeight),
        contentAlignment = Alignment.Center,
    ) {
        val squareSide = minOf(maxWidth, maxCardHeight)
        val storyHeight = minOf(maxCardHeight, maxWidth * (16f / 9f))
        val storyWidth = storyHeight * (9f / 16f)
        val targetProgress = if (selectedFormat == SongShareCardFormat.STORY) 1f else 0f

        LaunchedEffect(selectedFormat, squareSide, storyWidth, storyHeight) {
            if (morphProgress.value != targetProgress) {
                onMorphingChanged(true)
                try {
                    morphProgress.animateTo(
                        targetValue = targetProgress,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
                    )
                } finally {
                    onMorphingChanged(false)
                }
            }
        }

        val progress = morphProgress.value
        val isClassic = selectedStyle.theme == null
        val previewWidth = if (isClassic) {
            lerp(squareSide, storyWidth, progress)
        } else if (selectedFormat == SongShareCardFormat.STORY) {
            storyWidth
        } else {
            squareSide
        }
        val previewHeight = if (isClassic) {
            lerp(squareSide, storyHeight, progress)
        } else if (selectedFormat == SongShareCardFormat.STORY) {
            storyHeight
        } else {
            squareSide
        }
        val cardShape = RoundedCornerShape(28.dp)

        // Both classic format trees stay composed and keep the same artwork warm in Coil's cache.
        // Their shared frame animates its aspect ratio while their layouts crossfade, so the
        // switch feels like one card morphing instead of two static thumbnails swapping.
        Box(
            modifier = Modifier
                .size(width = previewWidth, height = previewHeight)
                .clip(cardShape)
                .border(1.dp, Color.White.copy(alpha = 0.12f), cardShape),
        ) {
            if (isClassic) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = 1f - progress
                            scaleX = 1f - (progress * 0.06f)
                            scaleY = 1f - (progress * 0.06f)
                        }
                ) {
                    SongShareCard(
                        song = song,
                        format = SongShareCardFormat.SQUARE,
                        modifier = Modifier.fillMaxSize().capturable(squareCaptureController),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = progress
                            scaleX = 0.94f + (progress * 0.06f)
                            scaleY = 0.94f + (progress * 0.06f)
                        }
                ) {
                    SongShareCard(
                        song = song,
                        format = SongShareCardFormat.STORY,
                        modifier = Modifier.fillMaxSize().capturable(storyCaptureController),
                    )
                }
            } else {
                val loadedArtwork = artwork
                if (loadedArtwork == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                } else {
                    val aspect = selectedFormat.toShareCardAspect()
                    val colors = remember(loadedArtwork, selectedTone) {
                        shareCardColors(
                            schemes = loadedArtwork.schemes,
                            tone = selectedTone,
                            accentVariant = 0,
                        )
                    }
                    val options = ShareCardOptions(
                        theme = checkNotNull(selectedStyle.theme),
                        tone = selectedTone,
                        aspect = aspect,
                        accentVariant = 0,
                        showCover = showCover,
                        showTitleArtist = true,
                    )
                    val layer = if (aspect == ShareCardAspect.STORY) {
                        storyUpstreamLayer
                    } else {
                        squareUpstreamLayer
                    }
                    ShareCardFrame(
                        aspect = aspect,
                        layer = layer,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        ShareCard(
                            content = upstreamContent,
                            options = options,
                            artwork = loadedArtwork.image,
                            colors = colors,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SongShareCard(
    song: Song,
    format: SongShareCardFormat,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer)) {
        val isStory = format == SongShareCardFormat.STORY
        val cardWidth = maxWidth.value
        val edgePadding = (cardWidth * if (isStory) 0.095f else 0.07f).dp
        val titleSize = (cardWidth * if (isStory) 0.12f else 0.115f).coerceIn(24f, 54f).sp
        val titleLineHeight = (titleSize.value * 1.08f).sp
        val artistSize = (cardWidth * if (isStory) 0.05f else 0.045f).coerceIn(13f, 22f).sp
        val badgeTile = (cardWidth * 0.10f).coerceIn(30f, 48f).dp
        val badgeTextSize = (cardWidth * 0.052f).coerceIn(14f, 22f).sp
        val badgeGap = (cardWidth * 0.028f).coerceIn(7f, 12f).dp
        val foreground = Color.White

        if (!song.albumArtUriString.isNullOrBlank()) {
            SmartImage(
                model = song.albumArtUriString,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetSize = coil.size.Size(1200, 1200),
                crossfadeDurationMillis = 0,
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.tertiary,
                                MaterialTheme.colorScheme.secondary,
                            )
                        )
                    )
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Black.copy(alpha = 0.40f),
                            0.20f to Color.Black.copy(alpha = 0.08f),
                            0.50f to Color.Black.copy(alpha = 0.04f),
                            0.74f to Color.Black.copy(alpha = 0.52f),
                            1f to Color.Black.copy(alpha = 0.82f),
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(edgePadding),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Compose the launcher icon from its adaptive layers so the badge shows the
                // same artwork as the home screen (adaptive-icon XML can't load as a Painter).
                Box(
                    modifier = Modifier
                        .size(badgeTile)
                        .clip(RoundedCornerShape((badgeTile.value * 0.28f).dp)),
                ) {
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher_background),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                Spacer(Modifier.width(badgeGap))
                Text(
                    text = stringResource(R.string.app_name),
                    color = foreground,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = badgeTextSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy((cardWidth * 0.014f).dp),
            ) {
                Text(
                    text = song.title,
                    color = foreground,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = titleSize,
                    lineHeight = titleLineHeight,
                    maxLines = if (isStory) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = song.displayArtist,
                    color = foreground.copy(alpha = 0.82f),
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = artistSize,
                    maxLines = if (isStory) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private suspend fun shareSongCard(
    context: Context,
    capturedBitmap: Bitmap,
    song: Song,
    format: SongShareCardFormat,
    chooserTitle: String,
    shareText: String,
) {
    val uri = withContext(Dispatchers.IO) {
        val bitmap = exportableBitmap(capturedBitmap)
        val directory = File(context.cacheDir, "song-cards").apply { mkdirs() }
        val file = File(
            directory,
            shareFileName(song, format).removeSuffix(".png") + "_${System.currentTimeMillis()}.png"
        )
        file.outputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoding failed" }
        }
        FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
    }

    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, shareText)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}

private suspend fun saveSongCard(
    context: Context,
    capturedBitmap: Bitmap,
    song: Song,
    format: SongShareCardFormat,
): Unit = withContext(Dispatchers.IO) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, shareFileName(song, format))
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(
            MediaStore.Images.Media.RELATIVE_PATH,
            "${Environment.DIRECTORY_PICTURES}/${context.getString(R.string.app_name)}"
        )
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val collection: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val uri = checkNotNull(context.contentResolver.insert(collection, values)) { "Could not create image" }
    try {
        val bitmap = exportableBitmap(capturedBitmap)
        context.contentResolver.openOutputStream(uri)?.use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoding failed" }
        } ?: error("Could not open image output")
        val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        context.contentResolver.update(uri, published, null, null)
    } catch (exception: Exception) {
        context.contentResolver.delete(uri, null, null)
        throw exception
    }
}

private fun shareFileName(song: Song, format: SongShareCardFormat): String =
    "${safeFileName(song.title)}_${safeFileName(song.id).takeLast(12)}_${format.name.lowercase()}.png"

private fun exportableBitmap(bitmap: Bitmap): Bitmap =
    if (bitmap.config == Bitmap.Config.HARDWARE) {
        checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) { "Could not prepare the card bitmap" }
    } else {
        bitmap
    }

private fun safeFileName(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .replace(Regex("[^\\p{L}\\p{N}._-]+"), "_")
    .trim('_', '.')
    .take(70)
    .ifBlank { "song" }
