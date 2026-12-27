@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.vibe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.delete
import com.metrolist.shared.generated.resources.none
import com.metrolist.shared.generated.resources.save
import com.metrolist.shared.generated.resources.vibe_create
import com.metrolist.shared.generated.resources.vibe_delete_confirm
import com.metrolist.shared.generated.resources.vibe_edit
import com.metrolist.shared.generated.resources.vibe_effect_clouds
import com.metrolist.shared.generated.resources.vibe_effect_fireflies
import com.metrolist.shared.generated.resources.vibe_effect_lightning
import com.metrolist.shared.generated.resources.vibe_effect_petals
import com.metrolist.shared.generated.resources.vibe_effect_rain
import com.metrolist.shared.generated.resources.vibe_effect_shooting_stars
import com.metrolist.shared.generated.resources.vibe_effect_snow
import com.metrolist.shared.generated.resources.vibe_effect_stars
import com.metrolist.shared.generated.resources.vibe_effects
import com.metrolist.shared.generated.resources.vibe_endless_radio
import com.metrolist.shared.generated.resources.vibe_foreground
import com.metrolist.shared.generated.resources.vibe_foreground_rails
import com.metrolist.shared.generated.resources.vibe_foreground_rooftops
import com.metrolist.shared.generated.resources.vibe_foreground_shore
import com.metrolist.shared.generated.resources.vibe_foreground_window
import com.metrolist.shared.generated.resources.vibe_layout_blossoms
import com.metrolist.shared.generated.resources.vibe_layout_city
import com.metrolist.shared.generated.resources.vibe_layout_forest
import com.metrolist.shared.generated.resources.vibe_layout_hills
import com.metrolist.shared.generated.resources.vibe_layout_lake
import com.metrolist.shared.generated.resources.vibe_music
import com.metrolist.shared.generated.resources.vibe_name
import com.metrolist.shared.generated.resources.vibe_playlist
import com.metrolist.shared.generated.resources.vibe_radio_seed
import com.metrolist.shared.generated.resources.vibe_scene
import com.metrolist.shared.generated.resources.vibe_search_playlists
import com.metrolist.shared.generated.resources.vibe_shuffle_scene
import com.metrolist.shared.generated.resources.vibe_sky
import com.metrolist.shared.generated.resources.vibe_sky_day
import com.metrolist.shared.generated.resources.vibe_sky_dusk
import com.metrolist.shared.generated.resources.vibe_sky_neon_night
import com.metrolist.shared.generated.resources.vibe_sky_night
import com.metrolist.shared.generated.resources.vibe_sky_sunset
import com.metrolist.shared.generated.resources.vibe_snowy
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.components.AlertDialog
import com.metrolist.shared.ui.components.ChipShelf
import com.metrolist.shared.ui.components.ExpressiveFilterChip
import com.metrolist.shared.ui.components.ExpressiveSwitch
import com.metrolist.shared.ui.components.PopupVisibility
import com.metrolist.shared.ui.components.YTListItem
import com.metrolist.shared.ui.components.focusOutline
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.theme.ComponentShapes
import com.metrolist.shared.ui.tv.TvTextField
import com.metrolist.shared.ui.tv.tvFocusHighlight
import com.metrolist.shared.ui.utils.verticalScrollWithDrag
import com.metrolist.shared.utils.runCatchingCancellable
import com.metrolist.shared.vibe.CustomVibes
import com.metrolist.shared.vibe.Foreground
import com.metrolist.shared.vibe.Layout
import com.metrolist.shared.vibe.Particle
import com.metrolist.shared.vibe.SceneSpec
import com.metrolist.shared.vibe.Sky
import com.metrolist.shared.vibe.Vibe
import com.metrolist.shared.vibe.VibeMusic
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

private const val DEFAULT_RADIO_SEED = "lofi chill"
private const val MAX_SEARCH_RESULTS = 20
private val SearchDelay = 400.milliseconds
private val TwoPaneMinWidth = 720.dp

