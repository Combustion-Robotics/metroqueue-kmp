package com.metrolist.desktop.discordbot

import com.metrolist.shared.playback.ffmpeg.MIRROR_CHANNELS
import com.metrolist.shared.playback.ffmpeg.MIRROR_SAMPLE_RATE
import com.metrolist.shared.playback.ffmpeg.PlaybackMirror
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal
import net.dv8tion.jda.api.audio.AudioSendHandler
import java.nio.ByteBuffer

private const val FRAME_SIZE = MIRROR_SAMPLE_RATE / 50
private const val BITRATE = 128_000
private const val MAX_PACKET_BYTES = 1_276

// Discord asks for five frames of silence when audio stops, so that listeners do not hear the last frame stretched.
private const val SILENCE_FRAMES = 5
private val opusSilence = byteArrayOf(0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte())

/** Sends the player's output to one voice channel as 20 ms Opus packets. JDA calls it from that connection's audio thread. */
internal class PlaybackSendHandler :
    AudioSendHandler,
    AutoCloseable {
    private val playback = PlaybackMirror.open()
    private val encoder =
        OpusEncoder(MIRROR_SAMPLE_RATE, MIRROR_CHANNELS, OpusApplication.OPUS_APPLICATION_AUDIO).apply {
            bitrate = BITRATE
            signalType = OpusSignal.OPUS_SIGNAL_MUSIC
        }
    private val samples = ShortArray(FRAME_SIZE * MIRROR_CHANNELS)
    private val packet = ByteArray(MAX_PACKET_BYTES)

    private var silentFrames = 0

    override fun canProvide(): Boolean {
        silentFrames = if (playback.read(samples)) 0 else minOf(silentFrames + 1, SILENCE_FRAMES + 1)
        return silentFrames <= SILENCE_FRAMES
    }

    override fun provide20MsAudio(): ByteBuffer {
        if (silentFrames > 0) return ByteBuffer.wrap(opusSilence)
        val length = encoder.encode(samples, 0, FRAME_SIZE, packet, 0, packet.size)
        return ByteBuffer.wrap(packet, 0, length)
    }

    override fun isOpus(): Boolean = true

    override fun close() = playback.close()
}
