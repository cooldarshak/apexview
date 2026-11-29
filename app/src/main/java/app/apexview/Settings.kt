package app.apexview

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Requested upper resolution for a feed, subject to the renditions F1 actually offers. */
enum class VideoQuality(
    val label: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val targetHeight: Int,
) {
    AUTO("Auto", Int.MAX_VALUE, Int.MAX_VALUE, 0),
    P270("270p", 480, 270, 270),
    P360("360p", 640, 360, 360),
    P480("480p", 854, 480, 480),
    P540("540p", 960, 540, 540),
    P720("720p", 1280, 720, 720),
    P1080("1080p", 1920, 1080, 1080);

    companion object {
        fun fromPreference(value: String?): VideoQuality =
            values().firstOrNull { it.name == value } ?: AUTO
    }
}

/** Uses the same Leanback/UiMode checks as the viewer and remote-control path. */
internal fun isTvDevice(context: Context): Boolean =
    context.packageManager.hasSystemFeature("android.software.leanback") ||
        context.getSystemService(android.app.UiModeManager::class.java)?.currentModeType ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

/** Choices that live one level down, in Settings, and survive restarts. */
class Settings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("f1mv", Context.MODE_PRIVATE)

    var diagnosticLogging by mutableStateOf(DiagnosticLogs.isEnabled(appContext))
        private set

    fun updateDiagnosticLogging(value: Boolean) {
        diagnosticLogging = value
        DiagnosticLogs.setEnabled(appContext, value)
    }

    /** Which F1 TV player the app asks streams for. The web one is the tested default. */
    var platform by mutableStateOf(prefs.getString("platform", "WEB_DASH") ?: "WEB_DASH")
        private set
    /** Software DRM: what desktop Chrome gets, and what lets four feeds play at once. */
    var softwareDrm by mutableStateOf(prefs.getBoolean("softwareDrm", true))
        private set
    var subtitles by mutableStateOf(prefs.getBoolean("subtitles", false))
        private set
    /** Auto follows commentary; explicit language only selects real offered F1 text tracks. */
    var captionLanguage by mutableStateOf(CaptionPolicy.normalizeLanguage(prefs.getString("captionLanguage", CaptionPolicy.AUTO)))
        private set
    var captionAppearance by mutableStateOf(CaptionAppearance(
        prefs.getInt("captionTextSize", 100).coerceIn(CaptionAppearance.TEXT_SIZE_RANGE),
        prefs.getInt("captionBackgroundOpacity", -1).takeIf { it in 0..100 },
    ))
        private set

    fun previewCaptionAppearance(value: CaptionAppearance) {
        captionAppearance = value
    }

    fun saveCaptionAppearance() {
        prefs.edit()
            .putInt("captionTextSize", captionAppearance.textSizePercent)
            .putInt("captionBackgroundOpacity", captionAppearance.backgroundOpacityPercent ?: -1)
            .apply()
    }

    var commentary by mutableStateOf(prefs.getString("commentary", "en") ?: "en")
        private set
    var showStats by mutableStateOf(prefs.getBoolean("showStats", false))
        private set

    /** G-A stores the request; actual native playback is gated by integrated capability. */
    var nativeRustStitching by mutableStateOf(prefs.getBoolean("nativeRustStitching", false))
        private set

    fun updateNativeRustStitching(value: Boolean) {
        nativeRustStitching = value
        prefs.edit().putBoolean("nativeRustStitching", value).apply()
    }

    var thermalPlaybackAdaptation by mutableStateOf(prefs.getBoolean("thermalPlaybackAdaptation", true))
        private set

    fun updateThermalPlaybackAdaptation(value: Boolean) {
        thermalPlaybackAdaptation = value
        prefs.edit().putBoolean("thermalPlaybackAdaptation", value).apply()
        VideoThermalBudget.setAdaptation(value)
    }

    init { VideoThermalBudget.setAdaptation(thermalPlaybackAdaptation) }

    /** Opt-in clear GLES SurfaceView A/B. Never changes Widevine or decoder selection. */
    var clearSceneSurfaceExperiment by mutableStateOf(prefs.getBoolean("clearSceneSurfaceExperiment", false))
        private set

    fun updateClearSceneSurfaceExperiment(value: Boolean) {
        clearSceneSurfaceExperiment = value
        prefs.edit().putBoolean("clearSceneSurfaceExperiment", value).apply()
    }
    // The trial settings take effect on the next playback/scene construction.
    // No persisted default change: compare the exact previous rendering route.
    var decoderLowLatencyTrial by mutableStateOf(prefs.getBoolean("decoderLowLatencyTrial", false))
        private set
    fun updateDecoderLowLatencyTrial(value: Boolean) {
        decoderLowLatencyTrial = value
        prefs.edit().putBoolean("decoderLowLatencyTrial", value).apply()
    }
    // M75: explicit trial only, baseline route remains the installed default.
    var compactClearAtlasTrial by mutableStateOf(prefs.getBoolean("compactClearAtlasTrial", false))
        private set
    fun updateCompactClearAtlasTrial(value: Boolean) {
        compactClearAtlasTrial = value
        prefs.edit().putBoolean("compactClearAtlasTrial",value).apply()
    }

    // Independent archive-only admission trial, applied at player creation.
    // Preserve the existing 55 MiB default and all mandatory time floors.
    var archiveSoftBudgetMiB by mutableStateOf(
        prefs.getInt("archiveSoftBudgetMiB", 55).takeIf { it in listOf(36, 48, 55) } ?: 55)
        private set
    fun updateArchiveSoftBudgetMiB(value: Int) {
        require(value in listOf(36, 48, 55))
        archiveSoftBudgetMiB = value
        prefs.edit().putInt("archiveSoftBudgetMiB", value).apply()
    }

    // Independent clear archive risk guard A/B. Default remains the installed
    // loading policy until adverse-rate and physical playback evidence passes.
    var archiveInFlightGuardTrial by mutableStateOf(prefs.getBoolean("archiveInFlightGuardTrial", false))
        private set
    fun updateArchiveInFlightGuardTrial(value: Boolean) {
        archiveInFlightGuardTrial = value
        prefs.edit().putBoolean("archiveInFlightGuardTrial", value).apply()
    }

    // Independent free-only allocator trial; default remains the installed behavior.
    var steadyArchiveFreeTrimTrial by mutableStateOf(prefs.getBoolean("steadyArchiveFreeTrimTrial", false))
        private set
    fun updateSteadyArchiveFreeTrimTrial(value: Boolean) {
        steadyArchiveFreeTrimTrial = value
        prefs.edit().putBoolean("steadyArchiveFreeTrimTrial", value).apply()
    }

    var independentTextureLatch by mutableStateOf(prefs.getBoolean("independentTextureLatch", true))
        private set
    fun updateIndependentTextureLatch(value: Boolean) {
        independentTextureLatch = value
        prefs.edit().putBoolean("independentTextureLatch", value).apply()
    }
    var mapDriverSelection by mutableStateOf(prefs.getBoolean("mapDriverSelection", true))
        private set

    fun updateMapDriverSelection(value: Boolean) {
        mapDriverSelection = value
        prefs.edit().putBoolean("mapDriverSelection", value).apply()
    }

    /** Live races: a note near the end offering to vote for Driver of the Day. */
    var votePrompt by mutableStateOf(prefs.getBoolean("votePrompt", true))
        private set

    /** Existing explicit caps (including AUTO) always win over a device default. */
    var videoQuality by mutableStateOf(DevicePlaybackDefaults.quality(
        prefs.getString("videoQuality", null), isTvDevice(appContext),
        appContext.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true))
        private set

    private val feedQualityOverrides = androidx.compose.runtime.mutableStateMapOf<String, VideoQuality>().apply {
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(FEED_QUALITY_PREFIX) && value is String) {
                VideoQuality.entries.firstOrNull { it.name == value }?.let { quality ->
                    put(key.removePrefix(FEED_QUALITY_PREFIX), quality)
                }
            }
        }
    }

    /** Null means inherit the default; an explicit AUTO asks Media3 to adapt this feed. */
    fun feedVideoQualityOverride(label: String): VideoQuality? = feedQualityOverrides[label]
    fun videoQualityForFeed(label: String): VideoQuality = feedQualityOverrides[label] ?: videoQuality

    fun updateFeedVideoQuality(label: String, quality: VideoQuality?) {
        require(label.isNotBlank() && label.length <= 256)
        val editor = prefs.edit()
        if (quality == null) {
            feedQualityOverrides.remove(label)
            editor.remove(FEED_QUALITY_PREFIX + label)
        } else {
            feedQualityOverrides[label] = quality
            editor.putString(FEED_QUALITY_PREFIX + label, quality.name)
        }
        editor.apply()
    }

    /** The requested mode is retained even when a particular stream needs a safe fallback. */
    var decoderMode by mutableStateOf(
        DecoderMode.entries.firstOrNull { it.name == prefs.getString("decoderMode", null) } ?: DecoderMode.MULTIPLE
    )
        private set

    /** The onboards' speed, in [MPH] or [KMH]. */
    var speedUnit by mutableStateOf(prefs.getString("speedUnit", MPH) ?: MPH)
        private set

    fun updateVideoQuality(value: VideoQuality) {
        videoQuality = value
        prefs.edit().putString("videoQuality", value.name).apply()
    }

    fun updateDecoderMode(value: DecoderMode) { decoderMode = value; prefs.edit().putString("decoderMode", value.name).apply() }

    fun updatePlatform(value: String) { platform = value; prefs.edit().putString("platform", value).apply() }
    fun updateSoftwareDrm(value: Boolean) { softwareDrm = value; prefs.edit().putBoolean("softwareDrm", value).apply() }
    fun updateSubtitles(value: Boolean) { subtitles = value; prefs.edit().putBoolean("subtitles", value).apply() }
    fun updateCaptionLanguage(language: String) {
        captionLanguage = CaptionPolicy.normalizeLanguage(language)
        prefs.edit().putString("captionLanguage", captionLanguage).apply()
    }
    fun updateCommentary(value: String) { commentary = value; prefs.edit().putString("commentary", value).apply() }
    fun updateShowStats(value: Boolean) { showStats = value; prefs.edit().putBoolean("showStats", value).apply() }
    fun updateVotePrompt(value: Boolean) { votePrompt = value; prefs.edit().putBoolean("votePrompt", value).apply() }
    fun updateSpeedUnit(value: String) { speedUnit = value; prefs.edit().putString("speedUnit", value).apply() }

    companion object {
        private const val FEED_QUALITY_PREFIX = "feedVideoQuality/"
        const val MPH = "mph"
        const val KMH = "kmh"

        /** F1 TV's commentary languages, by ISO 639-1 code. */
        val COMMENTARY = listOf(
            "en" to "English",
            "fr" to "Français",
            "de" to "Deutsch",
            "es" to "Español",
            "nl" to "Nederlands",
            "pt" to "Português",
        )
    }
}
