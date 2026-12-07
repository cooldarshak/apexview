package app.apexview.tiled

import org.junit.Assert.assertTrue
import org.junit.Test

class PlanSRapEvidenceTest {
    @Test fun exactRationalAlignmentRequiresDtsPtsAndIndex() {
        val a = PlanSRapEvidence.Source(1000, 10000, 2, 2, listOf(
            PlanSRapEvidence.Candidate(0,10000,10000), PlanSRapEvidence.Candidate(50,11000,11000)))
        val b = PlanSRapEvidence.Source(90000, 900000, 2, 2, listOf(
            PlanSRapEvidence.Candidate(0,900000,900000), PlanSRapEvidence.Candidate(50,990000,990000)))
        assertTrue(PlanSRapEvidence.describe(listOf(a,b)).contains("alignedInternalIdrCandidates=1 "))
        val shifted = b.copy(idrs = b.idrs.map { if (it.index == 50) it.copy(pts = it.pts + 1) else it })
        assertTrue(PlanSRapEvidence.describe(listOf(a,shifted)).contains("alignedInternalIdrCandidates=0 "))
        assertTrue(PlanSRapEvidence.describe(listOf(a,b.copy(inspected=1))).contains("sampleCapped=true "))
    }
}
