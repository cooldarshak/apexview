package app.apexview

/** Immutable timing lookup on the existing media clock. A batched Rust
 * projection shares the circuit packet already owned by the map/Cast. */
internal class OvertakeFrameSampler {
    private var geometry:TrackGeometry?=null
    private var projection:NativeCircuitProjection?=null
    private var native=false
    private data class Row(val car:Car,val rank:Int,val lap:Int,val gap:Int?,val utc:Long,val active:Boolean)
    fun sample(t:SessionTiming,utc:Long,nativeRequested:Boolean):OvertakeFrame?{
        if ((!t.isRace && !t.type.equals("Sprint",true)) || t.name.contains("Qualifying",true) ||
            t.archivePartial || !t.hasStartFinish || t.outline.size<8 || t.beforePositions(utc) ||
            t.startedUtc?.let{utc>=it}!=true || t.finishedUtc?.let{utc>=it}==true)return null
        val condition=when(t.flags.at(utc,nativeRequested).track){
            TrackCondition.SAFETY_CAR,TrackCondition.SAFETY_CAR_ENDING->OvertakeCondition.SC
            TrackCondition.VSC,TrackCondition.VSC_ENDING->OvertakeCondition.VSC
            TrackCondition.RED->OvertakeCondition.RED
            TrackCondition.CLEAR->OvertakeCondition.CLEAR
        }
        if(geometry!==t.geometry||native!=nativeRequested){
            geometry=t.geometry;native=nativeRequested
            projection=if(native)NativeCircuitProjection(t.geometry)else null
        }
        val rows=t.laps.mapNotNull{(id,h)->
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
            Row(Car(id,point.first,point.second,LapState.UNKNOWN),rank,lap,OvertakeGap.feed(state.ahead),at,
                !state.inPit&&!state.retired&&!state.stopped)
        }
        val projector=projection
        val nativeProjected=projector?.project(rows.map{it.car})==true
        val cars=rows.mapIndexedNotNull{i,row->
            val car=row.car
            val progress=if(nativeProjected)requireNotNull(projector).fractions[i]else t.geometry.progress(car.x,car.y)
            if(!progress.isFinite())return@mapIndexedNotNull null
            val centre=t.geometry.pointAt(progress)
            val dx=car.x-centre[0];val dy=car.y-centre[1]
            if(!dx.isFinite()||!dy.isFinite()||dx*dx+dy*dy>400f*400f)return@mapIndexedNotNull null
            OvertakeCar(car.number,row.rank,(row.lap-1)+progress.toDouble(),row.gap,row.utc,row.active)
        }
        return OvertakeFrame(utc,cars,condition,t.overtakeHints.filter{kotlin.math.abs(it.utc-utc)<=5000})
    }
}
