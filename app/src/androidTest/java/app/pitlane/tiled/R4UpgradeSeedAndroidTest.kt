package app.pitlane.tiled

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class R4UpgradeSeedAndroidTest {
    @Test fun seedProductionSettingsAndNamedLayoutBeforeSignedReplacement(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            app.pitlane.R4UpgradeProof.seed(instrumentation.targetContext)
        }
    }
}
