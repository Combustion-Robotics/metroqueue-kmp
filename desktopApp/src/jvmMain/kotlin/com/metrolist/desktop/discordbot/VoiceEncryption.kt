package com.metrolist.desktop.discordbot

import moe.kyokobot.libdave.DaveFactory
import moe.kyokobot.libdave.NativeDaveFactory
import moe.kyokobot.libdave.Session
import moe.kyokobot.libdave.callbacks.MLSFailureCallback
import moe.kyokobot.libdave.jda.LDJDADaveSessionFactory
import net.dv8tion.jda.api.audio.dave.DaveSessionFactory

/** Discord's end-to-end encryption for voice. Throws a [RuntimeException] or a [LinkageError] if its library cannot be loaded. */
internal fun voiceEncryption(): DaveSessionFactory {
    NativeDaveFactory.ensureAvailable()
    return LDJDADaveSessionFactory(NamedCallbackFactory(NativeDaveFactory()))
}

private class NamedCallbackFactory(
    private val factory: DaveFactory,
) : DaveFactory by factory {
    override fun createSession(
        context: String,
        authSessionId: String,
        callback: MLSFailureCallback,
    ): Session = factory.createSession(context, authSessionId, NamedMlsFailureCallback(callback))
}

/**
 * Native code calls the callback through JNI. In a GraalVM native image that fails for the lambda that libdave passes, even with
 * reachability metadata, so this class stands in for it.
 */
internal class NamedMlsFailureCallback(
    private val callback: MLSFailureCallback,
) : MLSFailureCallback {
    override fun onFailure(
        source: String,
        reason: String,
    ) = callback.onFailure(source, reason)
}