/** Creates a vibe, edits a custom one, or makes a new vibe from a preset when [vibeId] is one. */
@Composable
fun VibeEditScreen(
    vibeId: String?,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val source = rememberVibes().firstOrNull { it.id == vibeId }
    val isNew = rememberSaveable { source == null || !CustomVibes.isCustom(source.id) }
    val id = rememberSaveable { source?.id?.takeUnless { isNew } ?: CustomVibes.newId() }
    val name = rememberTextFieldState(source?.name.orEmpty())
    var scene by rememberSaveable(stateSaver = jsonSaver<SceneSpec>()) {
        mutableStateOf(source?.scene ?: SceneSpec(seed = Random.nextInt()))
    }
    var usePlaylist by rememberSaveable { mutableStateOf(source != null && source.music.seed == null) }
    val radioSeed = rememberTextFieldState(source?.music?.seed ?: DEFAULT_RADIO_SEED)
    var playlist by rememberSaveable(stateSaver = jsonSaver<VibeMusic>()) {
        mutableStateOf(source?.music?.copy(seed = null) ?: VibeMusic())
    }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val music = if (usePlaylist) playlist else VibeMusic(seed = radioSeed.text.trim().toString())
    val hasMusic = !music.seed.isNullOrEmpty() || music.localPlaylistId != null || music.playlistId != null

    Column(modifier.fillMaxSize().imePadding()) {
        VibeEditTopBar(
            isNew = isNew,
            canSave = name.text.isNotBlank() && hasMusic,
            onNavigateBack = onNavigateBack,
            onDelete = { confirmDelete = true },
            onSave = {
                CustomVibes.save(Vibe(id, name.text.trim().toString(), scene, music))
                onNavigateBack()
            },
        )
        VibeEditLayout(
            scene = scene,
            bottomPadding = contentPadding.calculateBottomPadding(),
        ) {
            TvTextField(state = name, label = stringResource(Res.string.vibe_name), modifier = Modifier.fillMaxWidth())
            SceneControls(scene = scene, onChange = { scene = it })
            SectionTitle(Res.string.vibe_music)
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveFilterChip(
                    selected = !usePlaylist,
                    onClick = { usePlaylist = false },
                    label = { Text(stringResource(Res.string.vibe_endless_radio)) },
                )
                ExpressiveFilterChip(
                    selected = usePlaylist,
                    onClick = { usePlaylist = true },
                    label = { Text(stringResource(Res.string.vibe_playlist)) },
                )
            }
            if (usePlaylist) {
                PlaylistChooser(selected = playlist, onSelect = { playlist = it })
            } else {
                TvTextField(state = radioSeed, label = stringResource(Res.string.vibe_radio_seed), modifier = Modifier.fillMaxWidth())
            }
        }
    }

    PopupVisibility(visible = confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(Res.string.vibe_delete_confirm, name.text.toString())) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        CustomVibes.delete(id)
                        onNavigateBack()
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text(stringResource(Res.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VibeEditTopBar(
    isNew: Boolean,
    canSave: Boolean,
    onNavigateBack: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    TopAppBar(
        title = { Text(stringResource(if (isNew) Res.string.vibe_create else Res.string.vibe_edit)) },
        navigationIcon = { VibeBackButton(onNavigateBack) },
        actions = {
            if (!isNew) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.tvFocusHighlight(CircleShape),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(MetrolistIcons.Outlined.Delete, contentDescription = stringResource(Res.string.delete))
                }
            }
            Button(
                onClick = onSave,
                enabled = canSave,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(horizontal = 8.dp).tvFocusHighlight(CircleShape),
            ) {
                Text(stringResource(Res.string.save))
            }
        },
    )
}

