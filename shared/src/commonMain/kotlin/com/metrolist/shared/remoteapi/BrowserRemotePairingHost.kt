/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.remoteapi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.browser_remote_pair_message
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.device_connect_pair_code_accessibility
import com.metrolist.shared.generated.resources.device_connect_pair_title
import com.metrolist.shared.ui.components.AlertDialog
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Shows the code a browser asked for. Every app window hosts it once. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BrowserRemotePairingHost(pairing: BrowserRemotePairing = BrowserRemotePairing.shared) {
    val current by pairing.prompt.collectAsState()
    val prompt = current ?: return
    LaunchedEffect(prompt) {
        delay(prompt.remaining)
        pairing.dismiss(prompt)
    }
    AlertDialog(
        // A tap beside the dialog must not throw away a code that is being typed into the browser.
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.device_connect_pair_title, prompt.browserName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.browser_remote_pair_message))
                val description = stringResource(Res.string.device_connect_pair_code_accessibility, prompt.code.toList().joinToString(" "))
                Text(
                    prompt.code.chunked(3).joinToString(" "),
                    modifier = Modifier.clearAndSetSemantics { contentDescription = description },
                    style = MaterialTheme.typography.displaySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { pairing.dismiss(prompt) }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
