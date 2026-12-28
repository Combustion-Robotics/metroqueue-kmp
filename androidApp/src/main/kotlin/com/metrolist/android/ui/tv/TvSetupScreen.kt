/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.ui.tv

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.metrolist.android.deviceconnect.AndroidDeviceConnect
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.deviceconnect.DeviceConnectManager
import com.metrolist.shared.deviceconnect.TvSignInHandler
import com.metrolist.shared.deviceconnect.TvSignInState
import com.metrolist.shared.deviceconnect.YouTubeTvSignIn
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.approve
import com.metrolist.shared.generated.resources.device_connect_grant_permission
import com.metrolist.shared.generated.resources.device_connect_pair_code_accessibility
import com.metrolist.shared.generated.resources.device_connect_pair_code_message
import com.metrolist.shared.generated.resources.device_connect_permission_needed
import com.metrolist.shared.generated.resources.device_connect_server_failed
import com.metrolist.shared.generated.resources.device_connect_waiting_peer
import com.metrolist.shared.generated.resources.reject
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.tv_setup_code_title
import com.metrolist.shared.generated.resources.tv_setup_confirm_on_phone
import com.metrolist.shared.generated.resources.tv_setup_failed
import com.metrolist.shared.generated.resources.tv_setup_sign_in_here
import com.metrolist.shared.generated.resources.tv_setup_signing_in
import com.metrolist.shared.generated.resources.tv_setup_step_code
import com.metrolist.shared.generated.resources.tv_setup_step_menu
import com.metrolist.shared.generated.resources.tv_setup_step_open
import com.metrolist.shared.generated.resources.tv_setup_title
import com.metrolist.shared.generated.resources.tv_setup_waiting
import com.metrolist.shared.generated.resources.tv_setup_without_account
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.tv.requestFocusWhenReady
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Waits for a phone that pairs with this TV and signs it in. */
@Composable
internal fun TvSetupScreen(onComplete: (signInHere: Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val manager = AndroidDeviceConnect.manager
    val state by manager.state.collectAsState()
    val scope = rememberCoroutineScope()
    val currentOnComplete by rememberUpdatedState(onComplete)
    val requiredPermission = AndroidDeviceConnect.requiredLocalNetworkPermission()
    var permissionGranted by remember { mutableStateOf(AndroidDeviceConnect.canUseLocalNetwork(context)) }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> permissionGranted = granted }
    var signIn by remember { mutableStateOf<TvSignInState?>(null) }

    LaunchedEffect(permissionGranted) { if (permissionGranted) manager.enable(context) }
    DisposableEffect(manager) {
        val handler =
            TvSignInHandler { login, beforeSave ->
                signIn = TvSignInState.SENDING
                try {
                    YouTubeTvSignIn.signIn(login, beforeSave)
                } finally {
                    signIn = if (AuthManager().isLoggedIn) TvSignInState.DONE else TvSignInState.FAILED
                }
            }
        manager.tvSignInHandler = handler
        onDispose { if (manager.tvSignInHandler === handler) manager.tvSignInHandler = null }
    }
    LaunchedEffect(signIn) {
        if (signIn == TvSignInState.DONE) {
            SongLikeState.refreshLikesFromRemoteAsync()
            currentOnComplete(false)
        }
    }

    val request = state.pairingRequests.firstOrNull()
    val needsApproval = request?.requiresApproval == true
    val approveFocus = remember { FocusRequester() }
    val signInFocus = remember { FocusRequester() }
    LaunchedEffect(needsApproval) { (if (needsApproval) approveFocus else signInFocus).requestFocusWhenReady() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1.4f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(stringResource(Res.string.tv_setup_title), style = MaterialTheme.typography.displaySmall)
                Step(1, stringResource(Res.string.tv_setup_step_open))
                Step(2, stringResource(Res.string.tv_setup_step_menu))
                Step(3, stringResource(Res.string.tv_setup_step_code))
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvButton(
                        text = stringResource(Res.string.tv_setup_sign_in_here),
                        modifier = Modifier.focusRequester(signInFocus),
                    ) { onComplete(true) }
                    TvButton(stringResource(Res.string.tv_setup_without_account)) { onComplete(false) }
                }
            }
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = 280.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    val phone = state.peers.firstOrNull { it.state == DeviceConnectManager.PeerState.CONNECTED }
                    when {
                        !permissionGranted && requiredPermission != null -> {
                            StatusText(stringResource(Res.string.device_connect_permission_needed))
                            TvButton(stringResource(Res.string.device_connect_grant_permission)) {
                                permissionLauncher.launch(requiredPermission)
                            }
                        }

                        state.serverFailed -> {
                            StatusText(stringResource(Res.string.device_connect_server_failed))
                            TvButton(stringResource(Res.string.retry)) { scope.launch { manager.enable(context) } }
                        }

                        request != null -> {
                            PairingCode(request)
                            if (needsApproval) {
                                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvButton(stringResource(Res.string.approve), Modifier.focusRequester(approveFocus), primary = true) {
                                        manager.approvePairing(request.requestId)
                                    }
                                    TvButton(stringResource(Res.string.reject)) { manager.rejectPairing(request.requestId) }
                                }
                            }
                        }

                        signIn == TvSignInState.SENDING || signIn == TvSignInState.DONE -> {
                            Working(stringResource(Res.string.tv_setup_signing_in))
                        }

                        signIn == TvSignInState.FAILED -> {
                            StatusText(stringResource(Res.string.tv_setup_failed))
                        }

                        phone != null -> {
                            Working(stringResource(Res.string.tv_setup_confirm_on_phone, phone.name))
                        }

                        else -> {
                            Working(stringResource(Res.string.tv_setup_waiting, state.localDeviceName))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(
    number: Int,
    text: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(Modifier.size(36.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
            Box(contentAlignment = Alignment.Center) { Text(number.toString(), style = MaterialTheme.typography.titleMedium) }
        }
        Text(text, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun ColumnScope.PairingCode(request: DeviceConnectManager.PairingRequest) {
    val name = request.deviceName.ifBlank { request.deviceId }
    val description = stringResource(Res.string.device_connect_pair_code_accessibility, request.sas.toCharArray().joinToString(" "))
    Text(stringResource(Res.string.tv_setup_code_title), style = MaterialTheme.typography.titleMedium)
    Text(
        request.sas.chunked(3).joinToString(" "),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        style = MaterialTheme.typography.displayMedium,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
    )
    StatusText(
        if (request.requiresApproval) {
            stringResource(Res.string.device_connect_pair_code_message, name)
        } else {
            stringResource(Res.string.device_connect_waiting_peer)
        },
    )
}

@Composable
private fun ColumnScope.Working(text: String) {
    ContainedLoadingIndicator(Modifier.size(48.dp))
    StatusText(text)
}

@Composable
private fun StatusText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    if (primary) {
        Button(onClick, modifier = modifier, shapes = ButtonDefaults.shapes()) { Text(text) }
    } else {
        FilledTonalButton(onClick, modifier = modifier, shapes = ButtonDefaults.shapes()) { Text(text) }
    }
}
