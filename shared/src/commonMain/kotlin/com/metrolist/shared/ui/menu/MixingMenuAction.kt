package com.metrolist.shared.ui.menu

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.smart_reorder
import com.metrolist.shared.playback.automix.Automix
import com.metrolist.shared.playback.queueMixId
import com.metrolist.shared.settings.MixedPlaylists
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.components.mixingTitle
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

/** The playlist menu's "Mix" switch, empty where transitions cannot run; it stays open on click so the switch animates. */
@Composable
fun mixingMenuActions(playlistId: String): List<PlayerMenuAction> {
    if (!Automix.isSupported) return emptyList()
    val mixed = MixedPlaylists.isMixed(playlistId)
    return listOf(
        PlayerMenuAction(
            icon = MetrolistIcons.Outlined.Tune,
            title = mixingTitle(),
            selected = mixed,
            onClick = { MixedPlaylists.setMixed(playlistId, !mixed) },
        ),
    )
}

/** The playlist menu's "Smart Reorder", which plays the playlist in the order that blends best. Empty unless the queue would blend. */
@Composable
fun smartReorderMenuActions(
    playlistId: String,
    onClick: () -> Unit,
): List<PlayerMenuAction> {
    if (!Automix.isSupported || queueMixId(playlistId) == null) return emptyList()
    return listOf(
        PlayerMenuAction(
            icon = MetrolistIcons.Outlined.Equalizer,
            title = stringResource(Res.string.smart_reorder),
            onClick = onClick,
        ),
    )
}
