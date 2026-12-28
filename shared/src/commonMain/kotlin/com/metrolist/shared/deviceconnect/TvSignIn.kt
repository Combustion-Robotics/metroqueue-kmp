/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect

import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.auth.requestDelegatedSessionResolution
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The login that a signed-in device sends to a paired TV without an account. Not a data class, so logs never show it. */
@Serializable
class TvSignInPayload(
    val cookie: String,
    val visitorData: String,
    val dataSyncId: String,
    val authUser: String,
) {
    internal val identity: AccountIdentitySnapshot get() = AccountIdentity.derive(cookie, dataSyncId)

    companion object {
        fun ofCurrentAccount(): TvSignInPayload = AuthManager().run { TvSignInPayload(innerTubeCookie, visitorData, dataSyncId, authUser) }
    }
}

@Serializable
data class TvSignInResultPayload(
    val accepted: Boolean,
)

enum class TvSignInState {
    SENDING,
    DONE,
    FAILED,
}

fun interface TvSignInHandler {
    /** Checks [login], calls [beforeSave] when it is valid, then saves it. */
    suspend fun signIn(
        login: TvSignInPayload,
        beforeSave: suspend () -> Unit,
    )
}

/** Checks the login with YouTube and saves it on this device. */
object YouTubeTvSignIn : TvSignInHandler {
    override suspend fun signIn(
        login: TvSignInPayload,
        beforeSave: suspend () -> Unit,
    ) {
        val authManager = AuthManager()
        val account =
            withContext(Dispatchers.IO) {
                authManager.fetchAccountInfo(login.cookie, login.visitorData, login.dataSyncId, login.authUser)
            } ?: return
        beforeSave()
        withContext(Dispatchers.IO) {
            authManager.saveCredentials(login.cookie, login.visitorData, login.dataSyncId, account, login.authUser)
        }
        GlobalYouTubeRepository.instance.lastAccountInfo = account
        requestDelegatedSessionResolution()
    }
}
