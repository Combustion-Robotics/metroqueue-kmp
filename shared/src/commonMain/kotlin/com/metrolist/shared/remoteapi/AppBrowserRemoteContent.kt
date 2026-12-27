/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.remoteapi

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.intl.Locale
import coil3.PlatformContext
import com.metrolist.shared.api.withThumbnailSize
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.theme.artworkSeedColor
import com.metrolist.shared.ui.theme.resolveThemeSeedColor
import com.metrolist.shared.ui.theme.themeColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.compose.resources.getString
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/** Reads the page, playback and colors from the running app. */
internal class AppBrowserRemoteContent(
    private val playback: PlaybackController,
    private val context: PlatformContext,
) : BrowserRemoteContent {
    override suspend fun page(): ApiResponse {
        val nonce = DeviceCrypto.secureRandomBytes(NONCE_BYTES).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        val strings = JsonObject(PAGE_STRINGS.mapValues { (_, resource) -> JsonPrimitive(getString(resource)) })
        val html =
            Res
                .readBytes(PAGE_FILE)
                .decodeToString()
                .replace("{{nonce}}", nonce)
                .replace("{{language}}", Locale.current.toLanguageTag())
                // A "<" could end the script element that holds the JSON.
                .replace("{{strings}}", strings.toString().replace("<", "\\u003c"))
        return ApiResponse(
            status = 200,
            body = html,
            contentType = "text/html; charset=utf-8",
            headers =
                mapOf(
                    "Cache-Control" to "no-store",
                    "Content-Security-Policy" to
                        "default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; img-src https: data:; " +
                        "connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
                    "Referrer-Policy" to "no-referrer",
                    "X-Content-Type-Options" to "nosniff",
                ),
        )
    }

    override suspend fun awaitPlayback(known: KnownPlayback?): JsonElement =
        withContext(Dispatchers.Main) {
            val started = TimeSource.Monotonic.markNow()
            coroutineScope {
                // Android only updates the playback state while something collects it.
                val collector = launch { playback.state.collect {} }
                if (known == null) {
                    delay(SETTLE_MS)
                } else {
                    withTimeoutOrNull(WAIT_MS) {
                        combine(playback.state, playback.playbackVolume ?: flowOf(0f)) { _, _ -> read() }.first { current ->
                            current.revision != known.revision ||
                                abs(current.positionMs - known.positionMs - current.advanceMs(started.elapsedNow().inWholeMilliseconds)) >
                                POSITION_TOLERANCE_MS
                        }
                        // A song change arrives as several updates.
                        delay(COALESCE_MS)
                    }
                }
                read().toJson().also { collector.cancel() }
            }
        }

    private class Snapshot(
        val song: SongItem?,
        val isPlaying: Boolean,
        val isAdvancing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val speed: Float,
        val isShuffled: Boolean,
        val repeat: String,
        val volume: Int?,
        val queueIndex: Int,
        val queueTitle: String?,
        val queueRevision: String,
    ) {
        // Everything except the position, which the page moves on by itself.
        val revision =
            listOf(
                song?.id,
                song?.title,
                isPlaying,
                isAdvancing,
                durationMs,
                speed,
                isShuffled,
                repeat,
                volume,
                queueIndex,
                queueTitle,
                queueRevision,
            ).hashCode().toString()

        fun advanceMs(elapsedMs: Long): Long = if (isAdvancing) (elapsedMs * speed).toLong() else 0L

        fun toJson(): JsonObject =
            buildJsonObject {
                put("revision", revision)
                put("queue_revision", queueRevision)
                put("queue_index", queueIndex)
                queueTitle?.let { put("queue_title", it) }
                song?.let {
                    put(
                        "song",
                        buildJsonObject {
                            putSong(it)
                            putArtwork(it, PLAYER_ARTWORK_SIZE)
                        },
                    )
                }
                put("playing", isPlaying)
                put("advancing", isAdvancing)
                put("position_ms", positionMs)
                put("duration_ms", durationMs)
                put("speed", speed)
                put("shuffle", isShuffled)
                put("repeat", repeat)
                volume?.let { put("volume", it) }
            }
    }

    // Only used on the main thread. Reading a long queue again for every position update would be slow.
    private var revisedQueue: List<SongItem>? = null
    private var queueRevision = ""

    private fun read(): Snapshot {
        val state = playback.state.value
        val cast = state.castState.takeIf { it.isConnected }
        if (state.queue !== revisedQueue) {
            revisedQueue = state.queue
            queueRevision =
                playback
                    .currentQueueState()
                    .entries
                    .map { Triple(it.key, it.song.id, it.song.queueSourceTitle) }
                    .hashCode()
                    .toString()
        }
        return Snapshot(
            song = state.currentSong,
            isPlaying = cast?.isPlaying ?: playback.wantsPlayback,
            isAdvancing = cast?.isActivelyPlaying ?: (state.isPlaying && !state.isLoading),
            positionMs = cast?.positionMs ?: playback.currentPositionMs(),
            durationMs = cast?.durationMs ?: state.durationMs,
            speed = if (cast == null) state.playbackSpeed else 1f,
            isShuffled = state.isShuffled,
            repeat = state.repeatMode.name.lowercase(),
            volume = playback.playbackVolume?.let { (it.value * 100).roundToInt() },
            queueIndex = state.currentQueueIndex,
            queueTitle = state.queueTitle ?: state.currentSong?.queuePlaylist?.name,
            queueRevision = queueRevision,
        )
    }

    override suspend fun theme(): JsonElement {
        val settings = Settings.shared
        val artwork =
            withContext(Dispatchers.Main) {
                playback.currentQueueState().let {
                    it.entries
                        .getOrNull(it.currentIndex)
                        ?.song
                        ?.thumbnail
                }
            }?.takeIf { settings.materialYouEnabled && settings.dynamicTheme }
        val artworkSeed = artwork?.let { artworkSeedColor(context, it) }
        val seed =
            resolveThemeSeedColor(
                materialYouEnabled = settings.materialYouEnabled,
                songArtworkColorsEnabled = settings.dynamicTheme,
                selectedThemeColor = settings.selectedThemeColor,
                artworkSeedColor = artworkSeed,
            )
        return withContext(Dispatchers.Default) {
            fun scheme(isDark: Boolean) = themeColorScheme(seed, isDark, settings.themePaletteStyle, seedFromArtwork = artworkSeed != null)
            buildJsonObject {
                put("light", scheme(false).toJson())
                put("dark", scheme(true).toJson())
            }
        }
    }

    private fun ColorScheme.toJson(): JsonObject =
        buildJsonObject {
            mapOf(
                "primary" to primary,
                "on-primary" to onPrimary,
                "secondary-container" to secondaryContainer,
                "on-secondary-container" to onSecondaryContainer,
                "surface" to surface,
                "surface-container" to surfaceContainer,
                "surface-container-high" to surfaceContainerHigh,
                "surface-container-highest" to surfaceContainerHighest,
                "on-surface" to onSurface,
                "on-surface-variant" to onSurfaceVariant,
                "outline" to outline,
                "outline-variant" to outlineVariant,
                "inverse-surface" to inverseSurface,
                "inverse-on-surface" to inverseOnSurface,
            ).forEach { (role, color) -> put(role, color.toCss()) }
        }

    private fun Color.toCss(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

    private companion object {
        const val PAGE_FILE = "files/remote/index.html"
        const val NONCE_BYTES = 16
        const val PLAYER_ARTWORK_SIZE = 720

        // Below the 45 seconds after which the HTTP engine closes a quiet connection.
        const val WAIT_MS = 25_000L
        const val SETTLE_MS = 300L
        const val COALESCE_MS = 100L
        const val POSITION_TOLERANCE_MS = 1_500L

        val PAGE_STRINGS =
            mapOf(
                "app_name" to Res.string.app_name,
                "title" to Res.string.browser_remote,
                "nothing_playing" to Res.string.browser_remote_nothing_playing,
                "nothing_playing_hint" to Res.string.browser_remote_nothing_playing_hint,
                "shuffle" to Res.string.shuffle,
                "repeat_off" to Res.string.repeat_mode_off,
                "repeat_one" to Res.string.repeat_mode_one,
                "repeat_all" to Res.string.repeat_mode_all,
                "previous" to Res.string.previous,
                "next" to Res.string.next,
                "play" to Res.string.play,
                "pause" to Res.string.pause,
                "seek" to Res.string.browser_remote_seek,
                "volume" to Res.string.volume,
                "queue" to Res.string.queue,
                "queue_empty" to Res.string.browser_remote_queue_empty,
                "clear_queue" to Res.string.browser_remote_clear_queue,
                "clear_queue_message" to Res.string.browser_remote_clear_queue_message,
                "cancel" to Res.string.cancel,
                "now_playing" to Res.string.now_playing,
                "next_in_queue" to Res.string.browser_remote_next_in_queue,
                "next_from" to Res.string.browser_remote_next_from,
                "up_next" to Res.string.up_next,
                "move_up" to Res.string.move_up,
                "move_down" to Res.string.move_down,
                "remove" to Res.string.remove,
                "search" to Res.string.search,
                "search_songs" to Res.string.search_songs,
                "search_hint" to Res.string.browser_remote_search_hint,
                "searching" to Res.string.browser_remote_searching,
                "no_results" to Res.string.search_no_results,
                "search_failed" to Res.string.browser_remote_search_failed,
                "play_next" to Res.string.play_next,
                "add_to_queue" to Res.string.add_to_queue,
                "added" to Res.string.browser_remote_added,
                "failed" to Res.string.browser_remote_failed,
                "unreachable" to Res.string.browser_remote_unreachable,
                "pair_title" to Res.string.browser_remote_pair,
                "enter_code" to Res.string.browser_remote_enter_code,
                "code" to Res.string.sendspin_code,
                "connect" to Res.string.connect,
                "new_code" to Res.string.browser_remote_new_code,
                "wrong_code" to Res.string.browser_remote_wrong_code,
                "code_expired" to Res.string.browser_remote_code_expired,
                "too_many_tries" to Res.string.browser_remote_too_many_tries,
                "too_many_clients" to Res.string.browser_remote_too_many_clients,
            )
    }
}
