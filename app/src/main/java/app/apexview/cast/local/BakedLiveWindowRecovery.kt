package app.apexview.cast.local

import androidx.media3.common.PlaybackException

internal fun shouldRecoverBakedLiveWindow(errorCode: Int, baked: Boolean, alreadyAttempted: Boolean): Boolean =
    baked && !alreadyAttempted && errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
