package com.metrolist.shared.discord

data class DiscordVoiceBotState(
    val status: DiscordVoiceBotStatus = DiscordVoiceBotStatus.OFF,
    val botName: String = "",
    val inviteUrl: String? = null,
    val channels: List<DiscordVoiceChannel> = emptyList(),
)

data class DiscordVoiceChannel(
    val server: String,
    val channel: String,
)

enum class DiscordVoiceBotStatus {
    OFF,
    CONNECTING,
    ONLINE,
    TOKEN_REJECTED,
    CONNECTION_FAILED,
    VOICE_UNAVAILABLE,
}

private val botToken = Regex("""[\w-]+\.[\w-]+\.[\w-]+""")

/** The token without surrounding space or a pasted "Bot " prefix, empty when [input] is blank, or null when it is not a bot token. */
internal fun normalizeDiscordBotToken(input: String): String? {
    val token = input.trim().removePrefix("Bot ").trim()
    return token.takeIf { it.isEmpty() || botToken.matches(it) }
}
