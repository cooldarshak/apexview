package app.apexview.tiled

/** Diagnostic classification only. Bounded search is not global optimality. */
internal enum class HevcAtlasAreaEvidence {
    INVALID_AREA, SOURCE_LOWER_BOUND, BOUNDED_MIXED_DOMAIN, UNVERIFIED;

    companion object {
        fun classify(decodedPixels: Long, uniquePixels: Long, mixedSearchCompleted: Boolean): HevcAtlasAreaEvidence = when {
            uniquePixels <= 0L || decodedPixels < uniquePixels -> INVALID_AREA
            decodedPixels == uniquePixels -> SOURCE_LOWER_BOUND
            mixedSearchCompleted -> BOUNDED_MIXED_DOMAIN
            else -> UNVERIFIED
        }
    }
}
