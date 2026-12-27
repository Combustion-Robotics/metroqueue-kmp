# Discord voice bot

The desktop app can run a Discord bot that plays the app's audio in a voice channel. It is off by default and lives in Integrations > Discord voice bot. The person creates the bot in Discord's developer portal, and the app signs in with that bot's token. The bot is online while the app runs.

## Structure

`DiscordVoiceBot` follows the settings, the network and offline mode, and retries a lost sign-in after 5 seconds, then after longer waits of up to 5 minutes. A rejected token is not retried. `DiscordVoiceBotSession` is one sign-in through [JDA](https://github.com/discord-jda/JDA), which reconnects on its own and answers `/join`, `/leave` and `/np`. The settings page is shared code and reads `DiscordVoiceBotState`.

Discord allows one voice channel per server, so the bot can play in several servers at once and each gets the same audio. The token is stored in the secure settings, and neither the token nor the switch is part of a backup, because two devices that use one token disconnect each other.

## Audio

`PlaybackMirror` receives the PCM that `AudioRenderer` writes to the sound device. Listeners hear transitions, equalizer, tempo and normalization as the app plays them, but not the volume or mute of the device. Players that overlap in a crossfade are summed. Audio at other sample rates is converted to 48 kHz. While the app casts to another device, it renders nothing itself and the bot is silent.

`PlaybackSendHandler` encodes 20 ms Opus packets with Concentus, a Java port of libopus, because the bundled FFmpeg has no Opus encoder. The app ships its BSD notice as `files/licenses/concentus/LICENSE`. It sends five frames of silence when playback stops, as Discord [asks](https://docs.discord.com/developers/topics/voice-connections#voice-data-interpolation).

## Encryption

Discord requires [DAVE](https://daveprotocol.com), its end-to-end encryption, for voice. [libdave-jvm](https://github.com/KyokoBot/libdave-jvm) provides it through a native library for each desktop platform, including Windows ARM64. If that library cannot be loaded, the page says that voice is unavailable and the bot does not sign in.

`NamedMlsFailureCallback` exists because GraalVM cannot call libdave's own lambda through JNI. Native Image metadata for the bot is in [discord-voice-bot](../scripts/desktop-native-image/resources/META-INF/native-image/com.metrolist/desktop-experiment/discord-voice-bot/reachability-metadata.json). After updating JDA or libdave, join a voice channel with a release build and with a native image, because neither the shrinker nor the image builder reports a missing callback.
