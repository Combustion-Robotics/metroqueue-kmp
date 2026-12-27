/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.metrolist.shared.discord.DiscordVoiceBotState
import com.metrolist.shared.discord.DiscordVoiceBotStatus
import com.metrolist.shared.discord.normalizeDiscordBotToken
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource

private const val DEVELOPER_PORTAL_URL = "https://discord.com/developers/applications"

@Composable
@NonRestartableComposable
internal fun SettingsUiRegistryBuilder.discordVoiceBotPage(
    botState: StateFlow<DiscordVoiceBotState>,
    onOpenUrl: (String) -> Unit,
) {
    // State changes must rebuild the registry that owns these rows.
    val state by botState.collectAsState()
    val settings = Settings.shared
    val enabled = settings.discordVoiceBotEnabled
    val token = settings.discordVoiceBotToken
    val invalidToken = stringResource(Res.string.discord_voice_bot_token_invalid)
    val status =
        when (state.status) {
            DiscordVoiceBotStatus.OFF -> {
                stringResource(
                    if (token.isBlank()) Res.string.discord_voice_bot_status_no_token else Res.string.discord_voice_bot_status_off,
                )
            }

            DiscordVoiceBotStatus.CONNECTING -> {
                stringResource(Res.string.discord_voice_bot_status_connecting)
            }

            DiscordVoiceBotStatus.ONLINE -> {
                stringResource(Res.string.discord_voice_bot_status_online, state.botName)
            }

            DiscordVoiceBotStatus.TOKEN_REJECTED -> {
                stringResource(Res.string.discord_voice_bot_status_token_rejected)
            }

            DiscordVoiceBotStatus.CONNECTION_FAILED -> {
                stringResource(Res.string.discord_error_connection_failed)
            }

            DiscordVoiceBotStatus.VOICE_UNAVAILABLE -> {
                stringResource(Res.string.discord_voice_bot_status_voice_unavailable)
            }
        }

    page(
        id = SettingsPageId.DISCORD_VOICE_BOT,
        title = stringResource(Res.string.discord_voice_bot_title),
        subtitle = settingsPageSubtitle(stringResource(Res.string.settings_discord_voice_bot_overview), integrationStatus(enabled)),
        icon = MetrolistIcons.Outlined.Sensors,
        tone = SettingsTone.BLUE,
    ) {
        group("discordVoiceBotMaster", "") {
            mainSwitch(
                id = "discordVoiceBotEnabled",
                title = stringResource(Res.string.discord_voice_bot_enable),
                checked = enabled,
                description = stringResource(Res.string.discord_voice_bot_summary),
            ) { settings.discordVoiceBotEnabled = it }
        }
        group("discordVoiceBotSettings", stringResource(Res.string.settings), enabled = enabled) {
            info("discordVoiceBotStatus", stringResource(Res.string.discord_voice_bot_status), status)
            text(
                id = "discordVoiceBotToken",
                title = stringResource(Res.string.discord_voice_bot_token),
                description = stringResource(if (token.isBlank()) Res.string.required else Res.string.configured),
                value = token,
                secret = true,
                textError = { invalidToken.takeIf { _ -> normalizeDiscordBotToken(it) == null } },
            ) { input -> normalizeDiscordBotToken(input)?.let { settings.discordVoiceBotToken = it } }
            state.inviteUrl?.let { url ->
                action(
                    id = "discordVoiceBotInvite",
                    title = stringResource(Res.string.discord_voice_bot_invite),
                    description = stringResource(Res.string.discord_voice_bot_invite_summary),
                ) { onOpenUrl(url) }
            }
        }
        if (state.channels.isNotEmpty()) {
            group("discordVoiceBotChannels", stringResource(Res.string.discord_voice_bot_channels)) {
                state.channels.forEachIndexed { index, voice ->
                    info("discordVoiceBotChannel:$index", voice.channel, voice.server)
                }
            }
        }
        group(
            "discordVoiceBotSetup",
            stringResource(Res.string.discord_voice_bot_setup),
            footer = stringResource(Res.string.discord_voice_bot_footer),
        ) {
            info(
                "discordVoiceBotSteps",
                stringResource(Res.string.discord_voice_bot_setup_title),
                stringResource(Res.string.discord_voice_bot_setup_steps),
            )
            action(
                id = "discordVoiceBotPortal",
                title = stringResource(Res.string.discord_voice_bot_open_portal),
            ) { onOpenUrl(DEVELOPER_PORTAL_URL) }
        }
    }
}
