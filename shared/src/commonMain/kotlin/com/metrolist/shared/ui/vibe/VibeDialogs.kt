@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.vibe

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.vibe_keep_playing
import com.metrolist.shared.generated.resources.vibe_mode
import com.metrolist.shared.generated.resources.vibe_play_music
import com.metrolist.shared.generated.resources.vibe_start_question
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.AlertDialog
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.components.PopupVisibility
import com.metrolist.shared.ui.components.focusOutline
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.tv.RequestTvFocus
import com.metrolist.shared.ui.utils.verticalScrollWithDrag
import com.metrolist.shared.vibe.Vibe
import com.metrolist.shared.vibe.VibeMusic
import com.metrolist.shared.vibe.VibePreset
import org.jetbrains.compose.resources.stringResource

/** The presets followed by the user's own vibes. */
@Composable
internal fun rememberVibes(): List<Vibe> {
    val presets = VibePreset.entries.map { Vibe(it.id, stringResource(it.label), it.scene, VibeMusic(seed = it.seed)) }
    val custom = Settings.shared.customVibes
    return remember(presets, custom) { presets + custom }
}

/**
 * The vibe list and the question what should play, for the root of the app. A guest of a Listen Together room can open
 * vibes but not start their music.
 */
@Composable
fun VibeDialogs(isGuest: Boolean) {
    val controller = LocalPlaybackController.current
    PopupVisibility(visible = VibePlayerState.isPickerVisible) {
        VibePickerDialog(
            onPick = VibePlayerState::ask,
            onDismiss = VibePlayerState::hidePicker,
        )
    }
    PopupContent(VibePlayerState.pending) { vibe ->
        VibeStartDialog(
            vibe = vibe,
            canPlayMusic = !isGuest,
            onStart = { playMusic ->
                VibePlayerState.start(if (playMusic) controller.reserveExplicitPlaybackGeneration() else null)
            },
            onDismiss = VibePlayerState::cancel,
        )
    }
}

@Composable
private fun VibeStartDialog(
    vibe: Vibe,
    canPlayMusic: Boolean,
    onStart: (playMusic: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    RequestTvFocus(focusRequester)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(MetrolistIcons.Outlined.Landscape, contentDescription = null) },
        title = { Text(vibe.name) },
        text = { Text(stringResource(Res.string.vibe_start_question)) },
        confirmButton = {
            Button(
                onClick = { onStart(true) },
                enabled = canPlayMusic,
                shapes = ButtonDefaults.shapes(),
                modifier = if (canPlayMusic) Modifier.focusRequester(focusRequester) else Modifier,
            ) {
                Text(stringResource(Res.string.vibe_play_music))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onStart(false) },
                shapes = ButtonDefaults.shapes(),
                modifier = if (canPlayMusic) Modifier else Modifier.focusRequester(focusRequester),
            ) {
                Text(stringResource(Res.string.vibe_keep_playing))
            }
        },
    )
}

@Composable
private fun VibePickerDialog(
    onPick: (Vibe) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstRow = remember { FocusRequester() }
    RequestTvFocus(firstRow)
    val shape = RoundedCornerShape(16.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(MetrolistIcons.Outlined.Landscape, contentDescription = null) },
        title = { Text(stringResource(Res.string.vibe_mode)) },
        text = {
            Column(
                modifier = Modifier.verticalScrollWithDrag(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rememberVibes().forEachIndexed { index, vibe ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(if (index == 0) Modifier.focusRequester(firstRow) else Modifier)
                                .focusOutline(shape)
                                .clip(shape)
                                .clickable(role = Role.Button) { onPick(vibe) }
                                .padding(8.dp),
                    ) {
                        VibeScene(vibe.scene, Modifier.size(72.dp, 48.dp).clip(RoundedCornerShape(10.dp)), animate = false)
                        Text(
                            vibe.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
