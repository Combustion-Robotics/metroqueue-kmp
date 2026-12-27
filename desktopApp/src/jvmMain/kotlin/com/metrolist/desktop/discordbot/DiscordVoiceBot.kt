package com.metrolist.desktop.discordbot

import androidx.compose.runtime.snapshotFlow
import com.metrolist.desktop.state.playback.PlayerState
import com.metrolist.shared.discord.DiscordVoiceBotState
import com.metrolist.shared.discord.DiscordVoiceBotStatus
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val TAG = "DiscordVoiceBot"
private val FIRST_RETRY_DELAY = 5.seconds
private val MAX_RETRY_DELAY = 5.minutes

/** Keeps the user's own Discord bot online while it is enabled. The bot only plays along; playback is controlled in the app. */
object DiscordVoiceBot {
    private val _state = MutableStateFlow(DiscordVoiceBotState())
    val state: StateFlow<DiscordVoiceBotState> = _state.asStateFlow()

    suspend fun run() =
        withContext(Dispatchers.IO) {
            combine(
                snapshotFlow { Settings.shared.discordVoiceBotToken.takeIf { Settings.shared.discordVoiceBotEnabled } },
                PlaybackNetworkStateStore.blocked,
            ) { token, blocked -> token?.takeUnless { blocked || it.isBlank() } }
                .distinctUntilChanged()
                // Waits for the previous session to end, because Discord allows one per token.
                .collectLatest { token ->
                    _state.value = DiscordVoiceBotState()
                    if (token != null) stayOnline(token)
                }
        }

    private suspend fun stayOnline(token: String) {
        var retryDelay = FIRST_RETRY_DELAY
        while (true) {
            _state.value = DiscordVoiceBotState(DiscordVoiceBotStatus.CONNECTING)
            PlaybackNetworkStateStore.state.first { it.connected }
            val session = DiscordVoiceBotSession(token, _state) { PlayerState.currentTrack to PlayerState.isPlaying }
            val end = session.run()
            Logger.w(TAG, "Session ended: ${end.status}", end.cause)
            _state.value = DiscordVoiceBotState(end.status)
            // Only a new token or another computer can fix the other two.
            if (end.status != DiscordVoiceBotStatus.CONNECTION_FAILED) return
            if (end.wasOnline) retryDelay = FIRST_RETRY_DELAY
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_DELAY)
        }
    }
}
