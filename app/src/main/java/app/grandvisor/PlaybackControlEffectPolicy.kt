package app.grandvisor

/** Pure pre-effect decisions. A request value is not proof of the installed
 * decoder/route; retries and remote controls remain explicitly distinct. */
internal object PlaybackControlEffectPolicy {
    enum class Decision { APPLY, NO_CHANGE, STALE, INVALID }
    fun quality(previous:Int,target:Int,failed:Boolean):Decision =
        if(previous==target&&!failed)Decision.NO_CHANGE else Decision.APPLY
    fun audio(stillOwned:Boolean):Decision =
        if(stillOwned)Decision.APPLY else Decision.STALE
    fun speed(previous:Float,target:Float,remote:Boolean,strainHeld:Boolean):Decision = when {
        !target.isFinite()||target<=0f->Decision.INVALID
        previous==target&&!remote&&!strainHeld->Decision.NO_CHANGE
        else->Decision.APPLY
    }
    fun decoder(sameMode:Boolean,installedExact:Boolean,force:Boolean,failed:Boolean):Decision =
        if(sameMode&&installedExact&&!force&&!failed)Decision.NO_CHANGE else Decision.APPLY
}
