package com.metrolist.desktop.discordbot

import com.metrolist.shared.discord.DiscordDefaults
import com.metrolist.shared.discord.DiscordVoiceBotState
import com.metrolist.shared.discord.DiscordVoiceBotStatus
import com.metrolist.shared.discord.DiscordVoiceChannel
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.discord_voice_bot_command_join
import com.metrolist.shared.generated.resources.discord_voice_bot_command_leave
import com.metrolist.shared.generated.resources.discord_voice_bot_command_now_playing
import com.metrolist.shared.generated.resources.discord_voice_bot_join_failed
import com.metrolist.shared.generated.resources.discord_voice_bot_join_voice_first
import com.metrolist.shared.generated.resources.discord_voice_bot_joined
import com.metrolist.shared.generated.resources.discord_voice_bot_left
import com.metrolist.shared.generated.resources.discord_voice_bot_not_in_channel
import com.metrolist.shared.generated.resources.discord_voice_bot_nothing_playing
import com.metrolist.shared.generated.resources.discord_voice_bot_paused
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.Permission
import net.dv8tion.jda.api.audio.AudioModuleConfig
import net.dv8tion.jda.api.audio.dave.DaveSessionFactory
import net.dv8tion.jda.api.audio.hooks.ConnectionStatus
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.entities.MessageEmbed
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel
import net.dv8tion.jda.api.events.guild.GuildLeaveEvent
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.session.ReadyEvent
import net.dv8tion.jda.api.events.session.SessionDisconnectEvent
import net.dv8tion.jda.api.events.session.SessionRecreateEvent
import net.dv8tion.jda.api.events.session.SessionResumeEvent
import net.dv8tion.jda.api.events.session.ShutdownEvent
import net.dv8tion.jda.api.exceptions.InvalidTokenException
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.build.CommandData
import net.dv8tion.jda.api.interactions.commands.build.Commands
import net.dv8tion.jda.api.requests.CloseCode
import net.dv8tion.jda.api.requests.GatewayIntent
import net.dv8tion.jda.api.utils.MemberCachePolicy
import net.dv8tion.jda.api.utils.cache.CacheFlag
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private const val TAG = "DiscordVoiceBot"
private val JOIN_TIMEOUT = 20.seconds
private val SHUTDOWN_TIMEOUT = 3.seconds

private val invitePermissions =
    listOf(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK)

internal class DiscordVoiceBotEnd(
    val status: DiscordVoiceBotStatus,
    val cause: Throwable? = null,
    val wasOnline: Boolean = false,
)

