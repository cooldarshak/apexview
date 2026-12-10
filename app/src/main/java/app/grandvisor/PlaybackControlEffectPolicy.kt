package app.grandvisor

/** Pure pre-effect decisions. A request value is not proof of the installed
 * decoder/route; retries and remote controls remain explicitly distinct. */
internal object PlaybackControlEffectPolicy {
    enum class Decision { APPLY, NO_CHANGE, STALE, INVALID }
    /** Cast preparation retires a clear-scene owner before route effects. */
    fun retireNativeSelection(candidate:Boolean,eligible:Boolean,op:Int):Boolean =
        candidate && (!eligible || op == 5)
    fun quality(previous:Int,target:Int,failed:Boolean):Decision =
        if(previous==target&&!failed)Decision.NO_CHANGE else Decision.APPLY
    fun audio(stillOwned:Boolean,exactPending:Boolean=false):Decision = when {
        !stillOwned->Decision.STALE
        exactPending->Decision.NO_CHANGE
        else->Decision.APPLY
    }
    fun castPrepare(active:Boolean,replace:Boolean,busy:Boolean):Decision =
        if(active&&!replace||busy)Decision.NO_CHANGE else Decision.APPLY
    fun speed(previous:Float,target:Float,remote:Boolean,strainHeld:Boolean):Decision = when {
        !target.isFinite()||target<=0f->Decision.INVALID
        previous==target&&!remote&&!strainHeld->Decision.NO_CHANGE
        else->Decision.APPLY
    }
    fun decoder(sameMode:Boolean,installedExact:Boolean,force:Boolean,failed:Boolean):Decision =
        if(sameMode&&installedExact&&!force&&!failed)Decision.NO_CHANGE else Decision.APPLY
}

/** Opaque exact request owner; data equality is not sufficient for a retiring
 * player, programme, relay or route. Repeated taps can join only this intent. */
internal class PendingArchiveAudioIntent(private val owner:Any,private val archive:Any,private val tile:Any,
    private val label:String,private val byUser:Boolean,private val baked:Any?,private val relay:Any?,private val native:Any?) {
    fun matches(owner:Any?,archive:Any?,tile:Any,label:String,byUser:Boolean,baked:Any?,relay:Any?,native:Any?):Boolean =
        this.owner===owner&&this.archive===archive&&this.tile===tile&&this.label==label&&this.byUser==byUser&&
            this.baked===baked&&this.relay===relay&&this.native===native
}