/** The live preview stays in view while the controls scroll: above them, or beside them when there is room. */
@Composable
private fun VibeEditLayout(
    scene: SceneSpec,
    bottomPadding: Dp,
    controls: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val controlsColumn = @Composable { modifier: Modifier ->
            Column(
                modifier =
                    modifier
                        .verticalScrollWithDrag(rememberScrollState())
                        .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + bottomPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = controls,
            )
        }
        if (maxWidth >= TwoPaneMinWidth) {
            Row(Modifier.fillMaxSize()) {
                VibeScene(
                    scene,
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 16.dp, top = 16.dp, bottom = 16.dp + bottomPadding)
                        .clip(ComponentShapes.CardShape),
                )
                controlsColumn(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                VibeScene(
                    scene,
                    Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .height(minOf(220.dp, this@BoxWithConstraints.maxHeight / 3))
                        .clip(ComponentShapes.CardShape),
                )
                controlsColumn(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@Composable
private fun SceneControls(
    scene: SceneSpec,
    onChange: (SceneSpec) -> Unit,
) {
    ChipSection(Res.string.vibe_sky, Sky.entries, { it.label }, { it == scene.sky }) { onChange(scene.copy(sky = it)) }
    ChipSection(Res.string.vibe_scene, Layout.entries, { it.label }, { it == scene.layout }) { onChange(scene.copy(layout = it)) }
    ChipSection(Res.string.vibe_foreground, Foreground.entries, { it.label }, { it == scene.foreground }) {
        onChange(scene.copy(foreground = it))
    }
    ChipSection(Res.string.vibe_effects, Particle.entries, { it.label }, { it in scene.particles }) {
        onChange(scene.copy(particles = if (it in scene.particles) scene.particles - it else scene.particles + it))
    }
    val rowShape = RoundedCornerShape(12.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .focusOutline(rowShape)
                .clip(rowShape)
                .toggleable(value = scene.snowy, role = Role.Switch) { onChange(scene.copy(snowy = it)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.vibe_snowy), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        ExpressiveSwitch(checked = scene.snowy, onCheckedChange = null)
    }
    FilledTonalButton(
        onClick = { onChange(scene.copy(seed = Random.nextInt())) },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.tvFocusHighlight(CircleShape),
    ) {
        Icon(MetrolistIcons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(Res.string.vibe_shuffle_scene))
    }
}

/** Library playlists as chips, and playlists from YouTube Music once something is typed. */
@Composable
private fun PlaylistChooser(
    selected: VibeMusic,
    onSelect: (VibeMusic) -> Unit,
) {
    val database = koinInject<MusicDatabase>()
    val library by remember(database) { database.dao().playlistsByNameAsc() }.collectAsState(emptyList())
    val queryState = rememberTextFieldState()
    val query = queryState.text.trim().toString()
    // A new query cancels the pending delay, so only a pause in typing starts a search.
    val results by produceState(emptyList<PlaylistItem>(), query) {
        if (query.isEmpty()) {
            value = emptyList()
        } else {
            delay(SearchDelay)
            value = searchPlaylists(query)
        }
    }

    if (selected.localPlaylistId == null && selected.playlistId != null) {
        PlaylistRow(
            PlaylistItem(selected.playlistId, selected.playlistTitle.orEmpty(), selected.playlistThumbnail),
            isSelected = true,
            onClick = {},
        )
    }
    TvTextField(state = queryState, label = stringResource(Res.string.vibe_search_playlists), modifier = Modifier.fillMaxWidth())
    val matches = library.filter { it.id == selected.localPlaylistId || it.title.contains(query, ignoreCase = true) }
    if (matches.isNotEmpty()) {
        ChipShelf(
            options = matches,
            selectedOption = matches.firstOrNull { it.id == selected.localPlaylistId },
            // The browse id lets a saved YouTube playlist play before its songs are stored.
            onSelectionChange = { playlist ->
                playlist?.let { onSelect(VibeMusic(localPlaylistId = it.id, playlistId = it.playlist.browseId, playlistTitle = it.title)) }
            },
            label = { it.title },
            selectionRequired = true,
            contentPadding = PaddingValues(0.dp),
        )
    }
    results.filterNot { it.id == selected.playlistId }.forEach { item ->
        PlaylistRow(item, isSelected = false) {
            onSelect(VibeMusic(playlistId = item.id, playlistTitle = item.title, playlistThumbnail = item.thumbnail))
        }
    }
}

@Composable
private fun PlaylistRow(
    item: PlaylistItem,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    YTListItem(
        item = item,
        onClick = onClick,
        trailingContent = {
            if (isSelected) {
                Icon(MetrolistIcons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        },
        clickableMetadata = false,
        modifier = Modifier.semantics { this.selected = isSelected },
    )
}

private suspend fun searchPlaylists(query: String): List<PlaylistItem> =
    listOf(SearchFilter.FEATURED_PLAYLIST, SearchFilter.COMMUNITY_PLAYLIST)
        .flatMap { filter ->
            runCatchingCancellable { GlobalYouTubeRepository.instance.searchFiltered(query, filter).items }.getOrDefault(emptyList())
        }.filterIsInstance<PlaylistItem>()
        .distinctBy { it.id }
        .take(MAX_SEARCH_RESULTS)

@Composable
private fun SectionTitle(title: StringResource) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

@Composable
private fun <T> ChipSection(
    title: StringResource,
    options: List<T>,
    label: (T) -> StringResource,
    isSelected: (T) -> Boolean,
    onClick: (T) -> Unit,
) {
    SectionTitle(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            ExpressiveFilterChip(
                selected = isSelected(option),
                onClick = { onClick(option) },
                label = { Text(stringResource(label(option))) },
            )
        }
    }
}

private inline fun <reified T : Any> jsonSaver(): Saver<T, String> =
    Saver(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString<T>(it) })

private val Sky.label: StringResource
    get() =
        when (this) {
            Sky.Dusk -> Res.string.vibe_sky_dusk
            Sky.Sunset -> Res.string.vibe_sky_sunset
            Sky.Day -> Res.string.vibe_sky_day
            Sky.Night -> Res.string.vibe_sky_night
            Sky.NeonNight -> Res.string.vibe_sky_neon_night
        }

private val Layout.label: StringResource
    get() =
        when (this) {
            Layout.Forest -> Res.string.vibe_layout_forest
            Layout.Lake -> Res.string.vibe_layout_lake
            Layout.City -> Res.string.vibe_layout_city
            Layout.Blossoms -> Res.string.vibe_layout_blossoms
            Layout.Hills -> Res.string.vibe_layout_hills
        }

private val Foreground.label: StringResource
    get() =
        when (this) {
            Foreground.None -> Res.string.none
            Foreground.Rails -> Res.string.vibe_foreground_rails
            Foreground.Shore -> Res.string.vibe_foreground_shore
            Foreground.Rooftops -> Res.string.vibe_foreground_rooftops
            Foreground.Window -> Res.string.vibe_foreground_window
        }

private val Particle.label: StringResource
    get() =
        when (this) {
            Particle.Snow -> Res.string.vibe_effect_snow
            Particle.Petals -> Res.string.vibe_effect_petals
            Particle.Rain -> Res.string.vibe_effect_rain
            Particle.Fireflies -> Res.string.vibe_effect_fireflies
            Particle.Stars -> Res.string.vibe_effect_stars
            Particle.ShootingStars -> Res.string.vibe_effect_shooting_stars
            Particle.Clouds -> Res.string.vibe_effect_clouds
            Particle.Lightning -> Res.string.vibe_effect_lightning
        }
