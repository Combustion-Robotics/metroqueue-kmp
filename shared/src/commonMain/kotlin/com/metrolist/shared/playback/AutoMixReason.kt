package com.metrolist.shared.playback

/** Why [autoMixSpec] chose the kind of blend it did, for the transition editor. */
enum class AutoMixReason {
    TEMPOS_MATCH,
    KEYS_CLASH,
    TEMPOS_APART,
    NO_BEAT,
}

/** The reason for [spec], which [autoMixSpec] made for the same pair. */
fun autoMixReason(
    from: MixSong,
    to: MixSong,
    spec: MixingTransitionSpec,
): AutoMixReason {
    val outgoing = from.edge(outgoing = true)
    val incoming = to.edge(outgoing = false)
    val outgoingBpm = outgoing.bpm
    val incomingBpm = incoming.bpm
    return when {
        spec.beatMatch && keysClash(outgoing.keyName, incoming.keyName) -> AutoMixReason.KEYS_CLASH
        spec.beatMatch -> AutoMixReason.TEMPOS_MATCH
        outgoingBpm != null && incomingBpm != null && pulseRatio(outgoingBpm, incomingBpm) == null -> AutoMixReason.TEMPOS_APART
        else -> AutoMixReason.NO_BEAT
    }
}
