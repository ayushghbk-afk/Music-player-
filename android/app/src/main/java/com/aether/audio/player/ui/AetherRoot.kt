package com.aether.audio.player.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aether.audio.player.model.Playlist
import com.aether.audio.player.model.Track
import com.aether.audio.player.ui.components.EmptyState
import com.aether.audio.player.ui.components.MiniPlayer
import com.aether.audio.player.ui.components.TrackRow
import com.aether.audio.player.ui.screens.AlbumsScreen
import com.aether.audio.player.ui.screens.ArtistsScreen
import com.aether.audio.player.ui.screens.NowPlayingScreen
import com.aether.audio.player.ui.screens.PlaylistsScreen
import com.aether.audio.player.ui.screens.SongsScreen
import com.aether.audio.player.ui.screens.StudioScreen
import com.aether.audio.player.ui.screens.TrackCollectionScreen

private enum class Destination(val label: String, val icon: ImageVector) {
    Library("Library", Icons.Default.LibraryMusic),
    Search("Search", Icons.Default.Search),
    Studio("Studio", Icons.Default.Settings),
}

private val libraryTabs = listOf("Songs", "Albums", "Artists", "Playlists")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AetherRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val studioState by viewModel.studioState.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val filtered by viewModel.filteredTracks.collectAsStateWithLifecycle()

    var destination by remember { mutableStateOf(Destination.Library) }
    var libraryTab by remember { mutableIntStateOf(0) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var pendingAddTrack by remember { mutableStateOf<Track?>(null) }
    var detailTitle by remember { mutableStateOf("") }
    var detailSubtitle by remember { mutableStateOf("") }
    var detailTracks by remember { mutableStateOf<List<Track>?>(null) }
    var hasAudioPermission by remember(context) { mutableStateOf(hasAudioPermission(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasAudioPermission = hasAudioPermission(context)
        if (hasAudioPermission) viewModel.scan()
    }

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission && tracks.isEmpty() && !isScanning) viewModel.scan()
    }

    if (pendingAddTrack != null) {
        val track = pendingAddTrack!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingAddTrack = null },
            title = { Text("Add to playlist") },
            text = {
                if (playlists.isEmpty()) {
                    Text("No playlists yet. Create one from Library > Playlists.")
                } else {
                    LazyColumn {
                        items(playlists, key = { it.id }) { playlist ->
                            TextButton(
                                onClick = {
                                    viewModel.addToPlaylist(playlist.id, track.id)
                                    pendingAddTrack = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Add to ${playlist.name}") }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pendingAddTrack = null }) { Text("Close") } },
        )
    }

    if (showNowPlaying) {
        NowPlayingScreen(
            state = playerState,
            onBack = { showNowPlaying = false },
            onPlayPause = viewModel.player::togglePlayPause,
            onNext = viewModel.player::next,
            onPrevious = viewModel.player::previous,
            onSeek = viewModel.player::seekTo,
            onToggleShuffle = viewModel.player::toggleShuffle,
            onCycleRepeat = viewModel.player::cycleRepeatMode,
            onSeekToIndex = viewModel.player::seekToIndex,
            onOpenStudio = {
                showNowPlaying = false
                destination = Destination.Studio
            },
        )
        return
    }

    val detail = detailTracks
    if (detail != null) {
        TrackCollectionScreen(
            title = detailTitle,
            subtitle = detailSubtitle,
            tracks = detail,
            currentTrackId = playerState.currentTrack?.id,
            onBack = { detailTracks = null },
            onPlay = { track, queue -> viewModel.playTrack(track, queue) },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (destination) {
                            Destination.Library -> "Aether"
                            Destination.Search -> "Search"
                            Destination.Studio -> "Studio"
                        },
                    )
                },
                actions = {
                    if (destination != Destination.Studio) {
                        IconButton(onClick = {
                            if (hasAudioPermission) viewModel.scan()
                            else permissionLauncher.launch(audioPermissions())
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Scan library")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                playerState.currentTrack?.let { track ->
                    MiniPlayer(
                        track = track,
                        isPlaying = playerState.isPlaying,
                        onPlayPause = viewModel.player::togglePlayPause,
                        onNext = viewModel.player::next,
                        onOpen = { showNowPlaying = true },
                    )
                }
                NavigationBar {
                    Destination.values().forEach { item ->
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = {
                                destination = item
                                detailTracks = null
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                destination == Destination.Studio -> {
                    StudioScreen(
                        settings = studioState.settings,
                        playerState = playerState,
                        onUpdate = viewModel::updateStudio,
                        onReset = viewModel::resetStudio,
                    )
                }
                !hasAudioPermission -> PermissionGate(
                    onGrant = { permissionLauncher.launch(audioPermissions()) },
                )
                destination == Destination.Search -> SearchScreen(
                    query = ui.query,
                    tracks = filtered,
                    currentTrackId = playerState.currentTrack?.id,
                    onQueryChange = viewModel::setQuery,
                    onPlay = { track, queue -> viewModel.playTrack(track, queue) },
                )
                else -> LibraryContent(
                    tab = libraryTab,
                    onTabChange = { libraryTab = it },
                    tracks = tracks,
                    favorites = favorites,
                    playlists = playlists,
                    isScanning = isScanning,
                    currentTrackId = playerState.currentTrack?.id,
                    onPlay = { track, queue -> viewModel.playTrack(track, queue) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onAddToPlaylist = { pendingAddTrack = it },
                    onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
                    onDeletePlaylist = viewModel::deletePlaylist,
                    onOpenCollection = { title, subtitle, list ->
                        detailTitle = title
                        detailSubtitle = subtitle
                        detailTracks = list
                    },
                    onOpenPlaylist = { playlist ->
                        val playlistTracks = viewModel.tracksForIds(playlist.trackIds)
                        detailTitle = playlist.name
                        detailSubtitle = "${playlistTracks.size} songs"
                        detailTracks = playlistTracks
                    },
                    onOpenFavorites = {
                        val favoriteTracks = tracks.filter { it.id in favorites }
                        detailTitle = "Favorites"
                        detailSubtitle = "${favoriteTracks.size} songs"
                        detailTracks = favoriteTracks
                    },
                )
            }
        }
    }
}

@Composable
private fun LibraryContent(
    tab: Int,
    onTabChange: (Int) -> Unit,
    tracks: List<Track>,
    favorites: Set<Long>,
    playlists: List<Playlist>,
    isScanning: Boolean,
    currentTrackId: Long?,
    onPlay: (Track, List<Track>) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onOpenCollection: (String, String, List<Track>) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenFavorites: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            libraryTabs.forEachIndexed { index, title ->
                Tab(selected = tab == index, onClick = { onTabChange(index) }, text = { Text(title) })
            }
        }
        when (tab) {
            0 -> SongsScreen(
                tracks = tracks,
                currentTrackId = currentTrackId,
                favorites = favorites,
                isScanning = isScanning,
                onPlay = onPlay,
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = onAddToPlaylist,
            )
            1 -> AlbumsScreen(tracks = tracks, onOpenAlbum = { name, list ->
                onOpenCollection(name, "${list.size} songs", list)
            })
            2 -> ArtistsScreen(tracks = tracks, onOpenArtist = { name, list ->
                onOpenCollection(name, "${list.size} songs", list)
            })
            else -> PlaylistsScreen(
                playlists = playlists,
                favoritesCount = favorites.size,
                onCreate = onCreatePlaylist,
                onOpen = onOpenPlaylist,
                onOpenFavorites = onOpenFavorites,
                onDelete = onDeletePlaylist,
            )
        }
    }
}

@Composable
private fun SearchScreen(
    query: String,
    tracks: List<Track>,
    currentTrackId: Long?,
    onQueryChange: (String) -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Search songs, artists, albums") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
        )
        if (query.isBlank()) {
            EmptyState("Search your library", "Type to find songs, artists, and albums.")
        } else if (tracks.isEmpty()) {
            EmptyState("No results", "Try a different search.")
        } else {
            LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 140.dp)) {
                items(tracks, key = { it.id }) { track ->
                    TrackRow(
                        track = track,
                        isActive = track.id == currentTrackId,
                        onClick = { onPlay(track, tracks) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionGate(onGrant: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Icon(
                Icons.Default.LibraryMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text("Music access needed", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                "Aether scans audio on this device to build your native library. Your files stay on your device.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onGrant) { Text("Grant access") }
        }
    }
}

private fun audioPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun hasAudioPermission(context: android.content.Context): Boolean =
    audioPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
