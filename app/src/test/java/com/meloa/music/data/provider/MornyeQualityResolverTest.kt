package com.meloa.music.data.provider

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

class MornyeQualityResolverTest {

    @ParameterizedTest(name = "{0}: {1} resolves to {2}")
    @MethodSource("allProviderTiers")
    fun resolvesEveryDownloadProviderTier(
        provider: String,
        tier: HostQuality,
        expected: String?,
    ) {
        val manifest = checkNotNull(MANIFESTS[provider])
        assertThat(MornyeQualityResolver.resolve(manifest.options, tier, manifest.capabilities))
            .isEqualTo(expected)
    }

    @Test
    fun lossyTiersNeverSelectLosslessOrSpatialOptions() {
        MANIFESTS.forEach { (provider, manifest) ->
            listOf(HostQuality.LOW, HostQuality.MEDIUM, HostQuality.HIGH).forEach { tier ->
                val selected = MornyeQualityResolver.resolve(manifest.options, tier, manifest.capabilities)
                val option = manifest.options.firstOrNull { it.id == selected }
                if (option != null) {
                    assertThat(option.kind?.lowercase()).isNotEqualTo("lossless")
                    assertThat(option.kind?.lowercase()).isNotEqualTo("spatial")
                }
            }
        }
    }

    @Test
    fun exposesOnlyFriendlyHostLabels() {
        assertThat(HostQuality.entries.map { it.uiLabel })
            .containsExactly("Low", "Medium", "High", "Lossless", "Spatial")
            .inOrder()
        assertThat(HostQuality.entries.map { it.uiLabel }.joinToString()).doesNotContain("kbps")
        assertThat(HostQuality.entries.map { it.uiLabel }.joinToString()).doesNotContain("FLAC")
        assertThat(HostQuality.entries.map { it.uiLabel }.joinToString()).doesNotContain("ALAC")
        assertThat(HostQuality.entries.map { it.uiLabel }.joinToString()).doesNotContain("Opus")
    }

    @Test
    fun losslessAndSpatialUseHighestRankedManifestOption() {
        assertThat(resolve("apple-music", HostQuality.SPATIAL)).isEqualTo("DOLBY_ATMOS")
        assertThat(resolve("amazon", HostQuality.SPATIAL)).isEqualTo("ac4")
        assertThat(resolve("tidal-web", HostQuality.LOSSLESS)).isEqualTo("HI_RES_LOSSLESS")
        assertThat(resolve("qobuz-web", HostQuality.LOSSLESS)).isEqualTo("HI_RES_LOSSLESS")
    }

    @Test
    fun missingKindsAreInferredFromManifestMetadata() {
        assertThat(resolve("deezer", HostQuality.LOSSLESS)).isEqualTo("flac")
        assertThat(resolve("soundcloud", HostQuality.HIGH)).isEqualTo("aac_160")
        assertThat(resolve("ytmusic-spotiflac", HostQuality.LOW)).isEqualTo("best")
        assertThat(resolve("jellyfin", HostQuality.LOSSLESS)).isEqualTo("ORIGINAL")
    }

    @Test
    fun unavailablePremiumTiersFallThroughWithoutPollutingLossyTiers() {
        val lossyOnly = manifest("soundcloud")
        assertThat(MornyeQualityResolver.resolve(lossyOnly.options, HostQuality.LOSSLESS, lossyOnly.capabilities))
            .isEqualTo("aac_160")
        assertThat(MornyeQualityResolver.resolve(lossyOnly.options, HostQuality.SPATIAL, lossyOnly.capabilities))
            .isEqualTo("aac_160")
        assertThat(resolve("qobuz-web", HostQuality.HIGH)).isNull()
        assertThat(resolve("deezer", HostQuality.LOW)).isNull()
    }

    @Test
    fun availableChoicesFollowProviderCapabilities() {
        assertThat(MornyeQualityResolver.availableQualities(manifest("apple-music").options))
            .containsExactly(
                HostQuality.LOW,
                HostQuality.MEDIUM,
                HostQuality.HIGH,
                HostQuality.LOSSLESS,
                HostQuality.SPATIAL,
            )
        assertThat(MornyeQualityResolver.availableQualities(manifest("qobuz-web").options))
            .containsExactly(HostQuality.LOSSLESS)
        assertThat(MornyeQualityResolver.availableQualities(manifest("soundcloud").options))
            .containsExactly(HostQuality.LOW, HostQuality.MEDIUM, HostQuality.HIGH)
    }

