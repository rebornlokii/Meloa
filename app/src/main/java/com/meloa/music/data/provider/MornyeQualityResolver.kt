package com.meloa.music.data.provider

/** Quality choices exposed by the host, independently of provider codec names. */
enum class HostQuality(val uiLabel: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
    LOSSLESS("Lossless"),
    SPATIAL("Spatial"),
}

/**
 * The provider-independent part of a Mornye manifest quality option.
 *
 * [kind] is the manifest's raw kind value. Older manifests can leave it null or blank, in which
 * case the resolver applies the same ID/label inference as the Rust extension backend.
 */
data class MornyeQualityOption(
    val id: String,
    val label: String = "",
    val kind: String? = null,
)

/** Resolves host quality tiers to the quality option IDs declared by a Mornye manifest. */
object MornyeQualityResolver {

    private const val DOWNLOAD_FALLBACK_TIER = "downloadFallbackTier"

    /** Returns the host tiers a provider can expose, in host display order. */
    fun availableQualities(
        options: List<MornyeQualityOption>,
        capabilities: Map<String, String> = emptyMap(),
    ): List<HostQuality> {
        val kinds = classifiedOptions(options, capabilities).map { it.kind }.toSet()
        return HostQuality.entries.filter { quality ->
            when (quality) {
                HostQuality.LOW, HostQuality.MEDIUM, HostQuality.HIGH ->
                    QualityKind.LOSSY in kinds
                HostQuality.LOSSLESS -> QualityKind.LOSSLESS in kinds
                HostQuality.SPATIAL -> QualityKind.SPATIAL in kinds
            }
        }
    }

    /**
     * Resolves [requested] to a manifest option ID, or returns null when no appropriate option
     * exists. Lossy tiers never select lossless or spatial audio. Lossless falls back to the best
     * lossy option, while spatial prefers lossless before trying the best lossy option.
     */
    fun resolve(
        options: List<MornyeQualityOption>,
        requested: HostQuality = HostQuality.HIGH,
        capabilities: Map<String, String> = emptyMap(),
    ): String? {
        val classified = classifiedOptions(options, capabilities)
        if (classified.isEmpty()) return null

        // YouTube Music exposes only `best`. Its fallback metadata describes the stream as hi-res,
        // but withholding that sole option for lossy requests would make the provider unusable.
        if (classified.size == 1 && classified.single().normalizedId == "BEST") {
            return classified.single().option.id.trim()
        }

        val selected = when (requested) {
            HostQuality.LOW -> nearestLossy(classified, requested)
            HostQuality.MEDIUM -> nearestLossy(classified, requested)
            HostQuality.HIGH -> nearestLossy(classified, requested)
            HostQuality.LOSSLESS ->
                highestRanked(classified, QualityKind.LOSSLESS, ::losslessRank)
                    ?: highestRanked(classified, QualityKind.LOSSY, ::lossyRank)
            HostQuality.SPATIAL ->
                highestRanked(classified, QualityKind.SPATIAL, ::spatialRank)
                    ?: highestRanked(classified, QualityKind.LOSSLESS, ::losslessRank)
                    ?: highestRanked(classified, QualityKind.LOSSY, ::lossyRank)
        }
        return selected?.option?.id?.trim()
    }

    private fun nearestLossy(
        options: List<ClassifiedOption>,
        requested: HostQuality,
    ): ClassifiedOption? {
        val target = when (requested) {
            HostQuality.LOW -> 100
            HostQuality.MEDIUM -> 200
            HostQuality.HIGH -> 400
            else -> error("Only lossy host qualities have a lossy target rank")
        }
        return options
            .asSequence()
            .filter { it.kind == QualityKind.LOSSY }
            .minWithOrNull(
                compareBy<ClassifiedOption> { kotlin.math.abs(lossyRank(it) - target) }
                    .thenByDescending { lossyRank(it) }
                    .thenBy { it.manifestIndex },
            )
    }

    private fun highestRanked(
        options: List<ClassifiedOption>,
        kind: QualityKind,
        rank: (ClassifiedOption) -> Int,
    ): ClassifiedOption? = options
        .asSequence()
        .filter { it.kind == kind }
        .minWithOrNull(
            compareByDescending<ClassifiedOption> { rank(it) }
                .thenBy { it.manifestIndex },
        )

    private fun classifiedOptions(
        options: List<MornyeQualityOption>,
        capabilities: Map<String, String>,
    ): List<ClassifiedOption> = options.mapIndexedNotNull { index, option ->
        if (option.id.isBlank()) return@mapIndexedNotNull null
        val kind = option.qualityKind(capabilities) ?: return@mapIndexedNotNull null
        ClassifiedOption(option, option.id.trim().uppercase(), kind, index)
    }

    private fun MornyeQualityOption.qualityKind(
        capabilities: Map<String, String>,
    ): QualityKind? {
        when (kind?.trim()?.lowercase()) {
            "lossy" -> return QualityKind.LOSSY
            "lossless" -> return QualityKind.LOSSLESS
            "spatial" -> return QualityKind.SPATIAL
        }

        val token = id.trim().lowercase()
        val text = "$token ${label.lowercase()}"
        if (
            text.contains("atmos") ||
            text.contains("dolby") ||
            text.contains("surround") ||
            token in setOf("ac4", "ac-4", "eac3", "e-ac-3", "ec-3")
        ) {
            return QualityKind.SPATIAL
        }
        if (
            text.contains("lossless") ||
            text.contains("flac") ||
            text.contains("alac") ||
            text.contains("24-bit") ||
            text.contains("16-bit") ||
            token == "hi_res" ||
            token == "original"
        ) {
            return QualityKind.LOSSLESS
        }
        if (
            token == "high" ||
            token == "low" ||
            text.contains("mp3") ||
            text.contains("aac") ||
            text.contains("opus") ||
            text.contains("vorbis")
        ) {
            return QualityKind.LOSSY
        }
        if (token == "best" || token == "default" || token.isEmpty()) {
            when (capabilities[DOWNLOAD_FALLBACK_TIER]?.trim()?.lowercase()) {
                "hi_res", "lossless" -> return QualityKind.LOSSLESS
                "low_res" -> return QualityKind.LOSSY
            }
        }
        return null
    }

    private fun lossyRank(option: ClassifiedOption): Int = when (option.normalizedId) {
        "LOW" -> 100
        "AAC_96" -> 110
        "OPUS_128" -> 140
        "AAC_160" -> 200
        "MP3_192" -> 220
        "OPUS" -> 250
        "HIGH" -> 300
        "AAC_256" -> 320
        "MP3_320", "AAC_320" -> 400
        else -> 250
    }

    private fun losslessRank(option: ClassifiedOption): Int = when (option.normalizedId) {
        "HI_RES_LOSSLESS" -> 400
        "HI_RES" -> 300
        "ORIGINAL", "BEST", "ALAC_LOSSLESS" -> 250
        "LOSSLESS", "FLAC" -> 200
        else -> 100
    }

    private fun spatialRank(option: ClassifiedOption): Int = when (option.normalizedId) {
        "DOLBY_ATMOS" -> 400
        "AC4", "AC-4" -> 300
        "EAC3", "E-AC-3", "EC-3" -> 200
        "DOLBY_DIGITAL" -> 100
        else -> 50
    }

    private enum class QualityKind {
        LOSSY,
        LOSSLESS,
        SPATIAL,
    }

    private data class ClassifiedOption(
        val option: MornyeQualityOption,
        val normalizedId: String,
        val kind: QualityKind,
        val manifestIndex: Int,
    )
}
