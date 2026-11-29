package app.apexview.tiled

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat

/** Bounded clear-HEVC size/rate preflight using the same hardware requirement as
 * FeedPlayer.requireArchiveHardwareSupport. This never decodes content or alters DRM. */
internal object HevcArchiveDecoderCapability {
    /** Match the actual baseline-selected codec, never merely ANY hardware
     * decoder. Restrict this opt-in trial to Main/Main10 4:2:0 and exact
     * advertised size/rate/profile/level; unknown capability is rejected. */
    fun supportsExactClearAtlas(name: String, width: Int, height: Int, fps: Double,
                                sps: HevcParameterSets.SpsMetadata): Boolean {
        if (name.isBlank() || width !in 1..4096 || height !in 1..HevcArchiveAtlasPlan.MAX_CODED_HEIGHT ||
            !fps.isFinite() || fps !in 1.0..120.0 || sps.chromaFormatIdc != 1 ||
            sps.separateColourPlane || sps.bitDepthLuma != sps.bitDepthChroma) return false
        val ptl = sps.profileTierLevel
        if (ptl.profileSpace != 0) return false
        val profile = when {
            ptl.profileIdc == 1 && sps.bitDepthLuma == 8 -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
            ptl.profileIdc == 2 && sps.bitDepthLuma in 8..10 -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
            else -> return false
        }
        val level = platformLevel(ptl.levelIdc, ptl.tierFlag) ?: return false
        return runCatching {
            val codec = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.singleOrNull { it.name == name }
                ?: return false
            if (codec.isEncoder || !codec.isHardwareAccelerated ||
                codec.supportedTypes.none { it.equals("video/hevc", ignoreCase = true) }) return false
            val caps = codec.getCapabilitiesForType("video/hevc")
            if (caps.isFeatureRequired(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback) ||
                caps.videoCapabilities?.areSizeAndRateSupported(width, height, fps) != true) return false
            val format = MediaFormat.createVideoFormat("video/hevc",width,height).apply {
                setFloat(MediaFormat.KEY_FRAME_RATE,fps.toFloat())
                setInteger(MediaFormat.KEY_PROFILE,profile)
                setInteger(MediaFormat.KEY_LEVEL,level)
            }
            caps.isFormatSupported(format)
        }.getOrDefault(false)
    }

    // Android HEVC tier levels are paired flags in increasing level order.
    // Reject reserved level_idc values and high tier below level 4.
    internal fun platformLevel(levelIdc: Int, highTier: Boolean): Int? {
        val index = intArrayOf(30,60,63,90,93,120,123,150,153,156,180,183,186).indexOf(levelIdc)
        if (index < 0 || (highTier && levelIdc < 120)) return null
        return 1 shl (2 * index + if (highTier) 1 else 0)
    }

    fun supportsClearAtlas(width: Int, height: Int, fps: Double): Boolean {
        if (width !in 1..4096 || height !in 1..HevcArchiveAtlasPlan.MAX_CODED_HEIGHT ||
            !fps.isFinite() || fps <= 0.0 || fps > 120.0) return false
        return runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { codec ->
                !codec.isEncoder && codec.isHardwareAccelerated &&
                    codec.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) } &&
                    runCatching {
                        val capabilities = codec.getCapabilitiesForType("video/hevc")
                        !capabilities.isFeatureRequired(
                            MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback
                        ) && capabilities.videoCapabilities?.areSizeAndRateSupported(
                            width, height, fps
                        ) == true
                    }.getOrDefault(false)
            }
        }.getOrDefault(false)
    }
}
