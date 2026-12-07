package app.apexview.tiled

import org.junit.Assert.*
import org.junit.Test

class ProgressiveReuseGateTest {
    @Test fun coldOwnerChangesFailuresAndPeriodicRechecks() {
        val gate = ProgressiveReuseGate(2)
        val owner = Any()
        assertFalse(gate.allows(owner,1,true))
        gate.compared(owner,1,true)
        assertFalse(gate.allows(owner,1,false))
        assertFalse(gate.allows(owner,2,true))
        assertFalse(gate.allows(Any(),1,true))
        repeat(2) { assertTrue(gate.allows(owner,1,true)); gate.direct() }
        assertFalse(gate.allows(owner,1,true))
        gate.compared(owner,1,false)
        assertFalse(gate.allows(owner,1,true))
        gate.compared(owner,1,true)
        assertTrue(gate.allows(owner,1,true))
        gate.reset()
        assertFalse(gate.allows(owner,1,true))
    }
}
