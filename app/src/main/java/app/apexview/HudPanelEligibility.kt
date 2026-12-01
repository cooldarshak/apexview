package app.apexview

/** A topmost independent raw surface cannot reproduce parent group alpha or
 * independently composed controls/ripples. Retain the exact established
 * panel on those layouts rather than silently admitting a marker-only view.
 * HWUI embedding is a distinct candidate, never counted as raw activation. */
internal enum class HudRawIneligibility { NONE, ALPHA, INTERACTIVE }
internal fun hudRawIneligibility(opacity:Float,interactive:Boolean):HudRawIneligibility=when{
    !opacity.isFinite()||opacity!=1f->HudRawIneligibility.ALPHA
    interactive->HudRawIneligibility.INTERACTIVE
    else->HudRawIneligibility.NONE
}
internal fun hudPanelMode(mode:OverlayRendererMode,opacity:Float,interactive:Boolean):OverlayRendererMode {
    if(mode!=OverlayRendererMode.GLES||!OverlayAtlasExperiment.rawSurface)return mode
    return if(hudRawIneligibility(opacity,interactive)==HudRawIneligibility.NONE)mode
        else OverlayRendererMode.COMPOSE
}
