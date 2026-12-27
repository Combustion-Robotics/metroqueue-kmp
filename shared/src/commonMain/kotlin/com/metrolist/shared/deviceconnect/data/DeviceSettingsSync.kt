/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.reflect.KMutableProperty0
import kotlin.time.Clock

/** [updatedAt] is 0 for a default that never changed, and 1 for a value that was set before this device kept times. */
@Serializable
internal data class SyncedSettingValue(
    val value: JsonPrimitive,
    val updatedAt: Long,
)

private const val DEFAULT_TIME = 0L
private const val UNKNOWN_TIME = 1L

private class SyncedSetting<T>(
    private val property: KMutableProperty0<T>,
    private val encode: (T) -> JsonPrimitive,
    private val decode: (JsonPrimitive) -> T?,
) {
    val name: String get() = property.name
    val value: JsonPrimitive get() = encode(property.get())
    val isDefault: Boolean get() = property.get() == Settings.shared.defaultValue(property)

    /** False when the value means nothing for this setting. */
    fun set(value: JsonPrimitive): Boolean = decode(value)?.let(property::set) != null
}

/** Syncs the few settings that make the app play and look the same on all of the user's devices. */
internal object DeviceSettingsSync {
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }

    private fun boolean(property: KMutableProperty0<Boolean>) =
        SyncedSetting(property, ::JsonPrimitive) { value -> value.takeUnless { it.isString }?.booleanOrNull }

    private fun synced(): List<SyncedSetting<*>> =
        with(Settings.shared) {
            listOf(
                boolean(::mixAnyQueue),
                boolean(::crossfadeEnabled),
                boolean(::crossfadeOnSkip),
                boolean(::crossfadeGapless),
                SyncedSetting(::crossfadeDuration, { JsonPrimitive(it) }) { value ->
                    value.takeUnless { it.isString }?.floatOrNull?.takeIf { it in 1f..15f }
                },
                boolean(::lyricsBeatEffects),
                boolean(::autoPureBlack),
                boolean(::dynamicTheme),
                boolean(::materialYouEnabled),
                SyncedSetting(::selectedThemeColor, { JsonPrimitive(it) }) { value -> value.takeUnless { it.isString }?.longOrNull },
            )
        }

    fun values(): List<JsonPrimitive> = synced().map { it.value }

    /** The settings with the time of their last change. A value that differs from the last seen one changed just now. */
    fun read(): Map<String, SyncedSettingValue> =
        synchronized(lock) {
            val known = stored()
            val now = Clock.System.now().toEpochMilliseconds()
            val current =
                synced().associate { setting ->
                    val value = setting.value
                    val last = known[setting.name]
                    setting.name to
                        when {
                            last == null -> SyncedSettingValue(value, if (setting.isDefault) DEFAULT_TIME else UNKNOWN_TIME)
                            last.value != value -> SyncedSettingValue(value, now)
                            else -> last
                        }
                }
            if (current != known) store(current)
            current
        }

    /** Takes the newer values. Call on the main thread, where the settings screen changes them. */
    fun apply(received: Map<String, SyncedSettingValue>) {
        if (received.isEmpty()) return
        synchronized(lock) {
            val current = read().toMutableMap()
            synced().forEach { setting ->
                val incoming = received[setting.name] ?: return@forEach
                if (incoming.updatedAt <= (current[setting.name]?.updatedAt ?: DEFAULT_TIME)) return@forEach
                // The stored form can differ from the received one, such as 5 and 5.0.
                if (setting.set(incoming.value)) current[setting.name] = SyncedSettingValue(setting.value, incoming.updatedAt)
            }
            store(current)
        }
    }

    private fun stored(): Map<String, SyncedSettingValue> =
        runCatching { json.decodeFromString<Map<String, SyncedSettingValue>>(Settings.shared.deviceConnectSettingTimesJson) }
            .getOrDefault(emptyMap())

    private fun store(values: Map<String, SyncedSettingValue>) {
        Settings.shared.deviceConnectSettingTimesJson = json.encodeToString(values)
    }
}
