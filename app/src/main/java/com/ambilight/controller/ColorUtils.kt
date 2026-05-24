package com.ambilight.controller

import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt

fun parseHexColor(input: String): RgbColor? {
    val normalized = input
        .removePrefix("#")
        .filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }

    if (normalized.length != 6) {
        return null
    }

    val colorInt = normalized.toIntOrNull(16) ?: return null
    return RgbColor(
        red = (colorInt shr 16) and 0xFF,
        green = (colorInt shr 8) and 0xFF,
        blue = colorInt and 0xFF
    )
}

fun String.toColorChannelOrNull(): Int? {
    if (isBlank()) {
        return null
    }
    return toIntOrNull()?.takeIf { it in 0..255 }
}

fun RgbColor.toHexString(): String {
    return "%02X%02X%02X".format(red, green, blue)
}

fun RgbColor.toHsv(): FloatArray {
    val hsv = FloatArray(3)
    AndroidColor.RGBToHSV(red, green, blue, hsv)
    return hsv
}

fun Color.toRgbColor(): RgbColor {
    return RgbColor(
        red = (red * 255f).roundToInt().coerceIn(0, 255),
        green = (green * 255f).roundToInt().coerceIn(0, 255),
        blue = (blue * 255f).roundToInt().coerceIn(0, 255)
    )
}