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
        // Exercise additional real JNI families, including native memory ownership.
        val order = IntArray(3)
        assertTrue(NativeHotPath.rowOrder(intArrayOf(3,1,2),3,order))
        assertArrayEquals(intArrayOf(1,2,0),order)
        val scaled = LongArray(1)
        assertTrue(NativeHotPath.scaleUs(1_500_000L,90_000L,scaled))
        assertEquals(135_000L,scaled[0])
        val index = NativeHotPath.replayIndexCreate()
        assertTrue(index > 0)
        try {
            assertTrue(NativeHotPath.replayIndexMark(index,100L,24L))
            assertTrue(NativeHotPath.replayIndexMark(index,200L,48L))
            assertEquals(24L,NativeHotPath.replayIndexOffset(index,150L))
        } finally { NativeHotPath.replayIndexClose(index) }
        val compact = requireNotNull(NativeHotPath.compactTimesBlock(longArrayOf(10,20,30),3))
        assertEquals(20L,compact.at(1))
        val lease = requireNotNull(NativeFragmentLease.build(32) { buffer ->
            for (i in 0 until 32) buffer.put(i.toByte())
        })
        lease.use { original ->
            original.retain().use { retained ->
                assertArrayEquals(ByteArray(32){it.toByte()},retained.copyBytes())
            }
        }
        // The manifest uses a reflective class name, not a typed reference.
        val pm = context.packageManager
        val application = pm.getApplicationInfo(context.packageName,android.content.pm.PackageManager.GET_META_DATA)
        val providerName = requireNotNull(application.metaData.getString("com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME"))
        assertEquals("app.apexview.cast.CastOptionsProvider",providerName)
        val provider = Class.forName(providerName,true,context.classLoader).getDeclaredConstructor().newInstance()
            as com.google.android.gms.cast.framework.OptionsProvider
        val options = provider.getCastOptions(context)
        assertTrue(options.receiverApplicationId.isNotBlank())
        assertEquals("app.apexview_custom",context.packageName)
        assertEquals(31,application.minSdkVersion)
        assertEquals(36,application.targetSdkVersion)
        app.apexview.HudSwappyRuntimeFixture.verify()
        Log.i("PitwallMinifiedProof", "MINIFIED_NATIVE_RUNTIME_OK abi=${Build.SUPPORTED_ABIS.firstOrNull()} process64=${Process.is64Bit()}")
    }
}
