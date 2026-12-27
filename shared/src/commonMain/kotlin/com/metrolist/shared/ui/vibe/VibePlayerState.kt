package com.metrolist.shared.ui.vibe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrolist.shared.vibe.Vibe

/** What Vibe mode shows. App-wide, because the player covers the whole app and can be opened from any screen. */
object VibePlayerState {
    var isPickerVisible by mutableStateOf(false)
        private set

    /** The picked vibe while the user is asked what should play. */
    var pending by mutableStateOf<Vibe?>(null)
        private set

    /** The vibe that is shown full screen. */
    var playing by mutableStateOf<Vibe?>(null)
        private set

    /** The playback reservation for music that [playing] still has to start. */
    internal var musicGeneration by mutableStateOf<Long?>(null)

    fun showPicker() {
        isPickerVisible = true
    }

    fun hidePicker() {
        isPickerVisible = false
    }

    fun ask(vibe: Vibe) {
        isPickerVisible = false
        pending = vibe
    }

    fun cancel() {
        pending = null
    }

    /** Opens the pending vibe. With a [musicGeneration] its music starts, otherwise playback stays as it is. */
    internal fun start(musicGeneration: Long?) {
        this.musicGeneration = musicGeneration
        playing = pending ?: return
        pending = null
    }

    fun close() {
        playing = null
        musicGeneration = null
    }
}
