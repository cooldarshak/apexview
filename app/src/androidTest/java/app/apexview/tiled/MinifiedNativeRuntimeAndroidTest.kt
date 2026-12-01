package app.apexview.tiled

import android.os.Build
import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs only after the full debug suite, with the proof-only minified target
 * installed under the exact same application/signing identity. */
@RunWith(AndroidJUnit4::class)
class MinifiedNativeRuntimeAndroidTest {
    @Test fun actualMinifiedTargetLoadsRustAndExecutesExactFloorLookup() {
        Log.i("PitwallMinifiedProof", "MINIFIED_NATIVE_RUNTIME_BEGIN")
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(0, context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
        Log.i("PitwallMinifiedProof", "MINIFIED_NATIVE_RUNTIME_LOAD")
        assertTrue("Native library unavailable", NativeHotPath.available())
        Log.i("PitwallMinifiedProof", "MINIFIED_NATIVE_RUNTIME_FLOOR")
        val indices = IntArray(2)
        assertTrue("Native JNI descriptor or implementation failed",
            NativeHotPath.floorIndices(arrayOf(longArrayOf(10,20,20,90), longArrayOf(15,50)),
                intArrayOf(4,2), 20L, indices))
        assertArrayEquals(intArrayOf(2,0), indices)
        assertTrue(NativeHotPath.floorIndices(arrayOf(longArrayOf(10,20,20,90), longArrayOf(15,50)),
            intArrayOf(4,2), 9L, indices))
        assertArrayEquals(intArrayOf(-1,-1), indices)
        app.apexview.HudSwappyRuntimeFixture.verify()
        Log.i("PitwallMinifiedProof", "MINIFIED_NATIVE_RUNTIME_OK abi=${Build.SUPPORTED_ABIS.firstOrNull()} process64=${Process.is64Bit()}")
    }
}
