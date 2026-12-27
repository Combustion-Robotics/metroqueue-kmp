/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.deviceconnect

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.metrolist.android.MainActivity
import com.metrolist.android.R
import com.metrolist.shared.remoteapi.BrowserRemotePairing
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Shows a pairing code while the app, which shows it in a dialog, is not on screen. */
internal object PairingNotification {
    private const val CHANNEL_ID = "pairing"
    private const val NOTIFICATION_ID = 4302

    private data class Request(
        val id: String,
        val name: String,
        val code: String,
        val message: String,
        val expiresAtEpochMs: Long,
    )

    suspend fun run(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.pairing_requests))
                .build(),
        )
        combine(
            BrowserRemotePairing.shared.prompt,
            AndroidDeviceConnect.manager.state
                .map { state -> state.pairingRequests.firstOrNull { it.requiresApproval && it.sas.isNotBlank() } }
                .distinctUntilChanged(),
            ProcessLifecycleOwner
                .get()
                .lifecycle.currentStateFlow
                .map { it.isAtLeast(Lifecycle.State.STARTED) },
        ) { browser, device, isOnScreen ->
            when {
                isOnScreen -> {
                    null
                }

                browser != null -> {
                    Request(
                        id = "browser:${browser.code}",
                        name = browser.browserName,
                        code = browser.code,
                        message = context.getString(R.string.browser_remote_pair_message),
                        expiresAtEpochMs = System.currentTimeMillis() + browser.remaining.inWholeMilliseconds,
                    )
                }

                device != null -> {
                    val name = device.deviceName.ifBlank { device.deviceId }
                    Request(
                        id = device.requestId,
                        name = name,
                        code = device.sas,
                        message = context.getString(R.string.device_connect_pair_code_message, name),
                        expiresAtEpochMs = device.expiresAtEpochMs,
                    )
                }

                else -> {
                    null
                }
            }
        }.distinctUntilChanged { old, new -> old?.id == new?.id }
            .collectLatest { request ->
                val lifetime = request?.let { it.expiresAtEpochMs - System.currentTimeMillis() } ?: 0L
                if (request != null && lifetime > 0) {
                    manager.notify(NOTIFICATION_ID, build(context, request, lifetime))
                } else {
                    manager.cancel(NOTIFICATION_ID)
                }
            }
    }

    private fun build(
        context: Context,
        request: Request,
        lifetimeMs: Long,
    ) = NotificationCompat
        .Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.pairing_notification_title, request.name, request.code.chunked(3).joinToString(" ")))
        .setContentText(request.message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(request.message))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setTimeoutAfter(lifetimeMs)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        ).setAutoCancel(true)
        .build()
}
