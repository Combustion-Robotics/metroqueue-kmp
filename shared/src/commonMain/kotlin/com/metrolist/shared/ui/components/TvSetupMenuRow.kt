/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.tv_setup_menu
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.settings.SettingsNavigationRow
import org.jetbrains.compose.resources.stringResource

/** The account menu's entry for the TV set-up. */
@Composable
fun TvSetupMenuRow(onClick: () -> Unit) {
    SettingsNavigationRow(
        title = stringResource(Res.string.tv_setup_menu),
        icon = MetrolistIcons.Outlined.Tv,
        iconSize = 28.dp,
        iconTint = MaterialTheme.colorScheme.primary,
        trailingContent = null,
        first = true,
        last = true,
        onClick = onClick,
    )
}
