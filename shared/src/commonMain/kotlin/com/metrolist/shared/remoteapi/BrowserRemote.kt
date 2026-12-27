/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.remoteapi

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** What the page needs besides the operations of the API. */
interface BrowserRemoteContent {
    suspend fun page(): ApiResponse

    /** Waits until playback differs from what the page shows, and returns the current playback. */
    suspend fun awaitPlayback(known: KnownPlayback?): JsonElement

    /** The app's colors for the current song. */
    suspend fun theme(): JsonElement
}

/** The playback a page already shows, with the position it shows now. */
class KnownPlayback(
    val revision: String,
    val positionMs: Long,
)

/**
 * A web page that controls playback, served next to the API. The page and pairing need no token, so they only answer
 * devices on the local network. A paired browser is an API client that can run no more than [OPERATIONS].
 */
class BrowserRemote(
    private val content: BrowserRemoteContent,
    private val pairing: BrowserRemotePairing,
    private val clients: ApiClientStore,
    private val enabled: () -> Boolean,
) {
    /**
     * Whether a request that names its web page comes from this remote. Another site cannot pass as it: its address is a
     * public name, also when that name resolves to this device.
     */
    fun isOwnPage(request: ApiRequest): Boolean {
        val host = request.host ?: return false
        return enabled() && isLocalHost(host) && request.origin == "http://$host"
    }

    fun allows(
        client: ApiClient,
        operation: String,
    ): Boolean = !client.isBrowser || (enabled() && operation in OPERATIONS)

    /** Answers the requests of a browser that has no token yet, or returns null for any other request. */
    suspend fun handleUnpaired(
        path: String,
        request: ApiRequest,
    ): ApiResponse? {
        if (path != "" && path != PAIR_START_PATH && path != PAIR_FINISH_PATH) return null
        if (!enabled()) return null
        if (!request.fromLocalNetwork || request.host?.let(::isLocalHost) != true) return ApiResponse(HttpStatusCode.Forbidden.value)
        if (path == "") return if (request.method == "GET") content.page() else ApiResponse(HttpStatusCode.MethodNotAllowed.value)
        if (request.method != "POST") return ApiResponse(HttpStatusCode.MethodNotAllowed.value)
        val body = request.readBody() ?: return ApiResponse(HttpStatusCode.PayloadTooLarge.value)
        val arguments = parse(body) ?: return ApiResponse(HttpStatusCode.BadRequest.value)
        return if (path == PAIR_START_PATH) startPairing(arguments) else finishPairing(arguments)
    }

    /** Answers the page's own requests of an authorised client, or returns null for any other request. */
    suspend fun handlePaired(
        path: String,
        request: ApiRequest,
    ): ApiResponse? {
        if (path != PLAYBACK_PATH && path != THEME_PATH) return null
        if (!enabled()) return null
        if (request.method != "POST") return ApiResponse(HttpStatusCode.MethodNotAllowed.value)
        if (path == THEME_PATH) return ApiResponse(HttpStatusCode.OK.value, content.theme().toString())
        val body = request.readBody() ?: return ApiResponse(HttpStatusCode.PayloadTooLarge.value)
        val arguments = parse(body) ?: return ApiResponse(HttpStatusCode.BadRequest.value)
        val revision = arguments.string("revision")
        val positionMs = (arguments["position_ms"] as? JsonPrimitive)?.longOrNull
        val known = if (revision != null && positionMs != null) KnownPlayback(revision, positionMs) else null
        val playback = content.awaitPlayback(known)
        // The client may have been revoked while the request was waiting.
        if (clients.authenticate(request.authorization) == null) return ApiResponse(HttpStatusCode.Unauthorized.value)
        return ApiResponse(HttpStatusCode.OK.value, playback.toString())
    }

    private suspend fun startPairing(arguments: JsonObject): ApiResponse {
        val name =
            arguments
                .string("name")
                ?.filterNot(Char::isISOControl)
                ?.trim()
                ?.take(ApiClientStore.MAX_NAME_LENGTH)
                ?.ifEmpty { null }
                ?: return ApiResponse(HttpStatusCode.BadRequest.value)
        return ApiResponse((if (pairing.start(name)) HttpStatusCode.NoContent else HttpStatusCode.TooManyRequests).value)
    }

    private suspend fun finishPairing(arguments: JsonObject): ApiResponse {
        val code = arguments.string("code") ?: return ApiResponse(HttpStatusCode.BadRequest.value)
        return when (val result = pairing.finish(code, clients)) {
            is BrowserRemotePairing.Result.Paired -> {
                ApiResponse(
                    HttpStatusCode.OK.value,
                    buildJsonObject { put("token", result.token) }.toString(),
                )
            }

            BrowserRemotePairing.Result.WrongCode -> {
                ApiResponse(HttpStatusCode.BadRequest.value)
            }

            BrowserRemotePairing.Result.Expired -> {
                ApiResponse(HttpStatusCode.Gone.value)
            }

            BrowserRemotePairing.Result.Locked -> {
                ApiResponse(HttpStatusCode.TooManyRequests.value)
            }

            BrowserRemotePairing.Result.TooManyClients -> {
                ApiResponse(HttpStatusCode.Conflict.value)
            }
        }
    }

    private fun parse(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject

    // Public DNS cannot serve these names, so a site cannot point one of its own at this device.
    private fun isLocalHost(host: String): Boolean {
        val name = host.replace(PORT_SUFFIX, "").lowercase()
        return name == "localhost" || name.endsWith(".local") || IPV4.matches(name)
    }

    companion object {
        const val PAIR_START_PATH = "/remote/pair/start"
        const val PAIR_FINISH_PATH = "/remote/pair/finish"
        const val PLAYBACK_PATH = "/remote/playback"
        const val THEME_PATH = "/remote/theme"

        /** Nothing here can change the library, playlists, downloads or settings. */
        val OPERATIONS =
            setOf(
                "add_to_queue",
                "clear_queue",
                "get_queue",
                "move_in_queue",
                "play",
                "play_from_queue",
                "playback_control",
                "remove_from_queue",
                "search_songs",
                "set_playback",
            )
        private val PORT_SUFFIX = Regex(":\\d+$")
        private val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")
    }
}
