package app.grandvisor

import android.content.Context
import app.grandvisor.tiled.ArchiveRetirementSteps
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-looper process owner, retained only for an explicitly active Cast.
 * The service and private presentation have no Activity or Activity scope.
 * Controller callbacks are cleared on detach. Non-Cast playback still retires
 * when the controller is destroyed; task removal/service stop retires Cast. */
internal object PlaybackLifetime {
    private var current: Owner? = null
    fun attach(context: Context, token: Any, browserIdentity: () -> Pair<String, String>,
        login: () -> Unit, secure: () -> Boolean): Owner {
        val existing = current
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val owner = existing ?: browserIdentity().let { (userAgent, chromeMajor) ->
            Owner(context.applicationContext, userAgent, chromeMajor).also { current = it }
        }
        try { owner.attach(token, login, secure) }
        catch (failure: Throwable) {
            if(existing==null) {
                try { retire(owner) }
                catch (cleanup: Throwable) { if(cleanup!==failure)failure.addSuppressed(cleanup) }
            }
            throw failure
        }
        if (DiagnosticLogs.recording) android.util.Log.i("PitwallStartup",
            "ownerAttach=${if (existing == null) "created" else "reused"} elapsedMs=${android.os.SystemClock.elapsedRealtime() - startedAt}")
        return owner
    }
    fun detach(owner: Owner, token: Any) {
        if (current !== owner || !owner.detach(token)) return
        if (!owner.app.retainForCast()) retire(owner)
    }
    fun stopFromService(): Boolean {
        val owner = current ?: return false
        val cleanup=ArchiveRetirementSteps()
        cleanup.run { owner.app.stopFullSceneCast() }
        cleanup.run { if (!owner.attached) retire(owner) }
        cleanup.finish()
        return true
    }
    fun serviceRetired() {
        val owner = current ?: return
        if (!owner.attached) retire(owner)
    }
    private fun retire(owner: Owner) {
        if (current !== owner) return
        current = null
        owner.close()
    }

    internal class Owner(context: Context, userAgent: String, chromeMajor: String) : AutoCloseable {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var controller: Any? = null
        private var controllerVisible = false
        private var login: (() -> Unit)? = null
        private var started = false
        private var castWatchdog: Job? = null
        val attached get() = controller != null
        val app = AppState(context, scope, userAgent, chromeMajor) { login?.invoke() }
        private val castContext = runCatching { CastContext.getSharedInstance(context) }.getOrNull()
    private val castSessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            app.onGoogleCastSessionAvailable(session)
            reconcileCastWatchdog()
        }
        override fun onSessionStartFailed(session: CastSession, error: Int) =
            app.onGoogleCastStartFailed("Google Cast could not start (error $error). Check the receiver connection and try again.")
        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) {
            app.onGoogleCastSessionEnded(session)
            reconcileCastWatchdog()
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            app.onGoogleCastSessionAvailable(session)
            reconcileCastWatchdog()
        }
        override fun onSessionResumeFailed(session: CastSession, error: Int) =
            app.onGoogleCastStartFailed("Google Cast could not reconnect (error $error). Choose the device again.")
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

        fun attach(token: Any, login: () -> Unit, secure: () -> Boolean) {
            controller = token
            controllerVisible = false
            this.login = login
            app.attachControllerSecurity(secure)
            if (!started) {
                started = true
                app.updateGoogleCastAvailability(castContext != null)
                castContext?.sessionManager?.addSessionManagerListener(castSessionListener, CastSession::class.java)
                app.restore()
                app.updater.checkOnLaunch()
            }
            reconcileCastWatchdog()
        }
        fun setControllerVisible(token: Any, visible: Boolean) {
            if (controller === token) {
                controllerVisible = visible
                reconcileCastWatchdog()
            }
        }
        private fun reconcileCastWatchdog() {
            val needed = !controllerVisible && app.retainForCast()
            if (!needed) {
                castWatchdog?.cancel()
                castWatchdog = null
            } else if (castWatchdog?.isActive != true) {
                castWatchdog = scope.launch {
                    while (!controllerVisible && app.retainForCast()) {
                        delay(500L)
                        // Private baked presentation has its own tick; remote
                        // routes still need a clock when the Activity is stopped.
                        if (app.bakedCastSession == null) app.syncTick()
                        if (DiagnosticLogs.recording) app.logPlaybackSample()
                    }
                    castWatchdog = null
                }
            }
        }
        fun detach(token: Any): Boolean {
            if (controller !== token) return false
            app.detachControllerSecurity()
            controller = null
            controllerVisible = false
            reconcileCastWatchdog()
            login = null
            return true
        }
        fun refreshCastSession() {
            castContext?.sessionManager?.currentCastSession?.let(app::onGoogleCastSessionAvailable)
        }
        override fun close() {
            controller = null
            controllerVisible = false
            castWatchdog?.cancel(); castWatchdog = null
            login = null
            val cleanup=ArchiveRetirementSteps()
            cleanup.run { app.detachControllerSecurity() }
            cleanup.run { castContext?.sessionManager?.removeSessionManagerListener(castSessionListener, CastSession::class.java) }
            cleanup.run { app.stopAll() }
            cleanup.run { app.close() }
            cleanup.run { scope.cancel() }
            cleanup.finish()
        }
    }
}
