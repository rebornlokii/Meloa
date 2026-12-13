package com.meloa.music.presentation.viewmodel

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

data class ColorSchemePair(
    val light: ColorScheme,
    val dark: ColorScheme,
    /**
     * The artwork's extracted dominant colour before it was toned into [light] and [dark].
     * [Color.Unspecified] when the schemes came from somewhere other than an artwork (for
     * example the system's dynamic palette) or were restored without their source colour.
     */
    val seedColor: Color = Color.Unspecified
)
