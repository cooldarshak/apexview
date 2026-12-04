package app.apexview

/** Fixed profiles only; Custom is a vector editor, not a seventh candidate. */
internal object PlanJAutoSchedule {
    const val ANCHOR_MS=3_600_000L
    enum class Step(val label:String,val seconds:Int){
        NATIVE("Native allocation trace",90),
        JAVA("Java object graph",25),
        SYSTEM("System trace",60),
        FUNCTIONAL("Functional check",30),
        PERFORMANCE("Performance screen",120),
        ENDURANCE("Battery / endurance",600),
        SEEK("Seek recovery",120)
    }
    val steps=Step.entries.toList()
    val profiles get()=PlanJProfileRegistry.mobile.filter{it.kind==PlanJProfileRegistry.Kind.LEGACY||it.kind==PlanJProfileRegistry.Kind.FIXED}
    val minimumReplayMs get()=ANCHOR_MS+(steps.maxOf{it.seconds}+90)*1000L
}
