/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.android.deviceconnect.PhoneLibraries
import com.metrolist.android.playback.LocalPlayerConnection
import com.metrolist.android.ui.menu.PlaylistMenu
import com.metrolist.shared.deviceconnect.PhoneLibrary
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.albums
import com.metrolist.shared.generated.resources.artists
import com.metrolist.shared.generated.resources.device_connect_library_not_loaded
import com.metrolist.shared.generated.resources.device_connect_library_title
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BrowsePageData
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.playback.fromPlaylist
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.screens.BrowseContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

private const val LIKED_SONGS_ID = "LM"

/** The library that a paired device shares with this signed-out TV, or the songs of one of its playlists. */
@Composable
fun PhoneLibraryScreen(
    deviceId: String,
    playlistId: String?,
    onBackClick: () -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToPodcast: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
) {
    val phoneLibraries: PhoneLibraries = koinInject()
    val playerConnection = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()
    val phones by phoneLibraries.phones.collectAsStateWithLifecycle()
    val deviceName = phones.firstOrNull { it.deviceId == deviceId }?.let { it.deviceName.ifBlank { it.deviceId } }.orEmpty()
    val storedLibrary = remember(deviceId) { phoneLibraries.library(deviceId) }
    val library by storedLibrary.collectAsStateWithLifecycle(null)
    val isConnected by remember(deviceId) { phoneLibraries.isConnected(deviceId) }.collectAsStateWithLifecycle(false)
    val storedSongs =
        remember(deviceId, playlistId) {
            if (playlistId == null || playlistId == LIKED_SONGS_ID) flowOf(null) else phoneLibraries.songs(deviceId, playlistId)
        }
    val playlistSongs by storedSongs.collectAsStateWithLifecycle(null)
    val songs = if (playlistId == LIKED_SONGS_ID) library?.likedSongs else playlistSongs

    var retries by remember { mutableIntStateOf(0) }
    var isRefreshing by remember(deviceId, playlistId) { mutableStateOf(true) }
    LaunchedEffect(deviceId, playlistId, isConnected, retries) {
        isRefreshing = true
        if (isConnected && playlistId != null && playlistId != LIKED_SONGS_ID) phoneLibraries.refreshSongs(deviceId, playlistId)
        // What is stored must be read before the page can say that nothing is.
        storedLibrary.first()
        storedSongs.first()
        isRefreshing = false
    }

    val likedSongsTitle = stringResource(Res.string.liked_songs)
    val libraryTitle = stringResource(Res.string.device_connect_library_title, deviceName)
    val title =
        when (playlistId) {
            null -> {
                libraryTitle
            }

            LIKED_SONGS_ID -> {
                likedSongsTitle
            }

            else -> {
                library
                    ?.playlists
                    ?.firstOrNull { it.id == playlistId }
                    ?.title
                    .orEmpty()
            }
        }
    val sections =
        if (playlistId == null) {
            library?.sections(
                likedSongsTitle = likedSongsTitle,
                playlistsTitle = stringResource(Res.string.playlists),
                albumsTitle = stringResource(Res.string.albums),
                artistsTitle = stringResource(Res.string.artists),
            )
        } else {
            songs?.let { listOf(HomeSection(title, it)) }
        }

    suspend fun loadSongs(playlist: PlaylistItem): List<SongItem> {
        if (playlist.id == LIKED_SONGS_ID) return library?.likedSongs.orEmpty()
        val stored = phoneLibraries.songs(deviceId, playlist.id)
        return stored.first() ?: run {
            phoneLibraries.refreshSongs(deviceId, playlist.id)
            stored.first().orEmpty()
        }
    }

    // The queue keeps only the title. The id can name a private playlist that this TV cannot open on YouTube.
    fun play(
        songs: List<SongItem>,
        title: String,
        startIndex: Int = 0,
    ) {
        playerConnection?.playQueue(songs.fromPlaylist(id = null, title = title), startIndex, queueTitle = title, finite = true)
    }

    fun shuffle(
        songs: List<SongItem>,
        title: String,
    ) {
        playerConnection?.shuffleQueue(songs.fromPlaylist(id = null, title = title), queueTitle = title, finite = true)
    }

    var selectedPlaylist by remember { mutableStateOf<PlaylistItem?>(null) }
    var selectedItem by remember { mutableStateOf<YTItem?>(null) }
    val currentSong = playerConnection?.currentSong?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(null) }
    val isPlaying = playerConnection?.isPlaying?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(false) }

    BrowseContent(
        page = BrowsePageData(title, sections.orEmpty()),
        // Song rows instead of cards while a playlist loads.
        browseId = "VLOL".takeIf { playlistId != null },
        isLoading = sections == null && isRefreshing,
        isLoadingMore = false,
        error = stringResource(Res.string.device_connect_library_not_loaded, deviceName).takeIf { sections == null && !isRefreshing },
        onRetry = { retries++ },
        onBackClick = onBackClick,
        onItemClick = { item, _ ->
            when (item) {
                is SongItem -> play(songs.orEmpty(), title, songs.orEmpty().indexOfFirst { it === item }.coerceAtLeast(0))
                is PlaylistItem -> onOpenPlaylist(item.id)
                is AlbumItem -> onNavigateToAlbum(item.id)
                is ArtistItem -> onNavigateToArtist(item.id)
                else -> Unit
            }
        },
        onItemLongClick = { if (it is PlaylistItem) selectedPlaylist = it else selectedItem = it },
        onLoadMore = {},
        contentPadding = PaddingValues(bottom = LocalMiniPlayerBottomInset.current),
        currentSongId = remember(currentSong) { derivedStateOf { currentSong.value?.id } },
        isPlaying = isPlaying,
        headerContent =
            songs?.takeIf { it.isNotEmpty() }?.let { items ->
                { HomeSectionActions(onPlayAll = { play(items, title) }, onShuffle = { shuffle(items, title) }) }
            },
    )

    HomeItemMenu(
        selectedItem = selectedItem,
        onDismiss = { selectedItem = null },
        onNavigateToAlbum = onNavigateToAlbum,
        onNavigateToArtist = onNavigateToArtist,
        onNavigateToPodcast = onNavigateToPodcast,
        onSongMetadataUpdated = {},
    )
    PopupContent(selectedPlaylist) { playlist ->
        fun withSongs(action: (List<SongItem>) -> Unit) {
            scope.launch { loadSongs(playlist).takeIf { it.isNotEmpty() }?.let(action) }
        }
        PlaylistMenu(
            // The menu must not look the playlist up on YouTube, as with the other collections that only this app knows.
            playlist = playlist.copy(id = "auto:phone:$deviceId:${playlist.id}"),
            onDismiss = { selectedPlaylist = null },
            onPlay = { withSongs { play(it, playlist.title) } },
            onShuffle = { withSongs { shuffle(it, playlist.title) } },
            onPlayNext = {
                withSongs { playerConnection?.addToQueue(it.fromPlaylist(id = null, title = playlist.title), playNext = true) }
            },
            onAddToQueue = { withSongs { playerConnection?.addToQueue(it.fromPlaylist(id = null, title = playlist.title)) } },
            loadSongs = { loadSongs(playlist) },
            showSpeedDialAction = false,
        )
    }
}

private fun PhoneLibrary.sections(
    likedSongsTitle: String,
    playlistsTitle: String,
    albumsTitle: String,
    artistsTitle: String,
): List<HomeSection> {
    val liked = PlaylistItem(LIKED_SONGS_ID, likedSongsTitle, null, songCount = likedSongs.size.toString())
    return listOf(
        HomeSection(playlistsTitle, listOfNotNull(liked.takeIf { likedSongs.isNotEmpty() }) + playlists),
        HomeSection(albumsTitle, albums),
        HomeSection(artistsTitle, artists),
    ).filter { it.items.isNotEmpty() }
}
