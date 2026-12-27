package com.metrolist.shared.vibe

import com.metrolist.shared.deviceconnect.data.DeviceDataDeletions
import com.metrolist.shared.settings.Settings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** The user's own vibes. They live in the settings as JSON, so settings backups include them. */
object CustomVibes {
    private const val ID_PREFIX = "custom_"

    // Unknown fields (from a newer version) are ignored, unknown enum values fall back to defaults.
    private val json =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

    fun newId(): String = ID_PREFIX + Uuid.random()

    fun isCustom(id: String): Boolean = id.startsWith(ID_PREFIX)

    fun save(edited: Vibe) {
        val vibe = edited.copy(updatedAt = Clock.System.now().toEpochMilliseconds())
        val vibes = Settings.shared.customVibes
        store(if (vibes.any { it.id == vibe.id }) vibes.map { if (it.id == vibe.id) vibe else it } else vibes + vibe)
    }

    fun delete(id: String) {
        store(Settings.shared.customVibes.filterNot { it.id == id })
        DeviceDataDeletions.vibeDeleted(id)
    }

    /** Takes over what another device changed. */
    internal fun replace(
        changed: List<Vibe>,
        deleted: Set<String>,
    ) {
        val replaced = (changed.map { it.id } + deleted).toSet()
        val byId = changed.associateBy { it.id }
        val stored = Settings.shared.customVibes
        val known = stored.mapTo(mutableSetOf()) { it.id }
        store(stored.mapNotNull { if (it.id in replaced) byId[it.id] else it } + changed.filter { it.id !in known })
    }

    /** Adds [imported] vibes. One that was changed here since stays as it is. */
    fun merge(imported: List<Vibe>) {
        val merged = Settings.shared.customVibes.associateByTo(linkedMapOf()) { it.id }
        imported.forEach { vibe ->
            val stored = merged[vibe.id]
            if (stored == null || stored.updatedAt < vibe.updatedAt) merged[vibe.id] = vibe
        }
        store(merged.values.toList())
    }

    /** Skips single vibes that cannot be read, so one bad entry does not hide the others. */
    fun decode(text: String): List<Vibe> =
        runCatching { json.decodeFromString<JsonArray>(text) }
            .getOrNull()
            .orEmpty()
            .mapNotNull { runCatching { json.decodeFromJsonElement<Vibe>(it) }.getOrNull() }
            .filter { isCustom(it.id) }
            .distinctBy { it.id }

    fun encode(vibes: List<Vibe>): String = json.encodeToString(vibes)

    private fun store(vibes: List<Vibe>) {
        Settings.shared.customVibesJson = encode(vibes)
    }
}
