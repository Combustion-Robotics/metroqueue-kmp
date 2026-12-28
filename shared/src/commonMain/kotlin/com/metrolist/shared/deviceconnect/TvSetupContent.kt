/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.device_connect_discovery_failed
import com.metrolist.shared.generated.resources.device_connect_grant_permission
import com.metrolist.shared.generated.resources.device_connect_permission_needed
import com.metrolist.shared.generated.resources.device_connect_server_failed
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.tv_setup_failed
import com.metrolist.shared.generated.resources.tv_setup_menu
import com.metrolist.shared.generated.resources.tv_setup_offline
import com.metrolist.shared.generated.resources.tv_setup_phone_signed_out
import com.metrolist.shared.generated.resources.tv_setup_ready
import com.metrolist.shared.generated.resources.tv_setup_searching
import com.metrolist.shared.generated.resources.tv_setup_sign_in
import com.metrolist.shared.generated.resources.tv_setup_sign_in_message
import com.metrolist.shared.generated.resources.tv_setup_signing_in
import com.metrolist.shared.generated.resources.tv_setup_start
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

/** The phone's side of the TV set-up. The pairing code itself shows in the app's pairing dialog. */
@Composable
fun TvSetupContent(
    state: DeviceConnectManager.State,
    signIns: Map<String, TvSignInState>,
    permissionRequired: Boolean,
    onRequestPermission: () -> Unit,
    onSetUp: (deviceId: String) -> Unit,
    onSignIn: (deviceId: String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tvs = state.peers.filter { it.deviceType == DeviceConnectDeviceType.ANDROID_TV }
    val offlineTvs =
        state.pairedDevices.filter { paired ->
            paired.deviceType == DeviceConnectDeviceType.ANDROID_TV && tvs.none { it.id == paired.deviceId }
        }
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(Res.string.tv_setup_menu), style = MaterialTheme.typography.headlineSmall)
        when {
            !AuthManager().isLoggedIn -> {
                Text(stringResource(Res.string.tv_setup_phone_signed_out))
            }

            permissionRequired -> {
                Text(stringResource(Res.string.device_connect_permission_needed))
                ActionButton(stringResource(Res.string.device_connect_grant_permission), onRequestPermission)
            }

            state.serverFailed || state.discoveryFailed -> {
                Text(
                    stringResource(
                        if (state.serverFailed) Res.string.device_connect_server_failed else Res.string.device_connect_discovery_failed,
                    ),
                )
                ActionButton(stringResource(Res.string.retry), onRetry)
            }

            else -> {
                tvs.forEach { tv ->
                    TvCard(tv.name.ifBlank { tv.id }) {
                        TvStatus(state, tv, signIns[tv.id], onSetUp, onSignIn)
                    }
                }
                offlineTvs.forEach { tv ->
                    TvCard(tv.deviceName.ifBlank { tv.deviceId }) { Text(stringResource(Res.string.tv_setup_offline)) }
                }
                if (tvs.isEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        ContainedLoadingIndicator(Modifier.size(40.dp))
                        Text(stringResource(Res.string.tv_setup_searching))
                    }
                }
            }
        }
    }
}

@Composable
private fun TvStatus(
    state: DeviceConnectManager.State,
    tv: DeviceConnectManager.PeerDevice,
    signIn: TvSignInState?,
    onSetUp: (deviceId: String) -> Unit,
    onSignIn: (deviceId: String) -> Unit,
) {
    val isConnected = tv.state == DeviceConnectManager.PeerState.CONNECTED
    val pairingRequest = state.pairingRequests.firstOrNull { it.deviceId == tv.id }
    when {
        isConnected && !tv.isSignedOutTv -> {
            Text(stringResource(Res.string.tv_setup_ready))
        }

        signIn == TvSignInState.SENDING || (signIn == TvSignInState.DONE && !isConnected && pairingRequest == null) -> {
            Text(stringResource(Res.string.tv_setup_signing_in))
        }

        isConnected -> {
            if (signIn == TvSignInState.FAILED) {
                Text(stringResource(Res.string.tv_setup_failed), color = MaterialTheme.colorScheme.error)
            }
            val authManager = AuthManager()
            val account = authManager.accountName.ifBlank { authManager.accountEmail.ifBlank { authManager.accountChannelHandle } }
            Text(stringResource(Res.string.tv_setup_sign_in_message, tv.name.ifBlank { tv.id }, account))
            ActionButton(stringResource(Res.string.tv_setup_sign_in)) { onSignIn(tv.id) }
        }

        pairingRequest != null ||
            tv.state == DeviceConnectManager.PeerState.CONNECTING ||
            tv.state == DeviceConnectManager.PeerState.HANDSHAKING -> {
            Text(deviceConnectPeerStatus(tv, isPaired = false, pairingRequest, showConnected = true, showAvailable = false))
        }

        else -> {
            if (tv.state != DeviceConnectManager.PeerState.DISCOVERED && tv.state != DeviceConnectManager.PeerState.DISCONNECTED) {
                Text(deviceConnectPeerStatus(tv, isPaired = false, pairingRequest = null, showConnected = true, showAvailable = false))
            }
            ActionButton(stringResource(Res.string.tv_setup_start)) { onSetUp(tv.id) }
        }
    }
}

@Composable
private fun TvCard(
    name: String,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MetrolistIcons.Outlined.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(name, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionButton(
    text: String,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes()) { Text(text) }
}
