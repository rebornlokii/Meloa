@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.meloa.music.presentation.screens

import com.meloa.music.presentation.navigation.navigateSafelyReplacing
import com.meloa.music.presentation.components.DetailHeroFloatingLayer
import com.meloa.music.presentation.components.DetailHeroPinnedActionsHeight
import com.meloa.music.presentation.components.HeroPlayState
import com.meloa.music.presentation.components.MediaDetailHero
import com.meloa.music.presentation.components.DetailHeroMenuAction
import com.meloa.music.presentation.components.ExpressiveDropdownMenu
import com.meloa.music.presentation.components.rememberDetailHeroDock
import com.meloa.music.presentation.components.rememberSongCollectionMenuActions
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.meloa.music.ui.theme.DarkColorScheme
import com.meloa.music.ui.theme.ArtistNameSans
import com.meloa.music.ui.theme.readableArtworkBackground
import com.meloa.music.ui.theme.LocalShowScrollbar
import com.meloa.music.ui.theme.MeloaMusicStatusBarStyle
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.meloa.music.data.model.Artist
import com.meloa.music.data.model.Song
import com.meloa.music.presentation.components.CollapsibleCommonTopBar
import com.meloa.music.presentation.components.ExpressiveScrollBar
import com.meloa.music.presentation.components.MiniPlayerHeight
import com.meloa.music.presentation.components.PlaylistBottomSheet
import com.meloa.music.presentation.components.SmartImage
import com.meloa.music.presentation.components.SongInfoBottomSheet
import com.meloa.music.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.window.core.layout.WindowSizeClass
import com.meloa.music.presentation.navigation.Screen
import com.meloa.music.presentation.viewmodel.ArtistDetailViewModel
import com.meloa.music.presentation.viewmodel.PlayerViewModel
import com.meloa.music.presentation.viewmodel.PlaylistViewModel
import com.meloa.music.utils.formatSongCount
import com.meloa.music.utils.shapes.RoundedStarShape
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import androidx.compose.ui.res.stringResource
import com.meloa.music.R
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.ImmutableList

