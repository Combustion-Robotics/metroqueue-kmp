/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

/** The library requests and answers of one connection. A signed-out TV asks, the device that shares its library answers. */
internal class DeviceConnectLibraryLink(
    private val scope: CoroutineScope,
    private val sendRequest: suspend (LibraryRequestPayload) -> Boolean,
    private val sendChunk: suspend (LibraryChunkPayload) -> Boolean,
) {
    private class Pending(
        val requestId: Long,
    ) {
        val assembler = DeviceConnectPlaybackAssembler()
        val answer = CompletableDeferred<ByteArray?>()
    }

    private val requestMutex = Mutex()
    private var lastRequestId = 0L

    @Volatile private var pending: Pending? = null

    @Volatile private var closed = false
    private var answerJob: Job? = null

    /** Returns null when the other device has no answer or the connection closes. */
    suspend fun request(playlistId: String?): ByteArray? =
        requestMutex.withLock {
            val request = Pending(++lastRequestId)
            pending = request
            try {
                if (closed || !sendRequest(LibraryRequestPayload(request.requestId, playlistId))) return@withLock null
                withTimeoutOrNull(ANSWER_TIMEOUT) { request.answer.await() }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The connection closed while the request was sent.
                null
            } finally {
                pending = null
            }
        }

    /** The other device only asks again once it has an answer or gave up on it, so a new request replaces the old one. */
    fun answer(
        request: LibraryRequestPayload,
        load: suspend (String?) -> ByteArray?,
    ) {
        answerJob?.cancel()
        answerJob =
            scope.launch {
                try {
                    val bytes =
                        try {
                            load(request.playlistId)?.takeIf { it.isNotEmpty() && it.size <= DEVICE_CONNECT_MAX_PLAYBACK_BYTES }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            null
                        }
                    if (bytes == null) {
                        sendChunk(LibraryChunkPayload(request.requestId))
                    } else {
                        // Each chunk is sent on its own, so playback messages get through in between.
                        chunkDeviceConnectPlayback(bytes).all { sendChunk(LibraryChunkPayload(request.requestId, it)) }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // The connection closed. The TV asks again after it reconnects.
                }
            }
    }

    fun onChunk(
        payload: LibraryChunkPayload,
        nowMs: Long,
    ) {
        val request = pending?.takeIf { it.requestId == payload.requestId } ?: return
        if (payload.chunk == null) {
            request.answer.complete(null)
            return
        }
        try {
            request.assembler.accept(payload.chunk, nowMs)?.let(request.answer::complete)
        } catch (_: Exception) {
            request.answer.complete(null)
        }
    }

    fun close() {
        closed = true
        answerJob?.cancel()
        pending?.answer?.complete(null)
    }

    private companion object {
        val ANSWER_TIMEOUT = 60.seconds
    }
}
