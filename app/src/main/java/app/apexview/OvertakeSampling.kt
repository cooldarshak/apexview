package app.apexview

/** Immutable history lookup on the existing media UTC clock. */
internal fun sampleOvertakeFrame(t:SessionTiming,utc:Long,nativeRequested:Boolean):OvertakeFrame?{
    if ((!t.isRace && !t.type.equals("Sprint",true)) || t.name.contains("Qualifying",true) ||
        t.archivePartial || !t.hasStartFinish || t.outline.size<8 || t.beforePositions(utc) ||
        t.startedUtc?.let{utc>=it}!=true || t.finishedUtc?.let{utc>=it}==true)return null
    val condition=when(t.flags.at(utc,nativeRequested).track){
        TrackCondition.SAFETY_CAR,TrackCondition.SAFETY_CAR_ENDING->OvertakeCondition.SC
        TrackCondition.VSC,TrackCondition.VSC_ENDING->OvertakeCondition.VSC
        TrackCondition.RED->OvertakeCondition.RED
        TrackCondition.CLEAR->OvertakeCondition.CLEAR
    }
    val cars=t.laps.mapNotNull{(id,h)->
        val idx=h.snapshotTimeline.floorIndex(utc)
        val at=h.snapshotTimeline.getOrNull(idx)?:return@mapNotNull null
        val state=h.atSnapshot(idx,utc)?:return@mapNotNull null
        val rank=state.position?:return@mapNotNull null
        val lap=h.lapAt(utc)?:return@mapNotNull null
        val track=t.tracks[id]?:return@mapNotNull null
        val pi=track.timeline.floorIndex(utc)
        val left=track.timeline.getOrNull(pi)?:return@mapNotNull null
        val right=track.timeline.getOrNull(pi+1)?:left
        if(utc-left>1000||right-utc>1500)return@mapNotNull null
        val point=track.at(utc)?:return@mapNotNull null
        val progress=t.geometry.progress(point.first,point.second)
        if(!progress.isFinite())return@mapNotNull null
        val centre=t.geometry.pointAt(progress)
        val dx=point.first-centre[0];val dy=point.second-centre[1]
        if(!dx.isFinite()||!dy.isFinite()||dx*dx+dy*dy>400f*400f)return@mapNotNull null
        OvertakeCar(id,rank,(lap-1)+progress.toDouble(),OvertakeGap.feed(state.ahead),at,
            !state.inPit&&!state.retired&&!state.stopped)
    }
    return OvertakeFrame(utc,cars,condition,t.overtakeHints.filter{kotlin.math.abs(it.utc-utc)<=5000})
}
