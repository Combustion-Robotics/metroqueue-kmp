package com.metrolist.shared.ui.vibe

import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap

internal actual fun createSceneBitmap(
    width: Int,
    height: Int,
): SceneBitmap =
    object : SceneBitmap {
        private val bitmap = createBitmap(width, height)
        override val image = bitmap.asImageBitmap()

        override fun write(pixels: IntArray) = bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }
