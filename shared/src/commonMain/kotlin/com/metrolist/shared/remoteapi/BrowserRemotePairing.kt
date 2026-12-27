/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.remoteapi

import com.metrolist.shared.deviceconnect.DeviceCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Lets a browser become a client without typing a token. The browser asks to pair, the app shows a short-lived code,
 * and the browser gets its token when it sends that code back. A code has few digits, so attempts are limited.
 */
class BrowserRemotePairing(
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    class Prompt internal constructor(
        val code: String,
        val browserName: String,
        internal val expiresAt: TimeMark,
    ) {
        val remaining get() = -expiresAt.elapsedNow()
    }

    sealed interface Result {
        class Paired(
            val token: String,
        ) : Result

        data object WrongCode : Result

        data object Expired : Result

        data object Locked : Result

        data object TooManyClients : Result
    }

    private val mutex = Mutex()
    private val starts = ArrayDeque<TimeMark>()
    private val failures = ArrayDeque<TimeMark>()
    private var attemptsLeft = 0
    private var lockedUntil: TimeMark? = null

    private val _prompt = MutableStateFlow<Prompt?>(null)

    /** The code the app has to show, or null while no browser is pairing. */
    val prompt: StateFlow<Prompt?> = _prompt.asStateFlow()

    /** Shows a new code. Returns false when browsers asked too often or guessed too many codes. */
    suspend fun start(browserName: String): Boolean =
        mutex.withLock {
            starts.dropOlderThan(START_WINDOW)
            if (isLocked() || starts.size >= MAX_STARTS_PER_WINDOW) return false
            starts.addLast(timeSource.markNow())
            attemptsLeft = MAX_ATTEMPTS_PER_CODE
            _prompt.value = Prompt(randomCode(), browserName, timeSource.markNow() + CODE_LIFETIME)
            true
        }

    /** Checks [code] and adds the browser to [clients] when it is right. */
    suspend fun finish(
        code: String,
        clients: ApiClientStore,
    ): Result =
        mutex.withLock {
            if (isLocked()) return Result.Locked
            val current = _prompt.value ?: return Result.Expired
            if (current.expiresAt.hasPassedNow()) {
                dismiss(current)
                return Result.Expired
            }
            if (code != current.code) return rejectAttempt(current)
            // The user can dismiss the code while the browser sends it. Then it no longer counts.
            if (!_prompt.compareAndSet(current, null)) return Result.Expired
            clients.add(current.browserName, isBrowser = true)?.let { Result.Paired(it.token) } ?: Result.TooManyClients
        }

    fun dismiss(prompt: Prompt) {
        _prompt.compareAndSet(prompt, null)
    }

    private fun rejectAttempt(current: Prompt): Result {
        failures.dropOlderThan(FAILURE_WINDOW)
        failures.addLast(timeSource.markNow())
        attemptsLeft--
        if (failures.size >= MAX_FAILURES_PER_WINDOW) {
            lockedUntil = timeSource.markNow() + LOCK_DURATION
            failures.clear()
            dismiss(current)
            return Result.Locked
        }
        if (attemptsLeft > 0) return Result.WrongCode
        dismiss(current)
        return Result.Expired
    }

    private fun isLocked(): Boolean = lockedUntil?.hasNotPassedNow() == true

    private fun ArrayDeque<TimeMark>.dropOlderThan(window: Duration) {
        while (isNotEmpty() && first().elapsedNow() > window) removeFirst()
    }

    private fun randomCode(): String {
        val number = DeviceCrypto.secureRandomBytes(Long.SIZE_BYTES).fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xFF) }
        return number.mod(CODE_LIMIT).toString().padStart(CODE_DIGITS, '0')
    }

    companion object {
        /** Shared by the server, which starts a pairing, and the app window, which shows its code. */
        val shared = BrowserRemotePairing()

        const val CODE_DIGITS = 6
        private const val CODE_LIMIT = 1_000_000L
        private const val MAX_STARTS_PER_WINDOW = 3
        private const val MAX_ATTEMPTS_PER_CODE = 5
        private const val MAX_FAILURES_PER_WINDOW = 10
        private val CODE_LIFETIME = 2.minutes
        private val START_WINDOW = 1.minutes
        private val FAILURE_WINDOW = 10.minutes
        private val LOCK_DURATION = 5.minutes
    }
}