private const val UseSharedCollapsibleTopBarProbe = true

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistDetailScreen(
    artistId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: ArtistDetailViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val stablePlayerState by playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val onBack: () -> Unit = { navController.popBackStack() }

    val lazyListState = rememberLazyListState()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPadding = MiniPlayerHeight + systemNavBarInset + 8.dp
    val useNavigationRail = currentWindowAdaptiveInfo().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var showArtistPlaylistSheet by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val artistColorSchemePair by viewModel.artistColorScheme.collectAsStateWithLifecycle()
    // The page is painted in the artwork's dominant colour and writes in white, so it always
    // presents its dark scheme: white text needs a dark surface, whichever theme the app is in.
    val artistDarkScheme = remember(artistColorSchemePair) {
        artistColorSchemePair?.dark ?: DarkColorScheme
    }
    val artistDominantColor = remember(artistColorSchemePair, artistDarkScheme) {
        readableArtworkBackground(
            accent = artistColorSchemePair?.seedColor?.takeIf { it.isSpecified }
                ?: artistDarkScheme.primary
        )
    }
    val artistColorScheme = remember(artistDarkScheme, artistDominantColor) {
        artistDarkScheme.copy(
            surface = artistDominantColor,
            background = artistDominantColor,
            onSurface = Color.White,
            onBackground = Color.White,
            // The page colour is chosen for white text, so secondary text uses white too.
            onSurfaceVariant = Color.White
        )
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { viewModel.setCustomImage(it) }
    }

    LaunchedEffect(Unit) {
        playerViewModel.collapsePlayerSheet()
    }

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    // Tall enough that the picture dissolves into the page well above the name instead of
    // ending on an edge right behind it, but never more than half of a short screen.
    val maxTopBarHeight = minOf(400.dp, configuration.screenHeightDp.dp * 0.55f)

    val minTopBarHeightPx = with(density) { minTopBarHeight.toPx() }
    val maxTopBarHeightPx = with(density) { maxTopBarHeight.toPx() }
    val headerImageRequestSize = remember(
        configuration.screenWidthDp,
        density.density,
        maxTopBarHeightPx
    ) {
        Size(
            width = with(density) { configuration.screenWidthDp.dp.roundToPx() },
            height = maxTopBarHeightPx.roundToInt()
        )
    }

    val topBarHeight = remember { Animatable(maxTopBarHeightPx) }

    // Hiding the system bars drops the status-bar inset to zero, which shrinks
    // minTopBarHeightPx. Pull the animated height back into range when the inset returns,
    // otherwise the collapsed bar stays too short.
    LaunchedEffect(minTopBarHeightPx, maxTopBarHeightPx) {
        val clamped = topBarHeight.value.coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
        if (clamped != topBarHeight.value) topBarHeight.snapTo(clamped)
    }
    val collapseFraction by remember(minTopBarHeightPx, maxTopBarHeightPx) {
        derivedStateOf {
            1f - ((topBarHeight.value - minTopBarHeightPx) / (maxTopBarHeightPx - minTopBarHeightPx)).coerceIn(0f, 1f)
        }
    }

    // Direction of the latest scroll delta. A gesture that ends while heading back to the top
    // (a fling landing there included) must leave the header fully expanded.
    var lastScrollTowardsTop by remember { mutableStateOf(true) }
    val nestedScrollConnection = remember(minTopBarHeightPx, maxTopBarHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                val isScrollingDown = delta < 0
                if (delta != 0f) lastScrollTowardsTop = !isScrollingDown

                if (!isScrollingDown && (lazyListState.firstVisibleItemIndex > 0 || lazyListState.firstVisibleItemScrollOffset > 0)) {
                    return Offset.Zero
                }

                val previousHeight = topBarHeight.value
                val newHeight = (previousHeight + delta).coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
                val consumed = newHeight - previousHeight

                if (consumed.roundToInt() != 0) {
                    coroutineScope.launch {
                        topBarHeight.snapTo(newHeight)
                    }
                }

                val canConsumeScroll = !(isScrollingDown && newHeight == minTopBarHeightPx)
                return if (canConsumeScroll) Offset(0f, consumed) else Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return super.onPostFling(consumed, available)
            }
        }
    }

    LaunchedEffect(lazyListState.isScrollInProgress) {
        if (!lazyListState.isScrollInProgress) {
            val canExpand = lazyListState.firstVisibleItemIndex == 0 && lazyListState.firstVisibleItemScrollOffset == 0
            val shouldExpand = lastScrollTowardsTop ||
                topBarHeight.value > (minTopBarHeightPx + maxTopBarHeightPx) / 2

            val targetValue = if (shouldExpand && canExpand) {
                maxTopBarHeightPx
            } else {
                minTopBarHeightPx
            }

            if (topBarHeight.value != targetValue) {
                coroutineScope.launch {
                    topBarHeight.animateTo(targetValue, spring(stiffness = Spring.StiffnessMedium))
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = artistColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes
    ) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Box(modifier = Modifier.nestedScroll(nestedScrollConnection)) {
            when {
                uiState.isLoading && uiState.artist == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator()
                    }
                }
                uiState.error != null && uiState.artist == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = uiState.error!!,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            FilledTonalButton(onClick = { viewModel.retry() }) {
                                Text(stringResource(R.string.library_retry))
                            }
                        }
                    }
                }
                uiState.artist != null -> {
                    val artist = uiState.artist!!
                    val songs = uiState.songs
                    val currentTopBarHeightDp = with(density) { topBarHeight.value.toDp() }

                    val albumSections = uiState.albumSections
                    val heroOverlapPx = with(density) { ArtistHeroHeaderOverlap.toPx() }
                    val listTopPadding = minTopBarHeight + 8.dp
                    val listTopPaddingPx = with(density) { listTopPadding.toPx() }
                    // The list rides down with the header, overlapping its artwork by the hero overlap.
                    val listOffsetPx: () -> Int = {
                        (topBarHeight.value - minTopBarHeightPx - heroOverlapPx * (1f - collapseFraction))
                            .roundToInt()
                            .coerceAtLeast(0)
                    }
                    // The page writes the name as a display word: white on the artwork's
                    // dominant colour, set in wide, heavy capitals like the reference.
                    val artistDisplayName = remember(artist.name) { artist.name.uppercase() }
                    val artistNameColor = Color.White
                    // The hero text sits inside the list's 16dp side padding and its own 8dp
                    // inset; the navigation rail takes another 80dp when the window is wide.
                    val artistNameMaxWidth = configuration.screenWidthDp.dp -
                        (if (useNavigationRail) 80.dp else 0.dp) - 48.dp
                    val artistNameStyle = rememberArtistNameDisplayStyle(
                        name = artistDisplayName,
                        maxWidth = artistNameMaxWidth
                    )
                    val heroDock = rememberDetailHeroDock(
                        heroTopPx = {
                            if (lazyListState.firstVisibleItemIndex == 0) {
                                listOffsetPx() + listTopPaddingPx - lazyListState.firstVisibleItemScrollOffset
                            } else {
                                null
                            }
                        },
                        // Docking starts once the header is collapsed and the list itself scrolls, so a
                        // list too short to scroll never leaves the title half-way.
                        dockStartHeroTopPx = listTopPaddingPx,
                        heroStartPadding = 16.dp,
                        collapsedBarBottom = minTopBarHeight,
                        hasBarSubtitle = true,
                        // The bar keeps the image menu on the right.
                        collapsedTitleEndPadding = 88.dp,
                        titleStyle = artistNameStyle
                    )
                    val artistMenuActions = rememberSongCollectionMenuActions(
                        onAddToPlaylist = { showArtistPlaylistSheet = true },
                        onPlayNext = { if (songs.isNotEmpty()) playerViewModel.addSelectedAsNext(songs) },
                        onAddToQueue = { if (songs.isNotEmpty()) playerViewModel.addSelectedToQueue(songs) }
                    )
                    val songIdsInScope = remember(songs) { songs.mapTo(HashSet()) { it.id } }
                    val currentSongId = stablePlayerState.currentSong?.id
                    val heroPlayState = when {
                        currentSongId == null || currentSongId !in songIdsInScope -> HeroPlayState.Idle
                        stablePlayerState.isPlaying -> HeroPlayState.Playing
                        else -> HeroPlayState.Paused
                    }
                    val onHeroShuffle: () -> Unit = {
                        if (songs.isNotEmpty()) {
                            playerViewModel.playSongsShuffled(songs, artist.name, startAtZero = true)
                        }
                    }
                    val onHeroPlay: () -> Unit = {
                        if (heroPlayState == HeroPlayState.Idle) {
                            songs.firstOrNull()?.let { first -> playerViewModel.showAndPlaySong(first, songs) }
                        } else {
                            playerViewModel.playPause()
                        }
                    }
                    val barScrimFadePx = with(density) { 24.dp.toPx() }
                    val barContainerAlpha by remember(barScrimFadePx) {
                        derivedStateOf {
                            if (lazyListState.firstVisibleItemIndex > 0) 1f
                            else (lazyListState.firstVisibleItemScrollOffset / barScrimFadePx).coerceIn(0f, 1f)
                        }
                    }
                    val albumCount = remember(albumSections) {
                        albumSections.count { it.songs.isNotEmpty() }
                    }
                    val albumCountLabel = if (albumCount == 1) {
                        stringResource(R.string.detail_hero_album_count_one)
                    } else {
                        stringResource(R.string.detail_hero_album_count_many, albumCount)
                    }
                    // One line under the name, as in the artist mock: "3 Albums • 3 Songs".
                    val songCountLabel = formatSongCount(songs.size)
                    val heroMetaLine = if (albumCount > 0) {
                        "$albumCountLabel • $songCountLabel"
                    } else {
                        null
                    }

                    val isScrollbarEnabled = LocalShowScrollbar.current
                    val showScrollBar by remember(isScrollbarEnabled) {
                        derivedStateOf {
                            isScrollbarEnabled &&
                            collapseFraction > 0.95f &&
                                (lazyListState.canScrollForward || lazyListState.canScrollBackward)
                        }
                    }
                    val scrollbarInset by animateDpAsState(
                        targetValue = if (showScrollBar) 8.dp else 0.dp,
                        label = "artistScrollbarInset"
                    )

                    // Artwork behind the list so the hero can ride up over its lower part.
                    if (UseSharedCollapsibleTopBarProbe) {
                        ArtistHeaderBackdrop(
                            artistName = artist.name,
                            effectiveImageUrl = uiState.effectiveImageUrl,
                            collapseFraction = collapseFraction,
                            headerHeight = currentTopBarHeightDp,
                            headerImageRequestSize = headerImageRequestSize
                        )
                    }

                    LazyColumn(
                        state = lazyListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .offset { IntOffset(0, listOffsetPx()) },
                        contentPadding = PaddingValues(
                            top = listTopPadding,
                            start = 16.dp,
                            // Fixed, so the hero never shifts; the scrollbar inset only pads
                            // the content rows that can sit beside it.
                            end = 16.dp,
                            bottom = listBottomPadding
                        )
                    ) {
                        item(key = "artist_hero", contentType = "artist_hero") {
                            MediaDetailHero(
                                title = artistDisplayName,
                                // Albums and songs, the compact summary above the list.
                                metaLine = heroMetaLine,
                                onShuffle = onHeroShuffle,
                                onPlay = onHeroPlay,
                                playState = heroPlayState,
                                menuActions = artistMenuActions,
                                enabled = songs.isNotEmpty(),
                                modifier = Modifier.padding(bottom = 8.dp),
                                dock = heroDock,
                                titleStyle = artistNameStyle,
                                titleColor = artistNameColor
                            )
                        }
                        if (songs.isNotEmpty()) {
                            item(key = "artist_songs_preview", contentType = "artist_songs_preview") {
                                ArtistSongsSection(
                                    songs = songs,
                                    onSongClick = { song ->
                                        playerViewModel.showAndPlaySong(song, songs)
                                    },
                                    onSongLongClick = { song ->
                                        playerViewModel.selectSongForInfo(song)
                                        showSongInfoBottomSheet = true
                                    },
                                    modifier = Modifier.padding(end = scrollbarInset)
                                )
                            }
                        }
                    }

                    if (showScrollBar) {
                        ExpressiveScrollBar(
                            listState = lazyListState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(
                                    top = minTopBarHeight + DetailHeroPinnedActionsHeight + 4.dp,
                                    bottom = listBottomPadding
                                )
                        )
                    }

                    if (UseSharedCollapsibleTopBarProbe) {
                        SharedArtistTopBarProbe(
                            artist = artist,
                            songsCount = songs.size,
                            collapseFraction = collapseFraction,
                            titleAlpha = heroDock.barTitleAlpha,
                            subtitleAlpha = heroDock.barSubtitleAlpha,
                            containerAlpha = maxOf(barContainerAlpha, heroDock.barContainerAlpha),
                            headerHeight = currentTopBarHeightDp,
                            titleColor = artistNameColor,
                            hasCustomImage = !artist.customImageUri.isNullOrBlank(),
                            onBackPressed = onBack,
                            onChangeImage = { imagePickerLauncher.launch("image/*") },
                            onClearCustomImage = { viewModel.clearCustomImage() }
                        )
                    } else {
                        CustomCollapsingTopBar(
                            artist = artist,
                            effectiveImageUrl = uiState.effectiveImageUrl,
                            hasCustomImage = !artist.customImageUri.isNullOrBlank(),
                            songsCount = songs.size,
                            collapseFraction = collapseFraction,
                            headerHeight = currentTopBarHeightDp,
                            headerImageRequestSize = headerImageRequestSize,
                            onBackPressed = onBack,
                            onPlayClick = {
                                if (songs.isNotEmpty()) {
                                    playerViewModel.playSongsShuffled(
                                        songs,
                                        artist.name,
                                        startAtZero = true
                                    )
                                }
                            },
                            onChangeImage = { imagePickerLauncher.launch("image/*") },
                            onClearCustomImage = { viewModel.clearCustomImage() }
                        )
                    }

                    DetailHeroFloatingLayer(
                        title = artistDisplayName,
                        dock = heroDock,
                        listState = lazyListState,
                        onShuffle = onHeroShuffle,
                        onPlay = onHeroPlay,
                        menuActions = artistMenuActions,
                        playState = heroPlayState,
                        enabled = songs.isNotEmpty(),
                        titleStyle = artistNameStyle,
                        titleColor = artistNameColor,
                        metaLine = heroMetaLine
                    )
                }
            }
        }
    }

    if (showArtistPlaylistSheet && uiState.songs.isNotEmpty()) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        val artistSongs = remember(uiState.songs) { uiState.songs.toImmutableList() }
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = artistSongs,
            onDismiss = { showArtistPlaylistSheet = false },
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
        )
    }

    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteIds) {
            currentSong?.let { favoriteIds.contains(it.id) } ?: false
        }

        if (currentSong != null) {
            val removeFromListTrigger = remember(uiState.songs) {
                {
                    viewModel.removeSongFromAlbumSection(currentSong.id)
                }
            }
            SongInfoBottomSheet(
                song = currentSong,
                isFavorite = isFavorite,
                onToggleFavorite = {
                    playerViewModel.toggleFavoriteSpecificSong(currentSong)
                },
                onDismiss = { showSongInfoBottomSheet = false },
                onPlaySong = {
                    playerViewModel.showAndPlaySong(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddToQueue = {
                    playerViewModel.addSongToQueue(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddToPlayList = {
                    showPlaylistBottomSheet = true
                },
                onDeleteFromDevice = playerViewModel::deleteFromDevice,
                onNavigateToAlbum = {
                    navController.navigateSafelyReplacing(
                        route = Screen.AlbumDetail.createRoute(currentSong.albumId),
                        patternToPop = Screen.AlbumDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtist = {
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(currentSong.artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtistById = { artistId ->
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToGenre = {
                    currentSong.genre?.let {
                        navController.navigateSafelyReplacing(
                            route = Screen.GenreDetail.createRoute(java.net.URLEncoder.encode(it, "UTF-8")),
                            patternToPop = Screen.GenreDetail.route
                        )
                    }
                    showSongInfoBottomSheet = false
                },
                onEditSong = { newTitle, newArtist, newAlbum, newAlbumArtist, newComposer, newGenre, newLyrics, newTrackNumber, newDiscNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate, customMetadataChanges ->
                    playerViewModel.editSongMetadata(
                        currentSong,
                        newTitle,
                        newArtist,
                        newAlbum,
                        newAlbumArtist,
                        newComposer,
                        newGenre,
                        newLyrics,
                        newTrackNumber,
                        newDiscNumber,
                        replayGainTrackGainDb,
                        replayGainAlbumGainDb,
                        coverArtUpdate,
                        customMetadataChanges
                    )
                },
                removeFromListTrigger = removeFromListTrigger
            )
            if (showPlaylistBottomSheet) {
                val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

                PlaylistBottomSheet(
                    playlistUiState = playlistUiState,
                    songs = persistentListOf(currentSong),
                    onDismiss = { showPlaylistBottomSheet = false },
                    bottomBarHeight = bottomBarHeightDp,
                    playerViewModel = playerViewModel,
                )
            }
        }
    }
    }
}

private val ArtistSongPreviewCardWidth = 148.dp
private val ArtistSongPreviewCardHeight = 170.dp
private val ArtistSongPreviewArtTargetSize = Size(480, 480)
private val ArtistSongPreviewShape = RoundedCornerShape(18.dp)

/**
 * The artist's songs as large cover cards, the preview block from the artist reference.
 * Every song is shown; the row scrolls horizontally.
 */
@Composable
private fun ArtistSongsSection(
    songs: List<Song>,
    onSongClick: (Song) -> Unit,
    onSongLongClick: (Song) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.library_tab_songs),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items = songs, key = { it.id }) { song ->
                ArtistSongPreviewCard(
                    song = song,
                    onClick = { onSongClick(song) },
                    onLongClick = { onSongLongClick(song) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistSongPreviewCard(
    song: Song,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .width(ArtistSongPreviewCardWidth)
            .height(ArtistSongPreviewCardHeight)
            .clip(ArtistSongPreviewShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = ArtistSongPreviewShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            SmartImage(
                model = song.albumArtUriString,
                contentDescription = stringResource(R.string.cd_album_art_for_title, song.title),
                targetSize = ArtistSongPreviewArtTargetSize,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.42f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.82f)
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.album.ifBlank { song.displayArtist },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Radius of the out-of-focus copy that takes over as the sharp artist picture fades out. */
private val ArtistHeaderBlurRadius = 32.dp

/**
 * The artist picture dissolves into the page over the lower part of the header instead of
 * ending on an edge. Each array holds stops (0 at the top of the header, 1 at its bottom)
 * paired with the alpha of one layer, so the layers hand over to each other: sharp picture,
 * out-of-focus picture, page colour.
 * 
 * The blur now starts later — at about mid‑header (~50%) — so the out‑of‑focus layer
 * only becomes visible after the sharp picture has faded, keeping the transition clean
 * and giving the name room to sit just below where the blur ends.
 */
/** Radius of the out-of-focus copy that takes over as the sharp artist picture fades out. */
private val ArtistHeaderBlurRadius = 32.dp

/**
 * The artist picture dissolves into the page over the lower part of the header instead of
 * ending on an edge. Each array holds stops (0 at the top of the header, 1 at its bottom)
 * paired with the alpha of one layer, so the layers hand over to each other: sharp picture,
 * out-of-focus picture, page colour.
 * 
 * Designed so the upper artwork remains clearly visible, the blur enters subtly near the
 * middle, and the purple background builds gradually towards the bottom — creating one
 * continuous composition rather than a blurred image sitting behind a separate section.
 */
private val ArtistHeaderSharpStops = arrayOf(0f to 1f, 0.35f to 1f, 0.50f to 0f)
private val ArtistHeaderBlurStops = arrayOf(0.50f to 0f, 0.65f to 0.2f, 0.75f to 0.7f, 0.90f to 1f)
private val ArtistHeaderWashStops = arrayOf(
    0f to 0f,
    0.70f to 0f,
    0.80f to 0.1f,
    0.88f to 0.5f,
    0.95f to 0.9f,
    1f to 1f
)

/** Turns alpha stops into the brush that punches them out of a layer (see [fadeWith]). */
private fun alphaMask(stops: Array<Pair<Float, Float>>): Brush = Brush.verticalGradient(
    colorStops = Array(stops.size) { index ->
        stops[index].first to Color.White.copy(alpha = stops[index].second)
    }
)

/**
 * Fades the layer along [mask] instead of ending it on a hard edge: the gradient's alpha is
 * punched out of an offscreen copy, which is what lets the artwork melt into the page.
 */
private fun Modifier.fadeWith(mask: Brush): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(brush = mask, blendMode = BlendMode.DstIn)
    }

@Composable
private fun ArtistHeaderBackdrop(
    artistName: String,
    effectiveImageUrl: String?,
    collapseFraction: Float,
    headerHeight: Dp,
    headerImageRequestSize: Size,
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val expandedContentAlpha = 1f - (collapseFraction * 2f).coerceIn(0f, 1f)
    val displayUrl = effectiveImageUrl?.takeIf { it.isNotBlank() }
    val sharpMask = remember { alphaMask(ArtistHeaderSharpStops) }
    val blurMask = remember { alphaMask(ArtistHeaderBlurStops) }
    val washBrush = remember(surfaceColor, expandedContentAlpha) {
        Brush.verticalGradient(
            colorStops = Array(ArtistHeaderWashStops.size) { index ->
                val (at, alpha) = ArtistHeaderWashStops[index]
                at to surfaceColor.copy(alpha = alpha * expandedContentAlpha)
            }
        )
    }
    if (expandedContentAlpha <= 0.01f) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(headerHeight)
            .clipToBounds()
    ) {
        if (!displayUrl.isNullOrEmpty()) {
            // Full bleed: cropped to the header, so the picture reaches the screen edges
            // instead of sitting in a letterboxed box.
            SmartImage(
                model = displayUrl,
                contentDescription = artistName,
                contentScale = ContentScale.Crop,
                targetSize = headerImageRequestSize,
                allowHardware = true,
                crossfadeDurationMillis = 0,
                alpha = expandedContentAlpha,
                modifier = Modifier
                    .fillMaxSize()
                    .fadeWith(sharpMask)
            )
            // The out-of-focus copy takes over exactly where the sharp one lets go, so the
            // picture loses focus before the page colour swallows it. On Android 11 and older
            // the blur is a no-op; the fade alone still keeps the edge soft.
            SmartImage(
                model = displayUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                targetSize = headerImageRequestSize,
                allowHardware = true,
                crossfadeDurationMillis = 0,
                alpha = expandedContentAlpha,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(ArtistHeaderBlurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                    .fadeWith(blurMask)
            )
        } else {
            MusicIconPattern(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = expandedContentAlpha }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(washBrush)
        )
    }
}

/** How far the hero rides up over the bottom of the expanded artist header. */
private val ArtistHeroHeaderOverlap = 20.dp

private const val ArtistNameMaxFontSizeSp = 96f
private const val ArtistNameMinFontSizeSp = 32f

/**
 * Lays the artist name out as the page's display element: Google Sans Flex at the widest,
 * heaviest, roundest setting, scaled down from [ArtistNameMaxFontSizeSp] only as far as needed
 * to keep the name on one line. Passing the resulting size into the hero dock keeps the title
 * proportional while it travels into the collapsed bar.
 */
@Composable
private fun rememberArtistNameDisplayStyle(name: String, maxWidth: Dp): TextStyle {
    val fontFamily = ArtistNameSans
    val measurer = rememberTextMeasurer()
    // A hair of slack so rounding in the real text layout never wraps a fitted line.
    val maxWidthPx = with(LocalDensity.current) { (maxWidth - 4.dp).toPx() }.coerceAtLeast(1f)
    return remember(name, fontFamily, maxWidthPx, measurer) {
        val maxStyle = artistNameTextStyle(fontFamily, ArtistNameMaxFontSizeSp)
        val intrinsicWidth = measurer.measure(
            text = AnnotatedString(name),
            style = maxStyle,
            maxLines = 1,
            softWrap = false
        ).size.width.toFloat()
        val fittedSizeSp = if (intrinsicWidth <= 0f || intrinsicWidth <= maxWidthPx) {
            ArtistNameMaxFontSizeSp
        } else {
            (ArtistNameMaxFontSizeSp * maxWidthPx / intrinsicWidth)
                .coerceAtLeast(ArtistNameMinFontSizeSp)
        }
        artistNameTextStyle(fontFamily, fittedSizeSp)
    }
}

private fun artistNameTextStyle(fontFamily: FontFamily, fontSizeSp: Float): TextStyle =
    TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight(1000),
        fontSize = fontSizeSp.sp,
        lineHeight = 0.92.em,
        letterSpacing = (-0.02).em,
        // White on a picture: a soft shadow keeps the name legible over light artwork.
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.35f),
            offset = Offset(0f, 2f),
            blurRadius = 12f
        ),
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )

@Composable
private fun SharedArtistTopBarProbe(
    artist: Artist,
    songsCount: Int,
    collapseFraction: Float,
    titleAlpha: Float,
    subtitleAlpha: Float,
    containerAlpha: Float,
    headerHeight: Dp,
    titleColor: Color,
    hasCustomImage: Boolean,
    onBackPressed: () -> Unit,
    onChangeImage: () -> Unit,
    onClearCustomImage: () -> Unit
) {
    var showImageMenu by remember { mutableStateOf(false) }
    // Matches the hero title, which the floating layer docks into the bar's slot.
    val displayName = remember(artist.name) { artist.name.uppercase() }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val statusBarColor =
        if (surfaceColor.luminance() < 0.5f) Color.Black.copy(alpha = 0.6f)
        else Color.White.copy(alpha = 0.4f)
    val solidAlpha = (collapseFraction * 2f).coerceIn(0f, 1f)
    val statusBarBrush = remember(statusBarColor) {
        Brush.verticalGradient(colors = listOf(statusBarColor, Color.Transparent))
    }
    val expandedStatusBarFallback = remember(statusBarColor, surfaceColor) {
        statusBarColor.compositeOver(surfaceColor)
    }
    val fallbackStatusBarColor = remember(expandedStatusBarFallback, surfaceColor, solidAlpha) {
        lerpColor(expandedStatusBarFallback, surfaceColor, solidAlpha)
    }

    MeloaMusicStatusBarStyle(color = fallbackStatusBarColor)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(headerHeight)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(statusBarBrush)
                .align(Alignment.TopCenter)
        )

        CollapsibleCommonTopBar(
            title = displayName,
            subtitle = formatSongCount(songsCount),
            collapseFraction = collapseFraction,
            headerHeight = headerHeight,
            onBackClick = onBackPressed,
            // Transparent until something scrolls under the bar; the hero overlaps the
            // header, so a collapse-driven fill would dim it mid-gesture.
            containerColor = surfaceColor.copy(alpha = containerAlpha * solidAlpha),
            collapsedTitleStartPadding = 68.dp,
            expandedTitleStartPadding = 24.dp,
            collapsedTitleEndPadding = 88.dp,
            expandedTitleEndPadding = 88.dp,
            containerHeightRange = 112.dp to 56.dp,
            titleStyle = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = ArtistNameSans,
                fontWeight = FontWeight(1000),
                letterSpacing = (-0.02).em
            ),
            titleScaleRange = 1f to 1f,
            titleFontSizeRange = 30.sp to 18.sp,
            maxLines = 1,
            collapsedSubtitleMaxLines = 1,
            expandedSubtitleMaxLines = 1,
            // The hero title docks into this slot itself (DetailHeroFloatingLayer); the bar's
            // own title only shows for titles too long to dock.
            contentColor = titleColor.copy(alpha = titleAlpha),
            subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = subtitleAlpha),
            fadeSubtitleOnCollapse = false,
            syncStatusBarWithContainer = false,
            actions = {
                Box(
                    modifier = Modifier.padding(end = 12.dp, top = 4.dp)
                ) {
                    FilledIconButton(
                        onClick = { showImageMenu = true },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.edit_artist_image_cd)
                        )
                    }

                    ExpressiveDropdownMenu(
                        expanded = showImageMenu,
                        onDismissRequest = { showImageMenu = false },
                        actions = artistImageMenuActions(
                            hasCustomImage = hasCustomImage,
                            onChangeImage = onChangeImage,
                            onClearCustomImage = onClearCustomImage
                        )
                    )
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CustomCollapsingTopBar(
    artist: Artist,
    effectiveImageUrl: String?,
    hasCustomImage: Boolean,
    songsCount: Int,
    collapseFraction: Float,
    headerHeight: Dp,
    headerImageRequestSize: Size,
    onBackPressed: () -> Unit,
    onPlayClick: () -> Unit,
    onChangeImage: () -> Unit,
    onClearCustomImage: () -> Unit
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val statusBarColor = if (surfaceColor.luminance() < 0.5f) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.4f)

    val fabScale = 1f - collapseFraction
    val backgroundAlpha = collapseFraction
    val headerContentAlpha = 1f - (collapseFraction * 2).coerceAtMost(1f)
    val showExpandedArtwork = headerContentAlpha > 0.01f
    val headerOverlayBrush = remember(surfaceColor, headerContentAlpha) {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                surfaceColor.copy(alpha = 0.30f * headerContentAlpha),
                surfaceColor.copy(alpha = 0.90f * headerContentAlpha),
                surfaceColor.copy(alpha = headerContentAlpha)
            )
        )
    }
    val statusBarBrush = remember(statusBarColor) {
        Brush.verticalGradient(
            colors = listOf(
                statusBarColor,
                Color.Transparent
            )
        )
    }
    val solidAlpha = (collapseFraction * 2f).coerceIn(0f, 1f)
    val expandedStatusBarFallback = remember(statusBarColor, surfaceColor) {
        statusBarColor.compositeOver(surfaceColor)
    }
    val fallbackStatusBarColor = remember(expandedStatusBarFallback, surfaceColor, solidAlpha) {
        lerpColor(expandedStatusBarFallback, surfaceColor, solidAlpha)
    }

    val titleScale = lerp(1f, 0.75f, collapseFraction)
    val titlePaddingStart = lerp(24.dp, 58.dp, collapseFraction)
    val titleMaxLines = if(collapseFraction < 0.5f) 2 else 1
    val titleVerticalBias = lerp(1f, -1f, collapseFraction)
    val animatedTitleAlignment = BiasAlignment(horizontalBias = -1f, verticalBias = titleVerticalBias)
    val titleContainerHeight = lerp(88.dp, 56.dp, collapseFraction)
    val yOffsetCorrection = lerp( (titleContainerHeight / 2) - 64.dp, 0.dp, collapseFraction)


    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(headerHeight)
            .clipToBounds()
    ) {
        MeloaMusicStatusBarStyle(color = fallbackStatusBarColor)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(headerHeight)
                .background(surfaceColor.copy(alpha = backgroundAlpha))
        ) {
            if (showExpandedArtwork) {
                val displayUrl = effectiveImageUrl?.takeIf { it.isNotBlank() }
                if (!displayUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(displayUrl)
                            .size(headerImageRequestSize)
                            .allowHardware(true)
                            .crossfade(false)
                            .build(),
                        contentDescription = artist.name,
                        contentScale = ContentScale.Crop,
                        alpha = headerContentAlpha,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    MusicIconPattern(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = headerContentAlpha }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(headerOverlayBrush)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .background(statusBarBrush)
                    .align(Alignment.TopCenter)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                FilledIconButton(
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 4.dp),
                    onClick = onBackPressed,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.auth_cd_back))
                }

                if (collapseFraction < 0.5f) {
                    var showImageMenu by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 12.dp, top = 4.dp)
                            .graphicsLayer { alpha = 1f - (collapseFraction * 4).coerceAtMost(1f) }
                    ) {
                        SmallFloatingActionButton(
                            onClick = { showImageMenu = true },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.edit_artist_image_cd))
                        }
                        ExpressiveDropdownMenu(
                            expanded = showImageMenu,
                            onDismissRequest = { showImageMenu = false },
                            actions = artistImageMenuActions(
                                hasCustomImage = hasCustomImage,
                                onChangeImage = onChangeImage,
                                onClearCustomImage = onClearCustomImage
                            )
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(animatedTitleAlignment)
                        .height(titleContainerHeight)
                        .fillMaxWidth()
                        .offset(y = yOffsetCorrection)
                ) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = titlePaddingStart, end = 120.dp)
                            .graphicsLayer {
                                scaleX = titleScale
                                scaleY = titleScale
                            },
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = artist.name,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 26.sp,
                                textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = titleMaxLines,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = formatSongCount(songsCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                LargeExtendedFloatingActionButton(
                    onClick = onPlayClick,
                    shape = RoundedStarShape(sides = 8, curve = 0.05, rotation = 0f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                        .graphicsLayer {
                            scaleX = fabScale
                            scaleY = fabScale
                            alpha = fabScale
                        }
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = stringResource(R.string.cd_shuffle_play_album))
                }
            }
        }
    }
}

