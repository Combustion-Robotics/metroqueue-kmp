/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.metrolist.android.deviceconnect.AndroidDeviceConnect
import com.metrolist.android.ui.component.AdaptiveModalBottomSheet
import com.metrolist.shared.deviceconnect.TvSetupContent
import com.metrolist.shared.deviceconnect.TvSignInPayload

/** Finds a TV on the network, pairs with it and signs it in with this phone's account. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSetupSheet(onDismissRequest: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val manager = AndroidDeviceConnect.manager
    val state by manager.state.collectAsState()
    val signIns by manager.tvSignIns.collectAsState()
    val requiredPermission = AndroidDeviceConnect.requiredLocalNetworkPermission()
    var permissionGranted by remember { mutableStateOf(AndroidDeviceConnect.canUseLocalNetwork(context)) }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> permissionGranted = granted }
    LaunchedEffect(permissionGranted) {
        if (!permissionGranted) return@LaunchedEffect
        // A running search may have backed off, so a TV that just started would show up late.
        if (manager.state.value.enabled) manager.rescan() else manager.enable(context)
    }
    AdaptiveModalBottomSheet(onDismissRequest = onDismissRequest) {
        TvSetupContent(
            state = state,
            signIns = signIns,
            onRequestPermission = { requiredPermission?.let(permissionLauncher::launch) },
            permissionRequired = !permissionGranted && requiredPermission != null,
            onSetUp = manager::pair,
            onSignIn = { deviceId -> manager.signInTv(deviceId, TvSignInPayload.ofCurrentAccount()) },
            onRetry = manager::rescan,
        )
    }
}
