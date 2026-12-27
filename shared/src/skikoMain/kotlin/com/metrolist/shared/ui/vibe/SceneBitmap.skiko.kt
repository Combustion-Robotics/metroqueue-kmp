package com.metrolist.shared.ui.vibe

import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

internal actual fun createSceneBitmap(
    width: Int,
    height: Int,
): SceneBitmap =
    object : SceneBitmap {
        private val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        private val bytes = ByteArray(width * height * Int.SIZE_BYTES)
        private val bitmap = Bitmap()
        override val image = bitmap.apply { allocPixels(info) }.asComposeImageBitmap()

        override fun write(pixels: IntArray) {
            // BGRA_8888 is the little-endian byte order of an ARGB Int.
            var offset = 0
            for (argb in pixels) {
                bytes[offset++] = argb.toByte()
                bytes[offset++] = (argb shr 8).toByte()
                bytes[offset++] = (argb shr 16).toByte()
                bytes[offset++] = (argb shr 24).toByte()
            }
            bitmap.installPixels(info, bytes, width * Int.SIZE_BYTES)
        }
    }
