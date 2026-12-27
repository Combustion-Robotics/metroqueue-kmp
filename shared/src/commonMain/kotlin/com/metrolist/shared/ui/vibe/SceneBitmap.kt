package com.metrolist.shared.ui.vibe

import androidx.compose.ui.graphics.ImageBitmap

/** An image whose pixels are replaced on every frame. [write] takes opaque ARGB pixels, row by row. */
internal interface SceneBitmap {
    val image: ImageBitmap

    fun write(pixels: IntArray)
}

internal expect fun createSceneBitmap(
    width: Int,
    height: Int,
): SceneBitmap
