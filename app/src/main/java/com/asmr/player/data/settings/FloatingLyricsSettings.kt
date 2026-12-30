package com.asmr.player.data.settings

internal const val DEFAULT_FLOATING_LYRICS_BACKGROUND_OPACITY = 0.75f

data class FloatingLyricsSettings(
    val color: Int = 0xFFFFFFFF.toInt(),
    val size: Float = 16f,
    val yOffset: Int = 120,
    val align: Int = 1, // 0:Left, 1:Center, 2:Right
    val touchable: Boolean = true,
    val backgroundOpacity: Float = DEFAULT_FLOATING_LYRICS_BACKGROUND_OPACITY
)