    private fun resolve(provider: String, tier: HostQuality): String? {
        val manifest = manifest(provider)
        return MornyeQualityResolver.resolve(manifest.options, tier, manifest.capabilities)
    }

    private fun manifest(provider: String) = checkNotNull(MANIFESTS[provider])

    data class Fixture(
        val options: List<MornyeQualityOption>,
        val capabilities: Map<String, String> = emptyMap(),
    )

    companion object {
        private fun fixture(
            vararg options: MornyeQualityOption,
            fallbackTier: String? = null,
        ) = Fixture(
            options = options.toList(),
            capabilities = fallbackTier?.let { mapOf("downloadFallbackTier" to it) }.orEmpty(),
        )

        private fun option(id: String, kind: String? = null, label: String = "") =
            MornyeQualityOption(id = id, kind = kind, label = label)

        private val MANIFESTS = mapOf(
            "apple-music" to fixture(
                option("ALAC_LOSSLESS", "lossless"),
                option("DOLBY_ATMOS", "spatial"),
                option("DOLBY_DIGITAL", "spatial"),
                option("AAC_256", "lossy"),
            ),
            "amazon" to fixture(
                option("best", "lossless"),
                option("opus", "lossy"),
                option("eac3", "spatial"),
                option("ac4", "spatial"),
                fallbackTier = "hi_res",
            ),
            "tidal-web" to fixture(
                option("DOLBY_ATMOS", "spatial"),
                option("HI_RES_LOSSLESS", "lossless"),
                option("LOSSLESS", "lossless"),
                option("HIGH", "lossy"),
                option("LOW", "lossy"),
            ),
            "qobuz-web" to fixture(
                option("HI_RES_LOSSLESS", "lossless"),
                option("HI_RES", "lossless"),
                option("LOSSLESS", "lossless"),
            ),
            "beatport" to fixture(
                option("LOSSLESS", "lossless"),
                option("HIGH", "lossy"),
            ),
            "deezer" to fixture(option("flac", label = "FLAC / Hi-Res"), fallbackTier = "lossless"),
            "jellyfin" to fixture(
                option("ORIGINAL", label = "Original"),
                option("MP3_320", label = "MP3 320"),
                option("MP3_192", label = "MP3 192"),
                option("OPUS_128", label = "Opus 128"),
            ),
            "jiosaavn" to fixture(
                option("AAC_320", "lossy"),
                option("AAC_160", "lossy"),
                option("AAC_96", "lossy"),
                option("AAC_48", "lossy"),
                option("AAC_12", "lossy"),
            ),
            "soundcloud" to fixture(option("aac_160", label = "AAC 160"), fallbackTier = "low_res"),
            "ytmusic-spotiflac" to fixture(option("best", label = "Best Audio"), fallbackTier = "hi_res"),
        )

        @JvmStatic
        fun allProviderTiers(): List<Array<Any?>> {
            val expectations = mapOf(
                "apple-music" to listOf("AAC_256", "AAC_256", "AAC_256", "ALAC_LOSSLESS", "DOLBY_ATMOS"),
                "amazon" to listOf("opus", "opus", "opus", "best", "ac4"),
                "tidal-web" to listOf("LOW", "HIGH", "HIGH", "HI_RES_LOSSLESS", "DOLBY_ATMOS"),
                "qobuz-web" to listOf(null, null, null, "HI_RES_LOSSLESS", "HI_RES_LOSSLESS"),
                "beatport" to listOf("HIGH", "HIGH", "HIGH", "LOSSLESS", "LOSSLESS"),
                "deezer" to listOf(null, null, null, "flac", "flac"),
                "jellyfin" to listOf("OPUS_128", "MP3_192", "MP3_320", "ORIGINAL", "ORIGINAL"),
                "jiosaavn" to listOf("AAC_96", "AAC_160", "AAC_320", "AAC_320", "AAC_320"),
                "soundcloud" to listOf("aac_160", "aac_160", "aac_160", "aac_160", "aac_160"),
                "ytmusic-spotiflac" to listOf("best", "best", "best", "best", "best"),
            )
            return expectations.flatMap { (provider, tiers) ->
                HostQuality.entries.mapIndexed { index, tier -> arrayOf(provider, tier, tiers[index]) }
            }
        }
    }
}