@Composable
private fun MusicIconPattern(modifier: Modifier = Modifier) {
    val color1 = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.1f)
    val color2 = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)

    Box(modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer)) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = 76.dp, y = 72.dp)
                .size(60.dp)
                .graphicsLayer { rotationZ = -12f }
        )
        Icon(
            imageVector = Icons.Default.GraphicEq,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 4.dp, y = 78.dp)
                .size(50.dp)
                .graphicsLayer { rotationZ = 18f }
        )
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 4.dp, y = (-70).dp)
                .size(70.dp)
                .graphicsLayer { rotationZ = 12f }
        )
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(x = 14.dp, y = (-6).dp)
                .size(60.dp)
                .graphicsLayer { rotationZ = 14f }
        )
        Icon(
            imageVector = Icons.Rounded.SurroundSound,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = (-24).dp, y = 32.dp)
                .size(80.dp)
                .graphicsLayer { rotationZ = 10f }
        )
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-18).dp, y = (-138).dp)
                .size(45.dp)
                .graphicsLayer { rotationZ = -18f }
        )
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 72.dp, y = 34.dp)
                .size(45.dp)
                .graphicsLayer { rotationZ = -8f }
        )
    }
}

@Composable
private fun artistImageMenuActions(
    hasCustomImage: Boolean,
    onChangeImage: () -> Unit,
    onClearCustomImage: () -> Unit
): ImmutableList<DetailHeroMenuAction> {
    val changePhoto = stringResource(R.string.change_photo)
    val resetToDefault = stringResource(R.string.reset_to_default)
    return remember(hasCustomImage, changePhoto, resetToDefault, onChangeImage, onClearCustomImage) {
        val changePhotoAction = DetailHeroMenuAction(changePhoto, Icons.Rounded.AddAPhoto, onChangeImage)
        if (hasCustomImage) {
            persistentListOf(
                changePhotoAction,
                DetailHeroMenuAction(resetToDefault, Icons.Rounded.Delete, onClearCustomImage)
            )
        } else {
            persistentListOf(changePhotoAction)
        }
    }
}
