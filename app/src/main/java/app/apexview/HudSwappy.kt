package app.apexview
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Surface
import androidx.annotation.Keep
import java.util.concurrent.atomic.AtomicBoolean

/** Proof-only native library; one clear overlay EGL owner globally. */
@Keep
internal class HudSwappy private constructor():AutoCloseable {
    private var closed=false
    fun swap():Boolean {check(!closed);return nativeSwap()}
    override fun close() {
        if(closed)return
        closed=true
        try { nativeClose() } finally { admitted.set(false) }
    }
    companion object {
        private val admitted=AtomicBoolean()
        private val library=lazy { runCatching { System.loadLibrary("pitwall_hud_swappy");true }.getOrDefault(false) }
        fun activity(context:Context):Activity? {
            var current=context
            repeat(16) {
                if(current is Activity)return current as Activity
                current=(current as? ContextWrapper)?.baseContext?:return null
            }
            return null
        }
        fun open(activity:Activity,surface:Surface):HudSwappy? {
            if(!library.value || !admitted.compareAndSet(false,true))return null
            var success=false
            try {
                success=nativeOpen(activity,surface)
                return if(success)HudSwappy() else null
            } catch(error:LinkageError) {return null}
            finally { if(!success)admitted.set(false) }
        }
        @JvmStatic private external fun nativeOpen(activity:Activity,surface:Surface):Boolean
        @JvmStatic private external fun nativeSwap():Boolean
        @JvmStatic private external fun nativeClose()
    }
}
