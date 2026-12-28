/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.ui.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import com.metrolist.android.App
import com.metrolist.android.deviceconnect.TvLinkService
import com.metrolist.android.utils.isAndroidTv
import com.metrolist.android.utils.startActivitySafely
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.settings.Settings

/** The set-up page of a TV replaces Metrolist's onboarding and also offers the sign-in later. */
internal object TvSetup {
    fun isNeeded(context: Context): Boolean = context.isAndroidTv() && !Settings.shared.tvSetupComplete && !AuthManager().isLoggedIn

    /** Turns on what the set-up page needs, which onboarding would do after its last page. */
    fun prepare(activity: Activity) {
        val app = activity.application as App
        if (!activity.isAndroidTv() || app.onboardingManager.isComplete) return
        // Music continues when the user leaves the app, because the phone keeps controlling the TV.
        Settings.shared.stopMusicOnTaskClear = false
        app.completeOnboarding(sendCrashReports = false)
    }

    fun complete() {
        Settings.shared.tvSetupComplete = true
    }

    fun reopen(context: Context) {
        Settings.shared.tvSetupComplete = false
        context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ?.let(context::startActivitySafely)
    }
}

/** Starts or stops the background link of a TV while the app is on screen, which Android requires for the start. */
@Composable
internal fun KeepTvLink() {
    val context = LocalContext.current.applicationContext
    val isTv = remember { context.isAndroidTv() }
    if (!isTv) return
    val enabled = Settings.shared.deviceConnectEnabled
    LifecycleStartEffect(enabled) {
        TvLinkService.setEnabled(context, enabled)
        onStopOrDispose { }
    }
}
