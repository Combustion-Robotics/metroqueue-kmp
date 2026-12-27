/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoPowerStateDidChangeNotification
import platform.Foundation.isLowPowerModeEnabled

@Composable
internal actual fun rememberPowerSaveMode(): Boolean {
    var powerSave by remember { mutableStateOf(NSProcessInfo.processInfo.isLowPowerModeEnabled()) }
    DisposableEffect(Unit) {
        val notifications = NSNotificationCenter.defaultCenter
        val observer =
            notifications.addObserverForName(
                NSProcessInfoPowerStateDidChangeNotification,
                null,
                NSOperationQueue.mainQueue,
            ) { powerSave = NSProcessInfo.processInfo.isLowPowerModeEnabled() }
        onDispose { notifications.removeObserver(observer) }
    }
    return powerSave
}
