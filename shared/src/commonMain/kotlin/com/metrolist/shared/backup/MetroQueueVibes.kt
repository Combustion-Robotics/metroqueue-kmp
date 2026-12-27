package com.metrolist.shared.backup

import com.metrolist.shared.constants.CustomVibesJsonKey
import com.metrolist.shared.settings.PortableSetting
import com.metrolist.shared.settings.PortableSettings
import com.metrolist.shared.settings.SettingType
import com.metrolist.shared.vibe.CustomVibes

/** The user's own vibes in a backup of MetroQueue 1.6 for Android, in the format [CustomVibes] still uses. */
const val METROQUEUE_VIBES_ENTRY = "vibes.json"

fun PortableSettings?.withMetroQueueVibes(serialized: String): PortableSettings {
    val vibes = CustomVibes.encode(CustomVibes.decode(serialized))
    val settings = this ?: PortableSettings(entries = emptyList())
    return settings.copy(
        entries =
            settings.entries.filterNot { it.key == CustomVibesJsonKey } +
                PortableSetting(CustomVibesJsonKey, SettingType.STRING, vibes),
    )
}

/** Adds the vibes from a MetroQueue 1.6 backup, which keeps them next to the database. */
internal fun ForeignLibrary.withMetroQueueVibes(vibes: String?): ForeignLibrary =
    if (family != ForeignLibraryFamily.INNERTUNE || vibes == null) this else copy(vibes = CustomVibes.decode(vibes))
