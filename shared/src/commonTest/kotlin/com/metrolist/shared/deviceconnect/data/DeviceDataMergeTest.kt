package com.metrolist.shared.deviceconnect.data

import kotlin.test.Test
import kotlin.test.assertEquals

// A wrong merge deletes or overwrites a playlist on every paired device.
class DeviceDataMergeTest {
    @Test
    fun keepsTheNewerCopyAndWhatTheOtherDeviceDidNotName() {
        val merge =
            mergeDeviceData(
                local = mapOf("newer here" to 20L, "older here" to 10L, "same" to 10L, "only here" to 0L),
                remote = mapOf("newer here" to 10L, "older here" to 20L, "same" to 10L, "only there" to 0L),
                deletedAt = { null },
            )
        assertEquals(setOf("older here", "only there"), merge.store)
        assertEquals(emptySet(), merge.delete)
    }

    @Test
    fun deletionWinsOverOlderChangesOnly() {
        val deleted = mapOf("unchanged" to 20L, "edited later here" to 20L, "edited later there" to 20L, "stale there" to 20L)
        val merge =
            mergeDeviceData(
                local = mapOf("unchanged" to 20L, "edited later here" to 21L, "edited later there" to 10L),
                remote = mapOf("edited later there" to 21L, "stale there" to 19L),
                deletedAt = deleted::get,
            )
        assertEquals(setOf("edited later there"), merge.store)
        assertEquals(setOf("unchanged"), merge.delete)
    }

    @Test
    fun deviceFilesStayBehindTheSongTheyFollowed() {
        fun merged(
            current: List<String>,
            incoming: List<String>,
        ) = keepDeviceFiles(current, incoming) { it.startsWith("file") }

        assertEquals(
            listOf("file1", "b", "file3", "new", "a", "file2"),
            merged(listOf("file1", "a", "file2", "b", "file3"), listOf("b", "new", "a")),
        )
        assertEquals(listOf("a", "a", "file1"), merged(listOf("a", "a", "file1"), listOf("a", "a")))
        assertEquals(listOf("b", "file1"), merged(listOf("a", "file1"), listOf("b")))
    }
}
