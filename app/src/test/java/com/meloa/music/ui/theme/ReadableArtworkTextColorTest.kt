package com.meloa.music.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import kotlin.math.max
import kotlin.math.min
import org.junit.Test

class ReadableArtworkTextColorTest {

    private val darkSurface = Color(0xFF1A1024)
    private val lightSurface = Color(0xFFFDF7FF)

    @Test
    fun alreadyReadableAccentIsReturnedUnchanged() {
        val accent = Color.White

        val result = readableArtworkTextColor(accent, darkSurface)

        assertThat(result).isEqualTo(accent)
    }

    @Test
    fun darkBackgroundLightensLowContrastArtworkAccent() {
        val accent = Color(0xFF3A2160)

        val result = readableArtworkTextColor(accent, darkSurface)

        assertThat(contrastRatio(result, darkSurface)).isAtLeast(4.5)
        assertThat(result.luminance()).isGreaterThan(darkSurface.luminance())
    }

    @Test
    fun lightBackgroundDarkensLowContrastArtworkAccent() {
        val accent = Color(0xFFEADDFF)

        val result = readableArtworkTextColor(accent, lightSurface)

        assertThat(contrastRatio(result, lightSurface)).isAtLeast(4.5)
        assertThat(result.luminance()).isLessThan(lightSurface.luminance())
    }

    @Test
    fun neutralBackgroundsPickOpaqueExtremesForUnspecifiedAccent() {
        assertThat(readableArtworkTextColor(Color.Unspecified, darkSurface)).isEqualTo(Color.White)
        assertThat(readableArtworkTextColor(Color.Unspecified, lightSurface)).isEqualTo(Color.Black)
    }

    @Test
    fun alreadyReadableBackgroundIsReturnedUnchanged() {
        val accent = darkSurface

        val result = readableArtworkBackground(accent)

        assertThat(result).isEqualTo(accent)
    }

    @Test
    fun brightArtworkAccentIsDarkenedForWhiteText() {
        val accent = Color(0xFFFFE082)

        val result = readableArtworkBackground(accent)

        assertThat(contrastRatio(Color.White, result)).isAtLeast(4.5)
        assertThat(result.luminance()).isLessThan(accent.luminance())
    }

    @Test
    fun unspecifiedAccentFallsBackToBlackUnderWhiteText() {
        assertThat(readableArtworkBackground(Color.Unspecified)).isEqualTo(Color.Black)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val foregroundLuminance = foreground.luminance().toDouble()
        val backgroundLuminance = background.luminance().toDouble()
        return (max(foregroundLuminance, backgroundLuminance) + 0.05) /
            (min(foregroundLuminance, backgroundLuminance) + 0.05)
    }
}
