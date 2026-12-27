package com.metrolist.shared.vibe

import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.vibe_rainy_city
import com.metrolist.shared.generated.resources.vibe_spring_blossoms
import com.metrolist.shared.generated.resources.vibe_starry_lake
import com.metrolist.shared.generated.resources.vibe_winter_dusk
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource

@Serializable
data class Vibe(
    val id: String,
    val name: String,
    val scene: SceneSpec,
    val music: VibeMusic,
    /** When it was last changed (epoch ms), or 0 for the presets. */
    val updatedAt: Long = 0L,
)

/** First set source wins: a library playlist with songs, a YouTube playlist, else a radio from the [seed] search. */
@Serializable
data class VibeMusic(
    val localPlaylistId: String? = null,
    val playlistId: String? = null,
    val seed: String? = null,
    // Shown in the editor for a playlist picked from a YouTube search.
    val playlistTitle: String? = null,
    val playlistThumbnail: String? = null,
)

internal enum class VibePreset(
    val id: String,
    val label: StringResource,
    val scene: SceneSpec,
    val seed: String,
) {
    WINTER_DUSK("winter_dusk", Res.string.vibe_winter_dusk, VibeScenes.winterDusk, "lofi winter chill"),
    RAINY_CITY("rainy_city", Res.string.vibe_rainy_city, VibeScenes.rainyCity, "lofi rainy night city"),
    STARRY_LAKE("starry_lake", Res.string.vibe_starry_lake, VibeScenes.starryLake, "ambient night sky chill"),
    SPRING_BLOSSOMS("spring_blossoms", Res.string.vibe_spring_blossoms, VibeScenes.springBlossoms, "japanese lofi spring"),
}
