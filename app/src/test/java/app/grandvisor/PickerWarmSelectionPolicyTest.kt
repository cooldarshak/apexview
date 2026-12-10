package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class PickerWarmSelectionPolicyTest {
    @Test fun sourceWarmCanSurviveOtherSelectionChangesOnlyAtExactRenditionAndReplayWindow(){
        fun matches(selected:Boolean=true,content:Boolean=true,trial:Boolean=true,height:Int=1080,position:Long=12_500)=
            PickerWarmSelectionPolicy.sameSourceWindow(selected,content,trial,1080,height,10_000,position)
        assertTrue(matches())
        assertFalse(matches(selected=false))
        assertFalse(matches(content=false))
        assertFalse(matches(trial=false))
        assertFalse(matches(height=720))
        assertFalse(matches(position=12_501))
        assertFalse(matches(position=-1))
    }
}
