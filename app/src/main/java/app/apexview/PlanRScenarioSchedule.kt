package app.apexview

/** The actual replay matrix. An unavailable count remains a reported cell. */
internal object PlanRScenarioSchedule {
    data class Overlay(val id:String,val map:Boolean,val tower:Boolean)
    data class Cell(val count:Int,val overlay:Overlay) {
        val id:String get()="${overlay.id}_${count}"
    }
    val counts=listOf(1,4,8)
    val overlays=listOf(Overlay("MAP_TOWER",true,true),Overlay("MAP_ONLY",true,false),
        Overlay("TOWER_ONLY",false,true),Overlay("NO_OVERLAYS",false,false))
    val cells=overlays.flatMap{overlay->counts.map{count->Cell(count,overlay)}}
}
