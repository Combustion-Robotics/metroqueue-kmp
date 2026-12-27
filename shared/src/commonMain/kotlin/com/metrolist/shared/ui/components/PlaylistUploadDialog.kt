@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.ok
import com.metrolist.shared.generated.resources.playlist_add_progress
import com.metrolist.shared.generated.resources.playlist_upload_copy_left
import com.metrolist.shared.generated.resources.playlist_upload_description
import com.metrolist.shared.generated.resources.playlist_upload_device_files
import com.metrolist.shared.generated.resources.playlist_upload_failed
import com.metrolist.shared.generated.resources.playlist_upload_finished
import com.metrolist.shared.generated.resources.playlist_upload_leftovers
import com.metrolist.shared.generated.resources.playlist_upload_only_device_files
import com.metrolist.shared.generated.resources.upload
import com.metrolist.shared.generated.resources.upload_playlist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.playlist.PlaylistUploadPreview
import com.metrolist.shared.playlist.PlaylistUploadState
import com.metrolist.shared.playlist.PlaylistUploads
import com.metrolist.shared.playlist.playlistUploadPreview
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Mount once at the root of each app, because the playlist menu closes before the dialog opens. */
@Composable
fun PlaylistUploadDialog(database: MusicDatabase) {
    PopupContent(PlaylistUploads.state) { state ->
        when (state) {
            is PlaylistUploadState.Offered -> OfferDialog(state.playlist, database)
            is PlaylistUploadState.Running -> ProgressDialog(state)
            is PlaylistUploadState.Finished -> FinishedDialog(state)
            is PlaylistUploadState.Failed -> FailedDialog(state)
        }
    }
}

@Composable
private fun OfferDialog(
    playlist: PlaylistItem,
    database: MusicDatabase,
) {
    val preview by produceState<PlaylistUploadPreview?>(null, playlist.id) { value = database.playlistUploadPreview(playlist.id) }
    val deviceFiles = preview?.deviceFiles ?: 0
    val onlyDeviceFiles = deviceFiles > 0 && deviceFiles == preview?.songs
    AlertDialog(
        onDismissRequest = PlaylistUploads::dismiss,
        title = { Text(stringResource(Res.string.upload_playlist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onlyDeviceFiles) {
                    Text(stringResource(Res.string.playlist_upload_only_device_files))
                } else {
                    Text(stringResource(Res.string.playlist_upload_description, playlist.title))
                    if (deviceFiles > 0) Text(pluralStringResource(Res.plurals.playlist_upload_device_files, deviceFiles, deviceFiles))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { PlaylistUploads.start(playlist, database) },
                enabled = preview != null && !onlyDeviceFiles,
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.upload)) }
        },
        dismissButton = {
            TextButton(onClick = PlaylistUploads::dismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
private fun ProgressDialog(state: PlaylistUploadState.Running) {
    AlertDialog(
        // An accidental tap outside must not hide a running upload. Cancel stops it.
        onDismissRequest = {},
        title = { Text(state.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.playlist_add_progress, state.completed, state.total))
                if (state.completed > 0) {
                    LinearWavyProgressIndicator(
                        progress = { state.completed / state.total.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(onClick = PlaylistUploads::cancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
private fun FinishedDialog(state: PlaylistUploadState.Finished) {
    AlertDialog(
        onDismissRequest = PlaylistUploads::dismiss,
        title = { Text(stringResource(Res.string.upload_playlist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.playlist_upload_finished, state.name))
                if (state.leftovers > 0) {
                    Text(pluralStringResource(Res.plurals.playlist_upload_leftovers, state.leftovers, state.leftovers, state.leftoversName))
                }
            }
        },
        confirmButton = { OkButton() },
    )
}

@Composable
private fun FailedDialog(state: PlaylistUploadState.Failed) {
    AlertDialog(
        onDismissRequest = PlaylistUploads::dismiss,
        title = { Text(stringResource(Res.string.upload_playlist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.playlist_upload_failed, state.name), color = MaterialTheme.colorScheme.error)
                if (state.remoteCopyLeft) Text(stringResource(Res.string.playlist_upload_copy_left))
            }
        },
        confirmButton = { OkButton() },
    )
}

@Composable
private fun OkButton() {
    TextButton(onClick = PlaylistUploads::dismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.ok)) }
}
