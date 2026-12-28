/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.deviceconnect

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.metrolist.android.App
import com.metrolist.android.MainActivity
import com.metrolist.android.R
import com.metrolist.android.playback.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** Keeps Device Connect and the player of a TV running after the user leaves the app, so a paired phone can start music. */
class TvLinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
        } catch (error: RuntimeException) {
            // Android can refuse this when it restarts the service itself. Opening the app starts it again.
            Timber.w(error, "TV link foreground start failed")
            stopSelf()
            return START_NOT_STICKY
        }
        if (isRunning) return START_STICKY
        isRunning = true
        scope.launch {
            val app = application as App
            app.startup.await()
            app.restoreDeviceConnectIfEnabled()
            // Device Connect plays through the player, so a transfer needs it even when nothing played before.
            GlobalContext.get().get<PlayerConnection>().ensureConnected()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        scope.cancel()
        super.onDestroy()
    }

    private fun notification() =
        NotificationCompat
            .Builder(this, CHANNEL_ID)
            .also {
                NotificationManagerCompat.from(this).createNotificationChannel(
                    NotificationChannelCompat
                        .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                        .setName(getString(R.string.tv_link_channel))
                        .build(),
                )
            }.setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.tv_link_active))
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            ).setOngoing(true)
            .setSilent(true)
            .build()

    companion object {
        private const val CHANNEL_ID = "tv_link"
        private const val NOTIFICATION_ID = 4303

        @Volatile
        var isRunning = false
            private set

        /** Android only allows the start while the app is on screen. */
        fun setEnabled(
            context: Context,
            enabled: Boolean,
        ) {
            val intent = Intent(context, TvLinkService::class.java)
            try {
                if (enabled) ContextCompat.startForegroundService(context, intent) else context.stopService(intent)
            } catch (error: RuntimeException) {
                Timber.w(error, "TV link could not start")
            }
        }
    }
}