/** One sign-in of the bot. JDA reconnects on its own, so a session ends only when it is cancelled or cannot recover. */
internal class DiscordVoiceBotSession(
    private val token: String,
    private val state: MutableStateFlow<DiscordVoiceBotState>,
    private val nowPlaying: () -> Pair<SongItem?, Boolean>,
) : ListenerAdapter() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = CompletableDeferred<CloseCode?>()
    private val senders = ConcurrentHashMap<Long, PlaybackSendHandler>()

    @Volatile
    private var wasOnline = false

    suspend fun run(): DiscordVoiceBotEnd {
        val encryption =
            try {
                voiceEncryption()
            } catch (error: RuntimeException) {
                return DiscordVoiceBotEnd(DiscordVoiceBotStatus.VOICE_UNAVAILABLE, error)
            } catch (error: LinkageError) {
                return DiscordVoiceBotEnd(DiscordVoiceBotStatus.VOICE_UNAVAILABLE, error)
            }
        var jda: JDA? = null
        return try {
            jda = connect(encryption)
            val code = closed.await()
            DiscordVoiceBotEnd(
                if (code ==
                    CloseCode.AUTHENTICATION_FAILED
                ) {
                    DiscordVoiceBotStatus.TOKEN_REJECTED
                } else {
                    DiscordVoiceBotStatus.CONNECTION_FAILED
                },
                wasOnline = wasOnline,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: InvalidTokenException) {
            DiscordVoiceBotEnd(DiscordVoiceBotStatus.TOKEN_REJECTED, error)
        } catch (error: Exception) {
            DiscordVoiceBotEnd(DiscordVoiceBotStatus.CONNECTION_FAILED, error)
        } finally {
            withContext(NonCancellable) { close(jda) }
        }
    }

    private fun connect(encryption: DaveSessionFactory): JDA =
        JDABuilder
            .createLight(token, listOf(GatewayIntent.GUILD_VOICE_STATES))
            .enableCache(CacheFlag.VOICE_STATE)
            .setMemberCachePolicy(MemberCachePolicy.VOICE)
            .setAudioModuleConfig(AudioModuleConfig().withDaveSessionFactory(encryption))
            .setEnableShutdownHook(false)
            .addEventListeners(this)
            .build()

    private suspend fun close(jda: JDA?) {
        scope.cancel()
        if (jda != null) {
            jda.shutdown()
            withContext(Dispatchers.IO) {
                if (!jda.awaitShutdown(SHUTDOWN_TIMEOUT.toJavaDuration())) jda.shutdownNow()
            }
        }
        senders.values.forEach(PlaybackSendHandler::close)
        senders.clear()
    }

    override fun onReady(event: ReadyEvent) {
        wasOnline = true
        state.value =
            DiscordVoiceBotState(
                DiscordVoiceBotStatus.ONLINE,
                botName = event.jda.selfUser.name,
                inviteUrl = event.jda.setRequiredScopes("applications.commands").getInviteUrl(invitePermissions),
            )
        scope.launch {
            event.jda.updateCommands().addCommands(commands()).queue(null) {
                Logger.w(TAG, "Registering the commands failed", it)
            }
        }
    }

    override fun onSessionDisconnect(event: SessionDisconnectEvent) =
        state.update { it.copy(status = DiscordVoiceBotStatus.CONNECTING, channels = emptyList()) }

    override fun onSessionResume(event: SessionResumeEvent) = reportOnline(event.jda)

    override fun onSessionRecreate(event: SessionRecreateEvent) = reportOnline(event.jda)

    override fun onShutdown(event: ShutdownEvent) {
        val _ = closed.complete(event.closeCode)
    }

    override fun onGuildLeave(event: GuildLeaveEvent) {
        senders.remove(event.guild.idLong)?.close()
        reportOnline(event.jda)
    }

    override fun onGuildVoiceUpdate(event: GuildVoiceUpdateEvent) {
        if (event.member != event.guild.selfMember) return
        // Someone can also disconnect the bot in Discord.
        if (event.channelJoined == null) senders.remove(event.guild.idLong)?.close()
        reportOnline(event.jda)
    }

    override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) {
        scope.launch {
            try {
                when (event.name) {
                    "join" -> join(event)
                    "leave" -> leave(event)
                    "np" -> showSong(event)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Logger.w(TAG, "Answering /${event.name} failed", error)
            }
        }
    }

    private suspend fun join(event: SlashCommandInteractionEvent) {
        val guild = event.guild ?: return
        val channel = event.member?.voiceState?.channel
        if (channel == null) {
            event.answer(getString(Res.string.discord_voice_bot_join_voice_first))
            return
        }
        // Connecting can take longer than the three seconds that Discord waits for an answer.
        event.deferReply(true).queue()
        val answer = if (connect(guild, channel)) Res.string.discord_voice_bot_joined else Res.string.discord_voice_bot_join_failed
        event.hook.editOriginal(getString(answer, channel.asMention)).queue()
    }

    private suspend fun connect(
        guild: Guild,
        channel: AudioChannel,
    ): Boolean {
        val audio = guild.audioManager
        try {
            audio.isSelfDeafened = true
            audio.openAudioConnection(channel)
        } catch (error: RuntimeException) {
            // JDA checks the permissions and the user limit before it connects. An earlier connection stays as it was.
            Logger.w(TAG, "Joining a voice channel was refused", error)
            return false
        }
        val connected =
            withTimeoutOrNull(JOIN_TIMEOUT) {
                // The audio manager names the new channel before Discord has moved the bot, so ask the bot's own voice state.
                while (
                    audio.connectionStatus != ConnectionStatus.CONNECTED ||
                    guild.selfMember.voiceState
                        ?.channel
                        ?.idLong != channel.idLong
                ) {
                    delay(100.milliseconds)
                }
            }
        if (connected == null) {
            leave(guild)
            return false
        }
        // Set only now, because the event of an earlier disconnect can arrive while this connection starts.
        audio.sendingHandler = senders.computeIfAbsent(guild.idLong) { PlaybackSendHandler() }
        reportOnline(guild.jda)
        return true
    }

    private suspend fun leave(event: SlashCommandInteractionEvent) {
        val guild = event.guild ?: return
        val wasConnected = senders.containsKey(guild.idLong)
        leave(guild)
        event.answer(getString(if (wasConnected) Res.string.discord_voice_bot_left else Res.string.discord_voice_bot_not_in_channel))
    }

    private fun leave(guild: Guild) {
        guild.audioManager.closeAudioConnection()
        guild.audioManager.sendingHandler = null
        senders.remove(guild.idLong)?.close()
    }

    private suspend fun showSong(event: SlashCommandInteractionEvent) {
        val (song, playing) = nowPlaying()
        if (song == null) {
            event.answer(getString(Res.string.discord_voice_bot_nothing_playing))
            return
        }
        val artists = song.artists.joinToString { it.name }
        val embed =
            EmbedBuilder()
                .setTitle(
                    song.title.take(MessageEmbed.TITLE_MAX_LENGTH),
                    if (song.isLocal || song.isUploaded) null else DiscordDefaults.YOUTUBE_WATCH_URL + song.id,
                ).setDescription(if (playing) artists else getString(Res.string.discord_voice_bot_paused, artists))
                .setThumbnail(song.thumbnail?.takeIf { it.startsWith("https://") })
                .build()
        event.replyEmbeds(embed).queue()
    }

    private fun reportOnline(jda: JDA) {
        val channels =
            jda.guilds
                .filter { senders.containsKey(it.idLong) }
                .mapNotNull { guild ->
                    guild.selfMember.voiceState
                        ?.channel
                        ?.let { DiscordVoiceChannel(guild.name, it.name) }
                }.sortedWith(compareBy(DiscordVoiceChannel::server, DiscordVoiceChannel::channel))
        state.update { it.copy(status = DiscordVoiceBotStatus.ONLINE, channels = channels) }
    }
}

private fun SlashCommandInteractionEvent.answer(text: String) = reply(text).setEphemeral(true).queue()

private suspend fun commands(): List<CommandData> =
    listOf(
        command("join", Res.string.discord_voice_bot_command_join).setContexts(InteractionContextType.GUILD),
        command("leave", Res.string.discord_voice_bot_command_leave).setContexts(InteractionContextType.GUILD),
        command("np", Res.string.discord_voice_bot_command_now_playing),
    )

// Discord rejects a longer description, which a translation can reach.
private suspend fun command(
    name: String,
    description: StringResource,
) = Commands.slash(name, getString(description).take(CommandData.MAX_DESCRIPTION_LENGTH))
