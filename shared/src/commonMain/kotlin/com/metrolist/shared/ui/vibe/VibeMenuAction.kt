package com.metrolist.shared.ui.vibe

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.vibe_mode
import com.metrolist.shared.generated.resources.vibe_mode_desc
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

/** Player menu entry that opens the vibe list. */
@Composable
fun vibeMenuAction(onDismiss: () -> Unit): PlayerMenuAction =
    PlayerMenuAction(
        icon = MetrolistIcons.Outlined.Landscape,
        title = stringResource(Res.string.vibe_mode),
        description = stringResource(Res.string.vibe_mode_desc),
        onClick = {
            onDismiss()
            VibePlayerState.showPicker()
        },
    )
